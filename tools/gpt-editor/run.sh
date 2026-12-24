#!/usr/bin/env bash
# One GPT editor task on the owner's Oracle VPS (docs/GPT_EDITOR.md). Called by stickerdock-editor@<task>.service.
# The Supabase keys come from ~/stickerdock-editor/.env, or until that exists from the collector's .env; Codex never sees them (stickerworker/editor/codex.clean_env).
# One task at a time: a second one waits up to 20 minutes for the lock, then gives up.
set -euo pipefail
task="${1:?usage: run.sh trends|review|captions [--dry-run]}"
shift
home="$HOME/stickerdock-editor"
set -a
[ -f "$home/.env" ] && . "$home/.env" || . "$HOME/handnavigate/windows-agent/.env"
set +a
export STICKERWORKER_NO_DOTENV=1 PATH="$HOME/.local/bin:$PATH"
exec flock -w 1200 "$home/editor.lock" "$home/venv/bin/python" -m stickerworker editor "$task" "$@"
