"""The caption mailbox between the worker (GitHub Actions) and the GPT editor (the owner's VPS).

It lives in `source_images.analysis["editor"]`, so no table or column is added. With settings.editor.captions = "gpt"
the worker's create stage, instead of calling its own caption writer for a picture, asks here and leaves the picture
leased (`locked_until`) for settings.editor.wait_minutes. The editor answers in batches and lifts the lease; the next
worker run reads the lines and treats them exactly like its own writer's (craft gate, hard rules, safety judge,
ranking). An unanswered request expires and the worker's own writer takes over, so stickers keep coming when the
ChatGPT login or the VPS is down.

States of the entry:
- "wanted": `request` is the writer's input, the same JSON the worker's own caption writer gets
  (ai/prompts.caption_messages), with `asked_at` and `until` (when the worker stops waiting);
- "done": `captions` holds GPT's lines in the writer's schema (ai/schemas.caption_schema items), with `model` and
  `answered_at`;
- "failed": the editor answered with no usable line for this picture; the worker's own writer takes over;
- "expired": the worker stopped waiting and used its own writer.
"""
from __future__ import annotations

import json
from collections.abc import Mapping, Sequence
from datetime import datetime, timedelta
from typing import Any

from ..ai.base import CaptionRequest
from ..ai.prompts import caption_messages
from ..analysis import Caption, normalize_caption
from ..timeutil import iso, parse_iso

KEY = "editor"
WANTED, DONE, FAILED, EXPIRED = "wanted", "done", "failed", "expired"
ORIGIN = "gpt"  # Caption.origin of a line the editor wrote
MAX_LINES = 8  # the worker reads at most this many lines of one answer, as it does from its own writer


def entry(analysis: Any) -> Mapping[str, Any] | None:
    found = analysis.get(KEY) if isinstance(analysis, Mapping) else None
    return found if isinstance(found, Mapping) else None


def state(row: Mapping[str, Any]) -> str | None:
    found = entry(row.get("analysis"))
    return str(found.get("state")) if found is not None else None


def request_payload(request: CaptionRequest) -> dict[str, Any]:
    """The writer's input for this picture, exactly as the worker's own caption writer gets it."""
    return json.loads(caption_messages(request)[1]["content"])


def ask(analysis: Mapping[str, Any], request: CaptionRequest, *, now: datetime, wait: timedelta) -> dict[str, Any]:
    """The analysis with a new request in its mailbox."""
    return {**analysis, KEY: {"state": WANTED, "asked_at": iso(now), "until": iso(now + wait),
                              "request": request_payload(request)}}


def waiting(row: Mapping[str, Any], now: datetime) -> bool:
    """A request is open and the worker still waits for it."""
    found = entry(row.get("analysis"))
    if found is None or found.get("state") != WANTED:
        return False
    until = parse_iso(str(found.get("until") or ""))
    return until is not None and until > now


def expire(analysis: Mapping[str, Any], now: datetime) -> dict[str, Any]:
    found = dict(entry(analysis) or {})
    found.update({"state": EXPIRED, "expired_at": iso(now)})
    return {**analysis, KEY: found}


def answer(analysis: Mapping[str, Any], captions: Sequence[Any], *, model: str, now: datetime) -> dict[str, Any]:
    """The analysis with GPT's lines for this picture (state "done"), or "failed" when none of them can be read."""
    lines = [dict(item) for item in captions if isinstance(item, Mapping) and normalize_caption(item) is not None]
    found = dict(entry(analysis) or {})
    found.update({"state": DONE if lines else FAILED, "captions": lines[:MAX_LINES], "model": model,
                  "answered_at": iso(now)})
    return {**analysis, KEY: found}


def lines(row: Mapping[str, Any]) -> list[Caption] | None:
    """GPT's lines for this picture when the editor answered ("done"), best first; None otherwise."""
    found = entry(row.get("analysis"))
    if found is None or found.get("state") != DONE or not isinstance(found.get("captions"), list):
        return None
    written = [normalize_caption(item, origin=ORIGIN) for item in found["captions"][:MAX_LINES]]
    return [caption for caption in written if caption is not None] or None
