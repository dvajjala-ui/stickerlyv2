"""Stage 1 (free, every `new` source): decode, quality metrics, pHash, duplicates, takedowns, OCR.

new -> screened | rejected | taken_down | failed (or back to new for a retry).

Owner decision 2026-12-09: prescreen orders work, it does not select. A source ends here only for a takedown
match, a duplicate of a picture we already have, or a technical problem: unreadable, too small (also a strip so
long that it would be under MIN_SIDE once fitted to the 512 px sticker square), blank, or a "clip" with no motion
at all. A dull or low-scoring picture is never rejected: its score only ranks it lower for the vision budget.

The duplicate, quality and motion rejects each have an off switch (settings.screening, owner 2026-12-20); the
master `scan` switch skips all three at once. Turning one off lets those pictures through to analysis instead. A
takedown match is never switched off here, and the content hard rules run later in policy.py regardless.

Ranking for the limited vision budget (never publish quality: create reads prescreen.raw_score):
- text bonus: words on the image (captioned reactions and memes beat plain scenery);
- signal bonus: the collector's pre-download score (popularity, relevance, licence risk, fit) plus how well this
  source's site and topic have turned into stickers over the last 30 days (pipeline/selection.py);
- collector bonus: settings.budgets.collector_bonus points for the collector (HandNavigate +2 by default, owner
  2026-12-08: its Pinterest finds convert best). It is added after the 0-10 clamp, so a HandNavigate source can rank
  above any other source of the same quality instead of tying at 10.
- motion bonus: MOTION_BONUS points for a clip that moves, also after the clamp (owner 2026-12-08: video stickers
  that work). Clips seldom carry words, so without it the text bonus kept them behind every captioned still.
A near-duplicate picture with clearly different words on it is the same template with a new joke, so it is kept
(prescreen.template_of) instead of rejected as a duplicate.
"""
from __future__ import annotations

import hashlib
from collections import Counter
from datetime import timedelta
from typing import Any

from ..imaging import clip, ocr
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, sniff_mime
from ..imaging.metrics import hamming, measure, phash_hex, prescreen_score
from ..store.base import SOURCES_BUCKET, Row, StoreError
from .context import Context
from .fingerprints import NEAR_DUPLICATE, nearest, valid_phash
from .selection import OutcomeStats, text_overlap, yield_bonus

LEASE_SECONDS = 600
FINGERPRINT_WINDOW = 5000
MIN_SIDE = 150
MAX_ASPECT = 3.5
MIN_CONTRAST = 6.0
MAX_ATTEMPTS = 3


TEXT_BONUS_MAX = 2.0
# On 10 Dec no moving sticker was public, and HandNavigate's 15 waiting GIFs sat at places 99 to 120 of 243 in the
# vision queue (60 a day): with no words on them they got no text bonus. 1.5 puts a moving HandNavigate clip of
# middling quality among the captioned HandNavigate stills (scores 10 to 12) instead of a day or more behind them.
MOTION_BONUS = 1.5
# A picture we drew ourselves (pipeline/art.py) is about today's trend and there are at most a few a day, so it is
# read before the collected ones.
ART_BONUS = 6.0
HARVEST_BONUS_MAX = 1.0
SIGNAL_BONUS_MIN = -1.0
SIGNAL_BONUS_MAX = 1.5
NEW_CAPTION_OVERLAP = 0.4   # OCR word overlap below this on a near-identical picture = a new caption
OUTCOME_WINDOW = timedelta(days=30)


def text_bonus(text: str | None) -> float:
    """Images with words on them (captioned reactions, memes) are far more sticker-worthy than plain scenery.
    Return a 0-2 bump to the prescreen score so they rank ahead for the limited vision budget. 0 when no real text."""
    if not text:
        return 0.0
    words = [w for w in text.split() if len(w) >= 2]
    if not words:
        return 0.0
    return round(min(TEXT_BONUS_MAX, 0.6 + 0.2 * len(words)), 2)


def signal_bonus(row: Row, stats: OutcomeStats | None) -> float:
    """-1..1.5 ranking points from the collector's own score and the site/topic's past yield."""
    prescreen = row.get("prescreen")
    harvest = prescreen.get("harvest") if isinstance(prescreen, dict) else None
    score = harvest.get("score") if isinstance(harvest, dict) else None
    bonus = HARVEST_BONUS_MAX * float(score) if isinstance(score, (int, float)) and 0 <= score <= 1 else 0.0
    if stats is not None:
        bonus += yield_bonus(stats, row.get("site"), row.get("topic_hint"))
    return round(max(SIGNAL_BONUS_MIN, min(SIGNAL_BONUS_MAX, bonus)), 2)


def near_matches(phash: str, known: list[tuple[str, str]], exclude: str) -> list[str]:
    """Labels of every known fingerprint within the near-duplicate distance, closest first (at most 5)."""
    found = sorted((hamming(phash, other), label) for label, other in known
                   if label != exclude and valid_phash(other) and hamming(phash, other) <= NEAR_DUPLICATE)
    return [label for _, label in found[:5]]


def new_caption(ctx: Context, matches: list[str], text: str | None) -> bool:
    """True when every near-identical picture is another source with clearly different words: the same template
    carrying a new joke. A rendered sticker, an unreadable caption or a matching caption keeps it a duplicate."""
    if not matches or not text or len(text.split()) < 2:
        return False
    for label in matches:
        kind, _, other_id = label.partition(":")
        if kind != "source":
            return False
        try:
            other_text = str(ctx.store.source(other_id).get("ocr_text") or "")
        except (StoreError, KeyError):
            return False
        if len(other_text.split()) < 2 or text_overlap(text, other_text) >= NEW_CAPTION_OVERLAP:
            return False
    return True


def quality_problem(metrics: dict[str, float]) -> str | None:
    """A technical reason the picture cannot become a sticker, or None. Never a taste judgement (2026-12-09): the
    old `low_quality` cut-off on the prescreen score is gone; that score only ranks the vision queue."""
    if metrics["short_side"] < MIN_SIDE:
        return "too_small"
    if metrics["aspect"] > MAX_ASPECT:
        return "extreme_aspect"  # fitted to the 512 px square its short side would be < MIN_SIDE
    if metrics["contrast"] < MIN_CONTRAST or metrics["coverage"] < 0.05:
        return "blank"
    return None


def screen(ctx: Context, row: Row, known: list[tuple[str, str]],
           stats: OutcomeStats | None = None) -> dict[str, Any]:
    # Collection filters (settings.screening). `scan` off, or a gate off, lets a picture through to analysis instead
    # of rejecting it. These only ever relax the non-safety rejects below; the takedown match and the content hard
    # rules (policy.screen_source) are never affected by them.
    cfg = ctx.settings.screening
    takedown = ctx.takedowns.match(sha256=row["sha256"], url=row.get("source_url"))
    if takedown:
        return {"status": "taken_down", "last_error": takedown}
    data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
    mime = sniff_mime(data) or row.get("mime", "")
    fields: dict[str, Any] = {}
    # Animated sources are judged on their MOTION, not a poster frame, before they ever reach the vision budget:
    # a clip with no change at all is rejected here (create's stricter preview-size check gates the rest).
    moving = False
    if mime in VIDEO_MIMES:
        image, moving = clip.source_motion(data, mime)
        animated = True
    else:
        decoded = decode_image(data)
        image = decoded.image
        fields.update(frames=decoded.frames, duration_ms=decoded.duration_ms)
        animated = decoded.frames > 1
        if animated:
            moving = clip.source_has_motion(data, mime)
    metrics = measure(image)
    score = prescreen_score(metrics)
    phash = phash_hex(image)
    collected = row.get("prescreen") if isinstance(row.get("prescreen"), dict) else {}
    carried = {key: collected[key] for key in ("harvest", "art") if isinstance(collected.get(key), dict)}
    if parent := carried.get("art", {}).get("from_source"):  # a restyle looks like the picture it was drawn from
        known = [entry for entry in known if entry[0] != f"source:{parent}"]
    fields.update(phash=phash, width=image.width, height=image.height, prescreen_score=score,
                  prescreen={**metrics, "sha256_ok": hashlib.sha256(data).hexdigest() == row["sha256"],
                             "mime": mime, "raw_score": score, **carried})
    takedown = ctx.takedowns.match(phash=phash)
    if takedown:
        return {**fields, "status": "taken_down", "last_error": takedown}
    if animated:
        fields["prescreen"]["motion"] = moving
        if not moving and cfg.scan and cfg.motion:  # a still exported as a GIF/video is not clip material
            return {**fields, "status": "rejected", "last_error": "no_visible_motion"}
    text: str | None = None
    text_read = False
    duplicate = nearest(phash, known, exclude=f"source:{row['id']}")
    if duplicate:
        text, text_read = ocr.read_text(image), True
        rejects = cfg.scan and cfg.duplicates
        if rejects and not new_caption(ctx, near_matches(phash, known, f"source:{row['id']}"), text):
            return {**fields, "status": "rejected", "last_error": f"duplicate_of:{duplicate[0]}:{duplicate[1]}"}
        fields["prescreen"]["template_of"] = duplicate[0]
    problem = quality_problem(metrics)
    if problem and cfg.scan and cfg.quality:
        return {**fields, "status": "rejected", "last_error": problem}
    if not text_read:
        text = ocr.read_text(image)
    if text is not None:
        fields["ocr_text"] = text
    bonus = text_bonus(text)
    signal = signal_bonus(row, stats)
    collector = ART_BONUS if "art" in carried else ctx.settings.budgets.bonus_for(row.get("collector"))
    motion = MOTION_BONUS if animated and moving else 0.0
    if bonus or signal or collector or motion:
        # Ranking only: it orders the vision queue, and create records publish quality from prescreen.raw_score.
        ranked = max(0.0, min(10.0, score + bonus + signal)) + collector + motion
        fields["prescreen_score"] = round(max(0.0, ranked), 2)
        if bonus:
            fields["prescreen"]["text_bonus"] = bonus
        if signal:
            fields["prescreen"]["signal_bonus"] = signal
        if collector:
            fields["prescreen"]["collector_bonus"] = collector
        if motion:
            fields["prescreen"]["motion_bonus"] = motion
    return {**fields, "status": "screened", "last_error": None}


def run(ctx: Context, limit: int) -> dict[str, Any]:
    rows = ctx.store.claim_sources("new", "new", limit, LEASE_SECONDS)
    known = list(ctx.store.fingerprints(FINGERPRINT_WINDOW)) if rows else []
    stats: OutcomeStats | None = None
    if rows:
        try:
            stats = OutcomeStats.from_rows(ctx.store.source_outcomes(ctx.now() - OUTCOME_WINDOW))
        except StoreError:
            stats = None  # ranking still works without history
    counts: Counter[str] = Counter()
    for row in rows:
        try:
            fields = screen(ctx, row, known, stats)
        except DecodeError as error:
            fields = {"status": "rejected", "last_error": str(error)}
        except clip.ClipError as error:
            fields = {"status": "failed", "last_error": str(error)}
        except Exception as error:  # noqa: BLE001 - one bad file must not stall the queue
            retry = row.get("attempts", 0) < MAX_ATTEMPTS
            kind = "store" if isinstance(error, StoreError) else type(error).__name__
            fields = {"status": "new" if retry else "failed", "last_error": f"{kind}:{error}"[:300]}
        update = {**fields, "locked_until": None}
        if fields["status"] == "screened":
            update["attempts"] = 0  # success: the next stage gets a fresh attempt budget, not a shared one (P2)
        ctx.store.update_source(row["id"], update)
        counts[fields["status"]] += 1
        if fields["status"] == "screened":
            known.insert(0, (f"source:{row['id']}", fields["phash"]))  # catch duplicates within this batch
    return {"claimed": len(rows), **counts}
