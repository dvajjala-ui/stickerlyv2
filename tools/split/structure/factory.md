# Structure of the sticker factory

A Python 3.12 program that wakes up, works through its queue in fixed steps and stops. It has no server and no screen.

## Where things are
| Path (in `backend/worker/stickerworker/`) | What it does |
|---|---|
| `cli.py` | The commands: `run`, `owner-intake`, `creator-intake`, `remake`, `status`, `twins`, `editor` and more |
| `pipeline/` | The steps (below). `runner.py` runs them in order and writes each one down |
| `policy.py`, `lexicon.py` | The safety rules and word lists. Fixed code: the owner's settings can forbid more topics, but never switch a safety rule off |
| `ai/` | The models: reading pictures, writing and judging captions, metadata. `fake.py` is the pretend one for tests |
| `imaging/` | Decoding, cropping, cut-outs, text, moving pictures, marks, WhatsApp's file rules |
| `store/` | The only way to the database. `local.py` is the same on this computer |
| `settings.py`, `config.py` | What the owner can change; what comes from the environment |
| `owner_intake.py`, `creator_intake.py` | Uploads by the owner and by other people |
| `editor/` | GPT's captions, trends and daily review. Runs only on the owner's server (`tools/gpt-editor/`) |

Beside it: `backend/worker/tests/`, `backend/worker/README.md` (every step and setting), `docs/` (content policy, sticker rules, models, research).

## The steps, in order
| Step | Does |
|---|---|
| `trends`, `plan` | Topics of the day, and what to look for |
| `harvest`, `library`, `art` | New pictures: from permitted sources, from the collected library, drawn (off) |
| `prescreen` | Free checks: readable and never taken down. While `screening.scan` is on also: no copy, not tiny, not blank |
| `confirm` | A short safety check of a picture that already has a full reading (off by default) |
| `analyze` | A vision model reads the picture: what it shows, its words, the mood, what is unsafe in it |
| `metadata` | Search words, film, song, and a second safety answer that can only make the first one stricter |
| `create` | Asks the safety rules, makes the sticker, asks them again with the finished words and publishes it |
| `compose` | Groups stickers into packs |
| `uses`, `embed` | Popularity; caption vectors for finding near copies |

One failing step never stops the others. A step that runs out of AI budget gives its work back and stops.

## Settings
- **Secrets** (GitHub → Actions, or `.env` here): `SUPABASE_URL`, `SUPABASE_SECRET_KEY`, `GROQ_API_KEYS`; optional `GEMINI_API_KEY`, `JUDGE_API_KEY`,
  `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_API_TOKEN`.
- **Switch:** the variable `WORKER_SCHEDULE` must be `on` for scheduled runs. Only one repository may have it on, or stickers are made twice.
- **The owner's rules and limits** come from the `settings` table on every run.

## Builds on GitHub
`worker.yml` tests every change to the code. On its schedule, or by hand, it takes in uploads, runs all steps and then remakes a few old stickers.
