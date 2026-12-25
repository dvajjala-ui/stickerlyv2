#!/usr/bin/env bash
# Install Ubuntu packages on a GitHub machine: bash tools/apt-install.sh ffmpeg libfribidi0
#
# On 25 Dec 2026 a plain `apt-get install ffmpeg` (14 seconds on other days) hung until GitHub stopped the job after 15
# minutes, before any test ran. The live run installs its packages the same way and would have lost its turn.
# So a download that doesn't finish is stopped and tried again, from the second try on without GitHub's nearest mirror.
# Only downloads are stopped: the installing itself needs no network, and killing it halfway breaks the package list.
set -u
update_limit=${APT_UPDATE_SECONDS:-45}
download_limit=${APT_DOWNLOAD_SECONDS:-75}
mirrors=${APT_MIRRORS:-/etc/apt/apt-mirrors.txt}
apt=(apt-get -o Acquire::Retries=2 -o Acquire::http::Timeout=15 -o Acquire::https::Timeout=15 -o DPkg::Lock::Timeout=30)

[ $# -gt 0 ] || { echo "usage: apt-install.sh package..." >&2; exit 2; }

for try in 1 2 3; do
  if [ "$try" -gt 1 ] && [ -f "$mirrors" ] && grep -qv 'azure\.archive' "$mirrors"; then
    sudo sed -i '/azure\.archive/d' "$mirrors"
  fi
  # A failed update is no reason to stop: the machine comes with a package list that is usually good enough.
  sudo timeout -k 5 "$update_limit" "${apt[@]}" update -qq || echo "try $try: no fresh package list"
  if sudo timeout -k 5 "$download_limit" "${apt[@]}" install -y --no-install-recommends --download-only "$@"; then
    sudo "${apt[@]}" install -y --no-install-recommends --no-download "$@" && exit 0
  fi
  echo "try $try: $* not installed"
done
exit 1
