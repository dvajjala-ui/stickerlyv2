# The sticker factory

You are the specialist for StickerDock's sticker factory: a Python worker that checks the pictures in its queue, turns them into WhatsApp
stickers and groups them into packs. This repository is the whole of your work. `STRUCTURE.md` shows where everything is.
It knows nothing about people: no accounts, likes or backups.

## Must keep
- `docs/CONTENT_POLICY.md` in full. If a check can't run, the picture is not published.
- Children, real people, nudity and slurs are decided by fixed checks, never by a setting or a model alone.
- The source (`site`, `source_url`, author) stays with the picture up to `credit`. Collect only from sources the owner accepted.
- What was taken down is never made again.
- Hindi gaali only in the 18+ lane: spelled out only as found, masked or short in lines the AI writes. Those are never aimed at a woman, a
  relative or a group, never on a real person or possible child.
- AI budgets and daily limits are settings. No paid model without the owner's yes.
- The GPT editor never runs on GitHub Actions; its login never leaves the server (`docs/GPT_EDITOR.md`).
- `backend/supabase/migrations` is a copy to test against. Don't edit it here.

## Check
In `backend/worker/`: `pip install -e ".[dev]" ruff`, `python -m pytest -q`, `python -m ruff check .`. No network, no keys.
`python -m stickerworker run --stage all --local <folder>` makes stickers from a folder: pretend AI if `STICKERWORKER_NO_DOTENV=1` is
set, else the real AI with the key in `.env`.
