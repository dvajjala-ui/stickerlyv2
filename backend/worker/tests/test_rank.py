"""Discover's order: the rank stored on each sticker (pipeline/rank.py)."""
from __future__ import annotations

import pytest
from conftest import make_analysis

from stickerworker.pipeline.rank import feed_rank


def test_words_and_the_ai_pick_lead_and_the_score_orders_within():
    assert feed_rank(make_analysis(sticker_score=8), "Office mein aaj bhi Monday") == 28  # our caption, AI pick
    meme = make_analysis(has_text=True, text="WHEN THE WIFI DROPS", best_recipe="direct", sticker_score=7)
    assert feed_rank(meme, None) == 27  # the words are already in the picture
    assert feed_rank(make_analysis(best_recipe="skip", sticker_score=5), None) == 5  # used as found


@pytest.mark.parametrize("text", ["flickr", "www.example.com", "@office.memes", "\u00a9 Shutterstock"])
def test_a_watermark_is_no_words(text):
    # 9 Dec: an office photo the AI skipped ranked 14 for a "flickr" mark, above stickers with nothing on them.
    assert feed_rank(make_analysis(has_text=True, text=text, best_recipe="skip", sticker_score=4), None) == 4
    words = make_analysis(has_text=True, text=f"MONDAY AGAIN {text}", best_recipe="skip", sticker_score=4)
    assert feed_rank(words, None) == 14


@pytest.mark.parametrize("caption", [None, "", "   "])
def test_a_blank_caption_is_no_words(caption):
    assert feed_rank(make_analysis(best_recipe="direct", sticker_score=6), caption) == 16


def test_a_score_below_three_is_no_ai_pick_and_scores_stay_within_ten():
    assert feed_rank(make_analysis(sticker_score=2), "Bas kar bhai") == 12
    assert feed_rank(make_analysis(sticker_score=14), None) == 20
    assert feed_rank(make_analysis(sticker_score=-3), "Bas kar bhai") == 10


def test_the_rank_fits_the_database_check():
    # stickers.rank is checked to 0..100 (migration 20261209000002); the formula tops out at 30.
    best = feed_rank(make_analysis(has_text=True, text="SAHI HAI", best_recipe="direct", sticker_score=10), "x")
    assert best == 30
