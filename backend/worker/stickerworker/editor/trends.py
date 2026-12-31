"""Editor task `trends`: GPT picks the day's sticker moments from Indian news headlines (owner, 10 Dec 2026: "latest
news so trends can be added in stickers").

The task fetches the headlines itself: Google News for India (top stories, entertainment, sports) and the Google
Trends India searches the worker already reads, titles and links only. GPT gets the numbered list with no tools at
all and picks the moments people will react to. Codex's own web search would need its code runner, which would also
let the model run code on the VPS next to the collector's keys (tested 10 Dec), so it stays off.

The topics become `trends` rows with source "gpt_news", next to the Google Trends rows: the collection plan turns the
ones that look like a sticker situation into collection searches (pipeline/plan.trend_problem decides, as for any
fetched trend), and the caption writer gets them as trend briefs. The worker's trends stage expires them after 48
hours (pipeline/trends.FETCHED_SOURCES). A topic must name the headlines it came from, and its links are theirs, never
the model's. Sensitive headlines, politics, religion, courts and illness are left out before
GPT sees them; topics GPT or the word lists call sensitive or off limits,
topics naming a court-protected person and topics with explicit words or slurs are dropped.
"""
from __future__ import annotations

import html
import re
from collections import Counter
from collections.abc import Mapping, Sequence
from datetime import date, datetime
from typing import Any

import httpx

from ..lexicon import lexical_flags, spelled_gaali, unmask
from ..pipeline.trends import (
    GOOGLE_TRENDS_IN,
    WINDOW,
    FeedError,
    _published,
    fetch,
    is_sensitive,
    off_limits,
    parse_xml,
)
from ..policy import mentions_protected
from ..textutil import clean_text, unique
from ..timeutil import ist_day
from .context import EditorContext
from .prompts import trends_prompt, trends_schema

SOURCE = "gpt_news"
PURPOSE = "editor_trends"
COUNT = 8
NEWS = "https://news.google.com/rss{path}?hl=en-IN&gl=IN&ceid=IN:en"
FEEDS = {"news": NEWS.format(path=""),
         "entertainment": NEWS.format(path="/headlines/section/topic/ENTERTAINMENT"),
         "sports": NEWS.format(path="/headlines/section/topic/SPORTS"),
         "searches": GOOGLE_TRENDS_IN}
PER_FEED = 20
# Scores sit among Google Trends rows (log10 of searches: about 3.3 for 2,000 to 5.3 for 200,000) in GPT's order.
TOP_SCORE = 5.0
SCORE_STEP = 0.25
CATEGORIES = {"movies": "movies", "music": "songs", "festival": "festivals", "meme": "memes"}
_PUBLISHER = re.compile(r"\s+-\s+[^-]{1,60}$")  # Google News titles end in " - Publisher"


def _https(value: Any) -> str | None:
    url = str(value or "").strip()
    return url[:1000] if url.startswith("https://") and " " not in url else None


def headlines(http: httpx.Client, now: datetime, protected: Sequence[str]) -> tuple[list[dict[str, Any]], dict]:
    """Numbered headlines from the feeds, newest first per feed, without sensitive, protected or unsafe ones."""
    found: list[dict[str, Any]] = []
    report: dict[str, Any] = {}
    seen: set[str] = set()
    for feed, url in FEEDS.items():
        try:
            root = parse_xml(fetch(http, url))
        except (httpx.HTTPError, FeedError) as error:
            report[f"{feed}_error"] = f"{type(error).__name__}: {error}"[:160]
            continue
        kept = 0
        for item in root.iter("item"):
            title = _PUBLISHER.sub("", clean_text(html.unescape(item.findtext("title") or ""), 200))
            link = _https(item.findtext("link"))
            if (kept >= PER_FEED or len(title) < 4 or title.casefold() in seen
                    or now - _published(item.findtext("pubDate"), now) > WINDOW or is_sensitive(title)
                    or off_limits(title)
                    or mentions_protected(title, protected) or lexical_flags(title) & {"explicit", "slur"}):
                continue
            seen.add(title.casefold())
            kept += 1
            found.append({"n": len(found) + 1, "feed": feed, "title": title, "url": link})
        report[feed] = kept
    return found, report


def category_for(value: Any, allowed: Sequence[str]) -> str:
    wanted = CATEGORIES.get(str(value or ""), "trending")
    if wanted in allowed:
        return wanted
    return "trending" if "trending" in allowed else (allowed[0] if allowed else "trending")


def rows_from(data: Any, listed: Sequence[Mapping[str, Any]], *, day: date, allowed: Sequence[str],
              protected: Sequence[str]) -> tuple[list[dict[str, Any]], Counter[str]]:
    """`trends` rows from GPT's answer, best first, and why topics were dropped."""
    by_number = {item["n"]: item for item in listed}
    topics = data.get("topics") if isinstance(data, Mapping) else None
    rows: list[dict[str, Any]] = []
    dropped: Counter[str] = Counter()
    seen: set[str] = set()
    for topic in topics if isinstance(topics, list) else []:
        if not isinstance(topic, Mapping) or len(rows) >= COUNT:
            continue
        sources = [by_number[n] for n in topic.get("from") or [] if isinstance(n, int) and n in by_number]
        title = clean_text(topic.get("title"), 80)
        why = clean_text(topic.get("why"), 240)
        keywords = [clean_text(k, 60) for k in topic.get("keywords") or [] if isinstance(k, str)]
        text = " ".join([title, why, *keywords])
        if len(title) < 3:
            dropped["empty"] += 1
        elif not sources:
            dropped["not_in_headlines"] += 1
        elif title.casefold() in seen:
            dropped["repeat"] += 1
        elif topic.get("sensitive") is not False or is_sensitive(text):
            dropped["sensitive"] += 1
        elif off_limits(text):
            dropped["off_limits"] += 1
        elif mentions_protected(text, protected):
            dropped["protected_person"] += 1
        elif lexical_flags(text) & {"explicit", "slur"} or spelled_gaali(unmask(text)):  # a topic names packs
            dropped["unsafe_words"] += 1
        else:
            seen.add(title.casefold())
            urls = [str(s["url"]) for s in sources if s.get("url")]
            rows.append({"day": day.isoformat(), "title": title, "summary": why or None,
                         "keywords": list(unique([title.lower(), *(k.lower() for k in keywords if k)], 8)),
                         "category": category_for(topic.get("category"), allowed), "source": SOURCE,
                         "source_urls": list(unique(urls, 3)), "score": round(TOP_SCORE - SCORE_STEP * len(rows), 2)})
    return rows, dropped


def client() -> httpx.Client:
    return httpx.Client(timeout=20.0, follow_redirects=True, max_redirects=3,
                        headers={"User-Agent": "StickerDockWorker/0.1 (+trend titles only)"})


def run(ctx: EditorContext, *, http: httpx.Client | None = None) -> dict[str, Any]:
    now = ctx.now()
    with (http or client()) as session:
        listed, report = headlines(session, now, ctx.protected)
    if not listed:
        return {"topics": 0, "skipped": "no_headlines", **report}
    known = [str(row.get("title") or "") for row in ctx.store.active_trends(now - WINDOW)]
    result = ctx.codex.ask(PURPOSE, trends_prompt(ist_day(now), listed, known, COUNT), trends_schema())
    rows, dropped = rows_from(result.data, listed, day=ist_day(now), allowed=ctx.settings.categories,
                              protected=ctx.protected)
    if rows and not ctx.dry_run:
        ctx.store.upsert_trends(rows)
    return {"headlines": len(listed), **report, "topics": len(rows), "titles": [row["title"] for row in rows],
            **dropped, "seconds": result.seconds, "input_tokens": result.input_tokens, "dry_run": ctx.dry_run}
