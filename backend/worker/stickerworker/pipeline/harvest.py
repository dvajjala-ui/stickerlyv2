"""Stage `harvest`: the worker's own collector, limited to sources it may use, ranked before anything is downloaded.

Permitted sources (none needs a key):
- imgflip    the ~100 most-captioned meme templates. They are blank, so the recaption recipe writes the joke.
             Templates are user-uploaded on Imgflip and are credited "as found"; the report/takedown flow covers them.
- openverse  CC0, public-domain, CC BY and CC BY-SA images (mature results off).
- wikimedia  Commons files whose licence label is public domain, CC0 or CC BY(-SA).
- wikimedia Commons WebM video (settings.harvest.video, on by default): short clips that feed the real-video
             `clip` recipe, capped by duration and size.

Take-risk lane (settings.harvest.risk_sources; owner decision 2026-12-03, accepts the ToS/takedown risk):
- imgur      official API v3 gallery search (needs IMGUR_CLIENT_ID). Images and animated posts (as MP4) for the clip
             recipe. On by default but inert until the key is set: the keyless imgur.com/search JSON it used to read
             answers every request with HTTP 429 "over capacity" (Dec 2026), which was the provider_error_imgur noise.
- reddit     public search JSON (no key) but blocked for most anonymous hosts now, so it ships inert (shipped
             adapter, not default) and only runs where it can reach Reddit.
- giphy      search (needs GIPHY_API_KEY): inert until the key is set, and off by default (GIPHY discourages
             storing copies). MP4 renditions feed the clip recipe.
A provider without its key is dropped before any arm is ordered (`risk_inert_<site>` + `risk_inert_reason_<site>`
in the summary); one that refuses mid-run (blocked, rate limited) is recorded once and not called again that run.
Every lane is credited and takedown-checked. Pinterest stays absent from the worker's own collector (HandNavigate
handles it). See docs/research/sourcing-and-selection.md.

How a run chooses (see pipeline/selection.py and pipeline/taste.py):
1. Arms are (site, search) in two tiers. First: the Imgflip templates, the owner's topics, searches learned from what
   already became stickers (stills "<situation> meme" on the still providers, "<situation> reaction gif" on the
   motion providers) and, while the adult lane is on, 18+ humour searches capped at settings.harvest.adult_share of
   the run's provider calls. Then: seasonal occasions and the built-in themes. Thompson sampling over each arm's past
   yield orders the arms inside a tier; the last two provider calls stay with the second tier so it keeps exploring.
2. Inside an arm, candidates are scored before download: popularity on the provider, relevance of title and tags to
   the search, licence risk and shape fit for a 512x512 sticker. Known URLs and takedowns are skipped.
3. Picks are spread round-robin across arms, capped per run and per IST day (settings.harvest).
4. HandNavigate first (owner 2026-12-08): while settings.harvest.backlog_pause HandNavigate sources wait for
   prescreen/analysis, a run only fetches a couple of clips (motion arms; HandNavigate imports stills); below that
   the per-run quota shrinks in proportion to the backlog.
The scores ride along in source_images.prescreen.harvest; prescreen turns them into a ranking bonus for the vision
budget, never into publish quality.

Searches about children are not harvested: real photos of kids are not sticker material for us.
"""
from __future__ import annotations

import hashlib
import math
import random
import re
from collections import Counter
from dataclasses import asdict, dataclass, replace
from datetime import datetime, timedelta
from typing import Any
from urllib.parse import urlsplit

import httpx

from ..imaging.decode import EXTENSIONS, IMAGE_MIMES, VIDEO_MIMES, DecodeError, sniff_mime
from ..lexicon import lexical_flags
from ..store.base import SOURCES_BUCKET, Row, StoreError
from ..textutil import clean_text
from ..timeutil import ist_day, parse_iso
from . import taste
from .context import Context
from .intake import MAX_BYTES, probe
from .occasions import occasion_searches
from .selection import OutcomeStats, rank_percentiles, relevance, spread, thompson_order
from .source_search import SourceBusy, SourceSearchError, _https, _json, client, search_commons
from .stickerfit import STOCK_SITES
from .taste import CHILD_WORDS  # lives in taste.py now (shared with plan); still importable from here

IMGFLIP_API = "https://api.imgflip.com/get_memes"
OPENVERSE_API = "https://api.openverse.org/v1/images/"
# Imgur API v3 gallery search; anonymous apps authenticate with `Authorization: Client-ID <IMGUR_CLIENT_ID>`.
IMGUR_API = "https://api.imgur.com/3/gallery/search/top/all/0"
REDDIT_SEARCH = "https://www.reddit.com/search.json"
GIPHY_SEARCH = "https://api.giphy.com/v1/gifs/search"
IMGFLIP_ARM = "meme templates"
WIKIMEDIA_VIDEO = "wikimedia_video"  # dispatch/site key for the Commons WebM arm (credit stays Wikimedia Commons)
HISTORY = timedelta(days=30)
MIN_SIDE = 300
MIN_SCORE = 0.35
MIN_RELEVANCE = 0.34
MAX_ARMS_PER_RUN = 8       # provider calls per run stay small and polite
EXPLORE_SLOTS = 2          # ...and the last two go to occasions/themes, so the second tier keeps being explored
PRIORITY_SLOTS = MAX_ARMS_PER_RUN - EXPLORE_SLOTS
ADULT_QUERIES = 4          # 18+ still searches considered per run (the adult_share cap limits the calls)
ADULT_MOTION_QUERIES = 2
GAP_QUERIES = 2            # searches per run aimed at the packs nearest to publishing (pipeline/gaps.py)
BACKLOG_MOTION_QUOTA = 2   # clips a run still fetches while the HandNavigate backlog is at backlog_pause
OPENVERSE_PAGE = 20        # the anonymous page-size limit
# Short-clip caps so the video arms only stage material the `clip` recipe can use (it trims to <= 3 s anyway).
MAX_CLIP_SECONDS = 15.0
MAX_VIDEO_BYTES = 8_000_000
IMGUR_MEDIA = frozenset({"image/jpeg", "image/png", "image/gif", "video/mp4"})
IMGUR_MEDIA_HOST = "i.imgur.com"
_IMGUR_ID = re.compile(r"[A-Za-z0-9]{3,20}")
REDDIT_EXTS = frozenset({".jpg", ".jpeg", ".png", ".gif"})
# Risk providers by what they serve: stills for "<situation> meme", GIF/MP4 for "<situation> reaction gif".
STILL_RISK = ("imgur", "reddit")
MOTION_RISK = ("imgur", "giphy")
# Risk providers that cannot run without a key: (Env attribute, environment variable).
KEYED = {"imgur": ("imgur_client_id", "IMGUR_CLIENT_ID"), "giphy": ("giphy_key", "GIPHY_API_KEY")}
HANDNAVIGATE = "handnavigate"
WAITING = frozenset({"new", "screened", "analyzing"})  # sources still on their way to the vision budget


class RiskSourceUnavailable(SourceSearchError):
    """A take-risk provider cannot run from here: it needs an API key, or its host is unreachable/blocked.
    The adapter still ships and its setting stays, but the arm is skipped (inert) rather than erroring."""

# Searches that tend to give sticker-able bases on CC/public-domain sources: human reactions, festivals, chai,
# cricket and office life. The owner's settings.harvest.topics come first, then date-aware occasions (occasions.py).
# Reaction/expression-first: a sticker needs one clear feeling at thumbnail size, so searches name an
# expression or a reaction, not an object or a scene (a cassette-tape or rangoli photo is correctly skipped by
# the model). The bandit then shifts the budget to whichever actually becomes stickers.
# No animal searches (owner 2026-12-03: no animal stickers); the create stage also rejects animal content.
THEMES: tuple[str, ...] = (
    # reaction expressions (meme sources do these well)
    "facepalm reaction", "eye roll", "shocked face", "crying laughing", "mind blown", "confused face",
    "awkward smile", "disappointed face", "angry reaction", "clapping hands", "shrug", "thumbs up reaction",
    "side eye meme", "unimpressed face",
    # desi reaction moments
    "cricket celebration", "indian wedding dance", "office meeting tired",
)
# Licence risk 0..1: how much a rights question could cost us if the credit were challenged.
LICENSE_RISK = {"cc0": 0.0, "pdm": 0.0, "public domain": 0.0, "by": 0.15, "by-sa": 0.35}
AS_FOUND_RISK = 0.5


@dataclass(frozen=True)
class Pick:
    site: str
    arm: str
    title: str
    page_url: str
    source_url: str
    author: str
    license: str
    popularity: float      # 0..1 within the provider's answer
    relevance: float       # 0..1 search words found in title/tags
    license_risk: float    # 0..1
    fit: float             # 0..1 shape/format fit for a sticker
    key: str = ""
    animated: bool = False  # a GIF/MP4/WebM pick (clip material)

    @property
    def score(self) -> float:
        return round(0.30 * self.popularity + 0.30 * self.relevance + 0.20 * (1 - self.license_risk)
                     + 0.20 * self.fit, 3)

    def signals(self) -> dict[str, Any]:
        data = asdict(self)
        for name in ("title", "page_url", "source_url", "author", "license"):
            data.pop(name)
        return {**data, "score": self.score}


def shape_fit(width: Any, height: Any, panels: int = 1) -> float:
    if not isinstance(width, int) or not isinstance(height, int) or width <= 0 or height <= 0:
        return 0.5  # unknown: neutral
    if min(width, height) < MIN_SIDE:
        return 0.0
    aspect = max(width, height) / min(width, height)
    fit = 1.0 if aspect <= 1.4 else 0.7 if aspect <= 1.9 else 0.3
    return fit if panels <= 2 else fit * 0.4  # 3+ caption boxes are comics, not stickers


def video_fit(width: Any, height: Any) -> float:
    """Shape fit for a short clip. Unlike stills it has no hard minimum side (reaction clips at 240-720p are
    fine and upscale acceptably when they actually move); only the aspect ratio is scored."""
    if not isinstance(width, int) or not isinstance(height, int) or width <= 0 or height <= 0:
        return 0.5
    aspect = max(width, height) / min(width, height)
    return 1.0 if aspect <= 1.4 else 0.7 if aspect <= 1.9 else 0.3


def license_risk(label: str) -> float:
    text = label.lower()
    for name in ("by-sa", "cc0", "pdm", "public domain"):
        if name in text:
            return LICENSE_RISK[name]
    if "by" in text:
        return LICENSE_RISK["by"]
    return AS_FOUND_RISK


def imgflip(http: httpx.Client) -> list[Pick]:
    data = _json(http, IMGFLIP_API, {})
    memes = data.get("data", {}).get("memes") if data.get("success") is True and isinstance(data.get("data"), dict) \
        else None
    if not isinstance(memes, list):
        raise SourceSearchError("Imgflip returned no templates")
    rows = [m for m in memes if isinstance(m, dict) and _https(m.get("url")) and m.get("id")]
    popularity = rank_percentiles([float(m.get("captions") or 0) for m in rows])
    picks = []
    for meme, pop in zip(rows, popularity, strict=True):
        name = clean_text(meme.get("name"), 120) or "Meme template"
        panels = meme.get("box_count") if isinstance(meme.get("box_count"), int) else 2
        picks.append(Pick(
            site="imgflip", arm=IMGFLIP_ARM, title=name, key=str(meme["id"])[:40],
            page_url=f"https://imgflip.com/memegenerator/{str(meme['id'])[:40]}", source_url=meme["url"],
            author="Imgflip community", license="As found (Imgflip user-uploaded template)",
            popularity=pop, relevance=1.0, license_risk=AS_FOUND_RISK,
            fit=shape_fit(meme.get("width"), meme.get("height"), panels)))
    return picks


def openverse(http: httpx.Client, query: str) -> list[Pick]:
    data = _json(http, OPENVERSE_API, {"q": query, "page_size": str(OPENVERSE_PAGE), "license": "cc0,pdm,by,by-sa",
                                       "mature": "false"})
    rows = data.get("results")
    if not isinstance(rows, list):
        raise SourceSearchError("Openverse returned no results field")
    rows = [r for r in rows if isinstance(r, dict)]
    picks = []
    for index, row in enumerate(rows):
        code = str(row.get("license") or "").lower()
        source_url, page_url = _https(row.get("url")), _https(row.get("foreign_landing_url"))
        if code not in LICENSE_RISK or not source_url or not page_url:
            continue
        tags = " ".join(str(t.get("name") or "") for t in row.get("tags") or [] if isinstance(t, dict))
        title = clean_text(row.get("title"), 200) or "Untitled image"
        label = f"CC {code.upper()} {row.get('license_version') or ''}"
        label = label.replace("CC CC0", "CC0").replace("CC PDM", "PDM")
        license_url = _https(row.get("license_url"))
        picks.append(Pick(
            site="openverse", arm=query, title=title, key=str(row.get("id") or "")[:60], page_url=page_url,
            source_url=source_url, author=clean_text(row.get("creator"), 200),
            license=clean_text(" ".join(filter(None, (label, license_url))), 300),
            popularity=round(1 - index / max(1, len(rows)), 3), relevance=relevance(query, title, tags),
            license_risk=LICENSE_RISK[code], fit=shape_fit(row.get("width"), row.get("height"))))
    return picks


def wikimedia(http: httpx.Client, query: str) -> list[Pick]:
    found = search_commons(http, query, "image", OPENVERSE_PAGE)
    picks = []
    for index, cand in enumerate(found):
        if cand.restrictions:  # trademark/personality-rights notes: leave for an editor
            continue
        title = cand.title.removeprefix("File:")
        picks.append(Pick(
            site="wikimedia", arm=query, title=clean_text(title, 200), key=cand.key, page_url=cand.page_url,
            source_url=cand.source_url, author=cand.author,
            license=clean_text(" ".join(filter(None, (cand.license, cand.license_url))), 300),
            popularity=round(1 - index / max(1, len(found)), 3), relevance=relevance(query, title),
            license_risk=license_risk(cand.license), fit=0.5 if (cand.bytes or 0) > 40_000 else 0.0))
    return picks


def motion_search(query: str) -> str:
    """A GIF-style search ("office meeting reaction gif") as a video search: without the gif/clip words."""
    words = [w for w in query.split() if w.lower() not in taste.GIF_WORDS]
    return " ".join(words) or query


def wikimedia_video(http: httpx.Client, query: str) -> list[Pick]:
    """Short Wikimedia Commons WebM clips (keyless, permitted), capped by duration and size so only brief
    reaction beats are staged. They feed the real-video `clip` recipe; credit stays Wikimedia Commons.
    The arm keeps its search as written; Commons is asked without "gif" (it has WebM, not GIFs).

    A clip needs every search word in its title. Commons matches a search anywhere on the file page, but a title says
    what the video shows: every clip this arm brought in on live (2 to 6 Dec) missed a search word there, and the AI
    rated none of them usable ("mind blown" found wind-blown grass and satellite dust "blown" over the sea, "cassette
    tape" a Walkman with blank frames and a tape-art graffiti time-lapse)."""
    search = motion_search(query)
    found = search_commons(http, search, "video", OPENVERSE_PAGE)
    picks = []
    for index, cand in enumerate(found):
        if cand.restrictions:  # trademark/personality-rights notes: leave for an editor
            continue
        if (cand.duration is not None and cand.duration > MAX_CLIP_SECONDS) \
                or (cand.bytes is not None and cand.bytes > MAX_VIDEO_BYTES):
            continue
        title = cand.title.removeprefix("File:")
        if relevance(search, title) < 1:
            continue
        picks.append(Pick(
            site=WIKIMEDIA_VIDEO, arm=query, title=clean_text(title, 200), key=cand.key, page_url=cand.page_url,
            source_url=cand.source_url, author=cand.author,
            license=clean_text(" ".join(filter(None, (cand.license, cand.license_url))), 300),
            popularity=round(1 - index / max(1, len(found)), 3), relevance=relevance(search, title),
            license_risk=license_risk(cand.license), fit=video_fit(cand.width, cand.height), animated=True))
    return picks


def _search_relevance(query: str, *texts: Any) -> float:
    """Results a provider returned for `query` are relevant by construction, so keep a floor that survives the
    run-time relevance filter while still rewarding a title that repeats the search words."""
    return round(max(0.5, relevance(query, *texts)), 3)


def _imgur_media(post: dict[str, Any]) -> dict[str, Any] | None:
    """The one picture of a gallery post: the post itself, or the only image of a one-image album. A multi-image
    album is a story or a comic strip, not one reaction, so it is skipped."""
    if not post.get("is_album"):
        return post
    images = post.get("images")
    if not isinstance(images, list) or len(images) != 1 or not isinstance(images[0], dict):
        return None
    return images[0]


def _imgur_get(http: httpx.Client, query: str, client_id: str) -> dict[str, Any]:
    """One API v3 search with a reason for every refusal. 401/403 (key refused or app blocked) and 429 (rate or
    capacity limit) make the provider inert for the run; other failures count as provider errors."""
    try:
        response = http.get(IMGUR_API, params={"q": query}, headers={"Authorization": f"Client-ID {client_id}"})
    except httpx.RequestError as error:
        raise SourceSearchError(type(error).__name__) from None
    if response.status_code in (401, 403):
        raise RiskSourceUnavailable(f"key_rejected:HTTP {response.status_code}")
    if response.status_code == 429:
        raise RiskSourceUnavailable("rate_limited:HTTP 429")
    if response.status_code >= 400:
        raise SourceSearchError(f"HTTP {response.status_code}")
    try:
        data = response.json()
    except ValueError:
        raise SourceSearchError("Imgur returned invalid JSON") from None
    if not isinstance(data, dict) or not isinstance(data.get("data"), list):
        raise SourceSearchError("Imgur returned no data list")
    return data


def imgur(http: httpx.Client, query: str, env: Any) -> list[Pick]:
    """Imgur gallery search through the official API v3 (needs IMGUR_CLIENT_ID). Owner-accepted risk lane; credited
    as found and takedown-checked. Animated posts are taken as their MP4 rendition (small, and the clip recipe reads
    MP4); NSFW-flagged posts and multi-image albums are never staged.

    The keyless `imgur.com/search/score/all.json` this used to read now answers every request with HTTP 429
    ("Imgur is temporarily over capacity"), whatever the client, so without a key the provider stays inert instead of
    counting a provider error on every arm."""
    client_id = str(getattr(env, "imgur_client_id", "") or "").strip()
    if not client_id:
        raise RiskSourceUnavailable("needs_key:IMGUR_CLIENT_ID")
    data = _imgur_get(http, query, client_id)
    posts: list[tuple[dict[str, Any], dict[str, Any]]] = []
    for post in data["data"]:
        if not isinstance(post, dict) or post.get("nsfw"):
            continue
        media = _imgur_media(post)
        if media is not None and not media.get("nsfw"):
            posts.append((post, media))
    popularity = rank_percentiles([float(p.get("points") or p.get("score") or 0) for p, _ in posts]) if posts else []
    picks = []
    for (post, media), pop in zip(posts, popularity, strict=True):
        mime = str(media.get("type") or "").lower()
        post_id, media_id = str(post.get("id") or ""), str(media.get("id") or "")
        if mime not in IMGUR_MEDIA or not _IMGUR_ID.fullmatch(post_id) or not _IMGUR_ID.fullmatch(media_id):
            continue
        animated = bool(media.get("animated")) or mime in ("image/gif", "video/mp4")
        mp4 = _https(media.get("mp4")) if animated else ""
        source_url, size, cap = (mp4, media.get("mp4_size"), MAX_VIDEO_BYTES) if mp4 else \
            (_https(media.get("link")), media.get("size"), MAX_BYTES)
        if not source_url or urlsplit(source_url).hostname != IMGUR_MEDIA_HOST:
            continue
        if isinstance(size, int) and size > cap:  # intake would refuse it: don't download it
            continue
        title = clean_text(post.get("title") or media.get("title"), 200) or "Imgur post"
        tags = " ".join(str(t.get("name") or "") for t in post.get("tags") or [] if isinstance(t, dict))
        picks.append(Pick(
            site="imgur", arm=query, title=title, key=media_id, page_url=f"https://imgur.com/gallery/{post_id}",
            source_url=source_url, author=clean_text(post.get("account_url"), 120),
            license="As found (Imgur user upload)", popularity=pop,
            relevance=_search_relevance(query, title, media.get("description"), tags), license_risk=AS_FOUND_RISK,
            fit=video_fit(media.get("width"), media.get("height")) if animated
            else shape_fit(media.get("width"), media.get("height")), animated=animated))
    return picks


def _reddit_ext(url: str) -> str:
    path = urlsplit(url).path.lower()
    for ext in REDDIT_EXTS:
        if path.endswith(ext):
            return ext
    return ""


def reddit(http: httpx.Client, query: str, env: Any) -> list[Pick]:
    """Reddit public search JSON (no key). Owner-accepted risk lane. Reddit now blocks anonymous reads from
    most hosts, so this raises RiskSourceUnavailable when it cannot read a listing; it stays shipped for a host
    that can reach it. Only direct image/GIF posts are taken (v.redd.it DASH video is skipped)."""
    try:
        data = _json(http, REDDIT_SEARCH, {"q": query, "limit": "25", "type": "link", "include_over_18": "off"})
    except SourceSearchError as error:
        raise RiskSourceUnavailable(f"unreachable:{error}") from None
    children = data.get("data", {}).get("children") if isinstance(data.get("data"), dict) else None
    if not isinstance(children, list):
        raise RiskSourceUnavailable("unreachable:no_listing")
    posts = [c["data"] for c in children if isinstance(c, dict) and isinstance(c.get("data"), dict)]
    popularity = rank_percentiles([float(p.get("ups") or 0) for p in posts]) if posts else []
    picks = []
    for post, pop in zip(posts, popularity, strict=True):
        if post.get("over_18"):
            continue
        url = _https(post.get("url_overridden_by_dest") or post.get("url"))
        ext = _reddit_ext(url) if url else ""
        if not ext:
            continue
        title = clean_text(post.get("title"), 200) or "Reddit post"
        perma = post.get("permalink")
        page_url = _https(f"https://www.reddit.com{perma}") if isinstance(perma, str) and perma.startswith("/") else ""
        picks.append(Pick(
            site="reddit", arm=query, title=title, key=str(post.get("id") or "")[:20], page_url=page_url or url,
            source_url=url, author=clean_text(post.get("author"), 120), license="As found (Reddit user post)",
            popularity=pop, relevance=_search_relevance(query, title), license_risk=AS_FOUND_RISK, fit=0.6,
            animated=ext == ".gif"))
    return picks


def giphy(http: httpx.Client, query: str, env: Any) -> list[Pick]:
    """GIPHY search (needs GIPHY_API_KEY). Owner-accepted risk lane; GIPHY's terms discourage storing copies,
    so this stays off by default and inert until a key is set. The MP4 renditions feed the clip recipe."""
    key = getattr(env, "giphy_key", "")
    if not key:
        raise RiskSourceUnavailable("needs_key:GIPHY_API_KEY")
    data = _json(http, GIPHY_SEARCH, {"api_key": key, "q": query, "limit": "25", "rating": "pg-13",
                                      "bundle": "messaging_non_clips"})
    rows = data.get("data")
    if not isinstance(rows, list):
        raise SourceSearchError("GIPHY returned no data field")
    picks = []
    for index, row in enumerate(rows):
        if not isinstance(row, dict):
            continue
        images = row.get("images") if isinstance(row.get("images"), dict) else {}
        original = images.get("original") if isinstance(images.get("original"), dict) else {}
        source_url = _https(original.get("mp4"))
        page_url = _https(row.get("url"))
        key_id = str(row.get("id") or "")[:60]
        if not source_url or not page_url or not key_id:
            continue
        title = clean_text(row.get("title"), 200) or "GIPHY clip"
        user = row.get("user") if isinstance(row.get("user"), dict) else {}
        picks.append(Pick(
            site="giphy", arm=query, title=title, key=key_id, page_url=page_url, source_url=source_url,
            author=clean_text(user.get("display_name") or row.get("username"), 120),
            license="As found (GIPHY)", popularity=round(1 - index / max(1, len(rows)), 3),
            relevance=_search_relevance(motion_search(query), title), license_risk=AS_FOUND_RISK,
            fit=video_fit(original.get("width"), original.get("height")), animated=True))
    return picks


PROVIDERS = {"openverse": openverse, "wikimedia": wikimedia}
RISK_PROVIDERS = {"imgur": imgur, "reddit": reddit, "giphy": giphy}


Arm = tuple[str, str]  # (site, search)


def _clean_searches(ctx: Context, topics: tuple[str, ...] | list[str]) -> list[str]:
    protected = [name.lower() for name in ctx.protected if name]
    seen: set[str] = set()
    out: list[str] = []
    for topic in topics:
        key = " ".join(topic.lower().split())
        if (not key or key in seen or lexical_flags(key) & {"explicit", "slur"} or CHILD_WORDS & set(key.split())
                or any(name in key for name in protected)):
            continue
        seen.add(key)
        out.append(key)
    return out


def searches(ctx: Context) -> list[str]:
    """The owner's searches, then today's occasions and the built-in themes (cleaned, deduped)."""
    return _clean_searches(ctx, (*ctx.settings.harvest.topics, *occasion_searches(ist_day(ctx.now())), *THEMES))


def missing_key(site: str, env: Any) -> str:
    """The environment variable a keyed risk provider still needs ("" when it can run)."""
    need = KEYED.get(site)
    return need[1] if need and not str(getattr(env, need[0], "") or "").strip() else ""


@dataclass(frozen=True)
class ArmPlan:
    """The run's arms in two tiers (see the module docstring) and what each arm is."""
    priority: tuple[Arm, ...] = ()
    rest: tuple[Arm, ...] = ()
    learned: frozenset[Arm] = frozenset()
    adult: frozenset[Arm] = frozenset()
    motion: frozenset[Arm] = frozenset()
    gaps: frozenset[Arm] = frozenset()

    @property
    def arms(self) -> tuple[Arm, ...]:
        return (*self.priority, *self.rest)

    def only_motion(self) -> ArmPlan:
        return replace(self, priority=tuple(a for a in self.priority if a in self.motion),
                       rest=tuple(a for a in self.rest if a in self.motion))


def arm_plan(ctx: Context, profile: taste.Profile | None = None, *, skip: frozenset[str] = frozenset(),
             adult: bool = False) -> ArmPlan:
    """Arms for this run. `skip`: risk providers that cannot run (no key). `adult`: include 18+ humour searches."""
    cfg = ctx.settings.harvest
    risk = [s for s in cfg.risk_sources if s in RISK_PROVIDERS and s not in skip]
    # Stock-photo libraries are searched for stills only when the owner turns `stock` on (settings.Harvest).
    permitted = [s for s in cfg.sources if s in PROVIDERS and (cfg.stock or s not in STOCK_SITES)]
    video = [WIKIMEDIA_VIDEO] if cfg.video and "wikimedia" in cfg.sources else []
    every_site = [*permitted, *video, *risk]
    still_sites = [*permitted, *(s for s in risk if s in STILL_RISK)]
    motion_sites = [*video, *(s for s in risk if s in MOTION_RISK)]
    tiers: tuple[list[Arm], list[Arm]] = ([], [])
    seen: set[Arm] = set()
    learned: set[Arm] = set()
    adult_arms: set[Arm] = set()
    motion: set[Arm] = set()
    gaps: set[Arm] = set()

    def add(tier: int, sites: list[str], queries: list[str], *, is_learned: bool = False, is_adult: bool = False,
            is_motion: bool = False, is_gap: bool = False) -> None:
        for query in queries:
            for site in sites:
                arm = (site, query)
                if arm in seen:
                    continue
                seen.add(arm)
                tiers[tier].append(arm)
                if is_learned:
                    learned.add(arm)
                if is_adult:
                    adult_arms.add(arm)
                if is_gap:
                    gaps.add(arm)
                if site in (WIKIMEDIA_VIDEO, "giphy") or (is_motion and site == "imgur"):
                    motion.add(arm)

    if "imgflip" in cfg.sources:
        add(0, ["imgflip"], [IMGFLIP_ARM])
    owner = _clean_searches(ctx, cfg.topics)
    add(0, every_site, owner)
    if profile is not None:
        if cfg.learned:  # packs nearest to publishing first, so Discover's pack tab fills (see gaps.py)
            add(0, still_sites, list(profile.gaps[:GAP_QUERIES]), is_learned=True, is_gap=True)
        add(0, still_sites, list(profile.still[:cfg.learned]), is_learned=True)
        motion_count = max(1, cfg.learned // 2) if cfg.learned else 0
        add(0, motion_sites, list(profile.motion[:motion_count]), is_learned=True, is_motion=True)
        if adult and ctx.settings.publish.adult_lane:
            add(0, still_sites, list(profile.adult[:ADULT_QUERIES]), is_learned=True, is_adult=True)
            add(0, motion_sites, list(profile.adult_motion[:ADULT_MOTION_QUERIES]), is_learned=True, is_adult=True,
                is_motion=True)
    add(1, every_site, [s for s in searches(ctx) if s not in owner])
    return ArmPlan(tuple(tiers[0]), tuple(tiers[1]), frozenset(learned), frozenset(adult_arms), frozenset(motion),
                   frozenset(gaps))


def arms_for(ctx: Context) -> list[Arm]:
    """Every arm of a run without a taste profile (owner topics, occasions, themes), in tier order."""
    return list(arm_plan(ctx).arms)


def order_arms(plan: ArmPlan, stats: OutcomeStats, rng: random.Random, *, adult_cap: int) -> list[Arm]:
    """Thompson order inside each tier. At most `adult_cap` 18+ arms; the first PRIORITY_SLOTS calls go to the first
    tier, then the second tier, then whatever the first tier has left."""
    counts = {arm: stats.arm(*arm) for arm in plan.arms}
    first: list[Arm] = []
    adult_used = 0
    for arm in thompson_order(list(plan.priority), counts, rng):
        if arm in plan.adult:
            if adult_used >= adult_cap:
                continue
            adult_used += 1
        first.append(arm)
    rest = thompson_order(list(plan.rest), counts, rng)
    return first[:PRIORITY_SLOTS] + rest + first[PRIORITY_SLOTS:]


def handnavigate_backlog(history: list[Row]) -> int:
    """HandNavigate sources still waiting for prescreen/analysis (they get the vision budget first)."""
    return sum(1 for r in history if str(r.get("collector") or "").strip().lower() == HANDNAVIGATE
               and r.get("status") in WAITING)


def _when(value: Any) -> datetime | None:
    try:
        return parse_iso(value) if isinstance(value, str) else value if isinstance(value, datetime) else None
    except ValueError:
        return None


def download(http: httpx.Client, url: str) -> bytes:
    data = bytearray()
    try:
        with http.stream("GET", url, follow_redirects=True) as response:
            response.raise_for_status()
            if response.url.scheme != "https":
                raise SourceSearchError("download left https")
            if int(response.headers.get("content-length") or 0) > MAX_BYTES:
                raise SourceSearchError("too_large")
            for chunk in response.iter_bytes(chunk_size=65_536):
                if len(data) + len(chunk) > MAX_BYTES:
                    raise SourceSearchError("too_large")
                data.extend(chunk)
    except httpx.HTTPStatusError as error:
        raise SourceSearchError(f"HTTP {error.response.status_code}") from None
    except httpx.RequestError as error:
        raise SourceSearchError(type(error).__name__) from None
    return bytes(data)


def collect(ctx: Context, http: httpx.Client, pick: Pick) -> str:
    """Download, verify and queue one pick. Returns the outcome counter name."""
    if ctx.takedowns.match(url=pick.source_url) or ctx.takedowns.match(url=pick.page_url):
        return "skipped_takedown"
    if ctx.dry_run:
        return "planned"
    try:
        data = download(http, pick.source_url)
    except SourceSearchError as error:
        return "skipped_too_large" if str(error) == "too_large" else "skipped_download"
    sha = hashlib.sha256(data).hexdigest()
    if ctx.takedowns.match(sha256=sha):
        return "skipped_takedown"
    mime = sniff_mime(data)
    if mime not in IMAGE_MIMES | VIDEO_MIMES:
        return "skipped_unsupported"
    if mime in VIDEO_MIMES and len(data) > MAX_VIDEO_BYTES:  # keep clips short/light; the recipe trims to <= 3 s
        return "skipped_too_large"
    try:
        info = probe(data, mime)
    except DecodeError:
        return "skipped_invalid"
    if mime in IMAGE_MIMES and min(info.get("width") or 0, info.get("height") or 0) < MIN_SIDE:
        return "skipped_small"
    if ctx.store.existing_sha256([sha]):
        return "already_queued"
    path = f"{pick.site}/{sha[:2]}/{sha}.{EXTENSIONS[mime]}"
    ctx.store.upload(SOURCES_BUCKET, path, data, mime)
    inserted = ctx.store.insert_source({
        "sha256": sha, "storage_path": path, "mime": mime, "bytes": len(data), "site": pick.site,
        "source_url": pick.source_url, "page_url": pick.page_url, "author": pick.author or None,
        "license": pick.license or None, "collector": "harvest", "topic_hint": clean_text(pick.arm, 120),
        "prescreen": {"harvest": pick.signals()}, **info})
    return "queued" if inserted else "already_queued"


def run(ctx: Context, *, http: httpx.Client | None = None, rng: random.Random | None = None,
        offline: bool = False) -> dict[str, Any]:
    cfg = ctx.settings.harvest
    if not cfg.enabled:
        return {"skipped": "harvest_disabled"}
    if offline:
        return {"skipped": "offline"}
    history = ctx.store.source_outcomes(ctx.now() - HISTORY)
    day_start = ctx.day_start()
    today = sum(1 for r in history if r.get("collector") == "harvest"
                and (when := _when(r.get("collected_at"))) is not None and when >= day_start)
    quota = min(cfg.per_run, cfg.daily_images - today)
    if quota <= 0:
        return {"skipped": "daily_cap", "today": today}
    counts: Counter[str] = Counter(today=today)
    notes: dict[str, Any] = {}  # string details (reasons) next to the counters
    # HandNavigate first (owner 2026-12-08): its sources convert far better, so harvest steps back while they wait.
    backlog = handnavigate_backlog(history)
    motion_only = bool(cfg.backlog_pause) and backlog >= cfg.backlog_pause
    if cfg.backlog_pause and backlog:
        counts["backlog"] = backlog
        if motion_only:
            quota = min(quota, BACKLOG_MOTION_QUOTA)
            notes["stepped_back"] = "motion_only"
        else:
            quota = max(1, math.floor(quota * (1 - backlog / cfg.backlog_pause)))
            notes["stepped_back"] = "shrunk"
    counts["quota"] = quota
    # A keyed provider without its key never runs: drop its arms before ordering and say why, once.
    skip: set[str] = set()
    for site in cfg.risk_sources:
        need = missing_key(site, ctx.env) if site in RISK_PROVIDERS else ""
        if need:
            skip.add(site)
            counts[f"risk_inert_{site}"] = 1
            notes[f"risk_inert_reason_{site}"] = f"needs_key:{need}"
    adult_cap = round(cfg.adult_share * MAX_ARMS_PER_RUN) if ctx.settings.publish.adult_lane else 0
    profile = taste.build(ctx) if cfg.learned or adult_cap else None
    if profile is not None:
        counts["taste_evidence"] = profile.evidence
    plan = arm_plan(ctx, profile, skip=frozenset(skip), adult=adult_cap > 0)
    if motion_only:
        plan = plan.only_motion()
        if not plan.arms:
            return {**counts, "skipped": "handnavigate_backlog", **notes}
    if not plan.arms:
        return {**counts, "skipped": "no_sources", **notes}
    stats = OutcomeStats.from_rows(history)
    rng = rng or random.Random()
    ordered = order_arms(plan, stats, rng, adult_cap=adult_cap)
    own = http is None
    http = http or client()
    inert: set[str] = set()
    try:
        groups: list[list[Pick]] = []
        imgflip_cache: list[Pick] | None = None
        calls = 0
        for site, topic in ordered:
            if calls >= MAX_ARMS_PER_RUN:
                break
            if site in inert:  # refused earlier this run: don't ask again
                continue
            calls += 1
            try:
                if site == "imgflip":
                    imgflip_cache = imgflip(http) if imgflip_cache is None else imgflip_cache
                    found = imgflip_cache
                elif site in PROVIDERS:
                    found = PROVIDERS[site](http, topic)
                elif site == WIKIMEDIA_VIDEO:
                    found = wikimedia_video(http, topic)
                elif site in RISK_PROVIDERS:
                    found = RISK_PROVIDERS[site](http, topic, ctx.env)
                else:
                    continue
            except RiskSourceUnavailable as error:
                inert.add(site)  # shipped but cannot run from here (blocked, rate limited, key refused): once
                counts[f"risk_inert_{site}"] += 1
                notes[f"risk_inert_reason_{site}"] = str(error)[:120]
                continue
            except SourceSearchError as error:
                counts[f"provider_error_{site}"] += 1
                notes[f"provider_error_reason_{site}"] = str(error)[:120]
                if isinstance(error, SourceBusy):
                    # Commons serves both the stills and the clips: busy for one is busy for the other.
                    inert.update({"wikimedia", WIKIMEDIA_VIDEO} if site in ("wikimedia", WIKIMEDIA_VIDEO) else {site})
                continue
            counts["arms_tried"] += 1
            if (site, topic) in plan.learned:
                counts["arms_learned"] += 1
            if (site, topic) in plan.adult:
                counts["arms_adult"] += 1
            if (site, topic) in plan.gaps:
                counts["arms_gap"] += 1
            found = [p for p in found if p.score >= MIN_SCORE and p.fit > 0
                     and (p.site == "imgflip" or p.relevance >= MIN_RELEVANCE) and (p.animated or not motion_only)]
            try:
                known = ctx.store.existing_source_urls([p.source_url for p in found]) if found else set()
            except StoreError:
                known = set()
            fresh = sorted((p for p in found if p.source_url not in known), key=lambda p: p.score, reverse=True)
            counts["candidates"] += len(fresh)
            if fresh:
                groups.append(fresh[:quota])
            # Enough when three arms can share the quota (round-robin below); a single arm may fill it alone.
            if len(groups) >= 3 and sum(len(g) for g in groups) >= quota:
                break
        picks = spread(groups, quota)
        for pick in picks:
            try:
                counts[collect(ctx, http, pick)] += 1
            except StoreError:  # one failed upload/insert must not stop the rest
                counts["skipped_error"] += 1
        counts["arms"] = len({p.arm for p in picks})
    finally:
        if own:
            http.close()
    return {**counts, **notes}
