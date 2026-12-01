"""Stage 4 (`compose`): build packs from published stickers.

- Series packs per (category, kind, rating) are add-ready sets: they publish at >= 8 stickers and
  grow to 12, then volume+1 opens (owner decision 2026-11-11: packs of 8-12, not random singles).
- An editor can curate a theme by selecting published sticker IDs. Each theme has a static and an
  animated pack at most, and controls new general series in its category.
- Daily drops: an active trend with >= 6 matching stickers gets a `daily` pack (also capped at 12).
- kind and rating are part of every pack key, so static/animated and general/adult
  never mix. Non-published stickers are pruned from managed packs (and re-added
  if they are published again).
"""
from __future__ import annotations

from collections import defaultdict
from dataclasses import dataclass, field
from datetime import timedelta
from typing import Any

from ..ai.base import AIError, PackName, PackNameRequest
from ..imaging.decode import decode_image
from ..imaging.encode import EncodeError, encode_tray
from ..lexicon import lexical_flags
from ..naming import fallback_pack_name, volume_title
from ..policy import mentions_protected
from ..settings import PackTheme
from ..store.base import STICKERS_BUCKET, Row, StoreError
from ..textutil import slugify, tokens
from ..timeutil import iso
from .context import Context

CAPACITY = 12
SERIES_MIN = 8
DAILY_MIN = 6
MANAGED_TYPES = ("series", "daily")
FROZEN_STATUSES = ("taken_down", "archived")
THEME_PREFIX = "theme:"
_STOP = {"the", "and", "for", "with", "new", "news", "today", "india", "indian", "live", "update", "updates",
         "latest", "from", "will", "after", "about", "what", "this", "that", "hai", "kya", "aur", "bhi", "over"}


@dataclass
class PackState:
    row: Row
    items: list[str]
    added: list[str] = field(default_factory=list)
    next_position: int = 0
    metadata: dict[str, str] = field(default_factory=dict)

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
    if not safe_name(name, rating, ctx.protected):
        return fallback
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


def _samples(stickers: list[Row], category: str) -> list[str]:
    texts = [s.get("caption") or " ".join((s.get("tags") or [])[:4]) for s in stickers if s.get("category") == category]
    return [t for t in texts if t][:10]


def prune(ctx: Context, packs: list[PackState], info: dict[str, Row]) -> int:
    removed = 0
    for pack in packs:
        stale = [sid for sid in pack.items if info.get(sid, {}).get("status") != "published"]
        if stale and not pack.frozen:
            ctx.store.remove_pack_items(pack.id, stale)
            pack.items = [sid for sid in pack.items if sid not in stale]
            removed += len(stale)
    return removed


def grow_series(ctx: Context, packs: list[PackState], stickers: list[Row]) -> int:
    in_series = {sid for p in packs if p.row["pack_type"] == "series" for sid in p.items}
    added = 0
    for sticker in stickers:
        if sticker["id"] in in_series:
            continue
        key = (sticker["category"], sticker["kind"], sticker["rating"])
        same = [p for p in packs if p.row["pack_type"] == "series" and p.key == key]
        live = [p for p in same if not p.frozen]
        current = max(live, key=lambda p: p.row["volume"]) if live else None
        if current is None or len(current.items) >= CAPACITY:
            volume = max((p.row["volume"] for p in same), default=0) + 1
            current = create_pack(ctx, packs, pack_type="series", series=key[0], kind=key[1], rating=key[2],
                                  category=key[0], volume=volume, samples=_samples(stickers, key[0]))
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
        identities = {(field, value) for field, value in (
            ("source", sticker.get("source_id")), ("file", sticker.get("sha256")),
            ("caption", " ".join(tokens(sticker.get("caption") or ""))),
        ) if value}
        if seen & identities:
            continue
        members.append(sid)
        seen.update(identities)
        if len(members) == CAPACITY:
            break
    return members


def compose_themes(ctx: Context, packs: list[PackState], info: dict[str, Row]) -> tuple[int, int]:
    added, removed = 0, 0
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
            # Preserve the positions of retained members so an unchanged selection leaves saved pack versions alone.
            stale = [sid for sid in pack.items if sid not in desired]
            if stale:
                ctx.store.remove_pack_items(pack.id, stale)
                pack.items = [sid for sid in pack.items if sid in desired]
                removed += len(stale)
            additions = [sid for sid in desired if sid not in pack.items]
            pack.items.extend(additions)
            pack.added.extend(additions)
            added += len(additions)
    return added, removed


def trend_phrases(trend: Row) -> list[str]:
    phrases = []
    for label in [trend.get("title") or "", *(trend.get("keywords") or [])]:
        words = tokens(label)
        if len({word for word in words if len(word) >= 3 and word not in _STOP}) >= 2:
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


def daily_drops(ctx: Context, packs: list[PackState], stickers: list[Row]) -> int:
    added = 0
    for trend in ctx.store.active_trends(ctx.now() - timedelta(hours=48)):
        if mentions_protected(trend.get("title") or "", ctx.protected):
            continue  # never title a pack after a protected person
        phrases = trend_phrases(trend)
        groups: dict[tuple[str, str], list[Row]] = defaultdict(list)
        for sticker in stickers:
            if matches_trend(sticker, trend["id"], phrases):
                groups[(sticker["kind"], sticker["rating"])].append(sticker)
        for (kind, rating), group in groups.items():
            series = f"trend-{trend['id']}"
            pack = next((p for p in packs if p.row["pack_type"] == "daily" and p.key == (series, kind, rating)), None)
            if pack is None:
                if len(group) < DAILY_MIN:
                    continue
                pack = create_pack(ctx, packs, pack_type="daily", series=series, kind=kind, rating=rating,
                                   category=trend.get("category") or "trending", volume=1,
                                   samples=[s.get("caption") or "" for s in group], trend=trend["title"])
            if pack.frozen:
                continue
            for sticker in sorted(group, key=lambda s: -(s.get("quality") or 0)):
                if sticker["id"] not in pack.items and len(pack.items) < CAPACITY:
                    pack.items.append(sticker["id"])
                    pack.added.append(sticker["id"])
                    added += 1
    return added


def upload_tray(ctx: Context, pack_id: str, cover: Row) -> None:
    try:
        image = decode_image(ctx.store.download(STICKERS_BUCKET, cover["file_path"])).image
        ctx.store.upload(STICKERS_BUCKET, f"trays/{pack_id}.png", encode_tray(image), "image/png", cache_seconds=3600)
    except (StoreError, EncodeError, ValueError, OSError) as error:
        ctx.log(f"compose: tray for {pack_id} skipped ({error})")


def finalize(ctx: Context, packs: list[PackState], info: dict[str, Row], refresh: bool) -> dict[str, int]:
    fresh = {r["id"]: r for r in ctx.store.packs()} if refresh else {}
    counts = {"packs_updated": 0, "packs_published": 0}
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
        minimum = SERIES_MIN if row.get("pack_type") == "series" else DAILY_MIN
        if row.get("status") == "draft" and ctx.settings.publish.auto_publish and len(published) >= minimum:
            fields["status"] = "published"
            fields["published_at"] = row.get("published_at") or iso(ctx.now())
            counts["packs_published"] += 1
        elif (row.get("status") == "published" and (row.get("series") or "").startswith(THEME_PREFIX)
              and len(published) < SERIES_MIN):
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
    pruned = prune(ctx, packs, info)
    themed_added, themed_removed = compose_themes(ctx, packs, info)
    pruned += themed_removed
    curated = {theme.category for theme in ctx.settings.pack_themes}
    legacy_stickers = [s for s in stickers if s["rating"] != "general" or s["category"] not in curated]
    series_added = grow_series(ctx, packs, legacy_stickers)
    daily_added = daily_drops(ctx, packs, stickers)
    for pack in packs:
        if pack.added:
            ctx.store.add_pack_items([{"pack_id": pack.id, "sticker_id": sid, "position": pack.next_position + i}
                                      for i, sid in enumerate(pack.added)])
    changed = pruned or series_added or daily_added or themed_added
    counts = finalize(ctx, packs, info, refresh=bool(changed) and ctx.store.kind != "dry-run")
    return {"pruned": pruned, "series_added": series_added, "daily_added": daily_added, "themed_added": themed_added,
            "packs_created": len(packs) - before, **counts}
