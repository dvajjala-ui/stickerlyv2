"""Daily HandNavigate plan (pipeline/plan.py): owner topics, then learned and 18+ humour topics, then trends that are
sticker situations, then occasions and evergreen searches. The collection_queue row contract is unchanged."""
from __future__ import annotations

import dataclasses
from datetime import timedelta

import pytest

from stickerworker.pipeline import plan, taste
from stickerworker.pipeline.occasions import occasion_searches
from stickerworker.settings import Collect
from stickerworker.timeutil import ist_day

JOB_KEYS = {"plan_date", "topics", "sources", "image_limit", "created_by", "note"}
PROFILE = taste.Profile(still=("monday office meme", "exam tension meme", "third learned meme"),
                        adult=("dark humour meme", "dark comedy meme"), avoid=frozenset({"travel"}))
ADULT_ONLY = taste.Profile(adult=("dark humour meme", "dark comedy meme"))


def collect(ctx, **overrides):
    base = {"enabled": True, "daily_images": 100, "job_size": 25, "topics_per_job": 3, "learned": 2,
            "adult_share": 0.25}
    ctx.settings = dataclasses.replace(ctx.settings, collect=dataclasses.replace(Collect(), **{**base, **overrides}))
    return ctx


@pytest.mark.parametrize("row, problem", [
    ({"title": ""}, "empty"),
    ({"title": "Kerala Lottery Result Today"}, "lottery"),
    ({"title": "Karunya Plus lucky draw"}, "lottery"),
    ({"title": "SSC CGL answer key"}, "lottery"),
    ({"title": "IND vs AUS"}, "fixture"),
    ({"title": "MI CSK live score"}, "fixture"),
    ({"title": "Virat Kohli"}, "person"),
    ({"title": "Shah Rukh Khan birthday"}, "person"),
    ({"title": "school reopening date"}, "child"),
    ({"title": "Sensex closing bell"}, "no_situation"),
    ({"title": "Monsoon traffic"}, None),
    ({"title": "Diwali sale"}, None),
    ({"title": "Bigg Boss finale"}, None),
    ({"title": "Salary day mood"}, None),
    ({"title": "Pushpa 3", "category": "movies"}, None),  # the trends stage already saw a movie cue
])
def test_trend_problem_keeps_sticker_situations_only(row, problem):
    assert plan.trend_problem(row) == problem


def test_learned_block_spreads_the_18plus_topics_between_the_others():
    assert plan.learned_block(["g1", "g2", "g3", "g4"], ["a1", "a2"]) == ["g1", "a1", "g2", "g3", "a2", "g4"]
    assert plan.learned_block(["g1", "g2"], []) == ["g1", "g2"] and plan.learned_block([], ["a1"]) == ["a1"]
    mixed = plan.learned_block(["g1"], ["a1", "a2", "a3"])
    assert sorted(mixed) == ["a1", "a2", "a3", "g1"]


def test_plan_order_owner_learned_situation_trends_then_occasions_and_evergreen(ctx, store, monkeypatch):
    monkeypatch.setattr(plan.taste, "build", lambda ctx: PROFILE)
    collect(ctx, owner_topics=("Owner Topic Meme",), sources=("pinterest", "imgflip"))
    store.upsert_trends([
        {"title": "Kerala Lottery Result", "source": "google", "score": 9.0},
        {"title": "IND vs AUS", "source": "google", "score": 8.0},
        {"title": "Shah Rukh Khan birthday", "source": "google", "score": 7.0},
        {"title": "Bridge collapse in city", "source": "google", "score": 6.0},  # sensitive: never a topic
        {"title": "Monsoon traffic", "source": "google", "score": 5.0},
        {"title": "Virat Kohli", "source": "owner", "score": 1.0},  # the owner's own trend is never filtered
    ])
    summary = plan.run(ctx)
    topics = summary["topics"]
    assert topics[:7] == ["Owner Topic Meme", "monday office meme", "dark humour meme", "exam tension meme",
                          "dark comedy meme", "Monsoon traffic meme", "Virat Kohli"]
    assert set(topics[7:]) <= set(occasion_searches(ist_day(ctx.now()))) | set(plan.EVERGREEN)
    assert "third learned meme" not in topics  # collect.learned = 2
    assert not any("collapse" in t.lower() or "lottery" in t.lower() for t in topics)
    assert summary["learned"] == 2 and summary["adult"] == 2 and summary["avoid"] == ["travel"]
    assert (summary["trend_dropped_lottery"], summary["trend_dropped_fixture"], summary["trend_dropped_person"]) \
        == (1, 1, 1)
    jobs = store.rows("collection_queue")
    assert summary["queued"] == len(jobs) == 4 and summary["images"] == 100
    for job in jobs:  # what HandNavigate's intake reads: unchanged
        assert set(job) >= JOB_KEYS and job["created_by"] == "worker" and job["note"] == "daily plan"
        assert job["sources"] == ["pinterest", "imgflip"] and job["image_limit"] == 25 and len(job["topics"]) == 3
        assert job["status"] == "QUEUED"


def test_plan_skips_recent_and_avoided_topics_but_never_the_owners(ctx, store, monkeypatch):
    learned = taste.Profile(still=("travel meme", "monday office meme", "board result tension meme"),
                            avoid=frozenset({"travel"}))
    monkeypatch.setattr(plan.taste, "build", lambda ctx: learned)
    collect(ctx, owner_topics=("travel memes",), learned=3, adult_share=0.0)
    yesterday = (ist_day(ctx.now()) - timedelta(days=1)).isoformat()
    store.insert_collection_jobs([{"plan_date": yesterday, "topics": ["monday office meme"], "sources": ["pinterest"],
                                   "image_limit": 25, "created_by": "worker", "note": "daily plan"}])
    summary = plan.run(ctx)
    topics = summary["topics"]
    assert topics[:2] == ["travel memes", "board result tension meme"]  # the owner may still ask for travel
    assert "travel meme" not in topics and "monday office meme" not in topics  # avoided / queued yesterday
    assert summary["avoided"] == 1 and summary["learned"] == 1


def test_plan_asks_for_no_18plus_topics_while_the_adult_lane_is_off(ctx, store, monkeypatch):
    monkeypatch.setattr(plan.taste, "build", lambda ctx: ADULT_ONLY)
    collect(ctx, adult_share=1.0)
    ctx.settings = dataclasses.replace(ctx.settings,
                                       publish=dataclasses.replace(ctx.settings.publish, adult_lane=False))
    summary = plan.run(ctx)
    assert summary["adult"] == 0 and not set(ADULT_ONLY.adult) & set(summary["topics"])


def test_plan_gives_18plus_topics_their_share_of_the_day(ctx, store, monkeypatch):
    monkeypatch.setattr(plan.taste, "build", lambda ctx: ADULT_ONLY)
    collect(ctx, daily_images=50, adult_share=0.5)  # 2 jobs x 3 topics = 6 slots -> up to 3 adult topics
    summary = plan.run(ctx)
    assert summary["adult"] == 2 and summary["topics"][:2] == list(ADULT_ONLY.adult)
    picked, _ = plan.candidates(ctx, set(), ADULT_ONLY, adult_slots=1)
    assert picked[0] == "dark humour meme" and "dark comedy meme" not in picked
    none, _ = plan.candidates(ctx, set(), ADULT_ONLY, adult_slots=0)
    assert not set(ADULT_ONLY.adult) & set(none)


def test_without_evidence_the_plan_still_carries_seed_18plus_searches(ctx, store):
    collect(ctx, adult_share=0.33)  # 100 images = 4 jobs x 3 topics = 12 slots -> 4 adult topics
    summary = plan.run(ctx)
    assert summary["adult"] == 4 and summary["learned"] == 0
    assert set(summary["topics"][:4]) <= set(taste.ADULT_SEEDS)


def test_plan_stays_off_until_enabled(ctx):
    assert plan.run(ctx) == {"skipped": "collect_disabled"}  # the default collect row is off
