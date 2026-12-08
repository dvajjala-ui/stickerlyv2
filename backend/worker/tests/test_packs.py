"""Pack composition: 12 cap, series publish at 8, growing volumes, no kind/rating mixing, trends."""
from __future__ import annotations

import hashlib
import itertools

import pytest
from samples import photo

from stickerworker.ai.base import PackName
from stickerworker.analysis import Crop
from stickerworker.imaging import compose
from stickerworker.imaging.encode import encode_static
from stickerworker.imaging.validate import inspect_tray
from stickerworker.pipeline import packs
from stickerworker.settings import parse_settings

_counter = itertools.count()
WEBP = encode_static(compose.direct(photo(seed=9), Crop()).image)


def add_sticker(store, *, category="office", kind="static", rating="general", quality=7, status="published",
                tags=("office", "boss"), caption=None, trend_id=None, source_id=None, recipe="caption", topic=None):
    n = next(_counter)
    sticker_id = f"00000000-0000-4000-8000-{n:012d}"
    store.upload("stickers", f"{sticker_id}.webp", WEBP, "image/webp")
    return store.insert_sticker({
        "id": sticker_id, "source_id": source_id, "recipe": recipe, "kind": kind, "rating": rating,
        "category": category, "topic": topic,
        "caption": f"Reply {n}" if caption is None else caption, "tags": list(tags), "emojis": [],
        "file_path": f"{sticker_id}.webp",
        "sha256": hashlib.sha256(sticker_id.encode()).hexdigest(), "bytes": len(WEBP), "quality": quality,
        "status": status, "trend_id": trend_id})


def pack_members(store):
    rows = store.db.execute("select p.id, p.kind, p.rating, p.category, s.kind, s.rating, s.category "
                            "from pack_items i join packs p on p.id = i.pack_id join stickers s on s.id = i.sticker_id")
    return rows.fetchall()


def test_series_grow_to_12_then_open_new_volumes(ctx, store):
    for i in range(65):
        add_sticker(store, quality=5 + i % 5)
    summary = packs.run(ctx)
    series = sorted((p for p in store.packs() if p["pack_type"] == "series"), key=lambda p: p["volume"])
    assert [p["volume"] for p in series] == [1, 2, 3, 4, 5, 6]
    assert [p["sticker_count"] for p in series] == [12, 12, 12, 12, 12, 5]
    assert series[0]["title"] == "Office Ke Dukh" and series[1]["title"] == "Office Ke Dukh Vol 2"
    # Sets of 8-12: full volumes publish, the 5-sticker remainder stays a draft until it reaches 8.
    assert [p["status"] for p in series] == ["published"] * 5 + ["draft"]
    assert all(p["published_at"] for p in series[:5])
    assert summary["series_added"] == 65 and summary["packs_created"] == 6
    for pack in series:  # cover = best quality member
        members = store.rows("stickers", "id in (select sticker_id from pack_items where pack_id = ?)", (pack["id"],))
        assert pack["cover_sticker_id"] in {m["id"] for m in members if m["quality"] == max(x["quality"]
                                                                                             for x in members)}
        assert inspect_tray(store.download("stickers", f"trays/{pack['id']}.png")) == ()


def test_a_topic_forms_its_own_specifically_named_pack(ctx, store):
    # Owner 2026-12-03: a specific topic groups first and names the pack after the situation, not the category.
    for _ in range(8):
        add_sticker(store, topic="monday office", tags=("office", "monday"))
    packs.run(ctx)
    series = [p for p in store.packs() if p["pack_type"] == "series"]
    assert len(series) == 1
    assert series[0]["series"] == "topic:monday-office"
    assert series[0]["title"] == "Monday Office Wali Feeling"   # situation + Hinglish tail, not "Office Ke Dukh"
    assert series[0]["status"] == "published"


def test_an_unsafe_topic_never_becomes_a_published_pack_title(ctx, store):
    # The topic name is model-derived, so it must be screened like any published title. An unsafe topic must not
    # reach Discover on the offline / no-text-budget path (which returns the fallback name unscreened).
    ctx.ai = None  # force the fallback-name path, where the topic title would otherwise publish unscreened
    for _ in range(8):
        add_sticker(store, topic="sexy boss", tags=("office", "boss"))
    packs.run(ctx)
    series = [p for p in store.packs() if p["pack_type"] == "series"]
    if series:  # if it grouped at all, the title must not be the unsafe topic
        assert "sexy" not in series[0]["title"].lower()


def test_an_incoherent_bucket_is_refused_and_its_members_stay_in_the_pool(ctx, store, monkeypatch):
    # The namer is the coherence check: if the members do not share one situation, no pack is built.
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("", "", coherent=False))
    for n in range(8):
        add_sticker(store, topic="random stuff", tags=("misc",), caption=f"Line {n}")
    summary = packs.run(ctx)
    assert summary["series_added"] == 0 and summary["packs_created"] == 0
    # Once the namer accepts the group (better members, or a re-grouping), the same stickers form a pack.
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("Random Stuff Ka Scene", "Yahi bhejo"))
    assert packs.run(ctx)["series_added"] == 8


@pytest.mark.parametrize("ai_title", ["Funny Memes", "Best Office Pack", "Reaction",
                                      "Ek Bahut Lamba Naam Jo Kabhi Khatam Nahi Hota"])
def test_a_generic_or_misshapen_ai_title_falls_back_to_the_topic_name(ctx, store, monkeypatch, ai_title):
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName(ai_title, "desc"))
    for _ in range(8):
        add_sticker(store, topic="monday office", tags=("office", "monday"))
    packs.run(ctx)
    (series,) = [p for p in store.packs() if p["pack_type"] == "series"]
    assert series["title"] == "Monday Office Wali Feeling"


def test_a_good_ai_title_is_kept(ctx, store, monkeypatch):
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: PackName("Monday Ka Matam", "Hafte ki shuruaat"))
    for _ in range(8):
        add_sticker(store, topic="monday office", tags=("office", "monday"))
    packs.run(ctx)
    (series,) = [p for p in store.packs() if p["pack_type"] == "series"]
    assert series["title"] == "Monday Ka Matam"


def test_category_only_stickers_do_not_form_a_generic_pack(ctx, store):
    # No topic and no reaction bucket -> only the bare category is left, which is not pack-worthy.
    for _ in range(10):
        add_sticker(store, category="movies", tags=("filmy",), caption="Arre waah")
    summary = packs.run(ctx)
    assert summary["series_added"] == 0
    assert [p for p in store.packs() if p["pack_type"] == "series"] == []


def test_series_min_setting_controls_when_a_pack_publishes(ctx, store):
    ctx.settings = parse_settings({"packs": {"series_min": 6}})
    for _ in range(6):
        add_sticker(store, topic="chai break", tags=("chai",))
    packs.run(ctx)
    series = [p for p in store.packs() if p["pack_type"] == "series"]
    assert series and series[0]["status"] == "published"   # 6 >= the lowered series_min
    assert series[0]["sticker_count"] == 6


def test_never_mixes_kind_or_rating(ctx, store):
    for kind, rating in itertools.product(("static", "animated"), ("general", "adult")):
        for _ in range(4):
            add_sticker(store, kind=kind, rating=rating)
    packs.run(ctx)
    assert len(store.packs()) == 4
    for _, p_kind, p_rating, p_cat, s_kind, s_rating, s_cat in pack_members(store):
        assert (p_kind, p_rating, p_cat) == (s_kind, s_rating, s_cat)
    adult = [p for p in store.packs() if p["rating"] == "adult"]
    assert all(p["title"].startswith("18+") for p in adult)


def test_compose_is_idempotent(ctx, store):
    for _ in range(5):
        add_sticker(store)
    packs.run(ctx)
    versions = {p["id"]: p["version"] for p in store.packs()}
    again = packs.run(ctx)
    assert again["series_added"] == 0 and again["packs_created"] == 0 and again["packs_updated"] == 0
    assert {p["id"]: p["version"] for p in store.packs()} == versions


def test_a_single_sticker_waits_for_a_second_before_the_namer_is_asked(ctx, store, monkeypatch):
    # 8 Dec live pass: the namer refused every one-sticker group, a wasted call each pass.
    asked = []
    original = ctx.ai.name_pack
    monkeypatch.setattr(ctx.ai, "name_pack", lambda request: asked.append(request.samples) or original(request))
    add_sticker(store, topic="drifting car", tags=("car",), caption="Left exit 12")
    summary = packs.run(ctx)
    assert asked == [] and summary["packs_created"] == 0 and store.packs() == []
    add_sticker(store, topic="drifting car", tags=("car",), caption="Exit mat chhodna")
    summary = packs.run(ctx)
    assert len(asked) == 1 and summary["packs_created"] == 1 and summary["series_added"] == 2


def test_small_groups_stay_draft(ctx, store):
    add_sticker(store, category="festivals")
    add_sticker(store, category="festivals")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "draft" and pack["sticker_count"] == 2


def test_taken_down_stickers_are_pruned_and_versions_bump(ctx, store):
    stickers = [add_sticker(store) for _ in range(4)]
    packs.run(ctx)
    (pack,) = store.packs()
    store.take_down(stickers[0]["id"], "copyright")
    packs.run(ctx)
    (after,) = store.packs()
    assert after["sticker_count"] == 3 and after["version"] > pack["version"]
    remaining = {i["sticker_id"] for i in store.pack_items([after["id"]])}
    assert stickers[0]["id"] not in remaining


def test_report_hidden_packs_are_left_alone_and_hidden_stickers_leave_packs(ctx, store):
    """Community moderation: a pack the reports hid is frozen (never grown, pruned or republished by compose);
    a sticker the reports hid is not public, so it leaves its pack like any unpublished sticker."""
    first = [add_sticker(store) for _ in range(8)]
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "published"
    store.update_pack(pack["id"], {"status": "hidden"})          # what the reports trigger does in Postgres
    store.update_sticker(first[0]["id"], {"status": "hidden"})
    for _ in range(4):
        add_sticker(store)
    packs.run(ctx)
    hidden = next(p for p in store.packs() if p["id"] == pack["id"])
    assert hidden["status"] == "hidden"
    assert {i["sticker_id"] for i in store.pack_items([pack["id"]])} == {s["id"] for s in first}
    (fresh,) = [p for p in store.packs() if p["id"] != pack["id"]]
    assert fresh["volume"] == 2 and fresh["status"] == "draft" and fresh["sticker_count"] == 4
    store.update_pack(pack["id"], {"status": "published"})       # an admin restores it
    packs.run(ctx)
    restored = next(p for p in store.packs() if p["id"] == pack["id"])
    assert restored["status"] == "published"
    assert first[0]["id"] not in {i["sticker_id"] for i in store.pack_items([pack["id"]])}


def test_positions_stay_unique_after_pruning(ctx, store):
    stickers = [add_sticker(store) for _ in range(5)]
    packs.run(ctx)
    store.take_down(stickers[1]["id"], "report")
    add_sticker(store)
    packs.run(ctx)
    (pack,) = store.packs()
    positions = [item["position"] for item in store.pack_items([pack["id"]])]
    assert len(positions) == len(set(positions)) == 5


def test_held_stickers_are_never_packed_or_counted_towards_the_series_minimum(ctx, store):
    for _ in range(7):
        add_sticker(store, category="festivals")
    held = add_sticker(store, category="festivals", status="held")
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "draft" and pack["sticker_count"] == 7
    assert held["id"] not in {i["sticker_id"] for i in store.pack_items([pack["id"]])}
    store.update_sticker(held["id"], {"status": "published"})  # an admin approves it
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["status"] == "published" and pack["sticker_count"] == 8


def test_daily_trend_pack_needs_six_specific_matches(ctx, store):
    store.upsert_trends([{"title": "World Cup Final", "keywords": ["world cup", "cricket", "final"],
                          "source": "owner", "score": 5.0, "category": "trending"}])
    unrelated = add_sticker(store, tags=("cricket", "final"), caption="School cricket final")
    for n in range(5):
        add_sticker(store, tags=("World Cup!", "cricket", "final"), caption=f"Reaction {n}")
    add_sticker(store, tags=("World Cup!",), caption="REACTION 0!")
    packs.run(ctx)
    assert not [p for p in store.packs() if p["pack_type"] == "daily"]
    (trend,) = store.rows("trends")
    add_sticker(store, caption="Dil toot gaya", trend_id=trend["id"])
    packs.run(ctx)
    (daily,) = [p for p in store.packs() if p["pack_type"] == "daily"]
    assert daily["sticker_count"] == 6 and daily["status"] == "published"
    assert daily["title"].startswith("Trending: World Cup Final")
    assert all(item["sticker_id"] != unrelated["id"] for item in store.pack_items([daily["id"]]))


def test_automatic_series_counts_distinct_sources_and_captions(ctx, store):
    original = add_sticker(store, source_id="one-source", caption="Arey waah!")
    add_sticker(store, source_id="one-source", caption="Different caption, same image")
    add_sticker(store, caption="AREY waah.")
    for n in range(6):
        add_sticker(store, caption=f"Unique {n}")
    packs.run(ctx)
    (draft,) = store.packs()
    assert draft["status"] == "draft" and draft["sticker_count"] == 7
    add_sticker(store, caption="One more")
    packs.run(ctx)
    (published,) = store.packs()
    assert published["id"] == draft["id"] and published["status"] == "published"
    assert any(i["sticker_id"] == original["id"] for i in store.pack_items([draft["id"]]))


def test_theme_uses_only_approved_distinct_members_and_separates_formats(ctx, store):
    source_id = "00000000-0000-4000-8000-000000010000"
    first = add_sticker(store, category="baby", source_id=source_id, caption="Wah bhai!")
    same_source = add_sticker(store, category="baby", source_id=source_id, caption="Yay")
    same_caption = add_sticker(store, category="baby", caption="wah  bhai.")
    static_ids = [first["id"], *(add_sticker(store, category="baby", caption=f"Reply {n}")["id"] for n in range(7))]
    animated_ids = [add_sticker(store, category="baby", kind="animated", caption=f"Loop {n}")["id"] for n in range(7)]
    wrong_category = add_sticker(store, caption="Cute kids")
    adult = add_sticker(store, category="baby", rating="adult", caption="Separate lane")
    held = add_sticker(store, category="baby", status="held", caption="Pending review")
    effect = add_sticker(store, category="baby", kind="animated", recipe="motion", caption="Zoom")
    unapproved = add_sticker(store, category="baby", caption="Unreviewed")
    theme = {"id": "cute-kids", "category": "baby", "title": "Cute Kids", "sticker_ids": [
        *static_ids, *animated_ids, same_source["id"], same_caption["id"], wrong_category["id"], adult["id"],
        held["id"], effect["id"],
    ]}
    store.set_setting("pack_themes", [theme])
    ctx.settings = parse_settings(store.load_settings())
    assert packs.run(ctx)["themed_added"] == 15
    curated = {row["kind"]: row for row in store.packs() if row["series"] == "theme:cute-kids"}
    assert curated["static"]["title"] == "Cute Kids" and curated["static"]["status"] == "published"
    assert curated["animated"]["title"] == "Cute Kids Animated" and curated["animated"]["status"] == "draft"
    for kind, expected in (("static", static_ids), ("animated", animated_ids)):
        assert [item["sticker_id"] for item in store.pack_items([curated[kind]["id"]])] == expected
    assert store.sticker(unapproved["id"])["status"] == "published"
    assert all(item["sticker_id"] != unapproved["id"] for item in store.pack_items([p["id"] for p in store.packs()]))
    assert packs.run(ctx)["packs_updated"] == 0
    unchanged_version = next(p for p in store.packs() if p["kind"] == "static")["version"]
    theme["sticker_ids"] = [*reversed(static_ids), *animated_ids]
    ctx.settings = parse_settings({"pack_themes": [theme]})
    packs.run(ctx)
    assert [item["sticker_id"] for item in store.pack_items([curated["static"]["id"]])] == list(reversed(static_ids))
    assert next(p for p in store.packs() if p["kind"] == "static")["version"] > unchanged_version
    assert packs.run(ctx)["packs_updated"] == 0


def test_theme_refills_and_demotes_the_same_pack_after_takedowns(ctx, store, monkeypatch):
    ids = [add_sticker(store, category="songs", caption=f"Song reply {n}")["id"] for n in range(13)]
    theme = {"id": "old-school-music", "category": "songs", "title": "Old School Music", "sticker_ids": ids}
    ctx.settings = parse_settings({"pack_themes": [theme]})
    packs.run(ctx)
    (pack,) = store.packs()
    assert pack["sticker_count"] == 12 and pack["status"] == "published"
    snapshot = store.published_stickers()
    store.take_down(ids[0], "creator request")
    with monkeypatch.context() as m:
        m.setattr(store, "published_stickers", lambda: snapshot)
        packs.run(ctx)
    (refilled,) = store.packs()
    assert (refilled["id"], refilled["status"], refilled["sticker_count"]) == (pack["id"], "published", 12)
    remaining = {item["sticker_id"] for item in store.pack_items([pack["id"]])}
    assert ids[0] not in remaining and ids[-1] in remaining
    assert refilled["version"] > pack["version"]
    for sid in ids[1:6]:
        store.take_down(sid, "creator request")
    packs.run(ctx)
    (demoted,) = store.packs()
    assert (demoted["id"], demoted["status"], demoted["sticker_count"]) == (pack["id"], "draft", 7)
    assert packs.run(ctx)["packs_updated"] == 0


def test_series_are_grouped_by_theme_not_just_category(ctx, store):
    # One category ("funny"), two reaction themes -> two coherent packs, not one "Meme Mania".
    for n in range(8):
        add_sticker(store, category="funny", tags=("office", "boss"), caption=f"Boss ka drama {n}")
    for n in range(8):
        add_sticker(store, category="funny", tags=("chai", "charcha"), caption=f"Chai break {n}")
    packs.run(ctx)
    by_series = {p["series"]: p for p in store.packs() if p["pack_type"] == "series"}
    assert set(by_series) == {"office", "chai"}
    assert by_series["office"]["title"] == "Office Ke Dukh" and by_series["office"]["status"] == "published"
    assert by_series["chai"]["title"] == "Chai Pe Charcha" and by_series["chai"]["status"] == "published"
    assert by_series["office"]["sticker_count"] == 8 and by_series["chai"]["sticker_count"] == 8


def test_prefers_the_stronger_render_of_the_same_scene(ctx, store):
    weak = add_sticker(store, source_id="scene-1", quality=3, caption="Same scene, weak render")
    strong = add_sticker(store, source_id="scene-1", quality=9, caption="Same scene, crisp render")
    for n in range(7):
        add_sticker(store, caption=f"Filler {n}")
    packs.run(ctx)
    (pack,) = store.packs()
    members = {i["sticker_id"] for i in store.pack_items([pack["id"]])}
    assert strong["id"] in members and weak["id"] not in members  # same source: the stronger render wins


def test_distinct_reaction_intents_are_spread_across_the_pack(ctx, store):
    monday = [add_sticker(store, tags=("office", "monday"), quality=9, caption=f"Monday pain {n}")["id"]
              for n in range(3)]
    deadline = [add_sticker(store, tags=("office", "deadline"), quality=9, caption=f"Deadline dread {n}")["id"]
                for n in range(3)]
    packs.run(ctx)
    (pack,) = store.packs()
    order = [i["sticker_id"] for i in sorted(store.pack_items([pack["id"]]), key=lambda i: i["position"])]
    first_two = {"monday" if sid in monday else "deadline" for sid in order[:2]}
    assert first_two == {"monday", "deadline"}  # distinct intents before repeating one


def test_series_are_named_from_their_actual_members(ctx, store, monkeypatch):
    captured = []
    original = ctx.ai.name_pack

    def spy(request):
        captured.append(request)
        return original(request)

    monkeypatch.setattr(ctx.ai, "name_pack", spy)
    captions = [f"Boss ne {n} baar bola" for n in range(8)]
    for caption in captions:
        add_sticker(store, category="funny", tags=("office", "boss"), caption=caption)
    packs.run(ctx)
    assert captured and captured[0].category == "office"  # named by theme bucket
    passed = set().union(*(set(r.samples) for r in captured))
    assert passed & set(captions)  # real member captions, not whole-category templates


def test_stale_or_lookalike_daily_drafts_never_publish(ctx, store):
    # Old daily drafts (from loose trend matching) once republished all at once and flooded Discover.
    store.upsert_trends([{"title": "World Cup Final", "keywords": ["world cup"], "source": "owner", "score": 5.0,
                          "category": "trending"},
                         {"title": "World Cup Parade", "keywords": ["world cup"], "source": "owner", "score": 4.0,
                          "category": "trending"}])
    final, parade = sorted(store.rows("trends"), key=lambda t: t["title"])
    members = [add_sticker(store, caption=f"Cup {n}", trend_id=final["id"]) for n in range(6)]
    packs.run(ctx)
    (first,) = [p for p in store.packs() if p["pack_type"] == "daily"]
    assert first["status"] == "published"

    # A second trend whose pack would reuse the same stickers stays a draft.
    for sticker in members:
        store.db.execute("update stickers set trend_id = ? where id = ?", (parade["id"], sticker["id"]))
    store.db.commit()
    store.db.execute("insert into packs (id, slug, title, kind, rating, category, pack_type, series, status, "
                     "created_at, updated_at) values ('lookalike', 'lookalike', 'Parade', 'static', 'general', "
                     "'trending', 'daily', ?, 'draft', ?, ?)", (f"trend-{parade['id']}", "2026-12-01", "2026-12-01"))
    for i, sticker in enumerate(members):
        store.db.execute("insert into pack_items values ('lookalike', ?, ?, '2026-12-01')", (sticker["id"], i))
    store.db.commit()
    summary = packs.run(ctx)
    assert summary["daily_held"] >= 1
    assert {p["id"]: p["status"] for p in store.packs()}["lookalike"] == "draft"

    # A daily draft whose trend is no longer active stays a draft.
    store.db.execute("update packs set status = 'draft' where id = ?", (first["id"],))
    store.db.execute("update trends set active = 0")
    store.db.commit()
    packs.run(ctx)
    assert {p["id"]: p["status"] for p in store.packs()}[first["id"]] == "draft"
