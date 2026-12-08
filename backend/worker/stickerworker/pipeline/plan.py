"""Daily collection plan for HandNavigate, the owner's image collector.

Queues `collection_queue` up to settings.collect.daily_images per IST day. Topics come in this order:
1. the owner's topics (settings.collect.owner_topics), as written;
2. learned topics from the taste profile (pipeline/taste.py): searches like the ones that already became stickers,
   up to settings.collect.learned, interleaved with 18+ humour searches (a settings.collect.adult_share of the day's
   topic slots) while publish_policy.adult_lane is on;
3. fresh trends, but only those that look like a sticker situation (a festival, a release, Monday, salary day, a viral
   moment). Person names, lottery/result notices and match fixtures/scores are dropped (`trend_problem`); they were
   near-zero yield as collection topics. The owner's own trends (source = owner) are never filtered;
4. date-aware occasions (occasions.py), then evergreen sticker searches.
Topics with enough evidence of ~zero yield (taste avoid list, e.g. travel 0/40) are skipped unless the owner named
them. HandNavigate claims the jobs through the intake function, downloads with its own browsers and posts the images
back as `source_images`, which prescreen/analyze/create then turn into stickers.

A topic doesn't repeat within three days, and never names a protected person or carries explicit words or slurs.
"""
from __future__ import annotations

import math
from collections import Counter
from datetime import timedelta
from typing import Any

from ..lexicon import lexical_flags
from ..store.base import Row
from ..textutil import tokens
from ..timeutil import ist_day
from . import taste
from .context import Context
from .occasions import occasion_searches
from .trends import is_sensitive

# Sticker-friendly searches for days when trends are thin. No animal searches (owner: no animal stickers);
# seasonal occasions come from the date-aware calendar in occasions.py, ahead of these evergreen ones.
EVERGREEN: tuple[str, ...] = (
    "funny reaction meme", "hinglish meme", "office meme india", "relationship meme", "bollywood reaction meme",
    "cricket reaction meme", "exam meme india", "chai meme", "monday meme", "desi mom meme", "savage reply meme",
    "good morning funny",
)
REPEAT_AFTER = timedelta(days=3)
TREND_WINDOW = timedelta(days=2)

# Trend titles that were near-zero yield as collection topics (owner review 2026-12-08: names, lottery results,
# fixtures). Whole words; phrases are matched on word boundaries.
LOTTERY_WORDS = frozenset({"lottery", "jackpot", "bumper", "satta", "matka", "result", "results", "admit", "cutoff",
                           "merit", "lucky", "draw"})
LOTTERY_PHRASES = ("answer key", "cut off", "merit list", "lucky draw")
FIXTURE_WORDS = frozenset({"vs", "v", "versus", "score", "scores", "scorecard", "highlights", "dream11", "prediction",
                           "predictions", "lineup", "lineups", "standings", "fixture", "fixtures", "squad", "match",
                           "playing", "xi", "toss"})
FIXTURE_PHRASES = ("live score", "playing 11", "playing xi", "points table")
# Words that make a trend a sticker situation: something people react to in a chat.
SITUATION_WORDS = frozenset({
    "meme", "memes", "viral", "trend", "trending", "festival", "holiday", "holidays", "monday", "friday", "weekend",
    "salary", "exam", "exams", "rain", "monsoon", "baarish", "heatwave", "garmi", "winter", "sardi", "fog", "traffic",
    "wedding", "shaadi", "trailer", "teaser", "movie", "film", "song", "album", "release", "ipl", "worldcup", "strike",
    "outage", "down", "sale", "budget", "petrol", "price", "prices", "hike", "gst", "diwali", "holi", "eid",
    "christmas", "navratri", "durga", "puja", "chhath", "dussehra", "ganesh", "onam", "pongal", "lohri", "rakhi",
    "janmashtami", "karwa", "chauth", "diwas", "birthday", "anniversary", "vacation", "office", "boss", "appraisal",
    "layoff", "layoffs", "wfh", "finale", "launch", "iphone", "whatsapp", "instagram", "reels", "valentine",
})
SITUATION_PHRASES = ("new year", "friendship day", "mothers day", "mother's day", "fathers day", "father's day",
                     "teachers day", "independence day", "republic day", "womens day", "women's day", "world cup",
                     "power cut", "bigg boss", "box office", "salary day", "black friday", "bhai dooj")
SITUATION_CATEGORIES = frozenset({"festivals", "movies", "songs"})  # trends.category_for already saw a cue word


def _has_phrase(text: str, phrases: tuple[str, ...]) -> bool:
    padded = f" {' '.join(tokens(text))} "
    return any(f" {' '.join(tokens(phrase))} " in padded for phrase in phrases)


def trend_problem(row: Row) -> str | None:
    """Why a fetched trend is not a collection topic (None = it looks like a sticker situation)."""
    title = " ".join(str(row.get("title") or "").split())
    words = set(tokens(title))
    if not words:
        return "empty"
    if words & taste.CHILD_WORDS:
        return "child"
    if words & LOTTERY_WORDS or _has_phrase(title, LOTTERY_PHRASES):
        return "lottery"
    if words & FIXTURE_WORDS or _has_phrase(title, FIXTURE_PHRASES):
        return "fixture"
    if taste.names_person(title):
        return "person"
    if not (words & SITUATION_WORDS or _has_phrase(title, SITUATION_PHRASES)
            or row.get("category") in SITUATION_CATEGORIES):
        return "no_situation"
    return None


def trend_topic(row: Row) -> str | None:
    title = " ".join(str(row.get("title") or "").split())
    if not 3 <= len(title) <= 60:
        return None
    return title if "meme" in title.lower() or row.get("source") == "owner" else f"{title} meme"


def learned_block(general: list[str], adult: list[str]) -> list[str]:
    """Learned topics with the 18+ ones spread evenly between them (not bunched at the end of the day)."""
    if not adult:
        return list(general)
    if not general:
        return list(adult)
    out: list[str] = []
    step = (len(general) + len(adult)) / len(adult)
    slots = {min(len(general) + len(adult) - 1, int(step * i + step / 2)) for i in range(len(adult))}
    g, a = iter(general), iter(adult)
    for index in range(len(general) + len(adult)):
        nxt = next(a, None) if index in slots else next(g, None)
        if nxt is None:
            nxt = next(g, None) or next(a, None)
        if nxt is not None:
            out.append(nxt)
    return out


def candidates(ctx: Context, used: set[str], profile: taste.Profile | None = None, *,
               adult_slots: int = 0) -> tuple[list[str], Counter[str]]:
    """Topics in priority order, without repeats, recent ones, protected people, unsafe words or avoided topics.
    Returns the topics and why trends/topics were dropped (for the run summary)."""
    protected = [name.lower() for name in ctx.protected if name]
    profile = profile or taste.Profile()
    picked: list[str] = []
    seen: set[str] = set()
    dropped: Counter[str] = Counter()

    def add(topic: str, *, owner: bool = False) -> None:
        key = topic.lower()
        if not topic or key in used or key in seen:
            return
        if lexical_flags(topic) & {"explicit", "slur"} or any(name in key for name in protected):
            return
        if not owner and taste.avoided(key, profile.avoid):
            dropped["avoided"] += 1
            return
        seen.add(key)
        picked.append(topic)

    for topic in ctx.settings.collect.owner_topics:
        add(topic, owner=True)
    general = [t for t in profile.still if t not in used][:ctx.settings.collect.learned]
    adult = [t for t in profile.adult if t not in used][:adult_slots]
    for topic in learned_block(general, adult):
        add(topic)
    for row in ctx.store.active_trends(ctx.now() - TREND_WINDOW):
        owner = row.get("source") == "owner"
        if not owner:
            if is_sensitive(str(row.get("title") or "")):
                continue
            problem = trend_problem(row)
            if problem:
                dropped[f"trend_dropped_{problem}"] += 1
                continue
        topic = trend_topic(row)
        if topic:
            add(topic, owner=owner)
    for topic in occasion_searches(ist_day(ctx.now())):  # seasonal festivals/occasions in season today
        add(topic)
    for topic in EVERGREEN:
        add(topic)
    return picked, dropped


def run(ctx: Context) -> dict[str, Any]:
    cfg = ctx.settings.collect
    if not cfg.enabled:
        return {"skipped": "collect_disabled"}
    if cfg.daily_images <= 0:
        return {"skipped": "no_daily_images"}
    day = ist_day(ctx.now()).isoformat()
    planned = ctx.store.planned_collection_images(day)
    remaining = cfg.daily_images - planned
    if remaining <= 0:
        return {"queued": 0, "planned_today": planned}
    used = {topic.lower() for topic in ctx.store.recent_collection_topics(ctx.now() - REPEAT_AFTER)}
    profile = taste.build(ctx)
    slots = math.ceil(remaining / cfg.job_size) * cfg.topics_per_job
    adult_slots = round(cfg.adult_share * slots) if ctx.settings.publish.adult_lane else 0
    pool, dropped = candidates(ctx, used, profile, adult_slots=adult_slots)
    jobs: list[Row] = []
    while remaining > 0 and pool:
        topics, pool = pool[:cfg.topics_per_job], pool[cfg.topics_per_job:]
        limit = min(cfg.job_size, remaining)
        jobs.append({"plan_date": day, "topics": topics, "sources": list(cfg.sources), "image_limit": limit,
                     "created_by": "worker", "note": "daily plan"})
        remaining -= limit
    if not jobs:
        return {"queued": 0, "planned_today": planned, "skipped": "no_fresh_topics", **dropped}
    ctx.store.insert_collection_jobs(jobs)
    images = sum(job["image_limit"] for job in jobs)
    queued = [topic for job in jobs for topic in job["topics"]]
    learned, adult = set(profile.still), set(profile.adult)
    return {"queued": len(jobs), "images": images, "planned_today": planned + images, "topics": queued[:20],
            "learned": sum(1 for t in queued if t in learned), "adult": sum(1 for t in queued if t in adult),
            **dropped, "avoid": sorted(profile.avoid)[:10]}
