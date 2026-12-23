"""Schema contract: SQL migrations vs the worker's vocabulary and defaults, and LocalStore upgrading old databases."""
from __future__ import annotations

import json
import re
import sqlite3
from pathlib import Path

import pytest

from stickerworker import vocab
from stickerworker.settings import DEFAULT_ROWS
from stickerworker.store import LocalStore, StoreError

MIGRATIONS = Path(__file__).resolve().parents[2] / "supabase" / "migrations"
GATE_MIGRATION = MIGRATIONS / "20261105000003_quality_gate.sql"
OWNER_MIGRATION = MIGRATIONS / "20261111000001_publish_all_safe_pause_animated.sql"
RATING_GUARD_MIGRATION = MIGRATIONS / "20261111000002_pack_rating_guard.sql"
CLIP_MIGRATION = MIGRATIONS / "20261203000001_enable_clip_recipe.sql"
CLIP_REVIEW_MIGRATION = MIGRATIONS / "20261203000002_clip_review_and_no_animals.sql"
TOPIC_MIGRATION = MIGRATIONS / "20261203000003_topic_packs.sql"
# Seeds as shipped on their date; later migrations / the live DEFAULT_ROWS supersede them, but an applied
# migration file is immutable, so its historical value is pinned here.
GATE_SEED_2026_11_05 = {"enabled": True, "min_score": 60, "vision_judge": False, "judge_band": 20}
RECIPES_SEED_2026_11_11 = {"motion": False, "clip": False}  # clip turned on later by the 2026-12-03 migration
RECIPES_SEED_2026_12_03 = {"motion": False, "clip": True}   # clip_review added by the later same-day migration
HARVEST_SEED_2026_12_02 = {"enabled": True, "daily_images": 30, "per_run": 6,
                           "sources": ["imgflip", "openverse", "wikimedia"], "topics": []}
PACKS_SEED_2026_12_03 = {"series_min": 8}  # building packs (2026-12-09) ignore it and use publish_at/max_size


def all_sql() -> str:
    return "\n".join(path.read_text(encoding="utf-8") for path in sorted(MIGRATIONS.glob("*.sql")))


def statuses(values: str) -> set[str]:
    return {v.strip().strip("'") for v in values.split(",")}


def test_sticker_status_check_matches_the_worker_and_only_grows():
    sql = all_sql()
    table = sql[sql.index("create table public.stickers"):]
    table = table[:table.index(");")]
    original = statuses(re.search(r"status text not null default 'draft' check \(status in \(([^)]*)\)\)",
                                  table).group(1))
    widened = re.findall(r"add constraint stickers_status_check\s+check \(status in \(([^)]*)\)\)", sql)
    assert widened, "a migration must widen stickers_status_check"
    assert statuses(widened[-1]) == set(vocab.STICKER_STATUSES) and original < statuses(widened[-1])


@pytest.mark.parametrize("name", ["discover_stickers", "discover_packs", "discover_pack_stickers",
                                  "search_stickers"])
def test_public_views_and_rpcs_only_expose_published_rows(name):
    sql = all_sql()
    starts = [m.start() for m in re.finditer(rf"create (?:or replace )?(?:view|function) public\.{name}\b", sql)]
    assert starts
    body = sql[starts[-1]:]  # the definition that is live after all migrations
    end = re.search(r"\n(?:create|grant|insert|alter) ", body[1:])
    body = body[:end.start() + 1] if end else body
    assert "status = 'published'" in body


def test_anonymous_reads_of_stickers_are_published_only():
    policies = re.findall(r'create policy "[^"]+" on public\.stickers for select to anon[^;]*;', all_sql())
    assert policies and all("using (status = 'published')" in p for p in policies)


def test_quality_gate_migration_is_additive_and_seeds_the_worker_defaults():
    names = sorted(p.name for p in MIGRATIONS.glob("*.sql"))
    assert names.index(GATE_MIGRATION.name) > names.index("20261105000002_pack_versions.sql")
    sql = GATE_MIGRATION.read_text(encoding="utf-8")
    code = "\n".join(line.split("--")[0] for line in sql.lower().splitlines())
    for destructive in ("drop table", "drop column", "drop view", "drop function", "truncate", "delete from",
                        "alter column", "update public."):
        assert destructive not in code
    seed = re.search(r"\('quality_gate',\s*'(\{[^']*\})'\)", sql)
    assert seed and json.loads(seed.group(1)) == GATE_SEED_2026_11_05
    assert "on conflict (key) do nothing" in code  # never overwrites an owner's setting


def test_owner_2026_11_11_migration_publishes_all_safe_and_pauses_animated():
    names = sorted(p.name for p in MIGRATIONS.glob("*.sql"))
    assert names.index(OWNER_MIGRATION.name) > names.index(GATE_MIGRATION.name)
    sql = OWNER_MIGRATION.read_text(encoding="utf-8")
    assert "jsonb_set(value, '{min_quality}', '0'::jsonb)" in sql
    assert "jsonb_set(value, '{enabled}', 'false'::jsonb)" in sql
    seed = re.search(r"\('recipes',\s*'(\{[^']*\})'\)", sql)
    assert seed and json.loads(seed.group(1)) == RECIPES_SEED_2026_11_11
    assert "on conflict (key) do nothing" in sql.lower()


def test_clip_migration_enables_real_video_stickers_additively():
    names = sorted(p.name for p in MIGRATIONS.glob("*.sql"))
    assert names.index(CLIP_MIGRATION.name) > names.index(OWNER_MIGRATION.name)
    sql = CLIP_MIGRATION.read_text(encoding="utf-8")
    code = "\n".join(line.split("--")[0] for line in sql.lower().splitlines())
    for destructive in ("drop table", "drop column", "drop view", "drop function", "truncate", "delete from",
                        "alter column"):
        assert destructive not in code
    assert "jsonb_set(value, '{clip}', 'true'::jsonb)" in sql  # flips the live row, motion untouched
    assert "jsonb_set" in code and "{motion}" not in code
    seed = re.search(r"\('recipes',\s*'(\{[^']*\})'\)", sql)  # and seeds a fresh database with that day's default
    assert seed and json.loads(seed.group(1)) == RECIPES_SEED_2026_12_03
    assert "on conflict (key) do nothing" in code


def test_clip_review_and_no_animals_migration_updates_settings_and_revives_parked_sources():
    names = sorted(p.name for p in MIGRATIONS.glob("*.sql"))
    assert names.index(CLIP_REVIEW_MIGRATION.name) > names.index(CLIP_MIGRATION.name)
    sql = CLIP_REVIEW_MIGRATION.read_text(encoding="utf-8")
    code = "\n".join(line.split("--")[0] for line in sql.lower().splitlines())
    for destructive in ("drop table", "drop column", "drop view", "drop function", "truncate", "alter column"):
        assert destructive not in code
    # recipes seed == the live default (clip on, motion off, clip_review auto) and categories seed == the live default.
    recipes = re.search(r"\('recipes',\s*'(\{[^']*\})'\)", sql)
    seeded = {"motion": False, "clip": True, "clip_review": "auto"}
    assert recipes and json.loads(recipes.group(1)) == seeded
    assert DEFAULT_ROWS["recipes"].items() >= seeded.items()  # newer keys are read from the worker's defaults
    categories = re.search(r"\('categories',\s*'(\{.*?\})'\)", sql)
    assert categories and json.loads(categories.group(1)) == DEFAULT_ROWS["categories"]
    assert "animals" not in categories.group(1)
    # Both settings rows upsert in place (so an owner-edited row is updated, not skipped).
    assert code.count("on conflict (key) do update") == 2
    # The parked GIF/video sources come back for analysis.
    assert re.search(r"update\s+public\.source_images\s+set\s+status\s*=\s*'screened'", code)
    assert "last_error = 'animated_paused'" in code


def test_topic_packs_migration_adds_the_topic_column_and_seeds_series_min():
    names = sorted(p.name for p in MIGRATIONS.glob("*.sql"))
    assert names.index(TOPIC_MIGRATION.name) > names.index(CLIP_REVIEW_MIGRATION.name)
    sql = TOPIC_MIGRATION.read_text(encoding="utf-8")
    code = "\n".join(line.split("--")[0] for line in sql.lower().splitlines())
    for destructive in ("drop table", "drop column", "drop view", "drop function", "truncate", "delete from",
                        "alter column", "update public."):
        assert destructive not in code
    assert "alter table public.stickers add column if not exists topic text" in code
    seed = re.search(r"\('packs',\s*'(\{[^']*\})'\)", sql)
    assert seed and json.loads(seed.group(1)) == PACKS_SEED_2026_12_03
    assert "on conflict (key) do nothing" in code  # an owner-tuned minimum is never overwritten


def test_harvest_migration_seeds_the_worker_defaults_without_overwriting():
    sql = (MIGRATIONS / "20261202000005_harvest_settings.sql").read_text(encoding="utf-8")
    seed = re.search(r"\('harvest',\s*'(\{[^']*\})'\)", sql)
    assert seed and json.loads(seed.group(1)) == HARVEST_SEED_2026_12_02
    assert "on conflict (key) do nothing" in sql.lower()
    assert "pinterest" not in seed.group(1) and "reddit" not in seed.group(1)
    # The video/risk-lane keys ship as DEFAULT_ROWS fallbacks (parse_settings fills them when the row omits them),
    # so no migration needs to rewrite the live harvest row.
    assert {"video", "risk_sources"} <= DEFAULT_ROWS["harvest"].keys()


def test_pack_stickers_rpc_serves_only_the_packs_own_rating():
    sql = all_sql()
    starts = [m.start() for m in re.finditer(r"create (?:or replace )?function public\.discover_pack_stickers\b", sql)]
    assert starts
    body = sql[starts[-1]:]  # the definition that is live after all migrations
    end = re.search(r"\n(?:create|grant|insert|alter) ", body[1:])
    body = body[:end.start() + 1] if end else body
    assert "d.rating = p.rating" in body  # W2: adult stickers never leak through a general pack


OLD_SCHEMA = """
create table settings (key text primary key, value text not null);
create table stickers (
  id text primary key, source_id text, recipe text not null, kind text not null, rating text not null,
  category text not null, caption text, language text, tags text not null default '[]',
  emojis text not null default '[]', description text, file_path text not null unique,
  sha256 text not null unique, phash text, bytes integer not null, ai_generated integer not null default 1,
  credit text, quality integer, trend_id text, status text not null default 'draft', review_note text,
  search_text text, published_at text, created_at text not null, updated_at text not null);
insert into stickers (id, recipe, kind, rating, category, file_path, sha256, bytes, status, created_at, updated_at)
  values ('old', 'caption', 'static', 'general', 'office', 'old.webp', 'aa', 100, 'published', 'x', 'x');
insert into settings (key, value) values ('publish_policy', '{"auto_publish": false}');
"""


def test_local_store_upgrades_an_older_database_without_losing_data(tmp_path):
    root = tmp_path / "out"
    root.mkdir()
    with sqlite3.connect(root / "local.sqlite3") as db:
        db.executescript(OLD_SCHEMA)
    store = LocalStore(root)
    columns = {row[1] for row in store.db.execute("pragma table_info(stickers)")}
    assert {"quality_score", "quality_reasons", "quality_signals", "render_phash"} <= columns
    old = store.sticker("old")
    assert old["status"] == "published" and old["quality_reasons"] == [] and old["quality_score"] is None
    settings = store.load_settings()
    assert settings["publish_policy"] == {"auto_publish": False}  # owner edit kept
    assert settings["quality_gate"] == DEFAULT_ROWS["quality_gate"]  # missing row added
    held = store.insert_sticker({"recipe": "caption", "kind": "static", "file_path": "h.webp", "sha256": "bb",
                                 "bytes": 100, "status": "held", "quality_score": 41, "quality_reasons": ["blurry"],
                                 "quality_signals": {"sharpness": 3.1}, "render_phash": "0123456789abcdef"})
    assert held["quality_reasons"] == ["blurry"] and held["quality_signals"] == {"sharpness": 3.1}
    assert store.published_stickers() == [store.sticker("old")]
    assert store.render_fingerprints(10) == []  # held stickers are not duplicate targets; "old" has no hash
    for bad in ({"status": "approved"}, {"quality_score": 101}):
        with pytest.raises(StoreError):
            store.insert_sticker({"recipe": "caption", "kind": "static", "file_path": "x.webp", "sha256": "cc",
                                  "bytes": 100, **bad})


def test_no_migration_creates_tables_handnavigate_already_owns():
    # The shared Supabase project already has HandNavigate's collection_jobs, collected_images and collection_topics
    # (different shapes). A `create table` for any of them fails the whole migration run on the live project.
    for name in ("collection_jobs", "collected_images", "collection_topics"):
        assert not re.search(rf"create table (?:if not exists )?public\.{name}\b", all_sql()), name
