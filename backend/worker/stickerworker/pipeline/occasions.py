"""Date-aware India occasion calendar and always-on everyday topics (owner 2026-12-03: trendier input).

Feeds the input side only: harvest searches (pipeline/harvest.searches) and the HandNavigate collection plan
(pipeline/plan.candidates). An occasion's searches run from a short lead-in before it until just after, so stickers
exist when people need them. Owner topics and live trends still come first.

Seeds follow docs/research/pack-curation-india.md (Q1/Q2 2027 and the always-on list), adopted as defaults.
Moving festivals carry per-year dates and need a yearly refresh (dates marked approx are unconfirmed); recurring
windows repeat by month/day, salary day by day of month, Monday by weekday.

No animal searches anywhere here (owner: no animal stickers), and no child words (harvest drops those anyway).
"""
from __future__ import annotations

from dataclasses import dataclass
from datetime import date

MonthDay = tuple[int, int]


@dataclass(frozen=True)
class Occasion:
    id: str
    title: str
    searches: tuple[str, ...]
    dated: tuple[tuple[date, date], ...] = ()       # absolute windows (moving festivals), inclusive
    annual: tuple[tuple[MonthDay, MonthDay], ...] = ()  # (month, day) windows every year; may wrap the new year
    month_days: frozenset[int] = frozenset()        # days of every month (salary day)
    weekdays: frozenset[int] = frozenset()          # date.weekday(): Monday = 0

    def active(self, day: date) -> bool:
        if any(start <= day <= end for start, end in self.dated):
            return True
        here = (day.month, day.day)
        for start, end in self.annual:
            if (start <= here <= end) if start <= end else (here >= start or here <= end):
                return True
        return day.day in self.month_days or day.weekday() in self.weekdays


OCCASIONS: tuple[Occasion, ...] = (
    # recurring
    Occasion("monday", "Monday Mood", ("monday morning meme", "monday office mood"), weekdays=frozenset({0})),
    Occasion("salary-day", "Salary Day", ("salary credited meme", "month end broke meme"),
             month_days=frozenset({28, 29, 30, 31, 1, 2, 3})),
    Occasion("new-year", "New Year", ("new year party meme", "new year resolution meme"),
             annual=(((12, 24), (1, 2)),)),
    Occasion("wedding-season", "Shaadi Season", ("indian wedding dance", "shaadi relatives meme"),
             annual=(((11, 15), (2, 28)),)),
    Occasion("republic-day", "Republic Day", ("republic day holiday meme",), annual=(((1, 20), (1, 27)),)),
    Occasion("valentines", "Valentine's Week", ("valentine single meme", "crush reaction meme"),
             annual=(((2, 7), (2, 15)),)),
    # JEE Main (late Jan) through boards (CBSE 2027: 16 Feb - 9 Apr), then results anxiety
    Occasion("exam-season", "Exam Season", ("exam tension meme", "board exam meme", "padhai nahi hui meme"),
             annual=(((1, 15), (4, 10)),)),
    Occasion("results", "Result Day", ("result day reaction", "marks reaction meme"), annual=(((5, 1), (6, 15)),)),
    Occasion("summer-heat", "Garmi", ("summer heat meme india", "ac bill meme"), annual=(((4, 15), (6, 20)),)),
    Occasion("monsoon", "Monsoon", ("monsoon rain meme india", "baarish chai pakode", "rain traffic jam meme"),
             annual=(((6, 10), (9, 15)),)),
    # moving festivals and seasons, per year
    Occasion("maha-shivaratri", "Maha Shivaratri", ("maha shivratri celebration",),
             dated=((date(2027, 2, 28), date(2027, 3, 7)),)),                       # 6 Mar 2027
    Occasion("eid-ul-fitr", "Eid", ("eid mubarak celebration", "eid biryani meme"),
             dated=((date(2027, 3, 2), date(2027, 3, 12)),)),                       # ~10 Mar 2027, approx
    Occasion("holi", "Holi", ("holi celebration colours", "holi bura na mano meme", "holi reaction"),
             dated=((date(2027, 3, 12), date(2027, 3, 23)),)),                      # 22 Mar 2027
    Occasion("ipl", "IPL Season", ("ipl reaction meme", "cricket fan reaction", "last over tension meme"),
             dated=((date(2027, 3, 15), date(2027, 5, 31)),)),                      # approx, schedule unconfirmed
    Occasion("ram-navami", "Ram Navami", ("ram navami celebration",),
             dated=((date(2027, 4, 8), date(2027, 4, 16)),)),                       # 15 Apr 2027
    Occasion("diwali", "Diwali", ("diwali celebration", "diwali safai meme", "diwali bonus meme"),
             dated=((date(2027, 10, 19), date(2027, 10, 31)),)),                    # ~29 Oct 2027, approx
)

# Always-on everyday India moments: what people react to in family, friends and office groups any week.
EVERYDAY: tuple[str, ...] = (
    "work from home meme", "office meeting tired", "hostel life meme", "college canteen meme", "month end broke meme",
    "chai lover meme", "foodie reaction meme", "family whatsapp group meme", "food delivery late meme",
    "traffic jam meme india", "relatives asking marks meme", "desi mom reaction", "cricket celebration",
)


def active_occasions(day: date) -> list[Occasion]:
    return [occasion for occasion in OCCASIONS if occasion.active(day)]


def occasion_searches(day: date) -> list[str]:
    """Searches for every occasion in season on `day`, in calendar order, without repeats."""
    return list(dict.fromkeys(search for occasion in active_occasions(day) for search in occasion.searches))
