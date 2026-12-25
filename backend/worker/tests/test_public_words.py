"""Everyday Hindi words that only look like a listed word once repeated letters are folded, and the words a sticker's
public tags may hold (docs/CONTENT_POLICY.md)."""
from __future__ import annotations

import pytest
from conftest import make_analysis, policy
from test_create import add_analyzed_with_analysis

from stickerworker.ai.metadata import new_tags, parse_metadata
from stickerworker.analysis import normalize_analysis
from stickerworker.lexicon import lexical_flags, public_words, without_gaali
from stickerworker.pipeline import create
from stickerworker.policy import screen_source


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
