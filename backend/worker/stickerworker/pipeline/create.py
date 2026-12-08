"""Stage 3: analysed sources -> validated WhatsApp stickers -> `stickers` rows; source -> used.

Every output passes the WhatsApp validator, a takedown fingerprint check, the policy
decision and the quality gate (pipeline/gate.py). Source clips stay in private
storage as drafts until someone reviews the complete animation.
"""
from __future__ import annotations

import hashlib
import uuid
from collections import Counter
from collections.abc import Sequence
from dataclasses import dataclass
from datetime import timedelta
from typing import Any

from PIL import Image, ImageSequence

from .. import vocab
from ..ai.base import TrendBrief
from ..analysis import Analysis, Caption, InvalidAnalysis, analysis_from_row
from ..imaging import clip, compose, cutout, motion
from ..imaging.decode import DecodeError, decode_image, open_image, sniff_mime
from ..imaging.encode import ANIMATED_MAX, EncodeError, encode_animated, encode_static
from ..imaging.validate import InvalidSticker, require_valid
from ..policy import decide, screen_source
from ..store.base import CLIP_REVIEW_PREFIX, SOURCES_BUCKET, STICKERS_BUCKET, Row, StoreError
from ..textutil import unique
from . import taste
from .analyze import hints, is_animated_source
from .captions import CaptionHistory, CaptionSet, get_captions
from .context import Context
from .gate import QualityGate
from .recipes import Plan, plan_recipes
from .trends import matches_trend, trend_phrases

LEASE_SECONDS = 900
MAX_ATTEMPTS = 3
STICKER_CACHE_SECONDS = 31_536_000
CREATED = ("published", "draft", "held")
CAPTION_LOOKBACK = timedelta(days=2)
CAPTION_HISTORY_LIMIT = 250
# A source clip may auto-publish only when vision safety saw a filmstrip of at least this many frames
# (recorded by analyze as analysis.frames_analyzed). Fewer than this, or a poster-only analysis, keeps it in
# private review. Keep in step with analyze.FILMSTRIP_FRAMES.
MIN_CLIP_FRAMES_ANALYZED = 4


@dataclass
class Draft:
    recipe: str
    kind: str
    data: bytes
    caption: Caption | None = None
    ai_generated: bool = True
    judged: bool = True
    text: str = ""
    caption_box: tuple[int, int, int, int] | None = None  # where our caption was drawn (first frame)


def raw_prescreen(row: Row) -> float:
    """The image's own 0-10 prescreen quality, without any ranking bonus (text, signal, collector)."""
    prescreen = row.get("prescreen")
    stored = prescreen.get("raw_score") if isinstance(prescreen, dict) else None
    if isinstance(stored, (int, float)) and not isinstance(stored, bool):
        return max(0.0, min(10.0, float(stored)))
    # Rows screened before raw_score existed: take the ranking bonuses back out of the ranking score.
    bonus = (sum(float(prescreen.get(key) or 0.0) for key in ("text_bonus", "signal_bonus", "collector_bonus"))
             if isinstance(prescreen, dict) else 0.0)
    return max(0.0, min(10.0, float(row.get("prescreen_score") or 0.0) - bonus))


def quality_of(analysis: Analysis, row: Row) -> int:
    # Use the RAW prescreen quality, not the ranking bonuses: they only order the analyze queue
    # (prescreen.text_bonus / signal_bonus / collector_bonus), they must not lift a sticker over the publish threshold.
    value = 0.7 * analysis.sticker_score + 0.3 * raw_prescreen(row)
    return max(0, min(10, round(value)))


def credit(row: Row) -> dict[str, str] | None:
    data = {"site": row.get("site"), "url": row.get("page_url") or row.get("source_url"), "author": row.get("author"),
            "license": row.get("license")}
    cleaned = {k: str(v) for k, v in data.items() if v}
    return cleaned or None


def adult_topic(row: Row) -> bool:
    """The source came from an 18+ collection topic or an 18+ humour search (taste.adult_query: dark humour, double
    meaning, adult comedy): its stickers stay out of the general lane (policy.decide adult_floor)."""
    hint = str(row.get("topic_hint") or "").strip().lower()
    return hint in vocab.ADULT_TOPIC_HINTS or taste.adult_query(hint)


def source_key(row: Row) -> str:
    """A stable key for per-source choices (the 18+ caption share): the content hash, else the row id."""
    return str(row.get("sha256") or row.get("id") or "")


def trend_briefs(ctx: Context) -> list[TrendBrief]:
    rows = ctx.store.active_trends(ctx.now() - timedelta(hours=48))
    rows.sort(key=lambda r: (r.get("source") != "owner", -(r.get("score") or 0)))
    return [TrendBrief(r["id"], r["title"], tuple(r.get("keywords") or ())) for r in rows[:8]]


def source_trends(analysis: Analysis, trends: Sequence[TrendBrief]) -> list[TrendBrief]:
    evidence = {"caption": analysis.text, "description": analysis.description, "tags": analysis.tags}
    return [t for t in trends if matches_trend(evidence, t.id, trend_phrases(t.title, t.keywords))]


def _motion(base: Draft, composed: compose.Composed, seed: str) -> Draft:
    effect = motion.choose_effect(seed, composed.layout is not None and composed.plain is not None)
    if effect == "typewriter" and composed.layout and composed.plain and composed.caption_top is not None:
        frames, durations = motion.typewriter(composed.image, composed.plain, composed.layout, composed.caption_top)
    else:
        frames, durations = motion.SIMPLE_EFFECTS.get(effect, motion.pop)(composed.image)
    # Every effect starts on the complete static sticker, so the caption box is the static one.
    return Draft("motion", "animated", encode_animated(frames, durations), base.caption, base.ai_generated,
                 base.judged, base.text, composed.caption_box)


def _clip_variant(frames: list[Image.Image], caption: Caption | None) -> tuple[bytes, Caption | None, Any]:
    """One animated WebP of the clip with this caption (or none when it cannot fit). Returns bytes, the caption that
    was actually drawn and its box."""
    made = compose.clip_composed(frames, caption.text if caption else None)
    if made is None:  # caption could not fit: keep the clip without it
        caption = None
        made = compose.clip_composed(frames, None) or compose.ComposedClip([])
    if len(made.frames) < 2:
        raise clip.ClipError("clip_too_short")
    durations = [1000 // clip.FPS] * len(made.frames)
    try:  # aim for < 500 KB; a dense real clip may fall back to the 1 MB ceiling the app now accepts
        animated = encode_animated(made.frames, durations)
    except EncodeError:
        animated = encode_animated(made.frames, durations, limit=ANIMATED_MAX)
    with open_image(animated) as output:
        if not clip.has_visible_motion(ImageSequence.Iterator(output)):
            raise clip.ClipError("clip_motion_lost_in_render")
    return animated, caption, made.caption_box


def _clip(ctx: Context, analysis: Analysis, data: bytes, mime: str, trends: Sequence[TrendBrief],
          avoid: Sequence[str], *, adult_floor: bool, source_key: str = "") -> list[Draft]:
    """One animated sticker per chosen caption (a general and, when the 18+ lane asks for one, an adult one), or
    a single uncaptioned clip."""
    frames = clip.clip_frames(data, mime)
    if len(frames) < 2:
        raise clip.ClipError("clip_too_short")
    if not clip.has_visible_motion(frames):
        raise clip.ClipError("clip_no_visible_motion")
    found = (CaptionSet((), True, "none") if analysis.has_text
             else get_captions(ctx, analysis, trends, avoid, adult_floor=adult_floor, source_key=source_key))
    drafts: list[Draft] = []
    uncaptioned = False
    for wanted in found.captions or (None,):
        animated, caption, box = _clip_variant(frames, wanted)
        if caption is None:
            if uncaptioned:  # a second caption that does not fit would only repeat the plain clip
                continue
            uncaptioned = True
        drafts.append(Draft("caption" if caption else "direct", "animated", animated, caption,
                            ai_generated=caption is not None, judged=found.judged,
                            text="" if caption else analysis.text, caption_box=box))
    return drafts


def _statics(ctx: Context, row: Row, analysis: Analysis, plan: Plan, image: Image.Image,
             trends: Sequence[TrendBrief], avoid: Sequence[str]) -> list[tuple[Draft, compose.Composed]]:
    base = plan.recipes[0]
    if base == "direct":
        composed = compose.direct(image, analysis.crop, analysis.has_text)
        return [(Draft("direct", "static", encode_static(composed.image), ai_generated=False, text=analysis.text),
                 composed)]
    found = get_captions(ctx, analysis, trends, avoid, adult_floor=adult_topic(row), source_key=source_key(row))
    subject = None
    if base == "cutout":
        try:
            subject = cutout.cut_subject(image, ctx.env.rembg_model)
        except cutout.CutoutUnavailable as error:
            ctx.log(f"create: cutout skipped for {row['id']} ({error})")
    out: list[tuple[Draft, compose.Composed]] = []
    for caption in found.captions:
        made = compose.cutout(subject, caption.text) if subject is not None else \
            compose.captioned(image, analysis.crop, caption.text)
        if made is not None:
            recipe = "cutout" if subject is not None else "caption"
            out.append((Draft(recipe, "static", encode_static(made.image), caption, True, found.judged,
                              caption_box=made.caption_box), made))
    if not out and is_template(row) and not analysis.has_text:
        ctx.log(f"create: template {row['id']} got no usable caption; not published bare")
        return []
    if not out:  # no usable caption: the reaction still works without text
        made = (compose.cutout(subject, None) if subject is not None else None) or \
            compose.direct(image, analysis.crop, analysis.has_text)
        recipe = "cutout" if subject is not None else "direct"
        out.append((Draft(recipe, "static", encode_static(made.image), ai_generated=subject is not None), made))
    return out


def is_template(row: Row) -> bool:
    """A blank meme template (Imgflip's template list): a setup that needs a caption to be a joke."""
    return str(row.get("site") or "").lower() == "imgflip"


def render(ctx: Context, row: Row, analysis: Analysis, plan: Plan, data: bytes,
           trends: Sequence[TrendBrief], avoid: Sequence[str] = ()) -> list[Draft]:
    mime = sniff_mime(data) or row.get("mime", "")
    if "clip" in plan.recipes:
        return _clip(ctx, analysis, data, mime, trends, avoid, adult_floor=adult_topic(row), source_key=source_key(row))
    statics = _statics(ctx, row, analysis, plan, decode_image(data).image, trends, avoid)
    drafts = [draft for draft, _ in statics]
    if "motion" in plan.recipes:
        drafts.append(_motion(*statics[0], seed=row["id"]))
    return drafts


def clip_fully_analyzed(row: Row) -> bool:
    """True when vision safety judged a filmstrip of the clip (analyze.frames_analyzed), not just the poster frame."""
    stored = row.get("analysis")
    frames = stored.get("frames_analyzed") if isinstance(stored, dict) else None
    return isinstance(frames, int) and not isinstance(frames, bool) and frames >= MIN_CLIP_FRAMES_ANALYZED


def publish_draft(ctx: Context, row: Row, analysis: Analysis, draft: Draft, trends: Sequence[TrendBrief],
                  gate: QualityGate, history: CaptionHistory | None = None) -> str:
    """Validate, decide, score, upload and insert one sticker. Returns its status or 'rejected:<why>'."""
    try:
        require_valid(draft.data, draft.kind)
    except InvalidSticker as error:
        return f"rejected:invalid_output:{error}"
    sha = hashlib.sha256(draft.data).hexdigest()
    if ctx.takedowns.match(sha256=sha):
        return "rejected:takedown"
    if ctx.store.sticker_sha_exists(sha):  # P9: identical bytes already stored -> skip the upload so no file is orphaned
        return "rejected:duplicate"
    quality = quality_of(analysis, row)
    decision = decide(analysis, draft.caption, protected=ctx.protected, policy=ctx.settings.publish,
                      quality=quality, site=str(row.get("site") or ""), judged=draft.judged, adult_floor=adult_topic(row))
    if decision.rejected:
        return "rejected:" + ",".join(decision.reasons)
    caption_text = draft.caption.text if draft.caption else (draft.text[:200] or None)
    report = gate.check(draft.data, kind=draft.kind, source_id=row["id"], caption_box=draft.caption_box,
                        caption=caption_text or "", hints=hints(row), wants_publish=decision.status == "published")
    status = gate.status(decision.status, report)
    review = [*decision.reasons, *([gate.note(report)] if status == "held" else [])]
    signals = report.signals
    source_clip = draft.kind == "animated" and draft.recipe != "motion"
    if draft.kind == "animated":
        signals = {**signals, "motion_origin": "source_clip" if source_clip else "still_effect"}
    sticker_id = str(uuid.uuid4())
    path = f"{sticker_id}.webp"
    bucket, cache_seconds = STICKERS_BUCKET, STICKER_CACHE_SECONDS
    if source_clip and not (ctx.settings.recipes.clip_review == "auto" and clip_fully_analyzed(row)):
        # clip_review == "always", or an analysis that only saw the poster frame (old rows, thin clips): the
        # whole animation still needs a human look, so keep it a private draft in the sources bucket.
        status = "draft"
        review.append("clip_review_required")
        path = CLIP_REVIEW_PREFIX + path
        bucket, cache_seconds = SOURCES_BUCKET, 0
    trend_id = next((t.id for t in trends if draft.caption and draft.caption.trend
                     and t.title.casefold() == draft.caption.trend.casefold()), None)
    language = draft.caption.language if draft.caption else (analysis.language if analysis.has_text else None)
    ctx.store.upload(bucket, path, draft.data, "image/webp", cache_seconds=cache_seconds)
    ctx.store.insert_sticker({
        "id": sticker_id, "source_id": row["id"], "recipe": draft.recipe, "kind": draft.kind,
        "rating": decision.rating, "category": analysis.category, "caption": caption_text, "language": language,
        "tags": list(unique([*analysis.tags, *analysis.mood], 20)),
        "emojis": list((draft.caption.emojis if draft.caption and draft.caption.emojis else analysis.emojis)[:3]),
        "description": analysis.description or None, "topic": analysis.topic or None,
        "file_path": path, "sha256": sha, "phash": row.get("phash"),
        "bytes": len(draft.data), "ai_generated": draft.ai_generated, "credit": credit(row), "quality": quality,
        "trend_id": trend_id, "status": status, "review_note": ",".join(review) or None,
        "quality_score": report.score, "quality_reasons": list(report.reasons), "quality_signals": signals,
        "render_phash": report.render_phash,
    })
    gate.remember(sticker_id, report, row["id"], status)
    if (history is not None and draft.caption is not None and draft.recipe in ("caption", "cutout")
            and status in ("published", "draft") and decision.rating == "general"):
        history.remember(analysis.category, row["id"], draft.caption.text)
    return status


def process(ctx: Context, row: Row, trends: list[TrendBrief], room: int,
            gate: QualityGate | None = None, history: CaptionHistory | None = None) -> tuple[dict[str, Any], Counter[str]]:
    """Returns the source update and per-sticker outcome counts."""
    gate = gate or QualityGate(ctx)
    done: dict[str, Any] = {"locked_until": None}
    try:
        analysis = analysis_from_row(row, ctx.settings.categories)
    except InvalidAnalysis as error:
        return {**done, "status": "failed", "last_error": f"analysis:{error}"}, Counter(failed=1)
    takedown = ctx.takedowns.match(sha256=row["sha256"], phash=row.get("phash"), url=row.get("source_url"))
    if takedown:
        return {**done, "status": "taken_down", "last_error": takedown}, Counter(taken_down=1)
    if ctx.store.has_stickers(row["id"]):  # P9: a reprocessed source already has stickers; never duplicate its variants
        return {**done, "status": "used", "last_error": None, "attempts": 0}, Counter(already_created=1)
    verdict = screen_source(analysis, ctx.protected, ctx.settings.publish, ctx.settings.categories)
    if not verdict.allowed:
        return {**done, "status": "rejected", "last_error": "policy:" + ",".join(verdict.reasons)}, \
            Counter(rejected=1)
    plan = plan_recipes(analysis, animated_source=is_animated_source(row), cutout_available=cutout.available(),
                        motion_enabled=ctx.settings.recipes.motion, clip_enabled=ctx.settings.recipes.clip,
                        template=is_template(row))
    if not plan.recipes:
        return {**done, "status": "rejected", "last_error": plan.reason}, Counter(rejected=1)
    data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
    compatible_trends = source_trends(analysis, trends)
    avoid = history.avoid_for(analysis.category, row["id"]) if history is not None else ()
    drafts = render(ctx, row, analysis, plan, data, compatible_trends, avoid)
    outcomes: Counter[str] = Counter()
    for draft in drafts[:room]:
        result = publish_draft(ctx, row, analysis, draft, compatible_trends, gate, history)
        outcomes[result.split(":", 1)[0]] += 1
        if result.startswith("rejected:"):
            outcomes[f"why:{result.split(':', 2)[1]}"] += 1
    created = sum(outcomes[status] for status in CREATED)
    if created:
        return {**done, "status": "used", "last_error": None, "attempts": 0}, outcomes
    reasons = sorted(k.removeprefix("why:") for k in outcomes if k.startswith("why:"))
    return {**done, "status": "rejected", "last_error": "no_sticker:" + ",".join(reasons or ["none"])}, outcomes


def run(ctx: Context, limit: int) -> dict[str, Any]:
    room = ctx.settings.budgets.max_new_stickers_per_day - ctx.store.count_stickers_since(ctx.day_start())
    if room <= 0:
        return {"skipped": "daily_sticker_cap"}
    # Recover rows a crashed create run left leased in 'analyzed' (create claims analyzed->analyzed). Without this
    # they stay unclaimable until the lease expires and attempts climb across crashes until the row is stuck (P2).
    reclaimed = ctx.store.reclaim_stale("analyzed", "analyzed") or 0
    rows = ctx.store.claim_sources("analyzed", "analyzed", limit, LEASE_SECONDS)
    totals: Counter[str] = Counter(claimed=len(rows))
    if reclaimed:
        totals["reclaimed"] = reclaimed
    if not rows:
        return dict(totals)
    try:
        trends = trend_briefs(ctx)
        gate = QualityGate(ctx)
    except Exception:  # noqa: BLE001 - a trends/fingerprint read failure must not strand the rows we just leased (P2)
        for row in rows:
            ctx.store.update_source(row["id"], {"locked_until": None,
                                                "attempts": max(0, int(row.get("attempts", 1)) - 1)})
        raise
    try:
        recent = ctx.store.recent_captions(ctx.now() - CAPTION_LOOKBACK, CAPTION_HISTORY_LIMIT)
    except StoreError as error:
        ctx.log(f"create: using in-run caption history ({error})")
        recent = []
    history = CaptionHistory(recent)
    for row in rows:
        if room <= 0:
            ctx.store.update_source(row["id"], {"locked_until": None,
                                                "attempts": max(0, int(row.get("attempts", 1)) - 1)})
            totals["deferred"] += 1
            continue
        try:
            fields, outcomes = process(ctx, row, trends, room, gate, history)
        except (DecodeError, clip.ClipError, EncodeError) as error:
            fields, outcomes = {"locked_until": None, "status": "failed", "last_error": f"render:{error}"}, Counter()
        except Exception as error:  # noqa: BLE001 - keep the queue moving; retry later
            retry = row.get("attempts", 0) < MAX_ATTEMPTS
            fields = {"locked_until": None, "status": "analyzed" if retry else "failed",
                      "last_error": f"{type(error).__name__}:{error}"[:300]}
            outcomes = Counter(errors=1)
        ctx.store.update_source(row["id"], fields)
        room -= sum(outcomes[status] for status in CREATED)
        totals.update({k: v for k, v in outcomes.items() if not k.startswith("why:")})
        totals[f"source_{fields['status']}"] += 1
    return {**totals, **gate.summary()}
