"""Create stage lease safety: reclaim crashed leases and release rows when the trends read fails (P2)."""
from __future__ import annotations

import hashlib
import io

import pytest
from conftest import make_analysis
from PIL import ImageDraw
from samples import encode, gif, photo

from stickerworker.ai.base import TrendBrief
from stickerworker.analysis import Caption
from stickerworker.imaging.validate import require_valid
from stickerworker.pipeline import create
from stickerworker.pipeline.intake import intake_folder
from stickerworker.pipeline.runner import run_stages
from stickerworker.settings import parse_settings
from stickerworker.store.base import CLIP_REVIEW_PREFIX, SOURCES_BUCKET, STICKERS_BUCKET, StoreError


def add_analyzed(store, seed: int, *, attempts: int = 0, locked_until: str | None = None) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                               "attempts": attempts, "locked_until": locked_until})
    return row["id"]


def test_create_reclaims_a_crashed_analyzed_lease(ctx, store):
    # A previous create run died mid-row: status analyzed, expired lease, a bumped attempt counter.
    sid = add_analyzed(store, 41, attempts=1, locked_until="2000-01-01T00:00:00+00:00")
    summary = create.run(ctx, 10)
    assert summary["reclaimed"] == 1
    row = store.source(sid)
    # Reclaimed (lease cleared, attempt refunded), then claimed and processed. No stored analysis -> failed fast,
    # but the important part is the row is no longer stranded under an expired lease.
    assert row["locked_until"] is None and row["status"] == "failed"


def test_a_fresh_analyzed_lease_is_not_reclaimed(ctx, store):
    sid = add_analyzed(store, 43, locked_until="2999-01-01T00:00:00+00:00")
    summary = create.run(ctx, 10)
    assert summary.get("reclaimed", 0) == 0
    assert store.source(sid)["status"] == "analyzed"  # still leased by the "other" run, untouched


def test_source_clip_requires_visible_motion_and_records_its_origin(ctx, store, tmp_path):
    inbox = tmp_path / "in"
    inbox.mkdir()
    (inbox / "cartoon_reaction.gif").write_bytes(gif())
    frame = photo(360, 360, seed=111)
    almost_same = frame.copy()
    ImageDraw.Draw(almost_same).rectangle((2, 2, 6, 6), fill="black")
    data = io.BytesIO()
    frame.save(data, format="GIF", save_all=True, append_images=[almost_same], duration=160, loop=0)
    (inbox / "near_still.gif").write_bytes(data.getvalue())
    ctx.settings = parse_settings({"recipes": {"clip": True, "motion": False}})
    assert intake_folder(store, inbox)["inserted"] == 2
    ok, _ = run_stages(ctx, "all", offline=True, local=True)
    assert ok
    sources = {row["topic_hint"]: row for row in store.rows("source_images")}
    assert sources["near still"]["last_error"] == "render:clip_no_visible_motion"
    assert sources["cartoon reaction"]["status"] == "used"
    (sticker,) = store.rows("stickers")
    assert sticker["quality_signals"]["motion_origin"] == "source_clip"
    assert sticker["recipe"] == "caption"
    assert sticker["status"] == "draft" and "clip_review_required" in sticker["review_note"]
    assert sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    with pytest.raises(StoreError):
        store.download(STICKERS_BUCKET, sticker["file_path"])
    animation = require_valid(store.download(SOURCES_BUCKET, sticker["file_path"]), "animated")
    assert animation.frames >= 2 and animation.duration_ms <= 3000


def test_trends_read_failure_releases_the_rows_it_just_leased(ctx, store, monkeypatch):
    sid = add_analyzed(store, 42)

    def boom(*args, **kwargs):
        raise StoreError("trends read failed")

    monkeypatch.setattr(store, "active_trends", boom)
    with pytest.raises(StoreError):
        create.run(ctx, 10)
    row = store.source(sid)
    # The guard unlocked the row and refunded the attempt the claim had just bumped, so a later run can retry it.
    assert row["status"] == "analyzed" and row["locked_until"] is None and row["attempts"] == 0


def test_create_remembers_recent_captions_between_runs(ctx, store, monkeypatch):
    requests = []

    def captions(request):
        requests.append(request)
        return [Caption("Kya scene hai!" if len(requests) == 1 else "KYA scene hai."), Caption("Calendar khol le")]

    monkeypatch.setattr(ctx.ai, "write_captions", captions)
    analysis = make_analysis(category="office", reply_context="Can we move the call?")
    for seed in (55, 56):
        sid = add_analyzed(store, seed)
        store.update_source(sid, {"analysis": analysis.to_json()})
        assert create.run(ctx, 10)["published"] == 1
    assert requests[0].avoid == () and requests[0].analysis.reply_context == "Can we move the call?"
    assert requests[1].avoid == ("Kya scene hai!",)
    assert {row["caption"] for row in store.rows("stickers")} == {"Kya scene hai!", "Calendar khol le"}


def test_caption_trends_require_specific_evidence_from_the_source():
    briefs = [TrendBrief("world", "World Cup Final", ("world cup", "cricket", "final")),
              TrendBrief("phone", "New Phone Launch", ("phone", "launch"))]
    assert create.source_trends(make_analysis(description="A school cricket final"), briefs) == []
    approved = create.source_trends(make_analysis(tags=("world cup", "surprise")), briefs)
    assert [trend.id for trend in approved] == ["world"]
