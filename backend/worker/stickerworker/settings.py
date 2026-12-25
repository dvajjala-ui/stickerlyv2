"""Owner settings (the `settings` table) with the migration's defaults as fallback."""
from __future__ import annotations

import re
from collections.abc import Mapping
from dataclasses import dataclass, field
from typing import Any
from uuid import UUID

from .lexicon import GAALI_MODES
from .textutil import clean_text, tokens

DEFAULT_ROWS: dict[str, Any] = {
    # Owner decision 2026-12-09: no screening, approval or review rounds. Every sticker that passes the hard safety
    # rules in policy.py goes straight to the public catalogue. What is left here are content choices:
    # `celebrities` / `politics` are "publish" or "block" (an older stored "review" reads as "publish"), `adult_lane`
    # switches the 18+ humour lane. The old review knobs (`auto_publish`, `min_quality`, `require_review_sites`) are
    # ignored if a stored row still carries them.
    # `adult_caption_share` (2026-12-08, owner: focus on the 18+ humour lane): the share of eligible humour sources
    # (no minors, a humour category) whose caption run also asks for an 18+ humour variant. adult/dark/relationship
    # sources always do. Read from this default when the live row omits it.
    "publish_policy": {"adult_lane": True, "celebrities": "publish", "politics": "publish",
                       "adult_caption_share": 0.5,
                       # Gaali in our own 18+ captions (owner, 23 Dec 2026: "masked ... or short forms", never spelled
                       # out): "masked" allows MC, BC, BSDK, MF and starred words (chu***a, f**k), "short" only the
                       # short forms, "off" none. Collected pictures are not affected.
                       "gaali_captions": "masked"},
    # `collector_bonus` (2026-12-08, owner: HandNavigate images first): analyze-queue ranking points per collector,
    # added by prescreen to the stored ranking score (never to publish quality). Read from this default when the live
    # row omits it. `creator` (23 Dec): somebody is waiting for their own upload, so it goes before collected pictures.
    "budgets": {"vision_per_day": 60, "text_per_day": 400, "image_gen_per_day": 0,
                "max_new_stickers_per_day": 120, "collector_bonus": {"handnavigate": 2.0, "creator": 5.0}},
    # Owner decision 2026-12-03: no animal stickers. "animals" is still a valid category an owner can switch
    # back on; while it is off, policy.screen_source rejects plain animal sources (`animal_content_off`).
    "categories": {"enabled": ["reactions", "funny", "hinglish", "movies", "old_movies", "songs", "memes",
                               "dark", "relationship", "office", "festivals", "baby", "trending", "adult"]},
    # The quality gate only scores and records (2026-12-09: it never holds a sticker). `enabled` / `min_score` mark
    # the weak ones in the run report; `vision_judge` asks the vision model about stickers near that line.
    # `sticker_judge` (10 Dec 2026): what the judge of the finished sticker (ai/sticker_judge.py, needs JUDGE_API_KEY)
    # does: "enforce" keeps back a sticker it would not send or scores below `judge_min_score` (0-10), "record" only
    # stores its verdict, "off" never asks. `judge_per_run`: the most stickers one run may show it.
    "quality_gate": {"enabled": False, "min_score": 60, "vision_judge": False, "judge_band": 20,
                     "sticker_judge": "enforce", "judge_min_score": 6, "judge_per_run": 60,
                     "refuse_duplicates": True},
    # "Is it a sticker?" (owner, 10 Dec 2026: "they are memes, not stickers"; pipeline/stickerfit.py). A picture that
    # fails is kept with its analysis and not published. `min_score`: the vision model's sticker_score (0-10) a
    # picture needs; `max_words`: the most words already on a picture; `stock_min_score`: the score a stock-library
    # photo (Openverse, Wikimedia) needs. Read from these defaults when the live table has no `sticker_fit` row.
    "sticker_fit": {"enabled": True, "min_score": 5, "max_words": 12, "stock_min_score": 8, "min_letters": 5},
    # Collection filters (owner, 20 Dec 2026): the non-safety reasons prescreen (pipeline/prescreen.py) drops a
    # collected picture, each with an off switch so it can be let through to analysis instead. `scan` is the master:
    # off skips every gate below at once. These NEVER switch off a takedown match or the content hard rules
    # (policy.py: explicit, minors, slurs, protected people, real-person sexualisation) — those always run.
    # `duplicates`: drop a near-duplicate of a picture we already have. `quality`: drop too small / extreme aspect /
    # blank. `motion`: drop a "clip" that does not move. Read from these defaults when the live row omits them.
    # 24 Dec 2026: `same_picture` is the share of a picture's detail that must be the same for a crop or another size of
    # a picture we have to count as a duplicate too (pipeline/twins.py; 0 = off). `checkerboard`: make a checkerboard
    # printed into a picture transparent, and drop the picture when that fails. `mark_penalty`: points a picture with a
    # web address or @handle on it waits behind clean ones for reading (pipeline/marks.py; 0 = off).
    "screening": {"scan": True, "duplicates": True, "quality": True, "motion": True, "same_picture": 0.8,
                  "checkerboard": True, "mark_penalty": 1.5},
    # Owner decision 2026-12-03: real video stickers. `clip` turns genuine GIF/MP4/WebM motion into animated
    # stickers (not the old `motion` zoom-on-a-still, which the owner dislikes and stays off). `clip_review` is
    # still parsed (migration 20261203000002 writes the row) but no longer used: since 2026-12-09 a clip publishes
    # like any other sticker once the safety rules pass.
    # `bare_reactions` (owner, 24 Dec 2026): a picture or clip whose face or gesture says it all goes out without our
    # line, filling the canvas (pipeline/words.py). `caption_share` of those still ask the caption writer and wear its
    # line when it is truly strong. Read from these defaults when the live row omits them.
    "recipes": {"motion": False, "clip": True, "clip_review": "auto", "bare_reactions": True, "caption_share": 0.25},
    # Building packs (owner decision 2026-12-09, pipeline/packs.py): every published sticker joins the open pack
    # whose meta matches it best; a pack goes public at `publish_at` stickers and stops taking new ones at `max_size`
    # (WhatsApp allows 3-30). `weekly` additionally releases, once a week (first run after Sunday 00:00 IST), every
    # building pack with at least `weekly_min` stickers (never below 3). The older `series_min` key is ignored.
    "packs": {"publish_at": 12, "max_size": 15, "weekly": False, "weekly_min": 6},
    "pack_themes": [],
    # Community moderation (enforced by the database trigger from migration 20261204000001, not by the worker):
    # content is hidden once this many distinct people reported it. Owner decision 2026-12-09: 3 (was 5); migration
    # 20261209000001_three_reports_hide.sql moved the SQL function's fallback and a stored 5 to 3 (applied to live).
    "moderation": {"auto_hide_reports": 3},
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
                "topics": [], "stock": False, "video": True, "risk_sources": ["imgur"],
                "learned": 4, "adult_share": 0.25, "backlog_pause": 20},
    # The GPT editor (owner, 10 Dec 2026; stickerworker/editor/, on the owner's VPS). `captions`: "gpt" makes the
    # create stage ask the editor for a picture's caption lines (editor/mailbox.py) and wait up to `wait_minutes` for
    # them before its own writer takes over; "off" never asks. Read from these defaults when there is no `editor` row.
    # `models`: the Codex model and reasoning effort per editor task (10 Dec bench on the VPS: Luna reads the news as
    # well as Sol, faster and with fewer tokens; Sol writes the sharpest lines; Terra is built for pictures). "low" is
    # the lowest effort Codex accepts.
    # Picture metadata (ai/metadata.py; worker `metadata` command). `enabled` off until a GEMINI_API_KEY is set and
    # the owner turns it on; `per_day` caps calls so a free tier is not blown; `backfill` enriches already-published
    # stickers' pictures first. Collected public pictures only; never a user's own upload or the 18+ vault.
    # `confirm`: a waiting picture that already has a complete reading from outside the worker gets a short safety check
    # by the same model instead of a whole new reading (pipeline/confirm.py); the owner turns it on.
    "metadata": {"enabled": False, "per_day": 60, "backfill": True, "confirm": False, "confirm_per_day": 100},
    # Film details and film packs (owner, 23 Dec 2026; pipeline/details.py, titles.py, pipeline/packs.py). `fields`
    # writes the film, line, song, reaction and printed words to published stickers: migration 20261224000005 adds the
    # columns and turns it on, so it stays off here. `wikidata` checks a title's name on Wikidata; `packs` makes packs
    # of one film. `min_confidence`: how sure the reader must be before a value counts.
    "film": {"fields": False, "wikidata": False, "packs": False, "min_confidence": 0.8},
    # Sticker art from the image model (pipeline/art.py, worker `art` stage; needs the Cloudflare keys). `restyle`
    # redraws kept-back collected pictures, `trending` draws invented characters for the day's trends and occasions.
    # Both off until the owner has seen samples (`stickerworker art-samples`). `per_day`: pictures a day for both
    # together. `neurons_per_day`: stop drawing once the Cloudflare account has used this many of its 10,000 free
    # neurons that day; the metadata fallback uses the same ones, so half is left for it. One picture costs about 110.
    "art": {"restyle": False, "trending": False, "per_day": 10, "neurons_per_day": 5000},
    # Caption embeddings (ai/embeddings.py; worker `embed` command). `enabled` runs the backfill; `dedupe` lets
    # create refuse a caption almost identical to one already published (off until the owner has seen samples);
    # `threshold` is the cosine score above which two captions count as the same.
    "embeddings": {"enabled": False, "per_day": 200, "dedupe": False, "threshold": 0.93},
    "editor": {"captions": "off", "wait_minutes": 120,
               "models": {"trends": {"model": "gpt-6-luna", "effort": "low"},
                          "captions": {"model": "gpt-6.2-sol", "effort": "low"},
                          "review": {"model": "gpt-6.1-terra", "effort": "low"}}},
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

# Owner content switches for famous people and politics. "review" was a third mode until 2026-12-09; a stored
# "review" (or anything else unknown) now reads as "publish" because there are no review rounds any more.
CONTENT_MODES = ("publish", "block")
EDITOR_CAPTION_MODES = ("off", "gpt")
EDITOR_TASKS = ("trends", "captions", "review")
EDITOR_EFFORTS = ("low", "medium", "high")
_MODEL_NAME = re.compile(r"[a-z0-9][a-z0-9.\-]{1,47}")
CLIP_REVIEW_MODES = ("auto", "always")


@dataclass(frozen=True)
class PublishPolicy:
    """Owner content choices (owner decision 2026-12-09: nothing waits for review; every sticker that passes the hard
    rules in policy.py publishes).

    `celebrities`: "publish" or "block" (a recognised famous person rejects the source as `celebrity_blocked`;
    court-protected people are always rejected). `politics`: "publish" or "block" for politicians, parties, elections
    and government (`politics_blocked` / `politics_caption_blocked`). `adult_lane` switches the 18+ humour lane.
    `adult_caption_share` (0..1) only decides how often a caption run *asks* for an 18+ humour variant
    (pipeline/captions.py); every variant still passes policy.py and the safety judge unchanged."""
    adult_lane: bool = True
    celebrities: str = "publish"
    politics: str = "publish"
    adult_caption_share: float = 0.5
    gaali_captions: str = "masked"  # lexicon.GAALI_MODES: gaali in captions we write (policy.own_caption)


COLLECTOR_BONUS_RANGE = (-5.0, 5.0)
JUDGE_MODES = ("off", "record", "enforce")


@dataclass(frozen=True)
class Budgets:
    """`collector_bonus`: analyze-queue ranking points per collector (pipeline/prescreen.py), so the scarce vision
    budget goes to e.g. HandNavigate's sources first. Ranking only: create never counts it as quality."""
    vision_per_day: int = 60
    text_per_day: int = 400
    image_gen_per_day: int = 0
    max_new_stickers_per_day: int = 120
    collector_bonus: tuple[tuple[str, float], ...] = (("handnavigate", 2.0), ("creator", 5.0))

    def bonus_for(self, collector: Any) -> float:
        key = str(collector or "").strip().lower()
        return next((points for name, points in self.collector_bonus if name == key), 0.0)


@dataclass(frozen=True)
class QualityGate:
    """Render quality scoring (pipeline/gate.py). It scores and records every sticker but never holds one (owner
    decision 2026-12-09). With `enabled`, stickers scoring below `min_score` (0-100) are listed in the run report.

    `vision_judge` (off by default) asks the vision model about stickers whose local score is within `judge_band`
    of `min_score`; it spends budgets.vision_per_day, one image per sticker, and only refines the recorded score.
    """
    enabled: bool = False
    min_score: int = 60
    vision_judge: bool = False
    judge_band: int = 20
    # The judge of the finished sticker at chat size (ai/sticker_judge.py; owner, 10 Dec 2026: quality is the
    # bottleneck). It runs only when JUDGE_API_KEY is set. "enforce": a sticker it would not send, or scores below
    # `judge_min_score`, is not published and its source is kept; "record": the verdict is only stored; "off".
    sticker_judge: str = "enforce"
    judge_min_score: int = 6
    judge_per_run: int = 60
    # A finished sticker that is the same as another source's live one, picture and words, is not published
    # (24 Dec 2026). Off: it is only recorded as `near_duplicate`.
    refuse_duplicates: bool = True


@dataclass(frozen=True)
class StickerFit:
    """"Is it a sticker?" (pipeline/stickerfit.py): what a picture needs before it is made into a sticker. A picture
    that fails is kept with its analysis and not published; nothing is deleted. `enabled` off brings back the
    "use everything" rule of 9 Dec 2026.

    `min_score`: the vision model's sticker_score, 0-10 ("5-6 works with a caption; 3-4 weak; 0-2 not a sticker").
    `max_words`: words already on the picture. At chat size (about 140 px) three lines of four words is what still
    reads. `stock_min_score`: the score a photo from a stock library needs (8: the office-meeting photos that went out
    with a caption on 9 Dec scored 7). `min_letters`: the capital height, in px of a sticker 140 px wide in a chat,
    under which the picture's own words are too small to read (stickerfit.unreadable); 0 switches that rule off.
    """
    enabled: bool = True
    min_score: int = 5
    max_words: int = 12
    stock_min_score: int = 8
    min_letters: int = 5


@dataclass(frozen=True)
class Screening:
    """Collection filters in prescreen (pipeline/prescreen.py): the non-safety reasons a collected picture is dropped,
    each with an off switch. `scan` is the master — off skips every gate below. Turning a gate off lets those pictures
    through to analysis; it never lets through a takedown or anything the content hard rules reject (policy.py),
    which run regardless."""
    scan: bool = True         # master: off = skip the duplicate, quality and motion rejects (takedowns still block)
    duplicates: bool = True   # reject a near-duplicate of a picture we already have
    quality: bool = True      # reject too small, extreme aspect, or blank
    motion: bool = True       # reject a "clip" with no visible motion
    same_picture: float = 0.8  # with `duplicates`: a crop or another size of a picture we have; 0 = whole frames only
    checkerboard: bool = True  # lift a printed checkerboard off a picture, or reject it
    mark_penalty: float = 1.5  # ranking points a marked picture loses in the queue for reading


@dataclass(frozen=True)
class Recipes:
    """Animated recipe switches.

    `clip` turns genuine GIF/MP4/WebM motion into animated stickers (owner decision 2026-12-03: real video
    stickers, on by default). `motion` = the old zoom/pop/typewriter variants of a *static* sticker; it stays
    off because the owner dislikes the fake "growing image" zoom.

    `clip_review` ("auto"/"always") is still parsed so stored rows stay readable, but nothing reads it any more:
    since 2026-12-09 a finished source clip takes the normal safety path and publishes like any sticker.
    """
    motion: bool = False
    clip: bool = True
    clip_review: str = "auto"
    # TODO 20 (B): cut out a single face or character with a white outline instead of putting it on a card. Off until
    # the owner has looked at cut-outs from the real catalog (stickerworker run --local on a sample folder).
    cutout_default: bool = False
    # A strong reaction goes out without words (pipeline/words.py); off = every picture without text gets our line.
    bare_reactions: bool = True
    caption_share: float = 0.25  # 0..1 of the strong reactions that may still wear a truly strong line


PACK_SIZE_RANGE = (3, 30)  # WhatsApp: 3-30 stickers per pack


@dataclass(frozen=True)
class Packs:
    """Building packs (owner decision 2026-12-09, pipeline/packs.py).

    A building pack goes public once `publish_at` of its stickers are published and stops taking stickers at
    `max_size`; the next similar sticker starts the next volume. With `weekly` on, every building pack holding at
    least `weekly_min` stickers also goes public once a week (first compose run after Sunday 00:00 IST).
    All counts stay within WhatsApp's 3-30: `max_size` >= `publish_at`, and 3 <= `weekly_min` <= `publish_at`.
    The pre-2026-12-09 `series_min` key (live row {"series_min": 8}) is ignored: it described daily-built packs.
    """
    publish_at: int = 12
    max_size: int = 15
    weekly: bool = False
    weekly_min: int = 6


@dataclass(frozen=True)
class PackTheme:
    id: str
    category: str
    title: str
    description: str
    sticker_ids: tuple[str, ...]
    reactions: tuple[tuple[str, ...], ...] = ()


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

    `stock` (10 Dec 2026, off): search the stock-photo libraries in `sources` (Openverse, Wikimedia Commons) for
    still pictures. 41 of the 47 stock photos published by 10 Dec were not stickers (pipeline/stickerfit.py), and each
    one had cost an image of the vision budget. Off, only Imgflip's templates and the clip arms are searched; the
    Wikimedia clip arm (`video`) is not affected. Read from this default when the live row omits it.
    """
    enabled: bool = True
    daily_images: int = 30
    per_run: int = 6
    sources: tuple[str, ...] = ("imgflip", "openverse", "wikimedia")
    topics: tuple[str, ...] = ()
    stock: bool = False
    video: bool = True
    risk_sources: tuple[str, ...] = ("imgur",)
    learned: int = 4
    adult_share: float = 0.25
    backlog_pause: int = 20


@dataclass(frozen=True)
class Metadata:
    """The picture-metadata stage's switch (DEFAULT_ROWS["metadata"])."""
    enabled: bool = False
    per_day: int = 60
    backfill: bool = True
    confirm: bool = False
    confirm_per_day: int = 100


@dataclass(frozen=True)
class Film:
    """Film details on stickers and packs of one film (DEFAULT_ROWS["film"])."""
    fields: bool = False
    wikidata: bool = False
    packs: bool = False
    min_confidence: float = 0.8


@dataclass(frozen=True)
class Art:
    """Sticker art from the image model (DEFAULT_ROWS["art"], pipeline/art.py). Both kinds are off by default."""
    restyle: bool = False
    trending: bool = False
    per_day: int = 10
    neurons_per_day: int = 5000


@dataclass(frozen=True)
class Embeddings:
    """The caption-embeddings stage's switch (DEFAULT_ROWS["embeddings"])."""
    enabled: bool = False
    per_day: int = 200
    dedupe: bool = False
    threshold: float = 0.93


@dataclass(frozen=True)
class EditorModel:
    model: str
    effort: str = "low"


def _editor_models(value: Any) -> dict[str, EditorModel]:
    given = value if isinstance(value, Mapping) else {}
    models: dict[str, EditorModel] = {}
    for task in EDITOR_TASKS:
        default = DEFAULT_ROWS["editor"]["models"][task]
        raw = given.get(task) if isinstance(given.get(task), Mapping) else {}
        name = raw.get("model")
        model = name.strip() if isinstance(name, str) and _MODEL_NAME.fullmatch(name.strip()) else default["model"]
        models[task] = EditorModel(model, _choice(raw.get("effort"), EDITOR_EFFORTS, default["effort"]))
    return models


@dataclass(frozen=True)
class Editor:
    """The GPT editor's switch for captions, and its model per task (DEFAULT_ROWS["editor"])."""
    captions: str = "off"
    wait_minutes: int = 120
    models: Mapping[str, EditorModel] = field(default_factory=lambda: _editor_models(None))

    @property
    def gpt_captions(self) -> bool:
        return self.captions == "gpt" and self.wait_minutes > 0


@dataclass(frozen=True)
class Settings:
    publish: PublishPolicy
    budgets: Budgets
    categories: tuple[str, ...]
    quality: QualityGate = QualityGate()
    sticker_fit: StickerFit = StickerFit()
    screening: Screening = Screening()
    recipes: Recipes = Recipes()
    packs: Packs = Packs()
    pack_themes: tuple[PackTheme, ...] = ()
    create_topic: str = ""
    create_format: str = "any"
    # create_focus.gaps (23 Dec): before the usual queue, make the analysed sources that match a curated theme's missing
    # reactions (pipeline/theme_gaps.py). Off by default; every picked source still passes every check.
    create_gaps: bool = False
    collect: Collect = Collect()
    harvest: Harvest = Harvest()
    editor: Editor = field(default_factory=lambda: Editor())
    metadata: Metadata = Metadata()
    film: Film = Film()
    embeddings: Embeddings = Embeddings()
    art: Art = Art()


def _int(value: Any, default: int, low: int = 0, high: int = 1_000_000) -> int:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return default
    return max(low, min(high, int(value)))


def _float(value: Any, default: float, low: float = 0.0, high: float = 1.0) -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return default
    return max(low, min(high, float(value)))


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


def _same_picture(value: Any, default: float) -> float:
    """0 (off) or 0.7 to 1: below that, two jokes on one template would count as the same picture."""
    share = _share(value, default)
    return max(0.7, share) if share > 0 else 0.0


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
        title, description, ids = item.get("title"), item.get("description", ""), item.get("sticker_ids", [])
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
        slots = item.get("reactions", [])
        if not isinstance(slots, list) or any(
            not isinstance(slot, list) or not slot or
            any(not isinstance(alias, str) or not tokens(alias) for alias in slot)
            for slot in slots
        ):
            continue
        reactions = tuple(tuple(slot) for slot in slots[:PACK_SIZE_RANGE[1]])
        themes.setdefault(key, PackTheme(key, category, title, clean_text(description, 200), approved, reactions))
    return tuple(themes.values())


def parse_settings(rows: Mapping[str, Any]) -> Settings:
    """Build typed settings; invalid or missing values fall back to the defaults."""
    raw_focus = rows.get("create_focus")
    focus = raw_focus if isinstance(raw_focus, Mapping) else {}
    focus_topic = focus.get("topic")
    raw_policy = rows.get("publish_policy")
    policy = raw_policy if isinstance(raw_policy, Mapping) else {}
    raw_budgets = rows.get("budgets")
    budgets = raw_budgets if isinstance(raw_budgets, Mapping) else {}
    raw_categories = rows.get("categories")
    categories = raw_categories.get("enabled") if isinstance(raw_categories, Mapping) else None
    raw_gate = rows.get("quality_gate")
    gate = raw_gate if isinstance(raw_gate, Mapping) else {}
    raw_fit = rows.get("sticker_fit")
    fit = raw_fit if isinstance(raw_fit, Mapping) else {}
    raw_screening = rows.get("screening")
    screening = raw_screening if isinstance(raw_screening, Mapping) else {}
    raw_recipes = rows.get("recipes")
    recipes = raw_recipes if isinstance(raw_recipes, Mapping) else {}
    raw_collect = rows.get("collect")
    collect = raw_collect if isinstance(raw_collect, Mapping) else {}
    raw_harvest = rows.get("harvest")
    harvest = raw_harvest if isinstance(raw_harvest, Mapping) else {}
    raw_packs = rows.get("packs")
    packs = raw_packs if isinstance(raw_packs, Mapping) else {}
    raw_editor = rows.get("editor")
    editor = raw_editor if isinstance(raw_editor, Mapping) else {}
    raw_metadata = rows.get("metadata")
    metadata = raw_metadata if isinstance(raw_metadata, Mapping) else {}
    raw_film = rows.get("film")
    film = raw_film if isinstance(raw_film, Mapping) else {}
    raw_art = rows.get("art")
    art = raw_art if isinstance(raw_art, Mapping) else {}
    raw_embeddings = rows.get("embeddings")
    embeddings = raw_embeddings if isinstance(raw_embeddings, Mapping) else {}
    defaults = DEFAULT_ROWS
    enabled = tuple(dict.fromkeys(str(c).strip().lower() for c in categories if str(c).strip())) \
        if isinstance(categories, list) else ()
    enabled = enabled or tuple(defaults["categories"]["enabled"])
    return Settings(
        publish=PublishPolicy(
            adult_lane=_bool(policy.get("adult_lane"), defaults["publish_policy"]["adult_lane"]),
            celebrities=_choice(policy.get("celebrities"), CONTENT_MODES, defaults["publish_policy"]["celebrities"]),
            politics=_choice(policy.get("politics"), CONTENT_MODES, defaults["publish_policy"]["politics"]),
            adult_caption_share=_share(policy.get("adult_caption_share"),
                                       defaults["publish_policy"]["adult_caption_share"]),
            gaali_captions=_choice(policy.get("gaali_captions"), GAALI_MODES,
                                   defaults["publish_policy"]["gaali_captions"]),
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
            sticker_judge=_choice(gate.get("sticker_judge"), JUDGE_MODES, defaults["quality_gate"]["sticker_judge"]),
            judge_min_score=_int(gate.get("judge_min_score"), defaults["quality_gate"]["judge_min_score"], 0, 10),
            judge_per_run=_int(gate.get("judge_per_run"), defaults["quality_gate"]["judge_per_run"], 0, 500),
            refuse_duplicates=_bool(gate.get("refuse_duplicates"), defaults["quality_gate"]["refuse_duplicates"]),
        ),
        sticker_fit=StickerFit(
            enabled=_bool(fit.get("enabled"), defaults["sticker_fit"]["enabled"]),
            min_score=_int(fit.get("min_score"), defaults["sticker_fit"]["min_score"], 0, 10),
            max_words=_int(fit.get("max_words"), defaults["sticker_fit"]["max_words"], 1, 200),
            stock_min_score=_int(fit.get("stock_min_score"), defaults["sticker_fit"]["stock_min_score"], 0, 10),
            min_letters=_int(fit.get("min_letters"), defaults["sticker_fit"]["min_letters"], 0, 20),
        ),
        screening=Screening(
            scan=_bool(screening.get("scan"), defaults["screening"]["scan"]),
            duplicates=_bool(screening.get("duplicates"), defaults["screening"]["duplicates"]),
            quality=_bool(screening.get("quality"), defaults["screening"]["quality"]),
            motion=_bool(screening.get("motion"), defaults["screening"]["motion"]),
            same_picture=_same_picture(screening.get("same_picture"), defaults["screening"]["same_picture"]),
            checkerboard=_bool(screening.get("checkerboard"), defaults["screening"]["checkerboard"]),
            mark_penalty=_float(screening.get("mark_penalty"), defaults["screening"]["mark_penalty"], 0.0, 5.0),
        ),
        recipes=Recipes(
            motion=_bool(recipes.get("motion"), defaults["recipes"]["motion"]),
            clip=_bool(recipes.get("clip"), defaults["recipes"]["clip"]),
            clip_review=_choice(recipes.get("clip_review"), CLIP_REVIEW_MODES, defaults["recipes"]["clip_review"]),
            cutout_default=_bool(recipes.get("cutout_default"), False),
            bare_reactions=_bool(recipes.get("bare_reactions"), defaults["recipes"]["bare_reactions"]),
            caption_share=_share(recipes.get("caption_share"), defaults["recipes"]["caption_share"]),
        ),
        packs=_packs(packs, defaults["packs"]),
        pack_themes=_pack_themes(rows.get("pack_themes"), enabled),
        create_topic=focus_topic.strip() if isinstance(focus_topic, str) else "",
        create_format=_choice(focus.get("format"), ("any", "static", "animated"), "any"),
        create_gaps=focus.get("gaps") is True,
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
            stock=_bool(harvest.get("stock"), defaults["harvest"]["stock"]),
            video=_bool(harvest.get("video"), defaults["harvest"]["video"]),
            risk_sources=_risk_sources(harvest.get("risk_sources"),
                                       tuple(defaults["harvest"]["risk_sources"])),
            learned=_int(harvest.get("learned"), defaults["harvest"]["learned"], 0, 8),
            adult_share=_share(harvest.get("adult_share"), defaults["harvest"]["adult_share"]),
            backlog_pause=_int(harvest.get("backlog_pause"), defaults["harvest"]["backlog_pause"], 0, 1000),
        ),
        editor=Editor(
            captions=_choice(editor.get("captions"), EDITOR_CAPTION_MODES, defaults["editor"]["captions"]),
            wait_minutes=_int(editor.get("wait_minutes"), defaults["editor"]["wait_minutes"], 0, 24 * 60),
            models=_editor_models(editor.get("models")),
        ),
        metadata=Metadata(
            enabled=_bool(metadata.get("enabled"), defaults["metadata"]["enabled"]),
            per_day=_int(metadata.get("per_day"), defaults["metadata"]["per_day"], 0, 5000),
            backfill=_bool(metadata.get("backfill"), defaults["metadata"]["backfill"]),
            confirm=_bool(metadata.get("confirm"), defaults["metadata"]["confirm"]),
            confirm_per_day=_int(metadata.get("confirm_per_day"), defaults["metadata"]["confirm_per_day"], 0, 5000),
        ),
        film=Film(
            fields=_bool(film.get("fields"), defaults["film"]["fields"]),
            wikidata=_bool(film.get("wikidata"), defaults["film"]["wikidata"]),
            packs=_bool(film.get("packs"), defaults["film"]["packs"]),
            min_confidence=_float(film.get("min_confidence"), defaults["film"]["min_confidence"], 0.5, 1.0),
        ),
        art=Art(
            restyle=_bool(art.get("restyle"), defaults["art"]["restyle"]),
            trending=_bool(art.get("trending"), defaults["art"]["trending"]),
            per_day=_int(art.get("per_day"), defaults["art"]["per_day"], 0, 90),
            neurons_per_day=_int(art.get("neurons_per_day"), defaults["art"]["neurons_per_day"], 0, 10_000),
        ),
        embeddings=Embeddings(
            enabled=_bool(embeddings.get("enabled"), defaults["embeddings"]["enabled"]),
            per_day=_int(embeddings.get("per_day"), defaults["embeddings"]["per_day"], 0, 10000),
            dedupe=_bool(embeddings.get("dedupe"), defaults["embeddings"]["dedupe"]),
            threshold=_float(embeddings.get("threshold"), defaults["embeddings"]["threshold"], 0.5, 1.0),
        ),
    )


def _packs(value: Mapping[str, Any], defaults: Mapping[str, Any]) -> Packs:
    """Building-pack sizes, kept consistent: 3 <= weekly_min <= publish_at <= max_size <= 30."""
    low, high = PACK_SIZE_RANGE
    publish_at = _int(value.get("publish_at"), defaults["publish_at"], low, high)
    max_size = _int(value.get("max_size"), max(defaults["max_size"], publish_at), publish_at, high)
    return Packs(publish_at=publish_at, max_size=max_size,
                 weekly=_bool(value.get("weekly"), defaults["weekly"]),
                 weekly_min=_int(value.get("weekly_min"), min(defaults["weekly_min"], publish_at), low, publish_at))


def _risk_sources(value: Any, default: tuple[str, ...]) -> tuple[str, ...]:
    """Known risk-lane providers in order. An explicit list (even empty) is honoured so the owner can switch
    the lane off; a missing or invalid value falls back to the default."""
    if not isinstance(value, list):
        return default
    return tuple(dict.fromkeys(s for s in (str(v).strip().lower() for v in value) if s in RISK_SOURCES))


def _slugs(value: Any, default: tuple[str, ...], limit: int) -> tuple[str, ...]:
    if not isinstance(value, list):
        return default
    found = tuple(dict.fromkeys(s for s in (str(v).strip().lower() for v in value)
                                if s and s.replace("-", "").isalnum()))
    return found[:limit] or default


def _topics(value: Any) -> tuple[str, ...]:
    if not isinstance(value, list):
        return ()
    cleaned = (" ".join(str(v).split())[:80] for v in value)
    return tuple(dict.fromkeys(t for t in cleaned if len(t) >= 3))[:40]
