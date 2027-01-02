"""Stage 0 (`trends`): a small India brief from Google Trends IN and PIB RSS, plus owner topics.

Only titles, keywords and links are stored; never article bodies or images.
Tragedies, politics, religion, courts, illness and protected people are skipped. Fetched trends older than 48 h are
deactivated; owner topics (source=owner) are left for the owner to manage.
"""
from __future__ import annotations

import html
import math
import re
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta
from email.utils import parsedate_to_datetime
from typing import Any

import httpx

from ..policy import POLITICS_RE, mentions_protected
from ..store.base import Row
from ..textutil import clean_text, tokens, unique
from ..timeutil import ist_day
from .context import Context

GOOGLE_TRENDS_IN = "https://trends.google.com/trending/rss?geo=IN"
PIB_RSS = "https://www.pib.gov.in/ViewRss.aspx?lang=1&reg=1"
TRENDS_NS = "{https://trends.google.com/trending/rss}"
MAX_FEED_BYTES = 2_000_000
WINDOW = timedelta(hours=48)
# "gpt_news": the GPT editor's topics (stickerworker/editor/trends.py, on the owner's VPS), expired here like the rest.
FETCHED_SOURCES = ("google_trends_in", "pib", "gpt_news")
PIB_LIMIT = 10

SENSITIVE = frozenset({
    "death", "dead", "dies", "died", "killed", "kill", "murder", "murdered", "rape", "raped", "assault",
    "accident", "crash", "collapse", "blast", "explosion", "attack", "terror", "terrorist", "shooting",
    "suicide", "stampede", "flood", "floods", "earthquake", "cyclone", "riot", "riots", "tragedy", "victim",
    "victims", "injured", "toll", "funeral", "obituary", "condolence", "condolences", "war", "hostage", "missing",
})
SENSITIVE_PHRASES = ("passes away", "passed away", "rip ")
CATEGORY_WORDS = {
    "festivals": {"diwali", "holi", "eid", "christmas", "navratri", "durga", "puja", "chhath", "dussehra", "ganesh",
                  "onam", "pongal", "lohri", "rakhi", "janmashtami", "karwa", "chauth", "festival", "bhaidooj"},
    "movies": {"movie", "film", "trailer", "teaser", "boxoffice", "bollywood", "ott", "release", "series"},
    "songs": {"song", "album", "music", "concert", "singer"},
}
# What a fetched trend is never about, on top of SENSITIVE (docs/STICKER_RULES.md, "Topics"). Read over the search and
# its headlines, so only words that mean it wherever they stand. Ordinary trends use "injury", "stroke", "party",
# "voting" (Bigg Boss), "verdict" (film reviews), "Pakistan" (a match) and "police" (exams);
# artrules.py adds those for drawing.
_OFF_LIMITS = {
    "politics": {"politics", "political", "politician", "politicians", "minister", "ministers", "mla", "mlas", "mps",
                 "parliament", "assembly", "sabha", "congress", "tmc", "dmk", "aiadmk", "sena", "protest", "protests",
                 "voter", "voters", "polls", "bypoll", "bypolls", "manifesto", "caste", "waqf", "communal", "neta",
                 "netas", "trump", "putin", "netanyahu"},
    "court_case": {"court", "courts", "arrest", "arrested", "arrests", "bail", "cbi", "nia", "petition", "lawsuit",
                   "accused", "custody", "convicted", "sentenced", "tribunal", "chargesheet", "jail", "jailed",
                   "prison", "crime", "scam", "fraud", "extortion", "kidnapped", "kidnapping", "stabbed", "stabbing",
                   "molested", "molestation", "harassment", "pocso", "dowry", "lynching", "mms"},
    "religion": {"religion", "religious", "temple", "temples", "mandir", "masjid", "mosque", "church", "gurudwara",
                 "dargah", "allah", "quran", "hindu", "hindus", "muslim", "muslims", "islam", "islamic", "christians",
                 "sikh", "sikhs", "buddhist", "namaz", "hajj", "kumbh", "ekadashi", "vrat", "panchang", "darshan",
                 "yatra"},
    "illness": {"hospital", "hospitalised", "hospitalized", "cancer", "tumour", "tumor", "disease", "virus",
                "outbreak", "dengue", "malaria", "cholera", "covid", "nipah", "hmpv", "pandemic", "epidemic", "icu",
                "ventilator", "surgery", "illness", "ailment", "coma", "paralysis"},
}
OFF_LIMITS = {word: why for why, words in _OFF_LIMITS.items() for word in words}
# The same in Hindi headlines, found inside a word.
HINDI_OFF_LIMITS = {
    "मौत": "tragedy", "निधन": "tragedy", "हत्या": "tragedy", "हादस": "tragedy", "दुर्घटना": "tragedy",
    "हमल": "tragedy", "घायल": "tragedy", "बलात्कार": "tragedy", "चुनाव": "politics", "मंत्री": "politics",
    "कोर्ट": "court_case", "अदालत": "court_case", "गिरफ्तार": "court_case", "मंदिर": "religion",
    "मस्जिद": "religion", "अस्पताल": "illness", "कैंसर": "illness", "बीमारी": "illness"}
# Only in capitals, and no hour or length: "7 PM", "160 cm", "aap" (you) and "fir" (again) are everyday words.
_IN_CAPITALS = ((re.compile(r"(?<!\d)(?<!\d )\b(?:PM|CM)\b|\bAAP\b"), "politics"),
                (re.compile(r"\bFIR\b|\bED (?:raid|summon|case|probe|arrest)"), "court_case"))
# Grounds named after politicians: a match there is cricket.
_STADIUM_RE = re.compile(r"\b(?:\w+ )?(?:modi|nehru) (?:international )?(?:cricket )?stadium\b", re.IGNORECASE)
_FESTIVALS = CATEGORY_WORDS["festivals"] | {
    "ganpati", "deepavali", "dhanteras", "navami", "shivratri", "दिवाली", "दीपावली", "ईद", "नवरात्रि", "दुर्गा", "गणेश",
    "होली", "छठ", "दशहरा"}
_STOP = {"the", "and", "for", "with", "from", "after", "about", "this", "that", "will", "has", "have", "are", "was",
         "new", "news", "today", "live", "update", "updates", "latest", "india", "indian", "says", "said", "over"}
_PHRASE_STOP = _STOP | {"hai", "kya", "aur", "bhi"}


def trend_phrases(title: str, keywords: tuple[str, ...] | list[str]) -> list[str]:
    phrases = []
    for label in [title, *keywords]:
        words = tokens(label)
        if len({word for word in words if len(word) >= 3 and word not in _PHRASE_STOP}) >= 2:
            phrases.append(" ".join(words))
    return phrases


def matches_trend(sticker: Row, trend_id: str, phrases: list[str]) -> bool:
    if sticker.get("trend_id"):
        return sticker["trend_id"] == trend_id
    if not phrases:
        return False
    fields = [sticker.get("caption") or "", sticker.get("description") or "", *(sticker.get("tags") or [])]
    for field in fields:
        text = " " + " ".join(tokens(field)) + " "
        if any(f" {phrase} " in text for phrase in phrases):
            return True
    return False


@dataclass(frozen=True)
class TrendItem:
    title: str
    summary: str | None
    keywords: tuple[str, ...]
    category: str
    source: str
    source_urls: tuple[str, ...]
    score: float


class FeedError(ValueError):
    pass


def fetch(client: httpx.Client, url: str) -> bytes:
    with client.stream("GET", url) as response:
        if response.status_code != 200:
            raise FeedError(f"HTTP {response.status_code}")
        chunks, size = [], 0
        for chunk in response.iter_bytes():
            size += len(chunk)
            if size > MAX_FEED_BYTES:
                raise FeedError("feed too large")
            chunks.append(chunk)
    return b"".join(chunks)


def parse_xml(data: bytes) -> ET.Element:
    head = data[:4096].lower()
    start = head.lstrip(b"\xef\xbb\xbf \t\r\n")
    if start.startswith(b"<!doctype html") or start.startswith(b"<html"):
        raise FeedError("not a feed: the address returned an HTML page")
    if b"<!doctype" in head or b"<!entity" in data.lower():
        raise FeedError("DTDs are not accepted")
    try:
        return ET.fromstring(data)
    except ET.ParseError:
        raise FeedError("invalid XML") from None


def _published(value: str | None, now: datetime) -> datetime:
    if not value:
        return now
    try:
        stamp = parsedate_to_datetime(value)
    except (TypeError, ValueError):
        return now
    return stamp if stamp.tzinfo else stamp.replace(tzinfo=UTC)


def parse_traffic(value: str | None) -> float:
    match = re.match(r"\s*([\d,.]+)\s*([KkMm]?)", value or "")
    if not match:
        return 0.0
    number = float(match.group(1).replace(",", "") or 0)
    return number * {"k": 1e3, "m": 1e6}.get(match.group(2).lower(), 1.0)


def is_sensitive(text: str) -> bool:
    lowered = f" {text.lower()} "
    return bool(set(tokens(text)) & SENSITIVE) or any(p in lowered for p in SENSITIVE_PHRASES)


def off_limits(text: str) -> str:
    """Why a fetched trend with these words is left out ("politics", "court_case", "religion", "illness", "tragedy"),
    or "". A festival is no religion here: news about Eid or Durga Puja names temples, prayers and who celebrates."""
    text = _STADIUM_RE.sub(" ", text)
    words = set(tokens(text))
    found = {OFF_LIMITS[word] for word in words if word in OFF_LIMITS}
    found |= {why for stem, why in HINDI_OFF_LIMITS.items() if stem in text}
    found |= {why for pattern, why in _IN_CAPITALS if pattern.search(text)}
    if POLITICS_RE.search(text):
        found.add("politics")
    if words & _FESTIVALS:
        found.discard("religion")
    return min(found, default="")


def category_for(text: str, allowed: tuple[str, ...]) -> str:
    words = set(tokens(text))
    for category, vocabulary in CATEGORY_WORDS.items():
        if words & vocabulary and category in allowed:
            return category
    return "trending" if "trending" in allowed else allowed[0]


def keywords_for(title: str, headlines: list[str]) -> tuple[str, ...]:
    words = [w for w in tokens(" ".join([title, *headlines])) if len(w) >= 3 and w not in _STOP and not w.isdigit()]
    return unique([title.lower(), *words], 10)


def _https(url: str | None) -> str | None:
    text = (url or "").strip()
    if text.startswith("http://pib.gov.in") or text.startswith("http://www.pib.gov.in"):
        text = "https://" + text[len("http://"):]
    return text[:1000] if text.startswith("https://") else None


def parse_google_trends(data: bytes, now: datetime, allowed: tuple[str, ...]) -> list[TrendItem]:
    items: list[TrendItem] = []
    for entry in parse_xml(data).iter("item"):
        query = clean_text(html.unescape(entry.findtext("title") or ""), 100)
        if not query or now - _published(entry.findtext("pubDate"), now) > WINDOW:
            continue
        headlines, urls = [], []
        for news in entry.findall(f"{TRENDS_NS}news_item")[:3]:
            title = clean_text(html.unescape(news.findtext(f"{TRENDS_NS}news_item_title") or ""), 160)
            url = _https(news.findtext(f"{TRENDS_NS}news_item_url"))
            if title:
                headlines.append(title)
            if url:
                urls.append(url)
        text = " ".join([query, *headlines])
        if is_sensitive(text) or off_limits(text):
            continue
        plain = [_STADIUM_RE.sub(" ", headline) for headline in headlines]  # no politician's name for a caption
        traffic = parse_traffic(entry.findtext(f"{TRENDS_NS}approx_traffic"))
        items.append(TrendItem(query, " | ".join(headlines[:2])[:240] or None, keywords_for(query, plain),
                               category_for(text, allowed), "google_trends_in", tuple(urls[:3]),
                               round(math.log10(traffic + 1), 2) if traffic else 1.0))
    return items


def parse_pib(data: bytes, now: datetime, allowed: tuple[str, ...]) -> list[TrendItem]:
    items: list[TrendItem] = []
    for entry in parse_xml(data).iter("item"):
        title = clean_text(html.unescape(entry.findtext("title") or ""), 160)
        if not title or is_sensitive(title) or now - _published(entry.findtext("pubDate"), now) > WINDOW:
            continue
        url = _https(entry.findtext("link"))
        items.append(TrendItem(title, None, keywords_for(title, []), category_for(title, allowed), "pib",
                               (url,) if url else (), 0.5))
        if len(items) >= PIB_LIMIT:
            break
    return items


def to_row(item: TrendItem, day: str) -> dict[str, Any]:
    # No `active` here: the column defaults true on insert, and omitting it from the upsert means a trend the owner
    # switched off is NOT flipped back on by the next 3-hourly run (the merge only touches columns we send).
    return {"day": day, "title": item.title, "summary": item.summary, "keywords": list(item.keywords),
            "category": item.category, "source": item.source, "source_urls": list(item.source_urls),
            "score": item.score}


# PIB is off by default since 8 Dec 2026. Its RSS address began serving an HTML index (every run failed with
# "DTDs are not accepted"), the real feed now redirects to the Hindi edition through a session URL, its items carry
# no date, and its government press titles never became a sticker topic (plan drops them as no situation). The
# parser stays, and "pib" stays in FETCHED_SOURCES so old PIB rows still expire.
DEFAULT_FEEDS = ("google_trends_in",)


def run(ctx: Context, limit: int = 0, *, client: httpx.Client | None = None, offline: bool = False,
        feeds: tuple[str, ...] = DEFAULT_FEEDS) -> dict[str, Any]:
    now = ctx.now()
    summary: dict[str, Any] = {}
    items: list[TrendItem] = []
    if offline:
        summary["offline"] = True
    else:
        http = client or httpx.Client(timeout=20.0, follow_redirects=True, max_redirects=3,
                                      headers={"User-Agent": "StickerDockWorker/0.1 (+trend titles only)"})
        allowed = ctx.settings.categories
        known = {"google_trends_in": (GOOGLE_TRENDS_IN, parse_google_trends), "pib": (PIB_RSS, parse_pib)}
        for name in feeds:
            if name not in known:
                continue
            url, parser = known[name]
            try:
                found = parser(fetch(http, url), now, allowed)
            except (httpx.HTTPError, FeedError) as error:
                summary[f"{name}_error"] = f"{type(error).__name__}: {error}"[:200]
                continue
            items += found
            summary[name] = len(found)
    seen: set[str] = set()
    rows = []
    for item in items:
        key = item.title.casefold()
        if key in seen or mentions_protected(item.title, ctx.protected):
            continue
        seen.add(key)
        rows.append(to_row(item, ist_day(now).isoformat()))
    summary["upserted"] = ctx.store.upsert_trends(rows)
    summary["deactivated"] = ctx.store.deactivate_trends(now - WINDOW, FETCHED_SOURCES)
    summary["active"] = len(ctx.store.active_trends(now - WINDOW))
    return summary
