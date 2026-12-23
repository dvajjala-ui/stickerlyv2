"""Film, line and song details (owner, 23 Dec 2026): read off the picture only, never an actor, bounded, and packs of
one film that never move a sticker out of a public pack. No test reaches Wikidata or a model."""
from __future__ import annotations

import dataclasses
import json
from datetime import UTC, datetime, timedelta

import httpx
import pytest
from conftest import make_analysis
from test_create import add_analyzed_with_analysis
from test_metadata import GOOD, answer, client_with
from test_packs import add_source, add_sticker, member_ids

from stickerworker import cli
from stickerworker.ai.metadata import Metadata, decade, messages, parse_metadata, short_quote, song_title
from stickerworker.pipeline import details, packs
from stickerworker.pipeline import metadata as stage
from stickerworker.settings import Film, parse_settings
from stickerworker.store import DryRunStore, StoreError, SupabaseStore
from stickerworker.titles import API, TitleChecker, candidates, choose, user_agent

FILM = {"film": "Hera Pheri", "dialogue": "Yeh Baburao ka style hai", "song": "unknown", "era": "2000",
        "confidence": {"film": 0.95, "dialogue": 0.9, "song": 0, "era": 0.85}}


def film_answer(**changes) -> str:
    return json.dumps({**json.loads(GOOD), **FILM, **changes})


def with_film(ctx, **switches):
    ctx.settings = dataclasses.replace(ctx.settings, film=Film(**{"fields": True, **switches}))
    return ctx


def analysis_with(meta: dict | None = None, **fields) -> dict:
    read = parse_metadata(film_answer()).to_json()
    return {**make_analysis(**fields).to_json(), "metadata": {**read, **(meta or {})}}


# ------------------------------------------------------------------ reading the model's answer
def test_film_line_and_decade_are_read_with_their_confidence():
    meta = parse_metadata(film_answer())
    assert (meta.film, meta.film_confidence) == ("Hera Pheri", 0.95)
    assert (meta.dialogue, meta.dialogue_confidence) == ("Yeh Baburao ka style hai", 0.9)
    assert (meta.era, meta.era_confidence) == ("2000s", 0.85)
    assert (meta.song, meta.song_confidence) == ("", 0.0)  # "unknown" is no song
    assert meta.to_json()["film"] == "Hera Pheri" and meta.to_json()["film_check"] == ""


def test_an_older_answer_without_the_new_keys_still_reads():
    meta = parse_metadata(GOOD)
    assert (meta.film, meta.dialogue, meta.song, meta.era) == ("", "", "", "")
    assert meta.film_confidence == 0.0


@pytest.mark.parametrize("value", ["unknown", "Unknown.", "N/A", "", None, 7, ["Hera Pheri"], "Bollywood movie",
                                   "x" * 61])
def test_no_film_is_read_as_no_film(value):
    meta = parse_metadata(film_answer(film=value))
    assert (meta.film, meta.film_confidence) == ("", 0.0)


@pytest.mark.parametrize("confidence", [None, "high", True, 1.5, -1, float("nan")])
def test_a_confidence_that_is_no_number_from_0_to_1_counts_as_none(confidence):
    assert parse_metadata(film_answer(confidence={"film": confidence})).film_confidence == 0.0


def test_lyrics_are_dropped_and_a_line_is_cut_to_a_short_quote():
    assert song_title("Chaiyya Chaiyya") == "Chaiyya Chaiyya"
    assert song_title("one two three four five six seven eight nine") == ""
    assert len(short_quote("shabd " * 40).split()) == 12
    assert len(short_quote("lambashabd" * 9 + " " + "aur" * 30)) <= 100


@pytest.mark.parametrize(("given", "read"), [("1990s", "1990s"), ("90's", "1990s"), ("1994", "1990s"), (2003, "2000s"),
                                             ("20s", "2020s"), ("2050s", ""), ("old", ""), (None, ""), (True, "")])
def test_decades(given, read):
    assert decade(given) == read


def test_the_model_is_told_to_say_unknown_and_to_name_no_actor():
    system = messages(b"x", {})[0]["content"]
    assert '"unknown"' in system and "Never guess" in system and "Never write an actor's" in system


# ------------------------------------------------------------------ what reaches a sticker
def test_details_take_only_what_is_sure_enough():
    found = details.details_of(analysis_with(text="Paisa hi paisa hoga"), rating="general")
    assert found["film"] == "Hera Pheri" and found["film_confidence"] == 0.95
    assert found["era"] == "2000s" and found["occasion"] == "monday" and found["reaction"] == "facepalm"
    assert found["picture_text"] == "Paisa hi paisa hoga" and "song" not in found
    unsure = details.details_of(analysis_with({"film_confidence": 0.79}), rating="general")
    assert "film" not in unsure and "film_confidence" not in unsure
    missing = details.details_of(analysis_with({"film_check": "missing"}), rating="general")
    assert "film" not in missing


def test_an_analysis_without_metadata_still_gives_its_words_and_situation():
    analysis = make_analysis(text="Kal aana @memepage", has_text=True,
                             reply_context="when someone asks for money").to_json()
    assert details.details_of(analysis, rating="general") == {
        "picture_text": "Kal aana", "situation": "when someone asks for money"}
    assert details.details_of(None, rating="general") == {}


def test_an_actor_is_never_a_film_a_line_or_a_search_word():
    for film in ("Paresh Rawal", "Best of Paresh Rawal", "akshay kumar"):
        assert "film" not in details.details_of(analysis_with({"film": film}), rating="general")
    # A person the first reading named, although no list knows him.
    named = analysis_with({"film": "Raju Srivastav", "situation": "when Raju Srivastav laughs"},
                          public_figure="Raju Srivastav")
    assert not {"film", "situation"} & details.details_of(named, rating="general").keys()
    meta = details.without_people(Metadata(search_words=("gussa", "raju", "raju srivastav"), film="Raju Srivastav",
                                           film_confidence=0.9), "Raju Srivastav")
    assert meta.search_words == ("gussa",) and (meta.film, meta.film_confidence) == ("", 0.0)


def test_the_word_and_protected_people_rules_run_over_the_new_fields():
    protected = ["Anil Kapoor"]
    assert "dialogue" not in details.details_of(analysis_with({"dialogue": "ekdum jhakaas"}), rating="general",
                                                protected=protected)
    rude = analysis_with({"dialogue": "tu chutiya hai"})
    assert "dialogue" not in details.details_of(rude, rating="general")
    # In the 18+ lane too: the gaali stays on the picture, never in a public or searchable field.
    assert "dialogue" not in details.details_of(rude, rating="adult")
    printed = details.details_of(analysis_with(text="Monday hai chu***a"), rating="adult")
    assert printed["picture_text"] == "Monday hai"
    assert "picture_text" not in details.details_of(analysis_with(text="ye chamar"), rating="adult")


def test_words_that_may_be_lyrics_are_cut_to_a_short_phrase():
    words = " ".join(f"shabd{n}" for n in range(30))
    assert len(details.details_of(analysis_with(text=words), rating="general")["picture_text"].split()) == 30
    song = analysis_with({"song": "Tere Naam", "song_confidence": 0.2}, text=words)
    assert len(details.details_of(song, rating="general")["picture_text"].split()) == 8


# ------------------------------------------------------------------ the metadata stage
def on(ctx, content: str, **switches):
    ctx.metadata = client_with(lambda request: answer(content))
    ctx.settings = parse_settings({"metadata": {"enabled": True}, "film": {"fields": True, **switches}})
    return ctx


def test_a_line_that_names_a_protected_person_hides_the_sticker(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 1)
    sticker = add_sticker(ctx.store, source_id=sid)
    summary = stage.run(on(ctx, film_answer(dialogue="Ekdum jhakaas")))
    assert summary["stickers_hidden"] == 1 and ctx.store.sticker(sticker["id"])["status"] == "hidden"
    assert "Anil Kapoor" in ctx.store.source(sid)["analysis"]["public_figure"]


def test_new_metadata_reopens_a_sticker_and_compose_fills_it(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 1)
    sticker = add_sticker(ctx.store, source_id=sid)
    packs.run(with_film(ctx))
    assert ctx.store.sticker(sticker["id"])["details_at"] and ctx.store.sticker(sticker["id"])["film"] is None
    stage.run(on(ctx, film_answer()))
    assert ctx.store.sticker(sticker["id"])["details_at"] is None
    assert packs.run(ctx)["stickers_detailed"] == 1
    row = ctx.store.sticker(sticker["id"])
    assert row["film"] == "Hera Pheri" and "Hera Pheri" in row["search_text"] and row["details_at"]
    assert "stickers_detailed" not in packs.run(ctx)


def test_nothing_is_written_while_the_columns_switch_is_off(ctx, monkeypatch):
    sid = add_analyzed_with_analysis(ctx.store, 1)
    add_sticker(ctx.store, source_id=sid)
    monkeypatch.setattr(ctx.store, "set_sticker_details", lambda *a: pytest.fail("the columns may not exist yet"))
    monkeypatch.setattr(ctx.store, "stickers_missing_details", lambda *a, **k: pytest.fail("nor may they be read"))
    monkeypatch.setattr(ctx.store, "set_sticker_tags", lambda *a: None)
    on(ctx, film_answer(), fields=False)
    assert stage.run(ctx)["enriched"] == 1
    packs.run(ctx)


# ------------------------------------------------------------------ Wikidata
def hit(id_, label, description, **extra):
    return {"id": id_, "label": label, "description": description, "match": {"text": label}, **extra}


HERA = {"search": [hit("Q5732486", "Hera Pheri", "2000 film by Priyadarshan"),
                   hit("Q5732479", "Hera Pheri", "1976 film directed by Prakash Mehra"),
                   hit("Q19844592", "Hera Pheri 3", "upcoming Indian Bollywood film")]}


def checker(store, body, seen, **kwargs):
    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return body if isinstance(body, httpx.Response) else httpx.Response(200, json=body)
    return TitleChecker(store, transport=httpx.MockTransport(handler), **kwargs)


def test_the_decade_tells_two_films_of_one_name_apart():
    found = candidates("film", "hera pheri", HERA)
    assert [c["year"] for c in found] == [2000, 1976]
    assert dataclasses.astuple(choose(found, "hera pheri", "2000s")) == ("found", "Hera Pheri", 2000, "Q5732486")
    assert dataclasses.astuple(choose(found, "hera pheri")) == ("found", "Hera Pheri", None, "")  # not guessed
    assert choose([], "Nope").status == "missing"


@pytest.mark.parametrize("description", ["Indian film actor", "Hindi film director and producer", "film festival",
                                         "soundtrack album of a film", "song from the film X", "village in India",
                                         None])
def test_a_person_or_an_event_is_not_a_film(description):
    assert candidates("film", "X", {"search": [hit("Q1", "X", description)]}) == []


def test_an_answer_is_kept_so_a_name_is_asked_about_once(store):
    seen: list[httpx.Request] = []
    now = [datetime(2026, 12, 24, tzinfo=UTC)]
    first = checker(store, HERA, seen, now=lambda: now[0])
    assert first.check("film", "Hera Pheri", "1970s").year == 1976
    assert first.check("film", "HERA  pheri", "2000s").year == 2000
    assert checker(store, HERA, seen, now=lambda: now[0]).check("film", "Hera Pheri").status == "found"
    assert len(seen) == 1
    now[0] += timedelta(days=91)
    first.check("film", "Hera Pheri")
    assert len(seen) == 2
    request = seen[0]
    assert str(request.url).startswith(API) and request.url.params["maxlag"] == "5"
    assert request.headers["user-agent"].startswith("StickerMetadataBot/1.0 httpx/")
    assert user_agent("https://example.org\r\n").startswith("StickerMetadataBot/1.0 (https://example.org) httpx/")


@pytest.mark.parametrize("body", [httpx.Response(429), httpx.Response(200, json={"error": {"code": "maxlag"}}),
                                  httpx.Response(200, content=b"<html>")])
def test_a_failure_turns_the_check_off_and_keeps_the_title(ctx, body):
    seen: list[httpx.Request] = []
    ctx.titles = checker(ctx.store, body, seen)
    for n in (1, 2):
        add_analyzed_with_analysis(ctx.store, n)
    assert stage.run(on(ctx, film_answer()))["enriched"] == 2
    assert len(seen) == 1  # not asked again this run
    meta = ctx.store.rows("source_images")[0]["analysis"]["metadata"]
    assert meta["film"] == "Hera Pheri" and meta["film_check"] == ""
    assert ctx.store.rows("title_checks") == []  # a failure is never kept as "no such film"


def test_the_per_run_cap_and_a_missing_table_do_not_stop_it(store, monkeypatch):
    def broken(*args):
        raise StoreError("no such table")
    monkeypatch.setattr(store, "title_check", broken)
    monkeypatch.setattr(store, "save_title_check", broken)
    seen: list[httpx.Request] = []
    title = checker(store, HERA, seen, per_run=1)
    assert title.check("film", "Hera Pheri").status == "found"
    assert title.check("film", "Other").status == "" and len(seen) == 1


def test_a_checked_title_is_stored_with_its_year_and_id(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 1)
    ctx.titles = checker(ctx.store, HERA, [])
    stage.run(on(ctx, film_answer(film="hera pheri")))
    meta = ctx.store.source(sid)["analysis"]["metadata"]
    assert (meta["film"], meta["film_year"], meta["film_id"], meta["film_check"]) == \
        ("Hera Pheri", 2000, "Q5732486", "found")


def test_the_check_is_off_by_default(ctx):
    from stickerworker.config import Env
    assert parse_settings({}).film == Film(False, False, False, 0.8)
    assert cli._titles(Env(), ctx.store, parse_settings({}), offline=False) is None
    assert cli._titles(Env(), ctx.store, parse_settings({"film": {"wikidata": True}}), offline=False) is not None
    assert parse_settings({"film": {"min_confidence": 0.1, "packs": "yes"}}).film == Film(min_confidence=0.5)


# ------------------------------------------------------------------ film packs
def film_sticker(store, film="Hera Pheri", confidence=0.9, **kwargs):
    row = add_sticker(store, **kwargs)
    store.set_sticker_details(row["id"], {"film": film, "film_confidence": confidence, "details_at": "2026-12-24"})
    return row["id"]


def by_series(store):
    return {(p["series"], p["kind"], p["rating"], p["volume"]): p for p in store.packs()}


def test_film_packs_are_off_by_default(ctx, store):
    for _ in range(12):
        film_sticker(store)
    packs.run(with_film(ctx))
    assert {p["series"] for p in store.packs()} == {"office"}


def test_a_film_pack_opens_only_when_it_can_go_public_and_keeps_its_name(ctx, store):
    ids = {film_sticker(store, film="hera pheri" if n == 0 else "Hera Pheri") for n in range(11)}
    packs.run(with_film(ctx, packs=True))
    assert {p["series"] for p in store.packs()} == {"office"}  # 11: they stay with their theme
    ids.add(film_sticker(store))
    summary = packs.run(ctx)  # the theme's draft never went public, so its stickers are free to move
    assert summary["film_stickers"] == 12
    pack = by_series(store)[("film:hera-pheri", "static", "general", 1)]
    assert (pack["title"], pack["film"], pack["status"]) == ("Hera Pheri reactions", "Hera Pheri", "published")
    assert "not an official pack" in pack["description"] and member_ids(store, pack) == ids
    before = store.packs()
    packs.run(ctx)
    assert [(p["id"], p["version"]) for p in store.packs()] == [(p["id"], p["version"]) for p in before]


def test_stickers_in_a_public_pack_are_never_moved(ctx, store):
    settled = {film_sticker(store) for _ in range(12)}
    packs.run(with_film(ctx))
    office = by_series(store)[("office", "static", "general", 1)]
    assert office["status"] == "published"
    for _ in range(12):
        film_sticker(store)
    packs.run(with_film(ctx, packs=True))
    assert settled <= member_ids(store, office)
    film = by_series(store)[("film:hera-pheri", "static", "general", 1)]
    assert film["status"] == "published" and not settled & member_ids(store, film)


def test_a_public_film_pack_fills_up_and_the_rest_go_to_their_theme(ctx, store):
    for _ in range(12):
        film_sticker(store)
    packs.run(with_film(ctx, packs=True))
    for _ in range(5):
        film_sticker(store)
    packs.run(ctx)
    packs.run(ctx)
    found = by_series(store)
    assert found[("film:hera-pheri", "static", "general", 1)]["sticker_count"] == 15
    assert found[("office", "static", "general", 1)]["sticker_count"] == 2
    assert ("film:hera-pheri", "static", "general", 2) not in found
    for _ in range(10):  # with the two that waited: a full second volume
        film_sticker(store)
    packs.run(ctx)
    second = by_series(store)[("film:hera-pheri", "static", "general", 2)]
    assert (second["title"], second["status"], second["sticker_count"]) == \
        ("Hera Pheri reactions Vol 2", "published", 12)


def test_film_packs_keep_kinds_and_ratings_apart(ctx, store):
    for _ in range(12):
        film_sticker(store)
        film_sticker(store, rating="adult")
        film_sticker(store, kind="animated")
    for _ in range(11):
        film_sticker(store, kind="animated", rating="adult")
    packs.run(with_film(ctx, packs=True))
    titles = {k[1:3]: p["title"] for k, p in by_series(store).items() if k[0] == "film:hera-pheri"}
    assert titles == {("static", "general"): "Hera Pheri reactions", ("static", "adult"): "18+ Hera Pheri reactions",
                      ("animated", "general"): "Hera Pheri reactions (Moving)"}
    for pack in store.packs():
        for sid in member_ids(store, pack):
            assert (store.sticker(sid)["kind"], store.sticker(sid)["rating"]) == (pack["kind"], pack["rating"])


def test_no_pack_for_an_actor_an_unsure_film_or_an_unreadable_title(ctx, store):
    source = add_source(store, public_figure="Raju Srivastav")
    for n in range(12):
        film_sticker(store, film="Akshay Kumar")
        film_sticker(store, confidence=0.6)
        film_sticker(store, film="हेरा फेरी")
        film_sticker(store, film="Raju Srivastav", source_id=source["id"], caption=f"alag {n}")
        film_sticker(store, film="Anil Kapoor Show")
    packs.run(with_film(ctx, packs=True))
    assert store.packs() and not [p for p in store.packs() if p["series"].startswith("film:")]


def test_an_admins_film_needs_no_confidence_and_an_editors_draft_is_left_alone(ctx, store):
    mine = store.insert_pack({"slug": "x", "title": "Mine", "kind": "static", "rating": "general", "category": "office",
                              "pack_type": "series", "series": "office-pain", "volume": 1, "status": "draft"})
    kept = film_sticker(store, confidence=None)
    store.add_pack_items([{"pack_id": mine["id"], "sticker_id": kept, "position": 0}])
    for _ in range(12):
        film_sticker(store, confidence=None)
    packs.run(with_film(ctx, packs=True))
    assert member_ids(store, mine) == {kept}
    assert by_series(store)[("film:hera-pheri", "static", "general", 1)]["sticker_count"] == 12


def test_a_failed_read_of_the_films_leaves_packing_as_it_was(ctx, store, monkeypatch):
    def broken(*args, **kwargs):
        raise StoreError("column stickers.film does not exist")
    for _ in range(12):
        film_sticker(store)
    for name in ("sticker_films", "stickers_missing_details"):
        monkeypatch.setattr(store, name, broken)
    packs.run(with_film(ctx, packs=True))
    assert {(p["series"], p["status"]) for p in store.packs()} == {("office", "published")}


# ------------------------------------------------------------------ the backfill
def backfill(store, capsys, *flags) -> dict:
    assert cli.main(["film-backfill", "--local", str(store.root), *flags]) == 0
    return json.loads(capsys.readouterr().out)


def test_the_backfill_only_counts_unless_told_to_write(store, capsys):
    source = add_source(store)
    store.update_source(source["id"], {"analysis": analysis_with(text="Paisa hi paisa hoga")})
    sticker = add_sticker(store, source_id=source["id"])
    add_sticker(store)  # no picture: nothing to fill from
    for flags in ((), ("--dry-run",)):
        report = backfill(store, capsys, *flags)
        assert report["dry_run"] is True and report["looked_at"] == 1 and report["films"] == {"Hera Pheri": 1}
        assert store.sticker(sticker["id"])["film"] is None and store.sticker(sticker["id"])["details_at"] is None
    assert cli.main(["film-backfill", "--local", str(store.root), "--apply"]) == 2  # the columns switch is off
    assert cli.main(["film-backfill", "--local", str(store.root), "--apply", "--dry-run"]) == 2
    capsys.readouterr()
    store.set_setting("film", {"fields": True})
    assert backfill(store, capsys, "--apply")["fields"]["film"] == 1
    row = store.sticker(sticker["id"])
    assert (row["film"], row["film_confidence"], row["picture_text"]) == ("Hera Pheri", 0.95, "Paisa hi paisa hoga")
    assert backfill(store, capsys, "--apply").get("looked_at", 0) == 0


def test_the_backfill_never_replaces_an_admins_value(ctx, store):
    source = add_source(store)
    store.update_source(source["id"], {"analysis": analysis_with()})
    sticker = add_sticker(store, source_id=source["id"])
    store.set_sticker_details(sticker["id"], {"film": "Phir Hera Pheri", "situation": "mine"})
    details.fill(with_film(ctx))
    row = store.sticker(sticker["id"])
    assert (row["film"], row["film_confidence"], row["situation"]) == ("Phir Hera Pheri", None, "mine")
    assert row["reaction"] == "facepalm"


def test_the_dry_run_works_before_the_migration_and_writes_nothing(tmp_path, ctx):
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        select = request.url.params.get("select", "")
        if "film" in select:
            return httpx.Response(400, json={"code": "42703", "message": "column stickers.film does not exist"})
        if request.url.path.endswith("/source_images"):
            return httpx.Response(200, json=[{"id": "s", "analysis": analysis_with(), "public_figure": None}])
        if request.url.path.endswith("/stickers"):
            return httpx.Response(200, json=[{"id": "a", "rating": "general", "source_id": "s"}])
        return httpx.Response(200, json=[])

    live = SupabaseStore("https://project.supabase.co", "k", transport=httpx.MockTransport(handler),
                         sleep=lambda s: None)
    ctx.store = DryRunStore(live, tmp_path)
    report = details.fill(ctx, dry_run=True)
    assert report["columns_missing"] == 1 and report["films"] == {"Hera Pheri": 1}
    assert {r.method for r in seen} == {"GET"}
