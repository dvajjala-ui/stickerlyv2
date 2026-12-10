"""Embed stage (owner, 10 Dec 2026): give every published caption a vector, so near-duplicate captions can be found
and a "more like this" row is possible.

It reads published stickers that have a caption but no embedding yet, asks the embeddings model (Gemini's free tier by
default, the same key as metadata — no Cloudflare), and stores one vector per sticker (store.set_sticker_embedding).
Similarity is cosine, computed in Python at read time; nothing here changes a sticker or its status.

Off unless `settings.embeddings.enabled` and a GEMINI_API_KEY are set (ctx.embedder). `per_day` is a real daily cap
across runs so a free tier is not blown. A rate limit or timeout stops the run cleanly for the next one; a wrong key
or model turns the stage off for the run and says so.
"""
from __future__ import annotations

from collections import Counter
from typing import Any

from ..ai.embeddings import EmbeddingBroken, EmbeddingWaiting
from ..timeutil import ist_day_start
from .context import Context

PER_RUN = 200


def caption_text(sticker: dict[str, Any]) -> str:
    """The words to embed: the drawn caption, or the picture's read text if there is no caption."""
    return str(sticker.get("caption") or "").strip()


def run(ctx: Context, limit: int = PER_RUN) -> dict[str, Any]:
    if ctx.embedder is None:
        return {"skipped": "embeddings_off"}
    spent_today = ctx.store.embedding_calls_since(ist_day_start(ctx.now()))
    left_today = max(0, ctx.settings.embeddings.per_day - spent_today)
    if left_today == 0:
        return {"skipped": "daily_cap", "spent_today": spent_today}
    cap = min(limit, left_today)
    rows = ctx.store.stickers_missing_embedding(cap)
    summary: Counter[str] = Counter()
    summary["waiting"] = len(rows)
    for sticker in rows:
        text = caption_text(sticker)
        if not text:
            summary["no_caption"] += 1
            continue
        try:
            vector = ctx.embedder.embed(text)
        except EmbeddingBroken as error:
            ctx.log(f"embed: off for this run ({error})")
            summary["stopped"] = f"broken_{error}"
            break
        except EmbeddingWaiting as error:
            summary["stopped"] = f"waiting_{error}"
            break
        if ctx.dry_run:
            summary["would_embed"] += 1
            continue
        ctx.store.set_sticker_embedding(sticker["id"], ctx.embedder.model, vector)
        summary["embedded"] += 1
    return dict(summary)
