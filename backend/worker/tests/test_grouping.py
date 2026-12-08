"""Deterministic theme/reaction grouping used by the composer (grouping.py)."""
from __future__ import annotations

import pytest

from stickerworker.grouping import (
    BUCKET_BY_ID,
    BUCKETS,
    FEELINGS,
    group_key,
    intent_signature,
    is_specific_group,
    keyword_bucket,
    topic_key,
)


def sticker(**over):
    base = {"caption": "", "description": "", "tags": (), "category": "reactions", "kind": "static",
            "rating": "general", "quality": 7}
    return {**base, **over}


@pytest.mark.parametrize("fields, bucket", [
    ({"tags": ("boss", "monday", "office")}, "office"),
    ({"caption": "Chai pe charcha shuru", "tags": ("gossip",)}, "chai"),
    ({"tags": ("cricket", "wicket"), "caption": "Last ball pe six"}, "cricket"),
    ({"caption": "Breakup ke baad", "tags": ("crush", "dil")}, "relationship"),
    ({"tags": ("diwali", "celebration")}, "festival"),
    ({"caption": "Bhookh lagi hai", "tags": ("biryani", "foodie")}, "foodie"),
    ({"tags": ("salary", "emi"), "caption": "Month end broke"}, "money"),
    ({"tags": ("exam", "padhai", "result")}, "study"),
    ({"tags": ("roast", "aukaat"), "caption": "Tu reh gaya peeche"}, "savage"),
])
def test_keyword_buckets(fields, bucket):
    assert group_key(sticker(**fields)) == bucket
    assert BUCKET_BY_ID[bucket].title  # every bucket has a human title for naming


def test_unmatched_falls_back_to_category_so_pack_ids_stay_backward_compatible():
    assert group_key(sticker(category="movies", caption="Arre waah", tags=("filmy",))) == "movies"
    assert group_key(sticker(category="reactions")) == "reactions"


def test_best_scoring_bucket_wins_on_a_tie_break_by_order():
    # "monday" alone is shared (office, sleepy); office is declared first so it wins the tie.
    assert group_key(sticker(tags=("monday",))) == "office"
    # chai has more hits here, so it beats the single office tag.
    assert group_key(sticker(caption="Chai sutta break", tags=("office", "chai", "tapri"))) == "chai"


def test_source_mood_is_folded_in_when_joined():
    assert group_key(sticker(category="reactions"), mood=("sleepy", "neend")) == "sleepy"


def test_intent_signature_separates_distinct_reactions_within_a_bucket():
    monday = intent_signature(sticker(tags=("office", "monday")))
    deadline = intent_signature(sticker(tags=("office", "deadline")))
    assert monday != deadline and monday.startswith("office|") and deadline.startswith("office|")
    # same matched keywords => same signature (the composer keeps both, just orders them together)
    assert intent_signature(sticker(tags=("office", "monday"), caption="Ugh")) == monday


# --------------------------------------------------------------------- topic-first grouping (owner 2026-12-03)
def test_topic_groups_first_and_beats_the_keyword_bucket():
    # A sticker that carries a specific topic groups by it, even when its tags also hit a reaction bucket.
    assert group_key(sticker(topic="monday office", tags=("office", "boss"))) == "topic:monday-office"
    assert topic_key(sticker(topic="exam result")) == "topic:exam-result"


def test_missing_or_empty_topic_falls_back_to_the_keyword_bucket():
    assert topic_key(sticker()) is None
    assert group_key(sticker(topic="", tags=("office", "boss"))) == "office"


def test_only_a_topic_or_a_bucket_is_a_specific_group_never_a_bare_category():
    assert is_specific_group("topic:monday-office")
    assert is_specific_group("office")
    assert not is_specific_group("movies")       # a bare category fallback is not pack-worthy
    assert not is_specific_group("reactions")


def test_intent_signature_still_spreads_reactions_inside_a_topic_pack():
    # Two stickers in one topic but different reactions keep distinct signatures, so a topic pack rotates intents.
    sulk = intent_signature(sticker(topic="monday office", tags=("office", "monday")))
    rush = intent_signature(sticker(topic="monday office", tags=("office", "deadline")))
    assert sulk != rush and sulk.startswith("office|") and rush.startswith("office|")


def test_a_feeling_only_when_no_situation_is_named():
    assert keyword_bucket(sticker(), mood=("disbelieving",)).id == "shocked"
    assert keyword_bucket(sticker(), mood=("mildly annoyed",)).id == "unimpressed"
    assert keyword_bucket(sticker(), mood=("smug",)).id == "savage"  # attitude faces are savage replies
    assert keyword_bucket(sticker(tags=("office",)), mood=("shocked", "surprised")).id == "office"
    assert keyword_bucket(sticker(caption="Arre waah"), mood=("scenic",)) is None


def test_the_topic_words_count_like_tags():
    assert keyword_bucket(sticker(topic="exam result")).id == "study"


def test_every_feeling_has_a_title_and_no_word_sits_in_two_feelings():
    words = [word for feeling in FEELINGS for word in feeling.keywords]
    assert len(words) == len(set(words))
    for feeling in FEELINGS:
        assert BUCKET_BY_ID[feeling.id] is feeling and feeling.title and feeling.description
        assert feeling.id not in {bucket.id for bucket in BUCKETS}
