"""Stage 4 (`compose`): sort published stickers into building packs (owner decision 2026-12-09).

- Every published sticker has one theme, read from its meta: its situation, else its feeling (grouping.keyword_bucket
  over the caption, tags, topic and the source picture's moods: "Office Ke Dukh", "Chai Pe Charcha", "Shock Laga",
  ...), else its category. It joins the building pack of that theme in its kind and rating, or opens it.
- Themes come from two short, fixed lists (grouping.BUCKETS and grouping.FEELINGS) and the categories, so a lane has a
  few dozen possible packs at most and they fill up. Until 9 Dec a sticker also joined any pack that shared a mood,
  topic, template or famous face with it, and opened a pack under its own mood or topic word when nothing matched.
  Those words are free text, so 65 stickers sat in 48 packs and none reached 12, and packs drifted away from their
  names. Packs never group by a real person's face (personality rights; see docs/CONTENT_POLICY.md).
- A building pack that never went public follows today's themes: a sticker whose theme is not the pack's leaves it
  and is sorted again, and a pack filed under a retired series (a mood or topic word) is archived once empty. A pack
  that was ever public keeps its series and its stickers.
- A building pack is the newest volume of its series. It is a draft until `packs.publish_at` (12) of its stickers are
  published, then goes public and keeps taking similar stickers up to `packs.max_size` (15); the next similar sticker
  opens the series' next volume. Counts drive this, not dates, so nothing depends on compose running daily.
- `packs.weekly` (off by default): in the first compose run of each IST week (Sunday 00:00 IST onwards), every
  building pack holding at least `packs.weekly_min` stickers goes public as well. The run ledger records it as stage
  `packs_weekly`, so it happens once a week however often compose runs.
- A building pack opens with a deterministic title; the AI namer is asked only when the pack is about to go public.
  Its title is used when it passes the naming rules and policy; a refusal keeps the deterministic title.
- One sticker per source, file and caption in a pack. Non-published stickers are pruned from managed packs; frozen
  packs (taken down, archived, hidden by reports) are left exactly as they are.
- An editor can curate a theme by selecting published sticker IDs (settings.pack_themes). Each theme has a static
  and an animated pack at most (capped at `max_size`), and general stickers of its category stay out of building
  packs. Themes publish by the same counts.
- `film.packs` (owner, 23 Dec 2026; off by default): a film with `publish_at` stickers of one kind and rating that are
  free to move gets a pack of its own, "Hera Pheri reactions" (series "film:hera-pheri"), before the themes take them.
  Free means not yet packed, or in a pack that never went public: a sticker in a public pack is never moved. A public
  film pack takes that film's next stickers up to `max_size`; fewer than a full pack stay with their themes. The film
  comes from `stickers.film` (pipeline/details.py) and never from an actor; the AI does not rename these packs.
- Trend-of-the-day ("daily") packs are no longer made; existing ones are only pruned and never published from draft.
- A published pack whose published stickers drop below WhatsApp's minimum of 3 goes back to draft.
"""
from __future__ import annotations

from collections import Counter, defaultdict
from collections.abc import Collection, Iterable
from dataclasses import dataclass, field
from typing import Any

from ..ai.base import AIError, PackName, PackNameRequest
from ..grouping import BUCKET_TITLES, TOPIC_PREFIX, intent_signature, keyword_bucket
from ..imaging.decode import decode_image
from ..imaging.encode import ANIMATED_LIMIT, STATIC_LIMIT, EncodeError, encode_tray
from ..lexicon import lexical_flags, without_gaali
from ..naming import fallback_pack_name, film_pack_name, title_ok, topic_pack_name, volume_title
from ..policy import mentions_protected
from ..settings import PACK_SIZE_RANGE, PackTheme
from ..store.base import STICKERS_BUCKET, Row, StoreError
from ..textutil import caption_key, slugify, tokens
from ..timeutil import iso, ist_week_start
from . import details
from .context import Context

MIN_PACK = PACK_SIZE_RANGE[0]  # WhatsApp: a pack needs at least 3 stickers
MANAGED_TYPES = ("series", "daily")
# `hidden` = auto-hidden by community reports; compose leaves it exactly as it is until an admin restores it.
FROZEN_STATUSES = ("taken_down", "archived", "hidden")
THEME_PREFIX = "theme:"
MOOD_PREFIX = "mood:"
CATEGORY_PREFIX = "category:"
FILM_PREFIX = "film:"
FILM_TITLE_CHARS = 40  # a longer title leaves no room for "reactions", "(Moving)" and the volume
WEEKLY_STAGE = "packs_weekly"  # worker_runs entry of the weekly release
# Moods that every meme shares say nothing about which pack a sticker belongs in.
GENERIC_MOODS = frozenset({"funny", "fun", "humor", "humour", "humorous", "hilarious", "comedy", "comedic", "comic",
                           "meme", "memes", "reaction", "reactions", "mood", "random", "lol", "playful", "amused",
                           "amusing", "entertaining", "lighthearted", "light-hearted", "neutral", "casual",
                           "relatable", "pop-culture", "dank"})


@dataclass
class PackState:
    row: Row
    items: list[str]
    added: list[str] = field(default_factory=list)
    next_position: int = 0
    metadata: dict[str, str] = field(default_factory=dict)
    positions: dict[str, int] = field(default_factory=dict)
    removed_items: set[str] = field(default_factory=set)

    @property
    def id(self) -> str:
        return self.row["id"]

    @property
    def key(self) -> tuple[str | None, str, str]:
        return self.row.get("series"), self.row["kind"], self.row["rating"]

    @property
    def frozen(self) -> bool:
        return self.row.get("status") in FROZEN_STATUSES

    @property
    def themed(self) -> bool:
        return str(self.row.get("series") or "").startswith(THEME_PREFIX)


def load_packs(ctx: Context) -> list[PackState]:
    rows = [r for r in ctx.store.packs() if r.get("pack_type") in MANAGED_TYPES]
    states = {r["id"]: PackState(r, []) for r in rows}
    for item in sorted(ctx.store.pack_items(list(states)), key=lambda i: i["position"]):
        if item["pack_id"] in states:
            state = states[item["pack_id"]]
            state.items.append(item["sticker_id"])
            state.positions[item["sticker_id"]] = int(item["position"])
            state.next_position = max(state.next_position, int(item["position"]) + 1)
    for item in ctx.store.pack_item_removals(list(states)):
        states[item["pack_id"]].removed_items.add(item["sticker_id"])
    return list(states.values())


def safe_name(name: PackName, rating: str, protected: list[str]) -> bool:
    text = f"{name.title} {name.description}"
    flags = lexical_flags(text)
    if flags & {"explicit", "slur"} or (rating == "general" and flags & {"suggestive", "profanity"}):
        return False
    if without_gaali(text) != text:  # no gaali in a pack's name, masked or not, in any lane
        return False
    return mentions_protected(text, protected) is None


def sticker_keys(sticker: Row) -> set[tuple[str, str]]:
    return {(field, value) for field, value in (
        ("source", sticker.get("source_id")), ("file", sticker.get("sha256")),
        ("caption", caption_key(sticker.get("caption") or "")),
    ) if value}


def member_samples(members: Iterable[Row]) -> list[str]:
    """Real captions (or top tags) of a pack's stickers, for naming it from its members."""
    samples: list[str] = []
    for sticker in members:
        text = without_gaali(sticker.get("caption") or " ".join((sticker.get("tags") or [])[:4]))
        if text and text not in samples:
            samples.append(text)
        if len(samples) == 10:
            break
    return samples


# ------------------------------------------------------------------ what a sticker is about
def mood_slugs(values: Any) -> tuple[str, ...]:
    """A source's moods as slugs ("mildly-annoyed"), without the generic ones every meme shares."""
    found: list[str] = []
    for value in values if isinstance(values, list) else ():
        slug = "-".join(tokens(str(value)))
        if slug and slug not in GENERIC_MOODS and slug not in found:
            found.append(slug)
    return tuple(found[:3])


def theme_of(sticker: Row, meta: Row | None = None) -> str:
    """The theme a sticker's building pack is filed under: its situation, else its feeling (grouping.keyword_bucket
    over the caption, tags, topic and its source's moods), else its category. Never a free mood or topic word, so
    stickers share packs and the packs fill up."""
    moods = mood_slugs(meta.get("mood")) if meta else ()
    bucket = keyword_bucket(sticker, [m.replace("-", " ") for m in moods])
    if bucket is not None:
        return bucket.id
    return CATEGORY_PREFIX + (str(sticker.get("category") or "") or "other")


def theme_series(series: str) -> bool:
    """True for a series a building pack is filed under today: a situation or feeling, a category, or a film."""
    return series in BUCKET_TITLES or series.startswith((CATEGORY_PREFIX, FILM_PREFIX))


def retired_series(series: str) -> bool:
    """True for a series the worker filed packs under before 9 Dec: a free mood or topic word ("mood:smug",
    "topic:monday-office"). A key an editor types in the admin never has a colon (the pack editor keeps a-z, 0-9 and
    "-"), so an editor's series ("office-pain") is never retired."""
    return series.startswith((MOOD_PREFIX, TOPIC_PREFIX))


@dataclass(frozen=True)
class FilmPlan:
    """Which stickers go to a film's pack in this run ({sticker id: series}) and each film's title ({series: film})."""
    stickers: dict[str, str] = field(default_factory=dict)
    titles: dict[str, str] = field(default_factory=dict)


def film_series(film: str) -> str:
    """"film:hera-pheri", or "" for a title without Latin letters or digits, or too long for a pack title."""
    if len(film) > FILM_TITLE_CHARS or not any(c.isascii() and c.isalnum() for c in film):
        return ""
    return FILM_PREFIX + slugify(film)


def plan_films(ctx: Context, packs: list[PackState], stickers: list[Row], info: dict[str, Row],
               meta: dict[str, Row]) -> FilmPlan:
    """The stickers that fill a film pack today. A film pack is only opened when it can go public at once, so a film
    with a few stickers never keeps them out of a theme's pack."""
    if not ctx.settings.film.packs:
        return FilmPlan()
    try:
        rows = ctx.store.sticker_films()
    except StoreError as error:
        ctx.log(f"compose: no film packs this run ({error})")
        return FilmPlan()
    least = ctx.settings.film.min_confidence
    films = {str(r["id"]): str(r["film"]) for r in rows
             if r.get("film") and (r.get("film_confidence") is None or r["film_confidence"] >= least)}
    taken: set[str] = set()   # in a pack that was ever public, a theme, an editor's draft or a frozen pack
    latest: dict[tuple[str | None, str, str], PackState] = {}
    for pack in packs:
        series = str(pack.row.get("series") or "")
        if pack.row.get("pack_type") != "series":
            continue
        ours = theme_series(series) or retired_series(series)
        public = bool(pack.row.get("published_at")) or pack.row.get("status") != "draft"
        if pack.themed or public or not ours:
            taken.update(pack.items)
        if series.startswith(FILM_PREFIX) and not pack.frozen and (
                pack.key not in latest or int(pack.row.get("volume") or 1) > int(latest[pack.key].row["volume"] or 1)):
            latest[pack.key] = pack
    groups: dict[tuple[str, str, str], list[Row]] = defaultdict(list)
    spellings: dict[str, Counter[str]] = defaultdict(Counter)
    for sticker in stickers:
        film = films.get(sticker["id"], "")
        series = film_series(film) if film and sticker["id"] not in taken else ""
        figures = details.people((meta.get(str(sticker.get("source_id"))) or {}).get("public_figure"))
        if not series or details.names_a_person(film, figures) \
                or not safe_name(film_pack_name(film), sticker["rating"], ctx.protected):
            continue
        groups[(series, sticker["kind"], sticker["rating"])].append(sticker)
        spellings[series][film] += 1
    plan: dict[str, str] = {}
    size, least_size = ctx.settings.packs.max_size, ctx.settings.packs.publish_at
    for key, members in groups.items():
        queue = sorted(members, key=lambda s: -(s.get("quality") or 0))
        open_pack = latest.get(key)
        room, seen, removed_items = 0, set(), set()
        if open_pack is not None and open_pack.row.get("published_at"):
            room = max(0, size - len(open_pack.items))
            seen = {k for sid in open_pack.items for k in sticker_keys(info.get(sid, {}))}
            removed_items = open_pack.removed_items
        while queue:
            chosen, rest = [], []
            for sticker in queue:
                keys = sticker_keys(sticker)
                if len(chosen) < (room or size) and sticker["id"] not in removed_items and not seen & keys:
                    chosen.append(sticker)
                    seen |= keys
                else:
                    rest.append(sticker)
            if not room and len(chosen) < least_size:
                break
            plan.update((s["id"], key[0]) for s in chosen)
            if len(chosen) < room:
                break  # the open volume still has room; what is left repeats its pictures
            queue, room, seen, removed_items = rest, 0, set(), set()
    return FilmPlan(plan, {series: names.most_common(1)[0][0] for series, names in spellings.items()})


def _anchored(series: str, prefix: str) -> str | None:
    return series.removeprefix(prefix) if series.startswith(prefix) else None


# ------------------------------------------------------------------ names
def readable(series: str) -> str:
    """The words a series is about ("monday office", "shocked", "office"), for the namer."""
    for prefix in (TOPIC_PREFIX, MOOD_PREFIX, CATEGORY_PREFIX):
        if series.startswith(prefix):
            return series.removeprefix(prefix).replace("-", " ")
    return series


def building_name(ctx: Context, series: str, kind: str, rating: str, category: str, film: str = "") -> PackName:
    """The deterministic title a building pack opens with (no AI call): its reaction's title, its mood or topic in
    the Hinglish topic style, else its category's title."""
    name: PackName | None = None
    if series in BUCKET_TITLES:
        name = PackName(*BUCKET_TITLES[series])
    elif film:
        name = film_pack_name(film)  # plan_films checked it
    else:
        words = _anchored(series, TOPIC_PREFIX) or _anchored(series, MOOD_PREFIX)
        candidate = topic_pack_name(TOPIC_PREFIX + words) if words else None
        # Topic and mood words come from the model, so screen them like any published title (an unsafe topic such as
        # "<protected person>" or a crude one in a general pack must never become a title).
        if candidate is not None and safe_name(candidate, rating, ctx.protected):
            name = candidate
    if name is None:
        name = fallback_pack_name(_anchored(series, CATEGORY_PREFIX) or category, "static", "general")
    title = f"{name.title} (Moving)" if kind == "animated" else name.title
    if rating == "adult":
        title = f"18+ {title}"
    return PackName(title[:60], name.description)


def publish_name(ctx: Context, row: Row, members: list[Row]) -> PackName | None:
    """Ask the AI namer for a title now that the pack goes public. None keeps the title the pack has."""
    if ctx.ai is None or ctx.ai.remaining("text") <= 0:
        return None
    if str(row.get("series") or "").startswith(FILM_PREFIX):
        return None  # a film pack is called after its film; the namer may not use film titles
    rating = str(row.get("rating") or "general")
    request = PackNameRequest(readable(str(row.get("series") or "")), str(row.get("kind") or "static"), rating,
                              tuple(member_samples(members)), "")
    try:
        name = ctx.ai.name_pack(request)
    except AIError as error:
        ctx.log(f"compose: pack title stays {row.get('title')!r} ({error})")
        return None
    if not name.coherent:
        ctx.log(f"compose: the namer saw no one theme in {row.get('title')!r}; it publishes under that title")
        return None
    if not title_ok(name.title) or not safe_name(name, rating, ctx.protected):
        return None
    title = name.title if rating != "adult" or name.title.startswith("18+") else f"18+ {name.title}"
    return PackName(volume_title(title, int(row.get("volume") or 1)), name.description or row.get("description") or "")


def create_pack(ctx: Context, packs: list[PackState], *, series: str, kind: str, rating: str, category: str,
                volume: int, name: PackName | None = None, film: str = "") -> PackState:
    name = name or building_name(ctx, series, kind, rating, category, film)
    slug = slugify(f"{series}-{kind}-{rating}-v{volume}", 120)
    if series.startswith(THEME_PREFIX):
        slug = "theme--" + slug.removeprefix("theme-")
    row = ctx.store.insert_pack({
        "slug": slug, "title": volume_title(name.title, volume), "description": name.description, "kind": kind,
        "rating": rating, "category": category, "pack_type": "series", "series": series, "volume": volume,
        "status": "draft", **({"film": film} if film else {})})
    state = PackState(row, [])
    packs.append(state)
    return state


# ------------------------------------------------------------------ building packs
def diversify(members: list[Row]) -> list[Row]:
    """Rotate stickers so distinct reaction intents come first; within a signature keep the given order.

    Stickers arrive strongest-render-first, so a pack gets the best of each intent before repeating one, which
    limits near-duplicate reactions without dropping any distinct caption.
    """
    by_signature: dict[str, list[Row]] = defaultdict(list)
    for sticker in members:
        by_signature[intent_signature(sticker)].append(sticker)
    queues = list(by_signature.values())
    ordered: list[Row] = []
    while any(queues):
        for queue in queues:
            if queue:
                ordered.append(queue.pop(0))
    return ordered


def pack_eligible(sticker: Row) -> bool:
    limit = ANIMATED_LIMIT if sticker.get("kind") == "animated" else STATIC_LIMIT
    return sticker.get("status") == "published" and (sticker.get("bytes") or 0) <= limit


def community_sticker(sticker: Row) -> bool:
    credit = sticker.get("credit")
    return isinstance(credit, dict) and credit.get("site") == "community"


def prune(ctx: Context, packs: list[PackState], info: dict[str, Row]) -> int:
    removed = 0
    for pack in packs:
        stale = [sid for sid in pack.items if not pack_eligible(info.get(sid, {}))]
        if stale and not pack.frozen:
            ctx.store.remove_pack_items(pack.id, stale)
            pack.items = [sid for sid in pack.items if sid not in stale]
            removed += len(stale)
    return removed


def refile_drafts(ctx: Context, packs: list[PackState], info: dict[str, Row], meta: dict[str, Row],
                  films: FilmPlan) -> tuple[int, int]:
    """Building packs that never went public follow today's themes. A sticker whose theme is not its pack's series
    leaves the pack to be sorted again; a pack filed under a retired series (a free mood or topic word, the scheme
    before 9 Dec) is archived once empty. A pack that was ever public keeps its series and its stickers, and so does
    a draft under a series an editor named in the admin ("office-pain"): the worker only re-sorts its own series.

    Returns (packs archived, stickers freed). Nothing is deleted; an archived pack can be restored from the admin.
    """
    retired = freed = 0
    for pack in packs:
        row = pack.row
        if (row.get("pack_type") != "series" or pack.themed or row.get("status") != "draft"
                or row.get("published_at")):
            continue
        series = str(row.get("series") or "")
        current, old = theme_series(series), retired_series(series)
        if not (current or old):
            continue  # an editor's series: theirs to fill and publish
        leaving = [sid for sid in pack.items if old or (
            sid in info and (films.stickers.get(sid)
                             or theme_of(info[sid], meta.get(str(info[sid].get("source_id"))))) != series)]
        if leaving:
            ctx.store.remove_pack_items(pack.id, leaving)
            pack.items = [sid for sid in pack.items if sid not in leaving]
            freed += len(leaving)
        if old:
            ctx.store.update_pack(pack.id, {"status": "archived", "version": int(row.get("version") or 1) + 1})
            pack.row = {**row, "status": "archived"}
            retired += 1
    return retired, freed


def read_meta(ctx: Context, source_ids: set[str]) -> dict[str, Row] | None:
    """The moods of these sources, by source id. None when the read fails: packing then goes by the sticker rows
    alone and leaves building packs as they are."""
    if not source_ids:
        return {}
    try:
        rows = ctx.store.source_meta(sorted(source_ids))
    except (StoreError, AttributeError) as error:
        ctx.log(f"compose: packing without source moods ({error})")
        return None
    return {str(row["id"]): row for row in rows if row.get("id")}


def sort_into_packs(ctx: Context, packs: list[PackState], stickers: list[Row], info: dict[str, Row],
                    meta: dict[str, Row], films: FilmPlan) -> tuple[int, int]:
    """Every published sticker not yet in a series pack joins the building pack of its film or theme, or opens it.

    Returns (stickers added, stickers waiting). A sticker waits only when its theme's building pack already holds its
    source picture, file or caption; it joins the theme's next volume once the current one is full.
    """
    limit = ctx.settings.packs.max_size
    automatic = [p for p in packs if p.row.get("pack_type") == "series" and not p.themed]
    volumes: Counter[tuple[str | None, str, str]] = Counter()
    latest: dict[tuple[str | None, str, str], PackState] = {}
    for pack in automatic:
        volume = int(pack.row.get("volume") or 1)
        volumes[pack.key] = max(volumes[pack.key], volume)
        if not pack.frozen and (pack.key not in latest or volume > int(latest[pack.key].row.get("volume") or 1)):
            latest[pack.key] = pack
    in_series = {sid for p in packs if p.row.get("pack_type") == "series" for sid in p.items}
    order = {s["id"]: i for i, s in enumerate(stickers)}
    # Strongest render of a shared scene first (quality, then oldest), then rotate distinct intents.
    queue = diversify(sorted((s for s in stickers if s["id"] not in in_series),
                             key=lambda s: (-(s.get("quality") or 0), order[s["id"]])))
    seen: dict[str, set[tuple[str, str]]] = {}
    added = waiting = 0
    for sticker in queue:
        series = films.stickers.get(sticker["id"]) or theme_of(sticker, meta.get(str(sticker.get("source_id"))))
        kind, rating = sticker["kind"], sticker["rating"]
        key = (series, kind, rating)
        identities = sticker_keys(sticker)
        pack = latest.get(key)
        if pack is not None and len(pack.items) < limit:
            if pack.id not in seen:
                seen[pack.id] = {k for sid in pack.items for k in sticker_keys(info.get(sid, {}))}
            if sticker["id"] in pack.removed_items or seen[pack.id] & identities:
                waiting += 1  # one per source picture, file and caption in a pack: the next volume takes it
                continue
        else:
            volumes[key] += 1
            pack = create_pack(ctx, packs, series=series, kind=kind, rating=rating,
                               category=str(sticker.get("category") or ""), volume=volumes[key],
                               film=films.titles.get(series, ""))
            latest[key] = pack
            seen[pack.id] = set()
        pack.items.append(sticker["id"])
        pack.added.append(sticker["id"])
        seen[pack.id].update(identities)
        added += 1
    return added, waiting


# ------------------------------------------------------------------ curated themes
def theme_members(theme: PackTheme, kind: str, info: dict[str, Row], limit: int,
                  removed_items: set[str]) -> list[str]:
    members: list[str] = []
    seen: set[tuple[str, str]] = set()
    for sid in theme.sticker_ids:
        sticker = info.get(sid, {})
        if (sid in removed_items or not pack_eligible(sticker) or sticker.get("rating") != "general"
                or sticker.get("category") != theme.category or sticker.get("kind") != kind
                or sticker.get("recipe") == "motion"):
            continue
        identities = sticker_keys(sticker)
        if seen & identities:
            continue
        members.append(sid)
        seen.update(identities)
        if len(members) == limit:
            break
    return members


def reaction_members(theme: PackTheme, kind: str, info: dict[str, Row], limit: int,
                     removed_items: Collection[str] = ()) -> tuple[list[str], list[str]]:
    candidates = []
    preferred = dict.fromkeys(theme.sticker_ids)
    for sid, sticker in sorted(info.items(), key=lambda item: (
        item[0] not in preferred, -(item[1].get("quality") or 0), item[0],
    )):
        if (sid in removed_items or community_sticker(sticker) or not pack_eligible(sticker)
                or sticker.get("rating") != "general"
                or sticker.get("category") != theme.category or sticker.get("kind") != kind
                or sticker.get("recipe") == "motion"):
            continue
        fields = [sticker.get("caption"), sticker.get("description"), *(sticker.get("tags") or [])]
        phrases = [" " + " ".join(tokens(field)) + " " for field in fields if field]
        candidates.append((sid, sticker_keys(sticker), phrases))

    selected: dict[int, str] = {}
    seen: set[tuple[str, str]] = set()
    used: set[str] = set()
    slots = []
    for index, aliases in enumerate(theme.reactions[:limit]):
        terms = [" " + " ".join(tokens(alias)) + " " for alias in aliases]
        matches = [(sid, keys) for sid, keys, phrases in candidates
                   if any(term in phrase for phrase in phrases for term in terms)]
        slots.append((index, matches))
    # Give reactions with fewer candidates first pick, then return members in the editor's order.
    for index, matches in sorted(slots, key=lambda slot: len(slot[1])):
        for sid, keys in matches:
            if sid not in used and not seen.intersection(keys):
                selected[index] = sid
                used.add(sid)
                seen.update(keys)
                break
    members = [selected[index] for index, _ in slots if index in selected]
    missing = [theme.reactions[index][0] for index, _ in slots if index not in selected]
    return members, missing


def compose_themes(ctx: Context, packs: list[PackState], info: dict[str, Row],
                   gaps: dict[str, list[str]]) -> tuple[int, int, int]:
    added, removed, position_updates = 0, 0, 0
    by_key = {p.key: p for p in packs if p.row["pack_type"] == "series" and p.row["volume"] == 1}
    for theme in ctx.settings.pack_themes:
        if not safe_name(PackName(theme.title, theme.description), "general", ctx.protected):
            ctx.log(f"compose: theme {theme.id} needs a different title or description")
            continue
        series = THEME_PREFIX + theme.id
        for kind in ("static", "animated"):
            pack = by_key.get((series, kind, "general"))
            if pack is not None and pack.frozen:
                continue
            removed_items = pack.removed_items if pack is not None else set()
            limit = ctx.settings.packs.max_size
            if theme.reactions:
                desired, missing = reaction_members(theme, kind, info, limit, removed_items)
                if missing:
                    gaps[f"{theme.id}:{kind}"] = missing
            else:
                desired = theme_members(theme, kind, info, limit, removed_items)
            title = theme.title if kind == "static" else f"{theme.title} Animated"
            if pack is None:
                if not desired:
                    continue
                pack = create_pack(ctx, packs, series=series, kind=kind, rating="general",
                                   category=theme.category, volume=1, name=PackName(title, theme.description))
            pack.metadata = {"title": title, "description": theme.description, "category": theme.category}
            stale = [sid for sid in pack.items if sid not in desired]
            writes = [{"pack_id": pack.id, "sticker_id": sid, "position": i} for i, sid in enumerate(desired)
                      if pack.positions.get(sid) != i]
            if writes:
                ctx.store.add_pack_items(writes, update_positions=True)
                position_updates += sum(item["sticker_id"] in pack.items for item in writes)
            if stale:
                ctx.store.remove_pack_items(pack.id, stale)
                removed += len(stale)
            added += sum(sid not in pack.items for sid in desired)
            pack.items = desired
    return added, removed, position_updates


# ------------------------------------------------------------------ going public
def weekly_due(ctx: Context) -> bool:
    """True in the first compose run of an IST week (from Sunday 00:00 IST) while `packs.weekly` is on."""
    if not ctx.settings.packs.weekly:
        return False
    try:
        last = ctx.store.last_run_at(WEEKLY_STAGE)
    except (StoreError, AttributeError) as error:
        ctx.log(f"compose: weekly pack release skipped, run ledger unreadable ({error})")
        return False
    return last is None or last < ist_week_start(ctx.now())


def record_weekly(ctx: Context, released: int) -> None:
    try:
        ctx.store.finish_run(ctx.store.start_run(WEEKLY_STAGE), True, {"packs_released": released})
    except StoreError as error:
        ctx.log(f"compose: weekly pack release not recorded ({error}); the next run may release again")


def upload_tray(ctx: Context, pack_id: str, cover: Row) -> None:
    try:
        image = decode_image(ctx.store.download(STICKERS_BUCKET, cover["file_path"])).image
        ctx.store.upload(STICKERS_BUCKET, f"trays/{pack_id}.png", encode_tray(image), "image/png", cache_seconds=3600)
    except (StoreError, EncodeError, ValueError, OSError) as error:
        ctx.log(f"compose: tray for {pack_id} skipped ({error})")


def finalize(ctx: Context, packs: list[PackState], info: dict[str, Row], refresh: bool,
             weekly: bool = False) -> dict[str, int]:
    """Covers, publishing and naming. A draft goes public at `publish_at` published stickers, or at `weekly_min` in
    the weekly release; it is named by the AI at that moment. Daily trend drafts never publish any more."""
    settings = ctx.settings.packs
    fresh = {r["id"]: r for r in ctx.store.packs()} if refresh else {}
    counts = {"packs_updated": 0, "packs_published": 0, "packs_released_weekly": 0}
    for pack in packs:
        row = fresh.get(pack.id, pack.row)
        if row.get("status") in FROZEN_STATUSES:
            continue
        published = [sid for sid in pack.items if info.get(sid, {}).get("status") == "published"]
        cover = max(published, key=lambda sid: (info[sid].get("quality") or 0, -published.index(sid)),
                    default=None)
        fields: dict[str, Any] = {key: value for key, value in pack.metadata.items() if row.get(key) != value}
        if cover != row.get("cover_sticker_id"):
            fields["cover_sticker_id"] = cover
        full = len(published) >= settings.publish_at
        if (row.get("status") == "draft" and row.get("pack_type") == "series"
                and (full or (weekly and len(published) >= settings.weekly_min))):
            members = [info[sid] for sid in published]
            if not pack.themed:
                category = Counter(str(m.get("category") or "") for m in members).most_common(1)[0][0]
                if category and category != row.get("category"):
                    fields["category"] = category
                # Named once, when it first goes public: a pack back from draft keeps the title people saw.
                name = None if row.get("published_at") else publish_name(ctx, {**row, **fields}, members)
                if name is not None:
                    fields.update({key: value for key, value in (("title", name.title),
                                                                  ("description", name.description))
                                   if value and row.get(key) != value})
            fields["status"] = "published"
            fields["published_at"] = row.get("published_at") or iso(ctx.now())
            counts["packs_published"] += 1
            counts["packs_released_weekly"] += 0 if full else 1
        elif row.get("status") == "published" and len(published) < MIN_PACK:
            fields["status"] = "draft"  # WhatsApp cannot take a pack this small
        if fields:
            fields["version"] = int(row.get("version") or 1) + 1
            ctx.store.update_pack(pack.id, fields)
            counts["packs_updated"] += 1
            if fields.get("cover_sticker_id"):
                upload_tray(ctx, pack.id, info[cover])
    return counts


def run(ctx: Context, limit: int = 0) -> dict[str, Any]:
    filled = details.fill_quietly(ctx)
    stickers = list(reversed(ctx.store.published_stickers()))  # oldest first
    packs = load_packs(ctx)
    before = len(packs)
    lookup_ids = {sid for p in packs for sid in p.items}
    lookup_ids.update(sid for theme in ctx.settings.pack_themes for sid in theme.sticker_ids)
    info = {s["id"]: s for s in stickers if s["id"] not in lookup_ids}
    if lookup_ids:
        info.update({s["id"]: s for s in ctx.store.stickers_by_id(sorted(lookup_ids))})
    stickers = [{**s, **info[s["id"]]} for s in stickers if pack_eligible(info.get(s["id"], {}))]
    info.update({s["id"]: s for s in stickers})
    pruned = prune(ctx, packs, info)
    theme_gaps: dict[str, list[str]] = {}
    themed_added, themed_removed, themed_reordered = compose_themes(ctx, packs, info, theme_gaps)
    pruned += themed_removed
    # Moods are read for the stickers that can still move: not yet packed, or in a pack that never went public.
    settled = {sid for p in packs if p.row.get("pack_type") == "series"
               and (p.frozen or p.themed or p.row.get("published_at") or p.row.get("status") == "published")
               for sid in p.items}
    meta = read_meta(ctx, {str(s["source_id"]) for s in stickers if s["id"] not in settled and s.get("source_id")})
    curated = {theme.category for theme in ctx.settings.pack_themes}
    building = [s for s in stickers if not community_sticker(s)
                and (s["rating"] != "general" or s["category"] not in curated)]
    films = plan_films(ctx, packs, building, info, meta) if meta is not None else FilmPlan()
    retired, freed = refile_drafts(ctx, packs, info, meta, films) if meta is not None else (0, 0)
    added, waiting = sort_into_packs(ctx, packs, building, info, meta or {}, films)
    for pack in packs:
        if pack.added:
            ctx.store.add_pack_items([{"pack_id": pack.id, "sticker_id": sid, "position": pack.next_position + i}
                                      for i, sid in enumerate(pack.added)])
    weekly = weekly_due(ctx)
    changed = pruned or added or themed_added or themed_reordered or retired or freed
    counts = finalize(ctx, packs, info, refresh=bool(changed) and ctx.store.kind != "dry-run", weekly=weekly)
    if weekly:
        record_weekly(ctx, counts["packs_released_weekly"])
    summary: dict[str, Any] = {"pruned": pruned, "series_added": added, "themed_added": themed_added,
                               "packs_created": len(packs) - before, **counts}
    if filled.get("looked_at"):
        summary["stickers_detailed"] = filled["looked_at"]
    if films.stickers:
        summary["film_stickers"] = len(films.stickers)
    if theme_gaps:
        summary["theme_reaction_gaps"] = theme_gaps
    if retired or freed:
        summary["drafts_retired"] = retired
        summary["stickers_resorted"] = freed
    if waiting:
        summary["waiting_for_next_volume"] = waiting
    if weekly:
        summary["weekly_release"] = True
    return summary
