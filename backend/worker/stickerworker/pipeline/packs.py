"""Stage 4 (`compose`): build packs from published stickers.

- Series packs are add-ready sets grouped by THEME / reaction intent (grouping.group_key), not just
  category, so a pack is a coherent set ("Office Ke Dukh", "Chai Pe Charcha") instead of an
  interchangeable "Meme Mania". They publish at >= 8 stickers and grow to 12, then volume+1 opens
  (owner decision 2026-11-11: packs of 8-12, not random singles). Within a pack the composer prefers
  the stronger render of a shared scene/source and spreads distinct reaction intents (intent_signature).
  Names come from the actual members, not the whole category.
- An editor can curate a theme by selecting published sticker IDs. Each theme has a static and an
  animated pack at most, and controls new general series in its category.
- Daily drops: an active trend with >= 6 matching stickers gets a `daily` pack (also capped at 12). A daily
  draft only publishes while its trend is still active, and not when most of its stickers already sit in another
  published daily pack (old drafts from loose trend matching once flooded Discover with look-alike packs).
- kind and rating are part of every pack key, so static/animated and general/adult
  never mix. Non-published stickers are pruned from managed packs (and re-added
  if they are published again).
"""
from __future__ import annotations

from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import timedelta
from typing import Any

from ..ai.base import AIError, PackName, PackNameRequest
from ..grouping import BUCKET_TITLES, TOPIC_PREFIX, group_key, intent_signature, is_specific_group
from ..imaging.decode import decode_image
from ..imaging.encode import EncodeError, encode_tray
from ..lexicon import lexical_flags
from ..naming import fallback_pack_name, title_ok, topic_pack_name, volume_title
from ..policy import mentions_protected
from ..settings import PackTheme
from ..store.base import STICKERS_BUCKET, Row, StoreError
from ..textutil import caption_key, slugify
from ..timeutil import iso
from .context import Context
from .trends import matches_trend, trend_phrases

CAPACITY = 12
SERIES_MIN = 8
MIN_TO_NAME = 2  # members a new series group needs before the namer is asked (one sticker shows no theme)
DAILY_MIN = 6
DAILY_MAX_OVERLAP = 0.5  # share of a daily pack's stickers already in other published daily packs
TREND_WINDOW = timedelta(hours=48)
MANAGED_TYPES = ("series", "daily")
# `hidden` = auto-hidden by community reports; compose leaves it exactly as it is until an admin restores it.
FROZEN_STATUSES = ("taken_down", "archived", "hidden")
THEME_PREFIX = "theme:"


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


def pack_name(ctx: Context, category: str, kind: str, rating: str, samples: list[str], trend: str = "") -> PackName:
    fallback = fallback_pack_name(category, kind, rating, trend)
    if ctx.ai is None or ctx.ai.remaining("text") <= 0:
        return fallback
    try:
        name = ctx.ai.name_pack(PackNameRequest(category, kind, rating, tuple(samples[:10]), trend))
    except AIError as error:
        ctx.log(f"compose: pack title fallback ({error})")
        return fallback
    if not name.coherent or not title_ok(name.title) or not safe_name(name, rating, ctx.protected):
        return fallback  # trend/category packs match deterministically: a refusal only means we use our own name
    title = name.title if rating != "adult" or name.title.startswith("18+") else f"18+ {name.title}"
    return PackName(title, name.description or fallback.description)


def create_pack(ctx: Context, packs: list[PackState], *, pack_type: str, series: str, kind: str, rating: str,
                category: str, volume: int, samples: list[str] | None = None, trend: str = "",
                name: PackName | None = None) -> PackState:
    name = name or pack_name(ctx, category, kind, rating, samples or [], trend)
    slug = slugify(f"{series}-{kind}-{rating}-v{volume}", 120)
    if series.startswith(THEME_PREFIX):
        slug = "theme--" + slug.removeprefix("theme-")
    row = ctx.store.insert_pack({
        "slug": slug, "title": volume_title(name.title, volume), "description": name.description, "kind": kind,
        "rating": rating, "category": category, "pack_type": pack_type, "series": series, "volume": volume,
        "status": "draft"})
    state = PackState(row, [])
    packs.append(state)
    return state


def sticker_keys(sticker: Row) -> set[tuple[str, str]]:
    return {(field, value) for field, value in (
        ("source", sticker.get("source_id")), ("file", sticker.get("sha256")),
        ("caption", caption_key(sticker.get("caption") or "")),
    ) if value}


def member_samples(members: list[Row]) -> list[str]:
    """Real captions (or top tags) of the stickers that go INTO a pack, for naming from members."""
    samples: list[str] = []
    for sticker in members:
        text = sticker.get("caption") or " ".join((sticker.get("tags") or [])[:4])
        if text and text not in samples:
            samples.append(text)
        if len(samples) == 10:
            break
    return samples


def series_name(ctx: Context, bucket: str, kind: str, rating: str, members: list[Row]) -> PackName | None:
    """Name a series pack from its ACTUAL members and its theme, not the whole category.

    None = coherence refusal: the namer judged the members do not share one situation, so no pack is built and
    they stay in the pool. A title that breaks the naming rules (naming.title_ok) or policy falls back instead."""
    category = Counter(str(s["category"]) for s in members).most_common(1)[0][0] if members else bucket
    # The topic name is derived from the model's `analysis.topic` slug, so it is the one fallback that is not a
    # hard-coded constant: screen it like any other published title. An unsafe topic (e.g. "sexy boss",
    # "<protected person>") would otherwise reach Discover on the offline / budget-spent / AIError paths, which
    # all return `fallback` unscreened. If it fails, drop to the deterministic bucket/category name.
    topic_name = topic_pack_name(bucket)
    if topic_name is not None and not safe_name(topic_name, rating, ctx.protected):
        topic_name = None
    title, description = BUCKET_TITLES.get(bucket, ("", ""))
    if topic_name is not None:
        fallback = topic_name
    elif title:
        fallback = PackName(title, description)
    else:
        fallback = fallback_pack_name(category, kind, rating)
    if kind == "animated":
        fallback = PackName(f"{fallback.title} (Moving)"[:60], fallback.description)
    if rating == "adult":
        fallback = PackName(f"18+ {fallback.title}"[:60], fallback.description)
    if ctx.ai is None or ctx.ai.remaining("text") <= 0:
        return fallback
    # Give the namer the readable situation (e.g. "monday office") rather than the raw "topic:" slug.
    label = bucket.removeprefix(TOPIC_PREFIX).replace("-", " ") if bucket.startswith(TOPIC_PREFIX) else bucket
    try:
        name = ctx.ai.name_pack(PackNameRequest(label, kind, rating, tuple(member_samples(members)[:10]), ""))
    except AIError as error:
        ctx.log(f"compose: series title fallback ({error})")
        return fallback
    if not name.coherent:
        return None
    if not title_ok(name.title) or not safe_name(name, rating, ctx.protected):
        return fallback
    title = name.title if rating != "adult" or name.title.startswith("18+") else f"18+ {name.title}"
    return PackName(title, name.description or fallback.description)


def diversify(members: list[Row]) -> list[Row]:
    """Rotate members so distinct reaction intents come first; within a signature keep the given order.

    Members arrive strongest-render-first, so this fills a pack with the best of each intent before
    repeating one, which limits near-duplicate reactions without dropping any distinct caption.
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


def grow_series(ctx: Context, packs: list[PackState], stickers: list[Row], info: dict[str, Row]) -> int:
    """Fill theme/reaction series packs. Key = (theme bucket, kind, rating), named from members.

    Stickers are grouped by `grouping.group_key` (not raw category), the strongest render of a shared
    scene/source wins, and distinct reaction intents are spread across the pack before repeating.
    """
    in_series = {sid for p in packs if p.row["pack_type"] == "series" for sid in p.items}
    seen_by_pack = {p.id: {key for sid in p.items for key in sticker_keys(info.get(sid, {}))}
                    for p in packs if p.row["pack_type"] == "series" and not p.frozen}
    order = {s["id"]: i for i, s in enumerate(stickers)}
    groups: dict[tuple[str, str, str], list[Row]] = defaultdict(list)
    for sticker in stickers:
        if sticker["id"] not in in_series:
            key = group_key(sticker)
            if is_specific_group(key):  # coherence: only a topic or reaction bucket earns a pack, never a bare category
                groups[(key, sticker["kind"], sticker["rating"])].append(sticker)
    added = 0
    for key in sorted(groups):
        bucket, kind, rating = key
        has_pack = any(p.row["pack_type"] == "series" and p.key == key and not p.frozen for p in packs)
        if len(groups[key]) < MIN_TO_NAME and not has_pack:
            # One sticker can't show a shared theme: the namer refused every such group on the 8 Dec live pass (five
            # wasted calls a pass). It waits in the pool for a second member.
            continue
        # Strongest render of a shared scene first (quality desc, then oldest), then rotate distinct intents.
        members = diversify(sorted(groups[key], key=lambda s: (-(s.get("quality") or 0), order[s["id"]])))
        for sticker in members:
            same = [p for p in packs if p.row["pack_type"] == "series" and p.key == key]
            live = [p for p in same if not p.frozen]
            current = max(live, key=lambda p: p.row["volume"]) if live else None
            if current is None or len(current.items) >= CAPACITY:
                name = series_name(ctx, bucket, kind, rating, members)
                if name is None:  # coherence refusal: leave these members in the pool for a better grouping
                    ctx.log(f"compose: {bucket} ({kind}/{rating}) members do not share one situation; no pack")
                    break
                volume = max((p.row["volume"] for p in same), default=0) + 1
                current = create_pack(ctx, packs, pack_type="series", series=bucket, kind=kind, rating=rating,
                                      category=Counter(str(s["category"]) for s in members).most_common(1)[0][0],
                                      volume=volume, name=name)
                seen_by_pack[current.id] = set()
            identities = sticker_keys(sticker)
            if seen_by_pack[current.id] & identities:
                continue  # a weaker render of a scene/caption already in this pack
            seen_by_pack[current.id].update(identities)
            current.items.append(sticker["id"])
            current.added.append(sticker["id"])
            in_series.add(sticker["id"])
            added += 1
    return added


def theme_members(theme: PackTheme, kind: str, info: dict[str, Row]) -> list[str]:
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
        if len(members) == CAPACITY:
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
            desired = theme_members(theme, kind, info)
            title = theme.title if kind == "static" else f"{theme.title} Animated"
            if pack is None:
                if not desired:
                    continue
                pack = create_pack(ctx, packs, pack_type="series", series=series, kind=kind, rating="general",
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


def daily_drops(ctx: Context, packs: list[PackState], stickers: list[Row], info: dict[str, Row],
                trends: list[Row]) -> int:
    added = 0
    for trend in trends:
        if mentions_protected(trend.get("title") or "", ctx.protected):
            continue  # never title a pack after a protected person
        phrases = trend_phrases(trend["title"], trend.get("keywords") or [])
        groups: dict[tuple[str, str], list[Row]] = defaultdict(list)
        for sticker in stickers:
            if matches_trend(sticker, trend["id"], phrases):
                groups[(sticker["kind"], sticker["rating"])].append(sticker)
        for (kind, rating), group in groups.items():
            series = f"trend-{trend['id']}"
            pack = next((p for p in packs if p.row["pack_type"] == "daily" and p.key == (series, kind, rating)), None)
            if pack is not None and pack.frozen:
                continue
            members = pack.items if pack is not None else []
            seen = {key for sid in members for key in sticker_keys(info.get(sid, {}))}
            selected: list[Row] = []
            for sticker in sorted(group, key=lambda s: -(s.get("quality") or 0)):
                if len(members) + len(selected) >= CAPACITY:
                    break
                identities = sticker_keys(sticker)
                if sticker["id"] not in members and not (identities & seen):
                    selected.append(sticker)
                    seen.update(identities)
            if pack is None:
                if len(selected) < DAILY_MIN:
                    continue
                pack = create_pack(ctx, packs, pack_type="daily", series=series, kind=kind, rating=rating,
                                   category=trend.get("category") or "trending", volume=1,
                                   samples=[s.get("caption") or "" for s in selected], trend=trend["title"])
            ids = [s["id"] for s in selected]
            pack.items.extend(ids)
            pack.added.extend(ids)
            added += len(ids)
    return added


def upload_tray(ctx: Context, pack_id: str, cover: Row) -> None:
    try:
        image = decode_image(ctx.store.download(STICKERS_BUCKET, cover["file_path"])).image
        ctx.store.upload(STICKERS_BUCKET, f"trays/{pack_id}.png", encode_tray(image), "image/png", cache_seconds=3600)
    except (StoreError, EncodeError, ValueError, OSError) as error:
        ctx.log(f"compose: tray for {pack_id} skipped ({error})")


def daily_may_publish(row: Row, published: list[str], active_trends: set[str], daily_members: set[str]) -> bool:
    series = str(row.get("series") or "")
    if not series.startswith("trend-") or series.removeprefix("trend-") not in active_trends:
        return False  # the moment has passed: a stale daily drop stays a draft
    overlap = sum(1 for sid in published if sid in daily_members)
    return overlap <= DAILY_MAX_OVERLAP * len(published)


def finalize(ctx: Context, packs: list[PackState], info: dict[str, Row], refresh: bool,
             active_trends: set[str] | None = None) -> dict[str, int]:
    fresh = {r["id"]: r for r in ctx.store.packs()} if refresh else {}
    counts = {"packs_updated": 0, "packs_published": 0, "daily_held": 0}
    daily_members = {sid for pack in packs for sid in pack.items
                     if pack.row.get("pack_type") == "daily"
                     and fresh.get(pack.id, pack.row).get("status") == "published"}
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
        series_min = ctx.settings.packs.series_min
        minimum = series_min if row.get("pack_type") == "series" else DAILY_MIN
        ready = row.get("status") == "draft" and ctx.settings.publish.auto_publish and len(published) >= minimum
        if ready and row.get("pack_type") == "daily" and not daily_may_publish(
                row, published, active_trends or set(), daily_members):
            ready = False
            counts["daily_held"] += 1
        if ready:
            if row.get("pack_type") == "daily":
                daily_members.update(published)
            fields["status"] = "published"
            fields["published_at"] = row.get("published_at") or iso(ctx.now())
            counts["packs_published"] += 1
        elif (row.get("status") == "published" and (row.get("series") or "").startswith(THEME_PREFIX)
              and len(published) < series_min):
            fields["status"] = "draft"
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
    pruned = prune(ctx, packs, info)
    themed_added, themed_removed, themed_reordered = compose_themes(ctx, packs, info)
    pruned += themed_removed
    curated = {theme.category for theme in ctx.settings.pack_themes}
    legacy_stickers = [s for s in stickers if s["rating"] != "general" or s["category"] not in curated]
    series_added = grow_series(ctx, packs, legacy_stickers, info)
    trends = ctx.store.active_trends(ctx.now() - TREND_WINDOW)
    daily_added = daily_drops(ctx, packs, stickers, info, trends)
    for pack in packs:
        if pack.added:
            ctx.store.add_pack_items([{"pack_id": pack.id, "sticker_id": sid, "position": pack.next_position + i}
                                      for i, sid in enumerate(pack.added)])
    changed = pruned or series_added or daily_added or themed_added or themed_reordered
    counts = finalize(ctx, packs, info, refresh=bool(changed) and ctx.store.kind != "dry-run",
                      active_trends={str(t["id"]) for t in trends})
    return {"pruned": pruned, "series_added": series_added, "daily_added": daily_added, "themed_added": themed_added,
            "packs_created": len(packs) - before, **counts}
