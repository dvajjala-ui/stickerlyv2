"""Stage 2 (budgeted vision): screened -> analyzing -> analyzed, highest prescreen_score first.

Up to 3 images per request (fewer when the TPM limit cannot fit them). When the
budget or rate limits stop the run, unprocessed sources go back to `screened`
with their attempt counter restored.
"""
from __future__ import annotations

from collections import Counter
from typing import Any

from PIL import Image, ImageDraw

from ..ai.base import AIError, AIUnavailable, VisionInput
from ..ai.groq import RequestTooLarge
from ..analysis import Analysis
from ..imaging import clip
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, flatten, sniff_mime, vision_jpeg
from ..imaging.text import LATIN_FONT, load_font
from ..store.base import SOURCES_BUCKET, Row
from ..textutil import tokens
from ..timeutil import iso
from .context import Context

LEASE_SECONDS = 900
MAX_ATTEMPTS = 3

# An animated source is judged on a filmstrip: a few frames sampled evenly in time, laid out as one labelled
# grid and sent in a single vision call. Safety reports the worst frame; `frames_analyzed` is stored so create
# can record on the sticker whether the whole clip was seen (not just a poster frame).
FILMSTRIP_FRAMES = 6
FILMSTRIP_COLUMNS = 2
FILMSTRIP_CELL = 512


def hints(row: Row) -> tuple[str, ...]:
    words = tokens(" ".join(str(row.get(k) or "") for k in ("topic_hint", "site")))
    return tuple(dict.fromkeys(words))[:12]


def is_animated_source(row: Row) -> bool:
    return row.get("mime") in VIDEO_MIMES or int(row.get("frames") or 1) > 1


def sample_clip_frames(data: bytes, mime: str) -> list[Image.Image]:
    """Up to FILMSTRIP_FRAMES frames spread evenly across a clip, keeping the first and last."""
    frames = clip.video_frames(data, mime) if mime in VIDEO_MIMES else clip.resample(clip.image_frames(data))
    if not frames:
        raise clip.ClipError("no_frames")
    if len(frames) <= FILMSTRIP_FRAMES:
        return frames
    step = (len(frames) - 1) / (FILMSTRIP_FRAMES - 1)
    return [frames[round(i * step)] for i in range(FILMSTRIP_FRAMES)]


def filmstrip(frames: list[Image.Image]) -> Image.Image:
    """Lay sampled frames out as one numbered grid so the model reads them in time order as a single clip."""
    columns = min(FILMSTRIP_COLUMNS, len(frames))
    grid_rows = -(-len(frames) // columns)
    canvas = Image.new("RGB", (columns * FILMSTRIP_CELL, grid_rows * FILMSTRIP_CELL), (255, 255, 255))
    draw = ImageDraw.Draw(canvas)
    font = load_font(str(LATIN_FONT), 40)
    for index, frame in enumerate(frames):
        thumb = flatten(frame)
        thumb.thumbnail((FILMSTRIP_CELL - 8, FILMSTRIP_CELL - 8), Image.Resampling.LANCZOS)
        left, top = (index % columns) * FILMSTRIP_CELL, (index // columns) * FILMSTRIP_CELL
        canvas.paste(thumb, (left + (FILMSTRIP_CELL - thumb.width) // 2, top + (FILMSTRIP_CELL - thumb.height) // 2))
        draw.text((left + 10, top + 4), str(index + 1), font=font, fill="white", stroke_width=4, stroke_fill="black")
    return canvas


def prepare(ctx: Context, row: Row) -> tuple[VisionInput, int | None]:
    """Build the vision input. For an animated source with clips on, send a filmstrip and report how many
    frames the model saw; otherwise a single still/poster frame (frames_analyzed stays None)."""
    data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
    mime = sniff_mime(data) or row.get("mime", "")
    frames_analyzed: int | None = None
    if ctx.settings.recipes.clip and is_animated_source(row):
        frames = sample_clip_frames(data, mime)
        image = filmstrip(frames) if len(frames) > 1 else frames[0]
        frames_analyzed = len(frames)
    else:
        image = clip.poster(data, mime) if mime in VIDEO_MIMES else decode_image(data).image
    return (VisionInput(row["id"], vision_jpeg(image), hints(row), float(row.get("prescreen_score") or 0.0),
                        str(row.get("ocr_text") or "")), frames_analyzed)


def analysis_fields(ctx: Context, analysis: Analysis, frames_analyzed: int | None = None) -> dict[str, Any]:
    stored = {**analysis.to_json(), "provider": getattr(ctx.ai, "provider", "unknown"),
              "model": ctx.env.vision_model if getattr(ctx.ai, "provider", "") == "groq" else "fake"}
    if frames_analyzed:
        # Recorded for create, which notes on the sticker whether the whole clip (not just a poster) was checked.
        stored["frames_analyzed"] = frames_analyzed
    return {"analysis": stored, "kind": analysis.kind, "has_text": analysis.has_text, "language": analysis.language,
            "category": analysis.category, "mood": list(analysis.mood), "tags": list(analysis.tags),
            "emojis": list(analysis.emojis), "description": analysis.description, "nsfw": analysis.nsfw,
            "minors": analysis.minors_likely, "real_person": analysis.real_person,
            "public_figure": analysis.public_figure or None, "sticker_score": analysis.sticker_score,
            "analyzed_at": iso(ctx.now()), "status": "analyzed", "locked_until": None, "last_error": None,
            "attempts": 0}  # success: create gets a fresh attempt budget (P2)


def _release(ctx: Context, row: Row) -> None:
    ctx.store.update_source(row["id"], {"status": "screened", "locked_until": None,
                                        "attempts": max(0, int(row.get("attempts", 1)) - 1)})


def _retry_or_fail(ctx: Context, row: Row, error: str) -> str:
    status = "screened" if row.get("attempts", 0) < MAX_ATTEMPTS else "failed"
    ctx.store.update_source(row["id"], {"status": status, "locked_until": None, "last_error": error[:300]})
    return status


def run(ctx: Context, limit: int) -> dict[str, Any]:
    if ctx.ai is None:
        return {"skipped": "no_ai_provider"}
    remaining = ctx.ai.remaining("vision")
    if remaining <= 0:
        return {"skipped": "vision_budget_exhausted"}
    # Recover any rows a previous run left in 'analyzing' past their lease (e.g. the process was killed mid-run).
    reclaimed = ctx.store.reclaim_stale("analyzing", "screened") or 0
    queue = ctx.store.claim_sources("screened", "analyzing", min(limit, remaining), LEASE_SECONDS, by_score=True)
    counts: Counter[str] = Counter(claimed=len(queue))
    batch_size = max(1, ctx.ai.images_per_request())
    prepared: dict[str, VisionInput] = {}
    sampled: dict[str, int | None] = {}
    broken: set[str] = set()
    stopped = ""
    while queue:
        batch = queue[:batch_size]
        ready: list[Row] = []
        for row in batch:
            if row["id"] in broken:
                continue
            if not ctx.settings.recipes.clip and is_animated_source(row):
                # Clips are off: don't spend vision budget on GIFs/video. Park as rejected; the migration that
                # turns clips on (20261203000002 and the earlier 20261203000001) requeues these to 'screened'.
                # These rows have no analysis yet.
                ctx.store.update_source(row["id"], {"status": "rejected", "locked_until": None,
                                                    "last_error": "animated_paused"})
                counts["animated_paused"] += 1
                continue
            if row["id"] not in prepared:
                try:
                    prepared[row["id"]], sampled[row["id"]] = prepare(ctx, row)
                except (DecodeError, clip.ClipError) as error:
                    broken.add(row["id"])
                    ctx.store.update_source(row["id"], {"status": "failed", "locked_until": None,
                                                        "last_error": f"prepare:{error}"})
                    counts["failed"] += 1
                    continue
                except Exception as error:  # noqa: BLE001 - a download/store blip retries this row, never aborts the stage (P1)
                    broken.add(row["id"])
                    counts[_retry_or_fail(ctx, row, f"prepare:{type(error).__name__}:{error}")] += 1
                    continue
            ready.append(row)
        if not ready:
            queue = queue[len(batch):]
            continue
        try:
            analyses = ctx.ai.analyze([prepared[r["id"]] for r in ready], ctx.settings.categories, ctx.protected)
        except RequestTooLarge:
            if batch_size > 1:
                batch_size -= 1
                continue
            counts[_retry_or_fail(ctx, ready[0], "request_too_large")] += 1
            queue = queue[1:]
            continue
        except AIUnavailable as error:
            stopped = str(error)
            break
        except AIError as error:
            for row in ready:
                counts[_retry_or_fail(ctx, row, f"ai:{error}")] += 1
            queue = queue[len(batch):]
            continue
        for row, analysis in zip(ready, analyses, strict=True):
            ctx.store.update_source(row["id"], analysis_fields(ctx, analysis, sampled.get(row["id"])))
            counts["analyzed"] += 1
        queue = queue[len(batch):]
    unprocessed = [row for row in queue if row["id"] not in broken]
    for row in unprocessed:
        _release(ctx, row)
    counts["released"] += len(unprocessed)
    if reclaimed:
        counts["reclaimed"] = reclaimed
    return {**counts, **({"stopped": stopped} if stopped else {})}
