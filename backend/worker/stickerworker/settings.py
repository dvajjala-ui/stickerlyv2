"""Owner settings (the `settings` table) with the migration's defaults as fallback."""
from __future__ import annotations

import re
from collections.abc import Mapping
from dataclasses import dataclass
from typing import Any
from uuid import UUID

from .textutil import clean_text

DEFAULT_ROWS: dict[str, Any] = {
    # Owner decision 2026-11-11: every safe sticker publishes (no quality hold); the safety policy in
    # policy.py is untouched. Animated recipes (motion/clip) are paused until real video support lands.
    # `adult_caption_share` (2026-12-08, owner: focus on the 18+ humour lane): the share of eligible humour sources
    # (no minors, a humour category) whose caption run also asks for an 18+ humour variant. adult/dark/relationship
    # sources always do. Read from this default when the live row omits it.
    "publish_policy": {"auto_publish": True, "min_quality": 0, "adult_lane": True,
                       "celebrities": "publish", "require_review_sites": [], "adult_caption_share": 0.5},
    # `collector_bonus` (2026-12-08, owner: HandNavigate images first): analyze-queue ranking points per collector,
    # added by prescreen to the stored ranking score (never to publish quality). Read from this default when the live
    # row omits it.
    "budgets": {"vision_per_day": 60, "text_per_day": 400, "image_gen_per_day": 0,
                "max_new_stickers_per_day": 120, "collector_bonus": {"handnavigate": 2.0}},
    # Owner decision 2026-12-03: no animal stickers. "animals" is still a valid category an owner can switch
    # back on; while it is off, policy.screen_source rejects plain animal sources (`animal_content_off`).
    "categories": {"enabled": ["reactions", "funny", "hinglish", "movies", "old_movies", "songs", "memes",
                               "dark", "relationship", "office", "festivals", "baby", "trending", "adult"]},
    "quality_gate": {"enabled": False, "min_score": 60, "vision_judge": False, "judge_band": 20},
    # Owner decision 2026-12-03: real video stickers. `clip` turns genuine GIF/MP4/WebM motion into animated
    # stickers (not the old `motion` zoom-on-a-still, which the owner dislikes and stays off). `clip_review`
    # "auto" lets a clip whose whole length was safety-checked publish like any sticker; "always" keeps every
    # source clip in private review (migration 20261203000002 writes the same row).
    "recipes": {"motion": False, "clip": True, "clip_review": "auto"},
    # Pack composition. `series_min` is how many stickers a series pack needs before it publishes (owner chose 8).
    # At low volume a lower value surfaces packs sooner; WhatsApp allows 3-30 per pack.
    "packs": {"series_min": 8},
    "pack_themes": [],
    # Off until HandNavigate is pointed at this project (migration 20261202000002 seeds the same row).
    # `learned` / `adult_share` (2026-12-08): learned topics per daily plan, and the share of the day's plan topics
    # that are 18+ humour searches while publish_policy.adult_lane is on (pipeline/taste.py). Read from these
    # defaults when the live row omits them.
    "collect": {"enabled": False, "daily_images": 100, "job_size": 25, "topics_per_job": 3,
                "sources": ["pinterest", "reddit", "imgflip", "flickr"], "owner_topics": [],
                "learned": 6, "adult_share": 0.33},
    # The worker's own collector (pipeline/harvest.py): permitted sources only, ranked before download.
    # `video` adds the keyless Wikimedia Commons WebM arm (short clips for the `clip` recipe). `risk_sources`
    # is the take-risk lane (owner decision 2026-12-03): extra image/GIF/video providers that the permitted
    # lane excludes. Each is credited and takedown-checked; any provider that needs an API key stays inert until
    # the key is set via env. `video`/`risk_sources` are read from defaults when the live `harvest` row omits them.
    # 2026-12-08: `learned` searches from the taste profile are tried ahead of occasions/themes; `adult_share` caps
    # the share of a run's provider calls spent on 18+ humour searches; `backlog_pause` makes harvest step back while
    # that many HandNavigate sources wait for prescreen/analysis (0 = never). All read from defaults when omitted.
    "harvest": {"enabled": True, "daily_images": 30, "per_run": 6, "sources": ["imgflip", "openverse", "wikimedia"],
                "topics": [], "video": True, "risk_sources": ["imgur"],
                "learned": 4, "adult_share": 0.25, "backlog_pause": 20},
}

HARVEST_SOURCES = ("imgflip", "openverse", "wikimedia")
# Take-risk lane providers (owner accepts the ToS/takedown risk). `imgur` needs IMGUR_CLIENT_ID since its keyless
# search JSON started answering HTTP 429 "over capacity" to every request (Dec 2026); `reddit` ships as an adapter
# but is blocked without the right access/host (needs-review); `giphy` needs GIPHY_API_KEY. A provider without its
# key stays inert (recorded once per run). See docs/research/sourcing-and-selection.md and pipeline/harvest.py.
RISK_SOURCES = ("imgur", "reddit", "giphy")

# Mirrors the migration seed; the database table is authoritative in production.
DEFAULT_PROTECTED_PEOPLE: tuple[tuple[str, str], ...] = (
    ("Amitabh Bachchan", "Delhi HC 2022 order"),
    ("Anil Kapoor", "Delhi HC 2023 order (incl. GIFs, jhakaas)"),
    ("Aishwarya Rai Bachchan", "Delhi HC 2025 order"),
    ("Abhishek Bachchan", "Delhi HC 2025 order"),
    ("Karan Johar", "Delhi HC 2025 order"),
    ("Hrithik Roshan", "Delhi HC 2025 order"),
    ("Jackie Shroff", "Delhi HC 2024 order (memes partly allowed)"),
    ("Arijit Singh", "Bombay HC 2024 order"),
)

CELEBRITY_MODES = ("publish", "review", "block")
CLIP_REVIEW_MODES = ("auto", "always")


@dataclass(frozen=True)
class PublishPolicy:
    """`adult_caption_share` (0..1) only decides how often a caption run *asks* for an 18+ humour variant
    (pipeline/captions.py); every variant still passes policy.py and the safety judge unchanged."""
    auto_publish: bool = True
    min_quality: int = 0
    adult_lane: bool = True
    celebrities: str = "publish"
    require_review_sites: frozenset[str] = frozenset()
    adult_caption_share: float = 0.5


COLLECTOR_BONUS_RANGE = (-5.0, 5.0)


@dataclass(frozen=True)
class Budgets:
    """`collector_bonus`: analyze-queue ranking points per collector (pipeline/prescreen.py), so the scarce vision
    budget goes to e.g. HandNavigate's sources first. Ranking only: create never counts it as quality."""
    vision_per_day: int = 60
    text_per_day: int = 400
    image_gen_per_day: int = 0
    max_new_stickers_per_day: int = 120
    collector_bonus: tuple[tuple[str, float], ...] = (("handnavigate", 2.0),)

    def bonus_for(self, collector: Any) -> float:
        key = str(collector or "").strip().lower()
        return next((points for name, points in self.collector_bonus if name == key), 0.0)


@dataclass(frozen=True)
class QualityGate:
    """Stickers that would publish but score below `min_score` (0-100) are held for an admin.

    Off by default (owner decision 2026-11-11: show every safe sticker). `vision_judge` (off by default)
    asks the vision model about stickers whose local score is within `judge_band` of `min_score`; it
    spends budgets.vision_per_day, one image per sticker.
    """
    enabled: bool = False
    min_score: int = 60
    vision_judge: bool = False
    judge_band: int = 20


@dataclass(frozen=True)
class Recipes:
    """Animated recipe switches.

    `clip` turns genuine GIF/MP4/WebM motion into animated stickers (owner decision 2026-12-03: real video
    stickers, on by default). `motion` = the old zoom/pop/typewriter variants of a *static* sticker; it stays
    off because the owner dislikes the fake "growing image" zoom.

    `clip_review` decides where a finished source clip goes. "auto": a clip whose vision analysis saw a
    filmstrip of at least `create.MIN_CLIP_FRAMES_ANALYZED` frames takes the normal policy/gate path and can
    publish; a clip analysed from its poster frame alone still waits in private review. "always": every source
    clip is a private draft until an admin has watched the whole animation.
    """
    motion: bool = False
    clip: bool = True
    clip_review: str = "auto"


@dataclass(frozen=True)
class Packs:
    """Pack composition knobs. `series_min` (3-30) is the sticker count a series pack reaches before it publishes.
    Default 8 (owner decision 2026-11-11). Lower it to surface packs sooner at low volume."""
    series_min: int = 8


@dataclass(frozen=True)
class PackTheme:
    id: str
    category: str
    title: str
    description: str
    sticker_ids: tuple[str, ...]


@dataclass(frozen=True)
class Collect:
    """Daily HandNavigate plan: up to `daily_images` per IST day, in jobs of `job_size` images and
    `topics_per_job` topics, searched on `sources`. Order: `owner_topics`, then up to `learned` topics from the
    taste profile (with `adult_share` of the day's topics as 18+ humour searches while the adult lane is on),
    then trends that look like a sticker situation, seasonal occasions and evergreen searches."""
    enabled: bool = False
    daily_images: int = 100
    job_size: int = 25
    topics_per_job: int = 3
    sources: tuple[str, ...] = ("pinterest", "reddit", "imgflip", "flickr")
    owner_topics: tuple[str, ...] = ()
    learned: int = 6
    adult_share: float = 0.33


@dataclass(frozen=True)
class Harvest:
    """The worker's own collector: up to `daily_images` per IST day, `per_run` per run, from `sources`
    (imgflip, openverse, wikimedia). `topics` are the owner's searches; they and up to `learned` searches from the
    taste profile are tried ahead of the occasions and built-in themes.

    `video` adds the keyless Wikimedia Commons WebM arm (short clips for the `clip` recipe). `risk_sources`
    is the take-risk lane (imgur/reddit/giphy); a provider that needs an API key stays inert until it is set.
    `adult_share` caps the share of a run's provider calls spent on 18+ humour searches (adult lane on only).
    `backlog_pause`: harvest skips a run while this many HandNavigate sources wait for prescreen/analysis and
    shrinks its per-run quota in proportion below that (0 = never step back).
    """
    enabled: bool = True
    daily_images: int = 30
    per_run: int = 6
    sources: tuple[str, ...] = ("imgflip", "openverse", "wikimedia")
    topics: tuple[str, ...] = ()
    video: bool = True
    risk_sources: tuple[str, ...] = ("imgur",)
    learned: int = 4
    adult_share: float = 0.25
    backlog_pause: int = 20


@dataclass(frozen=True)
class Settings:
    publish: PublishPolicy
    budgets: Budgets
    categories: tuple[str, ...]
    quality: QualityGate = QualityGate()
    recipes: Recipes = Recipes()
    packs: Packs = Packs()
    pack_themes: tuple[PackTheme, ...] = ()
    collect: Collect = Collect()
    harvest: Harvest = Harvest()


def _int(value: Any, default: int, low: int = 0, high: int = 1_000_000) -> int:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return default
    return max(low, min(high, int(value)))


def _bool(value: Any, default: bool) -> bool:
    return value if isinstance(value, bool) else default


def _share(value: Any, default: float) -> float:
    """A 0..1 fraction; a missing, boolean or non-numeric value falls back to the default."""
    if isinstance(value, bool) or not isinstance(value, (int, float)) or value != value:  # NaN
        return default
    return round(max(0.0, min(1.0, float(value))), 3)


def _collector_bonus(value: Any, default: tuple[tuple[str, float], ...]) -> tuple[tuple[str, float], ...]:
    """{collector: points} clamped to COLLECTOR_BONUS_RANGE. An explicit mapping (even empty) is honoured, so the
    owner can switch the priority off with {}; anything else falls back to the default."""
    if not isinstance(value, Mapping):
        return default
    low, high = COLLECTOR_BONUS_RANGE
    found: dict[str, float] = {}
    for name, points in value.items():
        key = str(name).strip().lower()
        if (key and key.replace("-", "").replace("_", "").isalnum() and not isinstance(points, bool)
                and isinstance(points, (int, float)) and points == points):
            found.setdefault(key, round(max(low, min(high, float(points))), 2))
    return tuple(found.items())


def _choice(value: Any, allowed: tuple[str, ...], default: str) -> str:
    return value if isinstance(value, str) and value in allowed else default


def _pack_themes(value: Any, categories: tuple[str, ...]) -> tuple[PackTheme, ...]:
    if not isinstance(value, list):
        return ()
    themes: dict[str, PackTheme] = {}
    for item in value:
        if not isinstance(item, Mapping):
            continue
        key, category = item.get("id"), item.get("category")
        title, description, ids = item.get("title"), item.get("description", ""), item.get("sticker_ids")
        if (not isinstance(key, str) or len(key) > 60 or not re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", key)
                or category not in categories or not isinstance(title, str) or not isinstance(description, str)
                or not isinstance(ids, list) or not all(isinstance(sid, str) for sid in ids)):
            continue
        title = clean_text(title, 80)
        if not title:
            continue
        try:
            approved = tuple(dict.fromkeys(str(UUID(sid)) for sid in ids))
        except ValueError:
            continue
        themes.setdefault(key, PackTheme(key, category, title, clean_text(description, 200), approved))
    return tuple(themes.values())


def parse_settings(rows: Mapping[str, Any]) -> Settings:
    """Build typed settings; invalid or missing values fall back to the defaults."""
    raw_policy = rows.get("publish_policy")
    policy = raw_policy if isinstance(raw_policy, Mapping) else {}
    raw_budgets = rows.get("budgets")
    budgets = raw_budgets if isinstance(raw_budgets, Mapping) else {}
    raw_categories = rows.get("categories")
    categories = raw_categories.get("enabled") if isinstance(raw_categories, Mapping) else None
    raw_gate = rows.get("quality_gate")
    gate = raw_gate if isinstance(raw_gate, Mapping) else {}
    raw_recipes = rows.get("recipes")
    recipes = raw_recipes if isinstance(raw_recipes, Mapping) else {}
    raw_collect = rows.get("collect")
    collect = raw_collect if isinstance(raw_collect, Mapping) else {}
    raw_harvest = rows.get("harvest")
    harvest = raw_harvest if isinstance(raw_harvest, Mapping) else {}
    raw_packs = rows.get("packs")
    packs = raw_packs if isinstance(raw_packs, Mapping) else {}
    defaults = DEFAULT_ROWS
    sites = policy.get("require_review_sites")
    celebrities = policy.get("celebrities")
    enabled = tuple(dict.fromkeys(str(c).strip().lower() for c in categories if str(c).strip())) \
        if isinstance(categories, list) else ()
    enabled = enabled or tuple(defaults["categories"]["enabled"])
    return Settings(
        publish=PublishPolicy(
            auto_publish=_bool(policy.get("auto_publish"), True),
            min_quality=_int(policy.get("min_quality"), defaults["publish_policy"]["min_quality"], 0, 10),
            adult_lane=_bool(policy.get("adult_lane"), True),
            celebrities=celebrities if celebrities in CELEBRITY_MODES else "publish",
            require_review_sites=frozenset(str(s).strip().lower() for s in sites if str(s).strip())
            if isinstance(sites, list) else frozenset(),
            adult_caption_share=_share(policy.get("adult_caption_share"),
                                       defaults["publish_policy"]["adult_caption_share"]),
        ),
        budgets=Budgets(
            vision_per_day=_int(budgets.get("vision_per_day"), defaults["budgets"]["vision_per_day"]),
            text_per_day=_int(budgets.get("text_per_day"), defaults["budgets"]["text_per_day"]),
            image_gen_per_day=_int(budgets.get("image_gen_per_day"), 0),
            max_new_stickers_per_day=_int(budgets.get("max_new_stickers_per_day"),
                                          defaults["budgets"]["max_new_stickers_per_day"]),
            collector_bonus=_collector_bonus(budgets.get("collector_bonus"),
                                             tuple(defaults["budgets"]["collector_bonus"].items())),
        ),
        categories=enabled,
        quality=QualityGate(
            enabled=_bool(gate.get("enabled"), defaults["quality_gate"]["enabled"]),
            min_score=_int(gate.get("min_score"), defaults["quality_gate"]["min_score"], 0, 100),
            vision_judge=_bool(gate.get("vision_judge"), False),
            judge_band=_int(gate.get("judge_band"), defaults["quality_gate"]["judge_band"], 0, 100),
        ),
        recipes=Recipes(
            motion=_bool(recipes.get("motion"), defaults["recipes"]["motion"]),
            clip=_bool(recipes.get("clip"), defaults["recipes"]["clip"]),
            clip_review=_choice(recipes.get("clip_review"), CLIP_REVIEW_MODES, defaults["recipes"]["clip_review"]),
        ),
        packs=Packs(series_min=_int(packs.get("series_min"), defaults["packs"]["series_min"], 3, 30)),
        pack_themes=_pack_themes(rows.get("pack_themes"), enabled),
        collect=Collect(
            enabled=_bool(collect.get("enabled"), False),
            daily_images=_int(collect.get("daily_images"), defaults["collect"]["daily_images"], 0, 500),
            job_size=_int(collect.get("job_size"), defaults["collect"]["job_size"], 1, 100),
            topics_per_job=_int(collect.get("topics_per_job"), defaults["collect"]["topics_per_job"], 1, 10),
            sources=_slugs(collect.get("sources"), tuple(defaults["collect"]["sources"]), 8),
            owner_topics=_topics(collect.get("owner_topics")),
            learned=_int(collect.get("learned"), defaults["collect"]["learned"], 0, 20),
            adult_share=_share(collect.get("adult_share"), defaults["collect"]["adult_share"]),
        ),
        harvest=Harvest(
            enabled=_bool(harvest.get("enabled"), defaults["harvest"]["enabled"]),
            daily_images=_int(harvest.get("daily_images"), defaults["harvest"]["daily_images"], 0, 200),
            per_run=_int(harvest.get("per_run"), defaults["harvest"]["per_run"], 1, 30),
            sources=tuple(s for s in _slugs(harvest.get("sources"), tuple(defaults["harvest"]["sources"]), 8)
                          if s in HARVEST_SOURCES),
            topics=_topics(harvest.get("topics")),
            video=_bool(harvest.get("video"), defaults["harvest"]["video"]),
            risk_sources=_risk_sources(harvest.get("risk_sources"),
                                       tuple(defaults["harvest"]["risk_sources"])),
            learned=_int(harvest.get("learned"), defaults["harvest"]["learned"], 0, 8),
            adult_share=_share(harvest.get("adult_share"), defaults["harvest"]["adult_share"]),
            backlog_pause=_int(harvest.get("backlog_pause"), defaults["harvest"]["backlog_pause"], 0, 1000),
        ),
    )


def _risk_sources(value: Any, default: tuple[str, ...]) -> tuple[str, ...]:
    """Known risk-lane providers in order. An explicit list (even empty) is honoured so the owner can switch
    the lane off; a missing or invalid value falls back to the default."""
    if not isinstance(value, list):
        return default
    return tuple(dict.fromkeys(s for s in (str(v).strip().lower() for v in value) if s in RISK_SOURCES))


def _slugs(value: Any, default: tuple[str, ...], limit: int) -> tuple[str, ...]:
    if not isinstance(value, list):
        return default
    found = tuple(dict.fromkeys(s for s in (str(v).strip().lower() for v in value) if s and s.replace("-", "").isalnum()))
    return found[:limit] or default


def _topics(value: Any) -> tuple[str, ...]:
    if not isinstance(value, list):
        return ()
    cleaned = (" ".join(str(v).split())[:80] for v in value)
    return tuple(dict.fromkeys(t for t in cleaned if len(t) >= 3))[:40]
