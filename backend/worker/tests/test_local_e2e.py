"""Whole pipeline offline: CLI `run --local` with LocalStore + FakeAI on generated sample images."""
from __future__ import annotations

import json
import shutil
from datetime import UTC, datetime
from pathlib import Path

import pytest
from PIL import ImageFilter
from samples import encode, photo, write_sample_folder

from stickerworker.cli import main
from stickerworker.imaging.validate import inspect_sticker
from stickerworker.settings import DEFAULT_ROWS, parse_settings
from stickerworker.store import LocalStore
from stickerworker.store.base import CLIP_REVIEW_PREFIX, SOURCES_BUCKET, STICKERS_BUCKET
from stickerworker.timeutil import ist_day_start, utcnow


@pytest.fixture(scope="module")
def run_dir(tmp_path_factory: pytest.TempPathFactory) -> tuple[Path, Path, dict]:
    root = tmp_path_factory.mktemp("e2e")
    inbox, out = root / "in", root / "out"
    write_sample_folder(inbox)
    with pytest.MonkeyPatch.context() as patch:
        for name in ("GROQ_API_KEYS", "GROQ_API_KEY", "SUPABASE_URL", "SUPABASE_SERVICE_ROLE_KEY"):
            patch.delenv(name, raising=False)
        assert main(["run", "--stage", "all", "--local", str(inbox), "--out", str(out)]) == 0
    return inbox, out, json.loads((out / "report.json").read_text(encoding="utf-8"))


def sources_by_hint(store: LocalStore) -> dict[str, list[dict]]:
    found: dict[str, list[dict]] = {}
    for row in store.rows("source_images"):
        found.setdefault(row["topic_hint"], []).append(row)
    return found


def test_every_output_is_a_valid_whatsapp_sticker(run_dir):
    _, out, report = run_dir
    store = LocalStore(out)
    stickers = store.rows("stickers")
    assert len(stickers) >= 6
    captioned = [s for s in stickers if s["recipe"] in {"caption", "cutout"}]
    assert len({(s["source_id"], s["rating"]) for s in captioned}) == len(captioned)
    for sticker in stickers:
        # Source clips sit in the private clip-review area until reviewed; everything else in the stickers bucket.
        bucket = SOURCES_BUCKET if sticker["file_path"].startswith(CLIP_REVIEW_PREFIX) else STICKERS_BUCKET
        check = inspect_sticker(store.download(bucket, sticker["file_path"]))
        assert check.ok, (sticker["recipe"], check.problems)
        assert check.kind == sticker["kind"] and check.bytes == sticker["bytes"]
        assert len(sticker["emojis"]) <= 3
    # Owner 2026-12-03: no animal stickers. The sample's only animated sources (dancing-dog GIF, cartoon cat)
    # are plain animals, so they are rejected and the run ships stills only. The fake-zoom `motion` recipe is off.
    assert {s["recipe"] for s in stickers} >= {"direct", "caption"}
    statics = [s for s in stickers if s["kind"] == "static"]
    assert statics and all(s["status"] == "published" for s in statics)
    assert not [s for s in stickers if s["kind"] == "animated"]  # every animated source here is an animal
    assert (out / "index.html").is_file() and report["packs"]


def test_sources_are_screened_and_policed(run_dir):
    _, out, _ = run_dir
    sources = sources_by_hint(LocalStore(out))
    assert sources["tiny"][0]["last_error"] == "too_small"
    assert sources["blank"][0]["last_error"] == "blank"
    assert sources["office reaction person copy"][0]["last_error"].startswith("duplicate_of:source:")
    assert sources["explicit nsfw test"][0]["last_error"] == "policy:explicit_image"
    assert sources["amitabh bachchan meme"][0]["last_error"] == "policy:protected_person:Amitabh Bachchan"
    assert {r["status"] for r in sources["office reaction person"]} == {"used"}
    assert sources["meme text funny"][0]["site"] == "example"  # sidecar metadata
    assert sources["meme text funny"][0]["source_url"] == "https://example.org/meme/1"
    # The dancing-dog GIF still moves (clip recipe on, so prescreen judged its motion and analyze saw it), but
    # it is a plain animal, so create rejects it — owner decision 2026-12-03, no animal stickers.
    assert sources["dancing dog"][0]["prescreen"]["motion"] is True
    assert sources["dancing dog"][0]["status"] == "rejected"
    assert sources["dancing dog"][0]["last_error"] == "policy:animal_content_off"


def test_ratings_follow_the_rules(run_dir):
    _, out, _ = run_dir
    store = LocalStore(out)
    by_source = {}
    for sticker in store.rows("stickers"):
        by_source.setdefault(store.source(sticker["source_id"])["topic_hint"], []).append(sticker)
    assert by_source["baby smile"] and {s["rating"] for s in by_source["baby smile"]} == {"general"}
    assert {s["rating"] for s in by_source["adult nonveg couple"]} == {"adult"}
    direct = [s for s in by_source["meme text funny"] if s["recipe"] == "direct"]
    assert direct and direct[0]["ai_generated"] is False and direct[0]["credit"]["url"].startswith("https://")
    # our line, unless the reaction needs none (pipeline/words.py)
    assert all(s["ai_generated"] or s["quality_signals"]["words"].startswith("no_words:")
               for s in by_source["office reaction person"])


def test_packs_respect_whatsapp_and_mixing_rules(run_dir):
    _, out, _ = run_dir
    store = LocalStore(out)
    rows = store.db.execute("select p.id, p.kind, p.rating, s.kind, s.rating, s.status from pack_items i "
                            "join packs p on p.id = i.pack_id join stickers s on s.id = i.sticker_id").fetchall()
    assert rows
    assert all(p_kind == s_kind and p_rating == s_rating and status == "published"
               for _, p_kind, p_rating, s_kind, s_rating, status in rows)
    limits = parse_settings(store.load_settings()).packs
    for pack in store.packs():
        assert pack["sticker_count"] <= limits.max_size == 15
        if pack["status"] == "published":
            assert pack["sticker_count"] >= limits.publish_at == 12
    assert store.packs()  # the samples are few: building packs stay draft until 12 of their stickers are published


def test_ledger_and_runs_are_recorded(run_dir):
    _, out, _ = run_dir
    store = LocalStore(out)
    calls = store.rows("ai_calls")
    assert calls and {c["provider"] for c in calls} == {"fake"}
    purposes = {c["purpose"] for c in calls}
    assert purposes >= {"analyze", "caption", "judge"}
    # The namer is asked only when a building pack goes public; the samples are too few for that.
    assert ("pack_title" in purposes) == any(p["status"] == "published" for p in store.packs())
    runs = store.rows("worker_runs")
    assert {r["stage"] for r in runs} == {"trends", "plan", "harvest", "library", "art", "prescreen", "confirm",
                                          "analyze", "metadata", "create", "compose", "uses", "embed"}
    assert all(r["ok"] and r["finished_at"] for r in runs)


def test_ai_usage_sums_billed_units_not_rows(tmp_path):
    # P13: the daily budget seed sums billed units. A 3-image analyze batch counts 3, a normalize-failed 2-image
    # batch (ok=False but still HTTP 200) counts 2, a quality judgement counts 1; a non-200 attempt was refunded (0).
    store = LocalStore(tmp_path)
    base = {"provider": "groq", "model": "m", "key_slot": 0, "status": 200, "ok": True,
            "input_tokens": 0, "output_tokens": 0, "latency_ms": 0, "error": None}
    store.log_ai_call({**base, "purpose": "analyze", "units": 3})
    store.log_ai_call({**base, "purpose": "analyze", "units": 2, "ok": False, "error": "invalid_analysis"})
    store.log_ai_call({**base, "purpose": "quality_judge", "units": 1})
    store.log_ai_call({**base, "purpose": "caption", "units": 1})
    store.log_ai_call({**base, "purpose": "judge", "units": 1})
    store.log_ai_call({**base, "purpose": "analyze", "units": 4, "status": 429, "ok": False})  # refunded, not billed
    assert store.ai_usage_since(datetime(2020, 1, 1, tzinfo=UTC)) == {"vision": 6, "text": 2}


def test_rerun_is_idempotent(run_dir):
    inbox, out, _ = run_dir
    store = LocalStore(out)
    before = (len(store.rows("stickers")), len(store.rows("source_images")), len(store.packs()))
    assert main(["run", "--local", str(inbox), "--out", str(out)]) == 0
    assert (len(store.rows("stickers")), len(store.rows("source_images")), len(store.packs())) == before


def test_takedown_blocks_reingest_of_a_reencoded_copy(tmp_path):
    inbox, out = tmp_path / "in", tmp_path / "out"
    inbox.mkdir()
    original = photo(seed=77, hue=20)
    (inbox / "office_reaction_person.jpg").write_bytes(encode(original, "JPEG", quality=92))
    assert main(["run", "--local", str(inbox), "--out", str(out)]) == 0
    store = LocalStore(out)
    published = [s for s in store.rows("stickers") if s["status"] == "published"]
    assert published
    store.take_down(published[0]["id"], "copyright complaint")
    again = tmp_path / "again"
    again.mkdir()
    (again / "office_reaction_person_reupload.png").write_bytes(encode(original.resize((560, 420)), "PNG"))
    assert main(["run", "--local", str(again), "--out", str(out)]) == 0
    reupload = [r for r in store.rows("source_images") if r["topic_hint"] == "office reaction person reupload"]
    assert reupload[0]["status"] == "taken_down" and reupload[0]["last_error"] == "takedown:phash"


def test_dry_run_writes_nothing(tmp_path):
    inbox, out = tmp_path / "in", tmp_path / "out"
    write_sample_folder(inbox)
    shutil.rmtree(out, ignore_errors=True)
    assert main(["run", "--local", str(inbox), "--out", str(out), "--dry-run", "--stage", "prescreen"]) == 0
    store = LocalStore(out)
    assert store.rows("source_images") == [] and store.rows("stickers") == []


def stickers_by_hint(store: LocalStore) -> dict[str, list[dict]]:
    found: dict[str, list[dict]] = {}
    for sticker in store.rows("stickers"):
        found.setdefault(store.source(sticker["source_id"])["topic_hint"], []).append(sticker)
    return found


def pack_members(store: LocalStore) -> set[str]:
    return {row[0] for row in store.db.execute("select sticker_id from pack_items")}


def test_quality_gate_scores_a_weak_sticker_and_it_is_published_anyway(tmp_path):
    inbox, out = tmp_path / "in", tmp_path / "out"
    inbox.mkdir()
    for seed in (81, 82, 86, 87):
        (inbox / f"office_reaction_good_{seed}.jpg").write_bytes(encode(photo(seed=seed), "JPEG", quality=92))
    # Passes prescreen (score ~6.4, so FakeAI plans caption + motion) but renders blurry.
    blurred = photo(720, 540, seed=83, hue=40).filter(ImageFilter.GaussianBlur(6))
    (inbox / "office_reaction_soft.jpg").write_bytes(encode(blurred, "JPEG", quality=92))
    # This test exercises the gate and motion recipe explicitly; shipping defaults have both off.
    LocalStore(out).set_setting("quality_gate", {"enabled": True, "min_score": 60, "vision_judge": False,
                                                 "judge_band": 20})
    LocalStore(out).set_setting("recipes", {"motion": True, "clip": True})
    # The pack counts below are about the gate; keep the 18+ caption share (extra adult variants) out of them.
    LocalStore(out).set_setting("publish_policy", {**DEFAULT_ROWS["publish_policy"], "adult_caption_share": 0})
    assert main(["run", "--local", str(inbox), "--out", str(out)]) == 0
    store = LocalStore(out)
    by_hint = stickers_by_hint(store)
    good, weak = by_hint["office reaction good"], by_hint["office reaction soft"]
    assert len(good) >= 8 and all(s["status"] == "published" and s["quality_score"] >= 60 for s in good)
    assert {s["kind"] for s in weak} == {"static", "animated"}  # caption stickers and their motion variant
    # Owner 2026-12-09: no approval rounds. The gate records the low score and why; the sticker goes public.
    for sticker in weak:
        assert sticker["status"] == "published" and sticker["quality_score"] < 60 and sticker["published_at"]
        assert "blurry" in sticker["quality_reasons"] and sticker["review_note"] is None
    assert store.source(weak[0]["source_id"])["status"] == "used"
    # Weak stickers are packed like any other (one sticker per source picture in a pack); the samples are too few
    # for any building pack to reach 12, so every pack is still a draft.
    packed = pack_members(store)
    assert {s["kind"] for s in weak if s["id"] in packed} == {"static", "animated"}
    series = [p for p in store.packs() if p["pack_type"] == "series"]
    assert series and all(p["status"] == "draft" for p in series)
    for pack in series:
        members = store.rows("stickers", "id in (select sticker_id from pack_items where pack_id = ?)", (pack["id"],))
        assert len({m["source_id"] for m in members}) == len(members)
    # report.json and the gallery show the scores
    report = json.loads((out / "report.json").read_text(encoding="utf-8"))
    below = [s for s in report["stickers"] if s["quality_score"] is not None and s["quality_score"] < 60]
    assert report["quality_gate"]["below_min"] == len(below) == len(weak) and report["quality_gate"]["held"] == 0
    assert all(s["status"] == "published" and "blurry" in s["quality_reasons"]
               and s["quality_signals"]["sharpness"] < 12 for s in below)
    page = (out / "index.html").read_text(encoding="utf-8")
    assert "Scored below 60/100" in page and "Held by" not in page
    assert f"quality {below[0]['quality_score']}/100: blurry" in page


def test_optional_vision_judge_runs_offline_with_fake_ai(tmp_path):
    inbox, out = tmp_path / "in", tmp_path / "out"
    inbox.mkdir()
    (inbox / "office_reaction_fine.jpg").write_bytes(encode(photo(seed=84), "JPEG", quality=92))
    (inbox / "office_reaction_ugly.jpg").write_bytes(encode(photo(seed=85), "JPEG", quality=92))
    LocalStore(out).set_setting("quality_gate", {"enabled": True, "min_score": 60, "vision_judge": True,
                                                 "judge_band": 100})  # judge every sticker
    assert main(["run", "--local", str(inbox), "--out", str(out)]) == 0
    store = LocalStore(out)
    by_hint = stickers_by_hint(store)
    fine, ugly = by_hint["office reaction fine"], by_hint["office reaction ugly"]
    assert all(s["status"] == "published" and s["quality_signals"]["judge"]["score"] == 8 for s in fine)
    assert all(s["status"] == "published" and "judge:other" in s["quality_reasons"] and s["quality_score"] < 60
               for s in ugly)  # the judge's low score is recorded; nothing is held
    judged = [c for c in store.rows("ai_calls") if c["purpose"] == "quality_judge"]
    assert len(judged) == len(fine) + len(ugly)  # one image per judged sticker
    analysed = len(store.rows("source_images", "analyzed_at is not null"))
    assert store.ai_usage_since(ist_day_start(utcnow()))["vision"] == analysed + len(judged)
