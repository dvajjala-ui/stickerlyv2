"""Somebody's mark on a picture: a web address, an @handle or a stock-photo name.

Owner's rule (AGENTS.md, docs/research/watermark-handling.md): the source credit stays, and a creator's mark is never
taken off or painted over. So a marked picture waits behind clean ones, ranks a little lower in Discover, and gives way
to an unmarked copy of the same picture (pipeline/prescreen.py). The one thing that is cut away is a site's own stamp
that lies wholly in a plain bar (imaging/stamps.py). Everything here needs tesseract; without it no picture is marked.
"""
from __future__ import annotations

from typing import Any

from PIL import Image

from ..analysis import Crop
from ..imaging import ocr
from ..policy import site_mark
from ..store.base import Row

STRIP = 0.14  # marks sit at the top or bottom; read on their own they are enlarged, which the whole picture is not
RANK_LOSS = 4  # of the 30 points of rank.feed_rank


def read_mark(image: Image.Image, text: str | None) -> str:
    """The mark on this picture, or "". `text`: what tesseract read on the whole picture (None when it is missing)."""
    if text is None:
        return ""
    found = site_mark(text)
    height = round(image.height * STRIP)
    if found or height < 8:
        return found
    for top in (image.height - height, 0):
        found = site_mark(ocr.read_text(image.crop((0, top, image.width, top + height))) or "")
        if found:
            return found
    return ""


def mark_of(row: Row) -> str:
    """The mark prescreen found on this source, or ""."""
    prescreen: Any = row.get("prescreen")
    mark = prescreen.get("mark") if isinstance(prescreen, dict) else None
    return mark if isinstance(mark, str) else ""


def crop_of(row: Row, crop: Crop) -> Crop:
    """The model's crop, or the whole picture when it carries a mark: where the mark sits is not stored, so any crop
    could cut it off."""
    return Crop() if mark_of(row) else crop
