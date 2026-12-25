"""GIF / animated WebP (Pillow) and MP4 / WebM (ffmpeg, optional) to sticker frames.

Clips are trimmed to <= 3 s and resampled to 10 fps; the start moves forward past
blank/fade-in frames so the first frame is a complete picture.
"""
from __future__ import annotations

import shutil
import subprocess
import tempfile
from collections.abc import Iterable
from pathlib import Path

import numpy as np
from PIL import Image, ImageSequence

from .decode import EXTENSIONS, VIDEO_MIMES, flatten, open_image
from .layout import CANVAS, INNER, MARGIN, blank, contain_size, is_cutout, photo_card
from .metrics import frame_stats
from .player import without_controls
from .validate import first_frame_complete

MAX_CLIP_MS = 3000
FPS = 10
MAX_DECODED_FRAMES = 400
MOTION_SAMPLE_SIZE = (64, 64)
MOTION_PIXEL_DELTA = 20
MOTION_MIN_PIXELS = 20
# A cheap, deterministic motion probe for prescreen: a handful of evenly-spaced frames, decided before any
# vision budget is spent. Looser than has_visible_motion (which gates at the sticker preview size at create time).
PROBE_FPS = 4
PROBE_MAX_FRAMES = 12


class ClipError(ValueError):
    pass


class PlayerControls(ClipError):
    """A screen recording whose player controls cannot be cut away (imaging/player.py)."""


def ffmpeg_exe() -> str | None:
    """System ffmpeg, else the binary bundled with imageio-ffmpeg (installed in the worker venv / CI)."""
    found = shutil.which("ffmpeg")
    if found:
        return found
    try:
        import imageio_ffmpeg

        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:  # noqa: BLE001 - imageio-ffmpeg missing or without a usable binary
        return None


def ffmpeg_available() -> bool:
    return ffmpeg_exe() is not None


def image_frames(data: bytes) -> list[tuple[Image.Image, int]]:
    image = open_image(data)
    frames: list[tuple[Image.Image, int]] = []
    for index, frame in enumerate(ImageSequence.Iterator(image)):
        if index >= MAX_DECODED_FRAMES:
            break
        frames.append((frame.convert("RGBA"), max(20, int(frame.info.get("duration", 100) or 100))))
    return frames


def resample(frames: list[tuple[Image.Image, int]], fps: int = FPS, max_ms: int = MAX_CLIP_MS) -> list[Image.Image]:
    """Pick the frame on screen at each tick of a fixed-rate timeline."""
    total = sum(d for _, d in frames)
    out: list[Image.Image] = []
    tick = 1000 // fps
    clock, index, frame_end = 0, 0, frames[0][1]
    while clock < min(total, max_ms):
        while clock >= frame_end and index + 1 < len(frames):
            index += 1
            frame_end += frames[index][1]
        out.append(frames[index][0])
        clock += tick
    return out


def video_frames(data: bytes, mime: str, fps: int = FPS, max_ms: int = MAX_CLIP_MS) -> list[Image.Image]:
    """`fps` frames a second. A video shorter than one tick has none at that rate: Telegram files hold a single frame of
    33 ms, and four uploads failed with "no_frames" on 24 and 25 Dec 2026. Its first frame is taken as it is."""
    frames = _decode_video(data, mime, f"fps={fps},", max_ms, max_ms * fps // 1000) or _decode_video(
        data, mime, "", max_ms, 1)
    if not frames:
        raise ClipError("no_frames")
    return frames


def _decode_video(data: bytes, mime: str, rate: str, max_ms: int, count: int) -> list[Image.Image]:
    if mime not in VIDEO_MIMES:
        raise ClipError("not a video")
    ffmpeg = ffmpeg_exe()
    if ffmpeg is None:
        raise ClipError("ffmpeg_unavailable")
    with tempfile.TemporaryDirectory(prefix="stickerworker-") as temp:
        source = Path(temp) / f"input.{EXTENSIONS[mime]}"
        source.write_bytes(data)
        args = [ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-y", "-protocol_whitelist", "file,pipe",
                "-i", str(source), "-t", f"{max_ms / 1000:.2f}", "-an", "-vf",
                f"{rate}scale={CANVAS}:{CANVAS}:force_original_aspect_ratio=decrease",
                "-frames:v", str(count), str(Path(temp) / "%03d.png")]
        try:
            subprocess.run(args, check=True, capture_output=True, timeout=90)
        except (OSError, subprocess.CalledProcessError, subprocess.TimeoutExpired):
            raise ClipError("ffmpeg_failed") from None
        frames = []
        for path in sorted(Path(temp).glob("*.png")):
            with Image.open(path) as frame:
                frames.append(frame.convert("RGBA"))
    return frames


def poster(data: bytes, mime: str) -> Image.Image:
    """First frame of a clip (video via ffmpeg)."""
    if mime in VIDEO_MIMES:
        return video_frames(data, mime, fps=2, max_ms=500)[0]
    image = open_image(data)
    image.seek(0)
    return image.convert("RGBA")


def clip_frames(data: bytes, mime: str, *, read_on: bool = True) -> list[Image.Image]:
    """The clip's frames for a sticker: at most MAX_CLIP_MS, without a video player's controls and without a blank or
    fading start. Raises PlayerControls when the controls never leave the picture. `read_on`: frames that went for the
    controls are made up for from past MAX_CLIP_MS. Off for a clip whose safety reading saw only that much."""
    def decode(max_ms: int) -> list[Image.Image]:
        return (video_frames(data, mime, max_ms=max_ms) if mime in VIDEO_MIMES
                else resample(image_frames(data), max_ms=max_ms))

    raw = decode(MAX_CLIP_MS)
    clean = without_controls(raw)
    if read_on and (clean is None or len(clean) < len(raw)):  # make up for the lost frames from further on in the video
        clean = without_controls(decode(2 * MAX_CLIP_MS))
    if clean is None:
        raise PlayerControls("player_controls")
    return complete_start(clean[:MAX_CLIP_MS * FPS // 1000])


def has_visible_motion(frames: Iterable[Image.Image]) -> bool:
    """Require a visible change at sticker preview size and ignore small codec artifacts."""
    start: np.ndarray | None = None
    for frame in frames:
        thumbnail = flatten(frame, (128, 128, 128)).resize(MOTION_SAMPLE_SIZE, Image.Resampling.BOX)
        pixels = np.asarray(thumbnail, dtype=np.int16)
        if start is None:
            start = pixels
            continue
        delta = np.abs(pixels - start).max(axis=2)
        if np.count_nonzero(delta >= MOTION_PIXEL_DELTA) >= MOTION_MIN_PIXELS:
            return True
    return False


def has_any_motion(frames: Iterable[Image.Image]) -> bool:
    """Deterministic 'does anything change at all' gate for prescreen: any frame differs from the first beyond
    codec noise. Looser than has_visible_motion (any changed pixel passes, not 20+), so an animation with a
    real but tiny beat still reaches create, where the stricter preview-size check decides."""
    start: np.ndarray | None = None
    for frame in frames:
        thumbnail = flatten(frame, (128, 128, 128)).resize(MOTION_SAMPLE_SIZE, Image.Resampling.BOX)
        pixels = np.asarray(thumbnail, dtype=np.int16)
        if start is None:
            start = pixels
            continue
        if int(np.abs(pixels - start).max()) >= MOTION_PIXEL_DELTA:
            return True
    return False


def probe_frames(data: bytes, mime: str) -> list[Image.Image]:
    """A few evenly-spaced frames for the cheap motion probe (frames[0] doubles as the poster)."""
    if mime in VIDEO_MIMES:
        return video_frames(data, mime, fps=PROBE_FPS, max_ms=MAX_CLIP_MS)
    frames = [frame for frame, _ in image_frames(data)]
    if len(frames) <= PROBE_MAX_FRAMES:
        return frames
    step = len(frames) / PROBE_MAX_FRAMES
    return [frames[int(index * step)] for index in range(PROBE_MAX_FRAMES)]


def source_motion(data: bytes, mime: str) -> tuple[Image.Image, bool]:
    """Poster frame and whether the animated source shows any motion (one decode, for prescreen)."""
    frames = probe_frames(data, mime)
    if not frames:
        raise ClipError("no_frames")
    return frames[0], len(frames) >= 2 and has_any_motion(frames)


def source_has_motion(data: bytes, mime: str) -> bool:
    return source_motion(data, mime)[1]


def complete_start(frames: list[Image.Image]) -> list[Image.Image]:
    """Start at the first frame that already shows the full picture (skip fades/blank intros)."""
    stats = [frame_stats(frame) for frame in frames]
    for index in range(len(frames) - 1):
        if first_frame_complete(stats[index:]):
            return frames[index:]
    return frames


def to_canvas(frames: list[Image.Image], box_h: int = INNER,
              top: int = MARGIN) -> tuple[list[Image.Image], tuple[int, int, int, int]]:
    """Fit every frame the same way (card or plain) into the canvas, in a box_h tall band starting at `top`;
    returns frames and the picture box."""
    cut = is_cutout(frames[0])
    out: list[Image.Image] = []
    box = (0, 0, 0, 0)
    for frame in frames:
        if cut:
            visual = frame.resize(contain_size(frame.width, frame.height, INNER, box_h), Image.Resampling.LANCZOS)
        else:
            visual = photo_card(frame, INNER, box_h)
        canvas = blank()
        x = (CANVAS - visual.width) // 2
        y = top + (box_h - visual.height) // 2
        canvas.alpha_composite(visual, (x, y))
        out.append(canvas)
        box = (x, y, x + visual.width, y + visual.height)
    return out, box
