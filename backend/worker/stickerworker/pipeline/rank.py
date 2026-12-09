"""Discover's order: the rank stored on each sticker (pure).

The public view adds a freshness bonus and the app sorts by the sum (migration 20261209000002_discover_rank.sql),
so words and the AI's own pick come first and newer stickers lead among equals. Nothing is counted to rank by yet
(no adds or shares are recorded); on 9 Dec, newest first put 11 uncaptioned photos the AI had skipped at the top.
"""
from __future__ import annotations

from ..analysis import Analysis
from .recipes import MIN_SCORE

WORDS = 10  # the sticker says something: our caption, or text already in the picture
AI_PICK = 10  # the AI chose the picture, rather than it being used as found


def feed_rank(analysis: Analysis, caption: str | None) -> int:
    """0 to 30: WORDS, AI_PICK (a recipe other than "skip" and a sticker score of MIN_SCORE or more), plus the AI's
    sticker score (0 to 10). The migration's backfill mirrors this formula for stickers made before it."""
    score = max(0, min(10, int(analysis.sticker_score)))
    words = WORDS if (caption or "").strip() or analysis.has_text else 0
    picked = AI_PICK if analysis.best_recipe != "skip" and score >= MIN_SCORE else 0
    return words + picked + score
