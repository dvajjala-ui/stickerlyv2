"""Editor task `review`: the day's new stickers go to GPT on numbered sheets, and GPT says which it would send, how
good each is, and what is wrong (owner, 10 Dec 2026: "all the stickers generated ... given as a single pic ... sent to
gpt so it will analysis and tell").

Each verdict is stored on its sticker, `stickers.quality_signals.editor_review` (admin only, not in Discover), so a
sticker is reviewed once. The run's summary (`worker_runs`, stage "editor_review", shown in the admin's run list) has
the counts, the stickers GPT would not send, the ones it thinks sit in the wrong lane (18+ words in the general lane,
or someone who looks under 18 in the 18+ lane) and GPT's better captions. The review changes no sticker's status,
rating or rank: those stay the owner's call in the admin.
"""
from __future__ import annotations

from collections.abc import Mapping, Sequence
from datetime import timedelta
from typing import Any

from ..analysis import Caption
from ..policy import own_caption
from ..store.base import STICKERS_BUCKET, Row, StoreError
from ..textutil import clean_text
from ..timeutil import ist_day
from .codex import CodexError
from .context import EditorContext
from .prompts import SUBJECTS, review_prompt, review_schema
from .sheets import batches, sheet, tile_for

KEY = "editor_review"
PURPOSE = "editor_review"
LOOKBACK = timedelta(hours=30)  # a missed night is picked up by the next one
LIMIT = 160  # ten sheets
PER_SHEET = 16
WEAK = 4  # GPT's score at or below which a sticker is listed as weak
LISTED = 25  # stickers per list in the run summary


def _better(item: Mapping[str, Any], gaali: str) -> str:
    """GPT's better caption under the rules of any line we write (gaali masked or dropped), or ""."""
    text = clean_text(item.get("better_caption"), 60)
    ours, _ = own_caption(Caption(text), "off" if item.get("minor") is True else gaali)
    return ours.text if ours is not None else ""


def verdict(item: Any, *, model: str, day: str, gaali: str = "off") -> dict[str, Any] | None:
    if not isinstance(item, Mapping) or not isinstance(item.get("send"), bool):
        return None
    score = item.get("score")
    if isinstance(score, bool) or not isinstance(score, (int, float)):
        return None
    subject = item.get("subject") if item.get("subject") in SUBJECTS else "object_or_scene"
    return {"send": item["send"], "score": max(0, min(10, int(score))), "why": clean_text(item.get("why"), 120),
            "subject": subject, "minor": item.get("minor") is True, "wrong_lane": item.get("wrong_lane") is True,
            "better_caption": _better(item, gaali if subject != "real_person" else "off"), "model": model, "day": day}


def _sheet_for(ctx: EditorContext, rows: Sequence[Row]) -> bytes:
    tiles = []
    for number, row in enumerate(rows, start=1):
        try:
            data = ctx.store.download(STICKERS_BUCKET, str(row["file_path"]))
        except StoreError:
            data = None
        tiles.append(tile_for(number, data, "image/webp"))
    return sheet(tiles)


def run(ctx: EditorContext, limit: int = LIMIT) -> dict[str, Any]:
    now = ctx.now()
    day = ist_day(now).isoformat()
    rows = [row for row in ctx.store.stickers_for_review(now - LOOKBACK, 4 * limit)
            if KEY not in (row.get("quality_signals") or {})][:limit]
    reviewed: list[tuple[Row, dict[str, Any]]] = []
    summary: dict[str, Any] = {"waiting": len(rows), "sheets": 0, "dry_run": ctx.dry_run}
    for batch in batches(rows, PER_SHEET):
        details = [{"n": n, "lane": row.get("rating"), "words": row.get("caption") or ""}
                   for n, row in enumerate(batch, start=1)]
        try:
            result = ctx.codex.ask(PURPOSE, review_prompt(len(batch), details), review_schema(),
                                   images=[_sheet_for(ctx, batch)])
        except CodexError as error:
            summary["stopped"] = str(error)
            break
        summary["sheets"] += 1
        answers = result.data.get("stickers") if isinstance(result.data, Mapping) else None
        by_number = {item.get("n"): item for item in answers or [] if isinstance(item, Mapping)}
        for n, row in enumerate(batch, start=1):
            found = verdict(by_number.get(n), model=ctx.model, day=day,
                            gaali=ctx.settings.publish.gaali_captions if row.get("rating") == "adult" else "off")
            if found is None:
                continue
            reviewed.append((row, found))
            if not ctx.dry_run:
                signals = {**(row.get("quality_signals") or {}), KEY: found}
                ctx.store.set_quality_signals(str(row["id"]), signals)
    scores = [found["score"] for _, found in reviewed]

    def listed(rows: list[tuple[Row, dict[str, Any]]]) -> list[dict[str, Any]]:
        return [{"id": row["id"], "lane": row.get("rating"), "score": found["score"], "why": found["why"]}
                for row, found in rows[:LISTED]]

    summary.update({
        "reviewed": len(reviewed),
        "would_send": sum(1 for _, found in reviewed if found["send"]),
        "average_score": round(sum(scores) / len(scores), 1) if scores else None,
        "weak": listed([(r, f) for r, f in reviewed if not f["send"] or f["score"] <= WEAK]),
        "wrong_lane": listed([(r, f) for r, f in reviewed
                              if f["wrong_lane"] or (f["minor"] and r.get("rating") == "adult")]),
        "better_captions": [{"id": row["id"], "now": row.get("caption") or "", "gpt": found["better_caption"]}
                            for row, found in reviewed if found["better_caption"]][:LISTED],
    })
    return summary
