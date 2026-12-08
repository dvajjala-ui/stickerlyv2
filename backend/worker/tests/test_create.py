"""Create stage lease safety: reclaim crashed leases and release rows when the trends read fails (P2)."""
from __future__ import annotations

import hashlib
import io

import pytest
from conftest import make_analysis
from PIL import ImageDraw
from samples import encode, gif, photo

from stickerworker.ai.base import TrendBrief
from stickerworker.analysis import Caption, analysis_from_row
from stickerworker.imaging.encode import encode_static
from stickerworker.imaging.validate import require_valid
from stickerworker.pipeline import create
from stickerworker.pipeline.gate import QualityGate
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
    # Defaults now: clip on, clip_review "auto" — a clip whose whole length was safety-checked publishes.
    assert intake_folder(store, inbox)["inserted"] == 2
    ok, _ = run_stages(ctx, "all", offline=True, local=True)
    assert ok
    sources = {row["topic_hint"]: row for row in store.rows("source_images")}
    assert sources["near still"]["last_error"] == "render:clip_no_visible_motion"
    assert sources["cartoon reaction"]["status"] == "used"
    (sticker,) = store.rows("stickers")
    assert sticker["quality_signals"]["motion_origin"] == "source_clip"
    assert sticker["recipe"] == "caption"
    # Analyze saw a filmstrip of the clip (>= MIN_CLIP_FRAMES_ANALYZED), so it auto-publishes to the stickers
    # bucket instead of private review.
    assert sources["cartoon reaction"]["analysis"]["frames_analyzed"] >= create.MIN_CLIP_FRAMES_ANALYZED
    assert sticker["status"] == "published"
    assert not sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert "clip_review_required" not in (sticker["review_note"] or "")
    with pytest.raises(StoreError):
        store.download(SOURCES_BUCKET, CLIP_REVIEW_PREFIX + sticker["file_path"])
    animation = require_valid(store.download(STICKERS_BUCKET, sticker["file_path"]), "animated")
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


def add_analyzed_with_analysis(store, seed: int) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                               "analysis": make_analysis().to_json()})
    return row["id"]


def animated_clip_bytes() -> bytes:
    from stickerworker.imaging import clip, compose
    from stickerworker.imaging.encode import encode_animated
    frames = clip.clip_frames(gif(), "image/gif")
    made = compose.clip_composed(frames, None)
    durations = [1000 // clip.FPS] * len(made.frames)
    return encode_animated(made.frames, durations)


def add_analyzed_clip(store, seed: int, *, frames_analyzed: int | None) -> str:
    data = gif()
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.gif"
    store.upload("sources", path, data, "image/gif")
    stored = make_analysis().to_json()
    if frames_analyzed is not None:
        stored["frames_analyzed"] = frames_analyzed
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/gif", "bytes": len(data),
                               "frames": 16, "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                               "analysis": stored})
    return row["id"]


def test_clip_fully_analyzed_needs_a_filmstrip_not_just_a_poster():
    assert create.clip_fully_analyzed({"analysis": {"frames_analyzed": create.MIN_CLIP_FRAMES_ANALYZED}})
    assert not create.clip_fully_analyzed({"analysis": {"frames_analyzed": 3}})
    assert not create.clip_fully_analyzed({"analysis": {}})          # poster-only (old rows)
    assert not create.clip_fully_analyzed({"analysis": {"frames_analyzed": True}})  # bool is not a count
    assert not create.clip_fully_analyzed({})


def test_clip_review_always_keeps_every_source_clip_in_private_review(ctx, store):
    ctx.settings = parse_settings({"recipes": {"clip": True, "clip_review": "always"}})
    row = store.source(add_analyzed_clip(store, 71, frames_analyzed=6))
    analysis = analysis_from_row(row, ctx.settings.categories)
    draft = create.Draft("direct", "animated", animated_clip_bytes(), ai_generated=False)
    status = create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx))
    assert status == "draft"
    (sticker,) = store.rows("stickers")
    assert sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert "clip_review_required" in sticker["review_note"]
    assert sticker["quality_signals"]["motion_origin"] == "source_clip"
    require_valid(store.download(SOURCES_BUCKET, sticker["file_path"]), "animated")


@pytest.mark.parametrize("frames_analyzed", [None, 3])
def test_poster_only_or_thin_clip_analysis_still_requires_review(ctx, store, frames_analyzed):
    # clip_review is "auto" by default, but a clip judged on fewer than MIN_CLIP_FRAMES_ANALYZED frames (or an
    # old poster-only analysis) was not fully safety-checked, so it stays a private draft.
    row = store.source(add_analyzed_clip(store, 72, frames_analyzed=frames_analyzed))
    analysis = analysis_from_row(row, ctx.settings.categories)
    draft = create.Draft("direct", "animated", animated_clip_bytes(), ai_generated=False)
    assert create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx)) == "draft"
    (sticker,) = store.rows("stickers")
    assert sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert "clip_review_required" in sticker["review_note"]


def test_reprocessing_a_source_does_not_duplicate_its_stickers(ctx, store):
    # P9: the source already produced a sticker in a prior run; a reprocess must not publish duplicate variants.
    sid = add_analyzed_with_analysis(store, 60)
    store.insert_sticker({"source_id": sid, "recipe": "caption", "kind": "static", "rating": "general",
                          "category": "reactions", "file_path": "prior.webp", "sha256": "a" * 64, "bytes": 100,
                          "status": "published"})
    before = len(store.rows("stickers"))
    summary = create.run(ctx, 10)
    assert summary.get("already_created") == 1
    assert len(store.rows("stickers")) == before  # no new variants
    assert store.source(sid)["status"] == "used"


def test_publish_draft_skips_an_existing_sha_without_orphaning_a_file(ctx, store):
    # P9: identical bytes already stored -> reject before upload, so no orphan object and no UNIQUE-violation abort.
    data = encode_static(photo(512, 512, seed=61))
    sha = hashlib.sha256(data).hexdigest()
    store.insert_sticker({"source_id": "other", "recipe": "direct", "kind": "static", "rating": "general",
                          "category": "reactions", "file_path": "existing.webp", "sha256": sha, "bytes": len(data),
                          "status": "published"})
    row = store.source(add_analyzed_with_analysis(store, 62))
    analysis = analysis_from_row(row, ctx.settings.categories)
    draft = create.Draft("direct", "static", data, ai_generated=False)
    result = create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx))
    assert result == "rejected:duplicate"
    assert len(store.rows("stickers")) == 1  # nothing inserted
    assert not (store.files / "stickers").exists() or not list((store.files / "stickers").glob("*.webp"))  # no upload


def test_a_clip_gets_an_18plus_variant_when_the_share_picks_its_source(ctx, monkeypatch):
    # Owner 2026-12-08: video stickers that work, and more 18+ humour. A clip renders one animated sticker per
    # chosen caption: the general one and, when the share picks the source, an 18+ humour one.
    lines = [Caption("Kya scene hai"), Caption("Ab toh gaya", style="savage", rating="adult")]
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: list(lines))
    analysis = make_analysis(category="office")
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 1}})
    drafts = create._clip(ctx, analysis, gif(), "image/gif", [], (), adult_floor=False, source_key="clip-a")
    assert [d.caption.rating for d in drafts] == ["general", "adult"]
    assert all(d.kind == "animated" and d.recipe == "caption" for d in drafts)
    assert drafts[0].data != drafts[1].data  # two different stickers, not one file twice
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 0}})
    drafts = create._clip(ctx, analysis, gif(), "image/gif", [], (), adult_floor=False, source_key="clip-a")
    assert [d.caption.rating for d in drafts] == ["general"]
    assert create.source_key({"sha256": "abc", "id": "x"}) == "abc" and create.source_key({"id": "x"}) == "x"
