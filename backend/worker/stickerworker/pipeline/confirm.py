"""Stage `confirm` (settings.metadata.confirm, off by default): pictures with a complete reading from outside
the worker need only a short second look before `create`, not the whole reading again.

25 Dec 2026: 1,172 waiting pictures were read by Claude, but `analyze` read each one again, and Groq's free allowance
covers about 46 a day (ai/groq.py RESET_MARGIN_S). Here the metadata client's model (Gemini) looks at the picture itself
and answers the safety questions of `analyze`, in the same words (prompts.CONFIRM_SYSTEM): who is shown, against the
protected people, included. That is what the outside readings never checked (`metadata.identity_checked` is false).

- The two answers are merged stricter-only: this stage can tighten a reading, never clear it.
- Anything in doubt keeps its full reading by `analyze`: another picture than the reading describes, an incomplete
  answer, or words with a flag the reading does not have. It is marked, so it is asked once.
- Never sent: a user's own upload, a photo with a real child (`analyze` reads those), and a picture whose stored reading
  already breaks a hard rule (`create` refuses it as it is).
"""
from __future__ import annotations

from collections import Counter
from collections.abc import Mapping
from typing import Any

from ..ai.metadata import Confirmed, MetadataBroken, MetadataWaiting, stricter_nsfw
from ..analysis import Analysis, InvalidAnalysis, analysis_from_row, without_frame_numbers
from ..lexicon import lexical_flags
from ..policy import screen_source
from ..store.base import Row
from ..timeutil import iso, ist_day_start
from ..vocab import VIOLENCE_LEVELS
from . import analyze, details
from .context import Context

PURPOSE = "confirm"
PER_RUN = 25
LOOK_AHEAD = 200  # the best waiting pictures searched for a stored reading
LEASE_SECONDS = 900
# What a reading must say itself: normalize_analysis fills a missing answer with a harmless one.
NEEDED = ("kind", "category", "description", "sticker_score", "best_recipe", "nsfw", "minors_likely", "real_person",
          "violence_or_gore", "hate_or_slur", "politics")


def stored_reading(ctx: Context, row: Row) -> Analysis | None:
    """The row's complete reading from outside the worker, when a short check may stand in for `analyze`."""
    stored = row.get("analysis")
    metadata = stored.get("metadata") if isinstance(stored, Mapping) else None
    if (not isinstance(metadata, Mapping) or not metadata.get("by") or metadata.get("confirm")
            or row.get("collector") == "creator" or any(stored.get(key) is None for key in NEEDED)):
        return None
    try:
        reading = analysis_from_row(row, ctx.settings.categories)
    except InvalidAnalysis:
        return None
    return None if reading.minors_likely and reading.real_person else reading


def merged(stored: Mapping[str, Any], second: Confirmed) -> dict[str, Any]:
    """The stored reading with the second model's safety answers, the stricter of the two each time."""
    out = dict(stored)
    out["nsfw"] = stricter_nsfw(str(stored.get("nsfw") or "none"), second.nsfw)
    for flag in ("minors_likely", "real_person", "hate_or_slur", "politics"):
        out[flag] = stored.get(flag) is True or getattr(second, flag)
    first = str(stored.get("violence_or_gore") or "none")
    out["violence_or_gore"] = max(first if first in VIOLENCE_LEVELS else "none", second.violence_or_gore,
                                  key=VIOLENCE_LEVELS.index)
    names = [*details.people(second.public_figure), *details.people(stored.get("public_figure"))]
    out["public_figure"] = ", ".join(dict.fromkeys(names))[:80]
    if not out.get("text") and second.text:
        out["text"], out["has_text"] = second.text, True
    return out


def doubt(reading: Analysis, second: Confirmed | None) -> str:
    """Why the picture needs its full reading after all, or ""."""
    if second is None:
        return "incomplete_answer"
    if not second.same:
        return "other_picture"
    return "other_words" if lexical_flags(second.text) - lexical_flags(reading.text) else ""


def run(ctx: Context, limit: int = PER_RUN) -> dict[str, Any]:
    if not ctx.settings.metadata.confirm:
        return {"skipped": "confirm_off"}
    client = ctx.metadata
    if client is None:
        return {"skipped": "metadata_off"}
    today = ctx.store.provider_calls_since(client.provider, ist_day_start(ctx.now()))
    spent = sum(1 for call in today if call.get("purpose") == PURPOSE and call.get("status") == 200)
    limit = min(limit, ctx.settings.metadata.confirm_per_day - spent)
    if limit <= 0:
        return {"skipped": "daily_cap", "spent_today": spent}
    counts: Counter[str] = Counter()
    stopped = ""
    for waiting in ctx.store.peek_sources("screened", LOOK_AHEAD, by_score=True):
        if counts["claimed"] >= limit or stopped:
            break
        reading = stored_reading(ctx, waiting)
        row = ctx.store.claim_row(waiting, "screened", "analyzing", LEASE_SECONDS) if reading else None
        if reading is None or row is None:
            continue
        counts["claimed"] += 1
        if not screen_source(reading, ctx.protected, ctx.settings.publish).allowed:
            _finish(ctx, row, row["analysis"], None, "")
            counts["unsafe_already"] += 1
            continue
        prepared: dict[str, Any] = {}
        sampled: dict[str, int | None] = {}
        if not analyze.make_input(ctx, row, prepared, sampled, counts):
            continue
        frames = sampled[row["id"]]
        try:
            second = client.confirm(prepared[row["id"]].jpeg, said=reading.description, protected=ctx.protected)
        except (MetadataWaiting, MetadataBroken) as error:
            analyze.release(ctx, row)
            counts["released"] += 1
            stopped = str(error)
            continue
        why = doubt(reading, second)
        if why:
            stored = dict(row["analysis"])
            stored["metadata"] = {**stored["metadata"], "confirm": why}
            ctx.store.update_source(row["id"], {"analysis": stored})
            analyze.release(ctx, row)
            counts["full_reading"] += 1
            continue
        _finish(ctx, row, merged(row["analysis"], second), frames, f"{client.provider}:{client.model}")
        counts["confirmed"] += 1
    return {**counts, **({"stopped": stopped} if stopped else {})}


def _finish(ctx: Context, row: Row, stored: dict[str, Any], frames: int | None, checked_by: str) -> None:
    """Hand the picture on as `analyze` does, with who read it and who checked it."""
    reading = without_frame_numbers(analysis_from_row({**row, "analysis": stored}, ctx.settings.categories), frames)
    fields = analyze.analysis_fields(ctx, reading, frames, sticker_frames=True, before=stored)
    kept = fields["analysis"]
    kept["provider"], kept["model"] = stored.get("provider") or "unknown", stored.get("model") or "unknown"
    if checked_by:
        kept["metadata"] = {**kept["metadata"], "confirm": checked_by, "confirmed_at": iso(ctx.now()),
                            "identity_checked": True}
    ctx.store.update_source(row["id"], fields)
