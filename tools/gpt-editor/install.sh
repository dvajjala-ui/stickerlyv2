#!/usr/bin/env bash
# Run on the VPS from a copy of this folder, after backend/worker is at ~/stickerdock-editor/worker:
#   bash install.sh
# Needs Codex signed in (`~/.local/bin/codex login --device-auth`, done by the owner) and SUPABASE_URL and
# SUPABASE_SECRET_KEY in ~/stickerdock-editor/.env (without that file it reads the collector's .env).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
home="$HOME/stickerdock-editor"
units="$HOME/.config/systemd/user"
mkdir -p "$home" "$units"
[ -x "$home/venv/bin/python" ] || python3 -m venv "$home/venv"
"$home/venv/bin/pip" install -q --upgrade pip
"$home/venv/bin/pip" install -q --force-reinstall --no-deps "$home/worker"
"$home/venv/bin/pip" install -q "$home/worker" imageio-ffmpeg
install -m 755 "$here/run.sh" "$home/run.sh"
install -m 644 "$here"/stickerdock-editor@.service "$here"/stickerdock-editor-*.timer "$units/"
systemctl --user daemon-reload
systemctl --user enable --now stickerdock-editor-trends.timer stickerdock-editor-review.timer \
  stickerdock-editor-captions.timer
systemctl --user list-timers 'stickerdock-editor-*' --no-pager
