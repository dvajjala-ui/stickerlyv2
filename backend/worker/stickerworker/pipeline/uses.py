"""Trending: each published sticker's uses of the last 7 days (migration 20261209000003_discover_trending.sql).

Phones count saves, WhatsApp adds and shares of Discover stickers without saying who (`count_sticker_use`). This
stage asks the database to sum them into `stickers.uses_7d`, which Discover's `feed_score` turns into a popularity
bonus, and to delete counts older than 30 days. One database call; offline there are no phones and nothing to count.
"""
from __future__ import annotations

from typing import Any

from .context import Context


def run(ctx: Context) -> dict[str, Any]:
    return {"changed": ctx.store.refresh_sticker_uses()}
