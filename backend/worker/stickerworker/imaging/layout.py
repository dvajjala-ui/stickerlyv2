"""Placing a picture on the transparent 512x512 sticker canvas."""
from __future__ import annotations

from dataclasses import dataclass
from functools import lru_cache

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter
from scipy import ndimage

from ..analysis import Crop
from .metrics import erode

CANVAS = 512
MARGIN = 16
INNER = CANVAS - 2 * MARGIN
CARD_BORDER = 6
CARD_RADIUS = 26
OUTLINE = 8


@dataclass(frozen=True)
class Box:
    x0: int
    y0: int
    x1: int
    y1: int

    @property
    def width(self) -> int:
        return self.x1 - self.x0

    @property
    def height(self) -> int:
        return self.y1 - self.y0

    @property
    def area(self) -> int:
        return max(0, self.width) * max(0, self.height)

    def intersection(self, other: Box) -> int:
        w = min(self.x1, other.x1) - max(self.x0, other.x0)
        h = min(self.y1, other.y1) - max(self.y0, other.y0)
        return max(0, w) * max(0, h)


def blank() -> Image.Image:
    return Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))


def is_cutout(image: Image.Image) -> bool:
    """True when the picture already has a meaningful transparent background."""
    alpha = image.convert("RGBA").getchannel("A")
    low, _ = alpha.getextrema()
    if low > 200:
        return False
    histogram = alpha.histogram()
    transparent = sum(histogram[:17])
    return transparent / max(1, image.width * image.height) > 0.03


def crop_to(image: Image.Image, crop: Crop, pad: float = 0.03, max_aspect: float | None = None) -> Image.Image:
    """Crop to a normalised box (with padding); optionally widen/heighten to cap the aspect ratio."""
    w, h = image.size
    x0 = max(0.0, crop.x - pad) * w
    y0 = max(0.0, crop.y - pad) * h
    x1 = min(1.0, crop.x + crop.w + pad) * w
    y1 = min(1.0, crop.y + crop.h + pad) * h
    if max_aspect:
        bw, bh = x1 - x0, y1 - y0
        if bw / max(bh, 1) > max_aspect:  # too wide: add height around the box centre
            grow = min(h, bw / max_aspect) - bh
            y0, y1 = max(0.0, y0 - grow / 2), min(float(h), y1 + grow / 2)
        elif bh / max(bw, 1) > max_aspect:
            grow = min(w, bh / max_aspect) - bw
            x0, x1 = max(0.0, x0 - grow / 2), min(float(w), x1 + grow / 2)
    box = (int(x0), int(y0), max(int(x0) + 1, int(round(x1))), max(int(y0) + 1, int(round(y1))))
    return image.crop(box) if box != (0, 0, w, h) else image


BAR_COLOUR = 12  # a bar row's mean colour may drift this far (0-255, any channel) from the edge it starts at
MIN_KEPT = 0.2  # bars may take up to 80% of a side: a 16:9 clip inside a 9:16 phone video keeps 32% of the height
MIN_KEPT_PX = 120  # less picture than this between the bars is not worth enlarging
SPARSE = 0.6  # a picture's edge differs from the bar along most of its length; a letter or a cartoon's ear does not
SPARSE_PAD = 0.03  # the flat margin given back around letters and drawings, so they do not touch the card's edge

MEASURED_SIDE = 1280

Bars = tuple[int, int, int, int]


NEAR_BLACK = 20  # a bar this dark is video black
BLACK_NOISE = 8.0  # and compression may speckle it this much (a spread over the line, 0-255)


def _bar_lines(lines: np.ndarray, tolerance: float) -> np.ndarray:
    """Which lines (n, length, 3) are one flat colour, the colour of the first. A line holding a letter, a watermark
    or any picture is not flat."""
    gray = lines.mean(axis=2)
    spread, level = gray.std(axis=1), gray.mean(axis=1)
    flat = (spread <= tolerance) | ((level <= NEAR_BLACK) & (spread <= BLACK_NOISE))
    means = lines.mean(axis=1)
    return flat & (np.abs(means - means[0]).max(axis=1) <= BAR_COLOUR)


def _bar(barred: np.ndarray) -> int:
    """How many leading lines are bar."""
    ends = np.flatnonzero(~barred)
    return int(ends[0]) if ends.size else len(barred)


def _differs(lines: np.ndarray, bar: int) -> np.ndarray:
    """Where along its length the first line inside a bar is not the bar's colour."""
    inside = lines[min(bar + 2, len(lines) - 1)]  # past the JPEG fringe
    return np.abs(inside - lines[0].mean(axis=0)).max(axis=1) > 3 * BAR_COLOUR


def _kept_margin(differs: np.ndarray, bar: int, lines: int) -> int:
    """Pixels of a bar to keep: none against a picture, a little against letters or a drawing on that colour."""
    return 0 if differs.mean() >= SPARSE else min(bar, round(lines * SPARSE_PAD))


def _sides(image: Image.Image) -> tuple[np.ndarray, ...]:
    """The picture's lines seen from its left, top, right and bottom edge."""
    pixels = np.asarray(image.convert("RGB"), dtype=np.float32)
    columns = pixels.transpose(1, 0, 2)
    return columns, pixels, columns[::-1], pixels[::-1]


def _inside(cut: list[int], w: int, h: int) -> Bars:
    left, top, right, bottom = cut[0], cut[1], w - cut[2], h - cut[3]
    if right - left < max(MIN_KEPT * w, min(w, MIN_KEPT_PX)) or bottom - top < max(MIN_KEPT * h, min(h, MIN_KEPT_PX)):
        return 0, 0, w, h
    return left, top, right, bottom


def inside_bars(image: Image.Image, tolerance: float = 4.0) -> Bars:
    """(left, top, right, bottom) of the picture inside flat single-colour bars; the whole picture when there are
    none, or when too little would be left. Only flat lines are ever outside the box, so no word is cut."""
    if max(image.size) > MEASURED_SIDE:  # a 40-megapixel photo is measured small, and a line more is kept each side
        small, step = image.copy(), max(image.size) / MEASURED_SIDE
        small.thumbnail((MEASURED_SIDE, MEASURED_SIDE), Image.Resampling.BOX)
        box = inside_bars(small, tolerance)
        if box == (0, 0, *small.size):
            return 0, 0, image.width, image.height
        return (max(0, int((box[0] - 1) * step)), max(0, int((box[1] - 1) * step)),
                min(image.width, round((box[2] + 1) * step)), min(image.height, round((box[3] + 1) * step)))
    cut = []
    for lines in _sides(image):
        bar = _bar(_bar_lines(lines, tolerance))
        cut.append(0 if bar in (0, len(lines)) else bar - _kept_margin(_differs(lines, bar), bar, len(lines)))
    return _inside(cut, *image.size)


def clip_bars(frames: list[Image.Image], tolerance: float = 4.0, *, against_picture: bool = False) -> Bars:
    """inside_bars for a whole clip: one box, holding only lines that are bar in every frame. A dark frame, a fade or
    a cut never changes it, and what lies against a bar is judged over all the frames together. `against_picture`:
    only video bars, not the plain paper around a drawing."""
    w, h = frames[0].size
    barred: list[np.ndarray] = []
    for index, frame in enumerate(frames):
        found = [_bar_lines(lines, tolerance) for lines in _sides(frame)]
        barred = found if index == 0 else [a & b for a, b in zip(barred, found, strict=True)]
    bars = [_bar(lines) for lines in barred]
    bars = [0 if bar == len(lines) else bar for bar, lines in zip(bars, barred, strict=True)]
    if not any(bars):
        return 0, 0, w, h
    against = [np.zeros(1, bool)] * 4
    for frame in frames:
        against = [seen | _differs(lines, bar) for seen, lines, bar in zip(against, _sides(frame), bars, strict=True)]
    margins = [_kept_margin(seen, bar, len(lines)) for bar, seen, lines in zip(bars, against, barred, strict=True)]
    return _inside([0 if against_picture and margin else bar - margin
                    for bar, margin in zip(bars, margins, strict=True)], w, h)


def trim_borders(image: Image.Image) -> Image.Image:
    """Remove flat single-colour bars (letterbox, white meme borders) from the edges."""
    box = inside_bars(image)
    return image if box == (0, 0, *image.size) else image.crop(box)


def trim_shared_borders(frames: list[Image.Image]) -> list[Image.Image]:
    """The bars every frame of a clip has, trimmed the same way in all of them. Twice, for bars of one colour inside
    bars of another (a letterboxed film in a phone recording)."""
    for _ in range(2):
        box = clip_bars(frames)
        if box == (0, 0, *frames[0].size):
            break
        frames = [frame.crop(box) for frame in frames]
    return frames


def trim_shared_alpha(frames: list[Image.Image]) -> list[Image.Image]:
    """A transparent clip without the empty space around everything that moves in it, the same in all frames."""
    boxes = [box for frame in frames if (box := frame.convert("RGBA").getchannel("A").getbbox())]
    if not boxes:
        return frames
    box = (min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes))
    return frames if box == (0, 0, *frames[0].size) else [frame.crop(box) for frame in frames]


def contain_size(width: int, height: int, box_w: int, box_h: int) -> tuple[int, int]:
    scale = min(box_w / width, box_h / height)
    return max(1, round(width * scale)), max(1, round(height * scale))


@lru_cache(maxsize=64)
def _rounded_mask(size: tuple[int, int], radius: int, scale: int = 4) -> Image.Image:
    """Anti-aliased rounded-rectangle mask (cached: clip frames share one size). Do not mutate."""
    big = Image.new("L", (size[0] * scale, size[1] * scale), 0)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, big.width - 1, big.height - 1), radius=radius * scale, fill=255)
    return big.resize(size, Image.Resampling.LANCZOS)


def photo_card(image: Image.Image, box_w: int, box_h: int) -> Image.Image:
    """Rectangular picture with rounded corners and a white border (reads on light and dark chats)."""
    inner_w, inner_h = contain_size(image.width, image.height, box_w - 2 * CARD_BORDER, box_h - 2 * CARD_BORDER)
    photo = image.convert("RGBA").resize((inner_w, inner_h), Image.Resampling.LANCZOS)
    radius = max(6, min(CARD_RADIUS, min(inner_w, inner_h) // 5))
    photo.putalpha(ImageChops.multiply(photo.getchannel("A"), _rounded_mask(photo.size, radius - 2)))
    card = Image.new("RGBA", (inner_w + 2 * CARD_BORDER, inner_h + 2 * CARD_BORDER), (255, 255, 255, 0))
    white = Image.new("RGBA", card.size, (255, 255, 255, 255))
    card.paste(white, (0, 0), _rounded_mask(card.size, radius + CARD_BORDER))
    card.alpha_composite(photo, (CARD_BORDER, CARD_BORDER))
    return card


def outlined(image: Image.Image, width: int = OUTLINE) -> Image.Image:
    """Transparent subject with a white outline of `width` px around its alpha shape."""
    rgba = image.convert("RGBA")
    bbox = rgba.getchannel("A").getbbox()
    if bbox:
        rgba = rgba.crop(bbox)
    pad = width + 2
    padded = Image.new("RGBA", (rgba.width + 2 * pad, rgba.height + 2 * pad), (0, 0, 0, 0))
    padded.alpha_composite(rgba, (pad, pad))
    alpha = padded.getchannel("A").point(lambda v: 255 if v > 40 else 0)
    for _ in range(width):
        alpha = alpha.filter(ImageFilter.MaxFilter(3))
    silhouette = Image.new("RGBA", padded.size, (255, 255, 255, 255))
    silhouette.putalpha(alpha.filter(ImageFilter.GaussianBlur(1)))
    silhouette.alpha_composite(padded)
    return silhouette


def subject_visual(image: Image.Image, box_w: int, box_h: int) -> Image.Image:
    """Card for rectangular pictures, outline for cut-outs; fitted inside box_w x box_h."""
    if is_cutout(image):
        # Scaled first and outlined after, so the outline is OUTLINE px wide whatever the source's size was.
        bbox = image.convert("RGBA").getchannel("A").getbbox()
        subject = image.crop(bbox) if bbox else image
        room = 2 * (OUTLINE + 2)
        size = contain_size(subject.width, subject.height, box_w - room, box_h - room)
        return outlined(subject.convert("RGBA").resize(size, Image.Resampling.LANCZOS))
    return photo_card(image, box_w, box_h)


PAPER = 236  # every channel from here up is white paper
PAPER_EDGE = 60  # the drop from paper to subject expected within EDGE_REACH px of the cut
EDGE_REACH = 3
CLEAN_EDGE = 0.97  # share of the cut that must have that drop, else a pale subject runs into the paper
MIN_LIFTED = 0.12  # less paper than this around it: already a full picture
THIN = 0.007  # strokes up to twice this share of the picture's side are bare lines
MAX_THIN = 0.1  # more of what is kept than this in bare lines: a white shape whose inside was open to the paper


def lift_from_paper(image: Image.Image) -> Image.Image | None:
    """A drawing or ready-made sticker on plain white, without the paper: white connected to the picture's edge
    becomes transparent and everything else stays (words, eyes, a white belly). None when the picture is not on white
    or when the cut could eat into the subject: it touches the picture's edge (a white shirt cut off below is open to
    the paper there), its edge is soft (a pale coat, a shadow), or only lines would be left. No model involved."""
    if max(image.size) > MEASURED_SIDE:  # still well over the 512 px canvas
        image = image.copy()
        image.thumbnail((MEASURED_SIDE, MEASURED_SIDE), Image.Resampling.LANCZOS)
    pixels = np.asarray(image.convert("RGB"), dtype=np.int16)
    darkest = pixels.min(axis=2)
    paper = darkest >= PAPER
    rim = np.concatenate([paper[0], paper[-1], paper[:, 0], paper[:, -1]])
    if not rim.all():
        return None
    labels, _ = ndimage.label(paper)
    touching = np.unique(np.concatenate([labels[0], labels[-1], labels[:, 0], labels[:, -1]]))
    outside = np.isin(labels, touching[touching > 0])
    if not MIN_LIFTED <= outside.mean() <= 0.97:
        return None
    border = ndimage.binary_dilation(outside) & ~outside
    nearby = ndimage.minimum_filter(darkest, size=2 * EDGE_REACH + 1)
    if (nearby[border] <= PAPER - PAPER_EDGE).mean() < CLEAN_EDGE:
        return None
    kept = ~outside
    reach = max(2, round(max(image.size) * THIN))
    bodies = ndimage.maximum_filter(erode(kept, reach), size=2 * reach + 1)
    if (kept & ~bodies).sum() > MAX_THIN * kept.sum():
        return None
    rgba = image.convert("RGBA")
    rgba.putalpha(Image.fromarray(np.where(outside, 0, 255).astype(np.uint8)))
    return rgba


def place(canvas: Image.Image, visual: Image.Image, area: Box) -> Box:
    """Centre `visual` inside `area`; returns where it landed."""
    x = area.x0 + (area.width - visual.width) // 2
    y = area.y0 + (area.height - visual.height) // 2
    canvas.alpha_composite(visual, (x, y))
    return Box(x, y, x + visual.width, y + visual.height)


def map_crop(crop: Crop, placed: Box) -> Box:
    """Where a normalised source region lands on the canvas, given the placed visual."""
    return Box(int(placed.x0 + crop.x * placed.width), int(placed.y0 + crop.y * placed.height),
               int(placed.x0 + (crop.x + crop.w) * placed.width), int(placed.y0 + (crop.y + crop.h) * placed.height))
