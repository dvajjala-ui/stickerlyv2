"""A checkerboard printed into a picture: the pattern that stands for "transparent", saved as real pixels. (pure, no AI)

Search results are full of cut-outs re-saved like that, and one goes out as a sticker with the squares showing
(24 Dec 2026). `find` recognises the pattern, `lift` makes it transparent.

A chessboard, a checked shirt or a tiled floor must never be taken for one, so everything has to fit at once: two flat
greys that are close to each other, taking up most of the picture's edge, in a grid of equal squares that is right to
the pixel over the whole picture. Black on white, coloured squares, shading and perspective all fail.
"""
from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np
from PIL import Image
from scipy import fft, ndimage

MAX_SIDE = 2400  # a larger picture is not searched: shrinking it would blur the squares
RIM = 0.06  # the ring at the picture's edge, as a share of its short side; not below, where subjects are cut off
STEP = (7, 90)  # how far apart the two greys may be, 0-255: 255 and 204 are usual, a chessboard has 150 and more
NEAR = 0.45  # a pixel belongs to a grey within this share of STEP between them (at least MIN_NEAR)
MIN_NEAR, MAX_NEAR = 4.0, 14.0
CHROMA = 14  # the most a grey's channels may differ (JPEG tints it a little)
RIM_SHARE = 0.55  # share of the ring that must be those two greys
BALANCE = 0.3  # and the rarer one's share of them
CELL = (4.0, 0.125)  # smallest square in px, and the largest as a share of the short side
FITS = 0.96  # share of the background's pixels, away from the squares' edges, that have the colour the grid says
MIN_AREA = 0.1  # share of the picture that must be checkerboard
KEPT = (0.03, 0.9)  # what is left must be a subject: not a few specks, and not nearly the whole picture


@dataclass(frozen=True)
class Board:
    mask: np.ndarray  # True where the picture is checkerboard
    cell: float  # px of a square's side


def _greys(ring: np.ndarray) -> tuple[float, float] | None:
    """The two greys of the ring, darker first."""
    levels = ring.mean(axis=1)
    neutral = np.ptp(ring, axis=1) <= CHROMA
    counts = np.bincount(levels[neutral].astype(np.int64), minlength=256).astype(np.float64)
    counts = np.convolve(counts, np.ones(5), "same")
    first = int(counts.argmax())
    away = np.abs(np.arange(256) - first)
    peaks = np.where(counts >= ndimage.maximum_filter1d(counts, 7), counts, 0)
    peaks[(away < STEP[0]) | (away > STEP[1])] = 0
    second = int(peaks.argmax())
    if peaks[second] <= 0:
        return None
    dark, light = sorted((first, second))
    return float(dark), float(light)


def _grid(signs: np.ndarray, short: int) -> tuple[np.ndarray, float] | None:
    """The checkerboard (+1 light, -1 dark, 0 on the squares' edges) that `signs` follows, and its square's side."""
    h, w = signs.shape
    shape = (fft.next_fast_len(2 * h, real=True), fft.next_fast_len(2 * w, real=True))
    spectrum = np.abs(fft.rfft2(signs, shape))
    fy, fx = np.abs(fft.fftfreq(shape[0])), fft.rfftfreq(shape[1])
    lowest, highest = 1 / (2 * max(CELL[0], CELL[1] * short)), 1 / (2 * CELL[0])
    spectrum[(fy < lowest) | (fy > highest), :] = 0
    spectrum[:, (fx < lowest) | (fx > highest)] = 0
    # Squares, not stripes or oblongs: the same period across and down.
    square = np.abs(fy[:, None] - fx[None, :]) <= 0.06 * np.maximum(fy[:, None], fx[None, :]) + 1.5 / max(shape)
    spectrum[~square] = 0
    row, col = np.unravel_index(int(spectrum.argmax()), spectrum.shape)
    if spectrum[row, col] <= 0:
        return None
    ys, xs = np.arange(h), np.arange(w)

    def tone(freq_y: float, freq_x: float) -> complex:
        return complex(np.exp(-2j * math.pi * freq_y * ys) @ signs @ np.exp(-2j * math.pi * freq_x * xs))

    best = (float(fy[row]), float(fx[col]))
    step_y, step_x = 1 / shape[0], 1 / shape[1]
    for _ in range(5):  # the exact period: an error of a hundredth of a pixel adds up over fifty squares
        around = [(best[0] + i * step_y / 2, best[1] + j * step_x / 2) for i in (-1, 0, 1) for j in (-1, 0, 1)]
        best = max(around, key=lambda f: abs(tone(*f)) + abs(tone(-f[0], f[1])))
        step_y, step_x = step_y / 2, step_x / 2
    freq_y, freq_x = best
    both, crossed = np.angle(tone(freq_y, freq_x)), np.angle(tone(-freq_y, freq_x))
    wave_y = np.cos(2 * math.pi * freq_y * ys + (both - crossed) / 2)
    wave_x = np.cos(2 * math.pi * freq_x * xs + (both + crossed) / 2)
    edge_y, edge_x = (math.sin(math.pi * min(0.25, 1.2 * f)) for f in (freq_y, freq_x))  # 1.2 px beside a change
    pattern = np.sign(wave_y)[:, None] * np.sign(wave_x)[None, :]
    pattern[np.abs(wave_y) < edge_y, :] = 0
    pattern[:, np.abs(wave_x) < edge_x] = 0
    if (pattern * signs).sum() < 0:
        pattern = -pattern
    return pattern, 1 / (freq_y + freq_x)


def find(image: Image.Image) -> Board | None:
    """The checkerboard around a picture's subject, or None when there is none."""
    w, h = image.size
    if max(w, h) > MAX_SIDE or min(w, h) < 64:
        return None
    if image.mode == "RGBA" and image.getchannel("A").getextrema()[0] < 250:
        return None  # really transparent
    pixels = np.asarray(image.convert("RGB"), dtype=np.float32)
    band = max(3, round(RIM * min(w, h)))
    ring = np.zeros((h, w), bool)
    ring[:band] = ring[:h * 2 // 3, :band] = ring[:h * 2 // 3, -band:] = True
    greys = _greys(pixels[ring])
    if greys is None:
        return None
    dark, light = greys
    near = min(MAX_NEAR, max(MIN_NEAR, NEAR * (light - dark)))
    level = pixels.mean(axis=2)
    neutral = np.ptp(pixels, axis=2) <= CHROMA
    is_dark, is_light = neutral & (np.abs(level - dark) <= near), neutral & (np.abs(level - light) <= near)
    signs = is_light.astype(np.float32) - is_dark
    on_ring = signs[ring]
    share = float((on_ring != 0).mean())
    if share < RIM_SHARE or min((on_ring > 0).mean(), (on_ring < 0).mean()) < BALANCE * share:
        return None
    grid = _grid(signs, min(w, h))
    if grid is None:
        return None
    pattern, cell = grid
    seen = ring & (signs != 0) & (pattern != 0)
    if not seen.any() or (signs[seen] == pattern[seen]).mean() < FITS:
        return None
    # The pixels with the colour the grid says; on a square's edge anything between the two greys will do.
    between = neutral & (level >= dark - near) & (level <= light + near)
    fits = np.where(pattern == 0, between, (signs == pattern) & (signs != 0))
    # A white shirt fits the light squares only. Checkerboard has both colours within one square of each other.
    for tone in (1, -1):
        solid = ndimage.binary_erosion(fits & (pattern == tone))
        if not solid.any():
            return None
        fits &= ndimage.distance_transform_edt(~solid) <= cell + 1
    labels, count = ndimage.label(fits)
    if not count:
        return None
    # Each piece has both colours too, and is at the picture's edge or closed in by the subject (an arm on a hip).
    sizes, lights = (np.bincount(labels[part], minlength=count + 1) for part in (fits, fits & (pattern == 1)))
    edge = np.zeros(count + 1, bool)
    edge[np.concatenate([labels[0], labels[-1], labels[:, 0], labels[:, -1]])] = True
    share = lights / np.maximum(sizes, 1)
    keep = (edge | (sizes >= 3 * cell * cell)) & (sizes >= cell * cell) & (share > 0.1) & (share < 0.9)
    keep[0] = False
    mask = ndimage.binary_closing(np.pad(keep[labels], 2, mode="edge"))[2:-2, 2:-2]
    return Board(mask, cell) if mask.mean() >= MIN_AREA else None


def lift(image: Image.Image, board: Board) -> Image.Image | None:
    """The picture with its checkerboard transparent, or None when no clear subject is left."""
    kept = ~board.mask
    labels, count = ndimage.label(kept)
    sizes = np.bincount(labels.ravel(), minlength=count + 1)
    kept = (sizes >= max(12.0, (board.cell / 2) ** 2))[labels] & kept  # specks of a noisy square
    kept = ndimage.binary_erosion(kept, border_value=1)  # the line where subject and squares were blended
    if not KEPT[0] <= kept.mean() <= KEPT[1]:
        return None
    rgba = image.convert("RGBA")
    rgba.putalpha(Image.fromarray(np.where(kept, 255, 0).astype(np.uint8)))
    return rgba


def without_checkerboard(image: Image.Image) -> tuple[Image.Image | None, bool]:
    """(picture, had one): the picture as it is when it has no checkerboard, the lifted one when it has, and None when
    the checkerboard cannot be taken off."""
    board = find(image)
    return (image, False) if board is None else (lift(image, board), True)
