"""Stage 4 (`compose`): sort published stickers into building packs (owner decision 2026-12-09).

- Every published sticker joins the open building pack whose meta matches it best. Kind and rating must be equal;
  after that the composer compares, in this order: the same picture or character (a shared source, a near-identical
  source picture, i.e. one meme template with new jokes, or the same famous person), the same situation or reaction
  (grouping.keyword_bucket: "Office Ke Dukh", "Chai Pe Charcha", ...), a shared mood, the same language, the same
  topic (the analysis' specific situation, grouping.topic_key) and finally the same category. A sticker joins only on
  a picture, reaction, mood or topic match, and a shared mood does not count when both carry different reactions.
  With no match it opens a new building pack filed under its own reaction, else mood, else topic, else category.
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
- Trend-of-the-day ("daily") packs are no longer made; existing ones are only pruned and never published from draft.
- A published pack whose published stickers drop below WhatsApp's minimum of 3 goes back to draft.
"""
from __future__ import annotations

from collections import Counter, defaultdict
from collections.abc import Iterable
from dataclasses import dataclass, field
from typing import Any

from ..ai.base import AIError, PackName, PackNameRequest
from ..grouping import BUCKET_TITLES, TOPIC_PREFIX, intent_signature, keyword_bucket, topic_key
from ..imaging.decode import decode_image
from ..imaging.encode import EncodeError, encode_tray
from ..imaging.metrics import hamming
from ..lexicon import lexical_flags
from ..naming import fallback_pack_name, title_ok, topic_pack_name, volume_title
from ..policy import mentions_protected
from ..settings import PACK_SIZE_RANGE, PackTheme
from ..store.base import STICKERS_BUCKET, Row, StoreError
from ..textutil import caption_key, normalize_name, slugify, tokens
from ..timeutil import iso, ist_week_start
from .context import Context
from .fingerprints import NEAR_DUPLICATE, valid_phash

MIN_PACK = PACK_SIZE_RANGE[0]  # WhatsApp: a pack needs at least 3 stickers
MANAGED_TYPES = ("series", "daily")
# `hidden` = auto-hidden by community reports; compose leaves it exactly as it is until an admin restores it.
FROZEN_STATUSES = ("taken_down", "archived", "hidden")
THEME_PREFIX = "theme:"
MOOD_PREFIX = "mood:"
CATEGORY_PREFIX = "category:"
WEEKLY_STAGE = "packs_weekly"  # worker_runs entry of the weekly release
# Moods that every meme shares say nothing about which pack a sticker belongs in.
GENERIC_MOODS = frozenset({"funny", "fun", "humor", "humour", "humorous", "hilarious", "comedy", "comedic", "comic",
                           "meme", "memes", "reaction", "reactions", "mood", "random", "lol", "playful", "amused",
                           "amusing", "entertaining", "lighthearted", "light-hearted", "neutral", "casual"})


@dataclass
class PackState:
    row: Row
    items: list[str]
    added: list[str] = field(default_factory=list)
    next_position: int = 0
    metadata: dict[str, str] = field(default_factory=dict)
    positions: dict[str, int] = field(default_factory=dict)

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
    return list(states.values())


def safe_name(name: PackName, rating: str, protected: list[str]) -> bool:
    text = f"{name.title} {name.description}"
    flags = lexical_flags(text)
    if flags & {"explicit", "slur"} or (rating == "general" and flags & {"suggestive", "profanity"}):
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
        text = sticker.get("caption") or " ".join((sticker.get("tags") or [])[:4])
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


@dataclass(frozen=True)
class Traits:
    """The meta a sticker is packed by: its row plus its source's mood and famous person (if any)."""
    source: str | None = None
    picture: str | None = None      # the source picture's pHash (stickers.phash): finds one template's other jokes
    character: str | None = None    # normalised analysis.public_figure; never shown, only compared
    reaction: str | None = None     # grouping.keyword_bucket id: the situation or reaction
    moods: tuple[str, ...] = ()
    language: str | None = None
    topic: str | None = None        # grouping.topic_key: "topic:<slug>"
    category: str = ""

    def series(self) -> str:
        """The series a new building pack for this sticker is filed under: its broadest shared theme first, so the
        pack can fill up (a reaction, then a mood, then the specific topic, then the category)."""
        if self.reaction:
            return self.reaction
        if self.moods:
            return MOOD_PREFIX + self.moods[0]
        if self.topic:
            return self.topic
        return CATEGORY_PREFIX + (self.category or "other")


def traits_of(sticker: Row, meta: Row | None = None) -> Traits:
    moods = mood_slugs(meta.get("mood")) if meta else ()
    bucket = keyword_bucket(sticker, [m.replace("-", " ") for m in moods])
    figure = meta.get("public_figure") if meta else None
    language = str(sticker.get("language") or "").strip().lower()
    phash = sticker.get("phash")
    return Traits(source=str(sticker["source_id"]) if sticker.get("source_id") else None,
                  picture=phash if valid_phash(phash) else None,
                  character=normalize_name(figure) or None if isinstance(figure, str) else None,
                  reaction=bucket.id if bucket is not None else None, moods=moods,
                  language=language if language and language != "none" else None,
                  topic=topic_key(sticker), category=str(sticker.get("category") or ""))


def _anchored(series: str, prefix: str) -> str | None:
    return series.removeprefix(prefix) if series.startswith(prefix) else None


@dataclass
class Profile:
    """The meta of a building pack's members (and its series), kept current while stickers join."""
    series: str
    size: int = 0
    sources: set[str] = field(default_factory=set)
    pictures: list[str] = field(default_factory=list)
    characters: set[str] = field(default_factory=set)
    reactions: Counter[str] = field(default_factory=Counter)
    moods: Counter[str] = field(default_factory=Counter)
    languages: Counter[str] = field(default_factory=Counter)
    topics: Counter[str] = field(default_factory=Counter)
    categories: Counter[str] = field(default_factory=Counter)

    def add(self, traits: Traits) -> None:
        self.size += 1
        if traits.source:
            self.sources.add(traits.source)
        if traits.picture:
            self.pictures.append(traits.picture)
        if traits.character:
            self.characters.add(traits.character)
        if traits.reaction:
            self.reactions[traits.reaction] += 1
        self.moods.update(traits.moods)
        if traits.language:
            self.languages[traits.language] += 1
        if traits.topic:
            self.topics[traits.topic] += 1
        if traits.category:
            self.categories[traits.category] += 1

    def _shared(self, counts: Counter[str], anchor: str | None) -> set[str]:
        """Values at least a third of the members carry (any member's while the pack is tiny), plus the series'."""
        need = max(1, -(-self.size // 3))
        found = {value for value, count in counts.items() if count >= need}
        return found | {anchor} if anchor else found

    def fit(self, traits: Traits) -> tuple[int, ...] | None:
        """How well a sticker fits, field by field in the owner's order; None when it does not belong here."""
        picture = bool((traits.source and traits.source in self.sources)
                       or (traits.character and traits.character in self.characters)
                       or (traits.picture and any(hamming(traits.picture, other) <= NEAR_DUPLICATE
                                                  for other in self.pictures)))
        reactions = self._shared(self.reactions, self.series if self.series in BUCKET_TITLES else None)
        reaction = bool(traits.reaction and traits.reaction in reactions)
        clash = bool(traits.reaction and reactions and not reaction)  # both have a reaction, and not the same one
        moods = self._shared(self.moods, _anchored(self.series, MOOD_PREFIX))
        mood = bool(moods.intersection(traits.moods)) and not clash
        topics = self._shared(self.topics, self.series if self.series.startswith(TOPIC_PREFIX) else None)
        topic = bool(traits.topic and traits.topic in topics)
        category_series = _anchored(self.series, CATEGORY_PREFIX)
        # A sticker with no reaction, mood or topic can still join a pack filed under its category.
        plain = (category_series is not None and traits.category == category_series
                 and not (traits.reaction or traits.moods or traits.topic))
        if not (picture or reaction or mood or topic or plain):
            return None
        language = bool(traits.language and self.languages
                        and traits.language == self.languages.most_common(1)[0][0])
        category = bool(traits.category and (traits.category == category_series or (
            self.categories and traits.category == self.categories.most_common(1)[0][0])))
        return int(picture), int(reaction), int(mood), int(language), int(topic), int(category)


# ------------------------------------------------------------------ names
def readable(series: str) -> str:
    """The words a series is about ("monday office", "shocked", "office"), for the namer."""
    for prefix in (TOPIC_PREFIX, MOOD_PREFIX, CATEGORY_PREFIX):
        if series.startswith(prefix):
            return series.removeprefix(prefix).replace("-", " ")
    return series


def building_name(ctx: Context, series: str, kind: str, rating: str, category: str) -> PackName:
    """The deterministic title a building pack opens with (no AI call): its reaction's title, its mood or topic in
    the Hinglish topic style, else its category's title."""
    name: PackName | None = None
    if series in BUCKET_TITLES:
        name = PackName(*BUCKET_TITLES[series])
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
                volume: int, name: PackName | None = None) -> PackState:
    name = name or building_name(ctx, series, kind, rating, category)
    slug = slugify(f"{series}-{kind}-{rating}-v{volume}", 120)
    if series.startswith(THEME_PREFIX):
        slug = "theme--" + slug.removeprefix("theme-")
    row = ctx.store.insert_pack({
        "slug": slug, "title": volume_title(name.title, volume), "description": name.description, "kind": kind,
        "rating": rating, "category": category, "pack_type": "series", "series": series, "volume": volume,
        "status": "draft"})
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


def prune(ctx: Context, packs: list[PackState], info: dict[str, Row]) -> int:
    removed = 0
    for pack in packs:
        stale = [sid for sid in pack.items if info.get(sid, {}).get("status") != "published"]
        if stale and not pack.frozen:
            ctx.store.remove_pack_items(pack.id, stale)
            pack.items = [sid for sid in pack.items if sid not in stale]
            removed += len(stale)
    return removed


def read_meta(ctx: Context, source_ids: set[str]) -> dict[str, Row]:
    """Mood and famous person of these sources. Packing still works from the sticker rows if the read fails."""
    if not source_ids:
        return {}
    try:
        rows = ctx.store.source_meta(sorted(source_ids))
    except (StoreError, AttributeError) as error:
        ctx.log(f"compose: packing without source moods ({error})")
        return {}
    return {str(row["id"]): row for row in rows if row.get("id")}


def sort_into_packs(ctx: Context, packs: list[PackState], stickers: list[Row],
                    info: dict[str, Row]) -> tuple[int, int]:
    """Every published sticker not yet in a series pack joins the best-matching building pack, or opens one.

    Returns (stickers added, stickers waiting). A sticker waits only when its own series' building pack already
    holds its source picture, file or caption; it joins that series' next volume once the current one is full.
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
    if not queue:
        return 0, 0
    meta = read_meta(ctx, {str(sid) for sid in (
        *(s.get("source_id") for s in queue),
        *(info.get(member, {}).get("source_id") for p in latest.values() for member in p.items)) if sid})
    created = {p.id: i for i, p in enumerate(packs)}
    profiles: dict[str, Profile] = {}
    seen: dict[str, set[tuple[str, str]]] = {}

    def track(pack: PackState) -> None:
        profile = Profile(str(pack.row.get("series") or ""))
        for sid in pack.items:
            member = info.get(sid)
            if member is not None:
                profile.add(traits_of(member, meta.get(str(member.get("source_id")))))
        profiles[pack.id] = profile
        seen[pack.id] = {key for sid in pack.items for key in sticker_keys(info.get(sid, {}))}

    lanes: dict[tuple[str, str], list[PackState]] = defaultdict(list)
    for pack in latest.values():
        track(pack)
        lanes[(pack.row["kind"], pack.row["rating"])].append(pack)

    def open_volume(series: str, kind: str, rating: str, category: str) -> PackState:
        key = (series, kind, rating)
        volumes[key] += 1
        pack = create_pack(ctx, packs, series=series, kind=kind, rating=rating, category=category,
                           volume=volumes[key])
        created[pack.id] = len(created)
        previous = latest.get(key)
        if previous is not None:  # the full volume stops taking stickers; the new one is the series' building pack
            lanes[(kind, rating)].remove(previous)
        latest[key] = pack
        lanes[(kind, rating)].append(pack)
        track(pack)
        return pack

    added = waiting = 0
    for sticker in queue:
        traits = traits_of(sticker, meta.get(str(sticker.get("source_id"))))
        identities = sticker_keys(sticker)
        kind, rating = sticker["kind"], sticker["rating"]
        best: PackState | None = None
        best_rank: tuple[int, ...] = ()
        for pack in lanes[(kind, rating)]:
            fit = profiles[pack.id].fit(traits)
            if fit is None:
                continue
            room = len(pack.items) < limit
            if room and seen[pack.id] & identities:
                continue  # one per source picture, file and caption in a pack
            rank = (*fit, int(room), len(pack.items), -created[pack.id])
            if best is None or rank > best_rank:
                best, best_rank = pack, rank
        if best is not None and len(best.items) >= limit:
            target = open_volume(str(best.row.get("series")), kind, rating, traits.category)
        elif best is not None:
            target = best
        else:
            series = traits.series()
            current = latest.get((series, kind, rating))
            if current is not None and len(current.items) < limit:
                waiting += 1  # its own series' building pack already has this picture/caption: next volume
                continue
            target = open_volume(series, kind, rating, traits.category)
        target.items.append(sticker["id"])
        target.added.append(sticker["id"])
        profiles[target.id].add(traits)
        seen[target.id].update(identities)
        added += 1
    return added, waiting


# ------------------------------------------------------------------ curated themes
def theme_members(theme: PackTheme, kind: str, info: dict[str, Row], limit: int) -> list[str]:
    members: list[str] = []
    seen: set[tuple[str, str]] = set()
    for sid in theme.sticker_ids:
        sticker = info.get(sid, {})
        if (sticker.get("status") != "published" or sticker.get("rating") != "general"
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


def compose_themes(ctx: Context, packs: list[PackState], info: dict[str, Row]) -> tuple[int, int, int]:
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
            desired = theme_members(theme, kind, info, ctx.settings.packs.max_size)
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
    stickers = list(reversed(ctx.store.published_stickers()))  # oldest first
    packs = load_packs(ctx)
    before = len(packs)
    lookup_ids = {sid for p in packs for sid in p.items}
    lookup_ids.update(sid for theme in ctx.settings.pack_themes for sid in theme.sticker_ids)
    info = {s["id"]: s for s in stickers if s["id"] not in lookup_ids}
    if lookup_ids:
        info.update({s["id"]: s for s in ctx.store.stickers_by_id(sorted(lookup_ids))})
    stickers = [{**s, **info[s["id"]]} for s in stickers if info.get(s["id"], {}).get("status") == "published"]
    info.update({s["id"]: s for s in stickers})
    pruned = prune(ctx, packs, info)
    themed_added, themed_removed, themed_reordered = compose_themes(ctx, packs, info)
    pruned += themed_removed
    curated = {theme.category for theme in ctx.settings.pack_themes}
    building = [s for s in stickers if s["rating"] != "general" or s["category"] not in curated]
    added, waiting = sort_into_packs(ctx, packs, building, info)
    for pack in packs:
        if pack.added:
            ctx.store.add_pack_items([{"pack_id": pack.id, "sticker_id": sid, "position": pack.next_position + i}
                                      for i, sid in enumerate(pack.added)])
    weekly = weekly_due(ctx)
    changed = pruned or added or themed_added or themed_reordered
    counts = finalize(ctx, packs, info, refresh=bool(changed) and ctx.store.kind != "dry-run", weekly=weekly)
    if weekly:
        record_weekly(ctx, counts["packs_released_weekly"])
    summary: dict[str, Any] = {"pruned": pruned, "series_added": added, "themed_added": themed_added,
                               "packs_created": len(packs) - before, **counts}
    if waiting:
        summary["waiting_for_next_volume"] = waiting
    if weekly:
        summary["weekly_release"] = True
    return summary
