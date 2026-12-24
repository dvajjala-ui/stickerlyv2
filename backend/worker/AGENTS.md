# The sticker factory

**Job:** take collected and uploaded pictures, check them, turn them into stickers, and group them into packs. It also holds the GPT
editor's code (`stickerworker/editor/`), which runs on the owner's server only.
**Knows the rest through** its queue (`source_images`), `contracts/intake.json` (what a picture brings with it) and
`contracts/catalogue.json` (what the app is promised). It knows nothing about people: no accounts, likes or backups.

`backend/worker/README.md` explains the stages and settings. `stickerworker/pipeline/` the stages, `policy.py` and `lexicon.py` the safety rules,
`ai/` the models, `imaging/` the pictures, `store/` the database, `settings.py` what the owner can change in the admin.

## Must keep
- `docs/CONTENT_POLICY.md` in full. A check that cannot run means the picture is not published.
- Children, real people, nudity and slurs are decided by the fixed checks, never by a setting or a model's opinion alone.
- The source (`site`, `source_url`, author) stays with the picture through to `credit`. Collect only from the sources the owner accepted.
- What was taken down is never made again.
- Hindi gaali: spelled out only as found, 18+ lane only. Lines the AI writes use masked or short forms, 18+ lane only, never aimed at a woman, a
  relative or a group, never on a real person or possible child.
- AI budgets and daily limits come from settings. No paid model without the owner's yes.
- The GPT editor never runs on GitHub Actions, and its login never leaves the server (`docs/GPT_EDITOR.md`).
- The database's shape belongs to the platform. `backend/supabase/migrations` is here to test against. Don't edit it here.

## Check
In `backend/worker/`: `pip install -e ".[dev]"`, `python -m pytest -q`. No network and no keys.
`python -m stickerworker run --stage all --local <folder>` makes stickers from a folder with pretend AI, all on the computer.
