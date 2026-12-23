"""Sticker compositions on the 512x512 canvas: direct, captioned and cut-out."""
from __future__ import annotations

from dataclasses import dataclass

from PIL import Image

from ..analysis import Crop
from .clip import to_canvas
from .layout import (
    CANVAS,
    INNER,
    MARGIN,
    Box,
    blank,
    crop_to,
    is_cutout,
    lift_from_paper,
    map_crop,
    place,
    subject_visual,
    trim_borders,
    trim_shared_alpha,
    trim_shared_borders,
)
from .text import CaptionLayout, draw_caption, ink_box, layout_caption

CAPTION_MAX_HEIGHT = 168
# Each half of a two-part joke: at most two lines and this tall, so the picture keeps about half the canvas even
# when both halves sit outside it. Both halves are set at one font size.
PART_MAX_HEIGHT = 112
PART_MAX_SIZE = 72
GAP = 6
OVERLAY_MAX_OVERLAP = 0.12  # share of the subject a caption (both halves together) may cover before we stack instead
STRADDLE = 0.1  # share of the picture's height a line below it may cover: it sits on the edge, like a sticker's label
FULL = Box(MARGIN, MARGIN, CANVAS - MARGIN, CANVAS - MARGIN)

Box4 = tuple[int, int, int, int]


def _caption_box(layout: CaptionLayout | None, top: int | None) -> Box4 | None:
    return ink_box(layout, top) if layout is not None and top is not None else None


def _boxes(*placed: tuple[CaptionLayout | None, int | None]) -> tuple[Box4, ...]:
    return tuple(box for layout, top in placed if (box := _caption_box(layout, top)) is not None)


@dataclass
class Composed:
    image: Image.Image
    plain: Image.Image | None = None  # same picture without caption (typewriter effect)
    layout: CaptionLayout | None = None
    caption_top: int | None = None
    # above | below | top | bottom | stacked-top | stacked-bottom, and for a two-part joke around | top-bottom |
    # stacked-top-bottom
    position: str | None = None
    # A two-part joke's setup, drawn at the top; `layout` and `caption_top` are then its punchline at the bottom.
    setup_layout: CaptionLayout | None = None
    setup_top: int | None = None
    picture: Image.Image | None = None  # direct: the source as placed, and its canvas pixels per source pixel
    scale: float = 1.0

    @property
    def caption_box(self) -> Box4 | None:
        """Where the caption (a two-part joke's punchline) was inked on the canvas, None without a caption."""
        return _caption_box(self.layout, self.caption_top)

    @property
    def caption_boxes(self) -> tuple[Box4, ...]:
        """Every caption box on the canvas, top first (for the quality gate): a setup, then the line or punchline."""
        return _boxes((self.setup_layout, self.setup_top), (self.layout, self.caption_top))


@dataclass
class ComposedClip:
    frames: list[Image.Image]
    layout: CaptionLayout | None = None
    caption_top: int | None = None
    setup_layout: CaptionLayout | None = None
    setup_top: int | None = None
    picture: Image.Image | None = None  # without a caption: its first frame as placed, and canvas px per source px
    scale: float = 1.0

    @property
    def caption_box(self) -> Box4 | None:
        return _caption_box(self.layout, self.caption_top)

    @property
    def caption_boxes(self) -> tuple[Box4, ...]:
        return _boxes((self.setup_layout, self.setup_top), (self.layout, self.caption_top))


def limit_aspect(image: Image.Image, crop: Crop, max_aspect: float = 1.8) -> tuple[Image.Image, Crop]:
    """Trim an extreme panorama/portrait around the subject; returns the crop re-expressed in it."""
    w, h = image.size
    if max(w, h) / max(1, min(w, h)) <= max_aspect:
        return image, crop
    cx, cy = (crop.x + crop.w / 2) * w, (crop.y + crop.h / 2) * h
    if w > h:
        new_w = h * max_aspect
        x0 = min(max(0.0, cx - new_w / 2), w - new_w)
        box = (x0, 0.0, x0 + new_w, float(h))
    else:
        new_h = w * max_aspect
        y0 = min(max(0.0, cy - new_h / 2), h - new_h)
        box = (0.0, y0, float(w), y0 + new_h)
    bw, bh = box[2] - box[0], box[3] - box[1]
    moved = Crop.parse({"x": (crop.x * w - box[0]) / bw, "y": (crop.y * h - box[1]) / bh,
                        "w": crop.w * w / bw, "h": crop.h * h / bh})
    return image.crop(tuple(round(v) for v in box)), moved


FRAME_PAD = 0.03  # background kept around the subject when a picture is framed
FRAME_ZOOM = 1.6  # a framed picture is at most this many times the subject's size, so the subject fills most of it
FRAME_UPSCALE = 1.25  # framing never enlarges a small source more than this: a soft close-up is no better


def framed(image: Image.Image, crop: Crop, area_h: int) -> Image.Image:
    """Trim background so the picture suits the space it gets beside its caption (INNER x `area_h`). Only background
    goes: the subject box (the analysis crop) always stays whole, so a full-picture crop changes nothing."""
    w, h = image.size
    aspect = INNER / area_h
    x0, y0 = max(0.0, crop.x - FRAME_PAD) * w, max(0.0, crop.y - FRAME_PAD) * h
    x1, y1 = min(1.0, crop.x + crop.w + FRAME_PAD) * w, min(1.0, crop.y + crop.h + FRAME_PAD) * h
    # The largest window of this shape that is not more than FRAME_ZOOM times the subject, then widened to hold it.
    height = min(h, w / aspect, max(y1 - y0, (x1 - x0) / aspect) * FRAME_ZOOM)
    height = max(height, min(h, area_h / FRAME_UPSCALE))
    width, height = min(w, max(x1 - x0, height * aspect)), max(y1 - y0, height)
    left = min(max(0.0, (x0 + x1 - width) / 2), w - width)
    top = min(max(0.0, (y0 + y1 - height) / 2), h - height)
    box = (int(left), int(top), min(w, round(left + width)), min(h, round(top + height)))
    return image if box == (0, 0, w, h) else image.crop(box)


TEXT_SAFE_CROP = 0.9  # a crop on a picture with text must keep 90% of each side, or none is used


def direct(image: Image.Image, crop: Crop, has_text: bool = False, *, lift: bool = False) -> Composed:
    """Existing meme as found: crop to subject+text, fit on the transparent canvas, no overlay.

    A model crop can clip words, so pictures with text only take near-full crops; flat
    borders (letterbox bars, white meme frames) are trimmed instead. `lift` (settings.recipes.cutout_default) takes a
    drawing on plain white off its paper and gives it the white outline (layout.lift_from_paper).
    """
    if has_text and (crop.w < TEXT_SAFE_CROP or crop.h < TEXT_SAFE_CROP):
        crop = Crop()
    source = image if crop.is_full else crop_to(image, crop, pad=0.02)
    if not is_cutout(source):
        source = trim_borders(source)
    visual = subject_visual((lift_from_paper(source) if lift else None) or source, INNER, INNER)
    canvas = blank()
    place(canvas, visual, FULL)
    return Composed(canvas, picture=source, scale=max(visual.size) / max(source.size))


def _centered(visual: Image.Image, area: Box) -> Box:
    x = area.x0 + (area.width - visual.width) // 2
    y = area.y0 + (area.height - visual.height) // 2
    return Box(x, y, x + visual.width, y + visual.height)


def captioned(image: Image.Image, crop: Crop, text: str, where: str = "") -> Composed | None:
    """Caption a picture. `where` is the writer's choice: "top" for a setup line (a meme's top text, the picture
    being the reaction), "bottom" for the reaction or punchline, "" to let the layout choose.

    The line goes over the asked-for band (the band covering less of the subject when nothing was asked) when that
    covers at most OVERLAY_MAX_OVERLAP of the subject. Otherwise it sits above or below the picture, which is framed
    to the space left (`framed`): a tall photo used to shrink to a fifth of the canvas there. A line below may cover
    the picture's lower edge by up to STRADDLE of its height, which leaves the picture larger still."""
    layout = layout_caption(text, INNER, CAPTION_MAX_HEIGHT)
    if layout is None:
        return None
    canvas = blank()
    area_h = INNER - layout.height - GAP
    source, subject_crop = limit_aspect(image, crop)
    visual = subject_visual(source, INNER, INNER)
    subject = map_crop(subject_crop, _centered(visual, FULL))
    bands = {"top": Box(MARGIN, MARGIN, CANVAS - MARGIN, MARGIN + layout.height),
             "bottom": Box(MARGIN, CANVAS - MARGIN - layout.height, CANVAS - MARGIN, CANVAS - MARGIN)}
    overlap = {name: band.intersection(subject) / max(1, subject.area) for name, band in bands.items()}
    position = where if where in bands else "top" if overlap["top"] < overlap["bottom"] else "bottom"
    if visual.height > area_h and overlap[position] <= OVERLAY_MAX_OVERLAP:
        place(canvas, visual, FULL)
        plain = canvas.copy()
        draw_caption(canvas, layout, bands[position].y0)
        return Composed(canvas, plain, layout, bands[position].y0, position)
    if position == "bottom" and not is_cutout(image):
        area_h = min(INNER, int((INNER - layout.height) / (1 - STRADDLE)))
    visual = subject_visual(framed(image, crop, area_h), INNER, area_h)
    gap = min(GAP, INNER - visual.height - layout.height)  # negative when the line sits on the picture's lower edge
    y0 = MARGIN + (INNER - visual.height - gap - layout.height) // 2
    top, picture_top = (y0, y0 + layout.height + gap) if position == "top" else (y0 + visual.height + gap, y0)
    place(canvas, visual, Box(MARGIN, picture_top, CANVAS - MARGIN, picture_top + visual.height))
    plain = canvas.copy()
    draw_caption(canvas, layout, top)
    if visual.width >= 0.95 * INNER:
        return Composed(canvas, plain, layout, top, "above" if position == "top" else "below")
    return Composed(canvas, plain, layout, top, f"stacked-{position}")


def _part_layouts(setup: str, punchline: str) -> tuple[CaptionLayout, CaptionLayout] | None:
    """Both halves of a two-part joke, two lines each at most, at one font size (the larger half shrinks to match).
    None when either half cannot fit."""
    def fit(text: str, max_size: int) -> CaptionLayout | None:
        return layout_caption(text, INNER, PART_MAX_HEIGHT, max_lines=2, max_size=max_size)

    top, bottom = fit(setup, PART_MAX_SIZE), fit(punchline, PART_MAX_SIZE)
    if top is None or bottom is None:
        return None
    size = min(top.size, bottom.size)
    if top.size > size:
        top = fit(setup, size) or top
    if bottom.size > size:
        bottom = fit(punchline, size) or bottom
    return top, bottom


def captioned_two_part(image: Image.Image, crop: Crop, setup: str, punchline: str) -> Composed | None:
    """A two-part joke on a picture: the setup at the top, the punchline at the bottom.

    A picture with room keeps its size with one half above it and one below ("around"). Otherwise both halves go
    over the picture's top and bottom bands when together they cover at most OVERLAY_MAX_OVERLAP of the subject (the
    analysis crop, the same face-aware rule as one line), else the picture shrinks between them and neither half
    covers it ("stacked-top-bottom")."""
    layouts = _part_layouts(setup, punchline)
    if layouts is None:
        return None
    top_layout, bottom_layout = layouts
    text_h = top_layout.height + bottom_layout.height + 2 * GAP
    source, subject_crop = limit_aspect(image, crop)
    visual = subject_visual(source, INNER, INNER)
    canvas = blank()
    if visual.height + text_h <= INNER:
        top = MARGIN + (INNER - visual.height - text_h) // 2
        y0 = top + top_layout.height + GAP
        placed = place(canvas, visual, Box(MARGIN, y0, CANVAS - MARGIN, y0 + visual.height))
        bottom, position = placed.y1 + GAP, "around"
    else:
        subject = map_crop(subject_crop, _centered(visual, FULL))
        top_band = Box(MARGIN, MARGIN, CANVAS - MARGIN, MARGIN + top_layout.height)
        bottom_band = Box(MARGIN, CANVAS - MARGIN - bottom_layout.height, CANVAS - MARGIN, CANVAS - MARGIN)
        covered = (top_band.intersection(subject) + bottom_band.intersection(subject)) / max(1, subject.area)
        if covered <= OVERLAY_MAX_OVERLAP:
            place(canvas, visual, FULL)
            top, bottom, position = top_band.y0, bottom_band.y0, "top-bottom"
        else:
            area_h = INNER - text_h
            visual = subject_visual(framed(image, crop, area_h), INNER, area_h)
            placed = place(canvas, visual, Box(MARGIN, MARGIN + top_layout.height + GAP, CANVAS - MARGIN,
                                               CANVAS - MARGIN - bottom_layout.height - GAP))
            top = max(MARGIN, placed.y0 - GAP - top_layout.height)
            bottom = min(CANVAS - MARGIN - bottom_layout.height, placed.y1 + GAP)
            position = "stacked-top-bottom"
    plain = canvas.copy()
    draw_caption(canvas, top_layout, top)
    draw_caption(canvas, bottom_layout, bottom)
    return Composed(canvas, plain, bottom_layout, bottom, position, top_layout, top)


def cutout(subject: Image.Image, text: str | None, where: str = "") -> Composed | None:
    """Cut-out subject with a white 8 px outline (via subject_visual), caption underneath when given, or above it
    when the writer marked the line a setup (`where` "top")."""
    canvas = blank()
    if not text:
        place(canvas, subject_visual(subject, INNER, INNER), FULL)
        return Composed(canvas)
    layout = layout_caption(text, INNER, CAPTION_MAX_HEIGHT)
    if layout is None:
        return None
    area_h = INNER - layout.height - GAP
    if where == "top":
        place(canvas, subject_visual(subject, INNER, area_h),
              Box(MARGIN, MARGIN + layout.height + GAP, CANVAS - MARGIN, CANVAS - MARGIN))
        plain = canvas.copy()
        draw_caption(canvas, layout, MARGIN)
        return Composed(canvas, plain, layout, MARGIN, "stacked-top")
    placed = place(canvas, subject_visual(subject, INNER, area_h), Box(MARGIN, MARGIN, CANVAS - MARGIN,
                                                                        MARGIN + area_h))
    top = min(CANVAS - MARGIN - layout.height, placed.y1 + GAP)
    plain = canvas.copy()
    draw_caption(canvas, layout, top)
    return Composed(canvas, plain, layout, top, "stacked-bottom")


def cutout_two_part(subject: Image.Image, setup: str, punchline: str) -> Composed | None:
    """Cut-out subject between a two-part joke's setup (above) and punchline (below); neither half covers it."""
    layouts = _part_layouts(setup, punchline)
    if layouts is None:
        return None
    top_layout, bottom_layout = layouts
    canvas = blank()
    area = Box(MARGIN, MARGIN + top_layout.height + GAP, CANVAS - MARGIN, CANVAS - MARGIN - bottom_layout.height - GAP)
    placed = place(canvas, subject_visual(subject, INNER, area.height), area)
    top = max(MARGIN, placed.y0 - GAP - top_layout.height)
    bottom = min(CANVAS - MARGIN - bottom_layout.height, placed.y1 + GAP)
    plain = canvas.copy()
    draw_caption(canvas, top_layout, top)
    draw_caption(canvas, bottom_layout, bottom)
    return Composed(canvas, plain, bottom_layout, bottom, "stacked-top-bottom", top_layout, top)


def clip_composed(frames: list[Image.Image], text: str | None, setup: str = "",
                  where: str = "") -> ComposedClip | None:
    """Animated clip on the canvas; with a caption, the clip shrinks and the caption sits below it, or above it when
    the writer placed the line on top (`where`, the situation the clip reacts to), and a two-part joke's `setup` sits
    above it."""
    frames = trim_shared_borders(frames) if not is_cutout(frames[0]) else trim_shared_alpha(frames)
    if not text:
        canvases, box = to_canvas(frames)
        return ComposedClip(canvases, picture=frames[0], scale=(box[2] - box[0]) / frames[0].width)
    if setup:
        layouts = _part_layouts(setup, text)
        if layouts is None:
            return None
        setup_layout, layout = layouts
        canvases, box = to_canvas(frames, box_h=INNER - setup_layout.height - layout.height - 2 * GAP,
                                  top=MARGIN + setup_layout.height + GAP)
        setup_top: int | None = max(MARGIN, box[1] - GAP - setup_layout.height)
    else:
        single = layout_caption(text, INNER, CAPTION_MAX_HEIGHT)
        if single is None:
            return None
        if where == "top":
            canvases, box = to_canvas(frames, box_h=INNER - single.height - GAP, top=MARGIN + single.height + GAP)
            above = max(MARGIN, box[1] - GAP - single.height)
            for canvas in canvases:
                draw_caption(canvas, single, above)
            return ComposedClip(canvases, single, above)
        setup_layout, layout, setup_top = None, single, None
        canvases, box = to_canvas(frames, box_h=INNER - layout.height - GAP)
    top = min(CANVAS - MARGIN - layout.height, box[3] + GAP)
    for canvas in canvases:
        if setup_layout is not None and setup_top is not None:
            draw_caption(canvas, setup_layout, setup_top)
        draw_caption(canvas, layout, top)
    return ComposedClip(canvases, layout, top, setup_layout, setup_top)


def clip_with_caption(frames: list[Image.Image], text: str | None) -> list[Image.Image] | None:
    made = clip_composed(frames, text)
    return made.frames if made is not None else None
