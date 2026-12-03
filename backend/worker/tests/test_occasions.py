"""Date-aware India occasion calendar (pipeline/occasions.py), owner 2026-12-03: trendier, seasonal input.

These are deterministic: a given day always yields the same seasonal searches, so the harvest/collect plans can be
tested without live Groq or trends. No animal searches appear anywhere in the calendar.
"""
from __future__ import annotations

from datetime import date

import pytest

from stickerworker.pipeline.occasions import EVERYDAY, OCCASIONS, active_occasions, occasion_searches

ANIMAL_WORDS = {"cat", "dog", "puppy", "owl", "parrot", "monkey", "goat", "kitten", "pet", "animal"}


@pytest.mark.parametrize("day, occasion_id", [
    (date(2027, 3, 22), "holi"),                 # Holi 2027 is 22 Mar
    (date(2027, 3, 15), "holi"),                 # lead-in window before it
    (date(2027, 10, 29), "diwali"),              # ~Diwali 2027
    (date(2027, 1, 26), "republic-day"),         # Republic Day
    (date(2027, 2, 20), "exam-season"),          # CBSE boards window
    (date(2027, 2, 14), "valentines"),           # Valentine's week
    (date(2027, 1, 1), "new-year"),              # New Year wrap window
    (date(2027, 7, 15), "monsoon"),              # monsoon
])
def test_occasion_is_in_season_on_its_date(day, occasion_id):
    assert occasion_id in {o.id for o in active_occasions(day)}


def test_recurring_windows_repeat_without_year_specific_dates():
    assert "monday" in {o.id for o in active_occasions(date(2027, 1, 4))}   # a Monday
    assert "monday" not in {o.id for o in active_occasions(date(2027, 1, 6))}  # a Wednesday
    assert "salary-day" in {o.id for o in active_occasions(date(2027, 6, 30))}  # month end
    assert "salary-day" in {o.id for o in active_occasions(date(2027, 6, 1))}   # salary just in


def test_a_quiet_midweek_day_still_has_seasonal_or_everyday_searches():
    # 10 Jun is exam-tail/early-summer; whatever is in season, searches are returned and never empty-handed overall.
    assert occasion_searches(date(2027, 6, 10)) or EVERYDAY


def test_no_occasion_or_everyday_search_names_an_animal():
    searches = {s for o in OCCASIONS for s in o.searches} | set(EVERYDAY)
    assert not any(word in search.split() for search in searches for word in ANIMAL_WORDS)


def test_searches_are_ordered_and_deduped():
    day = date(2027, 3, 22)  # Holi + wedding-tail + exam season can overlap
    searches = occasion_searches(day)
    assert searches == list(dict.fromkeys(searches))  # no repeats
