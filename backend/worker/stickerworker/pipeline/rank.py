"""Discover's order: the rank stored on each sticker (pure).

The public view adds a freshness bonus and the app sorts by the sum (migration 20261209000002_discover_rank.sql),
so words and the AI's own pick come first and newer stickers lead among equals; the view also adds the last week's
saves, WhatsApp adds and shares (20261209000003_discover_trending.sql). On 9 Dec, newest first had put 11
uncaptioned photos the AI had skipped at the top.
"""
from __future__ import annotations

from ..analysis import Analysis
from ..policy import words_on_picture
from .recipes import MIN_SCORE

WORDS = 10  # the sticker says something: our caption, or words already in the picture (not a watermark)
SECOND_LOSS = 4  # another live sticker shows the same picture: equal ranks put the two side by side (S24, 24 Dec 2026)
AI_PICK = 10  # the AI chose the picture, rather than it being used as found


def feed_rank(analysis: Analysis, caption: str | None, *, bare: bool = False) -> int:
    """0 to 30: WORDS, AI_PICK (a recipe other than "skip" and a sticker score of MIN_SCORE or more), plus the AI's
    sticker score (0 to 10). The migration's backfill used this formula for stickers made before it, counting any text.

    `caption` is the line we wrote on the sticker, None for a picture used as found: its own text counts only when
    it is words, not just a watermark, web address or @handle (policy.words_on_picture). `bare`: we left the words
    out on purpose because the reaction needs none (words.py), so it ranks like one with words."""
    score = max(0, min(10, int(analysis.sticker_score)))
    words = WORDS if bare or (caption or "").strip() or words_on_picture(analysis) else 0
    picked = AI_PICK if analysis.best_recipe != "skip" and score >= MIN_SCORE else 0
    return words + picked + score
