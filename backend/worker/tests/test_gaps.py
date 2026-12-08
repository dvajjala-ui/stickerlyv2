"""Pack gaps: the collectors are pointed at the building packs nearest to going public (pipeline/gaps.py)."""
from __future__ import annotations

from datetime import UTC, datetime

from stickerworker.pipeline import gaps, taste


def sticker(tags, *, topic=None, kind="static", rating="general", caption=""):
    return {"id": f"s{id(tags)}", "kind": kind, "rating": rating, "category": "memes", "tags": list(tags),
            "caption": caption, "description": "", "topic": topic}


def office(n, **kw):
    return [sticker(["office", "boss"], **kw) for _ in range(n)]


def test_nearest_pack_comes_first_and_public_packs_are_not_gaps():
    rows = office(9) + [sticker(["chai", "tea"]) for _ in range(2)] + [sticker(["cricket", "match"]) for _ in range(12)]
    found = gaps.gaps_from(rows, 12)
    assert [(g.group, g.have, g.need) for g in found] == [("office", 9, 3), ("chai", 2, 10)]


def test_a_full_volume_opens_the_next_one_as_a_gap():
    found = gaps.gaps_from(office(17), 12)  # 15 fill volume 1 (packs.max_size), 2 sit in volume 2
    assert [(g.group, g.have, g.need) for g in found] == [("office", 2, 10)]
    assert gaps.gaps_from(office(13), 12) == []  # public and still growing to 15
    assert gaps.gaps_from(office(15), 12) == []
    assert [(g.have, g.need) for g in gaps.gaps_from(office(7), 5, max_size=6)] == [(1, 4)]


def test_bare_categories_and_adult_stickers_are_not_gaps():
    rows = [sticker(["zzzunmatched"]) for _ in range(3)] + office(3, rating="adult")
    assert gaps.gaps_from(rows, 12) == []


def test_feeling_groups_search_by_their_words_and_moving_packs_search_for_gifs():
    rows = [sticker(["shocked"]) for _ in range(3)] + [sticker(["shocked"], kind="animated") for _ in range(2)]
    still, motion = gaps.gap_queries(rows, 12)
    assert still == ["shocked surprised meme"]
    assert motion == ["shocked surprised reaction gif"]


def test_topics_count_through_the_situation_they_name():
    # Topics no longer open packs of their own (9 Dec), so a topic is a gap only through its situation's words.
    assert [(g.group, g.have) for g in gaps.gaps_from([sticker(["x"], topic="Monday office mood")], 12)] == [
        ("office", 1)]
    assert gaps.gaps_from([sticker(["x"], topic="situation number 1")], 12) == []


def test_bucket_queries_rotate_but_always_name_the_theme():
    gap = gaps.Gap("office", "static", 4, 4)
    first, second = gaps.gap_query(gap, 0), gaps.gap_query(gap, 1)
    assert first != second
    assert first.startswith("office ") and second.startswith("office ")
    assert first.endswith(" meme") and len(first.split()) == 3


def test_limit_and_no_repeats():
    rows = []
    for name in ("office", "chai", "cricket", "festival", "money", "study", "fitness", "savage", "wholesome", "sleepy"):
        rows += [sticker([name]) for _ in range(2)]
    still, motion = gaps.gap_queries(rows, 12, limit=4)
    assert len(still) == 4 and len(set(still)) == 4 and motion == []


def test_profile_carries_gap_searches_only_when_a_pack_minimum_is_given():
    now = datetime(2026, 12, 8, tzinfo=UTC)
    rows = [dict(sticker(["office", "boss"]), id=f"o{i}", status="published", published_at=now.isoformat())
            for i in range(5)]
    off = taste.profile_from_rows([], rows, now=now)
    assert off.gaps == ()
    on = taste.profile_from_rows([], rows, now=now, pack_min=12)
    assert len(on.gaps) == 1 and on.gaps[0].startswith("office ") and on.gaps[0] in on.still
    assert "gaps" in on.summary()


def test_gap_searches_never_name_a_protected_person():
    now = datetime(2026, 12, 8, tzinfo=UTC)
    rows = [dict(sticker(["x"], topic="Famous Person crying"), id=f"p{i}", status="published",
                 published_at=now.isoformat()) for i in range(4)]
    profile = taste.profile_from_rows([], rows, now=now, pack_min=12, protected=["Famous Person"])
    assert profile.gaps  # the crying face is a gap of the "sad" feeling, searched by the feeling's own words
    assert not any("famous" in query or "person" in query for query in profile.gaps)
