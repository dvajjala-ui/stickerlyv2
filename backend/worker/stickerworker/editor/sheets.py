"""Numbered contact sheets: a batch of stickers or pictures in one JPEG, so one GPT call sees all of them.

Owner, 10 Dec 2026: the day's stickers go to GPT "as a single pic". One giant picture would make every sticker too
small to judge, so a sheet holds at most MAX_PER_SHEET (4 x 4), each tile about the size a chat shows a sticker, on
WhatsApp's light chat background. A moving sticker shows its middle frame and says "moving" under its number.
"""
from __future__ import annotations

import io
from collections.abc import Sequence
from dataclasses import dataclass

from PIL import Image, ImageDraw, ImageFont

from ..config import PACKAGE_DIR
from ..imaging import clip
from ..imaging.decode import VIDEO_MIMES, DecodeError, open_image, sniff_mime

TILE = 240
GAP = 14
LABEL = 36
COLS = 4
MAX_PER_SHEET = 16
BACKGROUND = (236, 229, 221)  # WhatsApp's light chat wallpaper
INK = (17, 27, 33)
FONT = PACKAGE_DIR / "fonts" / "Anton-Regular.ttf"


@dataclass(frozen=True)
class Tile:
    number: int
    image: Image.Image | None  # None: the file could not be read; the tile says "no picture"
    moving: bool = False


def still(data: bytes, mime: str = "") -> tuple[Image.Image, bool]:
    """One frame of a sticker or source file, RGBA, and whether it moves: the middle frame of an animated WebP or GIF,
    a middle frame of a video (needs ffmpeg). Raises DecodeError or clip.ClipError."""
    kind = sniff_mime(data) or mime
    if kind in VIDEO_MIMES:
        frames = clip.clip_frames(data, kind)
        return frames[len(frames) // 2].convert("RGBA"), True
    image = open_image(data)
    frames = getattr(image, "n_frames", 1)
    if frames > 1:
        image.seek(frames // 2)
    return image.convert("RGBA"), frames > 1


def tile_for(number: int, data: bytes | None, mime: str = "") -> Tile:
    if not data:
        return Tile(number, None)
    try:
        image, moving = still(data, mime)
    except (DecodeError, clip.ClipError, OSError, ValueError):
        return Tile(number, None)
    return Tile(number, image, moving)


def _font(size: int) -> ImageFont.ImageFont | ImageFont.FreeTypeFont:
    try:
        return ImageFont.truetype(str(FONT), size)
    except OSError:
        return ImageFont.load_default()


def sheet(tiles: Sequence[Tile], cols: int = COLS) -> bytes:
    """A JPEG of the tiles in order, `cols` to a row, each with its number (and "moving" or "no picture") above it."""
    if not tiles:
        raise ValueError("no tiles")
    cols = max(1, min(cols, len(tiles)))
    rows = (len(tiles) + cols - 1) // cols
    width = cols * TILE + (cols + 1) * GAP
    height = rows * (TILE + LABEL) + (rows + 1) * GAP
    canvas = Image.new("RGB", (width, height), BACKGROUND)
    draw = ImageDraw.Draw(canvas)
    font = _font(26)
    for index, tile in enumerate(tiles):
        x = GAP + (index % cols) * (TILE + GAP)
        y = GAP + (index // cols) * (TILE + LABEL + GAP)
        label = str(tile.number) + ("  moving" if tile.moving else "") + ("  no picture" if tile.image is None else "")
        draw.text((x + 4, y), label, fill=INK, font=font)
        if tile.image is None:
            continue
        picture = tile.image.copy()
        picture.thumbnail((TILE, TILE), Image.Resampling.LANCZOS)
        left = x + (TILE - picture.width) // 2
        top = y + LABEL + (TILE - picture.height) // 2
        canvas.paste(picture, (left, top), picture if picture.mode == "RGBA" else None)
    out = io.BytesIO()
    canvas.save(out, "JPEG", quality=85, optimize=True)
    return out.getvalue()


def batches(items: Sequence[object], size: int = MAX_PER_SHEET) -> list[list[object]]:
    size = max(1, min(size, MAX_PER_SHEET))
    return [list(items[start:start + size]) for start in range(0, len(items), size)]
