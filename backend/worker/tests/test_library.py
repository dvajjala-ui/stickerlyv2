"""HandNavigate's library (collected_images in the same project) feeding the sticker queue."""
from __future__ import annotations

import hashlib
import io

import pytest
from PIL import Image, ImageSequence
from samples import gif

from stickerworker.imaging import clip
from stickerworker.imaging.validate import require_valid
from stickerworker.pipeline import analyze, create, library, prescreen
from stickerworker.pipeline.fingerprints import TakedownIndex
from stickerworker.pipeline.runner import run_stages
from stickerworker.store.base import SOURCES_BUCKET, STICKERS_BUCKET, StoreError


def png(color: tuple[int, int, int], size: tuple[int, int] = (400, 300)) -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", size, color).save(buffer, "PNG")
    return buffer.getvalue()


def mp4(size: int = 96, tag: bytes = b"") -> bytes:
    """An MP4 by its magic bytes: a well-formed `ftyp` box, then filler up to `size` bytes. The library stage reads
    the type from the bytes and does not decode video (prescreen does, with ffmpeg)."""
    return (b"\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00mp42isom" + tag).ljust(size, b"\x00")


def add(store, data: bytes, topic: str = "memes", source: str = "pinterest") -> str:
    sha = hashlib.sha256(data).hexdigest()
    store.add_handnavigate_image({
        "source": source, "topic_key": topic, "source_page_url": "https://in.pinterest.com/search/pins/?q=memes",
        "source_image_url": f"https://i.pinimg.com/736x/{sha[:8]}.png", "storage_path": f"{source}/{topic}/{sha}.png",
        "sha256": sha, "mime_type": "image/png"}, data)
    return sha


def add_video(store, data: bytes, topic: str = "reaction_gifs", ext: str = "mp4", mime: str = "video/mp4") -> str:
    """A video pin as HandNavigate stores it since 9 Dec 2026: the pin's own MP4 from v1.pinimg.com, under
    `<source>/<topic>/<sha256>.mp4` with `mime_type` video/mp4."""
    sha = hashlib.sha256(data).hexdigest()
    store.add_handnavigate_image({
        "source": "pinterest", "topic_key": topic,
        "source_page_url": "https://in.pinterest.com/search/pins/?q=reaction%20gif",
        "source_image_url": f"https://v1.pinimg.com/videos/mc/720p/{sha[:2]}/{sha[2:4]}/{sha[4:6]}/{sha[:32]}.{ext}",
        "storage_path": f"pinterest/{topic}/{sha}.{ext}", "sha256": sha, "mime_type": mime}, data)
    return sha


def test_without_a_library_the_stage_does_nothing(ctx):
    assert library.run(ctx) == {"seen": 0}


def test_new_images_are_queued_once_with_their_provenance(ctx, store):
    sha = add(store, png((200, 30, 30)), topic="hinglish_memes")
    first = library.run(ctx)
    assert first["queued"] == 1
    row = store._select("source_images", "select * from source_images", ())[0]
    assert row["sha256"] == sha and row["collector"] == "handnavigate" and row["site"] == "pinterest"
    assert row["topic_hint"] == "hinglish memes" and row["license"] == "reference_only" and row["status"] == "new"
    assert row["width"] == 400 and row["page_url"].startswith("https://in.pinterest.com/")
    original = store.download("handnavigate-images", f"pinterest/hinglish_memes/{sha}.png")
    assert store.download(SOURCES_BUCKET, row["storage_path"]) == original
    second = library.run(ctx)
    assert second.get("queued", 0) == 0 and second["seen"] == 0, "a queued row is anti-joined out, not re-read (P12)"


def test_changed_or_missing_bytes_are_not_queued(ctx, store):
    sha = add(store, png((10, 200, 10)))
    store.upload("handnavigate-images", f"pinterest/memes/{sha}.png", png((1, 2, 3)), "image/png")
    assert library.run(ctx)["skipped_changed"] == 1
    assert store.existing_sha256([sha]) == set()


def test_dry_run_plans_without_writing(ctx, store):
    add(store, png((0, 0, 200)))
    ctx.dry_run = True
    assert library.run(ctx)["planned"] == 1
    assert store._select("source_images", "select * from source_images", ()) == []


def test_a_project_without_handnavigate_tables_is_skipped(ctx, store, monkeypatch):
    def missing(limit):
        raise StoreError("GET /rest/v1/collected_images -> HTTP 404 relation does not exist")
    monkeypatch.setattr(store, "handnavigate_images", missing)
    assert library.run(ctx)["skipped"] == "no_handnavigate_library"


def test_images_from_a_switched_off_topic_are_not_queued_until_it_is_back_on(ctx, store):
    meme = add(store, png((250, 200, 10)), topic="memes")
    generic = add(store, png((10, 120, 250)), topic="travel")
    store.set_collection_topic("travel", False)
    first = library.run(ctx)
    assert first["queued"] == 1 and first["seen"] == 1  # the switched-off topic is filtered out server-side (P12)
    assert store.existing_sha256([meme, generic]) == {meme}  # nothing downloaded or queued for 'travel'
    store.set_collection_topic("travel", True)
    assert library.run(ctx)["queued"] == 1, "switching the topic back on imports its images"
    assert store.existing_sha256([generic]) == {generic}


def test_a_project_without_the_topics_table_filters_nothing(ctx, store, monkeypatch):
    add(store, png((90, 90, 90)), topic="travel")
    def missing():
        raise StoreError("GET /rest/v1/collection_topics -> HTTP 404 relation does not exist")
    monkeypatch.setattr(store, "disabled_collection_topics", missing)
    assert library.run(ctx)["queued"] == 1


def test_image_url_takedown_is_matched_in_library(ctx, store):
    data = png((5, 5, 5))
    sha = add(store, data, topic="memes")
    img_url = f"https://i.pinimg.com/736x/{sha[:8]}.png"  # matches add()'s source_image_url
    ctx._takedowns = TakedownIndex([{"source_url": img_url}])
    out = library.run(ctx)
    assert out.get("skipped_takedown") == 1 and out.get("queued", 0) == 0
    assert store.existing_sha256([sha]) == set()  # never queued


def test_a_backlog_larger_than_one_run_drains(ctx, store):
    # P12: already-queued rows must not eat the window. After a first batch is queued, the next run reaches the
    # older pending images instead of re-reading the newest ones it just imported (the old newest-200 bug).
    shas = [add(store, png((30 + i * 40, 60, 90)), topic="memes") for i in range(5)]
    assert library.run(ctx, limit=3)["queued"] == 3
    assert library.run(ctx, limit=3)["queued"] == 2  # the remaining backlog, not the three already queued
    assert store.existing_sha256(shas) == set(shas)
    assert library.run(ctx, limit=3)["seen"] == 0  # fully drained


# --------------------------------------------------------------------- videos (HandNavigate's GIF topics)

def test_a_video_pin_is_queued_as_an_mp4_with_its_provenance(ctx, store):
    # HandNavigate's GIF topics bring a video pin's MP4 since 9 Dec 2026. Until then this stage passed pictures only
    # and counted every MP4 `skipped_unsupported` on every run.
    data = mp4()
    sha = add_video(store, data)
    assert library.run(ctx)["queued"] == 1
    row = store.rows("source_images")[0]
    assert row["sha256"] == sha and row["mime"] == "video/mp4" and row["bytes"] == len(data)
    assert row["storage_path"] == f"pinterest/{sha[:2]}/{sha}.mp4"
    assert store.download(SOURCES_BUCKET, row["storage_path"]) == data
    assert row["collector"] == "handnavigate" and row["site"] == "pinterest" and row["status"] == "new"
    assert row["topic_hint"] == "reaction gifs" and row["license"] == "reference_only"
    assert row["source_url"].startswith("https://v1.pinimg.com/videos/") and row["source_url"].endswith(".mp4")
    assert row["page_url"].startswith("https://in.pinterest.com/")
    # Not decoded here (prescreen reads the frames with ffmpeg); the mime alone makes it clip material downstream.
    assert row["width"] is None and row["height"] is None and analyze.is_animated_source(row)
    second = library.run(ctx)
    assert second.get("queued", 0) == 0 and second["seen"] == 0  # imported once, like a picture


def test_a_video_over_the_sources_limit_is_still_skipped_as_too_large(ctx, store):
    # 10 MiB is the `sources` bucket's limit and also the largest MP4 HandNavigate keeps, so its largest file fits.
    fits = add_video(store, mp4(library.SOURCES_MAX_BYTES))
    over = add_video(store, mp4(library.SOURCES_MAX_BYTES + 1))
    out = library.run(ctx)
    assert out["skipped_too_large"] == 1 and out["queued"] == 1
    assert store.existing_sha256([fits, over]) == {fits}


def test_a_file_that_is_no_picture_or_video_is_still_skipped_as_unsupported(ctx, store):
    # The type comes from the bytes, never from HandNavigate's mime_type or the file name: a web page stored as a
    # video and a PDF stored as a picture are both left out.
    page = b"<!doctype html><html><head><title>Pinterest</title></head><body>Log in to see more</body></html>"
    as_video = add_video(store, page)
    as_picture = add(store, b"%PDF-1.7\n" + b"0" * 64)
    out = library.run(ctx)
    assert out["skipped_unsupported"] == 2 and out.get("queued", 0) == 0
    assert store.existing_sha256([as_video, as_picture]) == set()


def test_a_webm_is_queued_as_a_video_too(ctx, store):
    # HandNavigate sends MP4 only today. WebM passes because the `sources` bucket and every later stage take it
    # exactly like MP4 (VIDEO_MIMES), as harvest's Commons clips and the folder intake already do.
    data = b"\x1a\x45\xdf\xa3" + b"\x00" * 64
    sha = add_video(store, data, ext="webm", mime="video/webm")
    assert library.run(ctx)["queued"] == 1
    row = store.rows("source_images")[0]
    assert row["mime"] == "video/webm" and row["storage_path"] == f"pinterest/{sha[:2]}/{sha}.webm"
    assert analyze.is_animated_source(row)


def test_a_taken_down_video_is_not_imported(ctx, store):
    # Takedowns block re-ingestion of a video the same way as a picture: by the stored file's URL or its hash.
    by_url, by_hash = add_video(store, mp4(tag=b"url")), add_video(store, mp4(tag=b"hash"))
    video_url = store.rows("collected_images", "sha256 = ?", (by_url,))[0]["source_image_url"]
    ctx._takedowns = TakedownIndex([{"source_url": video_url}, {"sha256": by_hash}])
    out = library.run(ctx)
    assert out["skipped_takedown"] == 2 and out.get("queued", 0) == 0
    assert store.existing_sha256([by_url, by_hash]) == set()


def test_a_video_from_a_switched_off_topic_waits_until_it_is_back_on(ctx, store):
    sha = add_video(store, mp4(), topic="movie_gifs")
    store.set_collection_topic("movie_gifs", False)
    assert library.run(ctx) == {"seen": 0}  # filtered out before the download, like a picture (P12)
    store.set_collection_topic("movie_gifs", True)
    assert library.run(ctx)["queued"] == 1 and store.existing_sha256([sha]) == {sha}


def test_a_queued_video_pin_becomes_a_moving_sticker_with_its_source_credit(ctx, store, monkeypatch):
    # Library to create in one run. The video decoder is replaced with the frames of a moving GIF, so this runs
    # without ffmpeg (the next test decodes a real MP4 where ffmpeg is installed, as in CI). What this checks is the
    # row the library stage queues: prescreen, analyze and create all take it, and the sticker keeps the source credit
    # (site, page URL and licence, as for a picture).
    with Image.open(io.BytesIO(gif())) as moving:
        frames = [frame.convert("RGBA") for frame in ImageSequence.Iterator(moving)]
    decoded: list[str] = []

    def video_frames(data, mime, fps=clip.FPS, max_ms=clip.MAX_CLIP_MS):
        decoded.append(mime)
        return [frame.copy() for frame in frames]

    monkeypatch.setattr(clip, "video_frames", video_frames)
    sha = add_video(store, mp4())
    ok, report = run_stages(ctx, "all", offline=True, local=True)
    assert ok and report["library"]["queued"] == 1
    (source,) = store.rows("source_images")
    assert source["sha256"] == sha and source["mime"] == "video/mp4" and source["status"] == "used"
    assert decoded and set(decoded) == {"video/mp4"}  # every stage read it as a video, never as a picture
    assert source["prescreen"]["motion"] is True and source["width"] == frames[0].width
    assert source["analysis"]["frames_analyzed"] >= create.MIN_CLIP_FRAMES_ANALYZED
    stickers = store.rows("stickers")
    assert stickers and all(s["kind"] == "animated" and s["status"] == "published" for s in stickers)
    for sticker in stickers:
        assert sticker["source_id"] == source["id"]
        assert sticker["quality_signals"]["motion_origin"] == "source_clip"
        assert sticker["credit"] == {"site": "pinterest", "url": source["page_url"], "license": "reference_only"}
        require_valid(store.download(STICKERS_BUCKET, sticker["file_path"]), "animated")


def pinterest_mp4(folder) -> bytes:
    """An MP4 shaped like HandNavigate's video pins (9 Dec 2026): portrait H.264 with an AAC sound track, 12 seconds,
    the index (moov) at the end of the file, as ffmpeg writes it by default."""
    import subprocess

    out = folder / "pin.mp4"
    subprocess.run([clip.ffmpeg_exe(), "-nostdin", "-loglevel", "error",
                    "-f", "lavfi", "-i", "testsrc2=duration=12:size=360x640:rate=30",
                    "-f", "lavfi", "-i", "sine=frequency=440:duration=12",
                    "-c:v", "libx264", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", str(out)],
                   check=True, timeout=120)
    return out.read_bytes()


@pytest.mark.skipif(not clip.ffmpeg_available(), reason="ffmpeg not installed")
def test_a_real_pinterest_shaped_mp4_goes_from_the_library_to_a_moving_sticker(ctx, store, tmp_path):
    # The same way as the test above, with ffmpeg decoding a real MP4 in every stage.
    sha = add_video(store, pinterest_mp4(tmp_path))
    ok, report = run_stages(ctx, "all", offline=True, local=True)
    assert ok and report["library"]["queued"] == 1
    (source,) = store.rows("source_images")
    assert source["sha256"] == sha and source["status"] == "used", source.get("last_error")
    assert source["prescreen"]["mime"] == "video/mp4" and source["prescreen"]["motion"] is True
    assert source["prescreen"]["motion_bonus"] == prescreen.MOTION_BONUS
    assert (source["width"], source["height"]) == (288, 512)  # portrait, fitted into the 512 px square
    stickers = store.rows("stickers")
    assert stickers and all(s["kind"] == "animated" and s["status"] == "published" for s in stickers)
    for sticker in stickers:
        assert sticker["quality_signals"]["motion_origin"] == "source_clip"
        require_valid(store.download(STICKERS_BUCKET, sticker["file_path"]), "animated")
