"""Taste profile (pipeline/taste.py): learn what to collect from what already became stickers (owner ask 2026-12-08).

Pure maths and filters over rows, plus the two store reads it needs (local, Supabase, dry run). No network."""
from __future__ import annotations

import itertools
from datetime import UTC, datetime, timedelta

import httpx
import pytest

from stickerworker.pipeline import create, taste
from stickerworker.store import DryRunStore, LocalStore, StoreError, SupabaseStore
from stickerworker.timeutil import utcnow

NOW = datetime(2026, 12, 8, 6, tzinfo=UTC)
PROTECTED = ("Amitabh Bachchan", "Arijit Singh")
CATEGORIES = ("reactions", "funny", "hinglish", "memes", "office", "movies", "dark", "relationship", "baby", "adult")
_ids = itertools.count(1)


def outcomes(collector: str, site: str, topic: str, used: int, failed: int, pending: int = 0) -> list[dict]:
    """Finished/pending source rows as source_outcomes/source_signals return them (no situation)."""
    statuses = ["used"] * used + ["rejected"] * failed + ["screened"] * pending
    return [{"id": f"o{next(_ids)}", "collector": collector, "site": site, "topic_hint": topic, "status": status}
            for status in statuses]


def source(topic: str = "", *, status: str = "used", hint: str = "pinterest finds", category: str = "",
           mood: tuple[str, ...] = (), tags: tuple[str, ...] = (), age_days: float = 1.0, mime: str = "image/jpeg",
           frames: int = 1, minors: bool = False) -> dict:
    """A source_signals row (the analysis topic comes back as `topic`)."""
    return {"id": f"s{next(_ids)}", "site": "pinterest", "collector": "handnavigate", "topic_hint": hint,
            "status": status, "collected_at": (NOW - timedelta(days=age_days)).isoformat(),
            "category": category or None, "mood": list(mood), "tags": list(tags), "kind": "reaction", "mime": mime,
            "frames": frames, "minors": minors, "topic": topic or None}


def sticker(topic: str = "", *, category: str = "reactions", rating: str = "general", kind: str = "static",
            tags: tuple[str, ...] = (), age_days: float = 1.0, source_id: str | None = None) -> dict:
    return {"id": f"k{next(_ids)}", "topic": topic or None, "category": category, "rating": rating, "kind": kind,
            "tags": list(tags), "published_at": (NOW - timedelta(days=age_days)).isoformat(), "status": "published",
            "source_id": source_id}


def profile(signals=(), stickers=(), **overrides) -> taste.Profile:
    options = {"now": NOW, "protected": PROTECTED, "categories": CATEGORIES, **overrides}
    return taste.profile_from_rows(list(signals), list(stickers), **options)


# --------------------------------------------------------------------- yield maths

def test_a_long_record_outranks_a_lucky_streak():
    rows = [*outcomes("handnavigate", "pinterest", "dank memes", 34, 6),
            *outcomes("handnavigate", "pinterest", "lucky topic", 2, 0)]
    yields = taste.yields_from(rows)
    assert [y.topic for y in yields] == ["dank memes", "lucky topic"]
    dank, lucky = yields
    assert (dank.used, dank.failed, dank.finished) == (34, 6, 40)
    assert lucky.mean > dank.mean  # 2/2 looks better on its face ...
    assert dank.lower > lucky.lower  # ... but the lower bound puts the long record first
    assert taste.smoothed(2, 2) == pytest.approx(4 / 6) and taste.smoothed(34, 40) == pytest.approx(36 / 44)
    assert taste.smoothed(0, 0) == 0.5 and taste.lower_bound(34, 40) > taste.lower_bound(2, 2)


def test_each_collectors_own_rate_is_the_prior_for_its_new_topics():
    rows = [*outcomes("handnavigate", "pinterest", "dank memes", 20, 0),
            *outcomes("handnavigate", "pinterest", "fresh pins", 0, 0, pending=3),
            *outcomes("harvest", "openverse", "masala chai", 1, 19),
            *outcomes("harvest", "openverse", "fresh search", 0, 0, pending=2),
            {"collector": "harvest", "site": "openverse", "topic_hint": "", "status": "used"}]  # no topic: ignored
    by = {(y.collector, y.topic): y for y in taste.yields_from(rows)}
    assert set(by) == {("handnavigate", "dank memes"), ("handnavigate", "fresh pins"), ("harvest", "masala chai"),
                       ("harvest", "fresh search")}
    assert by["handnavigate", "fresh pins"].mean == pytest.approx(22 / 24, abs=1e-3)  # HandNavigate converts
    assert by["harvest", "fresh search"].mean == pytest.approx(3 / 24, abs=1e-3)      # harvest mostly does not
    assert by["handnavigate", "fresh pins"].pending == 3 and by["handnavigate", "fresh pins"].finished == 0


def test_avoid_list_needs_evidence_and_about_zero_yield_across_sites():
    rows = [*outcomes("handnavigate", "pinterest", "travel", 0, 40),
            *outcomes("handnavigate", "pinterest", "food", 1, 19),
            *outcomes("handnavigate", "pinterest", "cricket", 2, 18),
            *outcomes("handnavigate", "pinterest", "brand new", 0, 6),
            *outcomes("handnavigate", "pinterest", "architecture", 0, 6),
            *outcomes("handnavigate", "reddit", "architecture", 0, 6),
            *outcomes("harvest", "imgflip", taste.TEMPLATE_ARM, 0, 30)]
    avoid = taste.avoid_from(taste.yields_from(rows))
    # travel 0/40 and food 1/20 go; cricket 2/20 stays; 0/6 is not enough evidence; 0/6 + 0/6 on two sites is;
    # imgflip's template arm is not a topic.
    assert avoid == {"travel", "food", "architecture"}
    assert taste.avoided("travel meme", avoid) and taste.avoided("Travel Memes India", avoid)
    assert taste.avoided("architecture", avoid) and taste.avoided("desi food memes", avoid)
    assert not taste.avoided("travel agent fails meme", avoid) and not taste.avoided("cricket meme", avoid)
    assert not taste.avoided("travel", frozenset())


# --------------------------------------------------------------------- search safety

@pytest.mark.parametrize("query, adult, problem", [
    ("", False, "empty"),
    ("ab", False, "empty"),
    ("one two three four five six seven eight", False, "too_long"),
    ("lund meme", True, "explicit_or_slur"),
    ("hot aunty meme", True, "body"),
    ("18+ memes", True, "body"),
    ("bikini reaction meme", True, "body"),
    ("double meaning meme hindi", False, "suggestive"),
    ("double meaning meme hindi", True, None),
    ("amitabh bachchan angry", False, "protected"),
    ("bachchan face meme", False, "protected"),
    ("school exam meme", False, "child"),
    ("cute baby laughing", True, "child"),
    ("bhabhi double meaning meme", True, "adult_unsafe"),
    ("college crush savage meme", True, "adult_unsafe"),
    ("virat kohli savage reply meme", True, "person"),
    ("virat kohli celebration meme", False, None),  # general lane: only protected people are off limits
    ("funny cat meme", False, "animal"),
    ("travel", False, "generic"),
    ("travel meme", False, None),
    ("dark humour meme", True, None),
    ("savage reply meme", False, None),
])
def test_query_problem(query, adult, problem):
    assert taste.query_problem(query, protected=PROTECTED, categories=CATEGORIES, adult=adult) == problem


def test_animal_searches_return_when_the_owner_switches_animals_back_on():
    assert taste.query_problem("funny cat meme", categories=(*CATEGORIES, "animals")) is None


def test_seed_searches_are_clean_humour_never_explicit_words():
    for query in (*taste.ADULT_SEEDS, *taste.ADULT_MOTION_SEEDS):
        assert taste.query_problem(query, protected=PROTECTED, categories=CATEGORIES, adult=True) is None, query
        assert not {"18", "hot", "sexy", "nsfw", "nude"} & set(query.split())


def test_trend_style_person_names_are_recognised():
    assert taste.names_person("Virat Kohli century") and taste.names_person("shah rukh khan birthday")
    assert not taste.names_person("monday office meme")


# --------------------------------------------------------------------- what worked becomes searches

def test_profile_learns_situations_categories_moods_and_tags():
    signals = [*(source("monday office", category="office", mood=("tired",), tags=("deadline", "meme"))
                 for _ in range(3)),
               source("exam result", category="funny", mood=("shocked",), tags=("deadline",)),
               source("still waiting", status="screened", category="office"),  # not finished: no evidence
               source("never worked", status="rejected")]
    stickers = [sticker("salary day", category="office", tags=("deadline",))]
    p = profile(signals, stickers)
    assert p.evidence == 5  # four used sources and one published sticker
    # Round-robin over: proven topics ("pinterest finds" 4/5), situations, categories, moods, recurring tags.
    assert p.still == ("pinterest finds", "monday office meme", "office memes india", "tired reaction meme",
                       "deadline meme", "salary day meme", "funny meme india", "shocked reaction meme",
                       "exam result meme")
    assert p.motion == ("tired reaction gif", "monday office reaction gif", "shocked reaction gif",
                        "salary day reaction gif", "exam result reaction gif")
    assert not any("never worked" in q or "still waiting" in q for q in p.still)
    assert p.adult == taste.ADULT_SEEDS and p.adult_motion == taste.ADULT_MOTION_SEEDS  # no 18+ evidence yet
    assert p.summary()["still"] == list(p.still[:5]) and p.summary()["evidence"] == 5


def test_proven_topics_lead_their_lists():
    signals = [*outcomes("handnavigate", "pinterest", "dank memes", 20, 0),
               *outcomes("handnavigate", "pinterest", "shocked reaction gif", 5, 0),
               *outcomes("handnavigate", "pinterest", "dark humour meme", 6, 0),
               *outcomes("handnavigate", "pinterest", "lucky streak", 2, 0)]  # too little evidence to be proven
    p = profile(signals)
    assert p.still[0] == "dank memes" and "lucky streak" not in p.still
    assert p.motion[0] == "shocked reaction gif"
    assert p.adult[0] == "dark humour meme"
    assert "dark humour meme" not in p.still  # an 18+ topic stays in the 18+ list


def test_a_used_source_and_its_published_sticker_count_once_with_more_weight():
    used = source("monday office", category="office")
    items = taste.evidence_from([used], [sticker("monday office", category="office", source_id=used["id"])], NOW)
    assert len(items) == 1 and items[0].published
    assert items[0].weight == pytest.approx(taste.recency(used["collected_at"], NOW) * taste.PUBLISHED_WEIGHT)


def test_animated_successes_become_motion_searches_first():
    p = profile([source("facepalm moment", mime="video/mp4"), source("chai break")])
    assert p.motion[0] == "facepalm moment reaction gif" and "chai break reaction gif" in p.motion
    gif = profile([source("dance floor", frames=12)])
    assert gif.motion[0] == "dance floor reaction gif"


def test_recent_evidence_counts_more_than_old_evidence():
    p = profile([source("old trend", age_days=42), source("old trend", age_days=42), source("fresh trend", age_days=0)])
    assert p.still.index("fresh trend meme") < p.still.index("old trend meme")
    assert taste.recency(NOW, NOW) == 1.0 and taste.recency(None, NOW) == 0.5
    assert taste.recency((NOW - timedelta(days=14)).isoformat(), NOW) == pytest.approx(0.5)
    assert taste.recency(NOW + timedelta(days=3), NOW) == 1.0  # clock skew never boosts past 1


def test_learned_searches_skip_protected_people_children_animals_and_avoided_topics():
    signals = [source("amitabh bachchan angry"), source("baby crying"), source("funny cat"), source("travel"),
               source("office boss"), *outcomes("handnavigate", "pinterest", "travel", 0, 40)]
    p = profile(signals)
    assert "office boss meme" in p.still and p.avoid == {"travel"}
    banned = ("bachchan", "baby", "cat", "travel")
    assert not any(word in query for query in (*p.still, *p.motion) for word in banned)
    with_animals = profile(signals, categories=(*CATEGORIES, "animals"))
    assert "funny cat meme" in with_animals.still


def test_adult_lane_learns_flavours_from_adult_stickers_and_never_names_anyone():
    stickers = [sticker("office boss", category="dark", rating="adult"),
                sticker("virat kohli", category="dark", rating="adult"),
                sticker("school trip", category="dark", rating="adult"),
                sticker("first salary", category="adult", rating="adult"),
                sticker("birthday party", category="baby", rating="adult")]  # may show a child: never 18+ evidence
    p = profile([], stickers)
    assert p.adult[:4] == ("dark humour office boss meme", "dark humour meme", "double meaning meme hindi",
                           "double meaning first salary meme")
    assert not any(word in query for query in p.adult for word in ("virat", "kohli", "school", "birthday"))
    assert len(p.adult) == taste.MAX_ADULT and set(taste.ADULT_SEEDS) & set(p.adult)  # seeds fill behind
    assert p.adult_motion == ("dark humour reaction gif", "awkward reaction gif", "savage reaction gif")
    off = profile([], stickers, adult_lane=False)
    assert off.adult == () and off.adult_motion == ()


def test_no_evidence_still_gives_the_fixed_18plus_seed_searches():
    p = profile()
    assert p.still == () and p.motion == () and p.evidence == 0 and p.avoid == frozenset()
    assert p.adult == taste.ADULT_SEEDS and p.adult_motion == taste.ADULT_MOTION_SEEDS


def test_adult_queries_floor_their_sources_to_the_adult_lane_in_create():
    assert taste.adult_query("dark humour reaction gif") and not taste.adult_query("undark humourless")
    assert create.adult_topic({"topic_hint": "dark humour meme"})
    assert create.adult_topic({"topic_hint": "Adult Comedy reaction"})
    assert create.adult_topic({"topic_hint": "double meaning meme hindi"})
    assert create.adult_topic({"topic_hint": "dark memes"})  # the 18+ collection topics still count
    # ... and so do their GIF and video forms, so 18+ clips stay in the 18+ lane like 18+ stills (owner, 9 Dec)
    assert create.adult_topic({"topic_hint": "dirty jokes gifs"})
    assert create.adult_topic({"topic_hint": "Spicy  Memes  Videos"})
    assert create.adult_topic({"topic_hint": "adult humor gif"})
    assert not create.adult_topic({"topic_hint": "funny gifs"}) and not create.adult_topic({"topic_hint": "gifs"})
    assert not create.adult_topic({"topic_hint": "office memes india"})
    assert not create.adult_topic({"topic_hint": "savage reply meme"})  # savage alone can be a general sticker
    assert not create.adult_topic({})


# --------------------------------------------------------------------- store reads

def add_signal(store: LocalStore, n: int, *, analysis=None, status="used", category="office") -> dict:
    return store.insert_source({"sha256": f"{n:064x}", "storage_path": f"pinterest/{n}.jpg", "mime": "image/jpeg",
                                "bytes": 10, "site": "pinterest", "collector": "handnavigate",
                                "topic_hint": "office memes", "status": status, "category": category,
                                "mood": ["tired"], "analysis": analysis})


def test_build_learns_from_the_store(ctx, store):
    for n in (1, 2):
        add_signal(store, n, analysis={"topic": "monday office", "description": "never read"})
    p = taste.build(ctx)
    assert p.evidence == 2 and p.still[:2] == ("monday office meme", "office memes india")


def test_build_never_raises_when_the_store_cannot_answer(ctx, store, monkeypatch):
    messages: list[str] = []
    ctx.log = messages.append

    def down(*args, **kwargs):
        raise StoreError("store down")

    monkeypatch.setattr(store, "source_signals", down)
    monkeypatch.setattr(store, "published_stickers", down)
    p = taste.build(ctx)
    assert p.evidence == 0 and p.adult == taste.ADULT_SEEDS  # the seeds still apply
    assert any("no source signals" in m for m in messages) and any("no published stickers" in m for m in messages)

    class OlderStore:  # a store without the new read (e.g. a stub): no crash either
        def protected_people(self):
            return list(PROTECTED)

        def published_stickers(self, limit):
            return [sticker("salary day", category="office")]

    ctx.store, ctx._protected = OlderStore(), None
    assert taste.build(ctx).still[0].startswith("money ")  # the gap search for the pack this sticker files into


def test_local_source_signals_return_only_the_analysis_topic(store):
    add_signal(store, 1, analysis={"topic": "monday office", "description": "secret words"})
    add_signal(store, 2, analysis=None)
    add_signal(store, 3, analysis={"topic": 5})
    rows = store.source_signals(utcnow() - timedelta(days=1), 10)
    assert len(rows) == 3 and all("analysis" not in row for row in rows)
    assert sorted(str(row["topic"]) for row in rows) == ["None", "None", "monday office"]
    assert all(row["mood"] == ["tired"] and row["collector"] == "handnavigate" for row in rows)
    assert len(store.source_signals(utcnow() - timedelta(days=1), 2)) == 2
    assert store.source_signals(utcnow() + timedelta(days=1), 10) == []


def test_dry_run_reads_source_signals_from_the_real_store(tmp_path):
    inner = LocalStore(tmp_path / "db")
    add_signal(inner, 1, analysis={"topic": "monday office"})
    dry = DryRunStore(inner, tmp_path / "preview")
    since = utcnow() - timedelta(days=1)
    assert dry.source_signals(since, 10) == inner.source_signals(since, 10) and dry.source_signals(since, 10)


def test_supabase_source_signals_select_only_the_topic_out_of_the_analysis():
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, json=[{"id": "a", "status": "used", "topic": "monday office"}])

    store = SupabaseStore("https://project.supabase.co", "service-role-test-key",
                          transport=httpx.MockTransport(handler), sleep=lambda s: None)
    rows = store.source_signals(datetime(2026, 12, 1, tzinfo=UTC), 2500)
    assert rows == [{"id": "a", "status": "used", "topic": "monday office"}]
    query = seen[0].url.params
    assert seen[0].url.path == "/rest/v1/source_images"
    assert "topic:analysis->>topic" in query["select"]
    assert "analysis" not in query["select"].replace("topic:analysis->>topic", "")  # never the whole jsonb
    assert query["collected_at"].startswith("gte.2026-12-01") and query["order"] == "collected_at.desc,id.desc"
    assert (query["limit"], query["offset"]) == ("1000", "0")  # paged like every large read
    assert store.source_signals(datetime(2026, 12, 1, tzinfo=UTC), 0) == [] and len(seen) == 1
