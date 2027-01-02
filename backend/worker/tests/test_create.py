"""Create stage: lease safety (P2), and since 2026-12-09 every sticker that passes the hard rules publishes."""
from __future__ import annotations

import hashlib
import io
from dataclasses import replace

import pytest
from conftest import make_analysis
from PIL import Image, ImageDraw
from samples import encode, gif, photo

from stickerworker.ai.base import AIInvalid, AIUnavailable, TrendBrief
from stickerworker.analysis import Caption, analysis_from_row
from stickerworker.imaging.encode import EncodeError, encode_static
from stickerworker.imaging.validate import require_valid
from stickerworker.pipeline import create
from stickerworker.pipeline.gate import QualityGate
from stickerworker.pipeline.intake import intake_folder
from stickerworker.pipeline.rank import SECOND_LOSS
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


def test_focused_create_only_claims_exact_topic(ctx, store):
    other = add_analyzed(store, 51)
    target = add_analyzed(store, 52)
    store.update_source(other, {"topic_hint": "chai time extra", "prescreen_score": 10})
    store.update_source(target, {"topic_hint": "chai time"})
    ctx.settings = parse_settings({"create_focus": {"topic": "chai time"}})
    assert create.run(ctx, 1)["claimed"] == 1
    assert store.source(other)["attempts"] == 0
    assert store.source(target)["status"] == "failed"  # fixture has no analysis
    assert create.run(ctx, 1)["claimed"] == 0


@pytest.mark.parametrize(("mode", "expected"), [("static", {"still"}), ("animated", {"gif", "video"})])
def test_focused_create_claims_only_requested_format(ctx, store, mode, expected):
    ids = {name: add_analyzed(store, seed) for seed, name in enumerate(("still", "gif", "video"), start=55)}
    store.update_source(ids["gif"], {"mime": "image/gif", "frames": 4})
    store.update_source(ids["video"], {"mime": "video/mp4"})
    ctx.settings = parse_settings({"create_focus": {"format": mode}})
    result = create.run(ctx, 10)
    assert result["claimed"] == len(expected)
    assert {name for name, sid in ids.items() if store.source(sid)["status"] == "failed"} == expected


def test_clip_does_not_retry_above_pack_limit(monkeypatch):
    calls = []

    def too_large(*args, **kwargs):
        calls.append(kwargs)
        raise EncodeError("too large")

    monkeypatch.setattr(create, "encode_animated", too_large)
    frames = [Image.new("RGB", (512, 512), color) for color in ("black", "white")]
    with pytest.raises(EncodeError, match="too large"):
        create._clip_variant(frames, None)
    assert calls == [{}]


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
    # Defaults now: clip on. Every clip that passes the safety rules publishes (2026-12-09: no review rounds).
    assert intake_folder(store, inbox)["inserted"] == 2
    ok, _ = run_stages(ctx, "all", offline=True, local=True)
    assert ok
    sources = {row["topic_hint"]: row for row in store.rows("source_images")}
    assert sources["near still"]["last_error"] == "prepare:clip_no_visible_motion"  # before the paid reading
    assert sources["cartoon reaction"]["status"] == "used"
    (sticker,) = store.rows("stickers")
    assert sticker["quality_signals"]["motion_origin"] == "source_clip"
    assert sticker["recipe"] == "direct"  # a reaction that needs no words (pipeline/words.py)
    # Analyze saw a filmstrip of the clip (>= MIN_CLIP_FRAMES_ANALYZED); the sticker records that it did.
    assert sources["cartoon reaction"]["analysis"]["frames_analyzed"] >= create.MIN_CLIP_FRAMES_ANALYZED
    assert sticker["status"] == "published" and sticker["quality_signals"]["clip_fully_analyzed"] is True
    assert not sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert sticker["review_note"] is None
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
        result = create.run(ctx, 10)
    assert result.get("published") == 1, store.rows("source_images")[0]["last_error"]
    assert requests[0].avoid == () and requests[0].analysis.reply_context == "Can we move the call?"
    assert requests[1].avoid == ("Kya scene hai!",)
    assert {row["caption"] for row in store.rows("stickers")} == {"Kya scene hai!", "Calendar khol le"}


def test_the_writers_place_for_a_line_reaches_the_layout(ctx, store, monkeypatch):
    """Point 9 (owner, 9 Dec): a setup line goes on top and a punchline at the bottom, as the caption writer asked."""
    line = "Jab boss bole urgent hai"  # a setup; the picture is the reaction
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [Caption(line, place="top")])
    asked = []
    real = create.compose.captioned

    def spy(image, crop, text, where=""):
        asked.append((text, where))
        return real(image, crop, text, where)

    monkeypatch.setattr(create.compose, "captioned", spy)
    sid = add_analyzed(store, 61)
    store.update_source(sid, {"analysis": make_analysis(category="office").to_json()})
    result = create.run(ctx, 10)
    assert result.get("published") == 1, store.rows("source_images")[0]["last_error"]
    assert asked == [(line, "top")]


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


def test_a_stored_clip_review_always_no_longer_keeps_clips_private(ctx, store):
    # `recipes.clip_review` is still parsed (old rows carry it) but nothing reads it since 2026-12-09.
    ctx.settings = parse_settings({"recipes": {"clip": True, "clip_review": "always"}})
    row = store.source(add_analyzed_clip(store, 71, frames_analyzed=6))
    analysis = analysis_from_row(row, ctx.settings.categories)
    draft = create.Draft("direct", "animated", animated_clip_bytes(), ai_generated=False)
    assert create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx)) == "published"
    (sticker,) = store.rows("stickers")
    assert sticker["status"] == "published" and not sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert sticker["review_note"] is None and sticker["published_at"]
    assert sticker["quality_signals"]["motion_origin"] == "source_clip"
    require_valid(store.download(STICKERS_BUCKET, sticker["file_path"]), "animated")


def test_the_second_sticker_of_a_picture_ranks_lower_so_the_two_do_not_stand_together(ctx, store):
    row = store.source(add_analyzed_clip(store, 73, frames_analyzed=6))
    analysis = analysis_from_row(row, ctx.settings.categories)
    for seed in (1, 2):  # the two lanes of one picture: different files
        draft = create.Draft("direct", "static", encode_static(photo(seed=seed).convert("RGBA").resize((512, 512))),
                             ai_generated=False)
        assert create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx, [])) == "published"
    first, second = sorted((s["rank"] for s in store.rows("stickers")), reverse=True)
    assert second == first - SECOND_LOSS


@pytest.mark.parametrize("frames_analyzed", [None, 3])
def test_a_clip_judged_on_its_poster_alone_publishes_and_says_so(ctx, store, frames_analyzed):
    # A clip whose analysis saw only its poster frame (old rows) or a thin filmstrip publishes on that verdict
    # (2026-12-09); the sticker records that the whole clip was not checked (multi-frame analysis is planned).
    row = store.source(add_analyzed_clip(store, 72, frames_analyzed=frames_analyzed))
    analysis = analysis_from_row(row, ctx.settings.categories)
    draft = create.Draft("direct", "animated", animated_clip_bytes(), ai_generated=False)
    assert create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx)) == "published"
    (sticker,) = store.rows("stickers")
    assert sticker["status"] == "published" and not sticker["file_path"].startswith(CLIP_REVIEW_PREFIX)
    assert sticker["quality_signals"]["clip_fully_analyzed"] is False
    with pytest.raises(StoreError):
        store.download(SOURCES_BUCKET, CLIP_REVIEW_PREFIX + sticker["file_path"])


def test_create_makes_no_drafts_or_held_stickers(ctx, store):
    """Owner decision 2026-12-09: a weak render, a famous face or politics no longer park a sticker; every sticker
    that passes the hard rules is published, and only the hard rules reject. (A caption the safety judge could not
    read was in this list until 23 Dec 2026; it now waits, see the tests below.)"""
    ctx.settings = parse_settings({"quality_gate": {"enabled": True, "min_score": 100},
                                   "publish_policy": {"auto_publish": False, "min_quality": 10,
                                                      "celebrities": "review", "politics": "review"}})
    shapes = [make_analysis(category="office"), make_analysis(real_person=True, public_figure="Shah Rukh Khan"),
              make_analysis(politics=True, has_text=True, text="Election ke baad"),
              make_analysis(best_recipe="skip", sticker_score=3)]
    for seed, analysis in enumerate(shapes, start=80):
        store.update_source(add_analyzed(store, seed), {"analysis": analysis.to_json()})
    explicit = add_analyzed(store, 90)
    store.update_source(explicit, {"analysis": make_analysis(nsfw="explicit").to_json()})
    summary = create.run(ctx, 10)
    stickers = store.rows("stickers")
    assert stickers and {s["status"] for s in stickers} == {"published"} and summary["published"] == len(stickers)
    assert all(s["review_note"] is None and s["published_at"] for s in stickers)
    assert store.source(explicit)["status"] == "rejected"  # the hard rules still reject
    assert store.source(explicit)["last_error"] == "policy:explicit_image"
    assert not {"draft", "held"} & set(summary)


# ------------------------------------------------------------------ no caption without the safety judge (23 Dec 2026)
def judge_fails(ctx, monkeypatch, error) -> list[str]:
    """The caption safety judge raises `error`; returns the log of what was asked of the AI."""
    asked: list[str] = []
    write = ctx.ai.write_captions

    def judge(analysis, captions):
        asked.append("judge")
        raise error

    monkeypatch.setattr(ctx.ai, "judge_captions", judge)
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: asked.append("write") or write(request))
    return asked


def captionable(store, seed: int, **fields) -> str:
    sid = add_analyzed(store, seed)
    store.update_source(sid, {"analysis": make_analysis(**fields).to_json()})
    return sid


DIRECT = {"has_text": True, "text": "Ruk jaa", "best_recipe": "direct"}


def test_while_the_caption_judge_is_down_captions_wait_and_the_rest_goes_out(ctx, store, monkeypatch):
    asked = judge_fails(ctx, monkeypatch, AIUnavailable("rate limited"))
    waiting = [captionable(store, seed) for seed in (301, 302, 303)]
    for sid in waiting:
        store.update_source(sid, {"prescreen_score": 9.0})  # ahead of the others in the queue
    direct = captionable(store, 304, **DIRECT)
    submitted, _ = add_submitted(store, 170, best_recipe="caption")
    summary = create.run(ctx, 3)  # a run of three, all taken by the waiting pictures at first
    assert summary["published"] == 2 and summary["claimed"] == 5
    assert summary["caption_safety_waiting"] == 3 and summary["caption_judge_down"] == "rate limited"
    assert asked == ["write", "judge"]  # asked once, then no more lines are written to wait unread
    assert store.source(direct)["status"] == store.source(submitted)["status"] == "used"
    assert {s["source_id"] for s in store.rows("stickers")} == {direct, submitted}
    for sid in waiting:
        row = store.source(sid)
        assert (row["status"], row["attempts"], row["last_error"]) == ("analyzed", 0, "caption_safety_waiting")
        assert row["locked_until"] is not None  # set aside for this run, so it cannot be claimed again in it
    assert create.run(ctx, 3)["claimed"] == 0
    # The next run, the judge back: the wait is over and nothing is stranded.
    monkeypatch.undo()
    for sid in waiting:
        store.update_source(sid, {"locked_until": "2000-01-01T00:00:00+00:00"})
    again = create.run(ctx, 10)
    assert again["published"] >= 3 and {store.source(sid)["status"] for sid in waiting} == {"used"}


def test_one_unreadable_answer_holds_only_that_picture(ctx, store, monkeypatch):
    asked = judge_fails(ctx, monkeypatch, AIInvalid("verdicts_missing"))
    for seed in (305, 306):
        captionable(store, seed)
    summary = create.run(ctx, 10)
    assert summary["caption_safety_waiting"] == 2 and "caption_judge_down" not in summary
    assert asked.count("judge") == 2 and store.rows("stickers") == []


def test_an_uncaptioned_clip_with_our_line_waits_too(ctx, store, monkeypatch):
    judge_fails(ctx, monkeypatch, AIUnavailable("down"))
    data = gif()
    path = "upload/clip/wait.gif"
    store.upload("sources", path, data, "image/gif")
    row = store.insert_source({"sha256": hashlib.sha256(data).hexdigest(), "storage_path": path, "mime": "image/gif",
                               "frames": 16, "bytes": len(data), "site": "upload", "status": "analyzed",
                               "prescreen_score": 6.0, "analysis": make_analysis().to_json()})
    assert create.run(ctx, 10)["caption_safety_waiting"] == 1
    assert store.rows("stickers") == [] and store.source(row["id"])["status"] == "analyzed"


def test_with_no_ai_at_all_direct_stickers_still_go_out(ctx, store):
    ctx.ai = None
    direct = captionable(store, 307, **DIRECT)
    waits = captionable(store, 308, caption_ideas=("Sach mein?",))
    summary = create.run(ctx, 10)
    assert summary["published"] == 1 and store.source(direct)["status"] == "used"
    assert store.source(waits)["last_error"] == "caption_safety_waiting"


def test_a_picture_the_model_says_to_skip_is_kept_and_not_published(ctx, store):
    # Owner, 10 Dec: "they are memes, not stickers". 62 of the 177 stickers live that day were pictures the model
    # said to skip (comic strips, charts, stock scenes), used as found under the 9 Dec "use everything" rule.
    sid = add_analyzed(store, 95)
    store.update_source(sid, {"analysis": make_analysis(best_recipe="skip", sticker_score=6).to_json()})
    summary = create.run(ctx, 10)
    assert summary.get("published", 0) == 0 and summary["not_a_sticker"] == 1 and store.rows("stickers") == []
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", "not_a_sticker:model_skip")
    assert row["analysis"] and store.download(SOURCES_BUCKET, row["storage_path"])  # kept: nothing is deleted


def test_with_the_sticker_check_off_a_doubtful_picture_is_published_as_found(ctx, store):
    ctx.settings = parse_settings({"sticker_fit": {"enabled": False}})
    sid = add_analyzed(store, 95)
    store.update_source(sid, {"analysis": make_analysis(best_recipe="skip", sticker_score=3).to_json()})
    result = create.run(ctx, 10)
    assert result.get("published") == 1, store.rows("source_images")[0]["last_error"]
    (sticker,) = store.rows("stickers")
    assert (sticker["recipe"], sticker["status"], sticker["caption"]) == ("direct", "published", None)
    assert store.source(sid)["status"] == "used"


@pytest.mark.parametrize(("site", "fields", "why"), [
    ("pinterest", {"kind": "text_post", "has_text": True, "text": "Good morning"}, "text_post"),
    ("pinterest", {"has_text": True, "text": "one two three four five six seven eight nine ten eleven twelve more",
                   "best_recipe": "direct"}, "too_much_text"),
    ("pinterest", {"sticker_score": 4}, "low_sticker_score"),
    ("openverse", {"sticker_score": 7}, "stock_photo"),
    ("wikimedia", {"sticker_score": 7, "best_recipe": "cutout"}, "stock_photo"),
])
def test_what_is_not_a_sticker_is_kept_with_its_reason(ctx, store, site, fields, why):
    sid = add_analyzed(store, 98)
    store.update_source(sid, {"site": site, "analysis": make_analysis(**fields).to_json()})
    assert create.run(ctx, 10).get("published", 0) == 0 and store.rows("stickers") == []
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", f"not_a_sticker:{why}") and row["analysis"]


@pytest.mark.parametrize(("site", "fields"), [
    ("pinterest", {"sticker_score": 5}),  # "works with a caption"
    ("openverse", {"sticker_score": 8}),  # the rare stock photo that is a clear reaction
    ("pinterest", {"has_text": True, "text": "Ruk jaa helmet nahi hai", "best_recipe": "direct"}),
])
def test_a_real_sticker_still_publishes(ctx, store, site, fields):
    sid = add_analyzed(store, 99)
    store.update_source(sid, {"site": site, "analysis": make_analysis(**fields).to_json()})
    assert create.run(ctx, 10)["published"] >= 1 and store.source(sid)["status"] == "used"


def test_a_picture_scored_below_three_is_kept_and_not_published(ctx, store):
    # TODO 3 (9 Dec): kept with its analysis, parked with a reason that a requeue can find, never published.
    sid = add_analyzed(store, 97)
    store.update_source(sid, {"analysis": make_analysis(best_recipe="skip", sticker_score=1).to_json()})
    summary = create.run(ctx, 10)
    assert summary.get("published", 0) == 0 and store.rows("stickers") == []
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", "low_sticker_score") and row["analysis"]


def test_a_plain_photo_of_a_private_child_is_kept_and_not_published(ctx, store):
    # 9 Dec: strangers' children went out as found. Parked with its analysis and a reason a requeue can find.
    sid = add_analyzed(store, 95)
    store.update_source(sid, {"analysis": make_analysis(best_recipe="skip", real_person=True, minors_likely=True,
                                                        kind="scene").to_json()})
    summary = create.run(ctx, 10)
    assert summary.get("published", 0) == 0 and store.rows("stickers") == []
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", "private_child_photo") and row["analysis"]


CHILD = {"real_person": True, "minors_likely": True, "kind": "scene", "caption_ideas": ()}


def test_a_private_childs_clip_goes_out_only_with_our_caption(ctx, monkeypatch):
    # 9 Dec: the still rule ("never published unchanged") now holds for clips. A caption follows the caption rules
    # for children (no 18+ line, even when the share would pick the source); without one there is no sticker.
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 1}})
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [
        Caption("Kya scene hai"), Caption("Ab toh gaya", style="savage", rating="adult")])
    drafts = create._clip(ctx, make_analysis(**CHILD), gif(), "image/gif", [], (), adult_floor=False, source_key="k")
    assert [(d.recipe, d.caption.text, d.caption.rating) for d in drafts] == [("caption", "Kya scene hai", "general")]
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [])
    assert create._clip(ctx, make_analysis(**CHILD), gif(), "image/gif", [], (), adult_floor=False) == []
    # Any other clip without a caption that fits still goes out as it is.
    [plain] = create._clip(ctx, make_analysis(caption_ideas=()), gif(), "image/gif", [], (), adult_floor=False)
    assert (plain.recipe, plain.caption) == ("direct", None)


@pytest.mark.parametrize("clip_source", [True, False])
def test_a_private_childs_picture_without_a_caption_is_kept_never_published_unchanged(ctx, store, monkeypatch,
                                                                                      clip_source):
    # Before 9 Dec a child's photo the model asked a caption for went out unchanged when no caption fitted (the
    # "reaction works without text" fallback), and a child's clip always did. Now the source waits for another try
    # like a blank template and, after MAX_ATTEMPTS, joins the kept child photos (TODO 3).
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [])
    sid = add_analyzed_clip(store, 97, frames_analyzed=6) if clip_source else add_analyzed(store, 97)
    store.update_source(sid, {"analysis": make_analysis(**CHILD).to_json()})
    for attempt in range(1, create.MAX_ATTEMPTS):
        summary = create.run(ctx, 10)
        row = store.source(sid)
        assert summary["private_child_without_caption"] == 1 and store.rows("stickers") == []
        assert (row["status"], row["last_error"], row["attempts"]) == ("analyzed", "private_child_without_caption",
                                                                       attempt)
    create.run(ctx, 10)
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", "private_child_photo") and row["analysis"]
    assert store.rows("stickers") == []


@pytest.mark.parametrize("clip_source", [True, False])
def test_stickers_from_an_18plus_topic_go_to_the_18plus_lane_as_clips_and_stills(ctx, store, monkeypatch,
                                                                              clip_source):
    # Owner, 9 Dec: 18+ humour in video stickers as well as image stickers. A source from an 18+ topic (here its GIF
    # form) floors what it makes to `adult`, whether the line asked for was general or 18+; with both lines rated
    # 18+, one line per rating is kept, so the source makes one 18+ sticker.
    asked = []
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: asked.append(request) or [
        Caption("Kya scene hai"), Caption("Ab toh gaya", style="double_meaning", rating="adult")])
    sid = add_analyzed_clip(store, 98, frames_analyzed=6) if clip_source else add_analyzed(store, 98)
    store.update_source(sid, {"topic_hint": "dirty jokes gifs",
                              "analysis": make_analysis(category="funny", caption_ideas=()).to_json()})
    summary = create.run(ctx, 10)
    [sticker] = store.rows("stickers")
    assert summary["published"] == 1 and sticker["status"] == "published" and sticker["rating"] == "adult"
    assert sticker["kind"] == ("animated" if clip_source else "static")
    assert sticker["caption"] in ("Kya scene hai", "Ab toh gaya")
    # The writer was asked for 18+ lines in the full 18+ style list (no real person in the picture).
    [request] = asked
    assert request.adult > 0 and "double_meaning" in request.adult_styles


def test_each_sticker_carries_its_discover_rank(ctx, store):
    # 9 Dec: Discover sorts by this rank plus freshness. A picture the AI picked to go out as found, without words,
    # ranks by that pick (10) plus its score. (Until 10 Dec this test used a picture the AI said to skip, rank 6;
    # those are no longer published.)
    sid = add_analyzed(store, 94)
    store.update_source(sid, {"analysis": make_analysis(best_recipe="direct", sticker_score=6).to_json()})
    create.run(ctx, 10)
    [sticker] = store.rows("stickers")
    assert (sticker["recipe"], sticker["caption"], sticker["rank"]) == ("direct", None, 16)


def test_a_blank_template_without_a_usable_caption_is_kept_for_another_try(ctx, store, monkeypatch):
    # A blank template is never published bare. When no caption fits, the source goes back to the queue (it is not
    # rejected) and only fails after MAX_ATTEMPTS tries.
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [])
    sid = add_analyzed(store, 96)
    store.update_source(sid, {"site": "imgflip", "analysis": make_analysis(has_text=False, kind="meme",
                                                                           caption_ideas=()).to_json()})
    for attempt in range(1, create.MAX_ATTEMPTS):
        summary = create.run(ctx, 10)
        row = store.source(sid)
        assert summary["template_without_caption"] == 1 and store.rows("stickers") == []
        assert (row["status"], row["last_error"], row["attempts"]) == ("analyzed", "template_without_caption", attempt)
    create.run(ctx, 10)
    assert store.source(sid)["status"] == "failed" and store.rows("stickers") == []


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


def add_submitted(store, size: int, **analysis) -> tuple[str, bytes]:
    """A finished sticker from the app, as creator_intake.py queues it."""
    art = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    draw = ImageDraw.Draw(art)
    draw.ellipse((256 - size, 256 - size, 256 + size, 256 + size), fill=(230, 80, 80, 255))
    for x in (200, 312):  # a face: one flat colour is refused as an empty card
        draw.ellipse((x - 35, 190, x + 35, 260), fill=(255, 255, 255, 255))
    draw.chord((190, 260, 322, 370), 0, 180, fill=(40, 20, 20, 255))
    data = encode_static(art)
    sha = hashlib.sha256(data).hexdigest()
    path = f"creators/{size}/{sha}.webp"
    store.upload(SOURCES_BUCKET, path, data, "image/webp")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/webp", "bytes": len(data),
                               "site": "community", "collector": "creator", "author": "maker_1", "status": "analyzed",
                               "prescreen_score": 6.0, "analysis": make_analysis(**analysis).to_json()})
    return row["id"], data


@pytest.mark.parametrize("best", ["caption", "cutout", "direct"])
def test_a_submitted_sticker_is_published_exactly_as_its_maker_made_it(ctx, store, monkeypatch, best):
    monkeypatch.setattr(create, "get_captions", lambda *a, **k: pytest.fail("a finished sticker needs no caption"))
    _, data = add_submitted(store, 180, best_recipe=best)
    result = create.run(ctx, 10)
    assert result.get("published") == 1, store.rows("source_images")[0]["last_error"]
    (made,) = store.rows("stickers")
    assert (made["recipe"], made["sha256"]) == ("direct", hashlib.sha256(data).hexdigest())
    assert made["credit"]["author"] == "maker_1"


def test_a_submitted_private_child_photo_is_not_published_unchanged(ctx, store):
    sid, _ = add_submitted(store, 150, best_recipe="caption", real_person=True, minors_likely=True, kind="scene")
    create.run(ctx, 10)
    assert store.rows("stickers") == [] and store.source(sid)["last_error"] == "private_child_photo"


@pytest.mark.parametrize("fields, expected", [
    ({"sticker_score": 4, "has_text": True, "text": "That was close", "language": "en"}, "general"),
    ({"kind": "baby", "category": "baby", "minors_likely": True, "description": "wholesome cartoon"}, "general"),
    ({"nsfw": "suggestive", "category": "relationship"}, "adult"),
    ({"nsfw": "explicit"}, None),
    ({"minors_likely": True, "nsfw": "suggestive"}, None),
    ({"real_person": True, "nsfw": "suggestive"}, None),
    ({"hate_or_slur": True}, None),
    ({"violence_or_gore": "graphic"}, None),
])
def test_community_upload_uses_safety_and_local_checks_without_optional_ai(ctx, store, fields, expected):
    class NoEditorialJudge:
        def judge(self, *args, **kwargs):
            pytest.fail("community uploads must not be sent to the editorial judge")

    class NoEmbedder:
        def embed(self, text):
            pytest.fail("community caption must not be sent for embedding")

    ctx.settings = parse_settings({
        "publish_policy": {"adult_lane": True},
        "quality_gate": {"sticker_judge": "enforce"},
        "embeddings": {"dedupe": True},
    })
    ctx.judge = NoEditorialJudge()
    ctx.embedder = NoEmbedder()
    sid, original = add_submitted(store, 150, **fields)
    create.run(ctx, 10)
    if expected is None:
        assert store.rows("stickers") == []
        assert store.source(sid)["last_error"].startswith("policy:")
    else:
        assert store.source(sid)["last_error"] is None, store.source(sid)["last_error"]
        (sticker,) = store.rows("stickers")
        assert sticker["rating"] == expected
        assert sticker["sha256"] == hashlib.sha256(original).hexdigest()


# ------------------------------ the caption judge switched off (GROQ_SAFETY_MODEL="")
@pytest.mark.parametrize("off", [True, False])
def test_a_run_says_that_the_caption_judge_is_switched_off(ctx, store, off):
    log: list[str] = []
    ctx.log = log.append
    ctx.ai.provider = "groq"
    ctx.env = replace(ctx.env, safety_model="" if off else "a-judge")
    captionable(store, 311)
    captionable(store, 312, **DIRECT)
    summary = create.run(ctx, 2)
    assert summary["source_used"] == 2  # it is said, not stopped
    assert summary.get("caption_judge_off", "") == ("GROQ_SAFETY_MODEL is empty" if off else "")
    assert len([line for line in log if "GROQ_SAFETY_MODEL is empty" in line]) == (1 if off else 0)
    judged = {bool(s["quality_signals"].get("caption_form")): s["quality_signals"].get("caption_judged")
              for s in store.rows("stickers")}
    assert judged == {True: False if off else None, False: None}  # only a line of ours is judged


def test_the_pretend_ai_has_its_own_judge(ctx, store):
    ctx.env = replace(ctx.env, safety_model="")
    captionable(store, 313)
    assert "caption_judge_off" not in create.run(ctx, 1)
