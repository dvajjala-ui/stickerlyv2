"""Everyday Hindi words that only look like a listed word once repeated letters are folded, and the words a sticker's
public tags may hold (docs/CONTENT_POLICY.md)."""
from __future__ import annotations

import pytest
from conftest import make_analysis, policy
from test_create import add_analyzed_with_analysis
from test_metadata import GOOD, answer, client_with

from stickerworker.ai.metadata import new_tags, parse_metadata
from stickerworker.analysis import analysis_from_row, normalize_analysis
from stickerworker.lexicon import lexical_flags, public_words, without_gaali
from stickerworker.pipeline import create, details, metadata
from stickerworker.policy import screen_source
from stickerworker.settings import parse_settings


@pytest.mark.parametrize("line", [
    "chhod de yaar", "Chhod diya", "chhodna mat", "chhodu kya", "chhode na", "bus chhut gayi", "50% chhoot",
    "chot lag gayi", "chhuttiyan khatam", "Chuttiyaan!", "chuttiyon mein ghar", "pakki baat", "bacche ko sula do",
    "stubborn as a mule"])
def test_everyday_words_are_no_gaali_and_not_explicit(line):
    assert lexical_flags(line) == frozenset() and without_gaali(line) == line
    assert screen_source(make_analysis(text=line), (), policy()).allowed


@pytest.mark.parametrize("line, flag", [
    ("chod", "explicit"), ("chodna", "explicit"), ("chodu", "explicit"), ("choood", "explicit"), ("choot", "explicit"),
    ("chut", "explicit"), ("chutt", "explicit"), ("ch00t", "explicit"), ("ch*t", "explicit"),
    ("chhod chut", "explicit"),
    ("chutiya", "profanity"), ("chutiyon", "profanity"), ("chuttiya", "profanity"), ("chhutiya", "profanity"),
    ("chutiyan", "profanity"), ("behen chhod", "profanity"), ("madar chhod", "profanity"), ("behenchhod", "profanity"),
    ("paki", "slur"), ("paaki", "slur"), ("mulle", "slur"), ("sulla", "slur")])
def test_the_listed_words_and_their_disguises_still_count(line, flag):
    assert flag in lexical_flags(line)


def test_public_words_hold_nothing_explicit_no_slur_and_no_gaali():
    words = ["billi", "pussy", "wtf", "chutiya", "chhod", "kya bc", "nigga", "billi", "", None, "pussy cat", "gussa"]
    assert public_words(words) == ["billi", "chhod", "kya", "gussa"]
    assert public_words(["a", "b", "c"], 2) == ["a", "b"]
    given = {**make_analysis().to_json(), "tags": ["pussy", "cat", "billi", "cute", "soft", "aww"]}
    read = normalize_analysis(given, ["reactions"])
    assert list(read.tags) == ["cat", "billi", "cute", "soft", "aww"]


def test_tags_added_to_a_live_sticker_are_cleaned_with_the_old_ones():
    meta = parse_metadata('{"search_words": ["pussy", "billi"], "mood": ["pyaara"]}')
    assert new_tags(["cat", "pussy", "wtf"], meta) == ["cat", "billi", "pyaara"]


def test_a_reading_stored_from_outside_gives_a_new_sticker_clean_tags(ctx, store):
    source = add_analyzed_with_analysis(store, 1)
    reading = make_analysis(tags=("cat", "pussy", "chutiya", "billi", "gussa"), description="chutiya cat stares")
    stored = {**reading.to_json(), "metadata": {"by": "claude", "search_words": ["wtf", "aankhen", "chhod do"]}}
    store.update_source(source, {"analysis": stored})
    create.run(ctx, 1)
    made = [s for s in store.rows("stickers") if s["source_id"] == source]
    assert made
    for sticker in made:
        assert sticker["tags"][:3] == ["cat", "billi", "gussa"] and {"aankhen", "chhod do"} <= set(sticker["tags"])
        assert not {"pussy", "chutiya", "wtf"} & set(sticker["tags"])
        assert sticker["description"] == "cat stares"


# ------------------------------ no name is a search word (an actor, the person shown)
def test_search_words_name_neither_the_person_shown_nor_a_known_actor():
    words = ["gussa", "Raju Srivastav", "raju", "akshay kumar", "paresh rawal funny", "chutiya", "boss"]
    assert details.search_words(words, "Raju Srivastav") == ["gussa", "boss"]
    assert details.search_words(words, "") == ["gussa", "Raju Srivastav", "raju", "boss"]  # nobody knows him
    assert details.search_words(["a", "raju", "b", "c"], "", "Raju Srivastav", limit=2) == ["a", "b"]
    assert details.search_words(["ok", None, 7], None) == ["ok"]


def test_a_new_sticker_carries_no_name_and_the_reading_keeps_it(ctx, store):
    source = add_analyzed_with_analysis(store, 1)
    reading = make_analysis(tags=("gussa", "raju srivastav", "raju", "akshay kumar", "boss"), mood=("angry",),
                            public_figure="Raju Srivastav")
    stored = {**reading.to_json(), "metadata": {"search_words": ["paresh rawal", "office"]}}
    store.update_source(source, {"analysis": stored})
    create.run(ctx, 1)
    made = [s for s in store.rows("stickers") if s["source_id"] == source]
    assert made and all(s["tags"] == ["gussa", "boss", "angry", "office"] for s in made)
    # The safety rules (politics, protected people) read the full words, so the reading itself is left alone.
    assert "raju srivastav" in store.source(source)["analysis"]["tags"]


def test_new_metadata_takes_a_name_off_a_live_sticker(ctx):
    source = add_analyzed_with_analysis(ctx.store, 1)
    reading = make_analysis(tags=("gussa", "raju srivastav"), public_figure="Raju Srivastav")
    ctx.store.update_source(source, {"analysis": reading.to_json()})
    ctx.store.insert_sticker({"source_id": source, "recipe": "direct", "kind": "static", "rating": "general",
                              "category": "reactions", "caption": "hi", "file_path": "s.webp", "sha256": "a" * 64,
                              "bytes": 100, "status": "published",
                              "tags": ["purana", "raju srivastav", "akshay kumar"]})
    ctx.metadata = client_with(lambda request: answer(GOOD))
    ctx.settings = parse_settings({"metadata": {"enabled": True, "per_day": 60}})
    assert metadata.run(ctx)["stickers_tagged"] == 1
    tags = ctx.store.rows("stickers")[0]["tags"]
    assert "purana" in tags and "gussa" in tags and not {"raju srivastav", "akshay kumar"} & set(tags)
    assert "raju srivastav" in ctx.store.source(source)["tags"]

@pytest.mark.parametrize("word", ["lodey", "lawde", "lawdey", "lavde", "lavdey"])
def test_reaction_tag_excludes_alternate_spellings_of_lode(word):
    assert lexical_flags(word) == lexical_flags("lode")
    assert public_words([word, "gussa"]) == ["gussa"]


@pytest.mark.parametrize(("box", "full"), [
    ({"x": 0, "y": 0, "w": 1, "h": 0.5}, True),
    ({"x": 0.1, "y": 0, "w": 0.8, "h": 0.5}, False),
    ({"x": 0, "y": 0, "w": 1, "h": 0.62}, False),
])
def test_stored_reader_top_half_box_does_not_crop_the_sticker(box, full):
    row = {"analysis": {**make_analysis().to_json(), "crop": box}}
    assert analysis_from_row(row, ["reactions"]).crop.is_full is full
