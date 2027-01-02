"""The whole way with invented rows: save, check, prepare, restore, save again, compare. Real migrations, real psycopg, and the in-process
Postgres of backend/supabase/test. Needs node, `npm ci` in backend/supabase/test, and psycopg.   Run: python -m unittest discover tools/db-backup
"""
import contextlib
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import db_backup as backup  # noqa: E402
from db_backup import Refused, migrate  # noqa: E402

try:
    import psycopg
except ImportError:
    psycopg = None

LIVE = {"SUPABASE_DB_HOST": "aws-0-x.pooler.supabase.com", "SUPABASE_DB_USER": "postgres.livecode", "SUPABASE_DB_PASSWORD": "x"}


def uid(n: int) -> str:
    return f"00000000-0000-4000-8000-{n:012d}"


HEX = [f"{n:064x}" for n in range(20)]
VECTOR = "[" + ",".join(str((n - 190) / 7) for n in range(384)) + "]"
ODD = "tab\there, line\nbreak, back\\slash, \\N, \"quotes\" 'and' {braces}, प्यार 😂"
EXTRA = """create table public."Odd, name" (n int, twice int generated always as (n * 2) stored, always bigint generated always as identity,
  "a ""b" text, bytes bytea, span interval, price numeric, real8 float8, raw json, at timestamptz, many text[], grid int[][])"""
ROWS = f"""
insert into auth.users(id, email) values ('{uid(1)}', 'one@example.test'), ('{uid(2)}', null);
insert into admins(user_id, email) values ('{uid(1)}', 'one@example.test');
update settings set value = '{{"mail": false, "big": 12345678901234567890.10, "on": true}}', updated_at = '2026-01-02 03:04:05.678901+05:30' where key = 'report_clock';
insert into source_images(id, sha256, storage_path, mime, bytes, site, tags, prescreen_score, embedding, search_text, analysis)
  values ('{uid(10)}', '{HEX[1]}', 'a/1', 'image/png', 5, 'upload', array['a,b', 'c"d', '', 'null', null], 0.1, '{VECTOR}', 'left as it was', '{{"b": 1, "a": [null]}}');
insert into trends(id, title) values ('{uid(20)}', 'Diwali');
insert into stickers(id, source_id, trend_id, recipe, kind, file_path, sha256, bytes, caption, status, search_text, published_at, updated_at) values
  ('{uid(30)}', '{uid(10)}', '{uid(20)}', 'caption', 'static', 's/1', '{HEX[2]}', 9, $q${ODD}$q$, 'published', 'old text', '2020-01-01', '2021-01-01'),
  ('{uid(31)}', null, null, 'upload', 'static', 's/2', '{HEX[3]}', 9, '', 'published', null, null, '2021-01-01'),
  ('{uid(32)}', null, null, 'upload', 'static', 's/3', '{HEX[4]}', 9, null, 'draft', null, null, '2021-01-01');
insert into creator_profiles(id, user_id, pseudonym) values ('{uid(40)}', '{uid(2)}', 'maker_0123456789ab'), ('{uid(41)}', null, 'maker_0123456789ac');
insert into packs(id, title, kind, cover_sticker_id, version, sticker_count, status, creator_id, updated_at)
  values ('{uid(50)}', 'Pack', 'static', '{uid(31)}', 7, 99, 'published', '{uid(40)}', '2021-01-01');
insert into pack_items(pack_id, sticker_id, position) values ('{uid(50)}', '{uid(31)}', 1), ('{uid(50)}', '{uid(30)}', 0);
insert into pack_item_removals(pack_id, sticker_id, sha256) values ('{uid(50)}', '{uid(32)}', '{HEX[4]}');
insert into reports(id, target_type, target_id, reason, ticket, contact_email, reporter, due_at) values
  ('{uid(60)}', 'sticker', '{uid(30)}', 'sexual', 'SD-AAAAA', 'reporter@example.test', '{HEX[5]}', '2020-01-01'),
  ('{uid(61)}', 'sticker', '{uid(30)}', 'minor', 'SD-BBBBB', null, '{HEX[6]}', null), ('{uid(62)}', 'sticker', '{uid(30)}', 'other', 'SD-CCCCC', null, null, null);
insert into report_mails(report_id, kind, body) values ('{uid(60)}', 'received', 'one'), ('{uid(60)}', 'answer', 'two');
delete from report_mails where body = 'two';
insert into takedowns(sha256, reason, report_id) values ('{HEX[7]}', 'person', '{uid(60)}');
insert into ai_calls(id, provider, model, purpose, ok) values (3, 'p', 'm', 'judge', true); select setval('ai_calls_id_seq', 41);
insert into worker_runs(stage, summary) values ('judge', 'null');
insert into auth_email_sends default values;
insert into collection_queue(topics, sources, image_limit) values (array['a'], array['pinterest'], 20);
insert into sticker_submissions(creator_id, source_id, ai_generated) values ('{uid(40)}', '{uid(10)}', false);
insert into creator_pack_proposals(id, creator_id, title, kind, rating, sticker_ids)
  values ('{uid(70)}', '{uid(40)}', 'Mine', 'static', 'general', array['{uid(30)}', '{uid(31)}', '{uid(32)}']::uuid[]);
insert into creator_pack_reviews(proposal_id, decision, reviewed_by) values ('{uid(70)}', 'rejected', '{uid(1)}');
insert into source_intake_records(source_id, sha256, storage_path, mime, bytes, site, collector, collected_at)
  values ('{uid(10)}', '{HEX[1]}', 'a/1', 'image/png', 5, 'upload', 'admin', '2026-01-01');
insert into source_collections(label) values ('Mine');
insert into sticker_embeddings(sticker_id, model, dim, vector) values ('{uid(30)}', 'm', 2, '[0.10, 1e-7]');
insert into sticker_grades(sticker_id, grade, graded_by) values ('{uid(30)}', 'good', '{uid(1)}');
insert into sticker_popularity(sticker_id) values ('{uid(30)}');
insert into sticker_uses(sticker_id, kind, who) values ('{uid(30)}', 'save', '{HEX[8]}');
insert into sync_accounts(id, code_hash, code_made_at) values ('{uid(80)}', '{HEX[9]}', '2026-01-01');
insert into sync_phones(user_id, account_id) values ('{uid(2)}', '{uid(80)}');
insert into sync_tries(user_id) values ('{uid(2)}');
insert into sticker_likes(sticker_id, account_id) values ('{uid(30)}', '{uid(80)}');
insert into sticker_unlikes(sticker_id, account_id, changed_at) values ('{uid(31)}', '{uid(80)}', '2026-01-01');
insert into backup_files(path, account_id, sha256, bytes) values ('b/1', null, '{HEX[10]}', 4);
insert into cloud_backups(account_id, made_by, manifest, files, bytes) values ('{uid(80)}', '{uid(2)}', '{{"stickers": [], "packs": []}}', '{{}}', 4);
insert into editorial_channels(id, name) values ('{uid(90)}', 'Desi Dost');
insert into owner_packs(id, title, kind, rating, category, ai_generated, editorial_channel_id) values ('{uid(91)}', 'Own', 'static', 'general', 'funny', false, '{uid(90)}');
insert into owner_pack_items(owner_pack_id, position, sha256, bytes) values ('{uid(91)}', 0, '{HEX[11]}', 4);
insert into removed_files(bucket, name) values ('stickers', 's/9');
insert into title_checks(kind, name) values ('film', 'Sholay');
insert into public."Odd, name"(n, "a ""b", bytes, span, price, real8, raw, at, many, grid) values
  (1, $q${ODD}$q$, '\\x00ff0a', '1 year -2 days 03:04:05.6', 1.500, 0.1::float8 + 0.2, '{{"z":1,  "a": 1.0}}', 'infinity', array[$q${ODD}$q$, null], '{{{{1,2}},{{3,4}}}}'),
  (null, null, null, null, 'NaN', '-Infinity', null, '0044-03-15 12:00+00 BC', '{{}}', null), (1, '', '', '0', 0, '-0', 'null', now(), null, null);
"""


class WithoutDatabase(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name).resolve()

    def test_the_folder_is_new_outside_git_and_for_one_person(self):
        (self.folder / "repo" / ".git").mkdir(parents=True)
        (self.folder / "repo" / "deep").mkdir()
        for place, why in ((self.folder / "repo" / "deep" / "x", "Git repository"), (HERE / "x", "Git repository"), (self.folder / "repo", "Git repository"),
                           (self.folder, "exists already"), (self.folder / "no" / "x", "does not exist")):
            with self.subTest(place), self.assertRaisesRegex(Refused, why):
                backup.private_folder(place)
        with mock.patch.object(backup, "connect") as connect, mock.patch.object(migrate, "with_dotenv", return_value=LIVE), \
                contextlib.redirect_stderr(io.StringIO()) as said:
            self.assertEqual(backup.main(["save", str(HERE / "x")]), 1)
        connect.assert_not_called()
        self.assertIn("Git repository", said.getvalue())
        made = backup.private_folder(self.folder / "new")
        with backup.private_file(made / "file") as out:
            out.write(b"x\n")
        self.assertEqual((made / "file").read_bytes(), b"x\n")
        for path in (made, made / "file"):
            if os.name == "nt":
                rights = subprocess.run(["icacls", path], capture_output=True, text=True, check=True).stdout.replace(str(path), "")
                self.assertEqual(rights.count(":("), 1, rights)  # one person has rights, nobody else
            else:
                self.assertEqual(path.stat().st_mode & 0o077, 0)

    def test_the_live_project_is_refused_by_every_name_it_has(self):
        manifest = {"source": sorted(backup.project_names({**LIVE, "SUPABASE_DB_USER": "postgres.oldcode"}, "SUPABASE_DB_"))}
        new = {"RESTORE_DB_HOST": LIVE["SUPABASE_DB_HOST"], "RESTORE_DB_USER": "postgres.newcode", "RESTORE_DB_PASSWORD": "y"}
        settings = backup.restore_settings({**LIVE, **new}, manifest)
        self.assertEqual((settings["user"], settings["password"], settings["sslmode"]), ("postgres.newcode", "y", "require"))
        with self.assertRaisesRegex(Refused, "RESTORE_DB_HOST"):
            backup.restore_settings(LIVE, manifest)
        for change in ({"RESTORE_DB_USER": "postgres.livecode"}, {"RESTORE_DB_USER": "postgres.oldcode"},
                       {"RESTORE_DB_HOST": "DB.livecode.supabase.co", "RESTORE_DB_USER": "postgres"}, {"SUPABASE_URL": "https://newcode.supabase.co"}):
            with self.subTest(change), self.assertRaisesRegex(Refused, "live project"):
                backup.restore_settings({**LIVE, **new, **change}, manifest)
        with self.assertRaisesRegex(Refused, "names no project"):
            backup.restore_settings({**LIVE, **new, "RESTORE_DB_USER": "postgres"}, manifest)

    def test_a_circle_of_tables_is_named(self):
        to = lambda name: {"references": [{"schema": "public", "table": name}]}  # noqa: E731
        self.assertEqual(backup.in_order({"a": to("b"), "b": to("b")}), ["b", "a"])
        with self.assertRaisesRegex(Refused, "circle.*a, b"):
            backup.in_order({"a": to("b"), "b": to("a")})


@unittest.skipUnless(psycopg and shutil.which("node") and (HERE.parents[1] / "backend/supabase/test/node_modules").is_dir(), "needs psycopg, node and npm ci")
class WholeWay(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        first = min(f.name for f in migrate.MIGRATIONS.glob("*.sql"))
        cls.server = subprocess.Popen(["node", str(HERE / "pglite_server.mjs"), first], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
        cls.addClassCleanup(cls.stop)
        said = cls.server.stdout.readline()
        if not said:
            raise RuntimeError(f"the test database did not start, node ended with {cls.server.wait(30)}")
        cls.ports = json.loads(said)
        cls.old, cls.new = (backup.connect({"host": "127.0.0.1", "port": port, "user": "postgres", "sslmode": "disable"}) for port in cls.ports)
        cls.addClassCleanup(cls.old.close)
        cls.addClassCleanup(cls.new.close)
        folder = tempfile.TemporaryDirectory()
        cls.addClassCleanup(folder.cleanup)
        cls.folder = Path(folder.name).resolve()
        cls.old.execute(migrate.LEDGER)  # the shared test database applies the files without the list that migrate.py keeps
        for name, sha, _ in migrate.pending({}):
            cls.old.execute("insert into stickerdock_migrations(name, sha256) values (%s, %s)", (name, sha))
        cls.old.execute(EXTRA)
        cls.old.execute("set session_replication_role = replica")  # rows as they stand after years, not as new ones
        cls.old.execute(ROWS)
        cls.old.execute("reset session_replication_role")

    @classmethod
    def stop(cls):
        cls.server.stdin.close()
        cls.server.wait(30)
        cls.server.stdout.close()

    def refused(self, why, **options):
        with self.assertRaisesRegex(Refused, why):
            backup.restore(self.new, self.folder / "first", **options)

    def one(self, conn, sql):
        return conn.execute(sql).fetchone()[0]

    def test_whole_way(self):
        old, new = self.old, self.new
        first = backup.save(old, self.folder / "first", ["livecode"])
        self.assertEqual(backup.check(self.folder / "first"), json.loads(json.dumps(first)))
        self.assertEqual((first["last_migration"], first["counters"]["ai_calls_id_seq"], first["tables"]["reports"]["rows"]),
                         (max(first["migrations"]), [41, True], 3))
        empty = [n for n, t in first["tables"].items() if not t["rows"]]
        if empty:
            print("\nNo invented row yet for: " + ", ".join(empty))
        self.assertLess(len(empty), 5)

        with self.subTest("a damaged copy is noticed"):
            for number, (file, change, why) in enumerate((("reports.copy", lambda b: b.replace(b"SD-AAAAA", b"SD-AAAAB"), "reports: the file was changed"),
                    ("reports.copy", lambda b: b[:b.index(b"\n") + 1], "reports: 1 rows, there should be 3"), ("reports.copy", None, "reports: the file is missing"),
                    ("manifest.json", lambda b: b.replace(b'"rows": 3', b'"rows": 2'), "manifest.json was changed"), ("manifest.json", None, "no finished backup"))):
                copy = shutil.copytree(self.folder / "first", self.folder / f"damaged{number}")
                (copy / file).write_bytes(change((copy / file).read_bytes())) if change else (copy / file).unlink()
                with self.assertRaisesRegex(Refused, why):
                    backup.check(copy)

        with self.subTest("a save that fails leaves nothing"):
            with mock.patch.object(backup, "digest", side_effect=OSError("disk full")), self.assertRaises(OSError):
                backup.save(old, self.folder / "failed")
            self.assertFalse((self.folder / "failed").exists())

        # The database it came from, reached under another address.
        for action in (lambda: backup.restore(old, self.folder / "first"), lambda: backup.prepare(old, first)):
            with self.assertRaisesRegex(Refused, "the backup came from"):
                action()

        self.refused("same migrations")
        with self.assertRaisesRegex(Refused, "differ from the ones"):
            backup.prepare(new, {**first, "migrations": {**first["migrations"], first["last_migration"]: "0" * 64}})
        # A backup from before the last migration: prepare stops there.
        before = dict(list(first["migrations"].items())[:-1])
        self.assertEqual(backup.prepare(new, {**first, "migrations": before}), list(before))
        self.refused("same migrations.*" + first["last_migration"])
        self.assertEqual(backup.prepare(new, first), [first["last_migration"]])
        with self.assertRaisesRegex(Refused, "newer than the backup"):
            backup.prepare(new, {**first, "migrations": before})
        fresh = [n for n in backup.shape(new) if self.one(new, f"select exists (select 1 from {backup.table(n)})")]
        self.assertEqual(fresh, sorted([*backup.SEEDED, backup.LEDGER]), "a migration fills another table: add it to SEEDED")

        self.refused("Odd, name.*collector makes its own|collector makes its own.*Odd, name")
        new.execute(EXTRA.replace("price numeric", "price float8"))
        self.refused("built differently here: Odd, name")
        new.execute('drop table public."Odd, name"')
        new.execute(EXTRA)
        new.execute("create schema cron; create table cron.job(jobname text, active boolean); insert into cron.job values ('report-clock', true)")
        self.refused(r"select cron.unschedule\('report-clock'\)")
        new.execute("delete from cron.job")
        self.refused("Sign-in accounts are missing.*sync_phones 1")
        new.execute("insert into trends(title) values ('in use')")
        self.refused("not empty.*trends")
        new.execute("delete from trends")

        with self.subTest("without the sign-in accounts"):
            result = backup.restore(new, self.folder / "first", without_accounts=True)
            self.assertEqual(result["left_out"], {"admins": 1, "creator_profiles": 1, "creator_pack_reviews": 1, "sticker_grades": 1, "sync_phones": 1, "sync_tries": 1})
            self.assertEqual([self.one(new, f"select count(*) from {t}") for t in ("admins", "sync_phones", "sync_accounts", "creator_profiles", "sticker_likes")], [0, 0, 1, 2, 1])
            self.assertEqual(self.one(new, "select count(user_id) from creator_profiles"), 0)
            new.execute("truncate " + ", ".join(backup.table(n) for n in first["tables"] if n != backup.LEDGER))

        # The accounts are back. A restore that breaks half way keeps nothing, and its triggers work again.
        new.execute(f"insert into auth.users(id) values ('{uid(1)}'), ('{uid(2)}')")
        new.execute("alter table packs disable trigger packs_touch; alter table packs enable always trigger packs_meta_version")
        states = "select array_agg(tgname::text || tgenabled::text order by tgname) from pg_trigger where not tgisinternal"
        trigger_states = self.one(new, states)
        real, calls = backup.lines_of, []
        def one_row_less(conn, name, about):
            calls.append(name)
            yield from list(real(conn, name, about))[1 if name == "stickers" else 0:]
        with mock.patch.object(backup, "lines_of", one_row_less), self.assertRaisesRegex(RuntimeError, "stickers: the rows read back"):
            backup.restore(new, self.folder / "first")
        self.assertIn("source_images", calls)
        self.assertEqual([self.one(new, "select count(*) from source_images"), self.one(new, states)], [0, trigger_states])

        # The command itself, as a person runs it.
        env = {**LIVE, "RESTORE_DB_HOST": "127.0.0.1", "RESTORE_DB_USER": "postgres", "RESTORE_DB_PASSWORD": "x", "RESTORE_DB_PORT": str(self.ports[1]), "RESTORE_DB_SSLMODE": "disable"}
        said = io.StringIO()
        new.close()
        with mock.patch.dict(os.environ, env), mock.patch.object(migrate, "with_dotenv", dict), contextlib.redirect_stdout(said):
            self.assertEqual(backup.main(["restore", str(self.folder / "first")]), 0)
        self.assertIn("read back and compared", said.getvalue())
        self.assertIn("Files in storage", said.getvalue())
        new = type(self).new = backup.connect({"host": "127.0.0.1", "port": self.ports[1], "user": "postgres", "sslmode": "disable"})
        self.addCleanup(new.close)

        second = backup.save(new, self.folder / "second")
        for name in first["tables"]:
            if name != backup.LEDGER:
                self.assertEqual((self.folder / "first" / f"{name}.copy").read_bytes(), (self.folder / "second" / f"{name}.copy").read_bytes(), name)
        self.assertEqual({n: t["sha256"] for n, t in first["tables"].items() if n != backup.LEDGER}, {n: t["sha256"] for n, t in second["tables"].items() if n != backup.LEDGER})
        self.assertEqual((first["counters"], first["salt_mark"], first["migrations"]), (second["counters"], second["salt_mark"], second["migrations"]))
        same = """select md5(string_agg(t::text, '|' order by t::text)) from public."Odd, name" t"""  # the computed column too
        self.assertEqual(self.one(old, same), self.one(new, same))
        self.assertEqual(self.one(new, states), trigger_states)
        self.assertEqual(self.one(new, "select count(*) from report_mails"), 1)

        # It is a working database again: numbers go on, triggers run.
        self.assertEqual(self.one(new, "insert into ai_calls(provider, model, purpose, ok) values ('p', 'm', 'x', true) returning id"), 42)
        self.assertEqual(self.one(new, f"insert into report_mails(report_id, kind, body) values ('{uid(60)}', 'answer', 'x') returning id"), 3)
        self.assertRegex(self.one(new, f"insert into reports(target_type, target_id, reason) values ('pack', '{uid(50)}', 'other') returning ticket"), "^SD-")
        with self.assertRaisesRegex(Refused, "the backup came from|not empty"):
            backup.restore(new, self.folder / "first")


if __name__ == "__main__":
    unittest.main()
