"""The same picture twice: cropped, resized or re-saved, which the pHash of the whole frame misses.

`Twins` looks for a new source's twin among the sources we have, before any paid reading (pipeline/prescreen.py). The
hashes of the windows on each picture (prescreen.windows, imaging/samepicture.py) name a few candidates; each of those
is downloaded and laid over the new one, and only that comparison decides. A source screened before 24 Dec 2026 has no
window hashes: a crop of it is not recognised, a larger version of it is.

It also knows the pictures that were read and refused for what they show (REFUSED). `fingerprints` leaves those out, so
the same picture saved again used to cost a second reading that ended the same way.

`report` lists the published stickers that are the same picture. It changes nothing.
"""
from __future__ import annotations

import io
from collections.abc import Iterable
from typing import Any

import numpy as np
from PIL import Image

from ..imaging import clip
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, sniff_mime
from ..imaging.quality import visible_box
from ..imaging.samepicture import Match, compare, window_hashes
from ..store.base import SOURCES_BUCKET, STICKERS_BUCKET, Row, StoreError
from .context import Context
from .fingerprints import valid_phash

WINDOW = 5000  # sources looked back at
CLOSE = 14  # of 64 bits, between one picture's hash and a window on the other: worth laying them on each other
CANDIDATES = 6  # looked at per picture, the closest first
LOOKS_PER_RUN = 150  # a look is one download and about a second of work
HEX = 16
# last_error of a source that was read and refused for what is on it. Not for a switch the owner may turn (a category,
# politics) or for a sticker that failed on the way.
REFUSED = ("low_sticker_score", "private_child_photo", "policy:explicit*", "policy:hate_or_slur*",
           "policy:graphic_violence*", "policy:protected_person*", "policy:minor_unsafe*",
           "policy:real_person_sexualised*")
# The same for "Is it a sticker?", which counts only while the owner has it on (settings.sticker_fit).
UNFIT = ("not_a_sticker:model_skip", "not_a_sticker:text_post", "not_a_sticker:too_much_text",
         "not_a_sticker:low_sticker_score")


def joined(hashes: Iterable[str]) -> str:
    """The window hashes as they are kept in prescreen.windows: one string, a third of the size of a list."""
    return "".join(hashes)


def _split(value: str) -> list[int]:
    parts = [value[i:i + HEX] for i in range(0, len(value), HEX)]
    return [int(part, 16) for part in parts if valid_phash(part)]


def poster(data: bytes) -> Image.Image:
    mime = sniff_mime(data) or ""
    return clip.poster(data, mime) if mime in VIDEO_MIMES else decode_image(data).image


class Twins:
    """One per prescreen run: the known pictures are read once, and pictures screened in the run join them."""

    def __init__(self, ctx: Context) -> None:
        self.ctx = ctx
        self.looks = LOOKS_PER_RUN
        self.ids: list[str] = []
        self.refused: set[str] = set()
        self.full: list[int] = []
        self.windows: list[list[int]] = []
        for source_id, phash, windows in ctx.store.window_fingerprints(WINDOW):
            self._add(source_id, phash, windows)
        reasons = (*REFUSED, *UNFIT) if ctx.settings.sticker_fit.enabled else REFUSED
        for source_id, phash in ctx.store.refused_fingerprints(reasons, WINDOW):
            self._add(source_id, phash, "")
            self.refused.add(source_id)

    def _add(self, source_id: str, phash: str | None, windows: str) -> None:
        if valid_phash(phash):
            self.ids.append(source_id)
            self.full.append(int(str(phash), 16))
            self.windows.append(_split(windows) or [self.full[-1]])

    def remember(self, source_id: str, phash: str, windows: str) -> None:
        self._add(source_id, phash, windows)

    def forget(self, source_id: str) -> None:
        self.ids = ["" if known == source_id else known for known in self.ids]

    def candidates(self, hashes: list[str], skip: set[str]) -> list[str]:
        """Known pictures that may be this one, the closest first."""
        if not self.ids:
            return []
        mine = np.array([int(value, 16) for value in hashes], np.uint64)
        width = max(len(row) for row in self.windows)
        theirs = np.array([row + [row[0]] * (width - len(row)) for row in self.windows], np.uint64)
        full = np.array(self.full, np.uint64)
        crop_of_it = np.bitwise_count(theirs ^ mine[0]).min(axis=1)
        larger = np.bitwise_count(full[:, None] ^ mine[None, :]).min(axis=1)
        distance = np.minimum(crop_of_it, larger)
        order = np.argsort(distance, kind="stable")
        found = [self.ids[i] for i in order if distance[i] <= CLOSE]
        return [source_id for source_id in found if source_id and source_id not in skip][:CANDIDATES]

    def look(self, image: Image.Image, source_id: str) -> tuple[Row, Match] | None:
        """This known picture laid on `image`; None when it cannot be read (then nothing is concluded)."""
        if self.looks <= 0:
            return None
        self.looks -= 1
        try:
            row = self.ctx.store.source(source_id)
            other = poster(self.ctx.store.download(SOURCES_BUCKET, row["storage_path"]))
            return row, compare(image, other)
        except (StoreError, DecodeError, clip.ClipError, KeyError, OSError, ValueError) as error:
            self.ctx.log(f"prescreen: could not compare with {source_id} ({type(error).__name__})")
            return None

    def find(self, image: Image.Image, hashes: list[str], skip: set[str]) -> tuple[Row, Match] | None:
        """The known source that is the same picture and how they lie on each other, or None."""
        at_least = self.ctx.settings.screening.same_picture
        if at_least <= 0:
            return None
        for source_id in self.candidates(hashes, skip):
            seen = self.look(image, source_id)
            if seen is not None and seen[1].same(at_least):
                return seen
        return None


# ------------------------------------------------------------------ finished stickers
def finished(data: bytes) -> Image.Image:
    """A finished sticker's first frame without the empty margin and the white border of its card."""
    with Image.open(io.BytesIO(data)) as opened:
        image = opened.convert("RGBA")
    box = visible_box(image)
    if box is None:
        return image
    inset = 10 if min(box[2] - box[0], box[3] - box[1]) > 100 else 0
    return image.crop((box[0] + inset, box[1] + inset, box[2] - inset, box[3] - inset))


def report(ctx: Context, limit: int, at_least: float) -> dict[str, Any]:
    """Groups of published stickers that show the same picture. Reads only."""
    rows = ctx.store.published_stickers(limit)
    pictures: list[tuple[Row, Image.Image]] = []
    unread = 0
    for row in rows:
        try:
            picture = finished(ctx.store.download(STICKERS_BUCKET, row["file_path"]))
        except (StoreError, OSError, ValueError):
            unread += 1
            continue
        picture.thumbnail((360, 360))
        pictures.append((row, picture))
    if not pictures:
        return {"looked_at": 0, "unread": unread, "groups": []}
    hashes = np.array([[int(value, 16) for value in window_hashes(picture)] for _, picture in pictures], np.uint64)
    group = list(range(len(pictures)))

    def root(index: int) -> int:
        while group[index] != index:
            index = group[index]
        return index

    alike: dict[int, float] = {}
    for i in range(len(pictures) - 1):
        rest = hashes[i + 1:]
        distance = np.minimum(np.bitwise_count(rest ^ hashes[i, 0]).min(axis=1),
                              np.bitwise_count(rest[:, :1] ^ hashes[i]).min(axis=1))
        for j in (int(k) + i + 1 for k in np.flatnonzero(distance <= CLOSE)):
            match = compare(pictures[i][1], pictures[j][1])
            if match.same(at_least):
                one, other = sorted((root(i), root(j)))
                group[other] = one
                alike[one] = min(match.alike, alike.get(one, 1.0), alike.pop(other, 1.0) if other != one else 1.0)
    members: dict[int, list[Row]] = {}
    for index, (row, _) in enumerate(pictures):
        members.setdefault(root(index), []).append(row)
    groups = [{"alike": round(alike[index], 2), "stickers": [
        {key: row.get(key) for key in ("id", "source_id", "recipe", "kind", "rating", "caption", "quality",
                                       "published_at")} for row in found]}
        for index, found in members.items() if len(found) > 1]
    groups.sort(key=lambda g: -g["alike"])
    return {"looked_at": len(pictures), "unread": unread, "groups": groups,
            "extra_stickers": sum(len(g["stickers"]) - 1 for g in groups)}
