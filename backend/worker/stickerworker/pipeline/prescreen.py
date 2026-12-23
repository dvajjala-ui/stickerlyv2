"""Stage 1 (free, every `new` source): decode, quality metrics, pHash, duplicates, takedowns, OCR.

new -> screened | rejected | taken_down | failed (or back to new for a retry).

Owner decision 2026-12-09: prescreen orders work, it does not select. A source ends here only for a takedown
match, a duplicate of a picture we already have, or a technical problem: unreadable, too small (also a strip so
long that it would be under MIN_SIDE once fitted to the 512 px sticker square), blank, or a "clip" with no motion
at all. A dull or low-scoring picture is never rejected: its score only ranks it lower for the vision budget.

Since 24 Dec 2026 a duplicate is also a crop or another size of a picture we have (pipeline/twins.py), or a picture that
was read and refused before; a checkerboard printed into a picture ends it when it cannot be lifted off; and a picture
that is a page of words ends here, because create would refuse it after a paid reading (stickerfit `too_much_text`).
When the copy we have carries somebody's mark and waits, and the new one is clean, the new one takes its place.
None of this touches a creator's or the owner's own upload.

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
- mark penalty: settings.screening.mark_penalty points off for a web address or @handle on it (pipeline/marks.py), also
  after the clamp, so of two equal pictures the clean one is read first.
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

from PIL import Image

from ..imaging import checkerboard, clip, ocr
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, sniff_mime
from ..imaging.metrics import hamming, measure, phash_hex, prescreen_score
from ..imaging.samepicture import Match, window_hashes
from ..policy import without_marks
from ..store.base import SOURCES_BUCKET, Row, StoreError
from . import marks, twins
from .context import Context
from .fingerprints import NEAR_DUPLICATE, nearest, valid_phash
from .selection import OutcomeStats, text_overlap, yield_bonus
from .stickerfit import PREFIX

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
SUBMITTED = ("creator", "owner")  # collectors of finished stickers: published as they are, or not at all
WALL = 2  # times settings.sticker_fit.max_words that tesseract must read for sure: it sees words in textures too
SAME_FRAME = 0.85  # a copy takes a marked picture's place only when it shows this much of it, at about its size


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


def wall_of_words(ctx: Context, image: Image.Image, text: str | None) -> bool:
    """So many clearly read words that create is certain to refuse the picture (stickerfit.problem)."""
    rules = ctx.settings.sticker_fit
    most = WALL * rules.max_words
    if not rules.enabled or not text or len(text.split()) <= most:
        return False
    return sum(line.words for line in ocr.read_lines(image) or ()) > most


def takes_its_place(ctx: Context, image: Image.Image, animated: bool, text: str | None, other: Row,
                    match: Match | None = None) -> bool:
    """The copy we have carries a mark and nothing was made of it yet, and this one is clean: this one goes on and the
    other is kept back. Whole pictures only, never a crop that lost the mark and more."""
    if (text is None or other.get("status") not in ("screened", "analyzed") or not marks.mark_of(other)
            or str(other.get("collector") or "").lower() in SUBMITTED or (int(other.get("frames") or 1) > 1) != animated
            or min(image.size) < SAME_FRAME * min(int(other.get("width") or 0), int(other.get("height") or 0))
            or (match is not None and match.common < SAME_FRAME) or marks.read_mark(image, text)):
        return False
    return ctx.store.claim_row(other, other["status"], other["status"], LEASE_SECONDS) is not None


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


def _marked_copy(ctx: Context, image: Image.Image, animated: bool, text: str | None, label: str) -> Row | None:
    """The source this one replaces (takes_its_place), leased, or None."""
    kind, _, other_id = label.partition(":")
    if kind != "source" or text is None:
        return None
    try:
        other = ctx.store.source(other_id)
        return other if takes_its_place(ctx, image, animated, text, other) else None
    except (StoreError, KeyError):
        return None


def _rejected(ctx: Context, fields: dict[str, Any], why: str, replaced: Row | None) -> dict[str, Any]:
    """This source ends here, so the marked copy it was to replace keeps its place."""
    if replaced is not None:
        ctx.store.update_source(replaced["id"], {"locked_until": None, "attempts": int(replaced.get("attempts") or 0)})
    return {**fields, "status": "rejected", "last_error": why}


def screen(ctx: Context, row: Row, known: list[tuple[str, str]],
           stats: OutcomeStats | None = None, seen: twins.Twins | None = None) -> dict[str, Any]:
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
    parent = carried.get("art", {}).get("from_source")
    if parent:  # a restyle looks like the picture it was drawn from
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
    submitted = str(row.get("collector") or "").lower() in SUBMITTED
    replaced: Row | None = None
    duplicate = nearest(phash, known, exclude=f"source:{row['id']}")
    if duplicate:
        text, text_read = ocr.read_text(image), True
        rejects = cfg.scan and cfg.duplicates
        if rejects and not new_caption(ctx, near_matches(phash, known, f"source:{row['id']}"), text):
            replaced = None if submitted else _marked_copy(ctx, image, animated, text, duplicate[0])
            if replaced is None:
                return {**fields, "status": "rejected", "last_error": f"duplicate_of:{duplicate[0]}:{duplicate[1]}"}
        else:
            fields["prescreen"]["template_of"] = duplicate[0]
    if seen is not None:
        hashes = window_hashes(image)
        fields["prescreen"]["windows"] = twins.joined(hashes)
        found = None if duplicate or submitted else seen.find(image, hashes, {row["id"], str(parent or "")})
        if found is not None:
            other, match = found
            label = f"source:{other['id']}"
            text, text_read = ocr.read_text(image), True
            if other.get("status") == "taken_down" or not new_caption(ctx, [label], text):
                if not takes_its_place(ctx, image, animated, text, other, match):
                    why = "refused_before" if other["id"] in seen.refused else "duplicate_of"
                    return {**fields, "status": "rejected", "last_error": f"{why}:{label}:{match.alike:.2f}"}
                replaced = other
            else:
                fields["prescreen"]["template_of"] = label
    problem = quality_problem(metrics)
    if problem and cfg.scan and cfg.quality:
        return _rejected(ctx, fields, problem, replaced)
    if cfg.checkerboard and not submitted:
        clean, printed = checkerboard.without_checkerboard(image)
        if printed:
            fields["prescreen"]["checkerboard"] = True
            if cfg.scan and (clean is None or animated):  # a clip's is not lifted: its squares shift with the encoding
                return _rejected(ctx, fields, "fake_transparency", replaced)
    if not text_read:
        text = ocr.read_text(image)
    if text is not None:
        fields["ocr_text"] = text
    if cfg.scan and not submitted and wall_of_words(ctx, image, text):
        return _rejected(ctx, fields, PREFIX + "too_much_text", replaced)
    mark = "" if submitted else marks.read_mark(image, text)
    if mark:
        fields["prescreen"]["mark"] = mark
    if replaced is not None:
        ctx.store.update_source(replaced["id"], {"status": "rejected", "locked_until": None,
                                                 "last_error": f"unmarked_copy:source:{row['id']}"})
        fields["prescreen"]["instead_of"] = f"source:{replaced['id']}"
        if seen is not None:
            seen.forget(replaced["id"])
    bonus = text_bonus(without_marks(text) if text and not submitted else text)  # a mark is no caption
    signal = signal_bonus(row, stats)
    collector = ART_BONUS if "art" in carried else ctx.settings.budgets.bonus_for(row.get("collector"))
    motion = MOTION_BONUS if animated and moving else 0.0
    penalty = cfg.mark_penalty if mark else 0.0
    if bonus or signal or collector or motion or penalty:
        # Ranking only: it orders the vision queue, and create records publish quality from prescreen.raw_score.
        ranked = max(0.0, min(10.0, score + bonus + signal)) + collector + motion - penalty
        fields["prescreen_score"] = round(max(0.0, ranked), 2)
        if bonus:
            fields["prescreen"]["text_bonus"] = bonus
        if signal:
            fields["prescreen"]["signal_bonus"] = signal
        if collector:
            fields["prescreen"]["collector_bonus"] = collector
        if motion:
            fields["prescreen"]["motion_bonus"] = motion
        if penalty:
            fields["prescreen"]["mark_penalty"] = penalty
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
    cfg = ctx.settings.screening
    seen: twins.Twins | None = None
    if rows and cfg.scan and cfg.duplicates and cfg.same_picture > 0:
        try:
            seen = twins.Twins(ctx)
        except StoreError as error:
            ctx.log(f"prescreen: only whole-frame duplicates this run ({error})")
    counts: Counter[str] = Counter()
    for row in rows:
        try:
            fields = screen(ctx, row, known, stats, seen)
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
            if seen is not None:
                seen.remember(row["id"], fields["phash"], fields["prescreen"].get("windows", ""))
    return {"claimed": len(rows), **counts}
