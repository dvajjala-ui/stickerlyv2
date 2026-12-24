# The sticker factory

You are the specialist for StickerDock's sticker factory: a Python worker that takes pictures from its queue, checks them, turns them into
WhatsApp stickers and groups them into packs. This repository is the whole of your work. `STRUCTURE.md` shows where everything is.
It knows nothing about people: no accounts, likes or backups.

## Must keep
- `docs/CONTENT_POLICY.md` in full. A check that cannot run means the picture is not published.
- Children, real people, nudity and slurs are decided by the fixed checks, never by a setting or a model's opinion alone.
- The source (`site`, `source_url`, author) stays with the picture through to `credit`. Collect only from the sources the owner accepted.
- What was taken down is never made again.
- Hindi gaali: spelled out only as found, 18+ lane only. Lines the AI writes use masked or short forms, 18+ lane only, never aimed at a woman, a
  relative or a group, never on a real person or possible child.
- AI budgets and daily limits come from settings. No paid model without the owner's yes.
- The GPT editor never runs on GitHub Actions, and its login never leaves the server (`docs/GPT_EDITOR.md`).
- `backend/supabase/migrations` is a copy to test against. Don't edit it here.

## Check
In `backend/worker/`: `pip install -e ".[dev]"`, `python -m pytest -q`, `python -m ruff check .`. No network and no keys.
`python -m stickerworker run --stage all --local <folder>` makes stickers from a folder with pretend AI, all on the computer.
