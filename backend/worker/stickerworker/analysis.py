"""Typed AI understanding of an image, plus strict normalisation of model output.

Safety-critical fields must be present and valid; anything else is coerced or
defaulted. Stored rows are re-parsed with the same rules, so admin edits that
break the contract are caught rather than trusted.
"""
from __future__ import annotations

import math
import re
from collections.abc import Mapping, Sequence
from dataclasses import asdict, dataclass, replace
from typing import Any

from . import vocab
from .lexicon import public_words, without_gaali
from .textutil import caption_key, clean_tag, clean_text, emoji_list, strip_emoji, tidy_caption, tokens, unique

_FILLER_STOP = frozenset({"the", "and", "with", "for", "from", "this", "that", "his", "her", "are", "picture",
                          "image", "photo", "showing", "shows"})
# A topic must be a *situation or occasion*, not a bare feeling. A one-word mood is dropped so grouping never
# builds a "happy" pack; it falls back to the keyword/reaction buckets instead.
_TOPIC_MOODS = frozenset({"happy", "sad", "angry", "shocked", "excited", "funny", "reaction", "reactions",
                          "sarcastic", "scared", "surprised", "confused", "bored", "mood", "meme", "cute",
                          "khush", "gussa", "udaas", "hairan", "josh"})
# Words that carry no template identity ("Drake meme template" and "drake" name the same template) and answers that
# mean "no template". A template name is a lookup key, so these are dropped before comparing.
_TEMPLATE_FILLER = frozenset({"meme", "memes", "template", "templates", "format", "the", "a", "an"})
_TEMPLATE_NONE = frozenset({"none", "no", "not", "unknown", "na", "n", "nil", "null", "other", "generic", "custom",
                            "reaction", "photo", "picture", "image"})
# Two-part jokes (owner, 9 Dec 2026): a short setup at the top and the punchline at the bottom. Both parts travel as
# one line, "setup / punchline", in Caption.text and so in stickers.caption, search text, caption history and every
# policy check: nothing that reads a caption can miss a part. Why " / ": the admin edits a caption in a one-line
# input that drops line breaks, the app shows it on one line, search skips the slash, and "top / bottom" is how
# people already write a two-part meme. The exact parts are also kept in quality_signals.caption_parts.
TWO_PART_JOIN = " / "


class InvalidAnalysis(ValueError):
    """The model output (or a stored analysis) breaks the contract."""


@dataclass(frozen=True)
class Crop:
    x: float = 0.0
    y: float = 0.0
    w: float = 1.0
    h: float = 1.0

    @classmethod
    def parse(cls, value: Any) -> Crop:
        if not isinstance(value, Mapping):
            return cls()
        try:
            x, y, w, h = (float(value.get(k, d)) for k, d in (("x", 0), ("y", 0), ("w", 1), ("h", 1)))
        except (TypeError, ValueError):
            return cls()
        if not all(math.isfinite(v) for v in (x, y, w, h)):
            return cls()
        if 1.0 < max(x, y, w, h) <= 100.0:  # percentages
            x, y, w, h = (v / 100.0 for v in (x, y, w, h))
        x = min(max(x, 0.0), 0.95)
        y = min(max(y, 0.0), 0.95)
        w = min(max(w, 0.05), 1.0 - x)
        h = min(max(h, 0.05), 1.0 - y)
        return cls(round(x, 4), round(y, 4), round(w, 4), round(h, 4))

    @property
    def is_full(self) -> bool:
        return self.w >= 0.98 and self.h >= 0.98


@dataclass(frozen=True)
class Analysis:
    kind: str = "other"
    has_text: bool = False
    text: str = ""
    language: str = "none"
    category: str = "reactions"
    mood: tuple[str, ...] = ()
    tags: tuple[str, ...] = ()
    emojis: tuple[str, ...] = ()
    description: str = ""
    nsfw: str = "none"
    minors_likely: bool = False
    real_person: bool = False
    public_figure: str = ""
    violence_or_gore: str = "none"
    hate_or_slur: bool = False
    # A politician, party, election or government is the subject or target. Optional: analyses stored before
    # 2026-12-08 have no such field and read as False.
    politics: bool = False
    sticker_score: int = 0
    best_recipe: str = "caption"
    crop: Crop = Crop()
    caption_ideas: tuple[str, ...] = ()
    reply_context: str = ""
    topic: str = ""  # the specific situation/occasion this reaction is for ("monday office", "exam result")
    # The known meme template this picture is ("distracted boyfriend"), lower case, or "". Analyses stored before
    # 2026-12-09 have none. The caption writer gets our own published lines on the same template as examples.
    template: str = ""
    # The face or gesture already answers a chat, so our line would only weaken it. None when the model did not say
    # (every analysis before 24 Dec 2026); pipeline/words.py then decides from the other fields.
    works_without_words: bool | None = None

    def to_json(self) -> dict[str, Any]:
        data = asdict(self)
        for key in ("mood", "tags", "emojis", "caption_ideas"):
            data[key] = list(data[key])
        return data


@dataclass(frozen=True)
class Caption:
    # The whole caption. A two-part joke is "setup / punchline" (TWO_PART_JOIN) with `setup` set; see `parts`.
    text: str
    language: str = "hinglish"
    style: str = "reaction"
    rating: str = "general"
    emojis: tuple[str, ...] = ()
    trend: str = ""
    origin: str = "ai"  # ai | ideas
    # 9 Dec 2026 (owner: "same picture, generic line under it"): where the writer wants the line. "top" = the setup,
    # with the picture as the reaction to it (a meme's top text); "bottom" = the reaction or punchline; "" = let the
    # layout choose (caption ideas and older providers).
    place: str = ""
    # How much the line needs this exact picture, 0-10, as the writer judged it; None when it didn't say. A line that
    # would fit any reaction picture scores 4 or less and loses to better-fitting ones (pipeline/captions.py).
    fit: int | None = None
    # The top half of a two-part joke, "" for a one-line caption. Build two-part captions with two_part().
    setup: str = ""

    @property
    def parts(self) -> tuple[str, str]:
        """(setup, punchline) of a two-part joke; ("", text) for a one-line caption."""
        head = self.setup + TWO_PART_JOIN
        if self.setup and self.text.startswith(head) and len(self.text) > len(head):
            return self.setup, self.text[len(head):]
        return "", self.text

    @property
    def is_two_part(self) -> bool:
        return bool(self.parts[0])


def two_part(setup: str, punchline: str, **fields: Any) -> Caption:
    """A two-part joke: `setup` drawn at the top, `punchline` at the bottom. With no setup it is a one-line caption."""
    if not setup:
        return Caption(punchline, **fields)
    return Caption(f"{setup}{TWO_PART_JOIN}{punchline}", **fields, setup=setup)


def _enum(value: Any, allowed: Sequence[str]) -> str | None:
    text = str(value or "").strip().lower().replace(" ", "_").replace("-", "_")
    return text if text in allowed else None


def _required_bool(item: Mapping[str, Any], key: str) -> bool:
    value = item.get(key)
    if isinstance(value, bool):
        return value
    if isinstance(value, str) and value.strip().lower() in {"true", "false"}:
        return value.strip().lower() == "true"
    raise InvalidAnalysis(f"{key} must be a boolean")


def _violence(value: Any) -> str:
    if isinstance(value, bool):  # tolerate a boolean answer, conservatively
        return "graphic" if value else "none"
    level = _enum(value, vocab.VIOLENCE_LEVELS)
    if level is None:
        raise InvalidAnalysis("violence_or_gore must be none|mild|graphic")
    return level


def _strings(value: Any, limit: int, size: int) -> list[str]:
    if isinstance(value, str):
        value = [part for part in value.split(",")]
    if not isinstance(value, list):
        return []
    return [text for text in (clean_text(v, size) for v in value[: limit * 3]) if text][:limit * 2]


def normalize_topic(value: Any) -> str:
    """A short situation/occasion label (≤4 words). A non-string, bare mood, number or empty value becomes ""
    so grouping falls back to the reaction buckets instead of building a generic feelings pack."""
    if not isinstance(value, str):
        return ""
    text = clean_text(strip_emoji(clean_text(value, 60)), 40).lower()
    words = [w for w in tokens(text) if w not in _FILLER_STOP and not w.isdigit()]
    if not words or (len(words) == 1 and words[0] in _TOPIC_MOODS):
        return ""
    return " ".join(words[:4])


def normalize_template(value: Any) -> str:
    """A meme template's name as a lookup key: lower-case words without "meme"/"template" (at most 6), or "" when
    the value is not a string or only says there is no template."""
    if not isinstance(value, str):
        return ""
    words = [w for w in tokens(clean_text(strip_emoji(clean_text(value, 160)), 120)) if w not in _TEMPLATE_FILLER]
    if not words or all(w in _TEMPLATE_NONE for w in words):
        return ""
    return " ".join(words[:6])


# A clip is analysed as one numbered grid of its frames, and the model often describes the grid ("A grid of six frames
# showing a man..."). The description is the label of a sticker without words, so only the picture is kept.
_GRID_RE = re.compile(
    r"^(?:an?|the)\s+(?:(?:\w+|\d+)[- ](?:panel|frame)\s+)?(?:(?:animated|anime|numbered|short|video)\s+)*"
    r"(?:grid|clip|filmstrip|collage)\s+(?:of\s+(?:\w+\s+)?(?:frames|panels)\s+)?"
    r"(?:showing|shows|displaying|displays|depicting|of)\s+",
    re.IGNORECASE)
_IN_GRID_RE = re.compile(r"\s+in a (?:sequence|grid|series) of (?:\w+ )?frames\b", re.IGNORECASE)
# "Six variations of a brown cat": the frames of one clip, counted.
_VARIATIONS_RE = re.compile(r"^(?:two|three|four|five|six|[2-6])\s+(?:variations|versions)\s+of\s+",
                            re.IGNORECASE)
_SHOWN_IN_RE = re.compile(r"\s+is shown in an? (?:[\w-]+ )?grid,", re.IGNORECASE)


def plain_description(text: str) -> str:
    """The description without the grid of frames the model was shown."""
    rest = _VARIATIONS_RE.sub("", _GRID_RE.sub("", text, count=1), count=1)
    rest = _SHOWN_IN_RE.sub(",", _IN_GRID_RE.sub("", rest)).strip()
    return text if rest == text.strip() else rest[:1].upper() + rest[1:]


def strip_frame_numbers(text: str, frames: int | None) -> str:
    """The words read from a grid of `frames` numbered pictures, without those numbers: the model copied our own labels
    as the sticker's text ("1 2 3 4 5 6"). Only the whole row, in order, is ours: a clip that counts "1 2 3" itself
    keeps it, unless exactly three frames were shown."""
    if not frames or frames < 2:
        return text
    gap = r"[\s,.|/-]+"
    row = gap.join(str(n) for n in range(1, frames + 1))
    kept, found = re.subn(rf"(?<!\S){row}(?!\S|{gap}{frames + 1}\b)", " ", text, count=1)
    return " ".join(kept.split()) if found else text


def without_frame_numbers(analysis: Analysis, frames: int | None) -> Analysis:
    """`analysis` with strip_frame_numbers applied; one that had no other words has no text."""
    text = strip_frame_numbers(analysis.text, frames)
    if text == analysis.text:
        return analysis
    return replace(analysis, text=text, has_text=bool(text), language=analysis.language if text else "none")


def _optional_bool(value: Any) -> bool | None:
    text = str(value).strip().lower()
    return text == "true" if text in ("true", "false") else None


def _no_gaali(value: Any) -> Any:
    return without_gaali(value) if isinstance(value, str) else value


def _reader_crop(value: Any) -> Crop:
    crop = Crop.parse(value)
    # The reader returns this stock box when it has not found a subject. Keep the whole image.
    if (crop.x, crop.y, crop.w, crop.h) == (0.0, 0.0, 1.0, 0.5):
        return Crop()
    return crop


def normalize_analysis(item: Any, categories: Sequence[str]) -> Analysis:
    """Validate one analysis object. Raises InvalidAnalysis on safety-field problems.

    `text` keeps the picture's own words, gaali included: the policy rates by them. The fields that become tags, topics
    and descriptions carry none (owner, 23 Dec 2026)."""
    if not isinstance(item, Mapping):
        raise InvalidAnalysis("analysis must be an object")
    nsfw = _enum(item.get("nsfw"), vocab.NSFW_LEVELS)
    if nsfw is None:
        raise InvalidAnalysis("nsfw must be none|suggestive|explicit")
    kind = _enum(item.get("kind"), vocab.KINDS) or "other"
    minors = _required_bool(item, "minors_likely")
    real_person = _required_bool(item, "real_person")
    hate = _required_bool(item, "hate_or_slur")
    has_text = _required_bool(item, "has_text")
    violence = _violence(item.get("violence_or_gore"))
    allowed = tuple(categories) or ("reactions",)
    category = _enum(item.get("category"), allowed) or ("baby" if kind == "baby" and "baby" in allowed
                                                       else allowed[0])
    language = _enum(item.get("language"), vocab.LANGUAGES) or ("none" if not has_text else "other")
    try:
        score = int(round(float(item.get("sticker_score", 0))))
    except (TypeError, ValueError):
        score = 0
    best = _enum(item.get("best_recipe"), vocab.BEST_RECIPES) or ("direct" if has_text else "caption")
    mood = unique((clean_tag(without_gaali(m)) for m in _strings(item.get("mood"), 5, 30)), 5)
    seen = without_gaali(strip_emoji(clean_text(item.get("description"), 300)))
    description = clean_text(plain_description(seen), 200)
    tags = public_words((clean_tag(without_gaali(t)) for t in _strings(item.get("tags"), 15, 40)), 15)
    if len(tags) < 5:  # keep search useful even when the model is terse
        filler = [*mood, kind.replace("_", " "), category.replace("_", " "), *tokens(description)]
        tags = list(unique([*tags, *(clean_tag(f) for f in filler if len(f) > 2 and f not in _FILLER_STOP)], 15))
    ideas = () if has_text else unique(
        (clean_text(strip_emoji(i), 60) for i in _strings(item.get("caption_ideas"), 3, 80)), 3)
    return Analysis(
        kind=kind,
        has_text=has_text,
        text=clean_text(item.get("text"), 500) if has_text else "",
        language=language,
        category=category,
        mood=mood,
        tags=tuple(tags),
        emojis=emoji_list(item.get("emojis"), 3),
        description=description,
        nsfw=nsfw,
        minors_likely=minors,
        real_person=real_person,
        public_figure=clean_text(item.get("public_figure"), 80),
        violence_or_gore=violence,
        hate_or_slur=hate,
        politics=item.get("politics") is True or str(item.get("politics")).strip().lower() == "true",
        sticker_score=max(0, min(10, score)),
        best_recipe=best,
        crop=_reader_crop(item.get("crop")),
        caption_ideas=tuple(i for i in ideas if i),
        reply_context=clean_text(item.get("reply_context"), 120) if isinstance(item.get("reply_context"), str) else "",
        topic=normalize_topic(_no_gaali(item.get("topic"))),
        template=normalize_template(_no_gaali(item.get("template"))),
        works_without_words=_optional_bool(item.get("works_without_words")),
    )


def normalize_batch(content: Any, categories: Sequence[str], expected: int) -> list[Analysis]:
    """Map a model batch {"images": [...]} back to input order (by `image` index when given)."""
    items = content.get("images") if isinstance(content, Mapping) else content
    if not isinstance(items, list) or len(items) != expected:
        raise InvalidAnalysis(f"expected {expected} analyses")
    ordered: list[Any] = [None] * expected
    indexed = all(isinstance(i, Mapping) and isinstance(i.get("image"), int) for i in items)
    if indexed and sorted(i["image"] for i in items) == list(range(expected)):
        for item in items:
            ordered[item["image"]] = item
    else:
        ordered = list(items)
    return [normalize_analysis(item, categories) for item in ordered]


def analysis_from_row(row: Mapping[str, Any], categories: Sequence[str]) -> Analysis:
    """Re-validate a stored source row's analysis (jsonb column).

    The category the row was analysed under is preserved even if the owner later disabled it, so re-reading a stored
    row can never downgrade (e.g.) an 'adult' source to 'general' and auto-publish it into a general pack. New
    generation still chooses only from the enabled categories (that path calls normalize_analysis directly).
    """
    stored = row.get("analysis")
    if not isinstance(stored, Mapping):
        raise InvalidAnalysis("source has no analysis")
    raw_cat = str(stored.get("category") or "").strip().lower().replace(" ", "_").replace("-", "_")
    allowed = tuple(dict.fromkeys([*categories, raw_cat])) if raw_cat else tuple(categories)
    return normalize_analysis(stored, allowed)


def _caption_line(value: Any) -> str:
    return tidy_caption(clean_text(strip_emoji(clean_text(value, 160)), 90))


def normalize_caption(item: Any, *, origin: str = "ai") -> Caption | None:
    """One writer line. `setup` (optional) makes it a two-part joke with `text` as the punchline; a line written as
    "setup / punchline" in `text` alone is read the same way."""
    if not isinstance(item, Mapping):
        return None
    text = _caption_line(item.get("text"))
    setup = _caption_line(item.get("setup"))
    if not setup and text.count(TWO_PART_JOIN) == 1:
        setup, text = text.split(TWO_PART_JOIN)
    # A spaced slash left inside a part would read as a third part; a half that repeats the other is one line.
    setup, text = (" ".join(part.replace(TWO_PART_JOIN, " ").split()) for part in (setup, text))
    if setup and caption_key(setup) == caption_key(text):
        setup = ""
    if not text:
        return None
    return two_part(
        setup, text,
        language=_enum(item.get("language"), vocab.CAPTION_LANGUAGES) or "hinglish",
        style=_enum(item.get("style"), vocab.CAPTION_STYLES) or "reaction",
        rating=_enum(item.get("rating"), vocab.RATINGS) or "general",
        emojis=emoji_list(item.get("emojis"), 3),
        trend=clean_text(item.get("trend"), 120),
        origin=origin,
        # a two-part joke always puts its setup on top and its punchline at the bottom
        place="" if setup else _enum(item.get("place"), ("top", "bottom")) or "",
        fit=_score(item.get("fit")),
    )


def _score(value: Any) -> int | None:
    """A 0-10 score from the writer, or None when it is missing or not a number."""
    if isinstance(value, bool):
        return None
    try:
        return max(0, min(10, round(float(value))))
    except (TypeError, ValueError, OverflowError):
        return None
