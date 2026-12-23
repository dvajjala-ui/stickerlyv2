"""Caption sourcing for the caption/cutout/clip recipes: AI text model, safety judge, fallbacks.

18+ humour lane (owner 2026-12-08: focus on adult comedy, dark comedy, savage, on clothed material): while
publish_policy.adult_lane is on, a source asks the writer for 18+ humour variants when
- its category is adult/dark/relationship, or it came from an 18+ topic/search (adult floor): always;
- it is an everyday humour category (reactions, funny, memes, hinglish, office, movies, old movies) and not a public
  figure: for a publish_policy.adult_caption_share of sources, chosen by a hash of the source so a rerun asks the same.
Never when minors may appear, and real people only get the non-sexual styles (savage, dark). Every adult caption
still passes policy.screen_caption, the craft gate and the safety judge; at most one adult variant is kept.

Implied humour and gaali (owner, 23 Dec 2026): an 18+ request names three of the seven ways films imply a joke
(implied_ways, by a hash of the source) and says whether a line may carry a gaali (policy.gaali_mode, from
publish_policy.gaali_captions). Whatever any writer returns, own_lines rewrites its gaali to the masked or short form
or drops the line, before every other check, so the drawn and the stored caption are the same masked text.

Two-part jokes (owner, 9 Dec 2026): the writer may give a line a setup (top text) when a setup and a payoff both fit
the picture. Caption.text holds both halves ("setup / punchline"), so the hard rules, the judge, history and search
all read the whole joke; the craft gate checks each half and both together.

Layouts (owner, 9 Dec 2026: every captioned sticker had the same layout, the picture with a line under it): the writer
gives its general lines three forms, a reply at the bottom, the situation the picture reacts to as top text, and a
two-part joke. A third of sources each lean to the best line, a top line or a two-part joke (layout_pick, by a hash of
the source, so a rerun leans the same way); the leaning form wins when it is ranked right after the best line (or,
without a ranking, scored at most LAYOUT_SLACK below it) and its ending is not worn where the best line's is fresh.

Ranking (owner, 9 Dec 2026: lines read generic): after the safety judge, the text model orders a picture's lines
against each other (HUMOR, 2025: compare captions for the same picture rather than score each alone) and names weak
ones, which go when a line it did not call weak is left for the same rating. Its order replaces the writer's own fit,
which mostly followed the order it wrote in. One text call for a picture with two lines or more of one rating; when the
ranker is unavailable the fit order stands.

Template examples (owner, 9 Dec 2026: learn from what became stickers): when the analysis names a meme template, the
writer gets 3 to 5 lines of our own published stickers on that template, best first, to learn tone and format from.
They are read once per template per run (TemplateReferences), pass the caption hard rules for this picture, and a
writer line that repeats one of them is dropped.
"""
from __future__ import annotations

import hashlib
import math
import re
from collections import Counter, defaultdict, deque
from collections.abc import Collection, Sequence
from dataclasses import dataclass, replace

from .. import vocab
from ..ai.base import AIError, AIUnavailable, CaptionRequest, Ranking, TrendBrief
from ..ai.prompts import ADULT_PROMPT_LINES, IMPLIED, MAX_EXAMPLES, PROMPT_LINES
from ..analysis import Analysis, Caption, normalize_caption
from ..imaging.text import complex_shaping_available
from ..policy import gaali_mode, involves_minor, own_caption, rate, screen_caption
from ..store.base import Row, StoreError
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
# A word that keeps coming back across recent captions is a crutch: "bhai" was in 10 of the 41 live AI captions of 7 to
# 9 Dec and "boss" in 6. Once CRUTCH_MIN recent captions are known, a word in CRUTCH_SHARE of them goes to the writer as
# overused, to use only where a line cannot do without it. Glue words nearly every line needs never count, nor "jab"
# and "when", which open the situation form's lines by design ("Jab plan cancel ho jaaye").
CRUTCH_MIN = 15
CRUTCH_SHARE = 0.12
CRUTCH_LIMIT = 6
GLUE_WORDS = frozenset({
    "a", "an", "and", "the", "to", "of", "in", "on", "is", "it", "i", "me", "my", "you", "your", "for", "with", "be",
    "ka", "ki", "ke", "ko", "se", "ne", "hai", "hain", "ho", "hu", "hoon", "tha", "thi", "hi", "bhi", "toh", "na",
    "nahi", "mat", "mein", "main", "aur", "ye", "yeh", "wo", "woh", "ab", "kar", "karo", "raha", "rahi", "rahe", "gaya",
    "gayi", "de", "do", "le", "lo", "jab", "when"})
# Craft gate (owner review of live Discover, 2026-12-03): a caption is a 2-6 word reply someone would send, not a
# line about the picture. These deterministic checks drop the shapes the owner flagged even when the writer slips.
MAX_CAPTION_WORDS = 6
TWO_PART_MAX_WORDS = 10  # a two-part joke: each half at most MAX_CAPTION_WORDS, both halves together at most this
WEAK_OPENERS = ("me when", "when you", "when your", "kya hua")  # cliché setup / a question put to the picture
FILLER_LINES = frozenset({"kuch bhi nahi bas dekho", "bas dekho", "so true", "lol", "same", "relatable", "mood"})
# Naming what is in the picture (animals, the image itself) is describing, not replying; no animal stickers either.
PICTURE_WORDS = frozenset({"ullu", "owl", "dog", "doggo", "kutta", "kutte", "billi", "cat", "bandar", "monkey",
                           "puppy", "parrot", "tota", "bakri", "goat", "janwar", "picture", "photo", "pic", "image",
                           "sticker", "meme"})
# What is holy to somebody, and meat jokes that hurt, stay out of our own lines ("Jab baraat mein beef ho" was live
# until 24 Dec 2026). "Hey Bhagwan" is an everyday exclamation and stays. Words already on a collected picture are not
# judged here.
FAITH = "touches_faith"
FAITH_WORDS = frozenset({"beef", "pork", "cow", "gaay", "gaumata", "gomutra", "gaumutra", "gomaans", "allah", "quran",
                         "bible", "jesus", "namaz", "azaan", "mandir", "masjid", "गाय", "गोमांस", "अल्लाह", "नमाज़",
                         "मंदिर", "मस्जिद"})
# An action between asterisks is chat roleplay, not a sticker line: the writer ended a live 18+ caption with one
# ("Yeh baat samajh le, warna... *wink*", 8 Dec; seen in Discover on the S24, 10 Dec). A lone asterisk, as in a
# censored swear, is not an action.
STAGE_DIRECTION = re.compile(r"\*[^*\s][^*]*\*")
# The stars inside a masked word ("chu***a"): one word, not two, and no stage direction.
MASK_STARS = re.compile(r"(?<=[0-9A-Za-z\u0900-\u097f])\*+(?=[0-9A-Za-z\u0900-\u097f])")


def weak_caption(text: str) -> str | None:
    """Why a caption is not a sendable reply ("too_long", "weak_opener", "filler", "describes_picture",
    "stage_direction", FAITH), or None."""
    text = MASK_STARS.sub("", text)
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
    if STAGE_DIRECTION.search(text):
        return "stage_direction"
    if FAITH_WORDS.intersection(words):
        return FAITH
    return None


def craft_problem(caption: Caption) -> str | None:
    """weak_caption for a whole caption: a one-line caption as it is, a two-part joke half by half and both halves
    together (at most TWO_PART_MAX_WORDS)."""
    setup, punchline = caption.parts
    if not setup:
        return weak_caption(punchline)
    if len(tokens(MASK_STARS.sub("", f"{setup} {punchline}"))) > TWO_PART_MAX_WORDS:
        return "too_long"
    return weak_caption(setup) or weak_caption(punchline)


@dataclass(frozen=True)
class CaptionSet:
    captions: tuple[Caption, ...]
    origin: str  # ai | gpt (the GPT editor) | ideas | none
    ranked: bool = False  # the lines were ordered against each other (rank_lines), not by the writer's own fit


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

    def crutch_words(self) -> tuple[str, ...]:
        """Words other than glue in at least CRUTCH_SHARE of the recent captions, in any category, most used first;
        none while fewer than CRUTCH_MIN captions are known."""
        texts = [text for lines in self.recent.values() for _, text in lines]
        if len(texts) < CRUTCH_MIN:
            return ()
        counts = Counter(word for text in texts for word in set(tokens(text)) if word not in GLUE_WORDS)
        need = max(WORN_AFTER, math.ceil(CRUTCH_SHARE * len(texts)))
        return tuple(word for word, n in counts.most_common(CRUTCH_LIMIT) if n >= need)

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


# Before this (9 Dec), all 10 captioned stickers since the writer could choose top text or a two-part joke had one
# line at the bottom, and a probe of the live writer gave 18 of 18 lines that way. Asked for three forms, it gave 8
# bottom, 6 top and 4 two-part, but scored its top lines a point under its best line, so fit alone would never pick one.
LAYOUT_PICKS = ("", "top", "two_part")  # "" = the best line, whatever its form
LAYOUT_SLACK = 1  # how far below the best line a line of the leaning form may score and still be picked


def form_of(caption: Caption) -> str:
    """"two_part" (setup on top, punchline at the bottom), "top" (the situation the picture reacts to) or "bottom" (a
    reply: under the picture, or where the layout has room when the writer did not say)."""
    if caption.is_two_part:
        return "two_part"
    return "top" if caption.place == "top" else "bottom"


def layout_pick(key: str) -> str:
    """The form a source leans to (one of LAYOUT_PICKS, a third of sources each), the same for the same source every
    time; "" without a key."""
    if not key:
        return ""
    digest = int(hashlib.sha256(f"layout|{key}".encode()).hexdigest()[:8], 16)
    return LAYOUT_PICKS[digest % len(LAYOUT_PICKS)]


def _fit(caption: Caption) -> int:
    return NEUTRAL_FIT if caption.fit is None else caption.fit


def choose(captions: Sequence[Caption], prefer: str = "", worn: Collection[str] = (),
           ranked: bool = False) -> tuple[Caption, ...]:
    """Keep the first eligible caption per rating: the ranker's best line when `ranked`, else the writer's best fit.
    With `prefer` (layout_pick), a line of that form takes its place when it is close: at most LAYOUT_SLACK places
    after it in the ranker's order, or without a ranking scored at most LAYOUT_SLACK below it; and never a line that
    ends on a worn phrase over one that ends fresh."""
    picked: dict[str, Caption] = {}
    for caption in captions:
        picked.setdefault(caption.rating, caption)
    for rating, best in list(picked.items()):
        if not prefer or form_of(best) == prefer:
            continue
        best_worn = ending(best.text) in worn
        same = [c for c in captions if c.rating == rating]
        leaning = next((c for place, c in enumerate(same) if form_of(c) == prefer
                        and (place <= LAYOUT_SLACK if ranked else _fit(c) >= _fit(best) - LAYOUT_SLACK)
                        and (best_worn or ending(c.text) not in worn)), None)
        if leaning is not None:
            picked[rating] = leaning
    return tuple(picked[rating] for rating in ("general", "adult") if rating in picked)


def rank_lines(ctx: Context, analysis: Analysis, captions: Sequence[Caption],
               worn: Collection[str] = ()) -> tuple[list[Caption], bool]:
    """A picture's lines in the ranker's order (see the module docstring), worn endings still last within a rating,
    without the lines it called weak when one it did not is left for the same rating. As given, and False, when no
    rating has two lines to compare or the ranker is unavailable."""
    if not captions or max(Counter(c.rating for c in captions).values()) < 2:
        return list(captions), False
    ranker = getattr(ctx.ai, "rank_captions", None)  # None without an AI, and for test doubles that cannot rank
    if ranker is None:
        return list(captions), False
    try:
        ranking: Ranking = ranker(analysis, captions)
    except AIError as error:
        ctx.log(f"captions: ranking unavailable ({error}); the writer's own fit orders the lines")
        return list(captions), False
    if ranking.weak:  # counts and forms only: the run log may be public, and weak lines never publish
        forms = ", ".join(sorted(form_of(captions[i]) for i in ranking.weak))
        ctx.log(f"captions: the ranker called {len(ranking.weak)} of {len(captions)} lines weak ({forms})")
    place = {index: n for n, index in enumerate(ranking.order)}
    strong = {c.rating for i, c in enumerate(captions) if i not in ranking.weak}
    kept = [(i, c) for i, c in enumerate(captions) if i not in ranking.weak or c.rating not in strong]
    kept.sort(key=lambda item: (item[1].rating != "general", ending(item[1].text) in worn,
                                place.get(item[0], len(captions) + item[0])))
    return [c for _, c in kept], True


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


REFERENCE_MIN = 3  # fewer usable lines on a template than this and the writer gets none (it would copy one)
REFERENCE_MAX = MAX_EXAMPLES  # 5
REFERENCE_FETCH = 40  # published rows read per template; the best usable lines among them are kept


def _number(value: object) -> float:
    return float(value) if isinstance(value, (int, float)) and not isinstance(value, bool) else 0.0


def reference_captions(rows: Sequence[Row]) -> tuple[Caption, ...]:
    """Published captions of one template as Caption objects, best first: higher stickers.quality, then higher
    quality_score, then newest (there are no engagement counts yet). Lines the craft gate would refuse today and
    repeats are left out. Only stickers.caption is read, so an admin's edit counts; a stored "setup / punchline" is
    read back as a two-part joke."""
    ranked = sorted(rows, key=lambda r: str(r.get("published_at") or ""), reverse=True)
    ranked.sort(key=lambda r: (-_number(r.get("quality")), -_number(r.get("quality_score"))))
    found: dict[str, Caption] = {}
    for row in ranked:
        caption = normalize_caption({"text": row.get("caption"), "rating": row.get("rating")})
        if caption is not None and craft_problem(caption) is None:
            found.setdefault(caption_key(caption.text), caption)
    return tuple(found.values())


class TemplateReferences:
    """Example lines per meme template, read from the store at most once per template per run, never once per
    picture: the cache is the run's Context.template_lines, so every create.run chunk of a run shares it. A failed
    read counts as no examples for the run."""

    def __init__(self, ctx: Context) -> None:
        self.ctx = ctx
        self.cache = ctx.template_lines

    def lookup(self, template: str) -> tuple[Caption, ...]:
        if not template:
            return ()
        if template not in self.cache:
            try:
                rows = self.ctx.store.template_captions(template, REFERENCE_FETCH)
            except StoreError as error:
                self.ctx.log(f"captions: no template examples this run for {template!r} ({error})")
                rows = []
            self.cache[template] = reference_captions(rows)
        return self.cache[template]


def template_examples(ctx: Context, analysis: Analysis, references: Sequence[Caption],
                      allow_adult: bool) -> tuple[str, ...]:
    """3 to 5 example lines for this picture's writer, best first, or () when fewer qualify. 18+ lines only when this
    picture asks for 18+ lines, and every example must pass this picture's caption hard rules (no adult line near a
    child, no protected names, no politics while blocked), the same as a line the writer would return."""
    fitting = [ref.text for ref in references
               if (ref.rating == "general" or allow_adult)
               and screen_caption(analysis, ref, ctx.protected, ctx.settings.publish).allowed]
    return tuple(fitting[:REFERENCE_MAX]) if len(fitting) >= REFERENCE_MIN else ()


def copies_reference(caption: Caption, copied: set[str]) -> bool:
    """The line repeats a published line on this template: the same words, or the same punchline."""
    return caption_key(caption.text) in copied or caption_key(caption.parts[1]) in copied


PROMPT_KEYS = frozenset(caption_key(line) for line in (*PROMPT_LINES, *ADULT_PROMPT_LINES))


def copies_prompt(caption: Caption) -> bool:
    """The line, or one half of a two-part joke, is one of the caption prompt's own example lines."""
    return any(caption_key(part) in PROMPT_KEYS for part in (caption.text, *caption.parts) if part)


IMPLIED_WAYS = 3  # ways to imply a joke named to the writer for one picture


def implied_ways(key: str, gaali: str) -> tuple[str, ...]:
    """Three of prompts.IMPLIED for this source, the same ones every time; "minced_oath" plays on a short gaali, so
    only where one is allowed."""
    ways = [way for way in IMPLIED if gaali != "off" or way != "minced_oath"]
    ways.sort(key=lambda way: hashlib.sha256(f"implied|{key}|{way}".encode()).hexdigest())
    return tuple(ways[:IMPLIED_WAYS])


def own_lines(ctx: Context, analysis: Analysis, captions: Sequence[Caption], allow_adult: bool) -> list[Caption]:
    """What a writer returned, with every gaali in the allowed form (policy.own_caption); the lines that cannot be
    used are dropped and counted in the log, without their words."""
    mode = gaali_mode(analysis, ctx.settings.publish) if allow_adult else "off"
    kept: list[Caption] = []
    dropped: Counter[str] = Counter()
    for caption in captions:
        ours, problem = own_caption(caption, mode)
        if ours is None:
            dropped[problem] += 1
        else:
            kept.append(ours)
    if dropped:
        ctx.log("captions: dropped " + ", ".join(f"{n} {why}" for why, n in sorted(dropped.items())))
    return kept


def caption_request(ctx: Context, analysis: Analysis, trends: Sequence[TrendBrief],
                    avoid: Sequence[str] = (), *, adult_floor: bool = False, source_key: str = "",
                    worn: Sequence[str] = (), references: Sequence[Caption] = (),
                    crutch: Sequence[str] = ()) -> CaptionRequest:
    """The writer's input for this picture: what get_captions asks its own writer, and what the GPT editor gets
    (editor/mailbox.ask)."""
    allow_adult = adult_wanted(ctx, analysis, source_key=source_key, adult_floor=adult_floor)
    gaali = gaali_mode(analysis, ctx.settings.publish) if allow_adult else "off"
    # A real person gets savage and dark lines only, so no way of implying something either.
    real = analysis.real_person or analysis.public_figure
    implied = implied_ways(source_key, gaali) if allow_adult and not real else ()
    return CaptionRequest(
        analysis, tuple(trends), general=3, adult=ADULT_VARIANTS if allow_adult else 0,
        adult_styles=adult_styles(analysis) if allow_adult else (), avoid=tuple(avoid),
        avoid_endings=tuple(worn), examples=template_examples(ctx, analysis, references, allow_adult),
        avoid_words=tuple(crutch), implied=implied, gaali=gaali)


class CaptionSafetyWaiting(RuntimeError):
    """The safety judge could not read a picture's new lines, so none of them may publish yet. `outage`: it is down for
    everyone (no provider, no budget, rate limited), not only confused by this picture's lines."""

    def __init__(self, reason: str, *, outage: bool) -> None:
        super().__init__(reason)
        self.outage = outage


def judged_safe(ctx: Context, analysis: Analysis, captions: list[Caption]) -> list[Caption]:
    """The lines the safety judge allows, whoever wrote them (the GPT editor, the worker's writer, stored ideas).
    Raises CaptionSafetyWaiting when it gives no verdict: until 23 Dec 2026 such lines went out on the hard rules
    alone, 10 of the 148 captioned stickers live that day."""
    if ctx.ai is None:
        raise CaptionSafetyWaiting("no_ai_provider", outage=True)
    try:
        verdicts = ctx.ai.judge_captions(analysis, captions)
    except AIError as error:
        raise CaptionSafetyWaiting(str(error) or type(error).__name__,
                                   outage=isinstance(error, AIUnavailable)) from error
    if len(verdicts) != len(captions):
        raise CaptionSafetyWaiting("verdict_count_mismatch", outage=False)
    return [caption for caption, ok in zip(captions, verdicts, strict=True) if ok]


def get_captions(ctx: Context, analysis: Analysis, trends: Sequence[TrendBrief],
                 avoid: Sequence[str] = (), *, adult_floor: bool = False, source_key: str = "",
                 worn: Sequence[str] = (), references: Sequence[Caption] = (),
                 crutch: Sequence[str] = (), written: Sequence[Caption] | None = None) -> CaptionSet:
    """`references`: published lines on this picture's meme template (TemplateReferences.lookup), best first.
    `crutch`: words recent captions lean on (CaptionHistory.crutch_words), passed to the writer as overused.
    `written`: lines the GPT editor already wrote for this picture (editor/mailbox.lines); the writer is not asked
    then, and the lines go through every check below like the writer's own.
    Raises CaptionSafetyWaiting when there are lines and the safety judge cannot check them."""
    allow_adult = adult_wanted(ctx, analysis, source_key=source_key, adult_floor=adult_floor)
    captions: list[Caption] | None = None
    origin = "none"
    if written is not None:
        captions, origin = list(written), "gpt"
    elif ctx.ai is not None and ctx.ai.remaining("text") > 0:
        try:
            captions = ctx.ai.write_captions(caption_request(
                ctx, analysis, trends, avoid, adult_floor=adult_floor, source_key=source_key, worn=worn,
                references=references, crutch=crutch))
            origin = "ai"
        except AIError as error:
            ctx.log(f"captions: falling back to caption ideas ({error})")
    if captions is None:
        captions, origin = _ideas(analysis), "ideas" if analysis.caption_ideas else "none"
    captions = own_lines(ctx, analysis, captions, allow_adult)
    blocked = {caption_key(text) for text in avoid}
    copied = {key for ref in references for key in (caption_key(ref.text), caption_key(ref.parts[1]))}
    seen: set[str] = set()
    eligible = []
    has_shaping = complex_shaping_available()
    for caption in sorted(captions, key=lambda c: c.rating != "general"):
        key = caption_key(caption.text)
        rating = rate(analysis, caption, adult_floor=adult_floor)
        if (not tokens(caption.text) or craft_problem(caption) is not None or key in seen
                or (rating == "general" and key in blocked)
                or copies_reference(caption, copied) or copies_prompt(caption)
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
    ranked = False
    if captions:
        captions, ranked = rank_lines(ctx, analysis, judged_safe(ctx, analysis, captions), worn_set)
    return CaptionSet(choose(captions, layout_pick(source_key), worn_set, ranked), origin, ranked)
