# StickerDock AI worker (`stickerworker`)

Turns collected images into WhatsApp-ready stickers and packs for the StickerDock v2 app.
Python 3.12; dependencies: httpx, Pillow, imagehash, numpy (optional extras: `ocr`, `cutout`).

```
source_images: new ─prescreen─▶ screened ─analyze─▶ analyzed ─create─▶ used   (stickers rows + files)
                    ├▶ rejected (too small, blank, duplicate)   └▶ rejected (policy)
                    └▶ taken_down (fingerprint match)
each sticker create makes: validate ─▶ policy ─┬▶ published (quality score recorded) ─compose─▶ building packs
                                               └▶ rejected (hard rules or an owner block; not stored)
trends ◀─trends─ Google Trends IN RSS + PIB RSS (titles/keywords/links only) + owner topics
```

There are no review rounds (owner decision 2026-12-09): every sticker that passes the hard rules in `policy.py` is
published. `held` and `draft` stickers exist only from runs before that day; the worker leaves them as they are.

## Setup

```powershell
# from backend/worker
D:\5. GitUploaded\sticker\.venv\Scripts\python.exe -m venv .venv
.venv\Scripts\python -m pip install -e ".[dev]"          # add ,ocr or ,cutout as needed
.venv\Scripts\python -m pytest -q                         # no network, no keys
```

Linux/CI: `pip install ".[ocr]"` plus `apt-get install tesseract-ocr tesseract-ocr-eng tesseract-ocr-hin ffmpeg libfribidi0`.
Pillow's wheels contain libraqm and load FriBiDi at runtime. With FriBiDi present, Devanagari
conjuncts shape correctly (`python -c "from PIL import features; print(features.check_feature('raqm'))"`).
Without it (e.g. stock Windows) the worker still renders Devanagari, but `create` drops
Devanagari captions so no sticker ships with broken shaping. Romanized Hinglish is unaffected.

## Offline dry run (no keys, no cloud)

```powershell
.venv\Scripts\python -m stickerworker run --stage all --local C:\path\to\images
# results: out\index.html (gallery), out\report.json, out\local.sqlite3, out\storage\stickers\*.webp
```

`--local DIR` loads the folder into a `LocalStore` (SQLite + files under `backend/worker/out/`, gitignored)
and runs every stage offline. Trends are not fetched in this mode. With no `GROQ_API_KEYS` it uses the deterministic `FakeAI`, which labels
pictures from file-name words. Names such as `meme_text_*`, `baby_*`, `explicit_*`, `amitabh_bachchan_*`,
`adult_nonveg_*`, `cutout_*` and `*_office_*` exercise each path (`ugly_*` gets a low score from the optional quality judge).
To generate a demo folder:
`.venv\Scripts\python -c "from pathlib import Path; import sys; sys.path.insert(0,'tests'); from samples import write_sample_folder; write_sample_folder(Path('demo-in'))"`.
With `GROQ_API_KEYS` set, `--local` calls the real models against your folder, still writing only locally.

`--dry-run` (any store) is read-only. Claims become plain reads, writes are recorded in the summary,
uploads are written as previews under `--out/dry-run/`, and FakeAI is used, so no AI budget is spent.

## Commands

| Command | What it does |
|---|---|
| `run --stage all\|trends\|plan\|harvest\|library\|prescreen\|analyze\|create\|compose [--limit N] [--dry-run] [--local DIR] [--out DIR]` | Run stages (`all` runs them in that order; trends are fetched at most every 3 h). Each stage is recorded in `worker_runs`. `--local` runs offline, so `harvest` skips. |
| `intake DIR --site upload [--collector handnavigate] [--topic TEXT] [--dry-run]` | Push a folder into Supabase `source_images` (dedupe by sha256, takedown check). |
| `creator-intake [--limit N]` | Service-only intake for private creator uploads. Verifies and re-encodes 512 × 512 static WebPs, checks duplicates and takedowns, then queues eligible submissions for normal source analysis. Requires creator migrations and a limit of 1–50 (default 10). |
| `source-search TOPIC [--provider all\|wikimedia\|openverse] [--media image\|video] [--limit N]` | Find candidates on Commons and Openverse using public APIs. |
| `stage-commons TITLE --out DIR [--topic TEXT]` | Stage one selected Commons original and its provenance in a local inbox. |
| `pending [--github-output]` | Print queue counts; CI uses it to skip installing OCR/ffmpeg when idle. |

Exit codes: `0` ok (also when budgets or rate limits stopped a stage early), `1` a stage crashed (see `worker_runs`), `2` configuration error.

For a staging creator flow, apply the creator submission, intake and pack proposal migrations, then configure the
Supabase **Confirm Sign Up** and **Magic Link** email templates to include `{{ .Token }}` for the Android code entry
screen. The Android build uses the existing Supabase project URL and publishable key. Private, unreviewed uploads
never appear in Discover through the reservation itself. Run `creator-intake` with the worker's service credentials
to queue uploaded stickers for the normal screening and analysis stages. Pack proposals remain private until a
separate review and promotion flow is available.

## Environment

| Variable | Default | Notes |
|---|---|---|
| `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY` | none | Required except with `--local`. Service role key: CI secret / local `.env` only. |
| `GROQ_API_KEYS` | none | Comma-separated. Used for **failover / separate paid orgs only**. Free limits are per organization and Groq's AUP forbids multiplying quota with extra accounts. `GROQ_API_KEY` is also read. |
| `GROQ_VISION_MODEL` | `qwen/qwen3.8-27b` | Preview id, so expect it to rotate. Keep it configurable. |
| `GROQ_TEXT_MODEL` / `GROQ_SMALL_TEXT_MODEL` | `openai/gpt-oss-120b` / `openai/gpt-oss-20b` | Captions / pack titles. |
| `GROQ_SAFETY_MODEL` | `openai/gpt-oss-safeguard-20b` | Caption judge. Set to empty to disable it. Disabled = captions are trusted after the local rules. |
| `GROQ_VISION_BATCH` | `3` | Max images per request (1–3). |
| `GROQ_VISION_TPM` | `8000` | Tokens/minute of your tier. On free tier (8K) batches shrink to 2 images (each image ≈ 2,048 tokens). |
| `GROQ_VISION_REASONING` / `GROQ_TEXT_REASONING` | `none` / `low` | Sent as `reasoning_effort` (empty = omit). |
| `GROQ_MAX_WAIT_SECONDS` | `75` | Longest the client sleeps for a rate-limit reset before ending the stage cleanly. |
| `JUDGE_API_KEY` | none | The sticker judge (`ai/sticker_judge.py`): a cheap vision model that sees each finished sticker at chat size and says send or keep. No key, no judge. CI secret / local `.env` only. |
| `JUDGE_MODEL` / `JUDGE_BASE_URL` | `gemini-flash-lite-latest` / Google's OpenAI-compatible address | Any OpenAI-compatible vision model works (Gemini, Z.ai GLM, OpenRouter); see `docs/research/cheap-vision-models.md`. `settings.quality_gate.sticker_judge` is `enforce`, `record` or `off`. |
| `REMBG_MODEL` | `isnet-general-use` | Only `isnet-general-use` or `birefnet-general` are accepted. rembg's default model is never used. |
| `STICKERWORKER_OUT` | `backend/worker/out` | Output folder for `--local` / `--dry-run`. |
| `IMGUR_CLIENT_ID` | none | Imgur API v3 Client-ID for the `imgur` risk lane. Without it imgur is inert before any request (`risk_inert_reason_imgur = needs_key:IMGUR_CLIENT_ID`). CI secret / local `.env` only. |
| `GIPHY_API_KEY` | none | For the `giphy` risk lane (off by default). Inert without it. |

## Owner settings (`settings` table)

Rows are JSON. `settings.py` defines the worker defaults when a setting is missing.

| Key | Default | Notes |
|---|---|---|
| `publish_policy` | `{"adult_lane": true, "celebrities": "publish", "politics": "publish", "adult_caption_share": 0.5}` | See *Content policy*. No review rounds: every sticker that passes `policy.py` publishes. `celebrities` and `politics` are `publish` or `block`; a stored `review` (or any other value) reads as `publish`. `adult_lane` switches the 18+ humour lane. `auto_publish`, `min_quality` and `require_review_sites` are ignored when a stored row still has them. `adult_caption_share` (0–1): the share of everyday humour sources whose caption run also asks for 18+ humour lines (see *Learning what to collect*). |
| `moderation` | `{"auto_hide_reports": 3}` | Read by the database, not the worker: a published sticker/pack with open reports from this many distinct reporters is set to `hidden` until an admin restores it (`0` = off). Owner decision 2026-12-09: 3 (was 5). Migration `20261209000001_three_reports_hide.sql` makes 3 the database fallback, moves a stored 5 to 3 (a number an admin chose on purpose is kept) and hides content that already has 3 open reporters. Compose leaves a hidden pack alone. |
| `budgets` | `{"vision_per_day": 60, "text_per_day": 400, "image_gen_per_day": 0, "max_new_stickers_per_day": 120, "collector_bonus": {"handnavigate": 2.0}}` | Daily caps (IST). Every stored sticker counts towards `max_new_stickers_per_day`. `collector_bonus`: analyze-queue ranking points per collector (−5…5), never publish quality; `{}` switches it off. |
| `quality_gate` | `{"enabled": false, "min_score": 60, "vision_judge": false, "judge_band": 20}` | Scores and records; it never holds a sticker (2026-12-09). Every sticker gets its score either way. With `enabled`, a sticker below `min_score` (0-100) is counted (`quality_below_min`) and listed in the local run report. With `enabled` and `vision_judge`, Groq vision looks at stickers scoring within `judge_band` of `min_score` (`100` = every sticker without a hard problem) and refines the recorded score. It costs one `vision_per_day` image per sticker. Keep it off on the free tier (~60 images a day). |
| `categories` | `{"enabled": [14 categories]}` | Allowed analysis categories, in order. `animals` is off by default (owner decision 2026-12-03): a plain animal source is rejected at create (`animal_content_off`) while it stays off. |
| `recipes` | `{"motion": false, "clip": true, "clip_review": "auto", "bare_reactions": true, "caption_share": 0.25}` | `clip` processes GIF, animated WebP, MP4, and WebM. `motion` creates the older effects from still images (off). `clip_review` is still read so a stored row stays valid, but it is ignored: since 2026-12-09 a source clip publishes like any sticker once the safety rules pass (`always` no longer keeps clips private). `bare_reactions` sends a picture or clip out without our line when its face or gesture says it already (`pipeline/words.py`; never a blank template, a real child or an 18+ source); `caption_share` of those still ask the writer and wear its line only when it won the ranking with a fit of 8 or more. Why is in `quality_signals.words`. |
| `packs` | `{"publish_at": 12, "max_size": 15, "weekly": false, "weekly_min": 6}` | Building packs (see *compose*). A pack is a draft until `publish_at` of its stickers are published, then takes similar stickers up to `max_size`; the next one opens the next volume. `weekly` also publishes, in the first compose run of each IST week (from Sunday 00:00), every building pack with at least `weekly_min` stickers. Counts stay within WhatsApp's 3 to 30 per pack: `max_size` is at least `publish_at`, and `weekly_min` is between 3 and `publish_at`. An older stored `series_min` is ignored. |
| `pack_themes` | `[]` | Optional editorial lists of eligible stickers for themed series. |
| `create_focus` | `{"topic": ""}` | Scheduled create runs can filter by exact source `topic_hint` and optional `format`: `static` processes stills without motion effects, `animated` processes GIFs and video with a 500 KB output cap, and `any` uses the usual recipes. Focused candidates are highest pre-screen score first. Clear the topic and use `any` for the full queue. |
| `harvest` | `{"enabled": true, "daily_images": 30, "per_run": 6, "sources": ["imgflip", "openverse", "wikimedia"], "topics": [], "video": true, "risk_sources": ["imgur"], "learned": 4, "adult_share": 0.25, "backlog_pause": 20}` | The worker's own collector (see *Harvest*). `topics` are your searches; they and up to `learned` (0–8) searches from the taste profile are tried before the date-aware seasonal occasions (`pipeline/occasions.py`) and the built-in themes. `adult_share` (0–1) caps the share of a run's provider calls on 18+ humour searches. Harvest steps back while `backlog_pause` (0 = never) HandNavigate sources wait. Only these three permitted sources are accepted (`video`/`risk_sources`: *Harvest lanes*). No animal searches ship in the built-in themes (owner: no animal stickers). |
| `collect` | `{"enabled": false, "daily_images": 100, "job_size": 25, "topics_per_job": 3, "sources": ["pinterest", "reddit", "imgflip", "flickr"], "owner_topics": [], "learned": 6, "adult_share": 0.33}` | The daily HandNavigate plan (`plan` stage, writes `collection_queue`). `learned` (0–20) learned topics a day; `adult_share` (0–1) of the day's topic slots are 18+ humour searches while the adult lane is on. |

### Try a themed pack offline

Initialize the local catalog with the theme and an empty list of sticker IDs. Set `recipes` before the first run when
the batch includes clips.

```python
from pathlib import Path
from stickerworker.store import LocalStore

store = LocalStore(Path("out"))
try:
    store.set_setting("recipes", {"motion": False, "clip": True})
    store.set_setting("pack_themes", [{
        "id": "cute-kids",
        "title": "Cute Kids",
        "description": "Wholesome reactions for family chats",
        "category": "baby",
        "sticker_ids": [],
    }])
finally:
    store.close()
```

Run `python -m stickerworker run --local demo-in --out out`. Review the stickers and use their IDs from
`out/report.json` to fill `sticker_ids` in priority order. Save the setting again and run
`python -m stickerworker run --stage compose --local demo-in --out out`.
An older source parked with `animated_paused` needs to return to `screened` for analysis.

Each theme can make one static and one animated pack. Only published general stickers in its category qualify.
The worker chooses up to `packs.max_size` (15) distinct entries per format, filters repeat sources, files and
captions, and excludes the still-image effects. A theme pack publishes at `packs.publish_at` (12) entries, or in the
weekly release, and returns to draft below 3. General stickers in a themed category stay out of the building packs,
so the ones a theme does not list appear as singles. All other stickers go to building packs (see *compose*). Use an
empty `sticker_ids` list to withdraw a theme's membership.

For a connected catalog use **Settings → Themed packs** in the admin.
An edited list takes effect on the next compose run. Source clips publish like any other sticker, so a theme can list
them too.

## Budgets and the Groq client

* `settings.budgets.vision_per_day` counts **images** per IST day. Usage = sources analyzed today + vision calls that
  returned HTTP 200 but unusable output + quality-judge calls (`ai_calls.purpose = quality_judge`, one image each,
  HTTP 200 whether usable or not). `text_per_day` counts text requests that returned HTTP 200
  (`caption`, `judge`, `rank`, `pack_title`, `trend`). Usage is read from the ledger at start and tracked in-process.
  `max_new_stickers_per_day` caps `create`.
* Every HTTP attempt is logged to `ai_calls`. Rows hold the key's slot index only (never the key) and a short error code (never the body).
* HTTP 429 → that key cools down for `retry-after` (or the `x-ratelimit-reset-*` value) and the next key is tried. If the
  wait is longer than `GROQ_MAX_WAIT_SECONDS`, the stage stops and unprocessed sources go back to `screened`.
  `x-ratelimit-remaining-tokens/-requests` are honoured *before* sending. 413 shrinks the image batch. 401/403 disables a key.
  A 400 on a strict `json_schema` falls back once to `json_object` with the schema in the prompt.
* All structured calls use strict JSON schema (`ai/schemas.py`). Every property is in `required` and every object has `additionalProperties: false`.

## Stages

0. **harvest** (network, no key): collects from sources we may use: Imgflip's most-captioned blank templates, and
   CC0, PDM, CC BY and CC BY-SA images from Openverse and Wikimedia Commons. Thompson sampling over each (source, search)
   arm's past yield picks where to look. Candidates are scored before download on popularity, relevance, licence
   risk and shape fit, then spread across arms and capped per run and per day. Signals are stored in
   `prescreen.harvest`. Pinterest and Reddit are excluded on purpose:
   [sourcing and selection](../../docs/research/sourcing-and-selection.md). Learned searches (and a capped share of
   18+ humour searches) are tried before occasions and themes, and harvest steps back while HandNavigate has a
   backlog (see *Learning what to collect*).
1. **prescreen** (free): decode (GIF first frame + frame count, video poster via ffmpeg), sharpness/contrast/aspect,
   64-bit pHash, near-duplicate (Hamming ≤ 8 vs recent sources/stickers), takedown fingerprints (sha256, pHash,
   source_url → `taken_down`), optional OCR (eng+hin), `prescreen_score` 0–10. A near-duplicate whose OCR words differ
   clearly from every near match is the same template with a new joke, so it is kept (`prescreen.template_of`). The queue
   order adds a text bonus and a signal bonus. The signal bonus combines the harvest score with the site and topic yield
   over the last 30 days. A collector bonus (`budgets.collector_bonus`, HandNavigate +2) is added after the 0–10 clamp,
   so HandNavigate pictures go first. The image's own score stays in `prescreen.raw_score`, which create uses, so no
   bonus changes publish quality. Prescreen orders work, it does not select (2026-12-09): a dull or low-scoring
   picture is never rejected, its score only ranks it lower. A source ends here only for a takedown match, a duplicate,
   or a technical problem (unreadable, too small or too long and thin for the 512 px square, blank, or a clip with no
   motion).
   **confirm** (`metadata.confirm`, off by default; `metadata.confirm_per_day` 100, 25 a run): a screened picture that already has a complete
   reading from outside the worker (`analysis.metadata.by`) gets one short safety check by the metadata model instead of a new reading
   (`pipeline/confirm.py`). It only tightens. Any doubt, and every photo of a real child, goes to `analyze`.
2. **analyze** (budgeted vision): highest `prescreen_score` first. A copy of a picture already read
   or one that its earlier reading says create will refuse goes to the end of the queue once, whatever the `screening` switches say (`pipeline/copies.py`). The `claim_sources` RPC orders by `collected_at`,
   so this stage claims by score with an optimistic conditional PATCH. Images are downscaled to 1024 px, EXIF stripped,
   and sent as JPEG base64. Output: kind, text, language, category, mood, tags (English + romanized Hindi), ≤3 emojis, nsfw, minors_likely,
   real_person, public_figure, violence_or_gore (`none|mild|graphic`), hate_or_slur, sticker_score, best_recipe, crop,
   caption ideas, a proposed incoming chat line for the reaction, and a **topic** — the specific situation/occasion the
   reaction is for ("monday office", "exam result"), 1–4 words, or `""` for a bare mood. The topic is stored on the
   sticker, and compose reads it with the caption and tags to find the sticker's situation (see *compose*). Also `template`: the name people know a
   meme template by ("distracted boyfriend"), lower case, or `""` (stored in the analysis jsonb; analyses from before
   2026-12-09 have none). Safety fields are mandatory.
   With clips on, an animated source is judged on a **filmstrip**: up to 6 frames sampled evenly across the clip,
   laid out as one numbered grid and sent in a single vision call. Safety fields report the worst frame, and the
   grid's frame count is stored in the analysis jsonb as `frames_analyzed`, so create can record on the sticker
   whether the whole clip was seen.
3. **create**: `policy.screen_source` (the hard rules and the owner's block switches), then recipes. Nothing is
   dropped for being dull: a still the model would skip, or scores below 3, is used as found (*direct*); a blank
   template is always captioned, and while no caption fits it goes back to `analyzed` for another try (it fails after
   3 attempts); an animated source becomes a *clip* while `recipes.clip` is on and is parked as `animated_paused`
   while it is off.
   * *direct*: a meme with text, cropped to subject + text (crops that would cut text are ignored; flat bars are trimmed
     whatever their size, by the lines every frame shares for a clip, and words on a flat margin keep a little of it). No
     overlay. When tesseract read its words well and nearly all of them would be under `settings.sticker_fit.min_letters`
     (5 px of capital height in a 140 px chat sticker; 5.75 px from seven words) it is kept with its analysis as
     `not_a_sticker:small_text`; never a sticker someone submitted, never fewer than four words. With
     `recipes.cutout_default` on, a drawing on plain white is also taken off its paper and gets the white outline.
     So is a picture that needs no words (`recipes.bare_reactions`), as large as the canvas allows.
   * *clip*: at most 3 seconds. Frames with a video player's pause button or progress bar (a screen recording) are cut
     with their fade, a bar that never leaves is cropped off, and otherwise the source is kept as `player_controls`
     (`imaging/player.py`). Bars are trimmed with one crop for the whole clip. `stickerworker remake [ids]` lists the
     live stickers these rules would make again and previews them; `--apply` publishes the new one, puts it in the old
     one's packs and hides the old one (`hidden_reason` `replaced:<why>`), never deleting anything.
   * *caption*: the text model writes short replies that fit the visible reaction and proposed chat line. For each line
     it also returns `place` (`top` for a setup line, the picture being the reaction to it like a meme's top text;
     `bottom` for the reaction or punchline) and `fit` (0-10, how much the line needs this exact picture). It only
     sees trends with a specific phrase already present in the source description, text or tags. The craft gate drops
     lines over 6 words, weak openers ("me when", "when you"), filler ("so true", "lol") and lines that describe the
     picture (naming an animal, "photo", "meme"). A loose fit (`fit` 4 or less, a line that would suit almost any
     picture) loses to a better-fitting line of the same rating, and a two-word ending that recent captions keep
     repeating goes last. A word recent captions lean on (in 12% of the last two days' general captions, once 15 are
     known; glue words and "jab" never count) goes to the writer as `overused_words`, to use only where a line cannot
     do without it. The worker filters recent repeated general captions by category; after the safety judge the
     ranker orders what is left (**Ranking** below) and the first eligible caption per final rating is kept. The
     writer can leave a reaction wordless. Text is white with a
     black outline ≥ 6 px, auto-wrapped and auto-sized, in Anton or Noto Sans Devanagari. A wide picture with room
     gets a `top` line above it and any other line below it. Otherwise the line goes over the asked-for band (for a
     line without a `place`, from caption ideas or an older provider, the band that covers less of the subject), or
     the picture shrinks and the two stack when that band would cover too much of the subject. A picture that already
     has text is never captioned.
     **Three forms** (owner, 9 Dec 2026): the writer gives its general lines in three forms, one each: the reply at
     the bottom, the situation the picture reacts to as top text, and a two-part joke, a `setup` (top text) with the
     punchline in `text`. It leaves a form out when no line in it fits. A third of sources each lean to the best line,
     a top line or a two-part joke (by a hash of the source, so a rerun leans the same way; see **Ranking**). A line
     that repeats one of the prompt's own examples, whole or as one half, is dropped.
     **Two-part jokes**: the craft gate checks each half (6 words at most) and
     both together (10 at most). The setup goes at the top and the punchline at the bottom, both at one font size and
     two lines each at most: around a picture with room, over its top and bottom bands when together they cover at most
     12% of the subject, else the picture shrinks between them. The caption is stored as one line, `setup / punchline`
     (one-line admin input, one-line app label, and search skips the slash), so `stickers.caption`, search, history,
     the AI caption judge and every rule in `policy.py` read the whole joke; `quality_signals.caption_parts` keeps the
     two halves.
     **Template examples**: when the analysis names a `template`, the writer also gets 3 to 5 captions of our own
     published stickers on the same template (read from `stickers.caption`, so an admin's edit counts; best first by
     `quality`, then `quality_score`, then newest) to learn tone and format from, with a rule never to copy them. They are read once per template per run, 18+ lines only go
     to a picture that asks for 18+ lines, each must pass this picture's caption rules, and a writer line that repeats
     one is dropped. With fewer than 3, the prompt is unchanged.
     **Ranking**: the writer's own `fit` mostly follows the order it writes in, so after the safety judge one text call
     (`ai_calls.purpose = rank`, the text model) orders the picture's lines against each other, best first (HUMOR,
     2025: compare captions for the same picture), and names weak ones: lines that would fit almost any reaction
     picture, make no sense, read like a word-for-word translation, or describe the picture. Weak lines go while a line
     it did not call weak is left for the same rating, so a picture never loses its only line. Its order replaces
     `fit` (worn endings still go last), and a source's leaning form wins when it is ranked right after the best line
     and does not end worn where the best line ends fresh. A picture is ranked when one rating has two lines or more;
     when the ranker fails the `fit` order stands (without a ranking the leaning form may score 1 below the best). A
     sticker whose caption won a ranking carries `quality_signals.caption_ranked`.
     **Framing** (23 Dec 2026): a picture beside its caption loses background, never any of the analysis crop, so that it
     fills the space it gets; a line below may sit on the lowest 10% of the picture.
   * *cutout* (extra): rembg subject + 8 px white outline + caption below it, or above it for a `top` line; a two-part
     joke gets its setup above and punchline below.
   * *motion*: pop / shake / zoom-punch / typewriter variants of a strong static sticker (the typewriter types a
     two-part joke's setup, holds a beat, then the punchline).
   * *clip* uses source frames trimmed to ≤ 3 s at 10 fps. The worker checks for visible change before rendering and
     again in the encoded WebP. `quality_signals.motion_origin` records `source_clip` or `still_effect` on animated outputs.
   Every output is checked by `imaging/validate.py`: 512×512 WebP, static ≤ 100 KB, animated ≤ 500 KB, frames ≥ 8 ms,
   ≤ 10 s, complete first frame. Then `policy.decide` returns `published` or `rejected` and sets the rating. Every
   sticker that passes is published to `stickers/<id>.webp`; nothing is made as a draft or held. The quality gate
   (below) only scores. Source clips publish the same way: `quality_signals.clip_fully_analyzed` records whether
   analyze saw a filmstrip of ≥ `MIN_CLIP_FRAMES_ANALYZED` frames or only the poster frame (checking every frame of
   every clip before it publishes is planned). A caption never publishes without the
   caption safety judge's verdict (23 Dec 2026), whoever wrote it: while the judge cannot answer, the picture stays
   `analyzed` with `last_error = caption_safety_waiting`, its attempt handed back, and the run summary counts it
   (`caption_safety_waiting`, `caption_judge_down`). Pictures that need no caption are made meanwhile. Drafts under `sources/clip-review/` come only from runs
   before 2026-12-09. Each row carries sha256, the source pHash (so
   takedowns block re-ingest of the picture), the visible-area `render_phash`, tags, emojis, credit
   `{site,url,author,license}` when available, quality, `quality_score`/`quality_reasons`/`quality_signals` and `ai_generated`.
   `ai_generated` is false only for as-found direct/clip stickers.

   **Quality gate** (`imaging/quality.py` scores, `pipeline/gate.py` records; local, no AI). It never holds a
   sticker (owner decision 2026-12-09). The gate scores the first frame on the canvas, 100 minus penalties:

   | Signal | Reason (penalty) | Threshold |
   |---|---|---|
   | Nothing visible, or an empty flat card | `blank` (capped at 5) | < 2% visible, or flat colour filling ≥ 85% of its box |
   | Visible pixels | `mostly_transparent` (hard, −50) | < 8% of the canvas |
   | Alpha bounding box | `tiny_subject` (hard, −50) | < 12% of the canvas |
   | In a chat (140 px wide): capital height of the words | `small_text` (−0…45) | 9 px down to 4.5 px |
   | In a chat: words on it | `many_words` (−0…25) | 4 up to 14 |
   | The picture without its caption | `small_subject` (−0…30) | 55% down to 12% of the canvas |
   | The analysis crop's share of a picture with words (it is not cropped) | `distant_subject` (−0…20) | 40% down to 8% |
   | A flat gap right across with picture on both sides | `several_panels` (−20) | panels that touch are not seen |
   | A rectangle without our caption, not a cut-out shape | `photo_card` (−8) | fills ≥ 85% of its box |
   | Laplacian variance inside the subject (caption, card border, outline masked; both absolute and ÷ spread² must be low) | `blurry` (−45) / `soft` (−0…20) | < 12 and < 0.008 / < 60 and < 0.04 |
   | Caption box (each one we drew; a two-part joke has two): inside the canvas | `caption_clipped` (hard, −45) | > 1 px outside |
   | Caption light vs dark pixels over WhatsApp's light and dark chat backgrounds | `caption_low_contrast` (hard, −45) | WCAG ratio < 3 |
   | Visible-area pHash vs published/draft stickers from other sources | `near_duplicate` (hard, −50) | ≤ 6 bits |
   | Animation timing | `animation_too_short` (hard, −45) / `animation_few_frames` (−15) / `animation_choppy` (−15) | < 300 ms / 2 frames / middle frames > 250 ms |

   The chat-size rows are new (23 Dec 2026): before them nearly every sticker scored 98 to 100. Their measurements are in
   `quality_signals.chat` (`letters_px`, `words`, `picture`, `subject`, `panels`, and `edges`, which is recorded only),
   what each reason took off in `quality_signals.penalties`. Scores stored earlier have no `chat` and do not compare.
   `letters_px` of a picture used as found comes from tesseract's word boxes; null when it was not read well enough.
   Hard reasons cap the score at 35, so no judge can lift them over `min_score`. Flat-colour subjects get no blur
   verdict. The score, reasons and signals are stored on every sticker, which is published either way. With
   `quality_gate.enabled`, a sticker below `min_score` (60) is counted as `quality_below_min` in the run summary and
   listed in the local report under "Scored below 60/100". With `quality_gate.vision_judge` on as well, borderline
   stickers (no hard reason, score within `judge_band`) go to Groq vision, one strict-JSON call
   (`{score 0-10, issues[]}`) per sticker. That score is blended 50/50 with the local score. When `vision_per_day` is
   spent, or the provider fails, the judge stops for the rest of the run and the local score is recorded.
4. **compose** sorts published stickers into **building packs** (owner decision 2026-12-09, `pipeline/packs.py`).
   Packs fill by count, not by date, so nothing depends on compose running every day.
   * Every published sticker has one **theme**: its situation (the keyword buckets in `grouping.BUCKETS`: "Office Ke
     Dukh", "Chai Pe Charcha", "Gym Ka Junoon", ...; the **topic** `analyze` wrote counts as words of the sticker), else
     one of a short list of feelings (`grouping.FEELINGS`: "Shock Laga", "Savage Replies", "Kuch Samajh Nahi Aaya",
     "Bas Kar Bhai", ...) found in its words and the source's moods (moods every meme has, such as "funny", do not
     count), else its category (`category:movies`). It joins the building pack of its theme in its kind and rating
     (they never mix), or opens it, so every published sticker ends up in a pack. A shared picture, mood, topic or
     famous face no longer joins packs: until 9 Dec they did, and 65 stickers sat in 48 packs with none near full.
   * A draft that never went public follows today's themes: a sticker whose theme is not the pack's leaves it and is
     sorted again, and a draft filed under a retired mood or topic series is archived once empty. A pack that was
     ever public keeps its series and its stickers.
   * A pack takes one sticker per source picture, file and caption. A sticker that would repeat one waits for the
     series' next volume. The stronger render of a shared scene goes in first, and `intent_signature` spreads distinct
     reactions through a pack instead of stacking near-duplicates.
   * A building pack is a draft until `packs.publish_at` (12) of its stickers are published. It then goes public and
     keeps taking similar stickers up to `packs.max_size` (15). The next similar sticker opens the series' next volume
     ("Office Ke Dukh Vol 2").
   * A pack opens with a deterministic title: its theme's title ("Shock Laga", "Office Ke Dukh"), else its category's
     title, with "(Moving)" for animated packs. (Older packs filed under a mood or topic word keep the Hinglish topic
     style, "Monday Office Wali Feeling"; those words are screened like any title.) The small text model is asked for a title only when the pack first goes public, from
     the captions of its actual members. A title that breaks the naming rules (2-5 words, at most 40 characters, no
     catch-all word like Funny/Best/Mix/Pack; `naming.title_ok`) or the policy, a `coherent: false` answer, or a failed
     call keeps the deterministic title. 18+ packs always start with "18+". A pack that went back to draft keeps its
     public title when it returns.
   * With `packs.weekly` on, the first compose run of each IST week (from Sunday 00:00 IST) also publishes every
     building pack holding at least `packs.weekly_min` stickers (6, never below 3). The release is logged in
     `worker_runs` as stage `packs_weekly`, so it happens once a week however often compose runs.
   * A public pack whose published stickers drop below 3 (WhatsApp's minimum) goes back to draft. Stickers that are no
     longer published leave their packs. Packs hidden by reports, taken down or archived are left exactly as they are.
   * The highest-quality member becomes the cover, with a 96×96 tray at `stickers/trays/<pack_id>.png`.
     Editor-authored themes (`pack_themes`) supply their own titles and follow the same counts.
   * Trend-of-the-day ("daily") packs are no longer made. Existing ones are only pruned and never published from
     draft. A stored `packs.series_min` is ignored.
5. **trends**: Google Trends IN (`trending/rss?geo=IN`) and PIB RSS. Only titles, keywords and links are kept, never
   article text or images. Tragedies and protected people are skipped. Fetched trends older than 48 h are deactivated;
   owner topics (`source=owner`) are left to the owner. On the input side, `pipeline/occasions.py` adds a **date-aware
   India occasion calendar** (Diwali, Holi, exam/board season, IPL, monsoon, salary day, Monday, …) plus always-on
   everyday moments: harvest and the collect plan search a seasonal occasion from a short lead-in until just after it,
   ahead of the evergreen themes. No animal searches appear anywhere in the calendar or the built-in themes.

## Content policy (`stickerworker/policy.py`, pure + unit-tested)

Hard rejects: explicit nudity/sex, explicit or slur text, hate, graphic violence, protected people (`protected_people`,
fuzzy + court-order aliases such as "jhakaas", "bhidu", "big b"), a real person with suggestive imagery or a
sexual caption, and minors with any nsfw, any adult/dark/relationship category, or any adult text.
Adult rating applies only to adult category, suggestive cartoon art or an 18+ humour caption, never with minors.
The 18+ humour lane (`vocab.ADULT_STYLES`) is adult *humour* only — double meaning, spicy, flirty, savage, dark — on
clothed art, suggestive never explicit; the suggestive styles (flirty/spicy/double_meaning) never ride on a real person
or anything where minors may appear, while savage/dark may sit on a real person (never a court-protected one). Explicit
words, slurs, real-person sexual jokes and minor-adjacent adult text stay hard-blocked by the policy and the safety judge.
Publish policy (owner decision 2026-12-09): there are no review rounds. A sticker that passes the hard rules is
published. The owner's switches can only block: `celebrities: "block"` rejects a recognised famous person
(`celebrity_blocked`), `politics: "block"` rejects politicians, parties and elections in the picture or the caption
(`politics_blocked`, `politics_caption_blocked`), `adult_lane: false` rejects 18+ stickers (`adult_lane_off`), and
leaving `animals` out of `categories` rejects plain animal sources (`animal_content_off`). A stored `review` mode reads
as `publish`; `auto_publish`, `min_quality`, `require_review_sites` and `recipes.clip_review` are ignored. Quality, the
source site, a famous face, politics, and a clip seen only as its poster frame never park a sticker. The quality gate records how a sticker looks; it holds nothing.

## Find and stage source material

```powershell
python -m stickerworker source-search "holi celebration" --limit 5
python -m stickerworker source-search "cricket celebration" --media video
python -m stickerworker stage-commons 'File:Holi Celebration 2013.jpg' --out demo-in --topic 'holi reactions'
python -m stickerworker run --local demo-in --out out
```

The image search returns separate Commons and Openverse results. Video file search uses Commons. Results link to the
original page and include creator and license metadata when supplied. Check the file page and the intended reuse before
staging. Commons can stage a supported original up to 10 MiB with a sidecar for `source_url`, `page_url`, `author`,
`license`, and `topic_hint`. Repeating the stage command preserves the existing inbox entry. Openverse is a discovery
index. Verify the license at the original source and use the same intake sidecar for files obtained from that source.
[Commons Imageinfo](https://www.mediawiki.org/wiki/API:Imageinfo) · [Openverse license guidance](https://openverse.org/about/)

## How HandNavigate posts images

HandNavigate (desktop) exports a folder of downloads. Each file may have a sidecar `<file>.json` or `<stem>.json`
with `source_url`, `page_url`, `author`, `license`, `topic_hint`, `site`. Then:

```powershell
$env:SUPABASE_URL="https://<project>.supabase.co"; $env:SUPABASE_SERVICE_ROLE_KEY="<from .env, never committed>"
.venv\Scripts\python -m stickerworker intake D:\HandNavigate\exports\2026-11-05 --site pinterest --collector handnavigate
```

Originals go to the private `sources` bucket at `<site>/<sha[:2]>/<sha>.<ext>`. File type comes from magic bytes,
and files that are duplicates (sha256) or match a takedown are skipped. The scheduled worker picks the rows up on its next run.

## CI (`.github/workflows/worker.yml`)

Push/PR touching `backend/worker/**` runs pytest. A schedule (every 30 min) and manual dispatch run the stages.
Concurrency is one at a time. Secrets: `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `GROQ_API_KEYS`. Model ids
can be overridden with repository variables. Without the Supabase secrets the job exits 0 with a notice. Without Groq keys,
analyze is skipped. OCR/ffmpeg are installed only when the queue has media work.

## Layout

`ai/` (Groq client, prompts, schemas, FakeAI) · `imaging/` (decode, metrics, layout, text, compose, motion, clip,
encode, validate, quality, cutout, ocr) · `pipeline/` (stages, runner, captions, recipes, gate, packs, trends, intake) ·
`store/` (protocol, Supabase, Local, DryRun) · `policy.py`, `lexicon.py`, `analysis.py`, `settings.py`, `config.py`.
Fonts (SIL OFL 1.1, licence files alongside), downloaded from `github.com/google/fonts` (`main`, 2026-11-05):

| File | Source path | sha256 |
|---|---|---|
| `Anton-Regular.ttf` | `ofl/anton/Anton-Regular.ttf` | `a4ba3a92350ebb031da0cb47630ac49eb265082ca1bc0450442f4a83ab947cab` |
| `NotoSansDevanagari-Variable.ttf` | `ofl/notosansdevanagari/NotoSansDevanagari[wdth,wght].ttf` (renamed) | `14ec4af41f27482216d1c2229f417ff9b1425e1babb014e57d1d40d03229853e` |

## Real video stickers and the video/risk harvest lanes (2026-12-03)

Owner decision 2026-12-03: genuine video stickers from motion, and more image/GIF/short-video sources. The old
`motion` recipe (a zoom/pop on a *still*) stays **off** — the owner dislikes the fake "growing image". The `clip`
recipe is now **on by default** (`settings.recipes = {"motion": false, "clip": true, "clip_review": "auto"}`;
migration `20261203000001_enable_clip_recipe.sql` turns clips on and `20261203000002_clip_review_and_no_animals.sql`
adds `clip_review` and removes `animals`, both additively). `clip_review` is ignored since 2026-12-09.

### How a real clip becomes an animated sticker

1. **harvest** stages genuine animated material (GIF / animated WebP / MP4 / WebM), see the lanes below.
2. **prescreen** judges the **motion**, not a poster frame. For an animated source it samples a few frames
   (`imaging/clip.has_any_motion`, a lenient max-pixel-delta probe) and records `prescreen.motion`. A still that was
   exported as a GIF/video (no change at all) is rejected here (`no_visible_motion`) so it never spends vision budget.
3. **analyze** labels a **filmstrip** of the clip (up to 6 frames sampled in time order, one vision call): kind,
   category, recipe, and safety over the worst frame. It stores `frames_analyzed` in the analysis jsonb.
4. **create** runs the `clip` recipe (`pipeline/create._clip`): `imaging/clip.clip_frames` takes a 1–3 s beat,
   resamples to 10 fps (`imaging/clip.FPS`), moves past blank/fade-in frames to a complete first frame, fits every
   frame the same way onto the 512×512 canvas, and optionally drops a caption below (a two-part joke's setup goes
   above the clip). It rechecks the stricter
   preview-size motion (`has_visible_motion`) before and after encoding, so a sticker that does not actually move is
   dropped (`clip_no_visible_motion`). New silent animated WebP renders must fit 500 KB. Dense clips that cannot fit
   after compression and frame thinning fail rendering. Legacy files over the WhatsApp ceiling may still be
   inspected, and the pack composer excludes them.
5. Source clips are not AI-generated; `quality_signals.motion_origin = "source_clip"` records their origin. Since
   2026-12-09 every source clip that passes the safety rules publishes to `stickers/<id>.webp`, whatever
   `clip_review` says. `quality_signals.clip_fully_analyzed` is true when step 3 saw a filmstrip of at least
   `MIN_CLIP_FRAMES_ANALYZED` frames, and false for a clip seen only as a poster frame or a thin clip. Checking every
   frame of every clip before it publishes is planned.

Offline check: `python -m stickerworker run --local <folder with a GIF/MP4/WebM> --out out` renders a real clip to a
validated animated WebP (see `tests/test_render.py::test_real_gif_clip_becomes_a_moving_animated_sticker` and
`tests/test_create.py::test_source_clip_requires_visible_motion_and_records_its_origin`). ffmpeg is used for MP4/WebM
(system ffmpeg, else the `imageio-ffmpeg` binary); CI installs ffmpeg when the queue has media work.

### Harvest lanes

`settings.harvest` now carries two extra keys (read from the defaults when the live row omits them, so no migration
is needed for them):

| Key | Default | Notes |
|---|---|---|
| `video` | `true` | Keyless **Wikimedia Commons WebM** arm: short, credited clips for the `clip` recipe, capped at ~15 s and ~8 MB before download so only brief beats are staged. Stored under `site = "wikimedia_video"`. |
| `risk_sources` | `["imgur"]` | The **take-risk lane** (owner accepts the ToS/takedown risk). Each source is credited as found and takedown-checked, exactly like the permitted lane. An explicit `[]` switches the lane off. |

Risk-lane providers (`pipeline/harvest.py`):

| Source | Reach from here | Needs | Feeds |
|---|---|---|---|
| `imgur` | **needs a key** (the keyless search JSON answers HTTP 429 "over capacity" to every client since Dec 2026) | `IMGUR_CLIENT_ID` (official API v3) | images + animated posts as MP4 (clip recipe). On by default; inert until the key is set. |
| `reddit` | **blocked** (403 for anonymous hosts) | a host Reddit will serve | images/GIFs. Ships inert, off by default — only runs where it can reach Reddit (recorded as `risk_inert_reddit`). |
| `giphy` | not probed (keyed) | `GIPHY_API_KEY` | MP4 renditions (clip recipe). Inert and off by default (GIPHY discourages storing copies). |

A keyed provider without its key is dropped before any request (`risk_inert_<source>: 1` with
`risk_inert_reason_<source>: "needs_key:<VAR>"`). One that cannot reach its host or is refused (401/403/429) raises
`RiskSourceUnavailable` once and is skipped for the rest of the run, with the reason recorded; any other failure
counts `provider_error_<source>` with `provider_error_reason_<source>`. Nothing here crashes the run. Per-run /
per-day caps, the known-URL skip and the no-download dry-run behaviour apply to every lane. See
`docs/research/sourcing-and-selection.md`.

## Learning what to collect (2026-12-08)

Owner ask (8 Dec): learn what to download, stills and GIF/video, from the stickers already made; put HandNavigate's
Pinterest images ahead of the worker's own harvest; push the 18+ humour lane (adult, dark and savage comedy on
clothed people) and video stickers that work. No model is trained and no migration is needed: the signals are counts
and labels already in `source_images` and `stickers`, and every new setting is read from its default when the live
row omits it.

### Taste profile (`pipeline/taste.py`)

Built once per `plan` and `harvest` run from `source_signals` (last 45 days, ≤ 4,000 rows; only the analysis *topic*
leaves the jsonb, `topic:analysis->>topic`) and `published_stickers` (≤ 500). A store error never stops a stage: the
profile falls back to the seed searches.

- **Yield** per (collector, site, topic): `used` against rejected/failed/taken_down, smoothed with a Beta prior of
  strength 4 centred on the collector's own rate and ranked by mean − 1 sd, so 2/2 never outranks 34/40 and a new
  HandNavigate topic starts near HandNavigate's rate.
- **Avoid list**: topics with ≥ 10 finished sources (all sites together) and a neutral-prior yield ≤ 0.15 (travel
  0/40, architecture 0/40, food 1/20). Plan and harvest skip them unless the owner named them.
- **What worked**: situations (analysis/sticker topic), categories, moods and recurring tags (on ≥ 3 items) of used
  sources and published stickers, weighted by recency (half-life 14 days; a published sticker counts 1.5×, a source
  and its sticker count once). They become still searches (`<situation> meme`, `office memes india`,
  `<mood> reaction meme`) and motion searches (`<situation> reaction gif`, animated successes first). Topics that
  already convert well ("dank memes" 20/20) lead.
- **18+ humour searches** (adult lane on): learned from adult/dark stickers and sources as `<flavour> <situation>
  meme` (dark humour, double meaning, savage), then fixed seeds used until there is evidence ("dark humour meme",
  "savage reply meme", "double meaning meme hindi", "adult comedy reaction", "dark comedy meme", "savage roast meme",
  "adult humour meme india", "sarcastic reply meme hindi"; motion: "savage / dark humour / awkward reaction gif").
  Evidence that may show a child never counts.
- **Every search passes `taste.query_problem`**: never a protected person (name, alias or any part of the name),
  explicit words or slurs, child/school words, body words or "18+", animal words while `animals` is off, or a
  generic topic without a sticker cue. An 18+ search also never names a person, a family member, anyone young or a
  gender, and suggestive words ("double meaning") are allowed only in 18+ searches. "funny animals" (58/60) is
  therefore not searched while animals are off. These rules only steer collection; `policy.py` still judges every
  picture and caption, unchanged.

### Daily HandNavigate plan (`plan`)

`collection_queue` rows keep their shape (`plan_date, topics, sources, image_limit, created_by, note`). Topic order:

1. `collect.owner_topics`, as written;
2. up to `collect.learned` learned still searches, with `collect.adult_share` of the day's topic slots as 18+ humour
   searches spread between them (adult lane on only);
3. trends that read as a sticker situation (a festival, a release, Monday, salary day, a viral moment). Person names,
   lottery/result notices and fixtures/scores are dropped and counted (`trend_dropped_<reason>`); the owner's own
   trends are never filtered;
4. date-aware occasions, then the evergreen searches.

The run summary adds `learned` and `adult` (topics queued from each list), `avoided` and `avoid` (first 10).

### Harvest

- **Tiers**: Imgflip, owner topics, learned still searches (`harvest.learned`; Openverse, Commons, Imgur) and learned
  motion searches (only on the motion providers: Commons WebM, Imgur, GIPHY; the WebM arm searches Commons without
  the word "gif") come first; occasions and the built-in themes second. Thompson sampling orders each tier; the
  first tier gets up to 6 of the 8 calls a run and the second keeps at least 2.
- **18+ cap**: at most `round(harvest.adult_share × 8)` calls a run on 18+ searches (2 by default, 0 with the lane off).
- **HandNavigate first**: while `harvest.backlog_pause` (20) or more HandNavigate sources wait in
  new/screened/analyzing, a run fetches at most 2 clips (`stepped_back: motion_only`; stills come from HandNavigate)
  or skips (`skipped: handnavigate_backlog`). A smaller backlog shrinks the quota in proportion
  (`stepped_back: shrunk`). `0` turns the step-back off.
- Summary counters: `taste_evidence`, `arms_learned`, `arms_adult`, `backlog`, `quota`, `stepped_back`.

### Analyze order and 18+ captions

- **Collector bonus** (`budgets.collector_bonus`): see *prescreen*. A HandNavigate picture is analyzed before a
  harvest picture of the same quality; the bonus can take the ranking score past 10, never the publish quality.
- **18+ caption share** (`publish_policy.adult_caption_share`, 0.5): an everyday humour source (reactions, funny,
  memes, hinglish, office, movies, old movies; not a public figure) also asks the writer for two 18+ humour lines, for
  this share of sources, picked by a hash of the source so a rerun asks the same. adult/dark/relationship sources and
  sources from an 18+ search (dark humour, double meaning, adult comedy: `create.adult_topic`, rating floored to
  adult) always ask. Never with minors; real people only get the savage/dark styles. Every line still passes
  `policy.screen_caption`, the craft gate and the safety judge; at most one adult variant is kept per source.
- **Clips** render one animated sticker per chosen caption, so an 18+ line becomes its own animated sticker next to
  the general one.

### Imgur (`provider_error_imgur: 2-3` on every run)

The keyless search JSON (`imgur.com/search/score/all.json`) now answers **HTTP 429 "Imgur is temporarily over
capacity"** to every request (it answered 200 on 3 Dec), and the API without a key answers 401. The adapter now uses
the official API v3 (`api.imgur.com/3/gallery/search`, `Authorization: Client-ID $IMGUR_CLIENT_ID`). Without the key
imgur is inert before any request (`risk_inert_reason_imgur: "needs_key:IMGUR_CLIENT_ID"`); 401/403/429 makes it
inert for the rest of the run after one request (`key_rejected:HTTP 401`, `rate_limited:HTTP 429`); any other failure
is `provider_error_imgur` with `provider_error_reason_imgur`. NSFW posts, multi-image albums and links outside
`i.imgur.com` are never staged; animated posts are staged as their MP4 rendition.

### Owner follow-ups

- Register an Imgur app, add `IMGUR_CLIENT_ID` as a CI secret and pass it in the `env:` of
  `.github/workflows/worker.yml` (with `GIPHY_API_KEY` if GIPHY is switched on). Check Imgur's API terms for
  commercial use first; AGENTS.md: no paid service without owner approval.
- HandNavigate does not read `collection_queue` yet, so the plan's new order reaches Pinterest only once it does.
