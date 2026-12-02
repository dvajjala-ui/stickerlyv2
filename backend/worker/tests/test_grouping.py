"""Deterministic theme/reaction grouping used by the composer (grouping.py)."""
from __future__ import annotations

import pytest

from stickerworker.grouping import BUCKET_BY_ID, group_key, intent_signature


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
