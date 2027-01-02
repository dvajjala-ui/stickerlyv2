"""What people and GitHub are told to install and run is there."""
from __future__ import annotations

import re
import tomllib
from pathlib import Path

import pytest

WORKER = Path(__file__).resolve().parents[1]
ROOT = WORKER.parents[1]
EXTRAS = tomllib.loads((WORKER / "pyproject.toml").read_text(encoding="utf-8"))["project"]["optional-dependencies"]


def test_github_runs_the_same_checks_as_we_do():
    assert any(need.startswith("ruff") for need in EXTRAS["dev"])
    workflow = (ROOT / ".github/workflows/worker.yml").read_text(encoding="utf-8")
    tests = workflow[workflow.index("  test:"):workflow.index("\n  run:")]
    assert "python -m ruff check ." in tests and "python -m pytest" in tests


@pytest.mark.parametrize("name", ["tools/go-live.ps1", ".github/workflows/worker.yml", "backend/worker/README.md",
                                  "backend/worker/AGENTS.md"])
def test_every_extra_that_is_named_exists(name):
    path = ROOT / name
    if not path.is_file():
        pytest.skip(f"{name} is not in this repository")  # go-live.ps1 stays behind when the factory moves out
    named = {extra.strip() for group in re.findall(r"\"\.\[([\w, ]+)\]", path.read_text(encoding="utf-8"))
             for extra in group.split(",")}
    assert named <= set(EXTRAS), named - set(EXTRAS)
