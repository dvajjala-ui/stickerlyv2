"""Which sticker recipes to run for an analysed source (pure)."""
from __future__ import annotations

from dataclasses import dataclass

from ..analysis import Analysis
from ..policy import private_child_photo
from . import words

MIN_SCORE = 3  # below this the model says the picture is not a sticker: kept, not published (TODO 3, 9 Dec)
MOTION_MIN_SCORE = 6
# TODO 20 (B): kinds that show one face or character, which read as a sticker when cut out with a white outline
# (Sticker.ly's default look). A couple or a scene has more than one subject, and a text post is its text.
CUTOUT_KINDS = frozenset({"reaction", "cartoon", "animal", "baby"})


@dataclass(frozen=True)
class Plan:
    recipes: tuple[str, ...]
    reason: str = ""  # why no recipe (owner switch), or why a doubtful picture is used as found
    words: str = words.NEEDED  # for a picture without text: words.NEEDED, BARE or STRONG
    words_why: str = ""  # why (words.choose); "" when the question was not asked


def plan_recipes(analysis: Analysis, *, animated_source: bool, cutout_available: bool,
                 motion_enabled: bool = False, clip_enabled: bool = False, template: bool = False,
                 cutout_default: bool = False, finished: bool = False, drawn: bool = False,
                 bare: bool = False, try_caption: bool = False, adult: bool = False) -> Plan:
    """direct for pictures that already carry text (never caption over text); caption for reactions;
    cutout when asked for and installed; clip for GIF/video; motion variants for strong stickers.

    Owner decision 2026-12-09: every collected picture is used for what it is, so nothing is dropped for being
    dull. When the model says `skip`, a still is published as found (`direct`, reason `model_skip`), and a blank
    template is still captioned. Three things leave a source without a recipe: the owner's clip switch (with
    `clip_enabled` off an animated source gets none, `animated_paused`); a still or clip the model scores below
    MIN_SCORE (`low_sticker_score`: "not a sticker", like cardigans and line graphs, 18 of which went out on 9 Dec and
    were taken back, or the satellite videos of dust "blown" over the sea that a "mind blown" search brought in);
    and a plain photo of a private child that would go out unchanged, whether the model said `skip` or `direct`
    (`private_child_photo`, see policy.private_child_photo; five photos of strangers' children from Openverse and
    Pinterest went out as found by 9 Dec and were taken back). Those are kept with their analysis, not published,
    until the owner decides (TODO 3). A blank template with a low score is still captioned, and so is a child picture
    the model asks a caption for, under the caption rules for children (never 18+, dark or relationship lines).
    `motion` (the zoom/pop variants of a still) stays off unless the owner turns it on, and then only for strong
    stickers.

    A private child's clip follows the same rule as the photo (9 Dec 2026): a clip with text of its own is never
    captioned over, so one whose only text is a watermark (a TikTok @handle) would go out unchanged and is kept
    instead (`private_child_photo`). Without text it is a clip as usual, and create publishes it only with our caption
    on it (create._clip).

    `template`: a blank meme template (Imgflip). Without text it is a setup with no joke, so it is only ever
    captioned, never published as found (8 Dec: Woody and Buzz, Batman's slap with empty bubbles went out bare).

    `finished`: a sticker somebody made and submitted in the app. It is theirs, so it goes out as it is or not at all:
    no caption, cut-out or motion variant. The score and private-child rules above still apply.

    `drawn`: a picture our image model made (pipeline/art.py). It always gets our own caption and never goes out with
    words the model wrote (`model_wrote_words`): image models spell Hindi and Hinglish wrong.

    `bare` (settings.recipes.bare_reactions): a still or clip that would get our line goes out without one when its
    face or gesture says it already (words.choose). `try_caption`: this one may still wear a truly strong line.
    `adult`: the source came from an 18+ topic or search. A finished or drawn picture is never asked about.
    """
    choice, why = (words.choose(analysis, template=template, adult=adult)
                   if bare and not finished and not drawn and not analysis.has_text else (words.NEEDED, ""))
    if choice == words.BARE and try_caption:
        choice = words.STRONG
    if drawn:
        if analysis.has_text:
            return Plan((), "model_wrote_words")
        return Plan(("caption",)) if analysis.sticker_score >= MIN_SCORE else Plan((), "low_sticker_score")
    if animated_source:
        if not clip_enabled:
            return Plan((), "animated_paused")
        # A clip is judged on a filmstrip of its frames, and the model reads those well: all four clips it scored 2
        # (9 Dec) were satellite storms, a dirt path and a graffiti time-lapse found by keyword ("blown", "tape").
        if analysis.sticker_score < MIN_SCORE:
            return Plan((), "low_sticker_score")
        if analysis.has_text and private_child_photo(analysis):
            return Plan((), "private_child_photo")
        return Plan(("clip",), words=choice, words_why=why)
    blank_template = template and not analysis.has_text
    low = analysis.sticker_score < MIN_SCORE
    if low and not blank_template:
        return Plan((), "low_sticker_score")
    doubt = "model_skip" if analysis.best_recipe == "skip" else "low_sticker_score" if low else ""
    if blank_template:
        base = "caption"
    elif finished or doubt or analysis.has_text or analysis.best_recipe == "direct":
        base = "direct"
    elif analysis.best_recipe == "cutout" and cutout_available:
        base = "cutout"
    elif cutout_default and cutout_available and analysis.kind in CUTOUT_KINDS:
        # recipes.cutout_default: a single face or character the model would caption on its card is cut out with a
        # white outline instead; create falls back to the captioned card when no clean subject comes out.
        base = "cutout"
    else:
        base = "caption"
    if base == "direct":
        choice, why = words.NEEDED, ""  # used as found anyway
    elif base == "caption" and choice == words.BARE:
        base = "direct"
    if base == "direct" and private_child_photo(analysis):
        return Plan((), "private_child_photo")
    if doubt:
        return Plan((base,), doubt)  # used as found: never captioned over, never a motion variant
    if motion_enabled and not finished and analysis.sticker_score >= MOTION_MIN_SCORE:
        return Plan((base, "motion"), words=choice, words_why=why)
    return Plan((base,), words=choice, words_why=why)
