"""Run: python -m unittest discover tools/split"""
import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import split


def put(folder: Path, files: dict[str, str]) -> None:
    for name, text in files.items():
        split.write(folder / name, text)


def repository(folder: Path, files: dict[str, str]) -> Path:
    put(folder, files)
    for args in (["init", "-q", "-b", "main"], ["config", "user.name", "Test"], ["config", "user.email", "test@example.invalid"],
                 ["config", "core.safecrlf", "false"], ["add", "-A"], ["commit", "-q", "-m", "first"]):
        subprocess.run(["git", *args], cwd=folder, check=True, capture_output=True)
    return folder


class Split(unittest.TestCase):
    def setUp(self):
        box = tempfile.TemporaryDirectory()
        self.addCleanup(box.cleanup)
        self.box = Path(box.name)

    def test_links_and_mentions_point_to_the_repository_that_holds_the_file(self):
        here, there = self.box / "here", self.box / "there"
        put(here, {"docs/RULES.md": "", "docs/raw.md": "", "docs/mine.md": "", "docs/collector.md": "", "backend/worker/rank.py": ""})
        put(there, {"docs/mine.md": "[rules](RULES.md#words), [raw](raw.md), [gone](gone.md), [web](https://a.example), [me](mine.md).\n"
                                    "[collector](collector.md).\n"
                                    "See backend/worker/rank.py, docs/mine.md and docs/gone.md.\n"})
        where = {"docs/RULES.md": "stickerdock-factory", "backend/worker/rank.py": "stickerdock-factory", "docs/mine.md": "stickerdock-app",
                 "docs/collector.md": "handNavigation"}
        with patch.object(split, "ROOT", here):
            self.assertEqual(split.relink("app", there, where), ["app: docs/mine.md links to gone.md"])
            split.say_whose(there, where, "docs/")
        self.assertEqual((there / "docs/mine.md").read_text(encoding="utf-8"),
                         f"[rules]({split.GITHUB}stickerdock-factory/blob/main/docs/RULES.md#words), [raw]({split.GITHUB}stickerlyv2/blob/main/docs/raw.md), "
                         "[gone](gone.md), [web](https://a.example), [me](mine.md).\n"
                         f"[collector]({split.GITHUB}handNavigation/blob/stickerdock-docs/docs/collector.md).\n"
                         "See stickerdock-factory/backend/worker/rank.py, docs/mine.md and docs/gone.md.\n")

    def test_update_changes_what_changed_here_and_keeps_what_only_the_other_has(self):
        here = repository(self.box / "here", {"a.txt": "new", "old.txt": "x"})
        subprocess.run(["git", "rm", "-q", "old.txt"], cwd=here, check=True)
        there = repository(self.box / "there", {"a.txt": "old", "old.txt": "x", "theirs.txt": "x"})

        def build(name, target, where):
            put(target, {"a.txt": "new", "b.txt": "b"})
            return []
        with patch.object(split, "ROOT", here), patch.object(split, "build", build), patch.object(split.git, "__kwdefaults__", {"cwd": here}):
            put(there, {"a.txt": "being worked on"})
            self.assertEqual(split.update("app", there, {}), ["app: has open changes, left as it is"])
            self.assertEqual((there / "a.txt").read_text(), "being worked on")
            put(there, {"a.txt": "old"})
            said = split.update("app", there, {})
            self.assertIn("app: theirs.txt exists only there and was kept", said)
            self.assertEqual(split.git("status", "--porcelain", cwd=there).split(), ["M", "a.txt", "A", "b.txt", "D", "old.txt"])
            self.assertEqual(split.update("app", self.box / "nowhere", {}), ["app: not there, skipped"])

    def test_every_service_gets_files_and_the_shared_rules(self):
        where = split.homes()
        self.assertEqual(set(where.values()), {f"stickerdock-{name}" for name in [*split.SERVICES, "main"]} | {"handNavigation"})
        for path in split.files(split.COLLECTOR):
            self.assertEqual(where[path], "handNavigation")
        for path in split.files(["docs/research/app-breakdowns", "docs/research/stickerly-library-import.md", "docs/research/stickerly-reference-pull.md"]):
            self.assertEqual(where[path], "stickerdock-app")
        for name in split.SERVICES:
            self.assertIn("## Rules every service keeps", split.guide(name, split.SERVICES[name]))
            self.assertTrue((split.ROOT / split.HERE / "next" / f"{name}.md").is_file())


if __name__ == "__main__":
    unittest.main()
