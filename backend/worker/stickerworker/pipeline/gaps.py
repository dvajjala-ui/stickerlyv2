"""Pack gaps: what to collect so that half-built packs fill up.

Building packs (pipeline/packs.py, owner decision 2026-12-09) go public at `packs.publish_at` stickers (12) and
take up to `packs.max_size` (15) before the next volume opens. On 8 Dec the live catalogue held 42 published
stickers in 27 groups and not one pack had reached 8, so Discover's pack tab was empty. The collectors are pointed
at the groups that are closest to going public: a group with 9 of 12 gets searched before a group with 1. Groups
are approximated from the sticker rows the way building packs file them: a reaction bucket first, else the topic.

Pure functions over published-sticker rows, so tests feed rows directly. The caller (taste.profile_from_rows) runs
the result through the same query cleaning as every other learned search (protected names, explicit words, avoid
list), and 18+ groups are left to the adult lane's own searches.
"""
from __future__ import annotations

from collections import Counter
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from typing import Any

from ..grouping import BUCKETS, TOPIC_PREFIX, keyword_bucket, topic_key

MAX_SIZE = 15  # settings.Packs.max_size default; a full volume opens the next one, which starts as a new gap
BUCKET_BY_ID = {bucket.id: bucket for bucket in BUCKETS}
QUERY_WORDS = 2  # bucket keywords per search: enough to aim, short enough for a provider to match


@dataclass(frozen=True)
class Gap:
    group: str     # a grouping bucket id or "topic:<slug>"
    kind: str      # static / animated
    have: int      # stickers already in the unfinished volume
    need: int      # stickers missing before it can publish

    @property
    def animated(self) -> bool:
        return self.kind == "animated"


def pack_group(sticker: Mapping[str, Any]) -> str | None:
    """The building-pack series a sticker most likely joins (packs.Traits.series without the source's mood):
    its reaction bucket, else its topic. None for a sticker with neither (no useful search to aim at it)."""
    bucket = keyword_bucket(sticker)
    return bucket.id if bucket is not None else topic_key(sticker)


def gaps_from(stickers: Iterable[Mapping[str, Any]], publish_at: int, max_size: int = MAX_SIZE) -> list[Gap]:
    """Unfinished general groups, the nearest to going public first (then the larger group, then by name)."""
    publish_at = max(1, int(publish_at))
    max_size = max(publish_at, int(max_size))
    counts: Counter[tuple[str, str]] = Counter()
    for sticker in stickers:
        if str(sticker.get("rating") or "general") != "general":
            continue
        key = pack_group(sticker)
        if key is not None:
            counts[(key, str(sticker.get("kind") or "static"))] += 1
    out: list[Gap] = []
    for (group, kind), total in counts.items():
        have = total % max_size if total >= max_size else total  # stickers in the newest, unfinished volume
        if 0 < have < publish_at:
            out.append(Gap(group, kind, have, publish_at - have))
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


def gap_queries(stickers: Iterable[Mapping[str, Any]], publish_at: int, *, max_size: int = MAX_SIZE,
                rotation: int = 0, limit: int = 6) -> tuple[list[str], list[str]]:
    """(still searches, moving searches) for the packs nearest to going public, without repeats."""
    still: list[str] = []
    motion: list[str] = []
    for gap in gaps_from(stickers, publish_at, max_size):
        query = gap_query(gap, rotation)
        target = motion if gap.animated else still
        if query and query not in target and len(target) < limit:
            target.append(query)
    return still, motion
