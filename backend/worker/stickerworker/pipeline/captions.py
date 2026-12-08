"""Caption sourcing for the caption/cutout/clip recipes: AI text model, safety judge, fallbacks.

18+ humour lane (owner 2026-12-08: focus on adult comedy, dark comedy, savage, on clothed material): while
publish_policy.adult_lane is on, a source asks the writer for 18+ humour variants when
- its category is adult/dark/relationship, or it came from an 18+ topic/search (adult floor): always;
- it is an everyday humour category (reactions, funny, memes, hinglish, office, movies, old movies) and not a public
  figure: for a publish_policy.adult_caption_share of sources, chosen by a hash of the source so a rerun asks the same.
Never when minors may appear, and real people only get the non-sexual styles (savage, dark). Every adult caption
still passes policy.screen_caption, the craft gate and the safety judge; at most one adult variant is kept.
"""
from __future__ import annotations

import hashlib
from collections import Counter, defaultdict, deque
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
# Everyday humour categories that also get an 18+ humour variant for a share of sources (adult_caption_share).
# Not festivals (religious occasions), songs, trending (news can be tragic) or baby (never adult).
ADULT_SHARE_CATEGORIES = frozenset({"reactions", "funny", "memes", "hinglish", "office", "movies", "old_movies"})
ADULT_VARIANTS = 2  # adult lines asked of the writer, so one usually survives the craft gate and the judge
# Full 18+ humour lane for drawn/cartoon art (not real people): double meaning, spicy, flirty, savage, dark.
SEXUAL_OK_STYLES = vocab.ADULT_STYLES
AVOID_LIMIT = 20
# A two-word ending that already closes this many recent captions is worn ("…, full on!" closed three in one evening,
# 2026-12-08): the writer is asked to avoid it and lines ending with it are only used when nothing else is left.
WORN_AFTER = 2
WORN_LIMIT = 8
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

    def worn_endings(self) -> tuple[str, ...]:
        """Two-word endings shared by at least WORN_AFTER recent captions, in any category, most used first."""
        counts: Counter[str] = Counter()
        for lines in self.recent.values():
            for _, text in lines:
                tail = ending(text)
                if tail:
                    counts[tail] += 1
        return tuple(tail for tail, n in counts.most_common(WORN_LIMIT) if n >= WORN_AFTER)

    def avoid_for(self, category: str, source_id: str) -> tuple[str, ...]:
        lines: dict[str, str] = {}
        for previous_id, text in self.recent.get(category, ()):
            if previous_id != source_id:
                lines.setdefault(caption_key(text), text)
            if len(lines) == AVOID_LIMIT:
                break
        return tuple(lines.values())


def ending(text: str) -> str:
    """The last two words of a caption ("Space ka drama, full on!" -> "full on"); "" for shorter lines."""
    words = tokens(text)
    return " ".join(words[-2:]) if len(words) >= 3 else ""


LOOSE_FIT = 4  # the writer's own fit score at or below which a line would suit almost any picture
NEUTRAL_FIT = 5  # how a line without a score (caption ideas, older providers) sorts among scored ones


def drop_loose_fits(captions: Sequence[Caption]) -> list[Caption]:
    """Lines the writer itself scored as fitting any picture go, but only when a line that needs this picture is there
    for the same rating: a picture never loses its only caption this way (owner, 9 Dec: no rejection rounds)."""
    strong = {c.rating for c in captions if c.fit is not None and c.fit > LOOSE_FIT}
    return [c for c in captions if not (c.rating in strong and c.fit is not None and c.fit <= LOOSE_FIT)]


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


def share_pick(key: str, share: float) -> bool:
    """Deterministic `share` (0..1) of keys: the same source always gets the same answer."""
    if not key or share <= 0:
        return False
    if share >= 1:
        return True
    digest = int(hashlib.sha256(f"adult-share|{key}".encode()).hexdigest()[:8], 16)
    return digest / 0xFFFFFFFF < share


def adult_wanted(ctx: Context, analysis: Analysis, *, source_key: str = "", adult_floor: bool = False) -> bool:
    """Should this source's caption run ask for 18+ humour variants? (see the module docstring)"""
    if not ctx.settings.publish.adult_lane or involves_minor(analysis):
        return False
    if adult_floor or analysis.category in ADULT_CATEGORIES:
        return True
    return (analysis.category in ADULT_SHARE_CATEGORIES and not analysis.public_figure
            and share_pick(source_key, ctx.settings.publish.adult_caption_share))


def get_captions(ctx: Context, analysis: Analysis, trends: Sequence[TrendBrief],
                 avoid: Sequence[str] = (), *, adult_floor: bool = False, source_key: str = "",
                 worn: Sequence[str] = ()) -> CaptionSet:
    allow_adult = adult_wanted(ctx, analysis, source_key=source_key, adult_floor=adult_floor)
    captions: list[Caption] | None = None
    origin = "none"
    if ctx.ai is not None and ctx.ai.remaining("text") > 0:
        try:
            captions = ctx.ai.write_captions(CaptionRequest(
                analysis, tuple(trends), general=3, adult=ADULT_VARIANTS if allow_adult else 0,
                adult_styles=adult_styles(analysis) if allow_adult else (), avoid=tuple(avoid),
                avoid_endings=tuple(worn)))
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
    eligible = drop_loose_fits(eligible)
    # Worn endings go last within each rating, then the lines that need this picture most come first (the sort is
    # stable, so the writer's order holds otherwise).
    worn_set = set(worn)
    captions = sorted(eligible, key=lambda c: (c.rating != "general", ending(c.text) in worn_set,
                                               -(NEUTRAL_FIT if c.fit is None else c.fit)))
    judged = True
    if captions:
        try:
            verdicts = ctx.ai.judge_captions(analysis, captions) if ctx.ai is not None else None
        except AIError as error:
            ctx.log(f"captions: judge unavailable ({error}); captions publish on the hard rules alone")
            verdicts = None
        if verdicts is None or len(verdicts) != len(captions):
            judged = False
        else:
            captions = [c for c, ok in zip(captions, verdicts, strict=True) if ok]
    return CaptionSet(choose(captions), judged, origin)
