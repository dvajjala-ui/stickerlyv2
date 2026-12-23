"""A site's own stamp in a plain bar under or over a picture ("gif-finder.com" on a white strip).

Only that is cut away: the bar is one flat colour, nothing in it touches the picture, and every word in it is the
address of a site that hosts other people's pictures (SITES). A creator's name, @handle or signature, any other word,
and every mark on the picture itself stay where they are (docs/research/watermark-handling.md).
"""
from __future__ import annotations

import re
from collections.abc import Callable

import numpy as np
from PIL import Image

from .layout import BAR_COLOUR

SITES = ("gif-finder.com", "giffinder.com", "gifs.com", "gifer.com", "gifbin.com", "makeagif.com", "gfycat.com",
         "giphy.com", "tenor.com", "imgflip.com", "memegenerator.net", "makeameme.org", "quickmeme.com",
         "memecenter.com", "memedroid.com", "ifunny.co", "ifunny.mobi", "9gag.com", "funnyjunk.com")
_STAMP = re.compile(r"(?:https?://)?(?:www\.)?(?:" + "|".join(re.escape(site) for site in SITES) + r")(?![\w.@-])/?",
                    re.IGNORECASE)
_AROUND = re.compile(r"\b(?:made|created|generated|with|on|at|via|from)\b", re.IGNORECASE)
MAX_BAR = 0.2  # of the picture's height
FLAT = 5.0  # spread (0-255) of a line that is only bar

Read = Callable[[Image.Image], str | None]


def only_a_site(text: str | None) -> bool:
    """Is this nothing but the address of one of SITES?"""
    if not text or not _STAMP.search(text) or "@" in text:
        return False
    return not re.search(r"\w", _AROUND.sub(" ", _STAMP.sub(" ", text)))


def _bar(lines: np.ndarray) -> int:
    """Lines (n, length, 3) from the edge inwards: how many belong to a flat bar with something printed inside it, 0
    when there is no such bar. The print has plain lines on both sides."""
    limit = int(len(lines) * MAX_BAR)
    colour = np.median(lines[0], axis=0)
    flat = (lines[:limit].std(axis=1).max(axis=1) <= FLAT) & \
        (np.abs(lines[:limit].mean(axis=1) - colour).max(axis=1) <= BAR_COLOUR)
    if limit < 8 or not flat[0] or flat.all():
        return 0
    start = int(np.argmin(flat))
    mostly = (np.abs(lines[:limit] - colour).max(axis=2) <= 2 * BAR_COLOUR).mean(axis=1) >= 0.5
    inner = start
    while inner < limit and mostly[inner]:
        inner += 1
    plain = np.flatnonzero(flat[start:inner])
    return start + int(plain[-1]) + 1 if plain.size else 0


def stamped_bars(frames: list[Image.Image], read: Read) -> tuple[int, int]:
    """(top, bottom) lines to cut from a picture or from every frame of a clip: bars holding only a site's stamp."""
    first = np.asarray(frames[0].convert("RGB"), dtype=np.float32)
    height = len(first)
    cut = [0, 0]
    for side, lines in enumerate((first, first[::-1])):
        bar = _bar(lines)
        if not bar:
            continue
        box = (0, 0, frames[0].width, bar) if side == 0 else (0, height - bar, frames[0].width, height)
        strip = np.asarray(frames[0].convert("RGB").crop(box), dtype=np.int16)
        if any(np.abs(np.asarray(frame.convert("RGB").crop(box), dtype=np.int16) - strip).mean() > 6
               for frame in frames[1:]):
            continue  # it moves: a picture, not a stamp
        if only_a_site(read(frames[0].crop(box))):
            cut[side] = bar
    return cut[0], cut[1]
