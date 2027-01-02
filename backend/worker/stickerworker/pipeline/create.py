"""Stage 3: analysed sources -> validated WhatsApp stickers -> `stickers` rows; source -> used.

Every output passes the WhatsApp validator, a takedown fingerprint check, an exact-duplicate check and the
policy decision, and is scored by pipeline/gate.py. Owner decision 2026-12-09: there are no review rounds, so
a sticker that passes goes straight to the public catalogue (status `published`); nothing is made as a draft
or held, and source clips publish like any other sticker.
"""
from __future__ import annotations

import hashlib
import uuid
from collections import Counter
from collections.abc import Sequence
from dataclasses import dataclass, replace
from datetime import timedelta
from typing import Any

from PIL import Image, ImageSequence

from .. import vocab
from ..ai.base import TrendBrief
from ..analysis import Analysis, Caption, Crop, InvalidAnalysis, analysis_from_row
from ..editor import mailbox
from ..imaging import checkerboard, clip, compose, cutout, motion, ocr, stamps
from ..imaging.decode import VIDEO_MIMES, DecodeError, decode_image, open_image, sniff_mime
from ..imaging.encode import EncodeError, encode_animated, encode_static
from ..imaging.layout import lift_from_paper
from ..imaging.quality import ChatFacts
from ..imaging.text import letter_height
from ..imaging.validate import InvalidSticker, require_valid
from ..lexicon import public_words, without_gaali
from ..policy import decide, private_child_photo, screen_source
from ..store.base import SOURCES_BUCKET, STICKERS_BUCKET, Row, StoreError
from ..textutil import printed_words
from ..timeutil import iso
from . import artrules, details, marks, stickerfit, taste, theme_gaps, words
from .analyze import hints, is_animated_source
from .captions import (
    CaptionHistory,
    CaptionSafetyWaiting,
    CaptionSet,
    TemplateReferences,
    caption_request,
    form_of,
    get_captions,
    share_pick,
)
from .context import Context
from .gate import QualityGate
from .rank import SECOND_LOSS, feed_rank
from .recipes import Plan, plan_recipes
from .trends import matches_trend, trend_phrases

LEASE_SECONDS = 900
MAX_ATTEMPTS = 3
STICKER_CACHE_SECONDS = 31_536_000
CAPTIONED_RECIPES = ("caption", "cutout", "remake", "original")
CREATED = ("published",)  # the only status create makes since 2026-12-09 (no drafts, nothing held)
CAPTION_LOOKBACK = timedelta(days=2)
CAPTION_HISTORY_LIMIT = 250
# A clip counts as fully safety-checked when vision saw a filmstrip of at least this many frames (recorded by
# analyze as analysis.frames_analyzed; keep in step with analyze.FILMSTRIP_FRAMES). Since 2026-12-09 this is only
# recorded on the sticker (quality_signals.clip_fully_analyzed); it no longer keeps a clip out of the catalogue.
MIN_CLIP_FRAMES_ANALYZED = 4
# A picture whose lines the caption safety judge could not read waits this long: past the end of this run, so it is not
# claimed again in it, and shorter than the 30 minutes to the next one.
CAPTION_SAFETY_WAIT = timedelta(minutes=20)
CAPTION_SAFETY_WAITING = "caption_safety_waiting"
# While the judge is down, one run looks at up to this many sources, so waiting pictures at the head of the queue do
# not keep the ones that need no caption from being made.
MAX_CLAIMED_IN_OUTAGE = 100


class FakeTransparency(ValueError):
    """A checkerboard is printed into the picture and cannot be lifted off (imaging/checkerboard.py)."""


@dataclass
class Draft:
    recipe: str
    kind: str
    data: bytes
    caption: Caption | None = None
    ai_generated: bool = True
    text: str = ""
    # where our caption was drawn on the first frame, top first: one box, or a two-part joke's setup and punchline
    caption_boxes: tuple[compose.Box4, ...] = ()
    ranked: bool = False  # the caption won a ranking of the picture's lines (captions.rank_lines)
    facts: ChatFacts = ChatFacts()  # its words and subject, for the chat-size part of the quality score
    words: str = ""  # why it has our line or none (words_note), "" when the question was not asked
    caption_by: str = ""  # who wrote the caption: "gpt" (the GPT editor), "ai" (the worker's writer) or "ideas"


def raw_prescreen(row: Row) -> float:
    """The image's own 0-10 prescreen quality, without any ranking bonus (text, signal, collector, motion)."""
    prescreen = row.get("prescreen")
    stored = prescreen.get("raw_score") if isinstance(prescreen, dict) else None
    if isinstance(stored, (int, float)) and not isinstance(stored, bool):
        return max(0.0, min(10.0, float(stored)))
    # Rows screened before raw_score existed: take the ranking bonuses back out of the ranking score.
    bonus = (sum(float(prescreen.get(key) or 0.0)
                 for key in ("text_bonus", "signal_bonus", "collector_bonus", "motion_bonus"))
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


MOTION_WORDS = frozenset({"gif", "gifs", "video", "videos", "clip", "clips"})


def adult_topic(row: Row) -> bool:
    """The source came from an 18+ collection topic or an 18+ humour search (taste.adult_query: dark humour, double
    meaning, adult comedy): its stickers stay out of the general lane (policy.decide adult_floor). The GIF or video
    form of an 18+ topic ("dirty jokes gifs") counts the same, so 18+ clips stay in the 18+ lane like 18+ stills."""
    hint = " ".join(str(row.get("topic_hint") or "").lower().split())
    still = " ".join(word for word in hint.split() if word not in MOTION_WORDS)
    return bool(hint) and (hint in vocab.ADULT_TOPIC_HINTS or still in vocab.ADULT_TOPIC_HINTS
                           or taste.adult_query(hint))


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


def _picture_facts(analysis: Analysis, made: compose.Composed | compose.ComposedClip) -> ChatFacts:
    """The words and subject of a picture used as found. Its own words are measured from tesseract's boxes. A picture
    with words is not cropped, so its subject may stay small in it."""
    words = stickerfit.words_on_picture(analysis)
    if not words or made.picture is None:
        return ChatFacts(words)
    subject = analysis.crop.w * analysis.crop.h
    return ChatFacts(words, stickerfit.letters_on_canvas(ocr.read_lines(made.picture), words, made.scale), subject)


def _caption_facts(caption: Caption, made: compose.Composed | compose.ComposedClip) -> ChatFacts:
    sizes = [letter_height(layout) for layout in (made.setup_layout, made.layout) if layout is not None]
    return ChatFacts(sum(len(part.split()) for part in caption.parts), min(sizes) if sizes else None)


def _motion(base: Draft, composed: compose.Composed, seed: str) -> Draft:
    effect = motion.choose_effect(seed, composed.layout is not None and composed.plain is not None)
    if effect == "typewriter" and composed.layout and composed.plain and composed.caption_top is not None:
        setup = ((composed.setup_layout, composed.setup_top)
                 if composed.setup_layout is not None and composed.setup_top is not None else None)
        frames, durations = motion.typewriter(composed.image, composed.plain, composed.layout, composed.caption_top,
                                              setup=setup)
    else:
        frames, durations = motion.SIMPLE_EFFECTS.get(effect, motion.pop)(composed.image)
    # Every effect starts on the complete static sticker, so the caption boxes are the static ones.
    return Draft("motion", "animated", encode_animated(frames, durations), base.caption, base.ai_generated,
                 base.text, composed.caption_boxes, facts=base.facts, caption_by=base.caption_by)


def _clip_variant(frames: list[Image.Image],
                  caption: Caption | None) -> tuple[bytes, Caption | None, compose.ComposedClip]:
    """One animated WebP of the clip with this caption (or none when it cannot fit). Returns bytes, the caption that
    was actually drawn and the composition."""
    setup, line = caption.parts if caption else ("", None)
    made = compose.clip_composed(frames, line, setup, caption.place if caption else "")
    if made is None:  # caption could not fit: keep the clip without it
        caption = None
        made = compose.clip_composed(frames, None) or compose.ComposedClip([])
    if len(made.frames) < 2:
        raise clip.ClipError("clip_too_short")
    durations = [1000 // clip.FPS] * len(made.frames)
    animated = encode_animated(made.frames, durations)
    with open_image(animated) as output:
        if not clip.has_visible_motion(ImageSequence.Iterator(output)):
            raise clip.ClipError("clip_motion_lost_in_render")
    return animated, caption, made


def _lines(ctx: Context, analysis: Analysis, wear: str, *args: Any, **kwargs: Any) -> CaptionSet:
    """get_captions for a picture that needs words. None for one that says it alone (words.BARE); for words.STRONG
    only a line that won a ranking and that the writer says needs exactly this picture."""
    if wear == words.BARE:
        return CaptionSet((), "none")
    found = get_captions(ctx, analysis, *args, **kwargs)
    if wear == words.STRONG:
        strong = [c for c in found.captions if found.ranked and (c.fit or 0) >= words.STRONG_FIT]
        return replace(found, captions=tuple(strong))
    return found


def words_note(plan: Plan, draft: Draft) -> str:
    """Why this sticker has our line or none, kept in quality_signals.words: "no_words:clear_gesture",
    "caption:scene", "caption:strong_line"."""
    if not plan.words_why:
        return ""
    if draft.caption is None:
        return f"no_words:{plan.words_why}" if plan.words != words.NEEDED else "no_words:no_line_fitted"
    return "caption:strong_line" if plan.words == words.STRONG else f"caption:{plan.words_why}"


def _clip(ctx: Context, analysis: Analysis, data: bytes, mime: str, trends: Sequence[TrendBrief],
          avoid: Sequence[str], *, adult_floor: bool, source_key: str = "", worn: Sequence[str] = (),
          references: Sequence[Caption] = (), crutch: Sequence[str] = (),
          written: Sequence[Caption] | None = None, wear: str = words.NEEDED,
          read_on: bool = False) -> list[Draft]:
    """One animated sticker per chosen caption (a general and, when the 18+ lane asks for one, an adult one), or a
    single uncaptioned clip, also when it needs no words (`wear`, Plan.words). A private child's clip
    (policy.private_child_photo) goes out only with our caption on it, like the photo: no uncaptioned variant, so no
    caption that fits means no sticker (process keeps the source). `read_on`: read_past_start."""
    frames = clip.clip_frames(data, mime, read_on=read_on)
    if frames:
        top, bottom = stamps.stamped_bars(frames, ocr.read_text)
        if top or bottom:
            frames = [frame.crop((0, top, frame.width, frame.height - bottom)) for frame in frames]
    if len(frames) < 2:
        raise clip.ClipError("clip_too_short")
    if not clip.has_visible_motion(frames):
        raise clip.ClipError("clip_no_visible_motion")
    found = (CaptionSet((), "none") if analysis.has_text
             else _lines(ctx, analysis, wear, trends, avoid, adult_floor=adult_floor, source_key=source_key,
                         worn=worn, references=references, crutch=crutch, written=written))
    child = private_child_photo(analysis)
    drafts: list[Draft] = []
    uncaptioned = False
    for wanted in found.captions if child else found.captions or (None,):
        animated, caption, made = _clip_variant(frames, wanted)
        if caption is None:
            if uncaptioned or child:  # a second caption that does not fit would only repeat the plain clip
                continue
            uncaptioned = True
        drafts.append(Draft("caption" if caption else "direct", "animated", animated, caption,
                            ai_generated=caption is not None,
                            text="" if caption else analysis.text, caption_boxes=made.caption_boxes,
                            facts=_caption_facts(caption, made) if caption else _picture_facts(analysis, made),
                            ranked=found.ranked and caption is not None,
                            caption_by=found.origin if caption is not None else ""))
    return drafts


def _composed(image: Image.Image, subject: Image.Image | None, crop: Crop,
              caption: Caption) -> compose.Composed | None:
    """The static sticker for one caption: a two-part joke with its setup on top and punchline at the bottom, else
    the line where the writer placed it. On the cut-out subject when there is one."""
    setup, line = caption.parts
    if subject is not None:
        return compose.cutout_two_part(subject, setup, line) if setup else compose.cutout(subject, line, caption.place)
    if setup:
        return compose.captioned_two_part(image, crop, setup, line)
    return compose.captioned(image, crop, line, caption.place)


def _statics(ctx: Context, row: Row, analysis: Analysis, plan: Plan, image: Image.Image,
             trends: Sequence[TrendBrief], avoid: Sequence[str],
             worn: Sequence[str] = (), references: Sequence[Caption] = (), *,
             crutch: Sequence[str] = (), written: Sequence[Caption] | None = None,
             subject: Image.Image | None = None) -> list[tuple[Draft, compose.Composed]]:
    """`subject`: the picture's subject when it is already off its background (art_subject)."""
    base = plan.recipes[0]
    crop = marks.crop_of(row, analysis.crop)
    if base == "direct":
        composed = compose.direct(image, crop, analysis.has_text, lift=ctx.settings.recipes.cutout_default)
        return [(Draft("direct", "static", encode_static(composed.image), ai_generated=False, text=analysis.text,
                       facts=_picture_facts(analysis, composed)), composed)]
    found = _lines(ctx, analysis, plan.words, trends, avoid, adult_floor=adult_topic(row), source_key=source_key(row),
                   worn=worn, references=references, crutch=crutch, written=written)
    if base == "cutout" and subject is None:
        try:
            subject = cutout.cut_subject(image, ctx.env.rembg_model)
        except cutout.CutoutUnavailable as error:
            ctx.log(f"create: cutout skipped for {row['id']} ({error})")
    out: list[tuple[Draft, compose.Composed]] = []
    for caption in found.captions:
        made = _composed(image, subject, crop, caption)
        if made is not None:
            recipe = "cutout" if subject is not None else "caption"
            out.append((Draft(recipe, "static", encode_static(made.image), caption, True,
                              caption_boxes=made.caption_boxes, ranked=found.ranked,
                              facts=_caption_facts(caption, made), caption_by=found.origin), made))
    if not out and is_template(row) and not analysis.has_text:
        ctx.log(f"create: template {row['id']} got no usable caption; not published bare")
        return []
    if not out and private_child_photo(analysis):
        # The planner captions a private child's photo only when the model asked for a caption; without one that fits,
        # the photo would go out unchanged (or as a bare cut-out of the child), which the rule never allows.
        ctx.log(f"create: private child photo {row['id']} got no usable caption; not published unchanged")
        return []
    if not out:  # no usable caption: the reaction still works without text
        made = (compose.cutout(subject, None) if subject is not None else None) or \
            compose.direct(image, crop, analysis.has_text, lift=ctx.settings.recipes.cutout_default)
        recipe = "cutout" if subject is not None else "direct"
        out.append((Draft(recipe, "static", encode_static(made.image), ai_generated=subject is not None), made))
    return out


def is_template(row: Row) -> bool:
    """A blank meme template (Imgflip's template list): a setup that needs a caption to be a joke."""
    return str(row.get("site") or "").lower() == "imgflip"


def is_creator_upload(row: Row) -> bool:
    return str(row.get("collector") or "").lower() == "creator"


def is_submitted(row: Row) -> bool:
    """A finished sticker that arrived ready-made, not a picture to make stickers from: a creator's own submission
    (creator_intake.py) or an owner upload (owner_intake.py). Re-analysing a refused one must not re-render it."""
    return str(row.get("collector") or "").lower() in ("creator", "owner")


def art_subject(ctx: Context, image: Image.Image) -> Image.Image | None:
    """The subject of a picture our image model drew on plain white, on transparency: the white is lifted off, or
    rembg cuts it out. None when neither gives a clean subject; the drawing then goes on a white card."""
    lifted = lift_from_paper(image)
    if lifted is not None or not cutout.available():
        return lifted
    try:
        return cutout.cut_subject(image, ctx.env.rembg_model)
    except cutout.CutoutUnavailable as error:
        ctx.log(f"create: no cut-out of a drawn picture ({error})")
        return None


def cleaned(ctx: Context, image: Image.Image, analysis: Analysis) -> tuple[Image.Image, Analysis, bool]:
    """A collected still without a printed checkerboard and without a bar that only holds a hosting site's stamp, the
    analysis with its crop moved along, and whether the subject is now on transparency."""
    lifted = False
    if ctx.settings.screening.checkerboard:
        clean, lifted = checkerboard.without_checkerboard(image)
        if clean is None:
            raise FakeTransparency
        image = clean
    if lifted:
        return image, analysis, True
    top, bottom = stamps.stamped_bars([image], ocr.read_text)
    if top or bottom:
        height, crop = image.height - top - bottom, analysis.crop
        y0, y1 = max(0.0, crop.y * image.height - top), min(height, (crop.y + crop.h) * image.height - top)
        moved = Crop.parse({"x": crop.x, "y": y0 / height, "w": crop.w, "h": (y1 - y0) / height})
        image, analysis = image.crop((0, top, image.width, top + height)), replace(analysis, crop=moved)
    return image, analysis, False


def art_trends(ctx: Context, row: Row) -> list[TrendBrief]:
    """What a drawn picture is about, for its caption: our own label ("cricket match"), never the headline, so no
    name from the news reaches the caption writer. The id is kept only while the trend is still listed."""
    made = artrules.art_of(row)
    label = str(made.get("label") or "")
    if not label:
        return []
    wanted = made.get("trend_id")
    listed = wanted and any(t["id"] == wanted for t in ctx.store.active_trends(ctx.now() - timedelta(hours=48)))
    return [TrendBrief(str(wanted) if listed else "", label)]


def writes_captions(plan: Plan, analysis: Analysis) -> bool:
    """Will render() ask the caption writer for lines? (a clip without text, or a still that is not used as found,
    unless it says it without words)"""
    if plan.words == words.BARE:
        return False
    if "clip" in plan.recipes:
        return not analysis.has_text
    return bool(plan.recipes) and plan.recipes[0] != "direct"


def render(ctx: Context, row: Row, analysis: Analysis, plan: Plan, data: bytes,
           trends: Sequence[TrendBrief], avoid: Sequence[str] = (), worn: Sequence[str] = (),
           references: Sequence[Caption] = (), *, crutch: Sequence[str] = (),
           written: Sequence[Caption] | None = None) -> list[Draft]:
    """`written`: the GPT editor's lines for this picture (editor/mailbox.lines), used instead of the writer."""
    mime = sniff_mime(data) or row.get("mime", "")
    if "clip" in plan.recipes:
        return _clip(ctx, analysis, data, mime, trends, avoid, adult_floor=adult_topic(row), source_key=source_key(row),
                     worn=worn, references=references, crutch=crutch, written=written, wear=plan.words,
                     read_on=read_past_start(row))
    if is_submitted(row):  # intake already re-encoded it as a WhatsApp sticker: rendering again would add an outline
        return [Draft("direct", "static", data, ai_generated=False, text=analysis.text,
                      facts=ChatFacts(stickerfit.words_on_picture(analysis)))]
    image = clip.poster(data, mime) if mime in VIDEO_MIMES else decode_image(data).image
    drawn = artrules.is_art(row)
    if drawn:
        subject = art_subject(ctx, image)
    else:
        image, analysis, lifted = cleaned(ctx, image, analysis)
        subject = image if lifted and plan.recipes[0] == "cutout" else None
    statics = _statics(ctx, row, analysis, plan, image, trends, avoid, worn, references,
                       crutch=crutch, written=written, subject=subject)
    drafts = [draft for draft, _ in statics]
    if drawn:  # always labelled as AI-made, with or without a caption
        drafts = [replace(draft, ai_generated=True, recipe=artrules.recipe_of(row)) for draft in drafts]
    if "motion" in plan.recipes and statics:
        drafts.append(_motion(*statics[0], seed=row["id"]))
    return drafts


def clip_fully_analyzed(row: Row) -> bool:
    """True when vision safety judged a filmstrip of the clip (analyze.frames_analyzed), not just the poster frame.

    Recorded on the sticker only (quality_signals.clip_fully_analyzed); it no longer decides where a clip goes."""
    stored = row.get("analysis")
    frames = stored.get("frames_analyzed") if isinstance(stored, dict) else None
    return isinstance(frames, int) and not isinstance(frames, bool) and frames >= MIN_CLIP_FRAMES_ANALYZED


def read_past_start(row: Row) -> bool:
    """Whether frames past a clip's first 3 s may be used: only when the safety reading saw the frames a sticker is made
    of (analyze.prepare). An analysis from before that judged the first 3 s and nothing else."""
    stored = row.get("analysis")
    return isinstance(stored, dict) and stored.get("sticker_frames") is True


def caption_embedding_check(ctx: Context, caption: str | None,
                            category: str | None) -> tuple[list[float] | None, str | None, float]:
    """When settings.embeddings.dedupe is on, embed the caption and find the nearest already-published caption in the
    same category. Returns (vector, nearest_sticker_id, score); (None, None, 0.0) when the check is off or the
    embedder is unavailable, or a transient embedding failure — a near-duplicate check never blocks publishing on an
    outage. The returned vector is stored on the new sticker so the catalogue stays current without the embed stage."""
    from ..ai.embeddings import EmbeddingError, most_similar
    if not (ctx.settings.embeddings.dedupe and ctx.embedder is not None and caption and caption.strip()):
        return None, None, 0.0
    try:
        vector = ctx.embedder.embed(caption)
    except EmbeddingError:
        return None, None, 0.0
    others = [(r["sticker_id"], r.get("vector") or [])
              for r in ctx.store.caption_embeddings(5000, category=category) if r.get("sticker_id")]
    nearest_id, score = most_similar(vector, others)
    return vector, nearest_id, score


def metadata_words(row: Row) -> list[str]:
    """Search words the metadata stage (ai/metadata.py) read off the picture, so a new sticker inherits them when its
    source was enriched before create reached it. Empty when the picture has no metadata yet."""
    analysis = row.get("analysis")
    meta = analysis.get("metadata") if isinstance(analysis, dict) else None
    words = meta.get("search_words") if isinstance(meta, dict) else None
    if not isinstance(words, list):
        return []
    return public_words(words)


def generation_analysis(row: Row, analysis: Analysis) -> Analysis:
    """The analysis that sticker making works from. The metadata stage's descriptive facets only ever make it stricter:
    a `subject` that names a child (vocab.CHILD_SUBJECTS) marks the picture as one that may show a minor, so no adult
    line is asked for or published on it, even when the first analysis missed the child. Content labels, region and
    reaction are never read here: they describe the picture for the catalog and never steer generation."""
    if analysis.minors_likely:
        return analysis
    stored = row.get("analysis")
    meta = stored.get("metadata") if isinstance(stored, dict) else None
    subject = meta.get("subject") if isinstance(meta, dict) else None
    words = {" ".join(s.lower().split()) for s in subject if isinstance(s, str)} if isinstance(subject, list) else set()
    return replace(analysis, minors_likely=True) if words & vocab.CHILD_SUBJECTS else analysis


def publish_draft(ctx: Context, row: Row, analysis: Analysis, draft: Draft, trends: Sequence[TrendBrief],
                  gate: QualityGate, history: CaptionHistory | None = None, *, sticker_id: str = "",
                  replaces: Row | None = None) -> str:
    """Validate, decide, score, upload and insert one sticker. Returns "published" or 'rejected:<why>'.
    `replaces`: the live sticker this one takes the place of (remake.py). It keeps that one's publishing date, so a
    remade sticker is not new in Discover."""
    try:
        require_valid(draft.data, draft.kind)
    except InvalidSticker as error:
        return f"rejected:invalid_output:{error}"
    sha = hashlib.sha256(draft.data).hexdigest()
    if ctx.takedowns.match(sha256=sha):
        return "rejected:takedown"
    if ctx.store.sticker_sha_exists(sha):  # P9: identical bytes already stored: skip the upload, orphan no file
        return "rejected:duplicate"
    quality = quality_of(analysis, row)
    decision = decide(analysis, draft.caption, protected=ctx.protected, policy=ctx.settings.publish,
                      adult_floor=adult_topic(row))
    if decision.rejected:
        return "rejected:" + ",".join(decision.reasons)
    # A two-part joke is stored as one line, "setup / punchline" (analysis.TWO_PART_JOIN), with its exact halves in
    # quality_signals.caption_parts. The quality judge gets the words as drawn, top then bottom, without the "/".
    caption_text = draft.caption.text if draft.caption else (draft.text[:200] or None)
    drawn = " ".join(draft.caption.parts).strip() if draft.caption else (caption_text or "")
    creator_upload = is_creator_upload(row)
    report = gate.check(draft.data, kind=draft.kind, source_id=row["id"], caption_boxes=draft.caption_boxes,
                        caption=drawn, hints=hints(row), facts=draft.facts, editorial=not creator_upload)
    # The sticker judge saw the finished sticker at chat size (gate.py). In "enforce" a sticker it would not send is
    # not published, and one it could not see yet waits for the next run: nothing is uploaded in either case.
    held = gate.held_by_judge(report)
    if held == "wait":
        return "deferred:judge_waiting"
    if held:
        return "rejected:" + held
    if replaces is None and gate.already_live(report, draft.data, kind=draft.kind, rating=decision.rating,
                                              caption=caption_text or ""):
        return "rejected:near_duplicate"
    # Near-duplicate caption guard (ai/embeddings.py), off unless settings.embeddings.dedupe. The vector is reused as
    # this sticker's stored embedding after it publishes.
    embedding, dup_id, dup_score = (None, None, 0.0) if creator_upload else (
        caption_embedding_check(ctx, caption_text, analysis.category))
    if dup_id is not None and dup_score >= ctx.settings.embeddings.threshold:
        return f"rejected:near_duplicate:{dup_id}:{dup_score:.2f}"
    signals = dict(report.signals)
    mark = "" if is_submitted(row) else marks.mark_of(row)
    if mark:
        signals["mark"] = mark
    if draft.words:
        signals["words"] = draft.words
    if replaces is not None:
        signals["replaces"] = replaces["id"]
    if draft.caption is not None:
        # The writer's form: "bottom" (a reply), "top" (the situation, as a meme's top text) or "two_part", so live runs
        # show the mix of forms (captions.layout_pick); one-line captions keep no other record of where they sit.
        signals["caption_form"] = form_of(draft.caption)
    if draft.caption is not None and draft.caption.is_two_part:
        signals["caption_parts"] = list(draft.caption.parts)
    if draft.caption is not None and draft.caption_by:
        signals["caption_by"] = draft.caption_by  # the admin's "GPT" badge and filter read this
    if draft.caption is not None and captions_unjudged(ctx):
        signals["caption_judged"] = False  # the admin shows it with the caption
    if draft.caption is not None and draft.ranked:
        signals["caption_ranked"] = True  # picked from a ranking of the picture's lines, not by the writer's own fit
    if draft.kind == "animated":
        source_clip = draft.recipe != "motion"
        signals["motion_origin"] = "source_clip" if source_clip else "still_effect"
        if source_clip:
            # TODO(multi-frame safety): a clip whose analysis saw only its poster frame (older rows, clips too thin
            # for a filmstrip) publishes on that one frame's safety verdict. Multi-frame analysis of every clip
            # before it publishes is planned; until then this flag shows which clips were checked frame by frame.
            signals["clip_fully_analyzed"] = clip_fully_analyzed(row)
    if artrules.is_art(row):  # the record behind the AI label: which model drew it, from what, and its own id
        made = artrules.art_of(row)
        signals["art"] = {key: made[key] for key in ("id", "kind", "model", "label", "occasion", "from_source", "at")
                          if made.get(key)}
    # Gaali printed on a collected picture stays on the picture (18+ lane); the public caption, which search reads, has
    # none. Every check above saw the full words. Our own captions are masked already (policy.own_caption).
    public_caption = caption_text if draft.caption else (without_gaali(printed_words(caption_text or "")) or None)
    sticker_id = sticker_id or str(uuid.uuid4())
    path = f"{sticker_id}.webp"
    trend_id = next((t.id for t in trends if draft.caption and draft.caption.trend
                     and t.title.casefold() == draft.caption.trend.casefold()), None)
    if artrules.is_art(row):  # drawn for this trend, whether or not the line names it
        trend_id = next((t.id for t in trends if t.id), None)
    language = draft.caption.language if draft.caption else (analysis.language if analysis.has_text else None)
    second = replaces is None and any(other["status"] == "published"
                                      for other in ctx.store.stickers_of_source(row["id"]))
    ctx.store.upload(STICKERS_BUCKET, path, draft.data, "image/webp", cache_seconds=STICKER_CACHE_SECONDS)
    ctx.store.insert_sticker({
        "id": sticker_id, "source_id": row["id"], "recipe": draft.recipe, "kind": draft.kind,
        "rating": decision.rating, "category": analysis.category, "caption": public_caption, "language": language,
        # Cleaned here too: a reading stored from outside the worker never went through normalize_analysis.
        "tags": details.search_words([*analysis.tags, *analysis.mood, *metadata_words(row)], analysis.public_figure,
                                     row.get("public_figure"), limit=20),
        "emojis": list((draft.caption.emojis if draft.caption and draft.caption.emojis else analysis.emojis)[:3]),
        "description": without_gaali(analysis.description or "") or None, "topic": analysis.topic or None,
        "file_path": path, "sha256": sha, "phash": row.get("phash"),
        "bytes": len(draft.data), "ai_generated": draft.ai_generated or artrules.is_art(row), "credit": credit(row),
        "quality": quality,
        "rank": max(0, feed_rank(analysis, draft.caption.text if draft.caption else None,  # Discover's order (rank.py)
                                 bare=draft.words.startswith("no_words:")
                                 and not draft.words.endswith("no_line_fitted"))
                    - (marks.RANK_LOSS if mark else 0) - (SECOND_LOSS if second else 0)),
        "trend_id": trend_id, "status": "published", "review_note": None,
        "quality_score": report.score, "quality_reasons": list(report.reasons), "quality_signals": signals,
        "render_phash": report.render_phash,
        **({"published_at": replaces["published_at"]} if replaces and replaces.get("published_at") else {}),
    })
    gate.remember(sticker_id, report, row["id"], "published")
    if embedding is not None and ctx.embedder is not None:
        try:  # keep the near-duplicate catalogue current; never fail a publish over its bookkeeping
            ctx.store.set_sticker_embedding(sticker_id, ctx.embedder.model, embedding)
        except StoreError as error:
            ctx.log(f"create: could not store embedding for {sticker_id} ({error})")
    if (history is not None and draft.caption is not None and draft.recipe in CAPTIONED_RECIPES
            and decision.rating == "general"):
        history.remember(analysis.category, row["id"], draft.caption.text)
    return "published"


def captions_unjudged(ctx: Context) -> bool:
    """The caption safety judge is switched off by configuration, so our lines go out on our own rules alone."""
    return ctx.env.caption_judge_off and getattr(ctx.ai, "provider", "") == "groq"


def ask_editor(ctx: Context, row: Row, analysis: Analysis, trends: Sequence[TrendBrief], avoid: Sequence[str],
               worn: Sequence[str], references: Sequence[Caption],
               crutch: Sequence[str]) -> tuple[dict[str, Any], Counter[str]] | None:
    """settings.editor.captions = "gpt" (owner, 10 Dec 2026): a picture that needs caption lines first asks the GPT
    editor (editor/mailbox.py) and waits, leased for settings.editor.wait_minutes with its claim handed back. Returns
    the source update while it waits; None when it should be made now (GPT answered, or the wait is over)."""
    handback = max(0, int(row.get("attempts") or 1) - 1)
    now = ctx.now()
    if mailbox.state(row) is None:
        wait = timedelta(minutes=ctx.settings.editor.wait_minutes)
        request = caption_request(ctx, analysis, trends, avoid, adult_floor=adult_topic(row),
                                  source_key=source_key(row), worn=worn, references=references, crutch=crutch)
        asked = mailbox.ask(row["analysis"], request, now=now, wait=wait)
        return ({"status": "analyzed", "last_error": "editor_waiting", "attempts": handback,
                 "locked_until": iso(now + wait), "analysis": asked}, Counter(editor_asked=1))
    if mailbox.waiting(row, now):  # claimed although its wait is still running: keep waiting until `until`
        until = str((mailbox.entry(row["analysis"]) or {}).get("until") or iso(now))
        return ({"status": "analyzed", "last_error": "editor_waiting", "attempts": handback, "locked_until": until},
                Counter(editor_waiting=1))
    return None


def _caption_safety_wait(ctx: Context, row: Row, done: dict[str, Any]) -> tuple[dict[str, Any], Counter[str]]:
    """Not this source's fault: it stays analysed with its attempt handed back, for the next run."""
    return ({**done, "status": "analyzed", "last_error": CAPTION_SAFETY_WAITING,
             "attempts": max(0, int(row.get("attempts") or 1) - 1),
             "locked_until": iso(ctx.now() + CAPTION_SAFETY_WAIT)}, Counter({CAPTION_SAFETY_WAITING: 1}))


def plan_for(ctx: Context, row: Row, analysis: Analysis, *, try_caption: bool | None = None,
             whole: bool = False) -> Plan:
    """plan_recipes with this source and the owner's switches. `try_caption`: whether a strong reaction may still wear
    a strong line; by default settings.recipes.caption_share of the sources, always the same ones.
    `whole`: never cut out, because the picture has a creator's mark that would go with the background."""
    recipes = ctx.settings.recipes
    if try_caption is None:
        try_caption = share_pick(f"words|{source_key(row)}", recipes.caption_share)
    return plan_recipes(analysis, animated_source=is_animated_source(row),
                        cutout_available=cutout.available() and not whole,
                        motion_enabled=recipes.motion and ctx.settings.create_format != "static",
                        clip_enabled=recipes.clip, template=is_template(row), cutout_default=recipes.cutout_default,
                        finished=is_submitted(row), drawn=artrules.is_art(row), bare=recipes.bare_reactions,
                        try_caption=try_caption, adult=adult_topic(row))


def process(ctx: Context, row: Row, trends: list[TrendBrief], room: int, gate: QualityGate | None = None,
            history: CaptionHistory | None = None,
            references: TemplateReferences | None = None) -> tuple[dict[str, Any], Counter[str]]:
    """Returns the source update and per-sticker outcome counts. `references` (one per run) gives the caption writer
    our published lines on this picture's meme template."""
    gate = gate or QualityGate(ctx)
    done: dict[str, Any] = {"locked_until": None}
    drawn = artrules.is_art(row)  # pipeline/art.py: stricter rules, and never the 18+ lane
    if drawn:
        ctx = replace(ctx, settings=artrules.strict(ctx.settings))
        if artrules.is_stale(row, ctx.now()):
            return {**done, "status": "rejected", "last_error": "art:trend_is_over"}, Counter(rejected=1, art_dropped=1)
    try:
        analysis = generation_analysis(row, analysis_from_row(row, ctx.settings.categories))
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
    if drawn and (problem := artrules.finished_problem(analysis, ctx.protected)):
        return {**done, "status": "rejected", "last_error": f"art:{problem}"}, Counter(rejected=1, art_dropped=1)
    plan = plan_for(ctx, row, analysis, whole=bool(marks.mark_of(row)))
    if plan.words == words.STRONG and gate.caption_judge_down:
        plan = replace(plan, words=words.BARE)  # it works without a line, so it does not wait for the judge
    if not plan.recipes:
        return {**done, "status": "rejected", "last_error": plan.reason}, Counter(rejected=1)
    # "Is it a sticker?" (owner, 10 Dec 2026): a comic strip, a text post, a stock photo or a picture the model scores
    # low is kept with its analysis and not published. The searches and topics that brought it lose yield (taste.py).
    # Asked after the planner, so a source it already keeps (a private child's photo) keeps that reason.
    # A redrawn stock photo is no stock photo any more, so its original's site is not held against it.
    # Creator uploads are finished stickers. Their editorial score does not decide whether they can publish.
    if not is_creator_upload(row) and (unfit := stickerfit.problem(
            analysis, site="" if drawn else str(row.get("site") or ""), template=is_template(row),
            rules=ctx.settings.sticker_fit)):
        return {**done, "status": "rejected", "last_error": stickerfit.PREFIX + unfit}, \
            Counter(rejected=1, not_a_sticker=1)
    compatible_trends = art_trends(ctx, row) if drawn else source_trends(analysis, trends)
    avoid = history.avoid_for(analysis.category, row["id"]) if history is not None else ()
    worn = history.worn_endings() if history is not None else ()
    crutch = history.crutch_words() if history is not None else ()
    examples = (references.lookup(analysis.template)
                if references is not None and analysis.template and writes_captions(plan, analysis) else ())
    written: list[Caption] | None = None
    if ctx.settings.editor.gpt_captions and writes_captions(plan, analysis):
        wait = ask_editor(ctx, row, analysis, compatible_trends, avoid, worn, examples, crutch)
        if wait is not None:
            return {**done, **wait[0]}, wait[1]
        written = mailbox.lines(row)
        if written is None and mailbox.state(row) == mailbox.WANTED:
            ctx.log(f"create: no GPT lines in time for {row['id']}; the worker's own writer takes over")
            done["analysis"] = mailbox.expire(row["analysis"], ctx.now())
    if gate.caption_judge_down and writes_captions(plan, analysis):
        return _caption_safety_wait(ctx, row, done)  # known from an earlier picture: no line is written to be unread
    data = ctx.store.download(SOURCES_BUCKET, row["storage_path"])
    try:
        drafts = render(ctx, row, analysis, plan, data, compatible_trends, avoid, worn, examples, crutch=crutch,
                        written=written)
    except CaptionSafetyWaiting as error:
        if error.outage:
            gate.caption_judge_down = str(error)
        if plan.words != words.STRONG:
            ctx.log(f"create: the caption safety judge cannot answer ({error}); "
                    f"{'pictures that need a caption wait' if error.outage else 'this picture waits'} for the next run")
            return _caption_safety_wait(ctx, row, done)
        plan = replace(plan, words=words.BARE)
        drafts = render(ctx, row, analysis, plan, data, compatible_trends)
    except clip.PlayerControls:  # kept with its analysis, like every picture that is no sticker
        return {**done, "status": "rejected", "last_error": "player_controls"}, Counter(rejected=1, player_controls=1)
    except FakeTransparency:
        return {**done, "status": "rejected", "last_error": "fake_transparency"}, Counter(rejected=1)
    drafts = [replace(draft, words=words_note(plan, draft)) for draft in drafts]
    if not drafts:
        # Only a blank template or a private child's picture (still or clip) makes nothing: neither is published
        # without our caption, and no caption fitted this time (the writer may be back, or write differently, on the
        # next run). The source is kept for another try. After MAX_ATTEMPTS a template fails; a child's picture joins
        # the ones the planner keeps (`private_child_photo`, with its analysis) until the owner decides (TODO 3).
        retry = int(row.get("attempts") or 0) < MAX_ATTEMPTS
        child = private_child_photo(analysis)
        why = "private_child_without_caption" if child else "template_without_caption"
        if retry:
            return {**done, "status": "analyzed", "last_error": why}, Counter({why: 1})
        if child:
            return {**done, "status": "rejected", "last_error": "private_child_photo"}, Counter({why: 1})
        return {**done, "status": "failed", "last_error": why}, Counter({why: 1})
    # The picture's own words, measured on the finished sticker (stickerfit.unreadable). Never a submitted sticker: its
    # maker chose the size, and it was not measured. A picture with words has one draft, without a caption of ours.
    first = drafts[0]
    if first.caption is None and not is_submitted(row) and stickerfit.unreadable(first.facts.words, first.facts.letters,
                                                                                ctx.settings.sticker_fit):
        ctx.log(f"create: the words on {row['id']} are too small to read in a chat; kept, not published")
        return {**done, "status": "rejected", "last_error": stickerfit.PREFIX + "small_text"}, \
            Counter(rejected=1, not_a_sticker=1)
    outcomes: Counter[str] = Counter()
    for draft in drafts[:room]:
        result = publish_draft(ctx, row, analysis, draft, compatible_trends, gate, history)
        outcomes[result.split(":", 1)[0]] += 1
        if result.startswith("rejected:"):
            outcomes[f"why:{result.split(':', 2)[1]}"] += 1
        if result.startswith("deferred:"):
            break  # the judge cannot answer: do not render or ask about this source's other variants now
    created = sum(outcomes[status] for status in CREATED)
    if created:
        return {**done, "status": "used", "last_error": None, "attempts": 0}, outcomes
    if outcomes["deferred"]:
        # Not this source's fault: it stays analysed with its attempt handed back, and the next run shows it to the
        # judge again.
        return {**done, "status": "analyzed", "last_error": "judge_waiting",
                "attempts": max(0, int(row.get("attempts") or 1) - 1)}, outcomes
    reasons = sorted(k.removeprefix("why:") for k in outcomes if k.startswith("why:"))
    return {**done, "status": "rejected", "last_error": "no_sticker:" + ",".join(reasons or ["none"])}, outcomes


def claim_gap_sources(ctx: Context, limit: int, animated: bool | None) -> list[Row]:
    """create_focus.gaps: lease the analysed sources whose reading names a curated theme's missing reaction (at most
    one per gap), before the usual queue. A source from an 18+ topic never fills a theme slot. Reading the catalog
    can fail without stopping the run: the usual queue then takes the whole limit."""
    themes = [t for t in ctx.settings.pack_themes if t.reactions]
    if not themes or limit <= 0:
        return []
    try:
        coverage = theme_gaps.current_coverage(ctx.store, themes, ctx.settings.packs.max_size)
        open_gaps = [g for g in theme_gaps.gaps(themes, coverage)
                     if animated is None or (g.kind == "animated") == animated]
        pool = (ctx.store.peek_sources("analyzed", theme_gaps.POOL, by_score=True, animated=animated)
                if open_gaps else [])
    except StoreError as error:
        ctx.log(f"create: no gap fill this run ({error})")
        return []
    pool = [row for row in pool if not adult_topic(row)]
    claimed: list[Row] = []
    for gap, row in theme_gaps.gap_sources(pool, open_gaps, limit):
        got = ctx.store.claim_row(row, "analyzed", "analyzed", LEASE_SECONDS)
        if got is not None:
            ctx.log(f"create: {row['id']} may fill {gap.theme}:{gap.kind} '{gap.reaction}'")
            claimed.append(got)
    return claimed


def run(ctx: Context, limit: int) -> dict[str, Any]:
    mode = ctx.settings.create_format
    if mode == "animated" and not ctx.settings.recipes.clip:
        return {"skipped": "animated_focus_requires_clips"}
    room = ctx.settings.budgets.max_new_stickers_per_day - ctx.store.count_stickers_since(ctx.day_start())
    if room <= 0:
        return {"skipped": "daily_sticker_cap"}
    # Recover rows a crashed create run left leased in 'analyzed' (create claims analyzed->analyzed). Without this
    # they stay unclaimable until the lease expires and attempts climb across crashes until the row is stuck (P2).
    reclaimed = ctx.store.reclaim_stale("analyzed", "analyzed") or 0
    topic = ctx.settings.create_topic
    animated = None if mode == "any" else mode == "animated"
    filling = claim_gap_sources(ctx, limit, animated) if ctx.settings.create_gaps else []

    def claim(count: int) -> list[Row]:
        if topic or animated is not None:
            return ctx.store.claim_sources("analyzed", "analyzed", count, LEASE_SECONDS, by_score=True, topic=topic,
                                           animated=animated)
        return ctx.store.claim_sources("analyzed", "analyzed", count, LEASE_SECONDS)

    rest = limit - len(filling)
    rows = filling + (claim(rest) if rest > 0 else [])
    totals: Counter[str] = Counter(claimed=len(rows))
    if filling:
        totals["gap_fill_claimed"] = len(filling)
    if reclaimed:
        totals["reclaimed"] = reclaimed
    if not rows:
        return dict(totals)
    unjudged = captions_unjudged(ctx)
    if unjudged:
        ctx.log("create: WARNING: GROQ_SAFETY_MODEL is empty, so the caption safety judge is OFF and captions go out "
                "on our own word rules alone. Never run the live project like this")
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
    references = TemplateReferences(ctx)  # each template's published lines are read once per run (cached on ctx)
    made_way = 0  # waiting pictures already replaced by another source from the queue
    for row in rows:  # grows while the caption safety judge is down (the refill at the end of the loop)
        if room <= 0 or (gate.waiting and not is_creator_upload(row)):
            ctx.store.update_source(row["id"], {"locked_until": None,
                                                "attempts": max(0, int(row.get("attempts", 1)) - 1)})
            totals["deferred"] += 1
            continue
        try:
            fields, outcomes = process(ctx, row, trends, room, gate, history, references)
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
        if row is rows[-1] and gate.caption_judge_down and room > 0:
            free = min(totals[CAPTION_SAFETY_WAITING] - made_way, MAX_CLAIMED_IN_OUTAGE - len(rows))
            try:
                more = claim(free) if free > 0 else []
            except StoreError as error:
                ctx.log(f"create: no more sources this run ({error})")
                more = []
            made_way += len(more)
            totals["claimed"] += len(more)
            rows.extend(more)
    off = {"caption_judge_off": "GROQ_SAFETY_MODEL is empty"} if unjudged else {}
    return {**totals, **gate.summary(), **off}
