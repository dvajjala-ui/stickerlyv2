# StickerDock AI worker (`stickerworker`)

Turns collected images into WhatsApp-ready stickers and packs for the StickerDock v2 app.
Python 3.12; dependencies: httpx, Pillow, imagehash, numpy (optional extras: `ocr`, `cutout`).

```
source_images: new ─prescreen─▶ screened ─analyze─▶ analyzed ─create─▶ used   (stickers rows + files)
                    ├▶ rejected (too small, blank, duplicate)   └▶ rejected (policy)
                    └▶ taken_down (fingerprint match)
each sticker create makes: validate ─▶ policy ─┬▶ quality gate ─┬▶ published ─compose─▶ packs / pack_items
                                               │   (0-100)      └▶ held (score < min_score; an admin approves)
                                               ├▶ draft (review; score recorded)
                                               └▶ rejected (not stored)
trends ◀─trends─ Google Trends IN RSS + PIB RSS (titles/keywords/links only) + owner topics
```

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
`adult_nonveg_*`, `cutout_*` and `*_office_*` exercise each path (`ugly_*` fails the optional quality judge).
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
| `source-search TOPIC [--provider all\|wikimedia\|openverse] [--media image\|video] [--limit N]` | Find candidates on Commons and Openverse using public APIs. |
| `stage-commons TITLE --out DIR [--topic TEXT]` | Stage one selected Commons original and its provenance in a local inbox. |
| `pending [--github-output]` | Print queue counts; CI uses it to skip installing OCR/ffmpeg when idle. |

Exit codes: `0` ok (also when budgets or rate limits stopped a stage early), `1` a stage crashed (see `worker_runs`), `2` configuration error.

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
| `REMBG_MODEL` | `isnet-general-use` | Only `isnet-general-use` or `birefnet-general` are accepted. rembg's default model is never used. |
| `STICKERWORKER_OUT` | `backend/worker/out` | Output folder for `--local` / `--dry-run`. |
| `IMGUR_CLIENT_ID` | none | Imgur API v3 Client-ID for the `imgur` risk lane. Without it imgur is inert before any request (`risk_inert_reason_imgur = needs_key:IMGUR_CLIENT_ID`). CI secret / local `.env` only. |
| `GIPHY_API_KEY` | none | For the `giphy` risk lane (off by default). Inert without it. |

## Owner settings (`settings` table)

Rows are JSON. `settings.py` defines the worker defaults when a setting is missing.

| Key | Default | Notes |
|---|---|---|
| `publish_policy` | `{"auto_publish": true, "min_quality": 0, "adult_lane": true, "celebrities": "publish", "require_review_sites": [], "adult_caption_share": 0.5}` | See *Content policy*. Hands-off by default: every sticker that passes `policy.py` publishes. `min_quality` (0–10) uses the AI sticker score; below it a sticker is a `draft` (a missing or invalid value means 0). `adult_caption_share` (0–1): the share of everyday humour sources whose caption run also asks for 18+ humour lines (see *Learning what to collect*). |
| `moderation` | `{"auto_hide_reports": 5}` | Read by the database, not the worker: a published sticker/pack with open reports from this many distinct reporters is set to `hidden` until an admin restores it (`0` = off). Compose leaves a hidden pack alone. See `docs/COMMUNITY_MODERATION.md`. |
| `budgets` | `{"vision_per_day": 60, "text_per_day": 400, "image_gen_per_day": 0, "max_new_stickers_per_day": 120, "collector_bonus": {"handnavigate": 2.0}}` | Daily caps (IST). Held stickers count towards `max_new_stickers_per_day`. `collector_bonus`: analyze-queue ranking points per collector (−5…5), never publish quality; `{}` switches it off. |
| `quality_gate` | `{"enabled": false, "min_score": 60, "vision_judge": false, "judge_band": 20}` | `min_score` 0–100: below it a sticker that would publish is `held`. `enabled: false` records scores but never holds. `vision_judge` asks Groq vision about stickers scoring within `judge_band` of `min_score` (`100` = every sticker without a hard problem). It costs one `vision_per_day` image per sticker. Keep it off on the free tier (~60 images a day). |
| `categories` | `{"enabled": [14 categories]}` | Allowed analysis categories, in order. `animals` is off by default (owner decision 2026-12-03): a plain animal source is rejected at create (`animal_content_off`) while it stays off. |
| `recipes` | `{"motion": false, "clip": true, "clip_review": "auto"}` | `clip` processes GIF, animated WebP, MP4, and WebM. `motion` creates the older effects from still images (off). `clip_review`: `auto` lets a clip whose whole length was safety-checked (a filmstrip, see *analyze*) publish like any sticker; `always` keeps every source clip in private review. |
| `packs` | `{"series_min": 8}` | `series_min` (3–30) is how many published stickers a series/theme pack needs before it auto-publishes, and the floor a theme pack is demoted below. Default 8 (owner's choice; WhatsApp allows 3–30 per pack). Lower it to ship smaller packs sooner. |
| `pack_themes` | `[]` | Optional editorial lists of eligible stickers for themed series. |
| `harvest` | `{"enabled": true, "daily_images": 30, "per_run": 6, "sources": ["imgflip", "openverse", "wikimedia"], "topics": [], "video": true, "risk_sources": ["imgur"], "learned": 4, "adult_share": 0.25, "backlog_pause": 20}` | The worker's own collector (see *Harvest*). `topics` are your searches; they and up to `learned` (0–8) searches from the taste profile are tried before the date-aware seasonal occasions (`pipeline/occasions.py`) and the built-in themes. `adult_share` (0–1) caps the share of a run's provider calls on 18+ humour searches. Harvest steps back while `backlog_pause` (0 = never) HandNavigate sources wait. Only these three permitted sources are accepted (`video`/`risk_sources`: *Harvest lanes*). No animal searches ship in the built-in themes (owner: no animal stickers). |
| `collect` | `{"enabled": false, "daily_images": 100, "job_size": 25, "topics_per_job": 3, "sources": ["pinterest", "reddit", "imgflip", "flickr"], "owner_topics": [], "learned": 6, "adult_share": 0.33}` | The daily HandNavigate plan (`plan` stage, writes `collection_queue`). `learned` (0–20) learned topics a day; `adult_share` (0–1) of the day's topic slots are 18+ humour searches while the adult lane is on. |

### Try a themed pack offline

Initialize the local catalog with the theme and an empty list of approved IDs. Set `recipes` before the first run when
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
The worker chooses up to twelve distinct entries per format, filters repeat sources, files and captions, and excludes
the still-image effects. Under `auto_publish`, a theme pack publishes at eight and returns to draft below eight.
General stickers in a themed category can appear as singles. Categories outside the configured themes still use
the usual series. Use an empty `sticker_ids` list to withdraw a theme's membership.

For a connected catalog use **Settings → Themed packs** in the [admin](../../admin/README.md#themed-packs-and-animated-clips).
An approved list changes on the next compose run. An offline source clip stays in the local review gallery as a draft.

## Budgets and the Groq client

* `settings.budgets.vision_per_day` counts **images** per IST day. Usage = sources analyzed today + vision calls that
  returned HTTP 200 but unusable output + quality-judge calls (`ai_calls.purpose = quality_judge`, one image each,
  HTTP 200 whether usable or not). `text_per_day` counts text requests that returned HTTP 200
  (`caption`, `judge`, `pack_title`, `trend`). Usage is read from the ledger at start and tracked in-process.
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
   bonus changes publish quality.
2. **analyze** (budgeted vision): highest `prescreen_score` first. The `claim_sources` RPC orders by `collected_at`,
   so this stage claims by score with an optimistic conditional PATCH. Images are downscaled to 1024 px, EXIF stripped,
   and sent as JPEG base64. Output: kind, text, language, category, mood, tags (English + romanized Hindi), ≤3 emojis, nsfw, minors_likely,
   real_person, public_figure, violence_or_gore (`none|mild|graphic`), hate_or_slur, sticker_score, best_recipe, crop,
   caption ideas, a proposed incoming chat line for the reaction, and a **topic** — the specific situation/occasion the
   reaction is for ("monday office", "exam result"), 1–4 words, or `""` for a bare mood. The topic is stored on the
   sticker and drives topic-first pack grouping (see *compose*). Safety fields are mandatory.
   With clips on, an animated source is judged on a **filmstrip**: up to 6 frames sampled evenly across the clip,
   laid out as one numbered grid and sent in a single vision call. Safety fields report the worst frame, and the
   grid's frame count is stored in the analysis jsonb as `frames_analyzed` so create knows the whole clip was seen.
3. **create**: `policy.screen_source`, then recipes:
   * *direct*: a meme with text, cropped to subject + text (crops that would cut text are ignored, flat borders trimmed). No overlay.
   * *caption*: the text model ranks short replies that fit the visible reaction and proposed chat line. It only sees trends
     with a specific phrase already present in the source description, text or tags. The worker filters recent repeated
     general captions by category and keeps the first eligible caption per final rating after the safety judge. The writer
     can leave a reaction wordless. Text is white with a black outline ≥ 6 px, auto-wrapped and auto-sized,
     in Anton or Noto Sans Devanagari. It goes below wide pictures, or top/bottom on whichever band covers less of the subject.
     A picture that already has text is never captioned.
   * *cutout* (extra): rembg subject + 8 px white outline + caption.
   * *motion*: pop / shake / zoom-punch / typewriter variants of a strong static sticker.
   * *clip* uses source frames trimmed to ≤ 3 s at 10 fps. The worker checks for visible change before rendering and
     again in the encoded WebP. `quality_signals.motion_origin` records `source_clip` or `still_effect` on animated outputs.
   Every output is checked by `imaging/validate.py`: 512×512 WebP, static ≤ 100 KB, animated ≤ 500 KB, frames ≥ 8 ms,
   ≤ 10 s, complete first frame. Then `policy.decide` sets status/rating. The quality gate (below) may turn
   `published` into `held`. A source clip whose whole length was safety-checked (`recipes.clip_review = "auto"` and
   analyze saw a filmstrip of ≥ `MIN_CLIP_FRAMES_ANALYZED` frames) takes the normal path and may publish to
   `stickers/<id>.webp`. Otherwise — `clip_review = "always"`, or an analysis that only saw the poster frame — it
   goes to `sources/clip-review/<id>.webp` and stays a draft until the admin reviews every part of the animation.
   Other outputs use `stickers/<id>.webp`. Each row carries sha256, the source pHash (so
   takedowns block re-ingest of the picture), the visible-area `render_phash`, tags, emojis, credit
   `{site,url,author,license}` when available, quality, `quality_score`/`quality_reasons`/`quality_signals` and `ai_generated`.
   `ai_generated` is false only for as-found direct/clip stickers.

   **Quality gate** (`imaging/quality.py` scores, `pipeline/gate.py` decides; local, no AI). The gate scores the
   first frame on the canvas, 100 minus penalties:

   | Signal | Reason (penalty) | Threshold |
   |---|---|---|
   | Nothing visible, or an empty flat card | `blank` (capped at 5) | < 2% visible, or flat colour filling ≥ 85% of its box |
   | Visible pixels | `mostly_transparent` (hard, −50) | < 8% of the canvas |
   | Alpha bounding box | `tiny_subject` (hard, −50) / `small_subject` (−0…20) | < 12% / 12–30% of the canvas |
   | Laplacian variance inside the subject (caption, card border, outline masked; both absolute and ÷ spread² must be low) | `blurry` (−45) / `soft` (−0…20) | < 12 and < 0.008 / < 60 and < 0.04 |
   | Caption box (when we drew one): inside the canvas | `caption_clipped` (hard, −45) | > 1 px outside |
   | Caption light vs dark pixels over WhatsApp's light and dark chat backgrounds | `caption_low_contrast` (hard, −45) | WCAG ratio < 3 |
   | Visible-area pHash vs published/draft stickers from other sources | `near_duplicate` (hard, −50) | ≤ 6 bits |
   | Animation timing | `animation_too_short` (hard, −45) / `animation_few_frames` (−15) / `animation_choppy` (−15) | < 300 ms / 2 frames / middle frames > 250 ms |

   Hard reasons cap the score at 35, so no judge can lift them over `min_score`. Flat-colour subjects get no blur
   verdict. A sticker the policy would publish but that scores below `quality_gate.min_score` (60) becomes `held`.
   Its `review_note` reads like `quality_gate:55<60:blurry`. Discover excludes held stickers and the worker skips them
   when composing packs. An admin approves one by setting `status = 'published'`, and the
   next `compose` packs it. With `quality_gate.vision_judge` on, borderline stickers (no hard reason, score within
   `judge_band`) go to Groq vision, one strict-JSON call (`{score 0-10, issues[]}`) per sticker. That score is
   blended 50/50 with the local score. When `vision_per_day` is spent, or the provider fails, the judge stops for
   the rest of the run and the local score decides.
4. **compose** builds series grouped **topic-first, then by theme / reaction intent** (`grouping.py`), not just
   category, so a pack is a coherent set ("Monday Office Wali Feeling", "Office Ke Dukh", "Chai Pe Charcha") instead of
   an interchangeable "Meme Mania". The group key tries, in order: a shared embedding group (CLIP seam), the sticker's
   **topic** (the specific situation `analyze` wrote, e.g. "monday office" → series `topic:monday-office`), a
   deterministic keyword/reaction bucket over tags + caption + description (+ source mood), then the bare category.
   Only a **topic or a reaction bucket is "specific" enough to earn a pack** (`is_specific_group`): a sticker that falls
   back to its bare category stays an unpacked single, so no generic category bundle ships. `intent_signature` spreads
   distinct reactions from the keyword buckets independently of the grouping, so a topic pack still rotates intents
   instead of stacking near-duplicates, and the composer prefers the stronger render of a shared scene/source. Series
   publish at `packs.series_min` stickers (default 8) and open another volume at 12; kind and rating never mix.
   Daily drops publish at 6 and cap at 12. A daily candidate needs an assigned trend ID or a specific title or phrase in
   its own caption, description or tags. Only published stickers qualify. The highest-quality member becomes the cover,
   with a 96×96 tray at `stickers/trays/<pack_id>.png`. The small text model names a series from its **actual members**
   (their captions) and is also the **coherence check**: it may answer `coherent: false` ("these do not share one
   situation"), and the composer then builds no pack and leaves the members in the pool. A title that breaks the naming
   rules (2–5 words, ≤40 chars, no catch-all word like Funny/Best/Mix/Pack; `naming.title_ok`) or policy falls back to
   a deterministic Hinglish/topic name. Editor-authored themes supply their own titles.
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
Publish policy: published unless `auto_publish` is off, quality < `min_quality`, the site is in
`require_review_sites`, `celebrities` is `review`, or a caption could not be judged. Any of those makes a `draft`.
After the policy, the quality gate holds technically weak stickers (`held`). It judges how a sticker looks, not taste.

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
adds `clip_review` and removes `animals`, both additively).

### How a real clip becomes an animated sticker

1. **harvest** stages genuine animated material (GIF / animated WebP / MP4 / WebM), see the lanes below.
2. **prescreen** judges the **motion**, not a poster frame. For an animated source it samples a few frames
   (`imaging/clip.has_any_motion`, a lenient max-pixel-delta probe) and records `prescreen.motion`. A still that was
   exported as a GIF/video (no change at all) is rejected here (`no_visible_motion`) so it never spends vision budget.
3. **analyze** labels a **filmstrip** of the clip (up to 6 frames sampled in time order, one vision call): kind,
   category, recipe, and safety over the worst frame. It stores `frames_analyzed` in the analysis jsonb.
4. **create** runs the `clip` recipe (`pipeline/create._clip`): `imaging/clip.clip_frames` takes a 1–3 s beat,
   resamples to 10 fps (`imaging/clip.FPS`), moves past blank/fade-in frames to a complete first frame, fits every
   frame the same way onto the 512×512 canvas, and optionally drops a caption below. It rechecks the stricter
   preview-size motion (`has_visible_motion`) before and after encoding, so a sticker that does not actually move is
   dropped (`clip_no_visible_motion`). The silent animated WebP targets < 500 KB and falls back to the 1 MB ceiling
   the app now accepts (`imaging/encode.ANIMATED_MAX`; `imaging/validate.py` accepts ≤ 1 MB, `over_1mb` above it).
5. Source clips are not AI-generated; `quality_signals.motion_origin = "source_clip"` records their origin. With
   `clip_review = "auto"` (default), a clip whose whole length was safety-checked in step 3 (`frames_analyzed ≥
   MIN_CLIP_FRAMES_ANALYZED`) takes the normal policy/gate path and may publish to `stickers/<id>.webp`. A clip
   seen only as a poster frame, a thin clip, or any clip when `clip_review = "always"`, instead goes to the
   private `sources/clip-review/<id>.webp` as a **draft** and waits for an admin to review the whole animation.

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
