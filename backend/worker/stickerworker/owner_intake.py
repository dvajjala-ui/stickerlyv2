"""Sticker packs the owner uploads in the admin (migration 20261224000004_owner_packs.sql, service role only).

The files are finished stickers: they are published byte for byte as uploaded, or refused with a reason. No caption,
cut-out, outline, "is it a sticker?" check or sticker judge, because those judge taste and the owner chose these. What
is never skipped: the takedown fingerprints, the exact-duplicate check, WhatsApp's file rules, and the same vision
reading and hard rules as any collected picture (policy.py), with a moving sticker always read as a filmstrip.

This runs before the pipeline stages, so uploads are read first. They may use settings.owner_packs.reads_per_day
readings a day; the rest of the day's vision budget is for collected pictures. Everything waits, untouched, while
settings.owner_packs.enabled is false.
"""
from __future__ import annotations

import hashlib
import io
from collections import Counter
from dataclasses import dataclass
from typing import Any

from PIL import Image

from . import vocab
from .ai.base import AIError, AIUnavailable, PackName, VisionInput
from .ai.groq import RequestTooLarge
from .analysis import Analysis, without_frame_numbers
from .imaging import ocr
from .imaging.decode import decode_image, vision_jpeg
from .imaging.encode import ANIMATED_LIMIT, STATIC_LIMIT
from .imaging.metrics import phash_hex
from .imaging.quality import ChatFacts, decode_frames, render_phash, score_image
from .imaging.validate import inspect_sticker
from .lexicon import without_gaali
from .naming import volume_title
from .pipeline.analyze import analysis_fields, filmstrip, sample_clip_frames
from .pipeline.context import Context
from .pipeline.create import STICKER_CACHE_SECONDS
from .pipeline.details import search_words
from .pipeline.packs import safe_name, upload_tray
from .pipeline.rank import feed_rank
from .pipeline.stickerfit import words_on_picture
from .policy import decide, involves_minor, private_child_photo, screen_source
from .store.base import SOURCES_BUCKET, STICKERS_BUCKET, Row, StoreError
from .store.supabase import SupabaseStore
from .textutil import printed_words

DEFAULT_READS = 20  # a day; about 34 to 52 pictures can be read in all (Groq's daily token limit, Dec 2026)
MAX_READS = 1000
PER_RUN = 10  # the stages of the same run still need the minute's vision tokens
MAX_ATTEMPTS = 4
RETRY_MINUTES = 60
MOVING_MIN_FRAMES = 2
# Findings of inspect_sticker that are our own taste for stickers we draw, not WhatsApp rules.
NOT_WHATSAPP = frozenset({"first_frame_incomplete", "empty_card"})


class Refused(ValueError):
    """This file is never published. The message is the reason code the admin shows in plain words."""


@dataclass(frozen=True)
class OwnerSettings:
    enabled: bool = False
    reads_per_day: int = DEFAULT_READS


@dataclass(frozen=True)
class Ready:
    """One file that passed every check that costs nothing."""
    row: Row
    data: bytes
    phash: str
    frames: int
    duration_ms: int
    ocr_text: str
    vision: VisionInput
    grid: int = 0  # how many numbered frames the model saw; 0 for a still


def parse_owner_settings(raw: Any) -> OwnerSettings:
    """settings.owner_packs. Anything but an explicit true is off; a number out of range is the default."""
    if not isinstance(raw, dict):
        return OwnerSettings()
    reads = raw.get("reads_per_day")
    valid = isinstance(reads, int) and not isinstance(reads, bool) and 0 <= reads <= MAX_READS
    return OwnerSettings(raw.get("enabled") is True, reads if valid else DEFAULT_READS)


# ------------------------------------------------------------------ one file
def webp_chunks(data: bytes) -> list[bytes]:
    """The chunk names of a WebP. Refused when it is not one whole file (cut short, or with something added)."""
    if data[:4] != b"RIFF" or data[8:12] != b"WEBP" or int.from_bytes(data[4:8], "little") != len(data) - 8:
        raise Refused("not_a_sticker_file")
    names, at = [], 12
    while at + 8 <= len(data):
        size = int.from_bytes(data[at + 4:at + 8], "little")
        names.append(data[at:at + 4])
        at += 8 + size + (size & 1)
    if at != len(data):
        raise Refused("not_a_sticker_file")
    return names


def check_file(row: Row, data: bytes) -> tuple[int, int]:
    """WhatsApp's file rules and nothing hidden in the file. Returns (frames, duration in ms)."""
    if hashlib.sha256(data).hexdigest() != row["sha256"] or len(data) != row["bytes"]:
        raise Refused("damaged")
    if {b"EXIF", b"XMP "} & set(webp_chunks(data)):
        raise Refused("hidden_details")  # maker names, places or camera details; the admin removes them before sending
    try:
        with Image.open(io.BytesIO(data), formats=["WEBP"]) as image:
            if image.size != (512, 512):  # read from the header, before a huge canvas is decoded
                raise Refused("invalid_file:not_512x512")
        check = inspect_sticker(data)
    except (OSError, ValueError, EOFError, Image.DecompressionBombError) as error:
        if isinstance(error, Refused):
            raise
        raise Refused("not_a_sticker_file") from None
    problems = [p for p in check.problems if p not in NOT_WHATSAPP]
    if check.kind != row["kind"]:
        problems.append("wrong_kind")
    if len(data) > (ANIMATED_LIMIT if check.kind == "animated" else STATIC_LIMIT):
        problems.append("too_large")
    if problems:
        raise Refused("invalid_file:" + problems[0])
    return check.frames, check.duration_ms


def prepare(ctx: Context, row: Row, data: bytes) -> Ready:
    frames, duration = check_file(row, data)
    first = decode_image(data).image
    phash = phash_hex(first)
    if ctx.takedowns.match(sha256=row["sha256"], phash=phash, url=row.get("source_url")):
        raise Refused("taken_down")
    if ctx.store.sticker_sha_exists(row["sha256"]) or ctx.store.existing_sha256([row["sha256"]]):
        raise Refused("duplicate")
    # A moving sticker is always judged on several frames, whatever settings.recipes.clip says about collected clips:
    # one frame would let the rest of the animation through unseen.
    sampled = sample_clip_frames(data, "image/webp") if frames >= MOVING_MIN_FRAMES else []
    seen = filmstrip(sampled) if sampled else first
    text = ocr.read_text(first) or ""
    return Ready(row, data, phash, frames, duration, text, VisionInput(row["id"], vision_jpeg(seen), (), 0.0, text),
                 grid=len(sampled))


def refusal(analysis: Analysis, row: Row, ctx: Context) -> str:
    """Why this sticker may not be published in the lane and category the owner chose, or "" when it may."""
    policy = ctx.settings.publish
    lane = row["rating"]
    source = screen_source(analysis, ctx.protected, policy)
    if not source.allowed:
        return "policy:" + ",".join(source.reasons)
    child = involves_minor(analysis)
    if child and (lane == "adult" or row["category"] in vocab.MINOR_BLOCKED_CATEGORIES):
        return "policy:minor_unsafe"
    if private_child_photo(analysis):
        return "policy:private_child_photo"
    decision = decide(analysis, None, protected=ctx.protected, policy=policy, adult_floor=lane == "adult")
    if decision.rejected:
        return "policy:" + ",".join(decision.reasons)
    if decision.rating != lane:  # 18+ words or art in a general pack: a pack never mixes the two
        return "policy:adult_in_general"
    return ""


def source_facts(ctx: Context, ready: Ready, analysis: Analysis) -> Row:
    """The source_images columns finish_owner_item stores: the reading, as analyze stores it for any picture."""
    fields = analysis_fields(ctx, analysis, ready.frames if ready.frames >= MOVING_MIN_FRAMES else None)
    keep = ("analysis", "kind", "has_text", "language", "category", "mood", "tags", "emojis", "description", "nsfw",
            "minors", "real_person", "public_figure", "sticker_score")
    return {**{key: fields[key] for key in keep}, "phash": ready.phash, "frames": ready.frames,
            "duration_ms": ready.duration_ms, "ocr_text": ready.ocr_text or None}


def sticker_fields(ready: Ready, analysis: Analysis, path: str) -> Row:
    """The stickers columns the reading fills in. Kind, lane, category, credit and AI label come from the pack row."""
    # Gaali on the picture stays on the picture (18+ lane only); the public caption and search words leave it out.
    # refusal() judged the full text before this.
    text = without_gaali(printed_words(analysis.text[:200])).strip() if analysis.has_text else ""
    fields: Row = {
        "file_path": path, "caption": text or None, "language": analysis.language if text else None,
        "tags": search_words([*analysis.tags, *analysis.mood], analysis.public_figure, limit=20),
        "emojis": list(analysis.emojis[:3]),
        "description": analysis.description or None, "topic": analysis.topic or None,
        "quality": max(0, min(10, int(analysis.sticker_score))), "rank": feed_rank(analysis, None),
    }
    try:  # recorded like every sticker's score; it never decides anything here
        image, durations = decode_frames(ready.data)
        report = score_image(image, durations=durations, phash=render_phash(image),
                             facts=ChatFacts(words_on_picture(analysis)))
    except (OSError, ValueError, ArithmeticError):
        return fields
    return {**fields, "quality_score": report.score, "quality_reasons": list(report.reasons),
            "quality_signals": dict(report.signals), "render_phash": report.render_phash}


# ------------------------------------------------------------------ the queue
class Queue:
    """The migration's service functions."""

    def __init__(self, store: SupabaseStore) -> None:
        self.store = store

    def _rpc(self, name: str, **params: Any) -> Any:
        response = self.store._call("POST", f"/rest/v1/rpc/{name}", json_body=params)
        return response.json() if response.content else None

    def reads_since(self, since: str) -> int:
        return self.store._count("owner_pack_items", {"read_at": f"gte.{since}"})

    def claim(self, limit: int) -> list[Row]:
        return self._rpc("claim_owner_items", p_limit=limit) or []

    def release(self, item: str, minutes: int = 0) -> None:
        self._rpc("release_owner_item", p_item=item, p_minutes=minutes)

    def finish(self, item: str, reason: str, source: Row | None = None, sticker: Row | None = None) -> str:
        return str(self._rpc("finish_owner_item", p_item=item, p_reason=reason or None, p_source=source,
                             p_sticker=sticker))

    def ready_packs(self) -> list[Row]:
        return self._rpc("ready_owner_packs") or []

    def finish_pack(self, pack: str, note: str | None = None) -> str | None:
        return self._rpc("finish_owner_pack", p_pack=pack, p_note=note)


def decide_one(ctx: Context, queue: Queue, ready: Ready, analysis: Analysis) -> str:
    analysis = without_frame_numbers(analysis, ready.grid)
    source = source_facts(ctx, ready, analysis)
    reason = refusal(analysis, ready.row, ctx)
    if reason:
        return queue.finish(ready.row["id"], reason, source)
    # The item id names the public file, so a retry after a failed call writes the same file again, never a second one.
    path = f"{ready.row['id']}.webp"
    ctx.store.upload(STICKERS_BUCKET, path, ready.data, "image/webp", cache_seconds=STICKER_CACHE_SECONDS)
    return queue.finish(ready.row["id"], "", source, sticker_fields(ready, analysis, path))


def read_items(ctx: Context, queue: Queue, limit: int) -> dict[str, Any]:
    """Read up to `limit` waiting files. Free checks come first, so a bad file never costs a reading."""
    counts: Counter[str] = Counter()
    stopped = ""
    ready: list[Ready] = []
    for row in queue.claim(limit):
        try:
            if int(row["attempts"]) > MAX_ATTEMPTS:
                raise Refused("not_read")
            ready.append(prepare(ctx, row, ctx.store.download(SOURCES_BUCKET, f"owner/{row['id']}.webp")))
        except Refused as error:
            counts[queue.finish(row["id"], str(error))] += 1
        except Exception as error:  # noqa: BLE001 - one file never stops the others; it is tried again later
            ctx.log(f"owner-intake: {row['id']} waits ({type(error).__name__})")
            queue.release(row["id"], RETRY_MINUTES)
            counts["errors"] += 1
    size = max(1, ctx.ai.images_per_request()) if ctx.ai is not None else 1
    while ready and ctx.ai is not None:
        batch = ready[:size]
        try:
            answers = ctx.ai.analyze([item.vision for item in batch], ctx.settings.categories, ctx.protected)
        except RequestTooLarge:
            if size > 1:
                size -= 1
                continue
            answers = []
        except AIUnavailable as error:
            stopped = str(error)
            break
        except AIError as error:
            if len(batch) > 1 and str(error).startswith("analysis_invalid:expected"):
                size = 1  # one answer for two pictures: the same pair fails every time, so ask one by one
                continue
            ctx.log(f"owner-intake: no reading ({error})")
            answers = []
        ready = ready[len(batch):]
        for index, item in enumerate(batch):
            try:
                if index >= len(answers):
                    raise AIError("no reading")
                counts[decide_one(ctx, queue, item, answers[index])] += 1
            except (AIError, StoreError) as error:
                ctx.log(f"owner-intake: {item.row['id']} waits ({error})")
                queue.release(item.row["id"], RETRY_MINUTES)
                counts["errors"] += 1
    for item in ready:  # the budget ran out: first in line for the next run
        queue.release(item.row["id"])
        counts["released"] += 1
    return {**counts, **({"stopped": stopped} if stopped else {})}


def finish_packs(ctx: Context, queue: Queue) -> Counter[str]:
    """Make packs public once their files are all decided. A title that breaks a rule waits for a new one."""
    counts: Counter[str] = Counter()
    for pack in queue.ready_packs():
        title = volume_title(pack["title"], int(pack["volume"]))
        if not safe_name(PackName(title, ""), pack["rating"], ctx.protected):
            queue.finish_pack(pack["id"], "title_blocked")
            counts["packs_waiting_for_a_title"] += 1
            continue
        public = queue.finish_pack(pack["id"])
        counts["packs_public" if public else "packs_too_small"] += 1
        if public:
            _tray(ctx, public)
    return counts


def _tray(ctx: Context, pack_id: str) -> None:
    items = ctx.store.pack_items([pack_id])
    cover = ctx.store.stickers_by_id([items[0]["sticker_id"]]) if items else []
    if cover:
        upload_tray(ctx, pack_id, cover[0])


def ingest_owner_packs(ctx: Context, raw_settings: Any, limit: int = PER_RUN) -> dict[str, Any]:
    settings = parse_owner_settings(raw_settings)
    if not settings.enabled:
        return {"skipped": "owner_packs_off"}
    if not isinstance(ctx.store, SupabaseStore):
        return {"skipped": "live_store_only"}
    if ctx.ai is None:
        return {"skipped": "no_ai_provider"}
    queue = Queue(ctx.store)
    try:
        left = settings.reads_per_day - queue.reads_since(ctx.day_start().isoformat())
    except StoreError as error:
        if "404" in str(error) or "PGRST205" in str(error):  # the migration is not applied yet
            return {"skipped": "owner_packs_not_migrated"}
        raise
    allowed = min(limit, left, ctx.ai.remaining("vision"))
    summary = read_items(ctx, queue, allowed) if allowed > 0 else {"stopped": "daily_reads_used"}
    return {**summary, **finish_packs(ctx, queue)}
