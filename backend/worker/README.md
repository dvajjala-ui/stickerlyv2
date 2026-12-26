# The sticker factory (`stickerworker`)

Turns collected pictures into WhatsApp stickers and packs, in Python 3.12. What works and what is open:
[status/factory.md](../../docs/status/factory.md). What a good sticker is:
[STICKER_RULES.md](../../docs/STICKER_RULES.md). Which file does what:
[structure/factory.md](../../tools/split/structure/factory.md), or `STRUCTURE.md` in the factory's own repository.

```
source_images: new ─prescreen─▶ screened ─analyze─▶ analyzed ─create─▶ used   (a row in stickers and its file)
                    ├▶ rejected (copy, unusable)         ├▶ rejected (breaks a rule, or is no sticker)
                    └▶ taken_down (a takedown matches)   └▶ failed (unreadable, or 3 tries used)
stickers: published ─compose─▶ building pack ─▶ public pack
```

Nobody reviews by hand. A sticker is published when it passes the hard rules (`policy.py`), is a sticker and not just
a picture (`settings.sticker_fit`), is not the same as a live one, and the sticker judge would send it (only with a
judge key). What is kept back keeps its analysis; nothing is deleted. `held` and `draft` stickers come from old runs
and stay as they are.

## Setup

```powershell
# from backend/worker, with Python 3.12
python -m venv .venv
.venv\Scripts\python -m pip install -e ".[dev]"          # add ,ocr or ,cutout as needed
.venv\Scripts\python -m pytest -q                         # no network, no keys
```

- The owner's PC has no `python` command. There the first line is
  `& "D:\5. GitUploaded\stickerlyv2\backend\worker\.venv\Scripts\python.exe" -m venv .venv`.
- On Linux: `pip install ".[ocr]"`, then
  `bash tools/apt-install.sh tesseract-ocr tesseract-ocr-eng tesseract-ocr-hin ffmpeg libfribidi0`. MP4 and WebM need
  ffmpeg: the system's, or the `imageio-ffmpeg` package.
- Hindi letters join correctly only when Pillow finds FriBiDi
  (`python -c "from PIL import features; print(features.check_feature('raqm'))"`). Without it, as on plain Windows,
  `create` drops captions in Devanagari. Hinglish in Latin letters is not affected.

## Run offline (no keys, no cloud)

```powershell
.venv\Scripts\python -m stickerworker run --stage all --local C:\path\to\images
# results: out\index.html (gallery), out\report.json, out\local.sqlite3, out\storage\stickers\*.webp
```

`--local DIR` loads the folder into a local store (SQLite and files in `backend/worker/out/`, not in Git). Trends,
harvest, metadata, art, caption vectors and the sticker judge don't run.

- Without `GROQ_API_KEYS` a pretend AI (`FakeAI`) labels pictures by words in the file name: `meme_text_*`, `baby_*`,
  `explicit_*`, `amitabh_bachchan_*`, `adult_nonveg_*`, `cutout_*`, `*_office_*`, and `ugly_*` (a low score from the
  vision judge).
- **Every command reads the repository's `.env` by itself** (a real environment variable wins, an empty line counts as
  not set). With `GROQ_API_KEYS` in it, a local run calls the real models and uses the day's allowance, but still writes
  only locally. Set `STICKERWORKER_NO_DOTENV=1` to stay offline.
- A demo folder:
  `.venv\Scripts\python -c "from pathlib import Path; import sys; sys.path.insert(0,'tests'); from samples import write_sample_folder; write_sample_folder(Path('demo-in'))"`
- A themed pack: save the setting, run with `--local demo-in --out out`, put the ids you like from `out/report.json`
  into `sticker_ids`, save it again and run the same with `--stage compose`:
  `.venv\Scripts\python -c "from pathlib import Path; from stickerworker.store import LocalStore; LocalStore(Path('out')).set_setting('pack_themes', [{'id': 'cute-kids', 'category': 'baby', 'title': 'Cute Kids', 'sticker_ids': []}])"`

`--dry-run` works with any store and only reads. Planned writes are counted in the summary, finished files go to
`dry-run/` in the output folder, and FakeAI is used, so no AI budget is spent.

## Commands

`python -m stickerworker` and:

| Command | What it does |
|---|---|
| `run --stage all\|<stage> [--limit N] [--dry-run] [--local DIR] [--out DIR]` | Runs the [stages](#stages). `--limit`: most pictures per queue stage; without it prescreen 50, analyze 6, create 20 (1,000 each with `--local`) |
| `status` | The live queue, what is published and today's AI use |
| `pending [--github-output]` | Queue counts; GitHub uses them to decide about a follow-up run |
| `intake DIR [--site upload] [--collector handnavigate] [--topic TEXT] [--dry-run]` | Puts a folder of pictures into the live queue |
| `creator-intake [--limit 1..50]` | Takes in stickers people sent from the app (10 a run): refuses copies and takedowns, stores each again as a still 512 x 512 WebP of at most 100 KB and queues it for a normal reading |
| `owner-intake [--limit 1..100]` | Checks and publishes packs the owner uploaded in the admin (10 files a run), byte for byte or not at all. Off until `settings.owner_packs.enabled` |
| `source-search TOPIC [--media image\|video] [--provider all\|wikimedia\|openverse] [--limit 1..10]` | Finds candidates on Commons and Openverse (8 per provider; video only on Commons) |
| `stage-commons TITLE --out DIR [--topic TEXT]` | Saves one Commons original with its source beside it |
| `remake [ID ...] [--limit 20] [--cutouts] [--apply] [--out DIR] [--local DIR]` | Makes live stickers again by today's rules (words it doesn't need, a line about beef, cows or places of worship, a player's buttons, bars), only in `remake/` of the output folder. `--apply` publishes the new one in the same packs and hides the old one (`hidden_reason` `replaced:<why>`). `--cutouts`: only still cut-outs, needs rembg |
| `safety-check [--hide ID ...] [--local DIR]` | Lists live stickers whose stored reading breaks today's safety rules. Only `--hide` (8 or more characters of the id) changes something. **Run it after many readings made by hand** |
| `twins [--limit 5000] [--at-least 0.8] [--local DIR]` | Reads only: live stickers that show the same picture, also cropped or resized (0.6 to 1) |
| `theme-gaps [--themes FILE] [--local DIR]` | Reads only: which reactions each curated theme still misses |
| `film-backfill [--apply] [--limit 5000] [--local DIR]` | What live stickers would get as film details from stored metadata. `--apply` writes it (needs `film.fields`, which migration `20261224000005` turns on) |
| `metadata [--limit N] [--dry-run]`, `embed [--limit N] [--dry-run]` | These two stages by themselves, when their key is there and their setting is on. A dry run asks the model and changes no picture or sticker |
| `art-samples --out DIR [--count 1..20] [--kind both\|trend\|restyle] [--local DIR]` | Draws samples for the owner (5). Publishes nothing |
| `editor trends\|review\|captions [--limit N] [--dry-run]` | The GPT tasks. Only on the owner's server; refuses to start on GitHub |

Exit codes: `0` done, also when a budget or rate limit ended a stage early; `1` a stage crashed (see `worker_runs`), or
the command stopped, found nothing or had file errors; `2` wrong configuration, or the database can't be reached.

In `tools/`: `sticker_words.py` corrects the public words of old stickers, `collector_copies.py` frees storage used
twice; both need `--env ../../.env` and `pip install "psycopg[binary]"`, and only print until `--apply`.
`nvidia_bench.py` compares an NVIDIA model with Gemini on one picture, on a PC only.

**Before changing many live rows:** sending all parked pictures back to the queue once published 18 that were no
stickers. Filter first and try it with a dry run. How to undo things: [LIVE_DATA.md](../../docs/LIVE_DATA.md).

## Environment

Which key is kept where: [KEYS.md](../../docs/KEYS.md). Keys live only in GitHub secrets or the local `.env`.

| Variable | Default | Notes |
|---|---|---|
| `SUPABASE_URL`, `SUPABASE_SECRET_KEY` | none | Needed except with `--local`. `SUPABASE_SERVICE_ROLE_KEY` is the old name, read only when the new one is empty |
| `GROQ_API_KEYS` | none | Comma-separated; `GROQ_API_KEY` is read too. The first key does the work, the others are spares for when Groq rejects it. Groq counts limits per organization, and its terms forbid extra accounts for more free use |
| `GROQ_VISION_MODEL` | `qwen/qwen3.8-27b` | A preview model: expect the name to change |
| `GROQ_TEXT_MODEL` / `GROQ_SMALL_TEXT_MODEL` | `openai/gpt-oss-120b` / `openai/gpt-oss-20b` | Captions and ranking / pack titles |
| `GROQ_SAFETY_MODEL` | `openai/gpt-oss-safeguard-20b` | The caption safety judge. An empty environment variable switches it off, and captions then go out on our own rules alone: never on the live project |
| `GROQ_VISION_BATCH` / `GROQ_VISION_TPM` | `3` / `8000` | Most pictures per request (1 to 3) / tokens a minute of the account. At 8,000 a request holds 2 pictures |
| `GROQ_VISION_REASONING` / `GROQ_TEXT_REASONING` | `none` / `low` | Sent as `reasoning_effort`; empty = not sent |
| `GROQ_MAX_WAIT_SECONDS` / `GROQ_MIN_INTERVAL_SECONDS` | `75` / `2.5` | Longest wait for a limit to reset (0 to 600), then the stage stops cleanly / least time between two requests (0 to 60); 2.5 keeps one key under 30 a minute |
| `JUDGE_API_KEY` | none | The sticker judge (`ai/sticker_judge.py`). No key, no judge |
| `JUDGE_MODEL` / `JUDGE_BASE_URL` | `gemini-flash-lite-latest` / Google's OpenAI-compatible address | Any OpenAI-compatible vision model works ([cheap-vision-models.md](../../docs/research/cheap-vision-models.md)) |
| `GEMINI_API_KEY` | none | Metadata, `confirm` and caption vectors |
| `GEMINI_MODEL` / `GEMINI_EMBED_MODEL` / `GEMINI_BASE_URL` | `gemini-flash-lite-latest` / `gemini-embedding-001` / the same address | Use the alias `gemini-flash-lite-latest`: a pinned version stopped working |
| `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_API_TOKEN` | none | Metadata when Gemini can't answer, and the `art` stage |
| `CLOUDFLARE_VISION_MODEL` / `CLOUDFLARE_IMAGE_MODEL` | `@cf/meta/llama-3.2-11b-vision-instruct` / `@cf/black-forest-labs/flux-2-klein-4b` | |
| `WIKIDATA_CONTACT` | empty | Leave it empty: our User-Agent carries only the app's name, never a contact |
| `IMGUR_CLIENT_ID`, `GIPHY_API_KEY` | none | For those two harvest sources, which do nothing without their key |
| `REMBG_MODEL` | `isnet-general-use` | Or `birefnet-general`. No other model is accepted; rembg's own default may not be used commercially |
| `STICKERWORKER_OUT` / `STICKERWORKER_NO_DOTENV` | `backend/worker/out` / empty | Output folder / any value: don't read the `.env` |
| `EDITOR_CODEX_BIN`, `EDITOR_MODEL`, `EDITOR_REASONING` | `codex`, empty, empty | GPT editor; the last two go before the `editor` setting |

## Owner settings (`settings` table)

JSON rows, edited in the admin. A missing or wrong value falls back to the default here (`settings.py`). What the live
project uses: [LIVE_DATA.md](../../docs/LIVE_DATA.md).

| Key | Default | Notes |
|---|---|---|
| `publish_policy` | `{"adult_lane": true, "celebrities": "publish", "politics": "publish", "adult_caption_share": 0.5, "gaali_captions": "masked"}` | The first three can only block (`false`, `"block"`), see *Content policy*. `adult_caption_share` (0 to 1): share of everyday humour pictures that are also asked for 18+ lines. `gaali_captions`: gaali in 18+ lines we write: `masked` (MC, BC, BSDK, MF and starred words), `short` (only the short forms) or `off`. An old `review` counts as `publish`; `auto_publish`, `min_quality` and `require_review_sites` are ignored |
| `moderation` | `{"auto_hide_reports": 3}` | Read by the database: this many different reporters hide a sticker or pack until an admin restores it (0 = off) |
| `budgets` | `{"vision_per_day": 60, "text_per_day": 400, "image_gen_per_day": 0, "max_new_stickers_per_day": 120, "collector_bonus": {"handnavigate": 2.0, "creator": 5.0}}` | Per day in Indian time. `collector_bonus` (-5 to 5): a better place in the reading queue, never more quality; `{}` = off. `image_gen_per_day` is not used: drawings have `art.per_day` |
| `categories` | `{"enabled": [...]}`: reactions, funny, hinglish, movies, old_movies, songs, memes, dark, relationship, office, festivals, baby, trending, adult | Allowed categories, in order. While `animals` is not in the list a plain animal picture is refused (owner, 3 Dec 2026) |
| `sticker_fit` | `{"enabled": true, "min_score": 5, "max_words": 12, "stock_min_score": 8, "min_letters": 5}` | "Is it a sticker?", see *create*. `min_score`: the `sticker_score` (0 to 10) a picture needs; `stock_min_score`: what an Openverse or Commons photo needs; `max_words`: words already on it; `min_letters`: height of its letters, in px of a 140 px chat sticker (0 = off) |
| `screening` | `{"scan": true, "duplicates": true, "quality": true, "motion": true, "same_picture": 0.8, "checkerboard": true, "mark_penalty": 1.5}` | What *prescreen* refuses. `scan` off: only takedowns and unreadable files. `same_picture` (0, or 0.7 to 1): how much must match to be a copy. `mark_penalty`: 0 to 5. Takedowns and the hard rules can't be switched off |
| `recipes` | `{"motion": false, "clip": true, "clip_review": "auto", "bare_reactions": true, "caption_share": 0.25, "cutout_default": false}` | `clip`: GIF, animated WebP, MP4 and WebM become moving stickers. `motion`: made-up movement on a still; off, the owner dislikes it. `bare_reactions`: a strong face or gesture goes out without our words; `caption_share` of them still ask for a line. `cutout_default`: a single face or character is cut out with a white outline; off until the owner has approved samples. `clip_review` is ignored |
| `quality_gate` | `{"enabled": false, "min_score": 60, "vision_judge": false, "judge_band": 20, "sticker_judge": "enforce", "judge_min_score": 6, "judge_per_run": 60, "refuse_duplicates": true}` | See *Quality score*. `sticker_judge`: `enforce`, `record` or `off`; `judge_min_score` 0 to 10; `judge_per_run` 0 to 500 |
| `packs` | `{"publish_at": 12, "max_size": 15, "weekly": false, "weekly_min": 6}` | See *compose*. Kept within WhatsApp's 3 to 30: `max_size` is at least `publish_at`, `weekly_min` is 3 to `publish_at`. `series_min` is ignored |
| `pack_themes` | `[]` | Curated packs: `id`, `category`, `title`, `description`, `sticker_ids`, and optional `reactions` (up to 30 places, each a list of words) |
| `create_focus` | `{"topic": "", "format": "any", "gaps": false}` | `topic`: only pictures with exactly this `topic_hint`. `format`: `static` (stills, no made-up movement), `animated` (GIFs and video) or `any`. With a focus the highest score goes first. `gaps`: first make read pictures that fill a missing reaction of a curated theme |
| `collect` | `{"enabled": false, "daily_images": 100, "job_size": 25, "topics_per_job": 3, "sources": ["pinterest", "reddit", "imgflip", "flickr"], "owner_topics": [], "learned": 6, "adult_share": 0.33}` | The daily orders for HandNavigate. Limits: 0 to 500, 1 to 100, 1 to 10; `learned` 0 to 20; `adult_share` 0 to 1 |
| `harvest` | `{"enabled": true, "daily_images": 30, "per_run": 6, "sources": ["imgflip", "openverse", "wikimedia"], "topics": [], "stock": false, "video": true, "risk_sources": ["imgur"], "learned": 4, "adult_share": 0.25, "backlog_pause": 20}` | The factory's own search, see *Harvest*. `sources` takes only these three; `topics` are the owner's searches. Limits: `daily_images` 0 to 200, `per_run` 1 to 30, `learned` 0 to 8, `adult_share` 0 to 1 |
| `metadata` | `{"enabled": false, "per_day": 60, "backfill": true, "confirm": false, "confirm_per_day": 100}` | The `metadata` and `confirm` stages |
| `film` | `{"fields": false, "wikidata": false, "packs": false, "min_confidence": 0.8}` | `fields`: film, line, song, reaction and printed words on live stickers. `wikidata`: check a title there (only the name is sent, answers are kept 90 days). `packs`: packs of one film. `min_confidence` 0.5 to 1 |
| `art` | `{"restyle": false, "trending": false, "per_day": 10, "neurons_per_day": 5000}` | The `art` stage. Limits: 0 to 90, 0 to 10,000 |
| `embeddings` | `{"enabled": false, "per_day": 200, "dedupe": false, "threshold": 0.93}` | The `embed` stage. `dedupe`: refuse a caption this close (0.5 to 1) to a live one of the same category |
| `editor` | `{"captions": "off", "wait_minutes": 120, "models": {...}}` | `captions: "gpt"`: ask GPT first and wait this long (0 to 1,440). `models`: trends `gpt-6-luna`, captions `gpt-6.2-sol`, review `gpt-6.1-terra`, each with effort `low` (`low`, `medium`, `high`) |
| `owner_packs` | `{"enabled": false, "reads_per_day": 20}` | Packs the owner uploads; readings a day kept for them (0 to 1,000) |

## Limits and the AI services

- `vision_per_day` counts pictures (`analyze`, `quality_judge`), `text_per_day` requests (`caption`, `judge`, `rank`,
  `pack_title`, `trend`): the `units` of the day's answered calls (HTTP 200) in `ai_calls`. The sticker judge, Gemini,
  Cloudflare and GPT have their own limits.
- **Groq's free plan** gives a model 200,000 tokens a day. A picture is about 2,048 tokens and a request with two counts
  as about 8,700, so about 46 pictures a day is the most, whatever `vision_per_day` says (24 Dec 2026). The safety model
  allows 2,000 tokens a minute. A refused call costs nothing.
- **Cloudflare** gives 10,000 neurons (its unit) a day free, for drawings (about 110 each) and metadata together
  (23 Dec 2026).
- The factory waits for Groq when too few tokens are left (the time Groq names plus 6 seconds) and after "too many
  requests" (429), for that model only. When the wait is longer than `GROQ_MAX_WAIT_SECONDS`, or after five refusals in
  a row, the stage stops and unread pictures go back to `screened`. Work never moves to another key; the next key is
  used only when Groq rejects the first (401, 403).
- Answers use strict JSON (`ai/schemas.py`: every field in `required`, `additionalProperties: false`), and a model
  returns only the fields that are listed there. A refused schema (400) is tried once more as plain JSON; 413 makes a
  picture request smaller.
- Every call is a row in `ai_calls` with the key's number and a short error code, never the key or the text.
- **The GPT editor** runs on the owner's ChatGPT login, only on the owner's server
  ([GPT_EDITOR.md](../../docs/GPT_EDITOR.md)). Codex's lowest effort is `low`. Its read-only sandbox alone still lets it
  read files, so its tools are switched off as well (`editor/codex.py`).

## Stages

`run --stage all` runs them in this order. Every run of a stage is a row in `worker_runs`; a crash in one never stops
the others. What people sent in never goes to `confirm` or `metadata`.

1. **`trends`** (at most every 3 hours): Google Trends India, only titles, keywords and links. Tragedies and protected
   people are skipped. Fetched topics are switched off after 48 hours. What the owner switched off stays off, and the
   owner's own topics (`source = owner`) are never touched. The GPT editor adds rows with source `gpt_news`.
2. **`plan`** (`settings.collect`, off): the day's orders for HandNavigate, see *Learning what to collect*.
3. **`harvest`**: the factory's own search, see *Harvest*.
4. **`library`**: takes over up to 200 of HandNavigate's newest pictures (`collected_images`; PNG, JPEG, WebP, GIF, MP4
   and WebM up to 10 MiB). It skips takedowns and topics with `collection_topics.enabled = false`.
5. **`art`** (`settings.art`, off; needs Cloudflare's keys): `trending` draws invented characters for the day's trends
   and occasions, none twice in 14 days. `restyle` redraws kept-back pictures without people or words, never one with a
   mark or credit on it (needs tesseract). At most 5 a run; it stops when the account has used `neurons_per_day`. A
   drawing passes every check like any picture, always carries the AI label and is never 18+.
6. **`prescreen`**: below.
7. **`confirm`** (`metadata.confirm`, off; needs Gemini): a waiting picture that already has a complete reading from
   outside the factory (`analysis.metadata.by`) gets one short safety check instead of a new reading, 25 a run and
   `confirm_per_day` a day. It can only tighten. Any doubt, and every photo of a real child, goes to `analyze`.
8. **`analyze`**: below.
9. **`metadata`** (`settings.metadata`, off): Gemini, or Cloudflare when Gemini can't answer, gives search words, mood,
   occasion, situation, printed text, reaction, subject, region, content labels, and film, line, song and decade with
   how sure it is. 60 a run, `per_day` a day; with `backfill` also the pictures of live stickers. Its safety answers
   count only when they are stricter, and a live sticker that then breaks a safety rule is hidden (`hidden_reason`
   `safety:<rule>`; an admin can restore it). Content labels never reach the caption writer.
10. **`create`** and 11. **`compose`**: below.
12. **`uses`**: adds up the phones' anonymous counts of the last 7 days (`stickers.uses_7d`) and deletes counts older
    than 30 days.
13. **`embed`** (`settings.embeddings`, off; needs Gemini): a vector for each live caption, to find near copies.

## prescreen: the free checks

Reads the file and its words (tesseract, English and Hindi) and scores it from 0 to 10: size 30%, sharpness 30%,
contrast 20%, shape 20%. A low score only means a longer wait. A picture ends here for one of these reasons:

| Reason | When |
|---|---|
| `taken_down` | Its sha256, pHash or address matches a takedown |
| `duplicate_of:`, `refused_before:` | It looks like one of the last 5,000 pictures or stickers (pHash at most 8 bits apart), or is a crop or another size of one. The second name: that one was read and refused |
| `too_small`, `extreme_aspect`, `blank` | Short side under 150 px; more than 3.5 times as long as wide; contrast under 6, or under 5% visible |
| `no_visible_motion`, `fake_transparency` | Nothing moves in a GIF or video; a printed checkerboard can't be lifted off |
| `not_a_sticker:too_much_text` | Tesseract clearly reads more than twice `sticker_fit.max_words` |
| `unmarked_copy:` | A clean copy took the place of this marked one, before anything was made of it |

- The same template with clearly different words (under 40% the same) is no copy (`prescreen.template_of`).
- What people or the owner sent in skips the checks for crops, checkerboards, long text and marks.
- The twin check was measured on 255 pictures: it finds 89% of real twins (the old one 32%). The limit is 0.8; the
  closest pair of different pictures scored 0.68.
- **Order for reading:** the score, plus up to 2 for words on the picture, plus -1 to 1.5 for how good the find looked
  and how its site and topic did in 30 days (kept within 0 to 10); then plus the collector's bonus, 1.5 for a moving
  clip and 6 for our own drawing, minus `mark_penalty` for a web address or @handle on it. None of this counts as
  quality: `create` uses only `prescreen.raw_score`.

## analyze: Groq reads the picture

- Highest score first. A copy of a picture already read, or a picture that its earlier reading says create will refuse, goes to the end of the queue once, whatever `screening` says
  (`prescreen.copy_of`).
- Dropped before the paid call: a takedown, a clip that is too short or doesn't move, a clip that can't be freed of a
  video player's buttons (`player_controls`), and every clip while `recipes.clip` is off (`animated_paused`: set it
  back to `screened` after switching clips on).
- Pictures go out as JPEG of at most 1024 px, without EXIF.
- What it answers is in `ai/schemas.py`; the safety fields are mandatory. `topic` is the situation in 1 to 4 words,
  empty for a bare mood; `template` the name people know the meme by; `reply_context` the chat line it could answer.
- **For a clip the model sees up to 6 frames, spread over the very frames the sticker is made of**, in one numbered
  picture, and reports the worst one (`frames_analyzed`, `sticker_frames`). Frames after the first 3 seconds are used
  only when the reading saw them.
- After 3 failed tries a picture is `failed`. A new reading replaces the old one but keeps its metadata and its stricter
  safety answers.

## create: from picture to sticker

1. Takedowns, pictures that already have stickers, and what the hard rules or the owner's switches refuse
   (`policy:...`) end here.
2. **Is it a sticker?** (`pipeline/stickerfit.py`). If not, it is kept back as `not_a_sticker:` with `model_skip` (the
   reading says so: comic strips, screenshots, adverts), `text_post`, `too_much_text`, `low_sticker_score`,
   `stock_photo` or `small_text` (80% or more of four or more words would be under `min_letters`, or 0.75 px more from
   seven words). A score under 3 is kept back even with this check off. A blank template can only fail on `model_skip`.
3. It gets a recipe, and words when it needs them. A finished sticker that people or the owner sent in goes out as it is
   or not at all, and never counts as `small_text`.
4. The file must fit WhatsApp: 512 x 512 WebP, a still up to 100 KB, a moving one up to 500 KB, frames of 8 ms or more,
   at most 10 seconds, a complete first frame. Then come takedowns, an identical file, the caption rules, the sticker
   judge, a live sticker that is the same (`near_duplicate`: same kind and lane, picture and words) and, with
   `embeddings.dedupe`, a caption almost like a live one.
5. It is published as `stickers/<id>.webp`, at most `max_new_stickers_per_day`.

| Recipe | What it makes |
|---|---|
| `direct` | A picture with words of its own, or one that needs none: cropped to subject and words (never through a word), flat bars trimmed, no words of ours. With `cutout_default` a drawing on plain white loses its paper and gets the white outline |
| `clip` | At most 3 seconds at 10 frames a second, from a complete first frame, trimmed the same in all frames. A player's buttons are cut out or cropped off, else `player_controls`. It must visibly move before and after encoding |
| `caption` | Our line on a picture without words |
| `cutout` | The subject with a white outline of 8 px, the line below it, or above it for a top line. Needs rembg |
| `motion` | Off by default. Pop, shake, zoom or typewriter movement for a still with a score of 6 or more |

**No words needed** (`bare_reactions`, `pipeline/words.py`): one face or character with a score of 9, or 8 with a clear
gesture, or 7 when the reading says it works without words. Never a blank template, a real child or an 18+ picture.
`caption_share` of them wear a line only when it won the ranking with a `fit` of 8 or more.

**Never without our line:** a blank template, and a plain photo or clip of a private child. When no line fits they go
back to `analyzed`; after 3 tries the template is `failed` and the child's picture is kept back
(`private_child_photo`). Any other picture then goes out without words.

**Marks:** a printed checkerboard becomes transparent. A hosting site's own stamp (such as gif-finder.com) alone in a
plain bar is cut off with the bar. A creator's name, @handle or signature always stays
([watermark-handling.md](../../docs/research/watermark-handling.md)).

**Captions**
- The writer (Groq, or GPT with `editor.captions`) sees what the picture shows, the chat line it could answer, a trend
  only when the picture itself names it, and 3 to 5 live captions on the same template, never to copy (18+ ones only
  when 18+ lines are asked for). While GPT is asked the picture waits (`editor_waiting`); without an answer in time
  Groq writes.
- General lines come in three forms: a reply at the bottom, the situation as top text, and a two-part joke (setup on
  top, punchline below, stored as `setup / punchline`). A third of the pictures lean to a top line, a third to a joke,
  the rest to the best line; the leaning form wins only when it comes right after the best line.
- Dropped: more than 6 words (two-part joke: 6 a half, 10 together), weak openers ("me when", "when you"), filler ("so
  true", "lol"), actions in asterisks, words about religion, beef or pork, lines that describe the picture (an animal's
  name, "photo", "meme"), and lines that repeat an example, a recent caption of the category or of the same template.
- `fit` (0 to 10) says how much a line needs exactly this picture; 4 or less loses to a better line. A two-word ending
  used twice lately goes last. A word in 12% of the last two days' general captions (from 15 captions on; small words
  don't count) goes to the writer as overused.
- **No caption is published without the answer of the caption safety judge**, whoever wrote it. While the judge can't
  answer, the picture stays `analyzed` (`caption_safety_waiting`, 20 minutes) and pictures that need no words are made
  (up to 100 looked at).
- One text call (`rank`) then orders the lines and names weak ones, which go while a better one is left; when it fails,
  `fit` decides. The best line of each rating is used: at most one general and one 18+ sticker of a picture or clip.
- Two 18+ lines are asked for pictures in adult, dark and relationship and from an 18+ search, and for
  `adult_caption_share` of everyday humour (reactions, funny, memes, hinglish, office, movies, old_movies; no public
  figure). Never with a possible minor; on a real person only savage or dark.
- White letters with a black outline of at least 6 px, size 28 to 80, at most 3 lines (a joke: one size, two lines a
  half), in Anton or Noto Sans Devanagari. Above or below a clip and a wide picture. Over any other picture when the
  line covers at most 12% of the subject; if not, the picture makes room and loses background, never the subject. A
  line below may cover the picture's lowest 10%.

**Stored with a sticker:** sha256, the source's pHash (so a takedown also stops the picture), tags, emojis, `credit`
(site, url, author, license), `quality` (0.7 x `sticker_score` + 0.3 x raw prescreen score), `quality_score` with its
reasons and signals, `ai_generated` (false only for a sticker used as found), and `rank`, Discover's order from 0 to
30: 10 for words or a reaction that needs none, 10 when the reading chose it, plus `sticker_score`; 4 less for a picture
with a mark, 4 less for a second sticker of one picture. A moving one also notes `motion_origin` and
`clip_fully_analyzed` (the reading saw 4 or more frames).

### Quality score

`imaging/quality.py` scores the first frame, 100 minus penalties; `pipeline/gate.py` records it. **The score never
holds a sticker back.**

| Signal | Reason (points off) | Threshold |
|---|---|---|
| Nothing visible, or an empty flat card | `blank` (score at most 5) | < 2% visible, or flat colour filling ≥ 85% of its box |
| Visible pixels | `mostly_transparent` (hard, 50) | < 8% of the canvas |
| Alpha bounding box | `tiny_subject` (hard, 50) | < 12% of the canvas |
| In a chat (140 px wide): capital height of the words | `small_text` (0 to 45) | 9 px down to 4.5 px |
| In a chat: words on it | `many_words` (0 to 25) | 4 up to 14 |
| The picture without its caption | `small_subject` (0 to 30) | 55% down to 12% of the canvas |
| The analysis crop's share of a picture with words (it is not cropped) | `distant_subject` (0 to 20) | 40% down to 8% |
| A flat gap right across with picture on both sides | `several_panels` (20) | panels that touch are not seen |
| A rectangle without our caption, not a cut-out shape | `photo_card` (8) | fills ≥ 85% of its box |
| Laplacian variance inside the subject (caption, card border, outline masked; both absolute and ÷ spread² must be low) | `blurry` (45) / `soft` (0 to 20) | < 12 and < 0.008 / < 60 and < 0.04 |
| Caption box (each one we drew; a two-part joke has two): inside the canvas | `caption_clipped` (hard, 45) | > 1 px outside |
| Caption light vs dark pixels over WhatsApp's light and dark chat backgrounds | `caption_low_contrast` (hard, 45) | WCAG ratio < 3 |
| Visible-area pHash vs published/draft stickers from other sources | `near_duplicate` (hard, 50) | ≤ 6 bits |
| Animation timing | `animation_too_short` (hard, 45) / `animation_few_frames` (15) / `animation_choppy` (15) | < 300 ms / 2 frames / middle frames > 250 ms |

- A hard reason caps the score at 35. Flat-colour subjects get no blur verdict. The measures are in `quality_signals`
  (`chat`, `penalties`); scores from before 23 Dec 2026 have no `chat` and don't compare.
- With `quality_gate.enabled`, stickers under `min_score` are counted (`quality_below_min`) and listed in the local
  report. With `vision_judge` as well, Groq vision looks at those within `judge_band` of `min_score` (100 = all without
  a hard reason), and its score counts half. Each costs one of `vision_per_day`: keep it off on the free plan.
- **The sticker judge** (needs `JUDGE_API_KEY`) sees the finished sticker as small as a chat shows it. `enforce` keeps
  back what it would not send or scores under `judge_min_score` (`judge_<problem>`); `record` only stores. While it
  can't answer, stickers wait (`judge_waiting`). With a wrong key, model or address it is off for the run and stickers
  go out without it (`sticker_judge_broken`).
- `refuse_duplicates` off: a sticker that is the same as a live one is only marked.

## compose: from stickers to packs

`pipeline/packs.py`. Packs fill by count, not by date.
- Every published sticker has one theme: its situation (`grouping.BUCKETS`: "Office Ke Dukh", "Chai Pe Charcha", ...),
  else a feeling (`grouping.FEELINGS`: "Shock Laga", "Savage Replies", ...; not a mood every meme has, such as "funny"),
  else its category. **A pack is never built around a real person's face.** The sticker joins the building pack of its
  theme in its kind and rating, or opens one. Still and moving, general and 18+ never mix.
- A pack takes one sticker per source picture, file and caption; a repeat waits for the next volume. The stronger one of
  a shared scene goes in first, and different reactions are spread through the pack.
- A pack is a draft until `publish_at` (12) stickers, then public and open up to `max_size` (15). The next one opens
  "Vol 2". With `weekly`, the first compose of each week (from Sunday 00:00 Indian time) also publishes packs with
  `weekly_min` (6) stickers, once a week (`packs_weekly` in `worker_runs`).
- Under 3 published stickers (WhatsApp's minimum) a public pack goes back to draft. Stickers that are no longer
  published, or too big for WhatsApp, leave. Hidden, taken down and archived packs are left alone.
- A draft that was never public follows today's themes; one filed under an old mood or topic word is emptied and
  archived. A pack that was ever public keeps its series and stickers, and so does a series an editor made in the admin.
- The title is the theme's, with "(Moving)" for a moving pack. When a pack first goes public the small text model may
  suggest a better one from its captions: 2 to 5 words, at most 40 characters, no catch-all word (Funny, Best, Mix,
  Pack), within the policy. 18+ packs always start with "18+". A pack that comes back keeps its public title.
- The best sticker is the cover, with a 96 x 96 tray picture at `stickers/trays/<pack_id>.png`.
- **Themed packs** (admin, Settings, Themed packs): each theme makes one still and one moving pack (`<title> Animated`)
  from published general stickers of its category, up to `max_size`, in your order, without repeats and without made-up
  movement. With `reactions` the factory fills each place itself, your listed stickers first. They go public and back to
  draft like any pack. General stickers of a themed category stay out of the building packs, so the ones no theme takes
  appear alone. An empty `sticker_ids` empties a theme that has no `reactions`.
- With `film.packs`, a film with enough stickers to go public at once gets its own pack (`<film> reactions`, never an
  actor's name). With `film.fields`, compose also fills in film details, 200 stickers a run.
- Packs of a day's trend are not made; old ones only lose stickers.

## Content policy (`stickerworker/policy.py`)

Fixed code with tests; it carries out [CONTENT_POLICY.md](../../docs/CONTENT_POLICY.md) and no setting can loosen it.
- **Always refused:** explicit nudity or sex, explicit words, slurs, hate, graphic violence; protected people
  (`protected_people`, also misspelled, and court-order nicknames such as "jhakaas", "bhidu", "big b"); a real person
  with suggestive imagery or a sexual caption; a possible minor with anything nsfw, with adult text, or in an adult,
  dark or relationship category. Cartoon children (Shin-chan, Nobita) are children.
- **18+ is adult humour on clothed art** (`vocab.ADULT_STYLES`), suggestive and never explicit. Rated 18+: the adult
  category, a suggestive picture, suggestive words or gaali on it, an 18+ caption, or a picture from an 18+ search.
  Flirty, spicy and double meaning never go on a real person or where a minor may be seen; savage and dark may go on a
  real person, never on a court-protected one.
- **Gaali** printed on a collected picture stays on it, 18+ only, and is taken out of its caption, tags and description.
  Lines we write have it masked or short, once at most, never aimed at a woman, a relative or a group, and never on a
  real person or a possible child (`policy.own_caption`).
- **A plain photo of a private child** (no words on it but a mark, no known template) is never published unchanged.
- **The owner's switches only block:** `celebrities: "block"` (`celebrity_blocked`), `politics: "block"`
  (`politics_blocked`, `politics_caption_blocked`), `adult_lane: false` (`adult_lane_off`), no `animals` in `categories`
  (`animal_content_off`).

## Bring in pictures by hand

```powershell
python -m stickerworker source-search "holi celebration" --limit 5          # --media video for clips
python -m stickerworker stage-commons 'File:Holi Celebration 2013.jpg' --out demo-in --topic 'holi reactions'
python -m stickerworker intake D:\HandNavigate\exports\2026-11-05 --site pinterest --collector handnavigate
```

- **Search and stage:** results link to the original page and name creator and licence when the source gives them. Check
  the page and the use you have in mind first. `stage-commons` saves an original up to 10 MiB with a sidecar; a second
  try stops with "already exists". Openverse only finds pictures: check the licence at the original source
  ([guidance](https://openverse.org/about/)), and write the same sidecar for its files.
- **Intake:** the collector on the server doesn't need it, the `library` stage takes its pictures over. It is for a
  folder from the desktop. Beside each file may lie a sidecar `<file>.json` or `<stem>.json` (at most 64 KB) with
  `source_url`, `page_url`, `author`, `license`, `topic_hint`, `site`. Files up to 10 MiB go to the private `sources`
  bucket as `<site>/<sha[:2]>/<sha>.<ext>`; the type is read from the file itself. Copies (sha256) and takedowns are
  skipped.

## Harvest

`pipeline/harvest.py`. Why these sources: [sourcing-and-selection.md](../../docs/research/sourcing-and-selection.md),
[MODELS_AND_SOURCING.md](../../docs/MODELS_AND_SOURCING.md).

| `site` | Switch | What it gives |
|---|---|---|
| `imgflip` | `sources`, on | The most-captioned blank meme templates; always captioned |
| `wikimedia_video` | `video`, on (and `wikimedia` in `sources`) | Commons clips (WebM) up to 15 s and 8 MB with every search word in the title |
| `openverse`, `wikimedia` | `stock`, off | Stills: CC0, public domain, CC BY, CC BY-SA. Off because 41 of 47 were no stickers (10 Dec 2026) |
| `imgur` | `risk_sources`, on | Pictures, and moving posts as MP4. Does nothing without `IMGUR_CLIENT_ID`: Imgur refuses searches without a key (429, Dec 2026). Never NSFW posts, albums of several pictures or files outside `i.imgur.com` |
| `reddit` | `risk_sources`, off | Pictures and GIFs. Reddit refuses visitors without an account (403) |
| `giphy` | `risk_sources`, off | MP4. Needs `GIPHY_API_KEY`; GIPHY discourages storing copies |

The last three are the risk lane (`[]` switches it off): their terms may not allow collecting. Every find is credited as
found and checked against takedowns. The decision since 23 Dec 2026 is no Imgur and no Reddit, but the default still
names Imgur. Pinterest is only HandNavigate's work. While `stock` is off and there is no Imgur key, only Imgflip's
templates and Commons clips come in.

- **At most 8 searches a run.** First Imgflip, the owner's `topics`, up to 2 searches for packs that are nearly full,
  `learned` searches and at most `round(adult_share x 8)` 18+ ones (2; none with the lane off). The last 2 are kept for
  occasions (`pipeline/occasions.py`: Diwali, exams, IPL, salary day, Monday, from shortly before until just after) and
  built-in themes, none about animals. What brought stickers in the last 30 days is tried more often. A search about
  children or a protected person, or with an explicit word, is dropped, also the owner's.
- **A find is scored before the download:** 0.30 popularity + 0.30 relevance + 0.20 (1 - licence risk) + 0.20 shape. It
  needs 0.35, a relevance of 0.34 (not for Imgflip) and, for a still, a short side of 300 px. Known addresses and
  takedowns are skipped. Picks are spread over the searches, within `per_run` and `daily_images`.
- **HandNavigate goes first:** while `backlog_pause` (20) of its pictures wait, a run fetches at most 2 clips
  (`stepped_back: motion_only`) or nothing (`handnavigate_backlog`); with fewer it fetches less in proportion
  (`shrunk`). 0 = never.
- A source without its key is left out (`risk_inert_<source>`). One that refuses (401, 403, 429) or is busy is not asked
  again in that run. Other failures are counted (`provider_error_<source>`). Nothing stops the run.

## Learning what to collect

`pipeline/taste.py`. No model is trained: it counts what became stickers in the last 45 days (at most 4,000 pictures and
500 live stickers), for each `plan` and `harvest` run. When that can't be read, the fixed searches are used.

- **Yield** per collector, site and topic: used against refused, with a weight of 4 around the collector's own average,
  ranked by average minus one standard deviation. So 2 of 2 never beats 34 of 40.
- **Avoided:** topics with 10 or more finished pictures and a yield of 0.15 or less (travel 0 of 40, architecture 0 of
  40, food 1 of 20 on 8 Dec 2026), unless the owner named them.
- **What worked:** situations, categories, moods and tags (on 3 or more items) of used pictures and live stickers. Newer
  counts more (half after 14 days), a live sticker 1.5 times. They become searches such as `<situation> meme`,
  `<mood> reaction meme` and, for clips, `<situation> reaction gif`. Topics that already did well come first.
- **18+ searches** (lane on): learned from adult and dark stickers as `<flavour> <situation> meme`, with fixed ones in
  `taste.py` until there is evidence. What may show a child never counts.
- **Every learned search is checked** (`taste.query_problem`): no protected person, explicit word, slur, child or school
  word, body word or "18+"; no animal word while `animals` is off ("funny animals" gave 58 of 60, Dec 2026); no general
  topic without a sticker word. An 18+ search also never names a person, a family member, anyone young or a gender, and
  only there may suggestive words stand ("double meaning"). These rules only steer the search; `policy.py` judges every
  picture and caption.

**The daily plan** writes rows into `collection_queue` (`plan_date`, `topics`, `sources`, `image_limit`, `created_by`,
`note`). A topic does not come back within 3 days. Order: `owner_topics` as written; up to `learned` learned searches,
with `adult_share` of the day's places as 18+ searches between them; trends people react to (a festival, a release,
Monday, salary day; names of people, children, lottery results and match fixtures are dropped, the owner's own trends
never are); occasions of the season; evergreen searches. **HandNavigate does not fetch these orders yet:** 88 waited on
25 Dec 2026.

## On GitHub (`.github/workflows/worker.yml`)

- A change to `backend/worker/**`, `contracts/**` or the workflow runs the tests.
- The factory runs on a schedule (every 30 minutes) while the repository variable `WORKER_SCHEDULE` is `on`, or by hand
  with a stage (any but `confirm`), a limit, a dry run or `chain`. One run at a time, at most 25 minutes.
- GitHub starts the schedule only one to four times a day. So a scheduled full run that did some work and leaves more
  starts the next one itself, at most `WORKER_CHAIN` (4) times. A full run by hand does this only when `chain` is above 0.
- One full run: `creator-intake --limit 10`, `owner-intake --limit 10`, `run`, `remake --cutouts --limit 5 --apply`,
  then maybe a follow-up run. Without rembg there are just no cut-outs.
- The secrets are listed in [KEYS.md](../../docs/KEYS.md). Model names, base addresses, `GROQ_VISION_TPM` and
  `WIKIDATA_CONTACT` are repository variables. `IMGUR_CLIENT_ID` and `GIPHY_API_KEY` are not passed on.
- Without the Supabase secrets the job ends with a notice. Without Groq keys nothing is read, and a picture that needs
  a caption waits, because nobody can check the line.

## Fonts

SIL OFL 1.1, licence files beside them in `stickerworker/fonts/`, from `github.com/google/fonts` (`main`, 5 Nov 2026):

| File | Source path | sha256 |
|---|---|---|
| `Anton-Regular.ttf` | `ofl/anton/Anton-Regular.ttf` | `a4ba3a92350ebb031da0cb47630ac49eb265082ca1bc0450442f4a83ab947cab` |
| `NotoSansDevanagari-Variable.ttf` | `ofl/notosansdevanagari/NotoSansDevanagari[wdth,wght].ttf` (renamed) | `14ec4af41f27482216d1c2229f417ff9b1425e1babb014e57d1d40d03229853e` |
