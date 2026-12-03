"""Caption sourcing for the caption/cutout/clip recipes: AI text model, safety judge, fallbacks."""
from __future__ import annotations

from collections import defaultdict, deque
from collections.abc import Sequence
from dataclasses import dataclass, replace

from .. import vocab
from ..ai.base import AIError, CaptionRequest, TrendBrief
from ..analysis import Analysis, Caption
from ..imaging.text import complex_shaping_available
from ..policy import involves_minor, rate, screen_caption
from ..store.base import Row
from ..textutil import caption_key, has_devanagari, tokens
from .context import Context

ADULT_CATEGORIES = frozenset({"adult", "dark", "relationship"})
# Full 18+ humour lane for drawn/cartoon art (not real people): double meaning, spicy, flirty, savage, dark.
SEXUAL_OK_STYLES = vocab.ADULT_STYLES
AVOID_LIMIT = 20
# Craft gate (owner review of live Discover, 2026-12-03): a caption is a 2-6 word reply someone would send, not a
# line about the picture. These deterministic checks drop the shapes the owner flagged even when the writer slips.
MAX_CAPTION_WORDS = 6
WEAK_OPENERS = ("me when", "when you", "when your", "kya hua")  # cliché setup / a question put to the picture
FILLER_LINES = frozenset({"kuch bhi nahi bas dekho", "bas dekho", "so true", "lol", "same", "relatable", "mood"})
# Naming what is in the picture (animals, the image itself) is describing, not replying; no animal stickers either.
PICTURE_WORDS = frozenset({"ullu", "owl", "dog", "doggo", "kutta", "kutte", "billi", "cat", "bandar", "monkey",
                           "puppy", "parrot", "tota", "bakri", "goat", "janwar", "picture", "photo", "pic", "image",
                           "sticker", "meme"})


def weak_caption(text: str) -> str | None:
    """Why a caption is not a sendable reply ("too_long", "weak_opener", "filler", "describes_picture"), or None."""
    words = tokens(text)
    key = " ".join(words)
    if len(words) > MAX_CAPTION_WORDS:
        return "too_long"
    if any(key == opener or key.startswith(opener + " ") for opener in WEAK_OPENERS):
        return "weak_opener"
    if key in FILLER_LINES:
        return "filler"
    if PICTURE_WORDS.intersection(words) or "eye contact" in key:
        return "describes_picture"
    return None


@dataclass(frozen=True)
class CaptionSet:
    captions: tuple[Caption, ...]
    judged: bool
    origin: str  # ai | ideas | none


class CaptionHistory:
    """Recent general captions, separated by category so common replies can work in other contexts."""

    def __init__(self, recent: Sequence[Row] = ()) -> None:
        self.recent: dict[str, deque[tuple[str | None, str]]] = defaultdict(lambda: deque(maxlen=2 * AVOID_LIMIT))
        for row in reversed(recent):
            self.remember(row["category"], row.get("source_id"), row["caption"])

    def remember(self, category: str, source_id: str | None, caption: str) -> None:
        if caption_key(caption):
            self.recent[category].appendleft((source_id, caption))

    def avoid_for(self, category: str, source_id: str) -> tuple[str, ...]:
        lines: dict[str, str] = {}
        for previous_id, text in self.recent.get(category, ()):
            if previous_id != source_id:
                lines.setdefault(caption_key(text), text)
            if len(lines) == AVOID_LIMIT:
                break
        return tuple(lines.values())


def adult_styles(analysis: Analysis) -> tuple[str, ...]:
    return vocab.NON_SEXUAL_ADULT_STYLES if analysis.real_person else SEXUAL_OK_STYLES


def _ideas(analysis: Analysis) -> list[Caption]:
    return [Caption(text, "hi" if has_devanagari(text) else "hinglish", "reaction", "general", analysis.emojis[:1],
                    origin="ideas")
            for text in analysis.caption_ideas]


def choose(captions: Sequence[Caption]) -> tuple[Caption, ...]:
    """Keep the first eligible caption per rating, in the writer's order of fit."""
    picked: dict[str, Caption] = {}
    for caption in captions:
        picked.setdefault(caption.rating, caption)
    return tuple(picked[rating] for rating in ("general", "adult") if rating in picked)


def get_captions(ctx: Context, analysis: Analysis, trends: Sequence[TrendBrief],
                 avoid: Sequence[str] = (), *, adult_floor: bool = False) -> CaptionSet:
    allow_adult = (ctx.settings.publish.adult_lane and not involves_minor(analysis)
                   and analysis.category in ADULT_CATEGORIES)
    captions: list[Caption] | None = None
    origin = "none"
    if ctx.ai is not None and ctx.ai.remaining("text") > 0:
        try:
            captions = ctx.ai.write_captions(CaptionRequest(
                analysis, tuple(trends), general=3, adult=1 if allow_adult else 0,
                adult_styles=adult_styles(analysis) if allow_adult else (), avoid=tuple(avoid)))
            origin = "ai"
        except AIError as error:
            ctx.log(f"captions: falling back to caption ideas ({error})")
    if captions is None:
        captions, origin = _ideas(analysis), "ideas" if analysis.caption_ideas else "none"
    blocked = {caption_key(text) for text in avoid}
    seen: set[str] = set()
    eligible = []
    has_shaping = complex_shaping_available()
    for caption in sorted(captions, key=lambda c: c.rating != "general"):
        key = caption_key(caption.text)
        rating = rate(analysis, caption, adult_floor=adult_floor)
        if (not tokens(caption.text) or weak_caption(caption.text) is not None or key in seen
                or (rating == "general" and key in blocked)
                or (caption.rating == "adult" and not allow_adult)
                or (not has_shaping and has_devanagari(caption.text))
                or not screen_caption(analysis, caption, ctx.protected, ctx.settings.publish).allowed):
            continue
        seen.add(key)
        eligible.append(replace(caption, rating=rating))
    captions = eligible
    judged = True
    if captions:
        try:
            verdicts = ctx.ai.judge_captions(analysis, captions) if ctx.ai is not None else None
        except AIError as error:
            ctx.log(f"captions: judge unavailable ({error}); stickers stay draft")
            verdicts = None
        if verdicts is None or len(verdicts) != len(captions):
            judged = False
        else:
            captions = [c for c, ok in zip(captions, verdicts, strict=True) if ok]
    return CaptionSet(choose(captions), judged, origin)
