"""A private copy of StickerDock's database, and the way back into a new, empty one.

    python tools/db-backup/db_backup.py save <new folder>       read every row and write it there; changes nothing in the database
    python tools/db-backup/db_backup.py check <folder>          are the files whole? Needs no database
    python tools/db-backup/db_backup.py prepare <folder>        give a new, empty project the migrations this backup had
    python tools/db-backup/db_backup.py restore <folder>        put the rows into that project; all of it or nothing

save connects like backend/supabase/migrate.py (SUPABASE_DB_*). prepare and restore never use those settings: they read RESTORE_DB_HOST,
RESTORE_DB_PORT, RESTORE_DB_USER, RESTORE_DB_PASSWORD and RESTORE_DB_NAME, so nobody reaches the live project by habit. They also refuse
  - the project the backup came from, and the one in SUPABASE_DB_* or SUPABASE_URL, before connecting,
  - a database with the same random salt as the backup (made once per database by a migration): it is the source under another address,
  - a database with a row in any table that the migrations leave empty.
Needs psycopg (pip install "psycopg[binary]"), except for check.
"""
from __future__ import annotations

import argparse
import csv
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
from collections.abc import Callable, Iterable, Iterator
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "backend" / "supabase"))
import migrate  # noqa: E402

FORMAT = 1
LEDGER = "stickerdock_migrations"  # compared, not restored: it says when the migrations ran in that database
SEEDED = ("moderation_secret", "protected_people", "settings")  # the migrations put rows here; a restore replaces them
PRIVATE = """These files hold personal data: people who reported something, their mail addresses, admins, accounts and likes, and the secret
that hides who reported. Keep them on an encrypted disk, never in Git, a chat or a shared folder. Delete old copies."""
NOT_COVERED = """Not in this backup:
  - Files in storage: stickers, sources, submissions, backups, sounds. The rows only name them.
  - Sign-in accounts (schema auth). Without them, admins and sync phones have nobody to belong to.
  - Secrets in Vault, among them the address and key of the Gmail script.
  - Timers (pg_cron), sign-in settings, edge functions and their secrets.
  - Tables, functions and access rules: these come from the migrations in Git."""
# Text as exact as Postgres can write it, the same on both sides. row_security off: an error instead of silently fewer rows.
EXACT = """set local statement_timeout = 0; set local row_security = off; set local timezone = 'UTC'; set local datestyle = 'ISO, YMD';
set local intervalstyle = 'postgres'; set local extra_float_digits = 3; set local bytea_output = 'hex'; set local client_encoding = 'UTF8'"""


class Refused(RuntimeError):
    """Stopped on purpose; the message says why and what to do."""


def quoted(name: str) -> str:
    return '"' + name.replace('"', '""') + '"'


def table(name: str) -> str:
    return "public." + quoted(name)


# ---------------------------------------------------------------- the private folder
def allowed_folder(folder: Path) -> Path:
    folder = folder.expanduser().resolve()
    for place in (folder, *folder.parents):
        if (place / ".git").exists() or place.name == ".git":
            raise Refused(f"{folder} is inside the Git repository {place}, and all our repositories are public. Choose another place.")
    if folder.exists():
        raise Refused(f"{folder} exists already. Name a new folder, so that no older backup is touched.")
    if not folder.parent.is_dir():
        raise Refused(f"{folder.parent} does not exist.")
    return folder


def private_folder(folder: Path) -> Path:
    """Makes folder, which must be new, for this user only."""
    folder = allowed_folder(folder)
    folder.mkdir(mode=0o777 if os.name == "nt" else 0o700)  # with 700 Python adds rights on Windows that the next step would keep
    if os.name == "nt":
        try:
            system = Path(os.environ.get("SystemRoot", r"C:\Windows")) / "System32"
            who = subprocess.run([system / "whoami.exe", "/user", "/fo", "csv", "/nh"], capture_output=True, text=True, check=True).stdout
            sid = next(csv.reader([who.strip()]))[1]
            subprocess.run([system / "icacls.exe", folder, "/inheritance:r", "/grant:r", f"*{sid}:(OI)(CI)F"], capture_output=True, check=True)
        except (OSError, subprocess.CalledProcessError, IndexError, StopIteration) as error:
            folder.rmdir()
            raise Refused("Windows could not limit the folder to you alone. Choose a folder on a drive with NTFS.") from error
    elif folder.stat().st_mode & 0o077:
        folder.rmdir()
        raise Refused("This drive can't limit the folder to you alone. Choose another one.")
    return folder


def private_file(path: Path):
    return os.fdopen(os.open(path, os.O_WRONLY | os.O_CREAT | os.O_EXCL | getattr(os, "O_BINARY", 0), 0o600), "wb")


# ---------------------------------------------------------------- what the database looks like
def rows(conn: Any, sql: str, params: tuple = ()) -> list[tuple]:
    return conn.execute(sql, params or None).fetchall()


def shape(conn: Any) -> dict[str, dict]:
    """Every table in public with its columns, key and references. Views and tables of extensions are not ours to copy."""
    tables = {name: {"columns": [], "computed": [], "key": [], "references": []} for (name,) in rows(conn, """
        select c.relname::text from pg_class c where c.relnamespace = 'public'::regnamespace and c.relkind = 'r'
          and not exists (select 1 from pg_depend d where d.classid = 'pg_class'::regclass and d.objid = c.oid and d.deptype = 'e')
        order by c.relname::text collate "C" """)}
    for name, column, kind, computed, key in rows(conn, """
        select c.relname::text, a.attname::text, format_type(a.atttypid, a.atttypmod), a.attgenerated <> '',
               coalesce(a.attnum = any (i.indkey::int2[]), false)
          from pg_class c join pg_attribute a on a.attrelid = c.oid and a.attnum > 0 and not a.attisdropped
          left join pg_index i on i.indrelid = c.oid and i.indisprimary
         where c.relnamespace = 'public'::regnamespace and c.relkind = 'r' order by c.relname, a.attnum"""):
        if name in tables:
            tables[name]["computed" if computed else "columns"].append([column, kind])
            if key:
                tables[name]["key"].append(column)
    for name, columns, schema, target, targets, on_delete in rows(conn, """
        select c.relname::text, array(select a.attname::text from unnest(f.conkey) with ordinality k(n, o)
                 join pg_attribute a on a.attrelid = f.conrelid and a.attnum = k.n order by k.o),
               ns.nspname::text, t.relname::text, array(select a.attname::text from unnest(f.confkey) with ordinality k(n, o)
                 join pg_attribute a on a.attrelid = f.confrelid and a.attnum = k.n order by k.o), f.confdeltype::text
          from pg_constraint f join pg_class c on c.oid = f.conrelid join pg_class t on t.oid = f.confrelid
          join pg_namespace ns on ns.oid = t.relnamespace
         where f.contype = 'f' and c.relnamespace = 'public'::regnamespace order by c.relname, f.conname"""):
        if name in tables:
            tables[name]["references"].append({"columns": columns, "schema": schema, "table": target, "targets": targets, "on_delete": on_delete})
    return tables


def in_order(tables: dict[str, dict]) -> list[str]:
    """Referenced tables first."""
    waiting = {name: {r["table"] for r in t["references"] if r["schema"] == "public"} - {name} for name, t in tables.items()}
    done: list[str] = []
    while waiting:
        ready = sorted(name for name, needs in waiting.items() if not needs & waiting.keys())
        if not ready:
            raise Refused("These tables refer to each other in a circle, which this tool can't restore yet: " + ", ".join(sorted(waiting)))
        done += ready
        for name in ready:
            del waiting[name]
    return done


def lines_of(conn: Any, name: str, about: dict) -> Iterator[bytes]:
    """The table in Postgres' own COPY text, one line per row, in an order that every database agrees on."""
    by = ", ".join(f't.{quoted(c)}::text collate "C"' for c in about["key"]) or 't::text collate "C"'
    columns = ", ".join("t." + quoted(c) for c, _ in about["columns"])
    rest = b""
    with conn.cursor() as cur, cur.copy(f"copy (select {columns} from {table(name)} t order by {by}) to stdout") as copy:
        for part in copy:
            *whole, rest = (rest + bytes(part)).split(b"\n")
            for line in whole:
                yield line + b"\n"
    if rest:
        raise RuntimeError(f"{name}: the last row arrived incomplete")


def digest(lines: Iterable[bytes], also: Callable[[bytes], Any] = lambda line: None) -> tuple[int, str]:
    count, sha = 0, hashlib.sha256()
    for line in lines:
        count += 1
        sha.update(line)
        also(line)
    return count, sha.hexdigest()


def applied(conn: Any) -> dict[str, str]:
    if rows(conn, "select to_regclass(%s) is null", (f"public.{LEDGER}",))[0][0]:
        return {}
    return dict(rows(conn, f"select name, sha256 from {table(LEDGER)} order by name"))


def salt_mark(conn: Any) -> str | None:
    if rows(conn, "select to_regclass('public.moderation_secret') is null")[0][0]:
        return None
    found = rows(conn, "select encode(sha256(convert_to(salt, 'UTF8')), 'hex') from public.moderation_secret")
    return found[0][0] if found else None


# ---------------------------------------------------------------- which project is it
def project_names(env: dict[str, str], prefix: str) -> set[str]:
    """Every name we can tell a project by: Supabase's project code in the user, host or web address, and host and port."""
    host, user = env.get(prefix + "HOST", "").strip().lower().rstrip("."), env.get(prefix + "USER", "").strip().lower()
    names = set()
    if "." in user:
        names.add(user.split(".", 1)[1])
    if found := re.fullmatch(r"db\.([a-z0-9]+)\.supabase\.(?:co|com|net)", host):
        names.add(found[1])
    if prefix == "SUPABASE_DB_" and (found := re.match(r"https?://([a-z0-9]+)\.supabase\.", env.get("SUPABASE_URL", "").strip().lower())):
        names.add(found[1])
    if host and "pooler" not in host:  # many projects share one pooler address
        host = "localhost" if host in ("127.0.0.1", "::1") else host
        names.add(f"{host}:{env.get(prefix + 'PORT') or 5432}/{env.get(prefix + 'NAME') or 'postgres'}")
    return names


def restore_settings(env: dict[str, str], manifest: dict) -> dict[str, Any]:
    missing = [k for k in ("RESTORE_DB_HOST", "RESTORE_DB_USER", "RESTORE_DB_PASSWORD") if not env.get(k)]
    if missing:
        raise Refused("Set " + ", ".join(missing) + " to the new, empty project. SUPABASE_DB_* is never used for this.")
    target = project_names(env, "RESTORE_DB_")
    if not target:
        raise Refused("RESTORE_DB_USER names no project. With the pooler address it must look like postgres.<project code>.")
    if target & (project_names(env, "SUPABASE_DB_") | set(manifest["source"])):
        raise Refused("RESTORE_DB_* is the live project, or the one this backup came from. Restore only into a new project.")
    settings = migrate.connection_settings({k.replace("RESTORE_DB_", "SUPABASE_DB_"): v for k, v in env.items() if k.startswith("RESTORE_DB_")})
    return {**settings, "sslmode": env.get("RESTORE_DB_SSLMODE") or settings["sslmode"]}  # "disable" for a Postgres on this computer


def connect(settings: dict[str, Any]) -> Any:
    import psycopg

    return psycopg.connect(**settings, autocommit=True, prepare_threshold=None)


# ---------------------------------------------------------------- save
def save(conn: Any, folder: Path, source: Iterable[str] = ()) -> dict:
    folder = private_folder(folder)
    try:
        conn.execute("begin isolation level repeatable read read only")  # one moment for all tables
        try:
            conn.execute(EXACT)
            migrations = applied(conn)
            if not migrations:
                raise Refused(f"This database has no {LEDGER}: it is not StickerDock's, or migrate.py never ran.")
            tables = shape(conn)
            manifest: dict[str, Any] = {
                "format": FORMAT, "made_at": rows(conn, "select now()::text")[0][0], "server": rows(conn, "show server_version")[0][0],
                "source": sorted(source), "salt_mark": salt_mark(conn), "last_migration": max(migrations), "migrations": migrations, "tables": {}}
            for name in in_order(tables):
                with private_file(folder / f"{name}.copy") as out:
                    count, sha = digest(lines_of(conn, name, tables[name]), out.write)
                manifest["tables"][name] = {"rows": count, "sha256": sha, **tables[name]}
            # Counters stand outside the snapshot. Read last, they are never behind the rows.
            names = [n for (n,) in rows(conn, "select relname::text from pg_class where relnamespace = 'public'::regnamespace and relkind = 'S' order by 1")]
            manifest["counters"] = {n: list(rows(conn, f"select last_value, is_called from {table(n)}")[0]) for n in names}
        finally:
            conn.execute("rollback")
        text = json.dumps(manifest, indent=1, sort_keys=False)
        with private_file(folder / "manifest.json") as out:  # written last: without it a backup is not finished
            out.write(text.encode())
        with private_file(folder / "manifest.sha256") as out:
            out.write(hashlib.sha256(text.encode()).hexdigest().encode())
    except BaseException:
        shutil.rmtree(folder)  # made by this run; half a copy of personal data helps nobody
        raise
    return manifest


# ---------------------------------------------------------------- check
def check(folder: Path) -> dict:
    folder = folder.expanduser().resolve()
    try:
        raw, mark = (folder / "manifest.json").read_bytes(), (folder / "manifest.sha256").read_text().strip()
    except OSError as error:
        raise Refused(f"{folder} holds no finished backup: manifest.json or manifest.sha256 is missing.") from error
    if hashlib.sha256(raw).hexdigest() != mark:
        raise Refused("manifest.json was changed or damaged.")
    manifest = json.loads(raw)
    if manifest["format"] != FORMAT:
        raise Refused(f"This backup has format {manifest['format']}; this script reads {FORMAT}.")
    wrong = []
    for name, about in manifest["tables"].items():
        try:
            with open(folder / f"{name}.copy", "rb") as file:
                tabs, uneven = len(about["columns"]) - 1, []
                count, sha = digest(file, lambda line: line.count(b"\t") != tabs and uneven.append(1))
        except OSError:
            wrong.append(f"{name}: the file is missing")
            continue
        if count != about["rows"]:
            wrong.append(f"{name}: {count} rows, there should be {about['rows']}")
        elif sha != about["sha256"] or uneven:
            wrong.append(f"{name}: the file was changed or damaged")
    expected = {f"{name}.copy" for name in manifest["tables"]} | {"manifest.json", "manifest.sha256"}
    wrong += [f"{f.name}: does not belong to this backup" for f in sorted(folder.iterdir()) if f.name not in expected]
    if wrong:
        raise Refused("This backup is not whole:\n  " + "\n  ".join(wrong))
    return manifest


# ---------------------------------------------------------------- prepare and restore
def refuse_if_used(conn: Any, manifest: dict, tables: dict[str, dict]) -> None:
    if manifest["salt_mark"] and salt_mark(conn) == manifest["salt_mark"]:
        raise Refused("This is the database the backup came from, under another address. Restore only into a new project.")
    used = [n for n in tables if n not in SEEDED and n != LEDGER and rows(conn, f"select exists (select 1 from {table(n)})")[0][0]]
    if used:
        raise Refused("This database is not empty. It has rows in: " + ", ".join(used))


def prepare(conn: Any, manifest: dict, folder: Path = migrate.MIGRATIONS) -> list[str]:
    """migrate.py applies every file there is. A backup is often older, and needs exactly the files it was made with."""
    refuse_if_used(conn, manifest, shape(conn))
    here, wanted = applied(conn), manifest["migrations"]
    if extra := sorted(set(here) - set(wanted)):
        raise Refused("This database is newer than the backup. Start with a new project. Too many: " + ", ".join(extra))
    todo = [m for m in migrate.pending(here, folder) if m[0] in wanted]
    unlike = sorted({n for n, sha in wanted.items() if n not in here} - {n for n, sha, _ in todo if wanted[n] == sha})
    if unlike:
        raise Refused("These migrations are missing here or differ from the ones the backup had: " + ", ".join(unlike))
    conn.execute(migrate.LEDGER)
    for name, sha, sql in todo:
        with conn.transaction():
            conn.execute(sql)
            conn.execute(f"insert into {table(LEDGER)}(name, sha256) values (%s, %s)", (name, sha))
    return [name for name, _, _ in todo]


def without_missing(lines: Iterable[bytes], name: str, about: dict, known: dict[tuple[str, str], set[bytes]], left_out: dict[str, int],
                    allowed: bool) -> Iterator[bytes]:
    """The rows, as if the accounts that are missing had been deleted: what must have one goes, what may have one loses it."""
    at = {c: i for i, (c, _) in enumerate(about["columns"])}
    outside = [(at[r["columns"][0]], known[f"{r['schema']}.{r['table']}", r["targets"][0]], r["on_delete"])
               for r in about["references"] if r["schema"] != "public"]
    for line in lines:
        fields = line[:-1].split(b"\t")
        keep = True
        for i, there, on_delete in outside:
            if fields[i] == b"\\N" or fields[i] in there:
                continue
            left_out[name] = left_out.get(name, 0) + 1
            if on_delete == "n":
                fields[i] = b"\\N"
            elif on_delete == "c" or not allowed:
                keep = False
                break
            else:
                raise Refused(f"{name}: a row needs an account that is missing, and the table has no rule for that.")
        if keep:
            yield b"\t".join(fields) + b"\n"


def restore(conn: Any, folder: Path, without_accounts: bool = False, skip_missing_tables: bool = False) -> dict:
    """All or nothing. Every table is read back and compared before anything becomes final."""
    manifest = check(folder)
    folder = folder.expanduser().resolve()
    saved = manifest["tables"]
    conn.execute("begin")
    try:
        conn.execute(EXACT)
        here = applied(conn)
        if here != manifest["migrations"]:
            differ = sorted({n for n, _ in set(here.items()) ^ set(manifest["migrations"].items())})
            raise Refused("This database does not have the same migrations as the backup. Run prepare on a new project. Different: " + ", ".join(differ))
        tables = shape(conn)
        conn.execute("lock table " + ", ".join(table(n) for n in tables) + " in share row exclusive mode")
        refuse_if_used(conn, manifest, tables)
        if not rows(conn, "select to_regclass('cron.job') is null")[0][0] and (jobs := rows(conn, "select jobname::text from cron.job where active")):
            raise Refused("Timers run in this database and would change the restored rows or send mail. Stop each one first, and start it again when the "
                          "project goes live:\n  " + "\n  ".join(f"select cron.unschedule('{name}');" for (name,) in jobs))
        skipped = [n for n in saved if n not in tables]
        if skipped and not skip_missing_tables:
            raise Refused("No migration of ours makes these tables (the collector makes its own): " + ", ".join(skipped)
                          + "\nMake them first, or leave them out with --skip-missing-tables.")
        todo = [n for n in saved if n != LEDGER and n not in skipped]
        unlike = [n for n in todo if any(tables[n][part] != saved[n][part] for part in ("columns", "computed", "key", "references"))]
        if unlike:
            raise Refused("These tables are built differently here: " + ", ".join(unlike))

        known: dict[tuple[str, str], set[bytes]] = {}
        for r in (r for n in todo for r in saved[n]["references"] if r["schema"] != "public"):
            place = (f"{r['schema']}.{r['table']}", r["targets"][0])
            if len(r["columns"]) > 1:
                raise Refused(f"A reference to {place[0]} uses two columns, which this tool can't check yet.")
            if place not in known:
                known[place] = {v.encode() for (v,) in rows(conn, f"select {quoted(place[1])}::text from {quoted(r['schema'])}.{quoted(r['table'])}")}

        def saved_rows(name: str, left_out: dict[str, int]) -> Iterator[bytes]:
            with open(folder / f"{name}.copy", "rb") as file:
                yield from without_missing(file, name, saved[name], known, left_out, without_accounts)

        left_out: dict[str, int] = {}
        if not without_accounts:
            for name in todo:
                digest(saved_rows(name, left_out))
            if left_out:
                raise Refused("Sign-in accounts are missing in this database. Rows that name one: " + ", ".join(f"{n} {c}" for n, c in left_out.items())
                              + "\nBring back the accounts first, or use --without-accounts: rows that must have one are left out, the others lose only the link.")

        # Triggers would give reports new numbers, count packs up, hide stickers and queue mail. The database's own reference checks stay on.
        triggers = rows(conn, """select c.relname::text, t.tgname::text, t.tgenabled::text from pg_trigger t join pg_class c on c.oid = t.tgrelid
            where c.relnamespace = 'public'::regnamespace and not t.tgisinternal and t.tgenabled <> 'D' order by 1, 2""")
        triggers = [t for t in triggers if t[0] in todo]
        for name, trigger, _ in triggers:
            conn.execute(f"alter table {table(name)} disable trigger {quoted(trigger)}")
        for name in todo:
            if name in SEEDED:
                conn.execute(f"delete from {table(name)}")
        done = {}
        for name in todo:
            columns = ", ".join(quoted(c) for c, _ in saved[name]["columns"])
            with conn.cursor() as cur, cur.copy(f"copy {table(name)} ({columns}) from stdin") as copy:
                sent = digest(saved_rows(name, left_out), copy.write)
            if digest(lines_of(conn, name, tables[name])) != sent:
                raise RuntimeError(f"{name}: the rows read back are not the rows of the backup. Nothing was kept.")
            done[name] = sent[0]
        for name, trigger, state in triggers:
            how = {"A": "enable always", "R": "enable replica"}.get(state, "enable")
            conn.execute(f"alter table {table(name)} {how} trigger {quoted(trigger)}")
        for name, (value, called) in manifest["counters"].items():  # the next number follows the last one used
            conn.execute("select setval(to_regclass(%s), %s, %s) where to_regclass(%s) is not null", (table(name), value, called, table(name)))
        conn.execute("commit")
    except BaseException:
        if not conn.closed:
            conn.execute("rollback")
        raise
    return {"rows": done, "left_out": left_out, "skipped": skipped}


# ---------------------------------------------------------------- the command
def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    for name in ("save", "check", "prepare", "restore"):
        command = commands.add_parser(name)
        command.add_argument("folder", type=Path)
        if name == "restore":
            command.add_argument("--without-accounts", action="store_true", help="the sign-in accounts are not there: leave out or unlink what needs one")
            command.add_argument("--skip-missing-tables", action="store_true", help="leave out tables this database does not have, such as the collector's")
    args = parser.parse_args(argv)
    try:
        if args.command == "save":
            allowed_folder(args.folder)  # before anything connects
            env = migrate.with_dotenv(dict(os.environ))
            with connect(migrate.connection_settings(env)) as conn:
                manifest = save(conn, args.folder, project_names(env, "SUPABASE_DB_"))
            print(f"Saved {sum(t['rows'] for t in manifest['tables'].values())} rows of {len(manifest['tables'])} tables, "
                  f"as of {manifest['made_at']}, last migration {manifest['last_migration']}.\n\n{PRIVATE}\n\n{NOT_COVERED}")
            return 0
        manifest = check(args.folder)
        if args.command == "check":
            for name, about in manifest["tables"].items():
                print(f"{about['rows']:>9}  {name}")
            print(f"\nThe files are whole. Made {manifest['made_at']}, last migration {manifest['last_migration']}.\n"
                  f"Only a restore proves that they work.\n\n{PRIVATE}\n\n{NOT_COVERED}")
            return 0
        with connect(restore_settings(migrate.with_dotenv(dict(os.environ)), manifest)) as conn:
            if args.command == "prepare":
                print("Applied: " + (", ".join(prepare(conn, manifest)) or "nothing, it has them all"))
                return 0
            result = restore(conn, args.folder, args.without_accounts, args.skip_missing_tables)
        print(f"Restored {sum(result['rows'].values())} rows of {len(result['rows'])} tables. Every table was read back and compared.")
        for name, count in result["left_out"].items():
            print(f"  {name}: {count} rows left out or unlinked, their sign-in account is missing")
        for name in result["skipped"]:
            print(f"  {name}: left out, this database has no such table")
        print("\n" + NOT_COVERED)
        return 0
    except Refused as why:
        print(f"Stopped: {why}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
