"""Video-player controls drawn over a screen-recorded clip (owner, 24 Dec 2026: a pause button and a progress bar on
the first frames of a Pinterest clip). Pure numpy, no model.

Two things are looked for in every frame, both drawn by a player and never by a camera:
- the button: a white pause sign (two equal upright bars) or play triangle in the exact middle of the picture;
- the progress bar: a perfectly even, thin, light line low in the picture with a round knob on it.
Either must stay in the same place for STEADY frames. Controls fade, so the frames around them are cleared too, down to
the last trace. The clean frames are kept when there are enough; a bar that never leaves is cropped off; a button that
never leaves means the clip cannot be used.
"""
from __future__ import annotations

from collections.abc import Sequence
from dataclasses import dataclass

import numpy as np
from PIL import Image
from scipy import ndimage

SIDE = 512  # frames are measured at this longest side
STEADY = 2  # frames in a row, so one lucky frame is not a player
FADE_FRAMES = 6  # how many frames around the controls are checked for a last trace
TRACE = 4.0  # controls this much brighter than their surroundings (0-255) are still there
MIN_CLEAN = 12  # frames: a shorter clean stretch (1.2 s) is no clip
MIN_KEPT_HEIGHT = 0.8  # cropping a bar off may cost at most a fifth of the picture

LIFT = 45  # the line and the button are this much brighter than what is around them
LINE_LOW = 0.8  # the bar sits in the lowest fifth
LINE_MIN = 0.35  # and is at least this share of the width
LINE_EVEN = 6.0  # brightness spread along it: a player draws one flat colour
BUTTON_REACH = 0.06  # how far from the exact middle the button's centre may be
WHITE = 180


@dataclass(frozen=True)
class Mark:
    """One control: its pixels (rows, columns) at SIDE scale, those next to it, and the box it fills."""
    kind: str  # bar | button
    box: tuple[int, int, int, int]
    on: tuple[np.ndarray, np.ndarray]
    beside: tuple[np.ndarray, np.ndarray]

    def same(self, other: Mark) -> bool:
        return self.kind == other.kind and max(abs(a - b) for a, b in zip(self.box[1::2], other.box[1::2],
                                                                         strict=True)) <= 3

    def trace(self, gray: np.ndarray) -> float:
        return float(np.median(gray[self.on]) - np.median(gray[self.beside]))


def _gray(frame: Image.Image) -> np.ndarray:
    scale = SIDE / max(frame.size)
    size = (max(1, round(frame.width * scale)), max(1, round(frame.height * scale)))
    small = frame.convert("RGB")
    if small.size != size:
        small = small.resize(size, Image.Resampling.BILINEAR)
    return np.asarray(small.convert("L"), dtype=np.float32)


def _runs(row: np.ndarray) -> list[tuple[int, int]]:
    edges = np.flatnonzero(np.diff(np.concatenate([[0], row.astype(np.int8), [0]])))
    return list(zip(edges[::2].tolist(), edges[1::2].tolist(), strict=True))


def _knob(gray: np.ndarray, y: int, x0: int, x1: int) -> bool:
    """A round blob on the line, at least twice as thick as it."""
    reach = 12
    left = max(0, x0 - 2 * reach)
    part = gray[max(0, y - reach):y + reach + 1, left:x1 + 2 * reach]
    middle = min(y, reach)
    solid = part >= np.median(gray[y, x0:x1]) - LIFT / 2
    labels, _ = ndimage.label(solid)
    thick = np.array([np.count_nonzero(labels[:, x] == labels[middle, x]) if labels[middle, x] else 0
                      for x in range(part.shape[1])])
    for a, b in _runs(thick >= 6):
        tall = int(thick[a:b].max())
        if 6 <= tall <= 2 * reach - 4 and 0.5 <= (b - a) / tall <= 1.6:
            return True
    return False


def find_bar(gray: np.ndarray) -> Mark | None:
    h, w = gray.shape
    for y in range(int(h * LINE_LOW), h - 4):
        lifted = gray[y] - np.maximum(gray[y - 4], gray[y + 4]) >= LIFT
        for x0, x1 in _runs(lifted):
            if x1 - x0 < LINE_MIN * w or gray[y, x0 + 2:x1 - 2].std() > LINE_EVEN:
                continue
            if _knob(gray, y, x0, x1):
                xs = np.arange(x0 + 2, x1 - 2)
                return Mark("bar", (x0, y - 10, x1, y + 10), (np.full(xs.size, y), xs),
                            (np.concatenate([np.full(xs.size, y - 4), np.full(xs.size, y + 4)]), np.tile(xs, 2)))
    return None


def _pause(boxes: list[tuple[int, int, int, int]]) -> tuple[int, int, int, int] | None:
    for i, a in enumerate(boxes):
        for b in boxes[i + 1:]:
            left, right = sorted((a, b))
            wide, tall = left[2] - left[0], left[3] - left[1]
            gap = right[0] - left[2]
            if (abs(tall - (right[3] - right[1])) <= 2 and abs(wide - (right[2] - right[0])) <= 2
                    and abs(left[1] - right[1]) <= 2 and 1.8 <= tall / wide <= 6 and 0.4 * wide <= gap <= 2 * wide):
                return left[0], min(left[1], right[1]), right[2], max(left[3], right[3])
    return None


def _triangle(shape: np.ndarray) -> bool:
    """A play sign: straight on the left, its point halfway down on the right."""
    tall, wide = shape.shape
    if not 0.7 <= wide / tall <= 1.2:
        return False
    rows = shape.sum(axis=1)
    y = (np.arange(tall) + 0.5) / tall
    ideal = wide * (1 - np.abs(2 * y - 1))
    left = np.array([np.flatnonzero(r)[0] if r.any() else 0 for r in shape])
    return bool(np.abs(rows - ideal).mean() <= 0.09 * wide and left.max() <= 0.12 * wide)


def find_button(gray: np.ndarray) -> Mark | None:
    h, w = gray.shape
    short = min(h, w)
    half = round(short * 0.16)
    cy, cx = h // 2, w // 2
    top, left = cy - half, cx - half
    part = gray[top:cy + half, left:cx + half]
    labels, count = ndimage.label(part >= WHITE)
    if not 1 <= count <= 40:
        return None
    boxes: list[tuple[int, int, int, int]] = []
    found: tuple[int, int, int, int] | None = None
    for index, (ys, xs) in enumerate(ndimage.find_objects(labels), start=1):
        shape = labels[ys, xs] == index
        tall, wide = shape.shape
        if not 0.03 * short <= tall <= 0.25 * short or 0 in (ys.start, xs.start):
            continue
        box = (xs.start, ys.start, xs.stop, ys.stop)
        if shape.mean() >= 0.8:
            boxes.append(box)
        elif _triangle(shape):
            found = box
    found = _pause(boxes) or found
    if found is None:
        return None
    x0, y0, x1, y1 = found
    if (abs((x0 + x1) / 2 - half) > BUTTON_REACH * short or abs((y0 + y1) / 2 - half) > BUTTON_REACH * short):
        return None
    box = part[y0:y1, x0:x1]
    on = box >= WHITE
    grown = np.zeros(part.shape, bool)
    grown[y0:y1, x0:x1] = on
    ring = ndimage.binary_dilation(grown, iterations=4) & ~ndimage.binary_dilation(grown, iterations=2)
    # The sign is one flat white on a plain disc, so everything right around it is clearly darker.
    if box[on].std() > 25 or np.percentile(part[ring], 90) > np.median(box[on]) - LIFT:
        return None
    ys, xs = np.nonzero(grown)
    rys, rxs = np.nonzero(ring)
    return Mark("button", (left + x0, top + y0, left + x1, top + y1), (ys + top, xs + left), (rys + top, rxs + left))


def find_controls(frames: Sequence[Image.Image]) -> tuple[list[bool], list[Mark]]:
    """Which frames show player controls, and the controls themselves."""
    grays = [_gray(frame) for frame in frames]
    dirty = [False] * len(frames)
    marks: list[Mark] = []
    for find in (find_bar, find_button):
        seen = [find(gray) for gray in grays]
        steady = [i for i in range(len(seen) - STEADY + 1)
                  if (first := seen[i]) is not None
                  and all((later := seen[i + k]) is not None and first.same(later) for k in range(1, STEADY))]
        if not steady:
            continue
        mark = seen[steady[0]]
        assert mark is not None
        marks.append(mark)
        for i in steady:
            for k in range(STEADY):
                dirty[i + k] = True
        for step in (1, -1):  # the fade after and before every stretch
            order = range(len(frames)) if step == 1 else range(len(frames) - 1, -1, -1)
            left = 0
            for i in order:
                if seen[i] is not None and dirty[i]:
                    left = FADE_FRAMES
                elif left and mark.trace(grays[i]) > TRACE:
                    dirty[i], left = True, left - 1
                else:
                    left = 0
    return dirty, marks


def clean_stretch(dirty: Sequence[bool]) -> tuple[int, int]:
    """The longest run of frames without controls."""
    return max(_runs(~np.asarray(dirty, dtype=bool)), key=lambda run: run[1] - run[0], default=(0, 0))


def without_controls(frames: list[Image.Image]) -> list[Image.Image] | None:
    """The clip without its player controls: the same list when it has none, its longest clean stretch, or every frame
    cropped above a progress bar that never leaves. None when none of that gives a usable clip."""
    dirty, marks = find_controls(frames)
    if not marks:
        return frames
    start, end = clean_stretch(dirty)
    if end - start >= MIN_CLEAN:
        return frames[start:end]
    if any(mark.kind == "button" for mark in marks):
        return None
    height = frames[0].height
    cut = int(min(mark.box[1] for mark in marks) * max(frames[0].size) / SIDE)
    return [frame.crop((0, 0, frame.width, cut)) for frame in frames] if cut >= MIN_KEPT_HEIGHT * height else None
