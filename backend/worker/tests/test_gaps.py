"""Pack gaps: the collectors are pointed at the packs nearest to publishing (pipeline/gaps.py)."""
from __future__ import annotations

from datetime import datetime, timezone

from stickerworker.pipeline import gaps, taste


def sticker(tags, *, topic=None, kind="static", rating="general", caption=""):
    return {"id": f"s{id(tags)}", "kind": kind, "rating": rating, "category": "memes", "tags": list(tags),
            "caption": caption, "description": "", "topic": topic}


def office(n, **kw):
    return [sticker(["office", "boss"], **kw) for _ in range(n)]


def test_nearest_pack_comes_first_and_full_packs_are_not_gaps():
    rows = office(5) + [sticker(["chai", "tea"]) for _ in range(2)] + [sticker(["cricket", "match"]) for _ in range(8)]
    found = gaps.gaps_from(rows, 8)
    assert [(g.group, g.have, g.need) for g in found] == [("office", 5, 3), ("chai", 2, 6)]


def test_a_full_volume_opens_the_next_one_as_a_gap():
    found = gaps.gaps_from(office(14), 8)  # 12 fill volume 1, 2 sit in volume 2
    assert [(g.group, g.have, g.need) for g in found] == [("office", 2, 6)]
    assert gaps.gaps_from(office(12), 8) == []


def test_bare_categories_and_adult_stickers_are_not_gaps():
    rows = [sticker(["zzzunmatched"]) for _ in range(3)] + office(3, rating="adult")
    assert gaps.gaps_from(rows, 8) == []


def test_topic_groups_search_by_their_own_words_and_moving_packs_search_for_gifs():
    rows = [sticker(["x"], topic="Monday office mood") for _ in range(3)]
    rows += [sticker(["x"], topic="Monday office mood", kind="animated") for _ in range(2)]
    still, motion = gaps.gap_queries(rows, 8)
    assert still == ["monday office mood meme"]
    assert motion == ["monday office mood reaction gif"]


def test_bucket_queries_rotate_but_always_name_the_theme():
    gap = gaps.Gap("office", "static", 4, 4)
    first, second = gaps.gap_query(gap, 0), gaps.gap_query(gap, 1)
    assert first != second
    assert first.startswith("office ") and second.startswith("office ")
    assert first.endswith(" meme") and len(first.split()) == 3


def test_limit_and_no_repeats():
    rows = []
    for index in range(10):
        rows += [sticker(["x"], topic=f"situation number {index}") for _ in range(2)]
    still, motion = gaps.gap_queries(rows, 8, limit=4)
    assert len(still) == 4 and len(set(still)) == 4 and motion == []


def test_profile_carries_gap_searches_only_when_a_pack_minimum_is_given():
    now = datetime(2026, 12, 8, tzinfo=timezone.utc)
    rows = [dict(sticker(["office", "boss"]), id=f"o{i}", status="published", published_at=now.isoformat())
            for i in range(5)]
    off = taste.profile_from_rows([], rows, now=now)
    assert off.gaps == ()
    on = taste.profile_from_rows([], rows, now=now, pack_min=8)
    assert len(on.gaps) == 1 and on.gaps[0].startswith("office ") and on.gaps[0] in on.still
    assert "gaps" in on.summary()


def test_gap_searches_never_name_a_protected_person():
    now = datetime(2026, 12, 8, tzinfo=timezone.utc)
    rows = [dict(sticker(["x"], topic="Famous Person crying"), id=f"p{i}", status="published",
                 published_at=now.isoformat()) for i in range(4)]
    profile = taste.profile_from_rows([], rows, now=now, pack_min=8, protected=["Famous Person"])
    assert profile.gaps == ()
