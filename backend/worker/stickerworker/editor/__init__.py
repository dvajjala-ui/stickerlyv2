"""The GPT editor: trends, captions and a daily review written by GPT through OpenAI's Codex command-line tool.

Owner, 10 Dec 2026: "latest news so trends can be added in stickers", "better sticker suggestion", and every day's
stickers "given as a single pic ... sent to gpt so it will analysis and tell", with the text generation on the GPT
side, through the owner's own ChatGPT login in the Codex CLI.

It runs on the owner's Oracle VPS (systemd timers, tools/editor-vm/), never on GitHub Actions: the repository is
public, and OpenAI's guide says a ChatGPT login must not be used for automation there. The worker on Actions and the
editor on the VPS only meet in the database:
- `trends`: rows with source "gpt_news" (editor/trends.py), read by the collection plan and the caption writer like
  Google Trends rows, and expired after 48 hours by the worker's trends stage;
- `source_images.analysis.editor`: the caption mailbox (editor/mailbox.py). With settings.editor.captions = "gpt" the
  worker's create stage leaves a picture's caption request there and waits up to settings.editor.wait_minutes; the
  editor answers in batches (editor/captions.py); the worker then puts GPT's lines through the same hard rules, craft
  gate, safety judge and ranking as its own writer's. No answer in time and the worker's own writer takes over;
- `stickers.quality_signals.editor_review`: the daily review of each published sticker (editor/review.py), with the
  day's summary in `worker_runs` (stage "editor_review"), which the admin's run list shows.

Every call goes through editor/codex.py, which switches off every Codex tool except web search for trends.
"""
