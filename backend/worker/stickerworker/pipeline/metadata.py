"""Metadata stage (owner, 10 Dec 2026): a second vision model (Gemini's free tier by default) enriches a collected
picture with search words and a safety second opinion, so the app's search finds the sticker and the stricter of the
two safety opinions always wins.

It reads pictures that have an analysis but no `analysis.metadata` yet, asks the model, and writes the metadata back
into `source_images.analysis.metadata`. The search words and mood extend the picture's `tags` (the database rebuilds
`search_text` from them), and any published sticker of that picture gets the same words, so live search improves.
Status is never changed here: the create stage still turns the picture into a sticker. Safety is merged
stricter-only (ai/metadata.merge_into_analysis), so this can hold or re-rate a picture as unsafe but never clear one.
The film, line and song it reads are checked like the rest: a protected person named in them (a court order covers
catchphrases too) is recorded as the picture's public figure, so the usual rules reject it. The actor is taken out of
the search words. pipeline/details.py then puts what is sure enough on the stickers (`settings.film`).
A sticker that is already public and breaks a safety rule under the stricter reading is hidden (23 Dec 2026: ten sexual
jokes on real people had stayed public); an admin can restore it.

Off unless `settings.metadata.enabled` and a GEMINI_API_KEY are set (ctx.metadata). A rate limit or timeout stops the
run cleanly for the next one; a wrong key turns the stage off for the run and says so. Collected public pictures
only: a user's own upload or the 18+ vault is never sent to a free tier that may train on it.
"""
from __future__ import annotations

from collections import Counter
from collections.abc import Sequence
from dataclasses import replace
from typing import Any

from ..ai.metadata import Metadata, MetadataBroken, MetadataClient, MetadataWaiting, merge_into_analysis, new_tags
from ..analysis import InvalidAnalysis, analysis_from_row
from ..imaging import clip
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, sniff_mime, vision_jpeg
from ..policy import screen_source
from ..store.base import SOURCES_BUCKET, StoreError
from ..timeutil import iso, ist_day_start
from . import details
from .context import Context

PER_RUN = 60
SAFETY_REASONS = ("real_person_sexualised", "minor_unsafe", "explicit", "hate", "slur", "graphic_violence",
                  "protected_person")


def unsafe_now(ctx: Context, row: dict[str, Any], merged: dict[str, Any]) -> str:
    """The safety rules this picture breaks under the merged reading, or "". Owner-adjustable content rules (animals,
    politics) are not safety: a sticker made while they allowed it stays."""
    fields = {**row, "analysis": merged, "nsfw": merged.get("nsfw"), "minors": merged.get("minors_likely")}
    try:
        verdict = screen_source(analysis_from_row(fields, ctx.settings.categories), ctx.protected, ctx.settings.publish,
                                ctx.settings.categories)
    except InvalidAnalysis:
        return ""
    return ",".join(r for r in verdict.reasons if r.startswith(SAFETY_REASONS))


def broken_rule(unsafe: str, rating: Any, merged: dict[str, Any]) -> str:
    """Why a sticker of this picture may not stay public, or "". `unsafe` is unsafe_now of the picture.
    18+ humour is never public in the general lane; an admin may re-rate it 18+ and restore it."""
    return unsafe or ("adult_in_general" if rating == "general" and merged.get("nsfw") == "suggestive" else "")


def safety_check(ctx: Context, hide: Sequence[str] = ()) -> dict[str, Any]:
    """Every published sticker against the reading stored now. A reading that was not written by `run` (a bulk import,
    an admin's edit) is otherwise never compared with the stickers already out: 11 of 448 on 25 Dec 2026.

    Reports, and hides only the reported stickers whose id starts with one of `hide`: a reading can be too strict."""
    stickers = ctx.store.published_stickers()
    sources = ctx.store.source_analyses([str(s["source_id"]) for s in stickers if s.get("source_id")])
    rows = {str(r["id"]): r for r in sources}
    found, hidden = [], 0
    for sticker in stickers:
        row = rows.get(str(sticker.get("source_id")))
        if row is None or not isinstance(row.get("analysis"), dict):
            continue
        merged = row["analysis"]
        why = broken_rule(unsafe_now(ctx, row, merged), sticker.get("rating"), merged)
        if not why and sticker.get("rating") == "adult" and merged.get("minors_likely"):
            why = "minor_in_adult"
        if not why:
            continue
        chosen = any(len(prefix) >= 8 and str(sticker["id"]).startswith(prefix) for prefix in hide)
        if chosen and not ctx.dry_run:
            ctx.store.hide_sticker(sticker["id"], f"safety:{why}", f"Safety check: {why}")
            hidden += 1
        found.append({"id": sticker["id"], "rating": sticker.get("rating"), "why": why, "hidden": chosen,
                      "caption": sticker.get("caption"), "description": merged.get("description")})
    return {"checked": len(stickers), "found": found, "hidden": hidden}


def check_titles(ctx: Context, meta: Metadata) -> Metadata:
    """The optional Wikidata look-up (titles.py) of a film or song the picture is sure enough about. No answer changes
    nothing; "missing" keeps the title in the catalog and off the stickers."""
    if ctx.titles is None:
        return meta
    for kind in ("film", "song"):
        name = getattr(meta, kind)
        if not name or getattr(meta, f"{kind}_confidence") < ctx.settings.film.min_confidence:
            continue
        found = ctx.titles.check(kind, name, meta.era)
        if found.status:
            meta = replace(meta, **{kind: found.title or name, f"{kind}_check": found.status,
                                    f"{kind}_year": found.year, f"{kind}_id": found.id})
    return meta


def _still_jpeg(data: bytes, mime: str) -> bytes:
    """One JPEG for the model: the picture itself, or a video/clip poster frame (same as analyze.prepare)."""
    image = clip.poster(data, mime) if mime in VIDEO_MIMES else decode_image(data).image
    return vision_jpeg(image)


def _enrich_one(clients: list[MetadataClient], jpeg: bytes, context: dict[str, Any],
                summary: Counter, log: Any) -> Metadata | None:
    """Ask each provider in turn until one answers. A provider that is misconfigured (MetadataBroken) is dropped for
    the rest of the run; a transient failure (MetadataWaiting) just moves to the next provider. None = none could."""
    for client in list(clients):
        try:
            meta = client.describe(jpeg, context=context)
            summary["by_" + client.provider] += 1
            return meta
        except MetadataBroken as error:
            log(f"metadata: {client.provider} off for this run ({error})")
            summary["broken_" + client.provider] = str(error)
            clients.remove(client)
        except MetadataWaiting:
            continue
    return None


def run(ctx: Context, limit: int = PER_RUN) -> dict[str, Any]:
    clients = [c for c in (ctx.metadata, ctx.metadata_fallback) if c is not None]
    if not clients:
        return {"skipped": "metadata_off"}
    # per_day is a real daily cap across providers: subtract what today's runs already enriched (chain runs every 30m).
    spent_today = ctx.store.metadata_calls_since(ist_day_start(ctx.now()))
    left_today = max(0, ctx.settings.metadata.per_day - spent_today)
    if left_today == 0:
        return {"skipped": "daily_cap", "spent_today": spent_today}
    cap = min(limit, left_today)
    rows = ctx.store.sources_missing_metadata(cap, backfill=ctx.settings.metadata.backfill)
    summary: Counter[str] = Counter()
    summary["waiting"] = len(rows)
    for row in rows:
        mime = str(row.get("mime") or "")
        try:
            data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
            jpeg = _still_jpeg(data, sniff_mime(data) or mime)
        except (StoreError, DecodeError, OSError) as error:
            ctx.log(f"metadata: skip {row['id']} ({type(error).__name__})")
            summary["unreadable"] += 1
            continue
        context = {"category": (row.get("analysis") or {}).get("category"),
                   "note": (row.get("analysis") or {}).get("description")}
        meta = _enrich_one(clients, jpeg, context, summary, ctx.log)
        if meta is None:
            summary["stopped"] = "all_providers_broken" if not clients else "all_providers_waiting"
            break
        if ctx.dry_run:
            summary["would_enrich"] += 1
            continue
        analysis = row.get("analysis") or {}
        # Before anything else sees them: who the words name, then no actor in the film fields or search words.
        named = details.protected_in(meta, ctx.protected)
        meta = check_titles(ctx, details.without_people(meta, analysis.get("public_figure")))
        merged = merge_into_analysis(analysis, meta)
        if named and named not in details.people(merged.get("public_figure")):
            merged["public_figure"] = ", ".join([named, *details.people(merged.get("public_figure"))])[:80]
        merged["metadata"]["at"] = iso(ctx.now())  # the marker that this picture has been enriched
        # The safety second opinion may have tightened these denormalised columns; keep them in step with analysis.
        fields: dict[str, Any] = {"analysis": merged, "tags": merged.get("tags"),
                                  "nsfw": merged.get("nsfw"), "minors": merged.get("minors_likely")}
        if merged.get("public_figure") != analysis.get("public_figure"):
            fields["public_figure"] = merged["public_figure"]
        try:
            ctx.store.update_source(row["id"], fields)
        except StoreError as error:
            ctx.log(f"metadata: could not save {row['id']} ({error})")
            summary["save_failed"] += 1
            continue
        summary["enriched"] += 1
        unsafe = unsafe_now(ctx, row, merged)
        stickers = ctx.store.stickers_of_source(row["id"])
        details.reopen(ctx, (s["id"] for s in stickers))
        for sticker in stickers:
            broken = broken_rule(unsafe, sticker.get("rating"), merged)
            if broken and sticker.get("status") == "published":
                ctx.store.hide_sticker(sticker["id"], f"safety:{broken}", f"Second safety check: {broken}")
                summary["stickers_hidden"] += 1
            with_words = details.search_words(new_tags(sticker.get("tags") or [], meta), merged.get("public_figure"),
                                              row.get("public_figure"))
            if with_words != (sticker.get("tags") or []):
                ctx.store.set_sticker_tags(sticker["id"], with_words)
                summary["stickers_tagged"] += 1
    return dict(summary)
