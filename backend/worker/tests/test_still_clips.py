"""A GIF or video file that holds a still picture: with the motion filter off it becomes a still sticker."""
from __future__ import annotations

import subprocess

import pytest
from samples import photo

from stickerworker.imaging import clip
from stickerworker.imaging.decode import decode_image
from stickerworker.pipeline.analyze import is_animated_source
from stickerworker.pipeline.intake import intake_folder
from stickerworker.pipeline.runner import run_stages
from stickerworker.settings import parse_settings

needs_ffmpeg = pytest.mark.skipif(not clip.ffmpeg_available(), reason="ffmpeg not installed")


def webm(folder, seconds: str) -> bytes:
    """One picture as VP9, as Telegram's video stickers are: 0.033 is a single frame."""
    photo(360, 360, seed=7).convert("RGB").save(folder / "still.png")
    subprocess.run([clip.ffmpeg_exe(), "-nostdin", "-loglevel", "error", "-loop", "1", "-i", str(folder / "still.png"),
                    "-t", seconds, "-r", "30", "-c:v", "libvpx-vp9", "-pix_fmt", "yuv420p", str(folder / "out.webm")],
                   check=True, timeout=60)
    return (folder / "out.webm").read_bytes()


def frozen_gif(folder, _seconds: str) -> bytes:
    frame = photo(360, 360, seed=7).convert("RGB")
    dot = frame.copy()
    dot.putpixel((0, 0), tuple(255 - c for c in frame.getpixel((0, 0))))  # or Pillow writes a single frame
    frame.save(folder / "out.gif", save_all=True, append_images=[dot], duration=200, loop=0)
    return (folder / "out.gif").read_bytes()


@needs_ffmpeg
def test_a_single_frame_is_read_whatever_the_rate(tmp_path):
    data = webm(tmp_path, "0.033")
    assert len(clip.video_frames(data, "video/webm")) == 1
    assert clip.poster(data, "video/webm").size == (512, 512)
    assert clip.source_motion(data, "video/webm")[1] is False


@pytest.mark.parametrize(("make", "seconds", "name"), [
    pytest.param(webm, "0.033", "a.webm", marks=needs_ffmpeg),
    pytest.param(webm, "1.0", "b.webm", marks=needs_ffmpeg),
    (frozen_gif, "", "c.gif"),
])
def test_it_becomes_a_still_sticker_unless_the_filter_is_on(ctx, store, tmp_path, make, seconds, name):
    inbox = tmp_path / "in"
    inbox.mkdir()
    (inbox / name).write_bytes(make(tmp_path, seconds))
    assert intake_folder(store, inbox)["inserted"] == 1
    run_stages(ctx, "prescreen", offline=True, local=True)
    (row,) = store.rows("source_images")
    assert (row["status"], row["last_error"]) == ("rejected", "no_visible_motion")

    store.update_source(row["id"], {"status": "new", "last_error": None})
    ctx.settings = parse_settings({"screening": {"scan": False}})
    for stage in ("prescreen", "analyze", "create"):
        run_stages(ctx, stage, offline=True, local=True)
    (row,) = store.rows("source_images")
    assert row["status"] == "used", row["last_error"]
    assert not is_animated_source(row)
    stickers = store.rows("stickers")
    assert stickers and {s["kind"] for s in stickers} == {"static"}
    assert decode_image(store.download("stickers", stickers[0]["file_path"])).frames == 1
