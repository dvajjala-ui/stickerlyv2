"""Pack gaps: what to collect so that half-built packs fill up.

Series packs are topic-specific (owner decision 2026-12-03) and publish at `packs.series_min` stickers (owner
decision 2026-11-11: 8). On 8 Dec the live catalogue held 42 published stickers in 27 groups and not one pack had
reached 8, so Discover's pack tab was empty. Making packs broader would undo both decisions; instead the collectors
are pointed at the groups that are closest to filling: a group with 4 of 8 gets searched before a group with 1.

Pure functions over published-sticker rows, so tests feed rows directly. The caller (taste.profile_from_rows) runs
the result through the same query cleaning as every other learned search (protected names, explicit words, avoid
list), and 18+ groups are left to the adult lane's own searches.
"""
from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
from typing import Any, Iterable, Mapping

from ..grouping import BUCKETS, TOPIC_PREFIX, group_key, is_specific_group

CAPACITY = 12  # packs.CAPACITY; a full volume opens the next one, which starts as a new gap
BUCKET_BY_ID = {bucket.id: bucket for bucket in BUCKETS}
QUERY_WORDS = 2  # bucket keywords per search: enough to aim, short enough for a provider to match


@dataclass(frozen=True)
class Gap:
    group: str     # grouping.group_key: a bucket id or "topic:<slug>"
    kind: str      # static / animated
    have: int      # stickers already in the unfinished volume
    need: int      # stickers missing before it can publish

    @property
    def animated(self) -> bool:
        return self.kind == "animated"


def gaps_from(stickers: Iterable[Mapping[str, Any]], series_min: int) -> list[Gap]:
    """Unfinished general groups, the nearest to publishing first (then the larger group, then by name)."""
    series_min = max(1, int(series_min))
    counts: Counter[tuple[str, str]] = Counter()
    for sticker in stickers:
        if str(sticker.get("rating") or "general") != "general":
            continue
        key = group_key(sticker)
        if is_specific_group(key):
            counts[(key, str(sticker.get("kind") or "static"))] += 1
    out: list[Gap] = []
    for (group, kind), total in counts.items():
        have = total % CAPACITY if total >= CAPACITY else total  # stickers in the newest, unfinished volume
        if 0 < have < series_min:
            out.append(Gap(group, kind, have, series_min - have))
    return sorted(out, key=lambda gap: (gap.need, -gap.have, gap.group, gap.kind))


def gap_query(gap: Gap, rotation: int = 0) -> str:
    """A search for one gap. Buckets rotate through their keywords day by day so the same pictures are not
    fetched every run; a topic is searched by its own words."""
    if gap.group.startswith(TOPIC_PREFIX):
        words = gap.group[len(TOPIC_PREFIX):].replace("-", " ").strip()
    else:
        bucket = BUCKET_BY_ID.get(gap.group)
        name = gap.group.replace("_", " ")
        others = [word for word in (bucket.keywords if bucket else ()) if word != name]
        extra = [others[(rotation + offset) % len(others)] for offset in range(min(QUERY_WORDS - 1, len(others)))]
        words = " ".join([name, *extra])
    if not words:
        return ""
    if gap.animated:
        return words if "gif" in words.split() else f"{words} reaction gif"
    return words if "meme" in words.split() else f"{words} meme"


def gap_queries(stickers: Iterable[Mapping[str, Any]], series_min: int, *, rotation: int = 0,
                limit: int = 6) -> tuple[list[str], list[str]]:
    """(still searches, moving searches) for the packs nearest to publishing, without repeats."""
    still: list[str] = []
    motion: list[str] = []
    for gap in gaps_from(stickers, series_min):
        query = gap_query(gap, rotation)
        target = motion if gap.animated else still
        if query and query not in target and len(target) < limit:
            target.append(query)
    return still, motion
