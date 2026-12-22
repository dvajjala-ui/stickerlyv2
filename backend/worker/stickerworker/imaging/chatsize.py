"""A finished sticker as small as a chat shows it, for the sticker judge (ai/sticker_judge.py).

WhatsApp draws a sticker about 140 px wide in a conversation. The judge gets one JPEG: a still on WhatsApp's light and
dark chat backgrounds side by side (a white outline or black caption stroke can vanish on one of them), or three
moments of an animated sticker, start, middle and end, on the dark one.
"""
from __future__ import annotations

import io

from PIL import Image

CHAT_SIDE = 140  # WhatsApp draws a sticker about this many dp wide
TILE = 176  # the sticker's side on the sheet: a little over chat size, so JPEG blocks do not eat the detail
GAP = 8
LIGHT = (239, 234, 226)  # WhatsApp's default light chat background
DARK = (11, 20, 26)  # and the dark one
MOMENTS = 3


def in_chat(canvas_px: float) -> float:
    """A length on the 512 px canvas as it appears in a chat."""
    return canvas_px * CHAT_SIDE / 512


def moments(data: bytes) -> list[Image.Image]:
    """RGBA frames to show: the only frame of a still, or start, middle and end of an animation."""
    image = Image.open(io.BytesIO(data))
    count = getattr(image, "n_frames", 1)
    wanted = [0] if count <= 1 else sorted({0, count // 2, count - 1})
    frames = []
    for index in wanted:
        image.seek(index)
        frames.append(image.convert("RGBA"))
    return frames


def _on(frame: Image.Image, background: tuple[int, int, int]) -> Image.Image:
    small = frame.resize((TILE, TILE), Image.Resampling.LANCZOS)
    tile = Image.new("RGB", (TILE, TILE), background)
    tile.paste(small, (0, 0), small)
    return tile


def chat_sheet(data: bytes) -> bytes:
    """The JPEG the judge sees: two or three chat-size tiles in a row."""
    frames = moments(data)
    tiles = [_on(frames[0], LIGHT), _on(frames[0], DARK)] if len(frames) == 1 else [_on(f, DARK) for f in frames]
    sheet = Image.new("RGB", (len(tiles) * TILE + (len(tiles) + 1) * GAP, TILE + 2 * GAP), (128, 128, 128))
    for index, tile in enumerate(tiles):
        sheet.paste(tile, (GAP + index * (TILE + GAP), GAP))
    buffer = io.BytesIO()
    sheet.save(buffer, format="JPEG", quality=90, optimize=True)
    return buffer.getvalue()
