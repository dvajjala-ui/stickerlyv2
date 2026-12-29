"""Analyze stage: score ordering, batch shrinking on 413, clean release when the AI stops."""
from __future__ import annotations

import hashlib
import io

from conftest import make_analysis
from PIL import Image
from samples import encode, gif, photo

from stickerworker.ai.base import AIInvalid, AIUnavailable
from stickerworker.ai.groq import RequestTooLarge
from stickerworker.pipeline import analyze, create
from stickerworker.settings import parse_settings


class StubAI:
    provider = "stub"

    def __init__(self, *, remaining: int = 100, max_images: int = 3, fail: Exception | None = None) -> None:
        self._remaining = remaining
        self.max_images = max_images
        self.fail = fail
        self.batches: list[list[str]] = []
        self.inputs: list = []

    def remaining(self, kind):
        return self._remaining

    def images_per_request(self):
        return 3

    def analyze(self, items, categories, protected):
        self.batches.append([item.ref for item in items])
        self.inputs.extend(items)
        if self.fail is not None:
            raise self.fail
        if len(items) > self.max_images:
            raise RequestTooLarge("request_too_large", 413)
        return [make_analysis(description=f"analysed {item.ref}") for item in items]


def add_source(store, seed: int, score: float, data: bytes | None = None) -> str:
    data = data if data is not None else encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "screened", "prescreen_score": score})
    return row["id"]


def add_gif_source(store, seed: int, score: float, *, frames: int = 16) -> str:
    data = gif(frames=frames)
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.gif"
    store.upload("sources", path, data, "image/gif")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/gif", "bytes": len(data),
                               "frames": frames, "site": "upload", "status": "screened", "prescreen_score": score})
    return row["id"]


def test_highest_prescreen_score_goes_first(ctx, store):
    low, high, mid = add_source(store, 1, 2.0), add_source(store, 2, 9.5), add_source(store, 3, 5.0)
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert ctx.ai.batches == [[high, mid, low]]
    assert summary["analyzed"] == 3
    row = store.source(high)
    assert row["status"] == "analyzed" and row["analysis"]["description"] == f"analysed {high}"
    assert row["analyzed_at"] and row["locked_until"] is None


def test_request_too_large_shrinks_the_batch(ctx, store):
    ids = [add_source(store, seed, 5.0) for seed in range(4)]
    ctx.ai = StubAI(max_images=1)
    summary = analyze.run(ctx, 10)
    assert [len(b) for b in ctx.ai.batches] == [3, 2, 1, 1, 1, 1]
    assert summary["analyzed"] == 4
    assert {store.source(i)["status"] for i in ids} == {"analyzed"}


def test_one_answer_for_several_pictures_is_asked_again_one_by_one(ctx, store):
    # 21 Dec: the same two pictures failed together three times and were given up.
    ids = [add_source(store, seed, 5.0) for seed in range(3)]

    class Merges(StubAI):
        def analyze(self, items, categories, protected):
            found = super().analyze(items, categories, protected)
            if len(items) > 1:
                raise AIInvalid(f"analysis_invalid:expected {len(items)} analyses")
            return found

    ctx.ai = Merges()
    summary = analyze.run(ctx, 10)
    assert [len(b) for b in ctx.ai.batches] == [3, 1, 1, 1]
    assert summary["analyzed"] == 3 and {store.source(i)["status"] for i in ids} == {"analyzed"}


def test_ai_stop_releases_sources_with_attempts_restored(ctx, store):
    ids = [add_source(store, seed, 5.0) for seed in range(3)]
    broken = add_source(store, 99, 9.9, data=b"\xff\xd8\xff not really a jpeg")
    ctx.ai = StubAI(fail=AIUnavailable("daily vision budget exhausted"))
    summary = analyze.run(ctx, 10)
    assert summary["stopped"] == "daily vision budget exhausted" and summary["released"] == 3
    for source_id in ids:
        row = store.source(source_id)
        assert (row["status"], row["attempts"], row["locked_until"]) == ("screened", 0, None)
    assert store.source(broken)["status"] == "failed"


def test_a_killed_run_leaves_rows_in_analyzing_that_the_next_run_reclaims(ctx, store):
    # Simulate a crashed run: a source stuck in 'analyzing' with an expired lease and a bumped attempt counter.
    stuck = add_source(store, 7, 8.0)
    store.update_source(stuck, {"status": "analyzing", "locked_until": "2000-01-01T00:00:00+00:00", "attempts": 1})
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert summary["reclaimed"] == 1
    row = store.source(stuck)
    assert row["status"] == "analyzed" and row["locked_until"] is None  # reclaimed, then analysed


def test_a_fresh_analyzing_lease_is_not_reclaimed(ctx, store):
    live = add_source(store, 8, 8.0)
    store.update_source(live, {"status": "analyzing", "locked_until": "2999-01-01T00:00:00+00:00"})
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert summary.get("reclaimed", 0) == 0 and store.source(live)["status"] == "analyzing"


def test_budget_gates_the_stage(ctx, store):
    add_source(store, 1, 5.0)
    ctx.ai = StubAI(remaining=0)
    assert analyze.run(ctx, 10) == {"skipped": "vision_budget_exhausted"}
    ctx.ai = None
    assert analyze.run(ctx, 10) == {"skipped": "no_ai_provider"}


def _missing_object_source(store, seed: int, score: float) -> str:
    """A screened source whose storage object does not exist: download() raises StoreError inside prepare()."""
    sha = hashlib.sha256(f"missing-{seed}".encode()).hexdigest()
    row = store.insert_source({"sha256": sha, "storage_path": f"upload/{sha[:2]}/{sha}.jpg", "mime": "image/jpeg",
                               "bytes": 10, "site": "upload", "status": "screened", "prescreen_score": score})
    return row["id"]


def test_download_blip_retries_one_row_without_aborting_the_stage(ctx, store):
    # P1: a StoreError downloading one source must retry that row, not crash the whole analyze stage.
    bad = _missing_object_source(store, 50, 9.9)  # highest score -> claimed and prepared first
    good = [add_source(store, seed, 5.0) for seed in (51, 52)]
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert summary["analyzed"] == 2  # the stage kept going past the broken row
    assert {store.source(i)["status"] for i in good} == {"analyzed"}
    row = store.source(bad)
    assert row["status"] == "screened" and row["locked_until"] is None  # back to the queue for a retry
    assert row["last_error"].startswith("prepare:") and row["attempts"] == 1


def test_repeated_download_failures_eventually_fail_the_row(ctx, store):
    bad = _missing_object_source(store, 53, 9.9)
    ctx.ai = StubAI()
    for _ in range(analyze.MAX_ATTEMPTS):
        analyze.run(ctx, 10)
    row = store.source(bad)
    assert row["status"] == "failed" and row["last_error"].startswith("prepare:")


def test_animated_sources_are_analyzed_from_a_filmstrip_when_clips_are_on(ctx, store):
    clip_id = add_gif_source(store, 60, 9.0)         # animated: judged on a filmstrip grid
    still_id = add_source(store, 61, 5.0)            # still: a single frame, no filmstrip
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    clip_row, still_row = store.source(clip_id), store.source(still_id)
    # The whole-clip frame count is recorded in the analysis jsonb so create can let it auto-publish.
    assert clip_row["analysis"]["frames_analyzed"] == analyze.FILMSTRIP_FRAMES
    assert "frames_analyzed" not in still_row["analysis"]
    inputs = {item.ref: item for item in ctx.ai.inputs}
    with Image.open(io.BytesIO(inputs[clip_id].jpeg)) as grid:
        strip_shape = grid.size
    with Image.open(io.BytesIO(inputs[still_id].jpeg)) as flat:
        still_shape = flat.size
    # 6 frames in 2 columns x 3 rows is taller than wide; the single still is a landscape photo.
    assert strip_shape[1] > strip_shape[0]
    assert still_shape[0] > still_shape[1]


def test_the_model_sees_the_frames_the_sticker_is_made_of(ctx, store, monkeypatch):
    source = add_gif_source(store, 64, 9.0)
    from_later = [photo(300, 300, seed=seed) for seed in range(20, 50)]
    monkeypatch.setattr(analyze.clip, "clip_frames", lambda data, mime: from_later)
    seen = []
    monkeypatch.setattr(analyze, "filmstrip", lambda frames: seen.extend(frames) or frames[0])
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    assert len(seen) == analyze.FILMSTRIP_FRAMES and all(any(f is known for known in from_later) for f in seen)
    assert create.read_past_start(store.source(source))
    assert not create.read_past_start({"analysis": {"frames_analyzed": 6}})  # read before 24 Dec 2026


def test_short_clips_record_how_few_frames_the_model_saw(ctx, store):
    short_id = add_gif_source(store, 62, 9.0, frames=2)
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    row = store.source(short_id)
    frames = row["analysis"]["frames_analyzed"]
    # A short clip is seen in fewer frames than the full filmstrip; the exact count is what create reads.
    assert frames == len(analyze.sample_clip_frames(store.download("sources", row["storage_path"]), "image/gif"))
    assert 2 <= frames < analyze.FILMSTRIP_FRAMES


def test_a_clips_frame_numbers_are_not_stored_as_its_words(ctx, store):
    source = add_gif_source(store, 65, 9.0)
    ctx.ai = StubAI()
    ctx.ai.analyze = lambda items, categories, protected: [
        make_analysis(has_text=True, text="1 2 3 4 5 6", language="en") for _ in items]
    analyze.run(ctx, 10)
    row = store.source(source)
    assert (row["analysis"]["text"], row["analysis"]["has_text"], row["language"]) == ("", False, "none")
    assert not row["has_text"]


def test_animated_sources_stay_parked_while_clips_are_off(ctx, store):
    parked = add_gif_source(store, 63, 9.0)
    ctx.settings = parse_settings({"recipes": {"clip": False}})
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert ctx.ai.batches == []  # no vision budget spent on a GIF while clips are off
    assert summary.get("animated_paused") == 1
    row = store.source(parked)
    assert row["status"] == "rejected" and row["last_error"] == "animated_paused"


def test_analyze_success_resets_attempts_for_the_create_stage(ctx, store):
    # P2: a successful analyze hands create a fresh attempt budget instead of carrying retries forward.
    sid = add_source(store, 54, 5.0)
    store.update_source(sid, {"attempts": 2})  # simulate earlier retries before this successful run
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    row = store.source(sid)
    assert row["status"] == "analyzed" and row["attempts"] == 0 and row["last_error"] is None


def reread(ctx, store, before: dict) -> dict:
    source_id = add_source(store, 41, 5.0)
    store.update_source(source_id, {"analysis": before})
    ctx.ai = StubAI()  # reads every picture as harmless
    assert analyze.run(ctx, 10)["analyzed"] == 1
    return store.source(source_id)


def test_reading_a_picture_again_keeps_its_metadata(ctx, store):
    """25 Dec 2026: Claude had read every waiting picture, and the worker's own reading would have wiped that."""
    metadata = {"by": "claude", "search_words": ["kaam khatam"], "mood": ["smug"], "emojis": ["😎"], "film": "",
                "nsfw": "none", "situation": "when all the work is done"}
    row = reread(ctx, store, {"description": "old", "metadata": metadata})
    assert row["analysis"]["metadata"] == metadata
    assert row["analysis"]["description"] == row["description"] == f"analysed {row['id']}"
    assert "kaam khatam" in row["tags"] and row["tags"] == row["analysis"]["tags"]
    assert row["nsfw"] == "none" and not row["minors"]


def test_reading_a_picture_again_never_loosens_an_outside_reading(ctx, store):
    row = reread(ctx, store, {"nsfw": "suggestive", "minors_likely": True, "real_person": True, "hate_or_slur": True,
                              "violence_or_gore": "graphic", "public_figure": "Someone",
                              "metadata": {"by": "claude", "nsfw": "explicit"}})
    analysis = row["analysis"]
    assert (row["nsfw"], row["minors"], row["real_person"]) == ("explicit", True, True)
    assert analysis["hate_or_slur"] and analysis["violence_or_gore"] == "graphic"
    assert analysis["public_figure"] == row["public_figure"] == "Someone"


def test_a_reading_without_metadata_is_simply_replaced(ctx, store):
    row = reread(ctx, store, {"nsfw": "explicit", "minors_likely": True, "hate_or_slur": True})
    assert row["nsfw"] == "none" and not row["minors"] and not row["analysis"]["hate_or_slur"]
    assert "metadata" not in row["analysis"]


def test_a_protected_name_in_kept_metadata_is_the_public_figure(ctx, store):
    name = ctx.protected[0]
    row = reread(ctx, store, {"metadata": {"text": f"{name} says hello"}})
    assert name in row["public_figure"] and row["analysis"]["public_figure"] == row["public_figure"]


def test_preflight_failures_refill_from_screened_without_spending_more_vision(ctx, store):
    corrupt = add_source(store, 95, 10, data=b"\xff\xd8\xff not a jpeg")
    missing = _missing_object_source(store, 96, 9)
    good = [add_source(store, seed, score) for seed, score in [(97, 8), (98, 7), (99, 6)]]
    ctx.ai = StubAI(remaining=2)
    result = analyze.run(ctx, 5)
    assert ctx.ai.batches == [good[:2]]
    assert (result["analyzed"], result["preflight_refilled"]) == (2, 2)
    assert store.source(corrupt)["status"] == "failed"
    assert (store.source(missing)["status"], store.source(missing)["attempts"]) == ("screened", 1)
    assert store.source(good[2])["status"] == "screened"
