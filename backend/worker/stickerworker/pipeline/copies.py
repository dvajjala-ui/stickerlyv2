"""A waiting picture that is a copy of one already read is read last.

Prescreen refuses copies, but only while settings.screening `scan` and `duplicates` are on. The owner switched `scan`
off on 20 Dec 2026, which lets every picture through, and on 25 Dec 9 of the next 46 pictures to be read (a day's
allowance) were copies of pictures already read, most of them a larger version from another search. The switch says
they are read; it does not say they go before new ones. So a copy is moved to the end of the queue, once, with
`prescreen.copy_of`, and is read there when nothing new waits. Nothing is refused here.

The words come from the vision reading where there is one. Two pictures that look alike with other words on them are one
template with two jokes, and keep their places.
"""
from __future__ import annotations

from collections.abc import Collection
from typing import Any

from ..imaging.metrics import hamming
from ..store.base import Row, StoreError
from .context import Context
from .fingerprints import NEAR_DUPLICATE, valid_phash
from .selection import text_overlap
from .twins import REFUSED, WINDOW

# Sent in by a person who waits for it, or drawn by us from a picture that it resembles.
NEVER_LAST = ("creator", "owner", "worker-art")
READ = ("analyzed", "used", "rejected")  # a rejected one is only looked at when what is on it refused it (REFUSED)
LOOKS = 5  # stored rows compared per picture, the closest first
OTHER_WORDS = 0.4  # word overlap below this is another joke, as in prescreen.NEW_CAPTION_OVERLAP


def _reading(row: Row) -> str | None:
    """The words the vision model read; None when it has not read the picture."""
    analysis = row.get("analysis")
    return str(analysis.get("text") or "") if isinstance(analysis, dict) and "text" in analysis else None


def same_words(row: Row, other: Row) -> bool:
    mine, theirs = _reading(row), _reading(other)
    if mine is not None and theirs is not None:
        return text_overlap(mine, theirs) >= OTHER_WORDS
    # tesseract misses small or drawn letters, so its silence on one of the two says nothing.
    a = mine if mine is not None else str(row.get("ocr_text") or "")
    b = theirs if theirs is not None else str(other.get("ocr_text") or "")
    return min(len(a.split()), len(b.split())) < 2 or text_overlap(a, b) >= OTHER_WORDS


class Copies:
    """The fingerprints are read once a run. When they can't be read, every picture keeps its place."""

    def __init__(self, ctx: Context) -> None:
        self.ctx = ctx
        self.known: list[tuple[str, str]] = []
        try:
            self.known = [(label.removeprefix("source:"), phash) for label, phash in ctx.store.fingerprints(WINDOW)
                          if label.startswith("source:") and valid_phash(phash)]
            self.known += [(i, phash) for i, phash in ctx.store.refused_fingerprints(REFUSED, WINDOW)
                           if valid_phash(phash)]
        except StoreError as error:
            ctx.log(f"analyze: copies keep their places this run ({error})")

    def original(self, row: Row, ahead: Collection[str] = ()) -> str | None:
        """The id of the picture this one is a copy of, when that one has been read or is about to be (`ahead`)."""
        phash = row.get("phash")
        if not valid_phash(phash) or str(row.get("collector") or "") in NEVER_LAST:
            return None
        near = sorted((distance, other) for other, known in self.known
                      if other != row["id"] and (distance := hamming(phash, known)) <= NEAR_DUPLICATE)
        for distance, other in near[:LOOKS]:
            try:
                found = self.ctx.store.source(other)
            except StoreError:
                continue
            if found.get("status") not in READ and other not in ahead:
                continue
            # All 45 pairs with one and the same hash on live were one picture, however tesseract read them.
            if distance == 0 or same_words(row, found):
                return other
        return None

    def put_last(self, row: Row, original: str) -> None:
        prescreen: dict[str, Any] = dict(row["prescreen"]) if isinstance(row.get("prescreen"), dict) else {}
        self.ctx.store.update_source(row["id"], {
            "status": "screened", "locked_until": None, "attempts": max(0, int(row.get("attempts", 1)) - 1),
            "prescreen_score": 0.0, "prescreen": {**prescreen, "copy_of": f"source:{original}"}})


def is_marked(row: Row) -> bool:
    prescreen = row.get("prescreen")
    return isinstance(prescreen, dict) and bool(prescreen.get("copy_of"))
