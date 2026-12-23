"""AI provider protocol and the request/response types shared by Groq and FakeAI."""
from __future__ import annotations

from collections.abc import Mapping, Sequence
from dataclasses import dataclass
from typing import Any, Protocol

from ..analysis import Analysis, Caption


class AIError(RuntimeError):
    """Any AI failure. Messages never contain keys or provider response bodies."""


class AIUnavailable(AIError):
    """Stop calling the provider for now: budget exhausted, rate limited, or no usable key."""


class AIInvalid(AIError):
    """The model answered, but the answer is unusable."""


@dataclass(frozen=True)
class VisionInput:
    ref: str
    jpeg: bytes
    hints: tuple[str, ...] = ()
    prescreen_score: float = 0.0
    ocr_text: str = ""


@dataclass(frozen=True)
class TrendBrief:
    id: str
    title: str
    keywords: tuple[str, ...] = ()


@dataclass(frozen=True)
class CaptionRequest:
    analysis: Analysis
    trends: tuple[TrendBrief, ...] = ()
    general: int = 2
    adult: int = 0
    adult_styles: tuple[str, ...] = ()
    avoid: tuple[str, ...] = ()
    avoid_endings: tuple[str, ...] = ()
    # Captions of our own published stickers on the same meme template, best first: tone and format to learn from,
    # never lines to copy. Empty leaves the prompt as it is without them.
    examples: tuple[str, ...] = ()
    # Words recent captions keep leaning on (CaptionHistory.crutch_words): used only where a line cannot do without.
    avoid_words: tuple[str, ...] = ()
    # 18+ lines on this picture: the ways to imply a joke that this picture should try (prompts.IMPLIED), and which
    # gaali forms they may use (lexicon.GAALI_MODES).
    implied: tuple[str, ...] = ()
    gaali: str = "off"


@dataclass(frozen=True)
class PackNameRequest:
    category: str
    kind: str
    rating: str
    samples: tuple[str, ...] = ()
    trend: str = ""


@dataclass(frozen=True)
class Ranking:
    """A picture's caption lines ordered against each other, best first (indices into the lines given), and the ones
    the ranker called weak: they would fit almost any picture, make no sense, read like a translation, or describe
    the picture instead of reacting to it."""
    order: tuple[int, ...]
    weak: frozenset[int] = frozenset()


def _indices(value: Any, count: int) -> list[int]:
    if not isinstance(value, list):
        return []
    return [v for v in value if isinstance(v, int) and not isinstance(v, bool) and 0 <= v < count]


def ranking_from(content: Any, count: int) -> Ranking | None:
    """The ranker's JSON as a Ranking of `count` lines. Unknown and repeated indices are ignored and lines it left out
    follow in their own order; None when it ordered none of them."""
    if not isinstance(content, Mapping):
        return None
    order = list(dict.fromkeys(_indices(content.get("order"), count)))
    if not order:
        return None
    order += [i for i in range(count) if i not in order]
    return Ranking(tuple(order), frozenset(_indices(content.get("weak"), count)))


@dataclass(frozen=True)
class PackName:
    title: str
    description: str
    # False when the namer judged the members do not share one situation. Since 2026-12-09 the pack still goes
    # public under its own deterministic title (pipeline/packs.publish_name); the refusal is only logged.
    coherent: bool = True


@dataclass(frozen=True)
class QualityInput:
    """One finished sticker for the optional vision quality judge (first frame, flattened JPEG)."""
    ref: str
    jpeg: bytes
    kind: str = "static"  # static | animated
    caption: str = ""  # text that should be readable on the sticker ("" when none)
    hints: tuple[str, ...] = ()  # source words; only FakeAI reads them


@dataclass(frozen=True)
class QualityVerdict:
    score: int  # 0-10
    issues: tuple[str, ...] = ()


class AI(Protocol):
    provider: str

    def remaining(self, kind: str) -> int: ...
    def images_per_request(self) -> int: ...
    def analyze(self, items: Sequence[VisionInput], categories: Sequence[str],
                protected: Sequence[str]) -> list[Analysis]: ...
    def write_captions(self, request: CaptionRequest) -> list[Caption]: ...
    def judge_captions(self, analysis: Analysis, captions: Sequence[Caption]) -> list[bool]: ...
    def rank_captions(self, analysis: Analysis, captions: Sequence[Caption]) -> Ranking: ...
    def name_pack(self, request: PackNameRequest) -> PackName: ...
    def judge_quality(self, item: QualityInput) -> QualityVerdict: ...
