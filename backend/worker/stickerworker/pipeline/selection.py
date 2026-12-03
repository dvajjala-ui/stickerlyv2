"""Content selection math shared by `harvest` (what to collect) and `prescreen` (what gets the vision budget).

Everything here is pure and deterministic given its inputs (the bandit takes an explicit RNG), so it is cheap to test.

- Outcomes: a source that became stickers (`used`) is a success for its (site, topic) arm; one that was rejected,
  failed or taken down is a failure. Sources still in the queue are not counted yet.
- Thompson sampling over Beta(1 + successes, 1 + failures) orders collection arms: productive searches get more of
  the budget, untried ones keep a fair chance, dead ones fade without being banned forever.
- The yield bonus nudges the vision queue toward topics and sites that have historically produced stickers.
- Relevance and diversity helpers rank candidates before anything is downloaded.
"""
from __future__ import annotations

import random
import re
from collections.abc import Iterable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any, TypeVar

SUCCESS = frozenset({"used"})
FAILURE = frozenset({"rejected", "failed", "taken_down"})
MIN_EVIDENCE = 4          # an arm needs this many finished sources before its yield moves the ranking
YIELD_BONUS_MIN = -0.5    # prescreen ranking points (prescreen_score is 0..10)
YIELD_BONUS_MAX = 1.0
_WORD = re.compile(r"[a-z0-9ऀ-ॿ]+")
STOPWORDS = frozenset({"a", "an", "the", "of", "and", "or", "in", "on", "with", "for", "to", "file", "jpg", "jpeg",
                       "png", "gif", "webp", "image", "photo", "picture", "meme", "memes", "funny"})

T = TypeVar("T")


def arm_key(site: Any, topic: Any) -> tuple[str, str]:
    return (str(site or "").strip().lower(), " ".join(str(topic or "").replace("_", " ").lower().split()))


@dataclass
class OutcomeStats:
    """Success/failure counts per (site, topic) arm and per site."""
    arms: dict[tuple[str, str], tuple[int, int]] = field(default_factory=dict)
    sites: dict[str, tuple[int, int]] = field(default_factory=dict)

    @classmethod
    def from_rows(cls, rows: Iterable[Mapping[str, Any]]) -> OutcomeStats:
        arms: dict[tuple[str, str], list[int]] = {}
        sites: dict[str, list[int]] = {}
        for row in rows:
            status = row.get("status")
            if status in SUCCESS:
                index = 0
            elif status in FAILURE:
                index = 1
            else:
                continue
            key = arm_key(row.get("site"), row.get("topic_hint"))
            arms.setdefault(key, [0, 0])[index] += 1
            sites.setdefault(key[0], [0, 0])[index] += 1
        return cls({k: (v[0], v[1]) for k, v in arms.items()}, {k: (v[0], v[1]) for k, v in sites.items()})

    def arm(self, site: Any, topic: Any) -> tuple[int, int]:
        return self.arms.get(arm_key(site, topic), (0, 0))

    def site(self, site: Any) -> tuple[int, int]:
        return self.sites.get(str(site or "").strip().lower(), (0, 0))

    def overall(self) -> tuple[int, int]:
        return sum(s for s, _ in self.sites.values()), sum(f for _, f in self.sites.values())


def beta_mean(successes: int, failures: int) -> float:
    return (1 + successes) / (2 + successes + failures)


def thompson_order(arms: Sequence[T], counts: Mapping[T, tuple[int, int]], rng: random.Random) -> list[T]:
    """Arms ordered by a draw from each arm's Beta posterior (highest first)."""
    draws = []
    for index, arm in enumerate(arms):
        successes, failures = counts.get(arm, (0, 0))
        draws.append((rng.betavariate(1 + successes, 1 + failures), -index, arm))
    return [arm for _, _, arm in sorted(draws, key=lambda item: (item[0], item[1]), reverse=True)]


def yield_bonus(stats: OutcomeStats, site: Any, topic: Any) -> float:
    """Ranking nudge for the vision queue: how much better (or worse) this arm converts than the whole library.

    Uses the arm's own record once it has MIN_EVIDENCE finished sources, else the site's, else nothing. Never
    changes publish decisions (create subtracts it from the quality input, like the text bonus)."""
    total_s, total_f = stats.overall()
    if total_s + total_f < MIN_EVIDENCE:
        return 0.0
    baseline = beta_mean(total_s, total_f)
    successes, failures = stats.arm(site, topic)
    if successes + failures < MIN_EVIDENCE:
        successes, failures = stats.site(site)
        if successes + failures < MIN_EVIDENCE:
            return 0.0
    lift = beta_mean(successes, failures) - baseline  # -1..1, usually -0.3..0.3
    return round(max(YIELD_BONUS_MIN, min(YIELD_BONUS_MAX, lift * 3.0)), 2)


def words(text: Any) -> set[str]:
    return {w for w in _WORD.findall(str(text or "").lower()) if w not in STOPWORDS and len(w) > 1}


def relevance(query: str, *texts: Any) -> float:
    """Share of the query's meaningful words found in the candidate's title/tags (0..1)."""
    wanted = words(query)
    if not wanted:
        return 1.0
    found = set().union(*(words(t) for t in texts)) if texts else set()
    # Light stemming: "cats" matches "cat", "dancing" matches "dance".
    stems = {w.rstrip("s") for w in found} | {w[:-3] for w in found if w.endswith("ing") and len(w) > 5}
    hits = sum(1 for w in wanted if w in found or w.rstrip("s") in stems)
    return round(hits / len(wanted), 3)


def text_overlap(a: Any, b: Any) -> float:
    """Jaccard similarity of two OCR texts (0..1); 1.0 when both are empty."""
    left, right = words(a), words(b)
    if not left and not right:
        return 1.0
    return len(left & right) / len(left | right)


def rank_percentiles(values: Sequence[float]) -> list[float]:
    """Each value's percentile rank in the list (0 = lowest, 1 = highest; ties share a rank)."""
    if len(values) < 2:
        return [1.0 for _ in values]
    ordered = sorted(values)
    top = len(values) - 1
    return [round(ordered.index(v) / top, 3) for v in values]


def spread(groups: Sequence[Sequence[T]], quota: int) -> list[T]:
    """Round-robin across already-ranked groups so one arm can't take the whole quota."""
    picked: list[T] = []
    depth = 0
    while len(picked) < quota and any(depth < len(g) for g in groups):
        for group in groups:
            if depth < len(group) and len(picked) < quota:
                picked.append(group[depth])
        depth += 1
    return picked
