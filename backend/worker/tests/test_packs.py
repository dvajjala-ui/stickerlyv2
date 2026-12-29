"""Building packs (owner decision 2026-12-09): stickers sorted by meta, public at 12, at most 15, then the next volume.

Kind and rating never mix, the AI namer is asked only when a pack goes public, the optional weekly release publishes
packs of at least `weekly_min` once per IST week, and trend-of-the-day packs are no longer made.
"""
from __future__ import annotations

import hashlib
import itertools
from datetime import UTC, datetime

import pytest
from samples import photo

from stickerworker.ai import FakeAI
from stickerworker.ai.base import AIUnavailable, PackName
from stickerworker.analysis import Crop
from stickerworker.config import Env
from stickerworker.imaging import compose
from stickerworker.imaging.encode import encode_static
from stickerworker.imaging.validate import inspect_tray
from stickerworker.pipeline import packs, theme_gaps
from stickerworker.pipeline.context import Context
from stickerworker.settings import parse_settings
from stickerworker.store import LocalStore
from stickerworker.timeutil import IST

_counter = itertools.count()
WEBP = encode_static(compose.direct(photo(seed=9), Crop()).image)


def add_sticker(store, *, category="office", kind="static", rating="general", quality=7, status="published",
                tags=("office", "boss"), caption=None, trend_id=None, source_id=None, recipe="caption", topic=None,
                language=None, phash=None, size_bytes=None):
    n = next(_counter)
    sticker_id = f"00000000-0000-4000-8000-{n:012d}"
    store.upload("stickers", f"{sticker_id}.webp", WEBP, "image/webp")
    return store.insert_sticker({
        "id": sticker_id, "source_id": source_id, "recipe": recipe, "kind": kind, "rating": rating,
        "category": category, "topic": topic, "language": language, "phash": phash,
        "caption": f"Reply {n}" if caption is None else caption, "tags": list(tags), "emojis": [],
        "file_path": f"{sticker_id}.webp",
        "sha256": hashlib.sha256(sticker_id.encode()).hexdigest(),
        "bytes": len(WEBP) if size_bytes is None else size_bytes, "quality": quality,
        "status": status, "trend_id": trend_id})


def add_source(store, *, mood=(), public_figure=None):
    n = next(_counter)
    return store.insert_source({"sha256": f"{n:064x}", "storage_path": f"sources/{n}.jpg", "mime": "image/jpeg",
                                "bytes": 1000, "site": "local", "status": "used", "mood": list(mood),
                                "public_figure": public_figure})


def pack_members(store):
    rows = store.db.execute("select p.id, p.kind, p.rating, p.category, s.kind, s.rating, s.category "
                            "from pack_items i join packs p on p.id = i.pack_id join stickers s on s.id = i.sticker_id")
    return rows.fetchall()


def member_ids(store, pack):
    return {item["sticker_id"] for item in store.pack_items([pack["id"]])}


# ------------------------------------------------------------------ 12 to go public, 15 at most, then a new volume
def test_a_building_pack_goes_public_at_12_takes_up_to_15_and_the_16th_opens_volume_2(ctx, store):
    for n in range(11):
        add_sticker(store, caption=f"Boss ka drama {n}")
    summary = packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["series"], pack["volume"], pack["status"], pack["sticker_count"]) == ("office", 1, "draft", 11)
    assert summary["packs_published"] == 0
    add_sticker(store, caption="Boss ka drama 11")
    assert packs.run(ctx)["packs_published"] == 1
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"]) == ("published", 12) and pack["published_at"]
    for n in range(12, 15):
        add_sticker(store, caption=f"Boss ka drama {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"]) == ("published", 15)  # a public pack keeps growing to 15
    sixteenth = add_sticker(store, caption="Boss ka drama 15")
    summary = packs.run(ctx)
    assert summary["packs_created"] == 1 and summary["series_added"] == 1
    first, second = sorted(store.packs(), key=lambda p: p["volume"])
    assert (first["id"], first["status"], first["sticker_count"]) == (pack["id"], "published", 15)
    assert (second["series"], second["volume"], second["status"]) == ("office", 2, "draft")
    assert second["title"] == "Office Ke Dukh Vol 2" and member_ids(store, second) == {sixteenth["id"]}


def test_many_similar_stickers_fill_volumes_of_15_and_only_full_enough_ones_go_public(ctx, store):
    for i in range(31):
        add_sticker(store, quality=5 + i % 5, caption=f"Boss ka drama {i}")
    summary = packs.run(ctx)
    series = sorted(store.packs(), key=lambda p: p["volume"])
    assert [p["volume"] for p in series] == [1, 2, 3]
    assert [p["sticker_count"] for p in series] == [15, 15, 1]
    assert [p["status"] for p in series] == ["published", "published", "draft"]
    assert series[0]["title"] == "Office Ke Dukh" and series[1]["title"] == "Office Ke Dukh Vol 2"
    assert summary["series_added"] == 31 and summary["packs_created"] == 3 and summary["packs_published"] == 2
    for pack in series:  # cover = best quality member, with a valid tray
        members = store.rows("stickers", "id in (select sticker_id from pack_items where pack_id = ?)", (pack["id"],))
        best = max(m["quality"] for m in members)
        assert pack["cover_sticker_id"] in {m["id"] for m in members if m["quality"] == best}
        assert inspect_tray(store.download("stickers", f"trays/{pack['id']}.png")) == ()


def test_publish_at_and_max_size_come_from_settings(ctx, store):
    ctx.settings = parse_settings({"packs": {"publish_at": 5, "max_size": 6}})
    for n in range(7):
        add_sticker(store, caption=f"Boss ka drama {n}")
    packs.run(ctx)
    first, second = sorted(store.packs(), key=lambda p: p["volume"])
    assert (first["status"], first["sticker_count"]) == ("published", 6)
    assert (second["status"], second["sticker_count"]) == ("draft", 1)


def test_small_groups_stay_draft(ctx, store):
    add_sticker(store, category="festivals")
    add_sticker(store, category="festivals")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "draft" and pack["sticker_count"] == 2


def test_kinds_and_ratings_never_mix(ctx, store):
    for kind, rating in itertools.product(("static", "animated"), ("general", "adult")):
        for n in range(4):
            add_sticker(store, kind=kind, rating=rating, caption=f"Boss {kind} {rating} {n}")
    packs.run(ctx)
    assert len(store.packs()) == 4
    for _, p_kind, p_rating, _, s_kind, s_rating, _ in pack_members(store):
        assert (p_kind, p_rating) == (s_kind, s_rating)
    titles = {(p["kind"], p["rating"]): p["title"] for p in store.packs()}
    assert titles == {("static", "general"): "Office Ke Dukh", ("animated", "general"): "Office Ke Dukh (Moving)",
                      ("static", "adult"): "18+ Office Ke Dukh", ("animated", "adult"): "18+ Office Ke Dukh (Moving)"}


def test_a_full_volume_of_one_rating_never_spills_into_the_other(ctx, store):
    general = [add_sticker(store, caption=f"Boss ka drama {n}") for n in range(15)]
    adult = add_sticker(store, rating="adult", caption="Boss ka drama 18+")
    packs.run(ctx)
    by_rating = {p["rating"]: p for p in store.packs()}
    assert member_ids(store, by_rating["general"]) == {s["id"] for s in general}
    assert member_ids(store, by_rating["adult"]) == {adult["id"]} and by_rating["adult"]["volume"] == 1


# ------------------------------------------------------------------ what makes stickers similar
def test_series_are_grouped_by_reaction_not_just_category(ctx, store):
    # One category ("funny"), two situations: two coherent packs, not one "Meme Mania".
    for n in range(12):
        add_sticker(store, category="funny", tags=("office", "boss"), caption=f"Boss ka drama {n}")
    for n in range(12):
        add_sticker(store, category="funny", tags=("chai", "charcha"), caption=f"Chai break {n}")
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs()}
    assert set(by_series) == {"office", "chai"}
    office, chai = by_series["office"], by_series["chai"]
    assert (office["title"], office["status"], office["sticker_count"]) == ("Office Ke Dukh", "published", 12)
    assert (chai["title"], chai["status"], chai["sticker_count"]) == ("Chai Pe Charcha", "published", 12)


def test_the_topic_words_name_the_situation(ctx, store):
    for n in range(12):
        add_sticker(store, category="memes", topic="monday office", tags=("misc",), caption=f"Line {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["series"], pack["title"], pack["status"]) == ("office", "Office Ke Dukh", "published")


def test_free_topic_and_mood_words_never_open_packs_of_their_own(ctx, store):
    # The live catalogue on 9 Dec: every picture carries its own topic and mood words, so filing packs under them
    # made one pack per word and none filled. Words that name no situation or feeling now share the category's pack.
    for n, word in enumerate(("scenic", "cinematic", "pastel", "violetish", "glossy", "foggy", "grainy", "tiny",
                              "loud", "minty", "rusty", "sunny")):
        add_sticker(store, category="memes", source_id=add_source(store, mood=[word])["id"], tags=("misc",),
                    topic=f"thing number {n}", caption=f"Line {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["series"], pack["status"], pack["sticker_count"]) == ("category:memes", "published", 12)


def test_mood_words_fold_into_a_few_feelings(ctx, store):
    def from_mood(*mood):
        return add_sticker(store, category="memes", source_id=add_source(store, mood=list(mood))["id"],
                           tags=("misc",), caption=f"Line {next(_counter)}")

    shocked = [from_mood("Shocked"), from_mood("disbelieving"), from_mood("funny", "surprised"),
               from_mood("mildly stunned")]
    smug = [from_mood("smug"), from_mood("sassy", "funny")]
    deadpan = from_mood("deadpan")
    plain = from_mood("funny")  # every meme's mood: it says nothing, so the sticker goes to its category's pack
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs()}
    assert set(by_series) == {"shocked", "savage", "unimpressed", "category:memes"}
    assert member_ids(store, by_series["shocked"]) == {s["id"] for s in shocked}
    assert member_ids(store, by_series["savage"]) == {s["id"] for s in smug}
    assert member_ids(store, by_series["unimpressed"]) == {deadpan["id"]}
    assert member_ids(store, by_series["category:memes"]) == {plain["id"]}
    assert (by_series["shocked"]["title"], by_series["savage"]["title"], by_series["unimpressed"]["title"]) == (
        "Shock Laga", "Savage Replies", "Bas Kar Bhai")


def test_a_situation_beats_a_feeling(ctx, store):
    office = add_sticker(store, source_id=add_source(store, mood=["shocked"])["id"], caption="Boss ka drama")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["series"] == "office" and member_ids(store, pack) == {office["id"]}


def test_a_shared_mood_does_not_join_stickers_about_different_situations(ctx, store):
    office = add_sticker(store, source_id=add_source(store, mood=["smug"])["id"], caption="Boss ka drama")
    chai = add_sticker(store, source_id=add_source(store, mood=["smug"])["id"], tags=("chai",), caption="Chai time")
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs()}
    assert member_ids(store, by_series["office"]) == {office["id"]}
    assert member_ids(store, by_series["chai"]) == {chai["id"]}


def test_packs_follow_the_theme_not_the_template_or_the_face(ctx, store):
    # One meme template with a new joke, and one famous face in two situations: each sticker goes to its own theme.
    # A pack built around a real person's face is a personality-rights risk, and a template pack drifts from its name.
    template = add_sticker(store, source_id=add_source(store)["id"], phash="f0f0f0f0f0f0f0f0", caption="Boss")
    again = add_sticker(store, source_id=add_source(store)["id"], phash="f0f0f0f0f0f0f0f3", tags=("cricket",),
                        caption="Last ball")
    face = add_sticker(store, source_id=add_source(store, public_figure="Babu Bhaiya")["id"], tags=("chai",),
                       caption="Chai lao")
    same_face = add_sticker(store, source_id=add_source(store, public_figure=" babu  BHAIYA ")["id"],
                            tags=("money",), caption="Paisa hi paisa")
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs()}
    assert set(by_series) == {"office", "cricket", "chai", "money"}
    assert member_ids(store, by_series["office"]) == {template["id"]}
    assert member_ids(store, by_series["cricket"]) == {again["id"]}
    assert member_ids(store, by_series["chai"]) == {face["id"]}
    assert member_ids(store, by_series["money"]) == {same_face["id"]}


def test_shared_mood_words_do_not_pull_a_sticker_out_of_its_theme(ctx, store):
    # Two category packs, each sharing a free mood word with a third sticker of another category: it goes to its own.
    add_sticker(store, category="movies", source_id=add_source(store, mood=["scenic"])["id"], tags=("misc",),
                caption="Haan ji", language="hi")
    add_sticker(store, category="songs", source_id=add_source(store, mood=["cinematic"])["id"], tags=("misc",),
                caption="Sure", language="en")
    both = add_sticker(store, category="funny", source_id=add_source(store, mood=["scenic", "cinematic"])["id"],
                       tags=("misc",), caption="Okay then", language="en")
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs()}
    assert set(by_series) == {"category:movies", "category:songs", "category:funny"}
    assert member_ids(store, by_series["category:funny"]) == {both["id"]}


def test_stickers_with_only_a_category_still_get_a_pack(ctx, store):
    # Every sticker is used: without a reaction, mood or topic it is filed under its category.
    for n in range(12):
        add_sticker(store, category="movies", tags=("filmy",), caption=f"Arre waah {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["series"], pack["title"], pack["status"], pack["sticker_count"]) == (
        "category:movies", "Filmy Dialogues", "published", 12)


def test_a_pack_takes_one_sticker_per_source_file_and_caption(ctx, store):
    original = add_sticker(store, source_id="one-source", caption="Arey waah!")
    same_source = add_sticker(store, source_id="one-source", caption="Different caption, same image")
    same_caption = add_sticker(store, caption="AREY waah.")
    for n in range(10):
        add_sticker(store, caption=f"Unique {n}")
    summary = packs.run(ctx)
    (draft,) = store.packs()
    assert draft["status"] == "draft" and draft["sticker_count"] == 11
    assert summary["waiting_for_next_volume"] == 2
    add_sticker(store, caption="One more")
    packs.run(ctx)
    (published,) = store.packs()
    assert published["id"] == draft["id"] and published["status"] == "published"
    members = member_ids(store, published)
    assert original["id"] in members and not members & {same_source["id"], same_caption["id"]}
    # The two that waited join the series' next volume once this one is full.
    for n in range(3):
        add_sticker(store, caption=f"Last {n}")
    packs.run(ctx)
    packs.run(ctx)
    second = next(p for p in store.packs() if p["volume"] == 2)
    assert member_ids(store, second) == {same_source["id"], same_caption["id"]}


def test_prefers_the_stronger_render_of_the_same_scene(ctx, store):
    weak = add_sticker(store, source_id="scene-1", quality=3, caption="Same scene, weak render")
    strong = add_sticker(store, source_id="scene-1", quality=9, caption="Same scene, crisp render")
    for n in range(7):
        add_sticker(store, caption=f"Filler {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    members = member_ids(store, pack)
    assert strong["id"] in members and weak["id"] not in members  # same source: the stronger render wins


def test_distinct_reaction_intents_are_spread_across_the_pack(ctx, store):
    monday = [add_sticker(store, tags=("office", "monday"), quality=9, caption=f"Monday pain {n}")["id"]
              for n in range(3)]
    for n in range(3):
        add_sticker(store, tags=("office", "deadline"), quality=9, caption=f"Deadline dread {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    order = [i["sticker_id"] for i in sorted(store.pack_items([pack["id"]]), key=lambda i: i["position"])]
    first_two = {"monday" if sid in monday else "deadline" for sid in order[:2]}
    assert first_two == {"monday", "deadline"}  # distinct intents before repeating one


# ------------------------------------------------------------------ names
def test_the_namer_is_asked_only_when_a_pack_goes_public(ctx, store, monkeypatch):
    asked = []

    def namer(request):
        asked.append(request)
        return PackName("Boss Ka Tamasha", "Har din naya drama")

    monkeypatch.setattr(ctx.ai, "name_pack", namer)
    captions = [f"Boss ne {n} baar bola" for n in range(16)]
    for caption in captions[:11]:
        add_sticker(store, category="funny", caption=caption)
    packs.run(ctx)
    (pack,) = store.packs()
    assert asked == [] and (pack["title"], pack["status"]) == ("Office Ke Dukh", "draft")
    add_sticker(store, category="funny", caption=captions[11])
    packs.run(ctx)
    (pack,) = store.packs()
    assert len(asked) == 1 and (pack["title"], pack["status"]) == ("Boss Ka Tamasha", "published")
    assert pack["description"] == "Har din naya drama" and pack["category"] == "funny"
    assert asked[0].category == "office" and asked[0].samples and set(asked[0].samples) <= set(captions)
    for caption in captions[12:]:  # grow the public pack to 15 and open volume 2
        add_sticker(store, category="funny", caption=caption)
    packs.run(ctx)
    assert len(asked) == 1 and len(store.packs()) == 2


def test_a_pack_back_from_draft_keeps_its_public_title(ctx, store, monkeypatch):
    stickers = [add_sticker(store, caption=f"Boss ka drama {n}") for n in range(12)]
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("Boss Ka Tamasha", "Har din naya drama"))
    packs.run(ctx)
    for sticker in stickers[:10]:
        store.take_down(sticker["id"], "report")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"]) == ("draft", 2)  # below WhatsApp's minimum of 3
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("Naya Naam Yahan", "Kuch aur"))
    for n in range(10):
        add_sticker(store, caption=f"Phir se drama {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"], pack["title"]) == ("published", 12, "Boss Ka Tamasha")


@pytest.mark.parametrize("answer", [
    PackName("", "", coherent=False), PackName("Funny Memes", "desc"), PackName("Best Office Pack", "desc"),
    PackName("Reaction", "desc"), PackName("Ek Bahut Lamba Naam Jo Kabhi Khatam Nahi Hota", "desc"),
    AIUnavailable("namer down")], ids=["refused", "generic", "generic-pack", "one-word", "too-long", "down"])
def test_a_refused_failed_or_misshapen_name_keeps_the_building_title(ctx, store, monkeypatch, answer):
    def namer(request):
        if isinstance(answer, Exception):
            raise answer
        return answer

    monkeypatch.setattr(ctx.ai, "name_pack", namer)
    for n in range(12):
        add_sticker(store, topic="monday office", tags=("misc",), caption=f"Line {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["series"], pack["status"]) == ("office", "published")  # it still goes public
    assert pack["title"] == "Office Ke Dukh"


def test_an_adult_pack_title_always_carries_18_plus(ctx, store, monkeypatch):
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("Boss Ka Tamasha", "Har din naya drama"))
    for n in range(12):
        add_sticker(store, rating="adult", caption=f"Boss ka drama {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["title"], pack["status"]) == ("18+ Boss Ka Tamasha", "published")


def test_an_unsafe_topic_never_becomes_a_pack_title(ctx, store):
    ctx.ai = None  # offline: the building title is the one that goes public
    for n in range(12):
        add_sticker(store, topic="sexy boss", tags=("misc",), caption=f"Line {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["series"] == "category:office" and pack["status"] == "published"
    assert "sexy" not in pack["title"].lower() and pack["title"] == "Office Ke Dukh"


# ------------------------------------------------------------------ weekly release
class Clock:
    def __init__(self, moment: datetime) -> None:
        self.moment = moment

    def __call__(self) -> datetime:
        return self.moment


def ist(*parts: int) -> datetime:
    return datetime(*parts, tzinfo=IST).astimezone(UTC)


def test_the_weekly_release_publishes_packs_of_weekly_min_once_per_ist_week(tmp_path):
    clock = Clock(ist(2026, 12, 8, 10))  # a Tuesday
    store = LocalStore(tmp_path / "weekly", now=clock)
    ctx = Context(store=store, settings=parse_settings({"packs": {"weekly": True, "weekly_min": 6}}),
                  env=Env(out_dir=tmp_path / "weekly"), ai=FakeAI(store.log_ai_call), now=clock,
                  log=lambda message: None)
    for n in range(7):
        add_sticker(store, caption=f"Boss ka drama {n}")
    for n in range(5):
        add_sticker(store, tags=("chai",), caption=f"Chai break {n}")
    summary = packs.run(ctx)  # the first run with weekly on is that week's release
    assert summary["weekly_release"] is True and summary["packs_released_weekly"] == 1
    status = {p["series"]: p["status"] for p in store.packs()}
    assert status == {"office": "published", "chai": "draft"}  # 7 >= weekly_min 6; 5 is not
    # Later that week chai reaches 6, but this week's release has run.
    clock.moment = ist(2026, 12, 12, 23, 59)  # Saturday night
    add_sticker(store, tags=("chai",), caption="Chai break 5")
    summary = packs.run(ctx)
    assert "weekly_release" not in summary and summary["packs_published"] == 0
    # Sunday 00:00 IST starts a new week: its first run releases chai, a second run that week releases nothing.
    clock.moment = ist(2026, 12, 13, 0, 5)
    summary = packs.run(ctx)
    assert summary["weekly_release"] is True and summary["packs_released_weekly"] == 1
    assert {p["series"]: p["status"] for p in store.packs()}["chai"] == "published"
    clock.moment = ist(2026, 12, 16, 9)
    assert "weekly_release" not in packs.run(ctx)
    assert [r["stage"] for r in store.rows("worker_runs")] == ["packs_weekly", "packs_weekly"]


def test_weekly_release_is_off_by_default(ctx, store):
    for n in range(11):
        add_sticker(store, caption=f"Boss ka drama {n}")
    summary = packs.run(ctx)
    assert "weekly_release" not in summary and summary["packs_published"] == 0
    assert store.rows("worker_runs") == []


# ------------------------------------------------------------------ upkeep
def test_old_mood_and_topic_drafts_are_archived_and_their_stickers_sorted_again(ctx, store):
    shocked = [add_sticker(store, category="memes", source_id=add_source(store, mood=[mood])["id"], tags=("misc",),
                           caption=f"Kya {n}") for n, mood in enumerate(("disbelieving", "stunned", "shocked", "omg"))]
    old_mood = store.insert_pack({"slug": "mood-disbelieving", "title": "Disbelieving Wali Feeling", "kind": "static",
                                  "series": "mood:disbelieving", "category": "memes"})
    old_topic = store.insert_pack({"slug": "topic-shocking-news", "title": "Shocking News Ki Baat", "kind": "static",
                                   "series": "topic:shocking-news", "category": "memes"})
    store.add_pack_items([{"pack_id": old_mood["id"], "sticker_id": s["id"], "position": i}
                          for i, s in enumerate(shocked[:2])])
    store.add_pack_items([{"pack_id": old_topic["id"], "sticker_id": s["id"], "position": i}
                          for i, s in enumerate(shocked[2:])])
    # A pack that was public once keeps its series and its stickers, whatever it is filed under.
    kept = [add_sticker(store, category="memes", tags=("misc",), caption=f"Purana {n}") for n in range(3)]
    public = store.insert_pack({"slug": "topic-old-news", "title": "Old News", "kind": "static", "category": "memes",
                                "series": "topic:old-news", "status": "draft", "published_at": "2026-12-01T00:00:00Z"})
    store.add_pack_items([{"pack_id": public["id"], "sticker_id": s["id"], "position": i} for i, s in enumerate(kept)])
    summary = packs.run(ctx)
    assert (summary["drafts_retired"], summary["stickers_resorted"]) == (2, 4)
    by_id = {p["id"]: p for p in store.packs()}
    assert {by_id[old_mood["id"]]["status"], by_id[old_topic["id"]]["status"]} == {"archived"}
    assert member_ids(store, by_id[old_mood["id"]]) == set() == member_ids(store, by_id[old_topic["id"]])
    (theme,) = [p for p in store.packs() if p["series"] == "shocked"]
    assert member_ids(store, theme) == {s["id"] for s in shocked} and theme["status"] == "draft"
    assert member_ids(store, by_id[public["id"]]) == {s["id"] for s in kept}
    again = packs.run(ctx)
    assert "drafts_retired" not in again and again["series_added"] == 0


def test_a_series_draft_an_editor_named_is_never_emptied_or_archived(ctx, store):
    # The admin's pack editor takes any series key of a-z, 0-9 and "-" ("office-pain" is its own example). Only the
    # worker's own series (themes, categories, and the retired mood: and topic: words) are re-sorted.
    picked = [add_sticker(store, category="memes", source_id=add_source(store, mood=["shocked"])["id"], tags=("misc",),
                          caption=f"Haath se chuna {n}") for n in range(3)]
    mine = store.insert_pack({"slug": "office-pain", "title": "Office Pain", "kind": "static", "series": "office-pain",
                              "category": "memes"})
    store.add_pack_items([{"pack_id": mine["id"], "sticker_id": s["id"], "position": i} for i, s in enumerate(picked)])
    summary = packs.run(ctx)
    assert "drafts_retired" not in summary
    (kept,) = [p for p in store.packs() if p["id"] == mine["id"]]
    assert kept["status"] == "draft" and member_ids(store, kept) == {s["id"] for s in picked}


def test_drafts_that_never_went_public_follow_todays_themes(ctx, store):
    office = add_sticker(store, category="memes", caption="Boss ka drama")
    shocked = add_sticker(store, category="memes", source_id=add_source(store, mood=["shocked"])["id"],
                          tags=("misc",), caption="Kya")
    draft = store.insert_pack({"slug": "office-draft", "title": "Office Ki Naa", "kind": "static", "series": "office",
                               "category": "memes"})
    store.add_pack_items([{"pack_id": draft["id"], "sticker_id": s["id"], "position": i}
                          for i, s in enumerate((office, shocked))])
    # The same mix in a pack that was public once stays exactly as it is.
    old_office = add_sticker(store, category="memes", caption="Boss phir se")
    old_shocked = add_sticker(store, category="memes", source_id=add_source(store, mood=["stunned"])["id"],
                              tags=("misc",), caption="Arre")
    once = store.insert_pack({"slug": "office-once", "title": "Office Ke Dukh Vol 2", "kind": "static",
                              "series": "office", "volume": 2, "category": "memes",
                              "published_at": "2026-12-01T00:00:00Z"})
    store.add_pack_items([{"pack_id": once["id"], "sticker_id": s["id"], "position": i}
                          for i, s in enumerate((old_office, old_shocked))])
    summary = packs.run(ctx)
    assert summary["stickers_resorted"] == 1 and summary["drafts_retired"] == 0
    by_id = {p["id"]: p for p in store.packs()}
    assert by_id[draft["id"]]["status"] == "draft" and member_ids(store, by_id[draft["id"]]) == {office["id"]}
    assert member_ids(store, by_id[once["id"]]) == {old_office["id"], old_shocked["id"]}
    (feeling,) = [p for p in store.packs() if p["series"] == "shocked"]
    assert member_ids(store, feeling) == {shocked["id"]}
    again = packs.run(ctx)
    assert "stickers_resorted" not in again and again["series_added"] == 0 and again["packs_updated"] == 0


def test_compose_is_idempotent(ctx, store):
    for n in range(12):
        add_sticker(store, caption=f"Boss ka drama {n}")
    packs.run(ctx)
    versions = {p["id"]: p["version"] for p in store.packs()}
    again = packs.run(ctx)
    assert again["series_added"] == 0 and again["packs_created"] == 0 and again["packs_updated"] == 0
    assert {p["id"]: p["version"] for p in store.packs()} == versions


def test_taken_down_stickers_are_pruned_and_versions_bump(ctx, store):
    stickers = [add_sticker(store) for _ in range(4)]
    packs.run(ctx)
    (pack,) = store.packs()
    store.take_down(stickers[0]["id"], "copyright")
    packs.run(ctx)
    (after,) = store.packs()
    assert after["sticker_count"] == 3 and after["version"] > pack["version"]
    assert stickers[0]["id"] not in member_ids(store, after)


def test_a_public_pack_below_whatsapps_minimum_goes_back_to_draft(ctx, store):
    stickers = [add_sticker(store, caption=f"Boss ka drama {n}") for n in range(12)]
    packs.run(ctx)
    for sticker in stickers[:9]:
        store.take_down(sticker["id"], "report")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"]) == ("published", 3)  # still a valid WhatsApp pack
    store.take_down(stickers[9]["id"], "report")
    packs.run(ctx)
    (pack,) = store.packs()
    assert (pack["status"], pack["sticker_count"]) == ("draft", 2)


def test_report_hidden_packs_are_left_alone_and_hidden_stickers_leave_packs(ctx, store):
    """Community moderation: a pack the reports hid is frozen (never grown, pruned or republished by compose);
    a sticker the reports hid is not public, so it leaves its pack like any unpublished sticker."""
    first = [add_sticker(store, caption=f"Boss ka drama {n}") for n in range(12)]
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "published"
    store.update_pack(pack["id"], {"status": "hidden"})          # what the reports trigger does in Postgres
    store.update_sticker(first[0]["id"], {"status": "hidden"})
    for n in range(4):
        add_sticker(store, caption=f"Naya drama {n}")
    packs.run(ctx)
    hidden = next(p for p in store.packs() if p["id"] == pack["id"])
    assert hidden["status"] == "hidden" and member_ids(store, hidden) == {s["id"] for s in first}
    (fresh,) = [p for p in store.packs() if p["id"] != pack["id"]]
    assert fresh["volume"] == 2 and fresh["status"] == "draft" and fresh["sticker_count"] == 4
    store.update_pack(pack["id"], {"status": "published"})       # an admin restores it
    packs.run(ctx)
    restored = next(p for p in store.packs() if p["id"] == pack["id"])
    assert restored["status"] == "published" and first[0]["id"] not in member_ids(store, restored)


def test_positions_stay_unique_after_pruning(ctx, store):
    stickers = [add_sticker(store) for _ in range(5)]
    packs.run(ctx)
    store.take_down(stickers[1]["id"], "report")
    add_sticker(store)
    packs.run(ctx)
    (pack,) = store.packs()
    positions = [item["position"] for item in store.pack_items([pack["id"]])]
    assert len(positions) == len(set(positions)) == 5


def test_unpublished_stickers_are_never_packed_or_counted(ctx, store):
    for n in range(11):
        add_sticker(store, category="festivals", caption=f"Diwali {n}")
    held = add_sticker(store, category="festivals", status="held", caption="Held by an older run")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "draft" and pack["sticker_count"] == 11 and held["id"] not in member_ids(store, pack)
    store.update_sticker(held["id"], {"status": "published"})  # an admin publishes it
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "published" and pack["sticker_count"] == 12


def test_trend_packs_are_no_longer_made_and_old_daily_drafts_never_publish(ctx, store):
    store.upsert_trends([{"title": "World Cup Final", "keywords": ["world cup"], "source": "owner", "score": 5.0,
                          "category": "trending"}])
    (trend,) = store.rows("trends")
    members = [add_sticker(store, tags=("cricket",), caption=f"Cup {n}", trend_id=trend["id"]) for n in range(12)]
    store.db.execute("insert into packs (id, slug, title, kind, rating, category, pack_type, series, status, "
                     "created_at, updated_at) values ('old-daily', 'old-daily', 'Trending: World Cup Final', "
                     "'static', 'general', 'trending', 'daily', ?, 'draft', ?, ?)",
                     (f"trend-{trend['id']}", "2026-12-01", "2026-12-01"))
    for i, sticker in enumerate(members[:6]):
        store.db.execute("insert into pack_items values ('old-daily', ?, ?, '2026-12-01')", (sticker["id"], i))
    store.db.commit()
    packs.run(ctx)
    daily = [p for p in store.packs() if p["pack_type"] == "daily"]
    assert [(p["id"], p["status"]) for p in daily] == [("old-daily", "draft")]
    (series,) = [p for p in store.packs() if p["pack_type"] == "series"]
    assert (series["series"], series["status"], series["sticker_count"]) == ("cricket", "published", 12)


# ------------------------------------------------------------------ curated themes
def test_oversize_sticker_stays_published_as_a_single_without_entering_packs(ctx, store):
    oversized = add_sticker(store, caption="Big surprise", size_bytes=100_001)
    eligible = add_sticker(store, caption="Surprise again", size_bytes=100_000)
    ctx.settings = parse_settings({"pack_themes": [{
        "id": "office-reactions", "category": "office", "title": "Office Reactions",
        "reactions": [["Surprise"]],
    }]})
    packs.run(ctx)
    (pack,) = store.packs()
    assert member_ids(store, pack) == {eligible["id"]}
    assert store.sticker(oversized["id"])["status"] == "published"


def test_reaction_theme_fills_distinct_slots_from_catalog_and_reports_gaps(ctx, store):
    laugh = add_sticker(store, category="baby", caption="Too funny")
    surprise = add_sticker(store, category="baby", tags=("funny",), caption="Big surprise", quality=9)
    cheer = add_sticker(store, category="baby", tags=("well done",), caption="Yay")
    add_sticker(store, category="baby", rating="adult", caption="Sleepy")
    add_sticker(store, category="baby", status="held", caption="Sleepy")
    add_sticker(store, category="office", caption="Sleepy")
    ctx.settings = parse_settings({"pack_themes": [{
        "id": "playful-reactions", "category": "baby", "title": "Playful Reactions",
        "reactions": [["Laugh", "funny"], ["Surprise"], ["Cheer", "well done"], ["Sleepy"]],
    }]})

    result = packs.run(ctx)
    (pack,) = [row for row in store.packs() if row["series"] == "theme:playful-reactions"]
    assert [item["sticker_id"] for item in store.pack_items([pack["id"]])] == [
        laugh["id"], surprise["id"], cheer["id"],
    ]
    assert result["theme_reaction_gaps"]["playful-reactions:static"] == ["Sleepy"]
    assert packs.run(ctx)["packs_updated"] == 0


def test_theme_uses_only_published_distinct_members_and_separates_formats(ctx, store):
    source_id = "00000000-0000-4000-8000-000000010000"
    first = add_sticker(store, category="baby", source_id=source_id, caption="Wah bhai!")
    same_source = add_sticker(store, category="baby", source_id=source_id, caption="Yay")
    same_caption = add_sticker(store, category="baby", caption="wah  bhai.")
    static_ids = [first["id"], *(add_sticker(store, category="baby", caption=f"Reply {n}")["id"] for n in range(11))]
    animated_ids = [add_sticker(store, category="baby", kind="animated", caption=f"Loop {n}")["id"] for n in range(7)]
    wrong_category = add_sticker(store, caption="Cute kids")
    adult = add_sticker(store, category="baby", rating="adult", caption="Separate lane")
    held = add_sticker(store, category="baby", status="held", caption="Held by an older run")
    effect = add_sticker(store, category="baby", kind="animated", recipe="motion", caption="Zoom")
    unlisted = add_sticker(store, category="baby", caption="Not in the theme")
    theme = {"id": "cute-kids", "category": "baby", "title": "Cute Kids", "sticker_ids": [
        *static_ids, *animated_ids, same_source["id"], same_caption["id"], wrong_category["id"], adult["id"],
        held["id"], effect["id"],
    ]}
    store.set_setting("pack_themes", [theme])
    ctx.settings = parse_settings(store.load_settings())
    assert packs.run(ctx)["themed_added"] == 19
    curated = {row["kind"]: row for row in store.packs() if row["series"] == "theme:cute-kids"}
    assert curated["static"]["title"] == "Cute Kids" and curated["static"]["status"] == "published"  # 12
    assert curated["animated"]["title"] == "Cute Kids Animated" and curated["animated"]["status"] == "draft"  # 7
    for kind, expected in (("static", static_ids), ("animated", animated_ids)):
        assert [item["sticker_id"] for item in store.pack_items([curated[kind]["id"]])] == expected
    assert store.sticker(unlisted["id"])["status"] == "published"
    assert all(item["sticker_id"] != unlisted["id"] for item in store.pack_items([p["id"] for p in store.packs()]))
    assert packs.run(ctx)["packs_updated"] == 0
    unchanged_version = curated["static"]["version"]
    theme["sticker_ids"] = [*reversed(static_ids), *animated_ids]
    ctx.settings = parse_settings({"pack_themes": [theme]})
    packs.run(ctx)
    assert [item["sticker_id"] for item in store.pack_items([curated["static"]["id"]])] == list(reversed(static_ids))
    assert next(p for p in store.packs() if p["id"] == curated["static"]["id"])["version"] > unchanged_version
    assert packs.run(ctx)["packs_updated"] == 0


def test_theme_caps_at_15_refills_and_demotes_the_same_pack_after_takedowns(ctx, store, monkeypatch):
    ids = [add_sticker(store, category="songs", caption=f"Song reply {n}")["id"] for n in range(16)]
    theme = {"id": "old-school-music", "category": "songs", "title": "Old School Music", "sticker_ids": ids}
    ctx.settings = parse_settings({"pack_themes": [theme]})
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["sticker_count"] == 15 and pack["status"] == "published"
    snapshot = store.published_stickers()
    store.take_down(ids[0], "creator request")
    with monkeypatch.context() as m:
        m.setattr(store, "published_stickers", lambda: snapshot)
        packs.run(ctx)
    (refilled,) = store.packs()
    assert (refilled["id"], refilled["status"], refilled["sticker_count"]) == (pack["id"], "published", 15)
    remaining = member_ids(store, refilled)
    assert ids[0] not in remaining and ids[-1] in remaining
    assert refilled["version"] > pack["version"]
    for sid in ids[1:14]:
        store.take_down(sid, "creator request")
    packs.run(ctx)
    (demoted,) = store.packs()
    assert (demoted["id"], demoted["status"], demoted["sticker_count"]) == (pack["id"], "draft", 2)
    assert packs.run(ctx)["packs_updated"] == 0


def test_community_sticker_does_not_join_an_editorial_series(ctx, store):
    community = add_sticker(store, caption="Boss ka drama from a community artist")
    store.update_sticker(community["id"], {"credit": {"site": "community", "author": "creator"}})
    editorial = add_sticker(store, caption="Boss ka drama from the factory")
    packs.run(ctx)
    (pack,) = store.packs()
    assert member_ids(store, pack) == {editorial["id"]}


def test_series_does_not_readd_an_admin_removed_member(ctx, store):
    removed = add_sticker(store, caption="Boss ka drama 1")
    kept = add_sticker(store, caption="Boss ka drama 2")
    packs.run(ctx)
    (pack,) = store.packs()
    store.remove_pack_items(pack["id"], [removed["id"]])
    store.db.execute("insert into pack_item_removals values (?, ?)", (pack["id"], removed["id"]))
    add_sticker(store, caption="Boss ka drama 3")
    packs.run(ctx)
    assert removed["id"] not in member_ids(store, pack)
    assert kept["id"] in member_ids(store, pack)


def test_reaction_theme_and_preview_skip_a_removed_sticker(ctx, store):
    removed = add_sticker(store, caption="Surprise", quality=10)
    replacement = add_sticker(store, caption="What a surprise", quality=7)
    ctx.settings = parse_settings({"pack_themes": [{
        "id": "office-reactions", "category": "office", "title": "Office Reactions",
        "reactions": [["Surprise"]],
    }]})
    packs.run(ctx)
    (pack,) = store.packs()
    assert member_ids(store, pack) == {removed["id"]}
    store.remove_pack_items(pack["id"], [removed["id"]])
    store.db.execute("insert into pack_item_removals values (?, ?)", (pack["id"], removed["id"]))
    first, _ = theme_gaps.current_coverage(store, ctx.settings.pack_themes, ctx.settings.packs.max_size)
    assert first.covered == (("Surprise", replacement["id"]),)
    packs.run(ctx)
    assert member_ids(store, pack) == {replacement["id"]}
