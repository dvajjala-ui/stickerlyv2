"""Stage `art` (off until settings.art): sticker art from the image model, as new sources for the normal pipeline.

Owner, 9 and 10 Dec 2026 (docs/TODO.md 18 f, 20 D and 24 step 3). Up to settings.art.per_day pictures a day, taking
turns between the two kinds that are switched on:
- `trending`: an invented object or character for a trend the trends stage stored, or for an occasion of the day;
- `restyle`: a collected picture whose moment is good but which was kept back as a poor sticker, redrawn.

This stage publishes nothing. It stores the picture exactly as the model returned it (any provenance mark in the file
stays) as a `new` source with collector `worker-art`, and prescreen, analyze, metadata and create then treat it like a
collected picture, with the extra rules of artrules.py. It draws nothing while the picture analysis cannot run. A
restyle keeps the site, address, author and licence of its original, so its credit and any takedown still apply.

Money: Cloudflare gives 10,000 neurons a day free for the whole account, and the metadata fallback uses the same ones.
The stage adds up today's ai_calls and stops at settings.art.neurons_per_day before asking for a picture it cannot
afford; the run summary says why it stopped.
"""
from __future__ import annotations

import hashlib
import html
import json
import uuid
from collections import Counter
from collections.abc import Callable, Iterator, Sequence
from dataclasses import dataclass, field, replace
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

from PIL import Image

from ..ai.base import AIError, TrendBrief, VisionInput
from ..ai.budget import NeuronBudget, cloudflare_neurons
from ..ai.cloudflare_image import (
    MAX_INPUT_SIDE,
    PROVIDER,
    PURPOSE,
    FluxBroken,
    FluxRefused,
    FluxSpent,
    FluxWaiting,
    neurons_for,
)
from ..analysis import Analysis, InvalidAnalysis, analysis_from_row
from ..imaging import ocr
from ..imaging.decode import EXTENSIONS, DecodeError, decode_image, vision_jpeg
from ..imaging.encode import EncodeError
from ..imaging.layout import crop_to
from ..imaging.metrics import phash_hex
from ..policy import screen_source
from ..store.base import SOURCES_BUCKET, Row, StoreError
from ..textutil import slugify
from ..timeutil import iso, ist_day, ist_day_start, parse_iso
from . import artrules
from .captions import CaptionSafetyWaiting
from .context import Context
from .create import adult_topic, generation_analysis, render
from .occasions import active_occasions
from .recipes import Plan

PER_RUN = 5  # drawings asked for in one run; the worker runs every 30 minutes
SIDE = 1024  # 4 tiles; the sticker is drawn at 512 px, and a cut-out from a larger picture has a cleaner edge
REPEAT_WINDOW = timedelta(days=14)  # the same subject with the same feeling is not drawn twice within this
CANDIDATES = 40  # kept-back pictures looked at per run
MIN_SUBJECT = 96  # px: a smaller picture of the subject has nothing to redraw from
SIGNED_STRIP = 0.2  # share of the height at the top and at the bottom that is read again for a small credit
MAX_ROUNDS = 3  # drawings per trend or occasion in one run
SAMPLES_MAX = 20


@dataclass
class Job:
    kind: str  # artrules.RESTYLE or TREND
    prompt: str
    hint: str
    art: dict[str, Any]
    image: bytes | None = None
    source: Row | None = None

    @property
    def neurons(self) -> int:
        return neurons_for(SIDE, SIDE, inputs=int(self.image is not None))


@dataclass
class Session:
    """What one run (or one samples command) knows and counts."""
    ctx: Context
    remember: Callable[[Row, str], None]
    counts: Counter[str] = field(default_factory=Counter)

    def skip(self, why: str) -> None:
        self.counts[f"skipped_{why}"] += 1


# ------------------------------------------------------------------ what to draw
def trend_jobs(session: Session) -> Iterator[Job]:
    """An idea per trend and occasion, taking turns, then a second and third one each."""
    ctx = session.ctx
    now = ctx.now()
    day = ist_day(now)
    trends = ctx.store.active_trends(now - artrules.TREND_LASTS)
    trends.sort(key=lambda row: (row.get("source") != "owner", -(row.get("score") or 0)))
    wanted: dict[str, tuple[artrules.Topic, str, str]] = {}  # by label: two trends about cricket are one theme
    for row in trends:
        problem = artrules.trend_problem(row, ctx.protected)
        if problem:
            session.skip(f"trend_{problem}")
            continue
        topic = artrules.topic_of(row)
        if topic is None:
            session.skip("trend_no_topic")
            continue
        wanted.setdefault(topic.label, (topic, str(row["id"]), ""))
    for occasion in active_occasions(day):
        topic = artrules.OCCASION_ART.get(occasion.id)
        if topic is not None:
            wanted.setdefault(topic.label, (topic, "", occasion.id))
    if not wanted:
        return
    made = {str(row.get("topic_hint") or "") for row in ctx.store.source_outcomes(now - REPEAT_WINDOW)
            if artrules.is_art(row)}
    for _ in range(MAX_ROUNDS):
        for topic, trend_id, occasion_id in wanted.values():
            idea = artrules.pick_idea(topic, made, day.isoformat(), trend_id=trend_id, occasion=occasion_id)
            if idea is None:
                continue
            made.add(idea.hint)
            yield Job(artrules.TREND, idea.prompt, idea.hint,
                      {"label": idea.label, "trend_id": idea.trend_id or None, "occasion": idea.occasion or None})


def signed(image: Image.Image) -> bool | None:
    """Is there small print at the top or bottom of the picture, where a watermark or a credit sits? Read enlarged,
    because the usual reading of the whole picture misses it. None when tesseract is missing or fails."""
    height = max(1, round(image.height * SIGNED_STRIP))
    for box in ((0, 0, image.width, height), (0, image.height - height, image.width, image.height)):
        lines = ocr.read_lines(image.crop(box))
        if lines is None:
            return None
        if lines:
            return True
    return False


def restyle_job(ctx: Context, row: Row) -> Job | str:
    """The drawing for this kept-back picture, or why there is none."""
    try:
        analysis = generation_analysis(row, analysis_from_row(row, ctx.settings.categories))
    except InvalidAnalysis:
        return "analysis"
    problem = artrules.restyle_problem(row, analysis, ctx.protected, adult_topic=adult_topic(row))
    if problem:
        return problem
    if not screen_source(analysis, ctx.protected, artrules.strict(ctx.settings).publish,
                         ctx.settings.categories).allowed:
        return "policy"
    if (ctx.takedowns.match(sha256=row.get("sha256"), phash=row.get("phash"), url=row.get("source_url"))
            or ctx.takedowns.match(url=row.get("page_url"))):
        return "takedown"
    try:
        image = decode_image(ctx.store.download(SOURCES_BUCKET, row["storage_path"])).image
    except (DecodeError, StoreError):
        return "unreadable"
    mark = signed(image)
    if mark is None:
        return "watermark_unchecked"
    if mark:
        return "watermark_or_credit"
    subject = image if analysis.crop.is_full else crop_to(image, analysis.crop, pad=0.06)
    if min(subject.size) < MIN_SUBJECT:
        return "subject_too_small"
    feeling = artrules.feeling_of(analysis)
    return Job(artrules.RESTYLE, artrules.restyle_prompt(feeling), str(row.get("topic_hint") or ""),
               {"from_source": row["id"], "feeling": feeling},
               image=vision_jpeg(subject, max_side=MAX_INPUT_SIDE, quality=90), source=row)


def restyle_jobs(session: Session) -> Iterator[Job]:
    ctx = session.ctx
    for row in ctx.store.restyle_candidates(artrules.RESTYLE_REASONS, artrules.COLLECTORS, CANDIDATES):
        job = restyle_job(ctx, row)
        if isinstance(job, Job):
            yield job
            continue
        session.skip(job)
        if job not in artrules.PASSING_REASONS:
            session.remember(row, job)


def take_turns(*queues: Iterator[Job]) -> Iterator[Job]:
    waiting = list(queues)
    while waiting:
        for queue in list(waiting):
            job = next(queue, None)
            if job is None:
                waiting.remove(queue)
            else:
                yield job


# ------------------------------------------------------------------ drawing
def spent_today(ctx: Context) -> tuple[int, int]:
    """(pictures asked for since midnight IST, Cloudflare neurons used since 00:00 UTC, when the free day starts)."""
    now = ctx.now()
    ist, utc = ist_day_start(now), now.astimezone(UTC).replace(hour=0, minute=0, second=0, microsecond=0)
    calls = ctx.store.provider_calls_since(PROVIDER, min(ist, utc))

    def since(start: datetime) -> list[Row]:
        return [call for call in calls if (parse_iso(str(call.get("at") or "")) or now) >= start]

    drawn = sum(1 for call in since(ist) if call.get("purpose") == PURPOSE and call.get("status") in (200, None))
    return drawn, cloudflare_neurons(since(utc))


def draw(session: Session, jobs: Iterator[Job], count: int, neurons: NeuronBudget) -> Iterator[tuple[Job, bytes]]:
    """Ask for up to `count` pictures, and stop cleanly at the first reason to: no neurons left, or a model that is
    busy or set up wrongly (Stopped carries it to the summary)."""
    ctx, artist = session.ctx, session.ctx.artist
    asked = 0
    while artist is not None and asked < count:
        job = next(jobs, None)
        if job is None:
            return
        refused = artrules.prompt_problem(job.prompt, ctx.protected)
        if refused:
            session.counts["prompt_refused"] += 1
            ctx.log(f"art: a prompt was refused before it was sent ({refused})")
            continue
        if not neurons.take(job.neurons):
            raise Stopped("neuron_limit")
        job.art = {**job.art, "id": str(uuid.uuid4()), "kind": job.kind, "model": artist.model, "prompt": job.prompt,
                   "seed": artrules.seed_of(job.hint, str(job.art.get("from_source")), ist_day(ctx.now()).isoformat()),
                   "at": iso(ctx.now())}
        asked += 1
        try:
            data = artist.generate(job.prompt, image=job.image, width=SIDE, height=SIDE, seed=job.art["seed"])
        except FluxRefused as error:
            session.counts["refused_by_model"] += 1
            ctx.log(f"art: the image model refused one request ({error})")
            if job.source is not None:
                session.remember(job.source, "refused_by_model")
            continue
        except FluxSpent:
            raise Stopped("free_neurons_used_up") from None
        except FluxBroken as error:
            raise Stopped(f"image_model_off:{error}: check the Cloudflare token, model name and plan") from None
        except FluxWaiting as error:
            raise Stopped(f"image_model_waiting:{error}") from None
        yield job, data


class Stopped(RuntimeError):
    """No more drawing in this run, and why."""


def store_picture(ctx: Context, job: Job, data: bytes) -> str:
    """The drawn picture as a `new` source. Returns its id, or "" with the reason logged."""
    try:
        decoded = decode_image(data)
    except DecodeError as error:
        ctx.log(f"art: the picture that came back cannot be read ({error})")
        return ""
    sha = hashlib.sha256(data).hexdigest()
    if ctx.takedowns.match(sha256=sha, phash=phash_hex(decoded.image)):
        ctx.log("art: the picture that came back matches a takedown")
        return ""
    if ctx.store.existing_sha256([sha]):
        return ""
    original = job.source or {"site": artrules.SITE, "author": artrules.AUTHOR}
    credit = {key: original.get(key) for key in ("site", "source_url", "page_url", "author", "license")
              if original.get(key)}
    path = f"{artrules.COLLECTOR}/{sha[:2]}/{sha}.{EXTENSIONS[decoded.mime]}"
    ctx.store.upload(SOURCES_BUCKET, path, data, decoded.mime)
    row = ctx.store.insert_source({
        "sha256": sha, "storage_path": path, "mime": decoded.mime, "bytes": len(data), "width": decoded.width,
        "height": decoded.height, **credit, "collector": artrules.COLLECTOR, "topic_hint": job.hint[:120] or None,
        "prescreen": {"art": job.art}})
    return str(row["id"]) if row else ""


def remember_in(ctx: Context) -> Callable[[Row, str], None]:
    """Notes on the original (prescreen.restyled) that it was looked at, so the next run takes other pictures."""
    def remember(row: Row, result: str) -> None:
        stored = row.get("prescreen") if isinstance(row.get("prescreen"), dict) else {}
        try:
            ctx.store.update_source(row["id"], {"prescreen": {**stored, "restyled": {
                "result": result, "at": iso(ctx.now())}}})
        except StoreError as error:
            ctx.log(f"art: could not note {row['id']} ({error})")
    return remember


def why_not(ctx: Context) -> str:
    """Why nothing can be drawn at all, or ""."""
    if ctx.artist is None:
        return "no_image_model"  # no Cloudflare key, offline, or a dry run
    if ctx.ai is None:
        return "no_picture_analysis"  # a drawn picture could never be checked
    if ctx.ai.remaining("vision") <= 0:
        return "vision_budget_exhausted"
    return ""


def queues(session: Session, *, trending: bool, restyle: bool) -> Iterator[Job]:
    return take_turns(*([trend_jobs(session)] if trending else []), *([restyle_jobs(session)] if restyle else []))


def run(ctx: Context, limit: int = PER_RUN) -> dict[str, Any]:
    cfg = ctx.settings.art
    if not (cfg.restyle or cfg.trending):
        return {"skipped": "art_off"}
    blocked = why_not(ctx)
    if blocked:
        return {"skipped": blocked}
    drawn, used = spent_today(ctx)
    left = min(limit, cfg.per_day - drawn)
    if left <= 0:
        return {"skipped": "daily_cap", "drawn_today": drawn}
    neurons = NeuronBudget(cfg.neurons_per_day, used)
    session = Session(ctx, remember_in(ctx))
    stopped = ""
    try:
        for job, data in draw(session, queues(session, trending=cfg.trending, restyle=cfg.restyle), left, neurons):
            source_id = store_picture(ctx, job, data)
            session.counts[f"drawn_{job.kind}" if source_id else "unusable"] += 1
            if job.source is not None:
                session.remember(job.source, f"source:{source_id}" if source_id else "unusable")
    except Stopped as error:
        stopped = str(error)
        ctx.log(f"art: stopped for this run ({stopped})")
    return {**session.counts, "neurons_used_today": neurons.used, "neurons_left_today": neurons.remaining,
            **({"stopped": stopped} if stopped else {})}


# ------------------------------------------------------------------ samples for the owner (nothing is published)
def _look_at(ctx: Context, job: Job, data: bytes) -> tuple[Analysis | None, str]:
    """The picture analysis and what the rules say about the drawn picture, as the pipeline would."""
    if ctx.ai is None:
        return None, "not checked: no picture analysis key"
    try:
        analysis = ctx.ai.analyze([VisionInput(str(job.art["id"]), vision_jpeg(decode_image(data).image),
                                               tuple(job.hint.split())[:12])], ctx.settings.categories,
                                  ctx.protected)[0]
    except (AIError, IndexError) as error:
        return None, f"not checked: {error or type(error).__name__}"
    verdict = screen_source(analysis, ctx.protected, ctx.settings.publish, ctx.settings.categories)
    why = ",".join(verdict.reasons) or artrules.finished_problem(analysis, ctx.protected)
    return analysis, f"would be dropped: {why}" if why else "passes the picture rules"


def _sticker(ctx: Context, job: Job, data: bytes, analysis: Analysis | None) -> tuple[bytes, str]:
    """The finished sticker as create would draw it, and its caption ("" without one)."""
    art_row: Row = {"id": job.art["id"], "collector": artrules.COLLECTOR, "topic_hint": job.hint,
                    "prescreen": {"art": job.art}}
    label = str(job.art.get("label") or "")
    briefs = [TrendBrief("", label)] if label else []
    if analysis is not None:
        try:
            draft = render(ctx, art_row, analysis, Plan(("caption",)), data, briefs)[0]
            return draft.data, draft.caption.text if draft.caption else ""
        except CaptionSafetyWaiting:
            pass
    plain = render(replace(ctx, ai=None), art_row, Analysis(), Plan(("caption",)), data, [])[0]
    return plain.data, ""


def samples(ctx: Context, count: int, out: Path, kinds: Sequence[str]) -> dict[str, Any]:
    """Draw `count` pictures into `out` with an index.html to judge them by. Reads the live trends and kept-back
    pictures, writes nothing but the usage ledger, and publishes nothing. Works while settings.art is off."""
    if ctx.artist is None:
        return {"error": "no_image_model"}
    ctx = replace(ctx, settings=artrules.strict(ctx.settings))
    neurons = NeuronBudget(ctx.settings.art.neurons_per_day, spent_today(ctx)[1])
    session = Session(ctx, lambda row, result: None)
    out.mkdir(parents=True, exist_ok=True)
    made: list[dict[str, Any]] = []
    stopped = ""
    jobs = queues(session, trending=artrules.TREND in kinds, restyle=artrules.RESTYLE in kinds)
    try:
        for job, data in draw(session, jobs, max(0, min(count, SAMPLES_MAX)), neurons):
            name = f"{len(made) + 1:02d}-{job.kind}-{slugify(job.hint, 40)}"
            try:
                picture = f"{name}.{EXTENSIONS[decode_image(data).mime]}"
                (out / picture).write_bytes(data)
                analysis, check = _look_at(ctx, job, data)
                sticker, caption = _sticker(ctx, job, data, analysis)
            except (DecodeError, EncodeError) as error:
                session.counts["unusable"] += 1
                ctx.log(f"art: a sample could not be made ({error})")
                continue
            (out / f"{name}-sticker.webp").write_bytes(sticker)
            before = ""
            if job.image is not None:
                before = f"{name}-before.jpg"
                (out / before).write_bytes(job.image)
            made.append({"picture": picture, "sticker": f"{name}-sticker.webp", "before": before, "kind": job.kind,
                         "caption": caption, "check": check, "prompt": job.prompt, "neurons": job.neurons,
                         "from_source": job.art.get("from_source"),
                         "credit": (job.source or {}).get("page_url") or (job.source or {}).get("source_url")})
    except Stopped as error:
        stopped = str(error)
    (out / "samples.json").write_text(json.dumps(made, indent=2, ensure_ascii=False), encoding="utf-8")
    (out / "index.html").write_text(_page(made), encoding="utf-8")
    return {"out": str(out), "made": len(made), **session.counts, "neurons_used_today": neurons.used,
            "note": "nothing was published or queued", **({"stopped": stopped} if stopped else {})}


def _page(made: Sequence[dict[str, Any]]) -> str:
    def cell(item: dict[str, Any]) -> str:
        pictures = "".join(f'<img src="{html.escape(item[key])}" alt="{key}" class="{key}">'
                           for key in ("before", "picture", "sticker") if item[key])
        words = html.escape(f"{item['kind']}. {item['caption'] or 'No caption'}. {item['check']}.")
        return f"<figure>{pictures}<figcaption>{words}</figcaption></figure>"

    return ('<!doctype html><meta charset="utf-8"><title>AI sticker samples</title><style>body{font:15px sans-serif;'
            "margin:24px}figure{margin:0 0 24px;display:flex;gap:12px;align-items:center;flex-wrap:wrap}"
            "img{height:220px}img.sticker{height:140px;background:#0b141a;padding:16px}</style>"
            "<h1>AI sticker samples</h1><p>AI-generated. Before (restyles only), the drawing, and the sticker at chat "
            "size.</p>" + "".join(cell(item) for item in made))
