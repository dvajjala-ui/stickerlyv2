"""Catalog-first reaction packs: which reaction slots of a curated theme have no published sticker yet, and which
analysed sources could fill them (owner priorities, 20 Dec: "query the eligible catalog first, reuse matching
stickers, then generate for missing reactions only").

`preview` reads the published catalog exactly the way the pack composer does (packs.reaction_members), so what it
reports as covered is what compose would put in the pack, and what it reports as missing is a real gap. It writes
nothing: run it against the live project to see the catalog before any sticker is made (`stickerworker theme-gaps`).

`gap_sources` picks, from analysed sources already in the queue, those whose own reading of the picture names a
missing reaction, so `create_focus.gaps` can make those first. It never widens what may be made: every picked source
still goes through the same policy, fit, caption and quality checks as any other, and the theme's lane rules apply
(general rating, the theme's category, nothing adult, nothing explicit).
"""
from __future__ import annotations

from collections.abc import Collection, Iterable, Mapping, Sequence
from dataclasses import dataclass
from typing import Any

from ..settings import PackTheme
from ..store.base import Store
from ..textutil import tokens
from . import packs

KINDS = ("static", "animated")
POOL = 200  # analysed sources read per run to look for gap matches (one query, newest score first)


@dataclass(frozen=True)
class ThemeCoverage:
    theme: str
    kind: str
    covered: tuple[tuple[str, str], ...]  # (reaction label, sticker id), in the theme's order
    missing: tuple[str, ...]              # reaction labels with no eligible sticker

    def to_json(self) -> dict[str, Any]:
        return {"theme": self.theme, "kind": self.kind, "covered": [list(c) for c in self.covered],
                "missing": list(self.missing)}


@dataclass(frozen=True)
class Gap:
    theme: str
    category: str
    kind: str
    reaction: str                  # the slot's label (its first alias)
    aliases: tuple[str, ...]


def _phrase(value: Any) -> str:
    return " " + " ".join(tokens(str(value))) + " " if value else ""


def preview(themes: Sequence[PackTheme], published: Iterable[Mapping[str, Any]], max_size: int, *,
            removals: Mapping[tuple[str, str], Collection[str]] | None = None) -> list[ThemeCoverage]:
    """Coverage of every reaction theme, per format, from published sticker rows. Pure: no store, no writes."""
    info = {str(s["id"]): dict(s) for s in published if s.get("id")}
    out: list[ThemeCoverage] = []
    for theme in themes:
        if not theme.reactions:
            continue
        slots = theme.reactions[:max_size]
        for kind in KINDS:
            removed = removals.get((theme.id, kind), ()) if removals else ()
            members, missing = packs.reaction_members(theme, kind, info, max_size, removed)
            labels = [aliases[0] for aliases in slots if aliases[0] not in missing]
            out.append(ThemeCoverage(theme.id, kind, tuple(zip(labels, members, strict=True)), tuple(missing)))
    return out


def current_coverage(store: Store, themes: Sequence[PackTheme], max_size: int) -> list[ThemeCoverage]:
    series = {packs.THEME_PREFIX + theme.id: theme.id for theme in themes if theme.reactions}
    keys = {row["id"]: (series[row["series"]], row["kind"]) for row in store.packs()
            if row.get("series") in series and row.get("volume") == 1 and row.get("rating") == "general"}
    removals: dict[tuple[str, str], set[str]] = {}
    for row in store.pack_item_removals(list(keys)):
        removals.setdefault(keys[row["pack_id"]], set()).add(row["sticker_id"])
    return preview(themes, store.published_stickers(), max_size, removals=removals)


def gaps(themes: Sequence[PackTheme], coverage: Sequence[ThemeCoverage]) -> list[Gap]:
    by_id = {t.id: t for t in themes}
    out: list[Gap] = []
    for c in coverage:
        theme = by_id.get(c.theme)
        if theme is None:
            continue
        aliases = {slot[0]: slot for slot in theme.reactions}
        out += [Gap(theme.id, theme.category, c.kind, label, tuple(aliases[label])) for label in c.missing
                if label in aliases]
    return out


def _animated(row: Mapping[str, Any]) -> bool:
    return str(row.get("mime") or "").startswith("video/") or int(row.get("frames") or 1) > 1


def source_matches(row: Mapping[str, Any], gap: Gap) -> bool:
    """Does this analysed source's own reading name the gap's reaction, in the theme's lane?"""
    if row.get("collector") == "creator":
        return False
    analysis = row.get("analysis") if isinstance(row.get("analysis"), Mapping) else {}
    meta = analysis.get("metadata") if isinstance(analysis.get("metadata"), Mapping) else {}
    category = analysis.get("category") or row.get("category")
    if category != gap.category or (gap.kind == "animated") != _animated(row):
        return False
    if (analysis.get("nsfw") or row.get("nsfw") or "none") != "none":
        return False  # a theme pack is general-rated: nothing suggestive or explicit is made for it
    fields = [meta.get("reaction"), analysis.get("reply_context"), meta.get("situation"), analysis.get("description"),
              *(analysis.get("tags") or []), *(analysis.get("mood") or [])]
    phrases = [_phrase(f) for f in fields if isinstance(f, str) and f.strip()]
    terms = [_phrase(a) for a in gap.aliases if a.strip()]
    return any(term in phrase for phrase in phrases for term in terms)


def gap_sources(rows: Sequence[Mapping[str, Any]], open_gaps: Sequence[Gap],
                limit: int) -> list[tuple[Gap, Mapping[str, Any]]]:
    """At most one source per gap, best queue position first, and no source for two gaps."""
    picked: list[tuple[Gap, Mapping[str, Any]]] = []
    used: set[str] = set()
    for gap in open_gaps:
        for row in rows:
            rid = str(row.get("id") or "")
            if rid and rid not in used and source_matches(row, gap):
                picked.append((gap, row))
                used.add(rid)
                break
        if len(picked) >= limit:
            break
    return picked
