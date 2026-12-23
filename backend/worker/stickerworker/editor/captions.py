"""Editor task `captions`: GPT writes the caption lines the worker asked for (owner, 10 Dec 2026: "text generation
will all go gpt side").

The worker leaves each request in the picture's mailbox (editor/mailbox.py) with exactly the input its own writer would
get. This task takes the waiting pictures in batches, puts them on one numbered sheet with their requests, and asks
GPT with the worker's own caption rules (editor/prompts.captions_prompt). Each picture's lines go back into its
mailbox and its wait is lifted, so the next worker run publishes from them after its usual checks. Adult lines for a
picture whose request wanted none are dropped here too, before the worker drops them again, and gaali is masked here
too (policy.own_caption), so the mailbox never holds it spelled out.
"""
from __future__ import annotations

from collections.abc import Mapping, Sequence
from datetime import timedelta
from typing import Any

from ..analysis import normalize_caption
from ..policy import own_caption
from ..store.base import SOURCES_BUCKET, Row, StoreError
from . import mailbox
from .codex import CodexError
from .context import EditorContext
from .prompts import captions_prompt, captions_schema
from .sheets import batches, sheet, tile_for

PURPOSE = "editor_captions"
LIMIT = 36  # pictures per run (three sheets)
TRENDING = 12  # the day's top topics given to GPT as context for every sheet
TRENDING_HOURS = 48
PER_SHEET = 12


def _wanted_adult(request: Mapping[str, Any]) -> bool:
    want = request.get("want")
    return isinstance(want, Mapping) and bool(want.get("adult"))


def lines_for(request: Mapping[str, Any], written: Any) -> list[Any]:
    lines = [item for item in written if isinstance(item, Mapping)] if isinstance(written, list) else []
    want = request.get("want")
    mode = str(want.get("gaali") or "off") if isinstance(want, Mapping) and _wanted_adult(request) else "off"
    kept: list[Any] = []
    for item in lines:
        caption = normalize_caption(item)
        ours = own_caption(caption, mode)[0] if caption is not None else None
        if ours is None or (ours.rating == "adult" and not _wanted_adult(request)):
            continue
        setup, text = ours.parts
        kept.append({**item, "setup": setup, "text": text, "rating": ours.rating})
    return kept


def _sheet_for(ctx: EditorContext, rows: Sequence[Row]) -> bytes:
    tiles = []
    for number, row in enumerate(rows, start=1):
        try:
            data = ctx.store.download(SOURCES_BUCKET, str(row["storage_path"]))
        except StoreError:
            data = None
        tiles.append(tile_for(number, data, str(row.get("mime") or "")))
    return sheet(tiles)


def trending_topics(ctx: EditorContext) -> list[dict[str, Any]]:
    """The active trends, best first: title and what happened, nothing else."""
    try:
        rows = ctx.store.active_trends(ctx.now() - timedelta(hours=TRENDING_HOURS))
    except StoreError as error:
        ctx.log(f"editor captions: no trends ({error})")
        return []
    rows = sorted(rows, key=lambda row: -float(row.get("score") or 0))
    topics: list[dict[str, Any]] = []
    for row in rows:
        title = str(row.get("title") or "").strip()
        if title and all(title.casefold() != t["title"].casefold() for t in topics):
            topics.append({"title": title[:80], "what": str(row.get("summary") or "")[:160]})
        if len(topics) >= TRENDING:
            break
    return topics


def run(ctx: EditorContext, limit: int = LIMIT) -> dict[str, Any]:
    rows = [row for row in ctx.store.editor_requests(limit)
            if isinstance((mailbox.entry(row.get("analysis")) or {}).get("request"), Mapping)]
    summary: dict[str, Any] = {"waiting": len(rows), "sheets": 0, "answered": 0, "no_lines": 0, "moved_on": 0,
                               "dry_run": ctx.dry_run}
    trending = trending_topics(ctx) if rows else []
    summary["trending"] = len(trending)
    for batch in batches(rows, PER_SHEET):
        requests = [dict(mailbox.entry(row["analysis"])["request"]) for row in batch]  # type: ignore[index]
        try:
            result = ctx.codex.ask(PURPOSE, captions_prompt(requests, trending), captions_schema(),
                                   images=[_sheet_for(ctx, batch)])
        except CodexError as error:
            summary["stopped"] = str(error)
            break
        summary["sheets"] += 1
        pictures = result.data.get("pictures") if isinstance(result.data, Mapping) else None
        by_number = {item.get("n"): item.get("captions") for item in pictures or [] if isinstance(item, Mapping)}
        for n, (row, request) in enumerate(zip(batch, requests, strict=True), start=1):
            answered = mailbox.answer(row["analysis"], lines_for(request, by_number.get(n)), model=ctx.model,
                                      now=ctx.now())
            if answered[mailbox.KEY]["state"] != mailbox.DONE:
                summary["no_lines"] += 1
            if ctx.dry_run:
                continue
            if ctx.store.answer_editor_request(str(row["id"]), answered):
                summary["answered"] += 1
            else:
                summary["moved_on"] += 1  # the worker stopped waiting first and used its own writer
    return summary
