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


SPLIT = "An app: its own repository\n\nSplit from stickerlyv2 at 0000000; the history stays there."


def run(folder: Path, *args: str) -> None:
    subprocess.run(["git", *args], cwd=folder, check=True, capture_output=True)


def commit(folder: Path, files: dict[str, str], message: str) -> None:
    put(folder, files)
    run(folder, "add", "-A")
    run(folder, "commit", "-q", "-m", message)


def repository(folder: Path, files: dict[str, str], message: str = "first") -> Path:
    folder.mkdir(parents=True)
    for args in (["init", "-q", "-b", "main"], ["config", "user.name", "Test"], ["config", "user.email", "test@example.invalid"],
                 ["config", "core.safecrlf", "false"]):
        run(folder, *args)
    commit(folder, files, message)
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
        there = repository(self.box / "there", {"a.txt": "old", "old.txt": "x"}, SPLIT)
        commit(there, {"theirs.txt": "x"}, "Theirs")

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
            self.assertEqual(split.git("status", "--porcelain", cwd=there).split(), ["A", split.RECORD, "M", "a.txt", "A", "b.txt", "D", "old.txt"])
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

    def update(self, here: Path, there: Path, files: dict[str, str], **more) -> list[str]:
        def build(name, target, where):
            put(target, files)
            return []
        with patch.object(split, "ROOT", here), patch.object(split, "build", build), patch.object(split.git, "__kwdefaults__", {"cwd": here}):
            return split.update("app", there, {}, **more)

    def test_update_never_wipes_work_committed_only_in_the_other_repository(self):
        here = repository(self.box / "here", {"a.txt": "here", "gone.txt": "x"})
        run(here, "rm", "-q", "gone.txt")
        there = repository(self.box / "there", {"a.txt": "split"}, SPLIT)
        commit(there, {"a.txt": "newer", "gone.txt": "newer"}, "Work done there")
        said = "\n".join(self.update(here, there, {"a.txt": "here"}))
        self.assertEqual((there / "a.txt").read_text(), "newer")
        self.assertTrue((there / "gone.txt").is_file())
        self.assertEqual(split.git("status", "--porcelain", cwd=there), "")
        self.assertIn("Work done there", said)

    def test_update_goes_on_from_its_own_record_after_the_result_was_committed(self):
        here = repository(self.box / "here", {"a.txt": "x"})
        there = repository(self.box / "there", {"a.txt": "split"}, SPLIT)
        self.update(here, there, {"a.txt": "second", "b.txt": "b"})
        commit(there, {}, "Bring up to date")
        self.update(here, there, {"a.txt": "third"})  # b.txt is gone here, and was never touched there
        self.assertEqual((there / "a.txt").read_text(), "third")
        self.assertFalse((there / "b.txt").exists())

    def test_update_sees_work_committed_together_with_the_tools_result(self):
        here = repository(self.box / "here", {"a.txt": "x"})
        there = repository(self.box / "there", {"a.txt": "split"}, SPLIT)
        self.update(here, there, {"a.txt": "second"})
        commit(there, {"a.txt": "fixed there"}, "Bring up to date, and a fix")
        said = "\n".join(self.update(here, there, {"a.txt": "third"}))
        self.assertIn("Bring up to date, and a fix", said)
        self.assertEqual((there / "a.txt").read_text(), "fixed there")
        self.update(here, there, {"a.txt": "fixed there", "b.txt": "b"})  # the fix was brought here: nothing can be lost
        self.assertTrue((there / "b.txt").is_file())

    def test_replace_takes_the_named_file_and_never_deletes_one_changed_there(self):
        here = repository(self.box / "here", {"a.txt": "x"})
        there = repository(self.box / "there", {"a.txt": "split", "c.txt": "split"}, SPLIT)
        commit(there, {"a.txt": "newer", "c.txt": "newer"}, "Work done there")
        self.assertIn("NOTHING", self.update(here, there, {"a.txt": "here"}, replace=("a.txt",))[0])  # c.txt was not named
        self.assertEqual((there / "a.txt").read_text(), "newer")
        said = self.update(here, there, {"a.txt": "here"}, replace=("a.txt", "c.txt"))
        self.assertIn("app: c.txt exists only there and was kept", said)
        self.assertEqual(((there / "a.txt").read_text(), (there / "c.txt").read_text()), ("here", "newer"))

    def test_update_leaves_a_repository_alone_that_is_behind_its_remote(self):
        here = repository(self.box / "here", {"a.txt": "x"})
        remote = repository(self.box / "remote", {"a.txt": "split"}, SPLIT)
        run(self.box, "clone", "-q", str(remote), "there")
        commit(remote, {"a.txt": "newer"}, "Pushed from elsewhere")
        said = self.update(here, self.box / "there", {"a.txt": "here"})
        self.assertIn("is behind its GitHub copy by 1 commits", said[0])
        self.assertEqual((self.box / "there/a.txt").read_text(), "split")

    def test_a_new_repository_starts_with_a_record_and_can_be_updated(self):
        here = repository(self.box / "here", {"a.txt": "x"})

        def build(name, target, where):
            put(target, {"a.txt": "one"})
            return []
        with patch.object(split, "ROOT", here), patch.object(split, "build", build), patch.object(split.git, "__kwdefaults__", {"cwd": here}), \
                patch.dict("os.environ", {"GIT_CONFIG_COUNT": "2", "GIT_CONFIG_KEY_0": "user.name", "GIT_CONFIG_VALUE_0": "Test",
                                          "GIT_CONFIG_KEY_1": "user.email", "GIT_CONFIG_VALUE_1": "test@example.invalid"}):
            split.make("main", self.box / "there", {}, False)
        self.assertIn(split.RECORD, split.git("ls-files", cwd=self.box / "there"))
        self.update(here, self.box / "there", {"a.txt": "two"})
        self.assertEqual((self.box / "there/a.txt").read_text(), "two")


if __name__ == "__main__":
    unittest.main()
