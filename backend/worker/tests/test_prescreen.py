"""Prescreen and intake: fingerprints, quality gates, sha256 dedupe, takedown blocking."""
from __future__ import annotations

import dataclasses
import hashlib
import io

from conftest import make_analysis
from samples import encode, gif, photo

from stickerworker.imaging.metrics import hamming, measure, phash_hex, prescreen_score
from stickerworker.pipeline import prescreen
from stickerworker.pipeline.create import quality_of
from stickerworker.pipeline.fingerprints import TakedownIndex, nearest
from stickerworker.pipeline.intake import intake_folder
from stickerworker.store.base import SOURCES_BUCKET


def test_phash_is_16_hex_and_stable_under_resize():
    image = photo(seed=3)
    a, b = phash_hex(image), phash_hex(image.resize((320, 240)))
    assert len(a) == 16 and int(a, 16) >= 0
    assert hamming(a, b) <= 8
    assert hamming(a, phash_hex(photo(seed=4))) > 8


def test_takedown_index_matches_sha_url_and_near_phash():
    image_hash = phash_hex(photo(seed=5))
    index = TakedownIndex([{"sha256": "A" * 64}, {"source_url": "https://x.example/p/1 "}, {"phash": image_hash},
                           {"phash": "not-a-hash"}])
    assert index.match(sha256="a" * 64) == "takedown:sha256"
    assert index.match(url="https://x.example/p/1") == "takedown:source_url"
    assert index.match(phash=phash_hex(photo(seed=5).resize((400, 300)))) == "takedown:phash"
    assert index.match(phash=phash_hex(photo(seed=6)), sha256="b" * 64) is None


def test_nearest_ignores_self_and_far_hashes():
    known = [("source:me", "ffffffffffffffff"), ("source:far", "0000000000000000"),
             ("sticker:near", "ffffffffffffff00")]
    assert nearest("ffffffffffffffff", known, exclude="source:me") == ("sticker:near", 8)
    assert nearest("0f0f0f0f0f0f0f0f", known) is None


def test_quality_gates_are_technical_only():
    good = measure(photo())
    assert prescreen.quality_problem(good) is None
    assert prescreen.quality_problem({**good, "short_side": 120.0}) == "too_small"
    assert prescreen.quality_problem({**good, "aspect": 4.0}) == "extreme_aspect"
    assert prescreen.quality_problem({**good, "contrast": 2.0}) == "blank"
    assert 0 <= prescreen_score(good) <= 10


def test_a_dull_picture_is_screened_and_only_ranks_lower(ctx, store, monkeypatch):
    """Owner decision 2026-12-09: prescreen orders work, it does not select. A low prescreen score used to reject
    the source as `low_quality`; now it is screened and simply waits further back in the vision queue."""
    import hashlib

    data = encode(photo(seed=23), "JPEG", quality=90)
    sha = hashlib.sha256(data).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                         "site": "upload", "status": "new"})
    monkeypatch.setattr(prescreen, "prescreen_score", lambda metrics: 0.5)
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    assert prescreen.run(ctx, 10) == {"claimed": 1, "screened": 1}
    (row,) = store.rows("source_images")
    assert row["status"] == "screened" and row["last_error"] is None and row["prescreen_score"] == 0.5


def test_text_bonus_lifts_captioned_images_up_the_queue():
    assert prescreen.text_bonus(None) == 0.0
    assert prescreen.text_bonus("") == 0.0
    assert prescreen.text_bonus("a b c") == 0.0  # no word >= 2 chars
    one, three = prescreen.text_bonus("ok"), prescreen.text_bonus("kya baat hai")
    assert 0 < one < three <= 2.0
    assert prescreen.text_bonus("when monday hits you after the weekend") == 2.0  # capped


def test_screen_boosts_score_when_the_image_has_text(ctx, store, monkeypatch):
    data = encode(photo(seed=21), "JPEG", quality=90)
    import hashlib
    sha = hashlib.sha256(data).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg",
                               "bytes": len(data), "site": "upload", "status": "new"})
    from PIL import Image

    from stickerworker.imaging.metrics import measure
    raw = prescreen_score(measure(Image.open(__import__("io").BytesIO(data)).convert("RGB")))
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: "kya baat hai bhai")
    prescreen.run(ctx, 10)
    screened = store.source(row["id"])
    assert screened["status"] == "screened"
    assert screened["ocr_text"] == "kya baat hai bhai"
    assert screened["prescreen_score"] > raw  # the text bonus lifted it above the raw quality score


def test_screen_success_resets_attempts_for_the_next_stage(ctx, store, monkeypatch):
    # P2: screening successfully hands the next stage a fresh attempt budget, even if this row had retries.
    import hashlib
    data = encode(photo(seed=31), "JPEG", quality=90)
    sha = hashlib.sha256(data).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "new", "attempts": 2})
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)  # no tesseract dependency in this test
    prescreen.run(ctx, 10)
    screened = store.source(row["id"])
    assert screened["status"] == "screened"
    assert screened["attempts"] == 0  # claim bumped 2->3, success reset it to 0


def test_intake_dedupes_by_sha_and_blocks_takedowns(store, tmp_path):
    folder = tmp_path / "export"
    (folder / "nested").mkdir(parents=True)
    data = encode(photo(seed=8), "JPEG", quality=90)
    (folder / "a.jpg").write_bytes(data)
    (folder / "nested" / "same_as_a.jpg").write_bytes(data)
    (folder / "fake.png").write_bytes(b"this is not a png at all")
    (folder / ".hidden.jpg").write_bytes(encode(photo(seed=9), "JPEG"))
    blocked = encode(photo(seed=10), "JPEG")
    (folder / "blocked.jpg").write_bytes(blocked)
    import hashlib
    store.add_takedown(reason="test", sha256=hashlib.sha256(blocked).hexdigest())
    first = intake_folder(store, folder, site="Pinterest Board", collector="handnavigate", topic="office humour")
    assert first == {"files": 4, "inserted": 1, "skipped_duplicate": 1, "skipped_unsupported": 1,
                     "skipped_takedown": 1}
    (row,) = store.rows("source_images")
    assert row["site"] == "pinterest-board" and row["topic_hint"] == "office humour"
    assert row["storage_path"].startswith(f"pinterest-board/{row['sha256'][:2]}/") and row["mime"] == "image/jpeg"
    assert store.download("sources", row["storage_path"]) == data
    again = intake_folder(store, folder)
    assert again["skipped_duplicate"] == 2 and "inserted" not in again


def test_intake_blocks_a_source_page_takedown_with_different_media_url(store, tmp_path):
    page = "https://example.org/creator/original"
    (tmp_path / "image.jpg").write_bytes(encode(photo(seed=19), "JPEG"))
    (tmp_path / "image.jpg.json").write_text(
        f'{{"page_url":"{page}","source_url":"https://example.org/another-rendition.jpg"}}', encoding="utf-8",
    )
    store.add_takedown(reason="creator request", source_url=page)
    assert intake_folder(store, tmp_path) == {"files": 1, "skipped_takedown": 1}
    assert store.rows("source_images") == []


def _add_animated(store, data, topic, seed, ext, mime):
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.{ext}"
    store.upload(SOURCES_BUCKET, path, data, mime)
    return store.insert_source({"sha256": sha, "storage_path": path, "mime": mime, "bytes": len(data),
                                "site": "upload", "topic_hint": topic, "collector": "harvest"})


def _still_with_codec_noise() -> bytes:
    """A two-frame clip that is really a still: the second frame differs only by sub-threshold noise, like a
    static image re-exported as a GIF/video. prescreen should judge it as having no motion."""
    import numpy as np
    from PIL import Image

    still = photo(360, 360, seed=9).convert("RGB")
    noise = np.random.default_rng(3).integers(-8, 9, (360, 360, 3))
    jittered = Image.fromarray(np.clip(np.asarray(still, np.int16) + noise, 0, 255).astype("uint8"))
    buffer = io.BytesIO()
    still.save(buffer, format="WEBP", save_all=True, append_images=[jittered], duration=[120, 120], loop=0,
               lossless=True)
    return buffer.getvalue()


def test_prescreen_judges_motion_and_rejects_a_still_exported_as_a_clip(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    _add_animated(store, gif(), "moving", 1, "gif", "image/gif")                   # a genuine animation
    _add_animated(store, _still_with_codec_noise(), "frozen", 2, "webp", "image/webp")  # motionless
    prescreen.run(ctx, 10)
    rows = {r["topic_hint"]: r for r in store.rows("source_images")}
    assert rows["moving"]["status"] == "screened" and rows["moving"]["prescreen"]["motion"] is True
    assert rows["frozen"]["status"] == "rejected" and rows["frozen"]["last_error"] == "no_visible_motion"
    assert rows["frozen"]["prescreen"]["motion"] is False


def test_a_moving_clip_gets_the_motion_bonus_for_the_vision_queue_only(ctx, store, monkeypatch):
    # 10 Dec: HandNavigate's GIFs carried no words, got no text bonus and waited behind every captioned still.
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    _add_animated(store, gif(), "reaction gifs", 5, "gif", "image/gif")
    prescreen.run(ctx, 10)
    (row,) = store.rows("source_images")
    assert row["status"] == "screened" and row["prescreen"]["motion_bonus"] == prescreen.MOTION_BONUS
    assert row["prescreen_score"] == round(min(10.0, row["prescreen"]["raw_score"]) + prescreen.MOTION_BONUS, 2)
    from stickerworker.pipeline.create import raw_prescreen
    assert raw_prescreen(row) == row["prescreen"]["raw_score"]  # publish quality never sees the bonus


# --------------------------------------------------------------------- HandNavigate first (owner 2026-12-08)

def _screen_as(ctx, store, collector, data, *, seed):
    """Stage the same picture under another hash and screen it with no fingerprints, so it is not a duplicate."""
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"pinterest/{sha[:2]}/{sha}.jpg"
    store.upload(SOURCES_BUCKET, path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "pinterest", "collector": collector, "topic_hint": "dank memes"})
    store.update_source(row["id"], {**prescreen.screen(ctx, row, []), "locked_until": None})
    return store.source(row["id"])


def test_collector_bonus_puts_handnavigate_first_without_lifting_publish_quality(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    data = encode(photo(640, 560, seed=81), "JPEG", quality=90)
    other = _screen_as(ctx, store, "harvest", data, seed=1)
    hand = _screen_as(ctx, store, "handnavigate", data, seed=2)
    raw = other["prescreen"]["raw_score"]
    assert other["status"] == hand["status"] == "screened"
    assert other["prescreen_score"] == raw and "collector_bonus" not in other["prescreen"]
    assert hand["prescreen"]["raw_score"] == raw and hand["prescreen"]["collector_bonus"] == 2.0
    assert hand["prescreen_score"] == round(raw + 2.0, 2)
    # analyze claims by ranking score: the HandNavigate copy goes first although it arrived second
    (first,) = store.claim_sources("screened", "analyzing", 1, 600, by_score=True)
    assert first["id"] == hand["id"]
    # publish quality reads prescreen.raw_score: the bonus never helps a sticker publish
    analysis = make_analysis(sticker_score=7)
    assert quality_of(analysis, hand) == quality_of(analysis, other)


def test_collector_bonus_sits_above_the_clamp_and_the_owner_can_switch_it_off(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: "kya baat hai bhai ekdum mast")
    data = encode(photo(640, 560, seed=82), "JPEG", quality=90)
    hand = _screen_as(ctx, store, "HandNavigate", data, seed=3)  # collector names match case-insensitively
    raw, text = hand["prescreen"]["raw_score"], hand["prescreen"]["text_bonus"]
    assert hand["prescreen_score"] == round(min(10.0, raw + text) + 2.0, 2)  # may pass 10: ranking only
    ctx.settings = dataclasses.replace(ctx.settings,
                                       budgets=dataclasses.replace(ctx.settings.budgets, collector_bonus=()))
    off = _screen_as(ctx, store, "handnavigate", data, seed=4)  # budgets.collector_bonus = {} in the live row
    assert "collector_bonus" not in off["prescreen"]
    assert off["prescreen_score"] == round(min(10.0, raw + text), 2)


def test_old_rows_without_raw_score_take_every_ranking_bonus_back_out():
    from stickerworker.pipeline.create import raw_prescreen
    assert raw_prescreen({"prescreen_score": 9.5, "prescreen": {"text_bonus": 1.0, "signal_bonus": 0.5,
                                                               "collector_bonus": 2.0}}) == 6.0
    assert raw_prescreen({"prescreen_score": 11.0, "prescreen": {"raw_score": 7.25, "collector_bonus": 2.0}}) == 7.25
    assert raw_prescreen({"prescreen_score": 12.0, "prescreen": None}) == 10.0  # clamped to the 0-10 scale
    assert raw_prescreen({"prescreen_score": 8.5, "prescreen": {"motion_bonus": 1.5}}) == 7.0


# ------------------------------------------------------------------ collection-filter switches (owner, 20 Dec 2026)
from stickerworker.settings import parse_settings  # noqa: E402


def _new_source(store, image, quality=90):
    data = encode(image, "JPEG", quality=quality)
    sha = hashlib.sha256(data).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "new"})
    return row, sha


def test_screening_defaults_are_all_on():
    s = parse_settings({}).screening
    assert s.scan and s.duplicates and s.quality and s.motion
    off = parse_settings({"screening": {"scan": False, "duplicates": False}}).screening
    assert off.scan is False and off.duplicates is False and off.quality and off.motion  # the rest keep their default


def test_quality_gate_rejects_a_tiny_picture_by_default(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)
    row, _ = _new_source(store, photo(width=120, height=120, seed=61))  # short side 120 < MIN_SIDE 150
    prescreen.run(ctx, 10)
    screened = store.source(row["id"])
    assert screened["status"] == "rejected" and screened["last_error"] == "too_small"


def test_quality_switch_off_lets_a_tiny_picture_through(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)
    row, _ = _new_source(store, photo(width=120, height=120, seed=62))
    ctx.settings = parse_settings({"screening": {"quality": False}})
    prescreen.run(ctx, 10)
    assert store.source(row["id"])["status"] == "screened"


def test_master_scan_switch_off_lets_a_tiny_picture_through(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)
    row, _ = _new_source(store, photo(width=120, height=120, seed=63))
    ctx.settings = parse_settings({"screening": {"scan": False}})  # master off covers every non-safety gate
    prescreen.run(ctx, 10)
    assert store.source(row["id"])["status"] == "screened"


def test_takedowns_block_even_with_scanning_off(ctx, store, monkeypatch):
    """The master switch relaxes quality/dedup only; a takedown match is a hard rule and always blocks."""
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)
    row, sha = _new_source(store, photo(seed=64))
    ctx.settings = parse_settings({"screening": {"scan": False}})
    ctx._takedowns = TakedownIndex([{"sha256": sha}])
    prescreen.run(ctx, 10)
    assert store.source(row["id"])["status"] == "taken_down"


def test_duplicate_switch_off_keeps_a_near_duplicate_as_the_same_template(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda _img: None)
    image = photo(seed=71)
    first, _ = _new_source(store, image, quality=92)
    prescreen.run(ctx, 10)
    assert store.source(first["id"])["status"] == "screened"  # becomes a known fingerprint
    dup, _ = _new_source(store, image, quality=78)  # the same picture again -> near-identical pHash
    prescreen.run(ctx, 10)
    rejected = store.source(dup["id"])
    assert rejected["status"] == "rejected" and rejected["last_error"].startswith("duplicate_of:")
    store.update_source(dup["id"], {"status": "new", "last_error": None})
    ctx.settings = parse_settings({"screening": {"duplicates": False}})
    prescreen.run(ctx, 10)
    kept = store.source(dup["id"])
    assert kept["status"] == "screened"
    assert kept["prescreen"]["template_of"].startswith("source:")  # still recorded as the same template


def test_a_user_upload_is_read_before_any_collected_picture(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    data = encode(photo(640, 560, seed=82), "JPEG", quality=90)
    _screen_as(ctx, store, "handnavigate", data, seed=1)
    mine = _screen_as(ctx, store, "creator", data, seed=2)
    (first,) = store.claim_sources("screened", "analyzing", 1, 600, by_score=True)
    assert first["id"] == mine["id"]
