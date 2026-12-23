"""Are two pictures the same picture, cropped, resized, re-saved or framed differently? (pure, no AI)

A pHash describes the whole frame, so cutting a fifth off a picture already moves it past the near-duplicate distance:
of random crops of 255 collected pictures, those that kept 75% or more were recognised one time in three, smaller ones
never. On 24 Dec 2026 seven live stickers had to be hidden by hand for that. Two steps instead:

- `window_hashes`: the pHash of the picture and of 27 windows on it. A crop's own hash is close to one of the windows of
  the picture it was cut from, which finds the few pictures worth looking at;
- `compare`: lays one picture over the other at the best size and place and looks at them tile by tile. Only this
  decides. A picture with other words on it, another face or another moment differs in some of the tiles.
"""
from __future__ import annotations

from dataclasses import dataclass

import numpy as np
from PIL import Image
from scipy import fft

from .decode import flatten
from .layout import trim_borders
from .metrics import phash_hex

WINDOW_SCALES = (0.86, 0.72, 0.58)  # of each side, at 3 x 3 places
WINDOW_SIDE = 512  # hashed from a copy this large

COARSE_SIDE, FINE_SIDE = 72, 176  # px of the first picture's long side while the place is searched, then measured
SIZES = tuple(1.05 ** step for step in range(-15, 16))  # how much larger the second may be than the first: 0.48 to 2.08
FINER = (0.96, 0.98, 1.0, 1.02, 1.04)
MIN_OF_SMALLER, MIN_OF_LARGER = 0.7, 0.25  # share of each picture that must lie on the other
GRID = 10
TEXTURE = 7.0  # spread (0-255) from which a tile has something to compare: a white wall is like every other wall
MIN_TILES = 20  # fewer textured tiles than this is too little to be sure
TILE_ALIKE = 0.8


@dataclass(frozen=True)
class Match:
    alike: float  # share of the textured tiles that are the same, 0-1
    tiles: int  # textured tiles compared
    shared: float  # share of the smaller picture that lies on the other
    common: float = 0.0  # share of the larger one

    def same(self, at_least: float) -> bool:
        return self.tiles >= MIN_TILES and self.alike >= at_least


NO_MATCH = Match(0.0, 0, 0.0)


def _plain(image: Image.Image) -> Image.Image:
    """Flat, without bars, and small enough to work on."""
    rgb = flatten(image)
    if max(rgb.size) > 2 * WINDOW_SIDE:
        rgb.thumbnail((2 * WINDOW_SIDE, 2 * WINDOW_SIDE), Image.Resampling.BOX)
    return trim_borders(rgb)


def window_hashes(image: Image.Image) -> list[str]:
    """The pHash of the picture without its bars, then of the windows on it."""
    plain = _plain(image)
    plain.thumbnail((WINDOW_SIDE, WINDOW_SIDE), Image.Resampling.BILINEAR)
    w, h = plain.size
    found = [phash_hex(plain)]
    for scale in WINDOW_SCALES:
        cut_w, cut_h = max(1, round(scale * w)), max(1, round(scale * h))
        found += [phash_hex(plain.crop((x, y, x + cut_w, y + cut_h)))
                  for x in (0, (w - cut_w) // 2, w - cut_w) for y in (0, (h - cut_h) // 2, h - cut_h)]
    return found


def _gray(image: Image.Image, scale: float) -> np.ndarray:
    size = max(8, round(image.width * scale)), max(8, round(image.height * scale))
    return np.asarray(image.convert("L").resize(size, Image.Resampling.BOX), dtype=np.float32)


def _best_place(a: np.ndarray, b: np.ndarray) -> tuple[float, int, int]:
    """(correlation, y, x): where b's top left corner lies on a when the overlap looks most alike."""
    shape = tuple(fft.next_fast_len(p + q, real=True) for p, q in zip(a.shape, b.shape, strict=True))
    a, b = a - a.mean(), b - b.mean()
    of_a = [fft.rfft2(v, shape) for v in (a, a * a, np.ones_like(a))]
    of_b = [np.conj(fft.rfft2(v, shape)) for v in (b, b * b, np.ones_like(b))]

    def over(p: int, q: int) -> np.ndarray:
        return fft.irfft2(of_a[p] * of_b[q], shape)

    n = np.maximum(over(2, 2), 1.0)
    sum_a, sum_b = over(0, 2), over(2, 0)
    spread = np.sqrt(np.maximum(over(1, 2) - sum_a ** 2 / n, 1e-3) * np.maximum(over(2, 1) - sum_b ** 2 / n, 1e-3))
    score = (over(0, 0) - sum_a * sum_b / n) / np.maximum(spread, n)  # n: a flat overlap correlates with nothing
    smaller, larger = sorted((a.size, b.size))
    score[n < max(MIN_OF_SMALLER * smaller, MIN_OF_LARGER * larger)] = -1.0
    y, x = np.unravel_index(int(score.argmax()), score.shape)
    best = float(score[y, x])
    return best, int(y) - (shape[0] if y >= a.shape[0] else 0), int(x) - (shape[1] if x >= a.shape[1] else 0)


def _tiles(a: np.ndarray, b: np.ndarray, y: int, x: int) -> Match:
    top, left = max(0, y), max(0, x)
    bottom, right = min(a.shape[0], y + b.shape[0]), min(a.shape[1], x + b.shape[1])
    on_a, on_b = a[top:bottom, left:right], b[top - y:bottom - y, left - x:right - x]
    if min(on_a.shape) < 2 * GRID:
        return NO_MATCH
    alike = tiles = 0
    for rows in np.array_split(np.arange(on_a.shape[0]), GRID):
        for cols in np.array_split(np.arange(on_a.shape[1]), GRID):
            p, q = on_a[np.ix_(rows, cols)], on_b[np.ix_(rows, cols)]
            spread_p, spread_q = float(p.std()), float(q.std())
            if max(spread_p, spread_q) < TEXTURE:
                continue
            tiles += 1
            joint = float(((p - p.mean()) * (q - q.mean())).mean())
            alike += joint >= TILE_ALIKE * max(spread_p * spread_q, 1.0)
    smaller, larger = sorted((a.size, b.size))
    return Match(alike / tiles if tiles else 0.0, tiles, on_a.size / smaller, on_a.size / larger)


def compare(first: Image.Image, second: Image.Image) -> Match:
    """How much of the two pictures is the same where they lie on each other. Not for mirrored or turned pictures."""
    a, b = _plain(first), _plain(second)
    small, level = _gray(a, COARSE_SIDE / max(a.size)), COARSE_SIDE / max(b.size)
    _, size = max((_best_place(small, _gray(b, level * size))[0], size) for size in SIZES)
    large, level = _gray(a, FINE_SIDE / max(a.size)), FINE_SIDE / max(b.size)
    best, top = NO_MATCH, -1.0
    for finer in FINER:
        other = _gray(b, level * size * finer)
        score, y, x = _best_place(large, other)
        if score > top:
            top, best = score, _tiles(large, other, y, x)
    return best
