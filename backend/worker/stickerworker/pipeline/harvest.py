"""Stage `harvest`: the worker's own collector, limited to sources it may use, ranked before anything is downloaded.

Permitted sources (none needs a key):
- imgflip    the ~100 most-captioned meme templates. They are blank, so the recaption recipe writes the joke.
             Templates are user-uploaded on Imgflip and are credited "as found"; the report/takedown flow covers them.
- openverse  CC0, public-domain, CC BY and CC BY-SA images (mature results off).
- wikimedia  Commons files whose licence label is public domain, CC0 or CC BY(-SA).
- wikimedia Commons WebM video (settings.harvest.video, on by default): short clips that feed the real-video
             `clip` recipe, capped by duration and size.

Take-risk lane (settings.harvest.risk_sources; owner decision 2026-12-03, accepts the ToS/takedown risk):
- imgur      public search (keyless). Images and animated .gif/.mp4 for the clip recipe. On by default.
- reddit     public search JSON (no key) but blocked for most anonymous hosts now, so it ships inert (shipped
             adapter, not default) and only runs where it can reach Reddit.
- giphy      search (needs GIPHY_API_KEY): inert until the key is set, and off by default (GIPHY discourages
             storing copies). MP4 renditions feed the clip recipe.
Every lane is credited and takedown-checked. Pinterest stays absent from the worker's own collector (HandNavigate
handles it). See docs/research/sourcing-and-selection.md.

How a run chooses (see pipeline/selection.py):
1. Arms are (site, search). Past outcomes of each arm's sources give a Beta posterior and Thompson sampling orders the
   arms, so searches that turn into stickers get more of the budget and new ones still get explored.
2. Inside an arm, candidates are scored before download: popularity on the provider, relevance of title and tags to
   the search, licence risk and shape fit for a 512x512 sticker. Known URLs and takedowns are skipped.
3. Picks are spread round-robin across arms, capped per run and per IST day (settings.harvest).
The scores ride along in source_images.prescreen.harvest; prescreen turns them into a ranking bonus for the vision
budget, never into publish quality.

Searches about children are not harvested: real photos of kids are not sticker material for us.
"""
from __future__ import annotations

import hashlib
import random
from collections import Counter
from dataclasses import asdict, dataclass
from datetime import datetime, timedelta
from typing import Any
from urllib.parse import urlsplit

import httpx

from ..imaging.decode import EXTENSIONS, IMAGE_MIMES, VIDEO_MIMES, DecodeError, sniff_mime
from ..lexicon import lexical_flags
from ..store.base import SOURCES_BUCKET, Row, StoreError
from ..textutil import clean_text
from ..timeutil import parse_iso
from .context import Context
from .intake import MAX_BYTES, probe
from .selection import OutcomeStats, rank_percentiles, relevance, spread, thompson_order
from .source_search import SourceSearchError, _https, _json, client, search_commons

IMGFLIP_API = "https://api.imgflip.com/get_memes"
OPENVERSE_API = "https://api.openverse.org/v1/images/"
IMGUR_SEARCH = "https://imgur.com/search/score/all.json"
REDDIT_SEARCH = "https://www.reddit.com/search.json"
GIPHY_SEARCH = "https://api.giphy.com/v1/gifs/search"
IMGFLIP_ARM = "meme templates"
WIKIMEDIA_VIDEO = "wikimedia_video"  # dispatch/site key for the Commons WebM arm (credit stays Wikimedia Commons)
HISTORY = timedelta(days=30)
MIN_SIDE = 300
MIN_SCORE = 0.35
MIN_RELEVANCE = 0.34
MAX_ARMS_PER_RUN = 8       # provider calls per run stay small and polite
OPENVERSE_PAGE = 20        # the anonymous page-size limit
# Short-clip caps so the video arms only stage material the `clip` recipe can use (it trims to <= 3 s anyway).
MAX_CLIP_SECONDS = 15.0
MAX_VIDEO_BYTES = 8_000_000
IMGUR_EXTS = frozenset({".jpg", ".jpeg", ".png", ".gif", ".mp4"})
REDDIT_EXTS = frozenset({".jpg", ".jpeg", ".png", ".gif"})


class RiskSourceUnavailable(SourceSearchError):
    """A take-risk provider cannot run from here: it needs an API key, or its host is unreachable/blocked.
    The adapter still ships and its setting stays, but the arm is skipped (inert) rather than erroring."""

# Searches that tend to give sticker-able bases on CC/public-domain sources: expressive animals, festivals, chai,
# cricket and office life. The owner's settings.harvest.topics come first.
# Reaction/expression-first: a sticker needs one clear feeling at thumbnail size, so searches name an
# expression or a reaction, not an object or a scene (a cassette-tape or rangoli photo is correctly skipped by
# the model). Expressive animal faces work on the CC image sources; the reaction phrases work on the meme sources
# (imgur). The bandit then shifts the budget to whichever actually becomes stickers.
THEMES: tuple[str, ...] = (
    # expressive animals (CC image sources do these well)
    "surprised cat", "cat yawning", "grumpy cat face", "dog side eye", "puppy head tilt", "monkey face",
    "goat screaming", "owl staring", "shocked parrot", "sleepy dog",
    # reaction expressions (meme sources do these well)
    "facepalm reaction", "eye roll", "shocked face", "crying laughing", "mind blown", "confused face",
    "awkward smile", "disappointed face", "angry reaction", "clapping hands", "shrug", "thumbs up reaction",
    "side eye meme", "unimpressed face",
    # desi reaction moments
    "cricket celebration", "indian wedding dance", "office meeting tired",
)
CHILD_WORDS = frozenset({"baby", "babies", "kid", "kids", "child", "children", "toddler", "infant", "boy", "girl",
                         "school", "student", "students"})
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
        label = f"CC {code.upper()} {row.get('license_version') or ''}".replace("CC CC0", "CC0").replace("CC PDM", "PDM")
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


def wikimedia_video(http: httpx.Client, query: str) -> list[Pick]:
    """Short Wikimedia Commons WebM clips (keyless, permitted), capped by duration and size so only brief
    reaction beats are staged. They feed the real-video `clip` recipe; credit stays Wikimedia Commons."""
    found = search_commons(http, query, "video", OPENVERSE_PAGE)
    picks = []
    for index, cand in enumerate(found):
        if cand.restrictions:  # trademark/personality-rights notes: leave for an editor
            continue
        if (cand.duration is not None and cand.duration > MAX_CLIP_SECONDS) \
                or (cand.bytes is not None and cand.bytes > MAX_VIDEO_BYTES):
            continue
        title = cand.title.removeprefix("File:")
        picks.append(Pick(
            site=WIKIMEDIA_VIDEO, arm=query, title=clean_text(title, 200), key=cand.key, page_url=cand.page_url,
            source_url=cand.source_url, author=cand.author,
            license=clean_text(" ".join(filter(None, (cand.license, cand.license_url))), 300),
            popularity=round(1 - index / max(1, len(found)), 3), relevance=relevance(query, title),
            license_risk=license_risk(cand.license), fit=video_fit(cand.width, cand.height)))
    return picks


def _search_relevance(query: str, *texts: Any) -> float:
    """Results a provider returned for `query` are relevant by construction, so keep a floor that survives the
    run-time relevance filter while still rewarding a title that repeats the search words."""
    return round(max(0.5, relevance(query, *texts)), 3)


def imgur(http: httpx.Client, query: str, env: Any) -> list[Pick]:
    """Imgur public search (keyless clientless JSON). Owner-accepted risk lane; credited as found and
    takedown-checked. Animated posts (.gif/.mp4) feed the clip recipe."""
    data = _json(http, IMGUR_SEARCH, {"q": query})
    rows = data.get("data")
    if not isinstance(rows, list):
        raise SourceSearchError("Imgur returned no data field")
    items = [r for r in rows if isinstance(r, dict) and not r.get("is_album") and not r.get("nsfw")
             and isinstance(r.get("hash"), str) and isinstance(r.get("ext"), str)
             and r["ext"].lower() in IMGUR_EXTS]
    popularity = rank_percentiles([float(r.get("points") or 0) for r in items]) if items else []
    picks = []
    for row, pop in zip(items, popularity, strict=True):
        ext = row["ext"].lower()
        title = clean_text(row.get("title"), 200) or "Imgur post"
        animated = bool(row.get("animated")) or ext in (".gif", ".mp4")
        picks.append(Pick(
            site="imgur", arm=query, title=title, key=str(row["hash"])[:60],
            page_url=f"https://imgur.com/{row['hash']}", source_url=f"https://i.imgur.com/{row['hash']}{ext}",
            author=clean_text(row.get("account_url"), 120), license="As found (Imgur user upload)",
            popularity=pop, relevance=_search_relevance(query, title, row.get("description")),
            license_risk=AS_FOUND_RISK,
            fit=video_fit(row.get("width"), row.get("height")) if animated
            else shape_fit(row.get("width"), row.get("height"))))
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
            popularity=pop, relevance=_search_relevance(query, title), license_risk=AS_FOUND_RISK, fit=0.6))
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
            relevance=_search_relevance(query, title), license_risk=AS_FOUND_RISK,
            fit=video_fit(original.get("width"), original.get("height"))))
    return picks


PROVIDERS = {"openverse": openverse, "wikimedia": wikimedia}
RISK_PROVIDERS = {"imgur": imgur, "reddit": reddit, "giphy": giphy}


def searches(ctx: Context) -> list[str]:
    protected = [name.lower() for name in ctx.protected if name]
    seen: set[str] = set()
    out: list[str] = []
    for topic in (*ctx.settings.harvest.topics, *THEMES):
        key = " ".join(topic.lower().split())
        if (not key or key in seen or lexical_flags(key) & {"explicit", "slur"} or CHILD_WORDS & set(key.split())
                or any(name in key for name in protected)):
            continue
        seen.add(key)
        out.append(key)
    return out


def arms_for(ctx: Context) -> list[tuple[str, str]]:
    cfg = ctx.settings.harvest
    sources = cfg.sources
    arms: list[tuple[str, str]] = [("imgflip", IMGFLIP_ARM)] if "imgflip" in sources else []
    topics = searches(ctx)
    for site in sources:
        if site in PROVIDERS:
            arms += [(site, topic) for topic in topics]
    if cfg.video and "wikimedia" in sources:  # keyless Commons WebM arm for the clip recipe
        arms += [(WIKIMEDIA_VIDEO, topic) for topic in topics]
    for site in cfg.risk_sources:  # take-risk lane (owner decision 2026-12-03); key-less providers only run here
        if site in RISK_PROVIDERS:
            arms += [(site, topic) for topic in topics]
    return arms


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
    stats = OutcomeStats.from_rows(history)
    rng = rng or random.Random()
    arms = arms_for(ctx)
    if not arms:
        return {"skipped": "no_sources"}
    ordered = thompson_order(arms, {arm: stats.arm(*arm) for arm in arms}, rng)[:MAX_ARMS_PER_RUN]
    counts: Counter[str] = Counter(today=today, quota=quota)
    own = http is None
    http = http or client()
    inert: set[str] = set()
    try:
        groups: list[list[Pick]] = []
        imgflip_cache: list[Pick] | None = None
        for site, topic in ordered:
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
                if site not in inert:  # a shipped-but-inert risk source (needs key / unreachable): record once
                    counts[f"risk_inert_{site}"] += 1
                    inert.add(site)
                continue
            except SourceSearchError:
                counts[f"provider_error_{site}"] += 1
                continue
            counts["arms_tried"] += 1
            found = [p for p in found if p.score >= MIN_SCORE and p.fit > 0
                     and (p.site == "imgflip" or p.relevance >= MIN_RELEVANCE)]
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
    return dict(counts)
