"""The decoder's limits: a small file must not keep the factory busy for minutes."""
from __future__ import annotations

import io

import pytest
from PIL import Image
from PIL.GifImagePlugin import GifImageFile

from stickerworker.imaging import decode


def gif(sizes: list[tuple[int, int]]) -> bytes:
    """A GIF with one plain frame for each size, joined by hand: Pillow only writes frames that fit the first one."""
    out = b""
    for index, size in enumerate(sizes):
        frame = Image.new("P", size, index % 2)
        frame.putpalette([0, 0, 0, 255, 255, 255] + [0] * 762)
        buffer = io.BytesIO()
        frame.save(buffer, "GIF", duration=50)
        data = buffer.getvalue()
        header = 13 + 3 * (2 << (data[10] & 7))  # screen size and colour table
        out += (data[:header] if not out else b"") + data[header:-1]
    return out + b";"


def test_frames_times_size_is_limited_before_the_frames_are_read(monkeypatch):
    monkeypatch.setattr(decode, "MAX_TOTAL_PIXELS", 100 * 100 * 5)
    assert decode.decode_image(gif([(100, 100)] * 5)).frames == 5  # exactly at the limit
    seeks: list[int] = []
    seek = GifImageFile.seek
    monkeypatch.setattr(GifImageFile, "seek", lambda self, frame: seeks.append(frame) or seek(self, frame))
    with pytest.raises(decode.DecodeError, match="too_many_pixels"):
        decode.decode_image(gif([(100, 100)] * 6))
    assert set(seeks) <= {0}  # counting frames goes back to the first; no later frame is read


def test_a_frame_that_grows_the_picture_counts_at_its_own_size(monkeypatch):
    monkeypatch.setattr(decode, "MAX_TOTAL_PIXELS", 100_000)
    with pytest.raises(decode.DecodeError, match="too_many_pixels"):
        decode.decode_image(gif([(10, 10), (400, 400), (400, 400)]))


def test_a_small_file_with_huge_frames_is_refused():
    data = gif([(3000, 3000)] * 60)
    assert len(data) < 1_000_000
    with pytest.raises(decode.DecodeError, match="too_many_pixels"):
        decode.decode_image(data)


@pytest.mark.parametrize(("size", "frames"), [((512, 512), 300), ((640, 360), 450), ((1280, 720), 120)])
def test_real_clip_sizes_are_within_the_limit(size, frames):
    """Sizes and lengths of ordinary clips and stickers. Only the sum is checked, so this stays quick."""
    assert size[0] * size[1] * frames <= decode.MAX_TOTAL_PIXELS


def test_an_ordinary_animation_and_a_large_still_pass():
    clip = decode.decode_image(gif([(320, 240)] * 40))
    assert (clip.width, clip.height, clip.frames, clip.duration_ms) == (320, 240, 40, 2000)
    still = io.BytesIO()
    Image.new("RGB", (6000, 5000)).save(still, "JPEG")
    assert decode.decode_image(still.getvalue()).frames == 1
