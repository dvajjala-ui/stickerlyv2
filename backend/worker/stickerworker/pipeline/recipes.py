"""Which sticker recipes to run for an analysed source (pure)."""
from __future__ import annotations

from dataclasses import dataclass

from ..analysis import Analysis

MIN_SCORE = 3  # below this the model doubts the picture is a sticker; it is used as found (2026-12-09)
MOTION_MIN_SCORE = 6


@dataclass(frozen=True)
class Plan:
    recipes: tuple[str, ...]
    reason: str = ""  # why no recipe (owner switch), or why a doubtful picture is used as found


def plan_recipes(analysis: Analysis, *, animated_source: bool, cutout_available: bool,
                 motion_enabled: bool = False, clip_enabled: bool = False, template: bool = False) -> Plan:
    """direct for pictures that already carry text (never caption over text); caption for reactions;
    cutout when asked for and installed; clip for GIF/video; motion variants for strong stickers.

    Owner decision 2026-12-09: every collected picture is used for what it is, so nothing is dropped for being
    dull. When the model says `skip` or scores it below MIN_SCORE, a still is published as found (`direct`; reason
    `model_skip` / `low_sticker_score` records why), and a blank template is still captioned. Only the owner's clip
    switch leaves a source without a recipe: with `clip_enabled` off an animated source gets none (`animated_paused`).
    `motion` (the zoom/pop variants of a still) stays off unless the owner turns it on, and then only for strong
    stickers.

    `template`: a blank meme template (Imgflip). Without text it is a setup with no joke, so it is only ever
    captioned, never published as found (8 Dec: Woody and Buzz, Batman's slap with empty bubbles went out bare).
    """
    if animated_source:
        return Plan(("clip",)) if clip_enabled else Plan((), "animated_paused")
    blank_template = template and not analysis.has_text
    doubt = ("model_skip" if analysis.best_recipe == "skip"
             else "low_sticker_score" if analysis.sticker_score < MIN_SCORE else "")
    if doubt:
        return Plan(("caption",) if blank_template else ("direct",), doubt)
    if blank_template:
        base = "caption"
    elif analysis.has_text or analysis.best_recipe == "direct":
        base = "direct"
    elif analysis.best_recipe == "cutout" and cutout_available:
        base = "cutout"
    else:
        base = "caption"
    if motion_enabled and analysis.sticker_score >= MOTION_MIN_SCORE:
        return Plan((base, "motion"))
    return Plan((base,))
