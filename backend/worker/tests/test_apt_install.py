"""tools/apt-install.sh: a package server that hangs costs a minute, not the run. sudo and apt-get are stand-ins."""
from __future__ import annotations

import os
import shutil
import subprocess
from pathlib import Path

import pytest

SCRIPT = Path(__file__).parent.parent / "tools" / "apt-install.sh"
BASH = shutil.which("bash")
pytestmark = pytest.mark.skipif(not BASH or "system32" in BASH.lower(), reason="needs bash (not the WSL starter)")

# Each call is written down. The first $HANGS downloads never end; $BROKEN makes every download fail.
APT = """#!/usr/bin/env bash
echo "$*" >> calls
case "$*" in
  *" update "*) [ -z "${NO_LIST:-}" ] ;;
  *--download-only*)
    [ -z "${BROKEN:-}" ] || exit 100
    n=$(grep -c -- --download-only calls)
    [ "$n" -gt "${HANGS:-0}" ] || exec sleep 60 ;;
esac
"""
MIRRORS = "http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\nhttps://archive.ubuntu.com/ubuntu/\tpriority:2\n"


def install(tmp_path: Path, *packages: str, mirrors: str = MIRRORS, **env: str) -> tuple[int, list[str], str]:
    for name, text in (("sudo", '#!/usr/bin/env bash\nexec "$@"\n'), ("apt-get", APT)):
        (tmp_path / name).write_text(text, encoding="utf-8", newline="\n")
        (tmp_path / name).chmod(0o755)
    (tmp_path / "mirrors").write_text(mirrors, encoding="utf-8", newline="\n")
    run = subprocess.run(
        [str(BASH), "-c", f'PATH="$PWD:$PATH" bash "{SCRIPT.as_posix()}" "$@"', "bash", *packages], cwd=tmp_path,
        env={**os.environ, "APT_DOWNLOAD_SECONDS": "1", "APT_MIRRORS": "mirrors", **env}, timeout=50, check=False,
        capture_output=True)
    calls = (tmp_path / "calls").read_text(encoding="utf-8").splitlines() if (tmp_path / "calls").exists() else []
    kinds = ["update" if " update " in f"{c} " else "download" if "--download-only" in c else "install" for c in calls]
    assert all(c.endswith(" ".join(packages)) for c, kind in zip(calls, kinds, strict=True) if kind != "update")
    return run.returncode, kinds, (tmp_path / "mirrors").read_text(encoding="utf-8")


def test_a_normal_day(tmp_path):
    assert install(tmp_path, "ffmpeg", "libfribidi0") == (0, ["update", "download", "install"], MIRRORS)


def test_a_download_that_hangs_is_tried_again_elsewhere(tmp_path):
    code, kinds, mirrors = install(tmp_path, "ffmpeg", HANGS="1")
    assert (code, kinds) == (0, ["update", "download", "update", "download", "install"])
    assert mirrors == "https://archive.ubuntu.com/ubuntu/\tpriority:2\n"


def test_the_only_mirror_is_kept(tmp_path):
    only = "http://azure.archive.ubuntu.com/ubuntu/\tpriority:1\n"
    assert install(tmp_path, "ffmpeg", mirrors=only, HANGS="1")[2] == only


def test_an_old_package_list_will_do(tmp_path):
    assert install(tmp_path, "ffmpeg", NO_LIST="1")[:2] == (0, ["update", "download", "install"])


def test_it_fails_when_nothing_can_be_had(tmp_path):
    assert install(tmp_path, "ffmpeg", BROKEN="1")[:2] == (1, ["update", "download"] * 3)
