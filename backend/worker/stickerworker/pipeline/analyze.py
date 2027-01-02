"""Stage 2 (budgeted vision): screened -> analyzing -> analyzed, highest prescreen_score first.

Up to 3 images per request (fewer when the TPM limit cannot fit them). When the
budget or rate limits stop the run, unprocessed sources go back to `screened`
with their attempt counter restored.

A reading is the scarce thing (Groq's daily tokens), and a request's instructions cost as much as four pictures. So
what create would refuse whatever the model says is refused before the call (a takedown that came in since prescreen,
a clip that is too short, still, or shows a player's controls), and a picture that drops out makes room for the next
one instead of leaving its request half empty. A copy of a picture already read goes to the end of the queue,
and so does one whose earlier reading breaks a rule (copies.py).
"""
from __future__ import annotations

from collections import Counter
from typing import Any

from PIL import Image, ImageDraw

from ..ai.base import AIError, AIUnavailable, VisionInput
from ..ai.groq import RequestTooLarge
from ..ai.metadata import keep_second_opinion
from ..analysis import Analysis, without_frame_numbers
from ..imaging import checkerboard, clip
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, flatten, sniff_mime, vision_jpeg
from ..imaging.text import LATIN_FONT, load_font
from ..store.base import SOURCES_BUCKET, Row
from ..textutil import tokens
from ..timeutil import iso
from . import details
from .context import Context
from .copies import Copies, is_marked

LEASE_SECONDS = 900
MAX_ATTEMPTS = 3
PREFLIGHT_SCAN_FACTOR = 4  # bound storage reads and queue claims when many inputs cannot be read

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
    """False for a GIF or video in which prescreen saw nothing move: it is a still picture in a clip's file."""
    if (row.get("prescreen") or {}).get("motion") is False:
        return False
    return row.get("mime") in VIDEO_MIMES or int(row.get("frames") or 1) > 1


def sample_clip_frames(data: bytes, mime: str) -> list[Image.Image]:
    """Up to FILMSTRIP_FRAMES frames spread evenly across a clip, keeping the first and last."""
    return spread(clip.video_frames(data, mime) if mime in VIDEO_MIMES else clip.resample(clip.image_frames(data)))


def spread(frames: list[Image.Image]) -> list[Image.Image]:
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
        # The frames create will use, so the model judges what gets published; raises PlayerControls.
        usable = clip.clip_frames(data, mime)
        if len(usable) < 2:
            raise clip.ClipError("clip_too_short")
        if not clip.has_visible_motion(usable):
            raise clip.ClipError("clip_no_visible_motion")
        frames = spread(usable)
        image = filmstrip(frames) if len(frames) > 1 else frames[0]
        frames_analyzed = len(frames)
    else:
        image = clip.poster(data, mime) if mime in VIDEO_MIMES else decode_image(data).image
        if ctx.settings.screening.checkerboard and (row.get("prescreen") or {}).get("checkerboard"):
            image = checkerboard.without_checkerboard(image)[0] or image  # read as the sticker will show it
    return (VisionInput(row["id"], vision_jpeg(image), hints(row), float(row.get("prescreen_score") or 0.0),
                        str(row.get("ocr_text") or "")), frames_analyzed)


def analysis_fields(ctx: Context, analysis: Analysis, frames_analyzed: int | None = None, *,
                    sticker_frames: bool = False, before: Any = None) -> dict[str, Any]:
    """`sticker_frames`: the model saw the frames clip.clip_frames gives, also those past the first 3 s.
    `before`: the reading this one replaces; its metadata and its stricter safety answers are kept."""
    kept = keep_second_opinion(analysis.to_json(), before)
    named = details.protected_in_stored(kept.get("metadata"), ctx.protected)
    if named and named not in details.people(kept["public_figure"]):  # the metadata stage does not see it again
        kept["public_figure"] = ", ".join([named, *details.people(kept["public_figure"])])[:80]
    stored = {**kept, "provider": getattr(ctx.ai, "provider", "unknown"),
              "model": ctx.env.vision_model if getattr(ctx.ai, "provider", "") == "groq" else "fake"}
    if frames_analyzed:
        # Recorded for create, which notes on the sticker whether the whole clip (not just a poster) was checked.
        stored["frames_analyzed"] = frames_analyzed
        if sticker_frames:
            stored["sticker_frames"] = True
    return {"analysis": stored, "kind": analysis.kind, "has_text": analysis.has_text, "language": analysis.language,
            "category": analysis.category, "mood": list(analysis.mood), "tags": stored["tags"],
            "emojis": stored["emojis"], "description": analysis.description, "nsfw": stored["nsfw"],
            "minors": stored["minors_likely"], "real_person": stored["real_person"],
            "public_figure": stored["public_figure"] or None, "sticker_score": analysis.sticker_score,
            "analyzed_at": iso(ctx.now()), "status": "analyzed", "locked_until": None, "last_error": None,
            "attempts": 0}  # success: create gets a fresh attempt budget (P2)


def release(ctx: Context, row: Row) -> None:
    ctx.store.update_source(row["id"], {"status": "screened", "locked_until": None,
                                        "attempts": max(0, int(row.get("attempts", 1)) - 1)})


def _retry_or_fail(ctx: Context, row: Row, error: str) -> str:
    status = "screened" if row.get("attempts", 0) < MAX_ATTEMPTS else "failed"
    ctx.store.update_source(row["id"], {"status": status, "locked_until": None, "last_error": error[:300]})
    return status


def make_input(ctx: Context, row: Row, prepared: dict[str, VisionInput], sampled: dict[str, int | None],
              counts: Counter[str], retry_later: list[tuple[Row, str]] | None = None) -> bool:
    """Make this source's vision input. False when it needs no reading; its row then already says why."""
    def drop(status: str, why: str) -> bool:
        ctx.store.update_source(row["id"], {"status": status, "locked_until": None, "last_error": why})
        return False

    if not ctx.settings.recipes.clip and is_animated_source(row):
        # Clips are off: don't spend vision budget on GIFs/video. Park as rejected; the migration that
        # turns clips on (20261203000002 and the earlier 20261203000001) requeues these to 'screened'.
        # These rows have no analysis yet.
        counts["animated_paused"] += 1
        return drop("rejected", "animated_paused")
    takedown = ctx.takedowns.match(sha256=row.get("sha256"), phash=row.get("phash"), url=row.get("source_url"))
    if takedown:
        counts["taken_down"] += 1
        return drop("taken_down", takedown)
    try:
        prepared[row["id"]], sampled[row["id"]] = prepare(ctx, row)
    except clip.PlayerControls:
        counts["player_controls"] += 1
        return drop("rejected", "player_controls")
    except (DecodeError, clip.ClipError) as error:
        counts["failed"] += 1
        return drop("failed", f"prepare:{error}")
    except Exception as error:  # noqa: BLE001 - a download/store blip retries this row, never aborts the stage (P1)
        why = f"prepare:{type(error).__name__}:{error}"
        if retry_later is None:
            counts[_retry_or_fail(ctx, row, why)] += 1
        else:
            # Keep the lease until the refill is done, so this row cannot take its own vacated slot.
            retry_later.append((row, why))
        return False
    return True


def run(ctx: Context, limit: int) -> dict[str, Any]:
    if ctx.ai is None:
        return {"skipped": "no_ai_provider"}
    remaining = ctx.ai.remaining("vision")
    if remaining <= 0:
        return {"skipped": "vision_budget_exhausted"}
    # Recover any rows a previous run left in 'analyzing' past their lease (e.g. the process was killed mid-run).
    reclaimed = ctx.store.reclaim_stale("analyzing", "screened") or 0
    slots = min(limit, remaining)
    queue = ctx.store.claim_sources("screened", "analyzing", slots, LEASE_SECONDS, by_score=True)
    scan_remaining = slots * PREFLIGHT_SCAN_FACTOR - len(queue)
    counts: Counter[str] = Counter(claimed=len(queue))
    batch_size = max(1, ctx.ai.images_per_request())
    prepared: dict[str, VisionInput] = {}
    sampled: dict[str, int | None] = {}
    retry_later: list[tuple[Row, str]] = []
    copies = Copies(ctx) if queue else None
    stopped = ""
    while queue:
        ready: list[Row] = []
        dropped: set[str] = set()
        moved = 0
        for row in queue:
            if len(ready) == batch_size:
                break
            if copies and row["id"] not in prepared and not is_marked(row):
                note = copies.why_last(row, prepared)
                if note:
                    copies.put_last(row, note)
                    counts["copies_put_last" if "copy_of" in note else "refusals_put_last"] += 1
                    dropped.add(row["id"])
                    moved += 1
                    continue
            if row["id"] in prepared or make_input(ctx, row, prepared, sampled, counts, retry_later):
                ready.append(row)
            else:
                dropped.add(row["id"])
                moved += 1
        queue = [row for row in queue if row["id"] not in dropped]
        if moved and scan_remaining > 0 and not ctx.dry_run:
            claimed = ctx.store.claim_sources("screened", "analyzing", min(moved, scan_remaining),
                                              LEASE_SECONDS, by_score=True)
            scan_remaining -= len(claimed)
            more = [row for row in claimed if not is_marked(row)]
            for row in claimed:
                if is_marked(row):  # the end of the queue: these wait for a run that finds nothing else
                    release(ctx, row)
            counts["claimed"] += len(more)
            if more:
                counts["preflight_refilled"] += len(more)
            queue += more
            if more and len(ready) < batch_size:
                continue
        if not ready:
            break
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
            if len(ready) > 1 and str(error).startswith("analysis_invalid:expected"):
                batch_size = 1  # one answer for two pictures: the same pair fails every time, so ask one by one
                continue
            for row in ready:
                counts[_retry_or_fail(ctx, row, f"ai:{error}")] += 1
            queue = queue[len(ready):]
            continue
        for row, analysis in zip(ready, analyses, strict=True):
            analysis = without_frame_numbers(analysis, sampled.get(row["id"]))
            ctx.store.update_source(row["id"], analysis_fields(ctx, analysis, sampled.get(row["id"]),
                                                                    sticker_frames=True, before=row.get("analysis")))
            counts["analyzed"] += 1
        queue = queue[len(ready):]
    for row in queue:
        release(ctx, row)
    counts["released"] += len(queue)
    for row, error in retry_later:
        counts[_retry_or_fail(ctx, row, error)] += 1
    if reclaimed:
        counts["reclaimed"] = reclaimed
    return {**counts, **({"stopped": stopped} if stopped else {})}
