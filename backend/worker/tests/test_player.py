"""Video-player controls on screen-recorded clips (imaging/player.py) and bars of a whole clip (layout.clip_bars)."""
from __future__ import annotations

import numpy as np
import pytest
from PIL import Image, ImageDraw
from samples import photo

from stickerworker.imaging import clip, layout, player


def scene(count: int = 30, size: tuple[int, int] = (320, 512)) -> list[Image.Image]:
    """A picture whose camera drifts."""
    wide = photo(size[0] + 2 * count, size[1], seed=9)
    return [wide.crop((2 * i, 0, 2 * i + size[0], size[1])) for i in range(count)]


def with_player(frame: Image.Image, alpha: float = 1.0, *, bar: bool = True, button: str = "pause") -> Image.Image:
    w, h = frame.size
    over = frame.copy()
    draw = ImageDraw.Draw(over)
    if button:
        draw.ellipse((w // 2 - 24, h // 2 - 24, w // 2 + 24, h // 2 + 24), fill=(40, 40, 40))
    if button == "pause":
        for x in (w // 2 - 7, w // 2 + 3):
            draw.rectangle((x, h // 2 - 9, x + 4, h // 2 + 9), fill="white")
    elif button == "play":
        draw.polygon([(w // 2 - 9, h // 2 - 11), (w // 2 - 9, h // 2 + 11), (w // 2 + 11, h // 2)], fill="white")
    if bar:
        draw.rectangle((0, h - 40, w, h), fill=(50, 50, 50))
        draw.rectangle((42, h - 9, w - 100, h - 8), fill="white")
        draw.ellipse((36, h - 15, 48, h - 3), fill="white")
    return Image.blend(frame, over, alpha)


@pytest.mark.parametrize("button", ["pause", "play", ""])
def test_controls_that_fade_are_cut_with_their_last_trace(button):
    frames = scene()
    fading = [1.0, 1.0, 1.0, 0.9, 0.5, 0.12]
    shown = [with_player(f, a, button=button) for f, a in zip(frames, fading, strict=False)] + frames[6:]
    dirty, marks = player.find_controls(shown)
    assert {m.kind for m in marks} == ({"bar", "button"} if button else {"bar"})
    assert all(dirty[:6]) and not any(dirty[12:])
    kept = player.without_controls(shown)
    assert kept is not None and len(kept) >= player.MIN_CLEAN and kept[-1] is shown[-1]


def test_a_button_alone_is_found_and_a_lasting_one_holds_the_clip():
    shown = [with_player(f, bar=False) for f in scene()]
    assert [m.kind for m in player.find_controls(shown)[1]] == ["button"]
    assert player.without_controls(shown) is None


def test_a_bar_that_never_leaves_is_cropped_off():
    shown = [with_player(f, button="") for f in scene()]
    kept = player.without_controls(shown)
    assert kept is not None and len(kept) == 30
    assert 0.9 * 512 < kept[0].height < 512 - 15 and not player.find_controls(kept)[1]


def test_ordinary_pictures_have_no_controls():
    frames = scene()
    assert player.without_controls(frames) is frames
    ruled = [f.copy() for f in frames]
    for frame in ruled:  # an even line low in the picture without a knob, and one bright bar in the middle
        draw = ImageDraw.Draw(frame)
        draw.rectangle((30, 490, 290, 491), fill="white")
        draw.rectangle((150, 240, 158, 272), fill="white")
    assert player.without_controls(ruled) is ruled


def test_one_lucky_frame_is_no_player():
    frames = scene()
    frames[10] = with_player(frames[10])
    assert player.without_controls(frames) is frames


def test_clip_frames_reads_on_for_the_frames_it_lost(monkeypatch):
    frames = scene(50)
    video = [with_player(f) for f in frames[:8]] + frames[8:]
    monkeypatch.setattr(clip, "video_frames", lambda data, mime, max_ms: video[:max_ms // 100])
    made = clip.clip_frames(b"", "video/mp4")
    assert len(made) == 30 and not player.find_controls(made)[1]
    # Read for safety before clips were read on: nothing past the first 3 s may be used.
    first = clip.clip_frames(b"", "video/mp4", read_on=False)
    assert 0 < len(first) < 30 and all(any(f is known for known in video[:30]) for f in first)
    monkeypatch.setattr(clip, "video_frames", lambda data, mime, max_ms: [with_player(f) for f in frames])
    with pytest.raises(clip.PlayerControls):
        clip.clip_frames(b"", "video/mp4")


# ------------------------------------------------------------------ bars
def boxed(frame: Image.Image, left: int, top: int, right: int, bottom: int, noise: float = 0.0,
          colour: int = 4) -> Image.Image:
    page = np.full((frame.height + top + bottom, frame.width + left + right, 3), colour, np.float32)
    page += np.random.default_rng(5).normal(0, noise, page.shape[:2])[..., None]
    out = Image.fromarray(np.clip(page, 0, 255).astype(np.uint8))
    out.paste(frame, (left, top))
    return out


@pytest.mark.parametrize("bars", [(0, 40, 0, 40), (45, 0, 45, 0), (30, 25, 35, 20), (0, 0, 0, 50)])
@pytest.mark.parametrize("noise", [0.0, 7.0])
def test_bars_go_in_one_crop_for_the_whole_clip(bars, noise):
    frames = scene(8, (300, 260))
    dark = Image.new("RGB", (300, 260), (3, 3, 3))  # a cut to black, or a fade, is no bar
    clip_ = [boxed(f, *bars, noise=noise) for f in [*frames, dark]]
    trimmed = layout.trim_shared_borders(clip_)
    assert {f.size for f in trimmed} == {(300, 260)}


def test_a_dark_edge_in_some_frames_does_not_leave_a_strip_of_bar():
    frames = scene(6, (300, 260))
    for frame in frames[:3]:  # night at the top of the picture, almost the bar's colour
        ImageDraw.Draw(frame).rectangle((0, 0, 200, 30), fill=(10, 10, 10))
    assert layout.trim_shared_borders([boxed(f, 0, 40, 0, 40) for f in frames])[0].size == (300, 260)


def test_a_film_in_a_phone_recording_loses_both_pairs_of_bars():
    inner = [boxed(f, 0, 30, 0, 30, colour=90) for f in scene(4, (300, 260))]
    assert layout.trim_shared_borders([boxed(f, 40, 0, 40, 0) for f in inner])[0].size == (300, 260)


def test_paper_around_a_drawing_is_no_video_bar():
    page = Image.new("RGB", (400, 400), "white")
    ImageDraw.Draw(page).ellipse((120, 120, 280, 280), fill="red")
    assert layout.clip_bars([page], against_picture=True) == (0, 0, 400, 400)
    assert layout.clip_bars([page]) != (0, 0, 400, 400)
