"""Quality scoring between `create` and Discover. The local score records and never holds; the sticker judge can.

Every finished sticker gets a local 0-100 score (imaging/quality.py), including a near-duplicate check
against existing stickers' visible-area pHash, and the score, reasons and signals are stored with it.
Owner decision 2026-12-09: no review rounds, so the gate never parks a sticker (`held` is no longer made).
With settings.quality_gate.enabled, a sticker scoring below `min_score` is only counted
(`quality_below_min` in the run summary). A render that looks like another source's sticker is recorded
the same way (reason `near_duplicate`). Since 24 Dec 2026 it is not published when that sticker is live, of the same
kind and lane, and the two really are the same, picture and words (`already_live`,
settings.quality_gate.refuse_duplicates).

The optional vision judge (settings.quality_gate.vision_judge, off by default) only sees stickers whose
local score is within `judge_band` of the threshold and that have no hard problem. Each call is one image
of budgets.vision_per_day. When the budget is spent, or the provider fails, the judge stops for the rest of
the run and the local score is recorded.

The sticker judge (10 Dec 2026, ai/sticker_judge.py, only with JUDGE_API_KEY) is a different thing: it looks at the
finished sticker at chat size and answers "would you send this?". With settings.quality_gate.sticker_judge =
"enforce" a sticker it would not send is not published (its source is kept with its analysis); "record" stores the
verdict only. While it cannot answer (rate limit, per-run cap) nothing it should have seen is published: the rest of
the run waits for the next one. A wrong key or model switches it off for the run, and the run summary says so.
"""
from __future__ import annotations

import hashlib
from collections import Counter
from collections.abc import Sequence
from dataclasses import replace
from typing import Any

from PIL import Image

from ..ai.base import AIError, AIUnavailable, QualityInput
from ..ai.budget import BudgetExhausted
from ..ai.sticker_judge import JudgeBroken, JudgeWaiting
from ..imaging.chatsize import chat_sheet
from ..imaging.decode import vision_jpeg
from ..imaging.quality import Box4, ChatFacts, QualityReport, decode_frames, render_phash, score_image, with_judge
from ..imaging.samepicture import compare
from ..store.base import STICKERS_BUCKET, StoreError
from .context import Context
from .fingerprints import RENDER_NEAR_DUPLICATE, nearest
from .selection import text_overlap
from .twins import finished

FINGERPRINT_WINDOW = 5000
JUDGE_BACKGROUND = (128, 128, 128)  # mid-grey shows both the white outline and the black caption stroke
SAME_WORDS = 0.6  # overlap of two captions from which they are the same line
SAME_STICKER = 0.8  # when settings.screening.same_picture is off
DUPLICATE_STATUSES = ("published", "draft")  # older held or rejected stickers never block a better copy


class QualityGate:
    def __init__(self, ctx: Context, known: Sequence[tuple[str, str, str | None]] | None = None) -> None:
        self.ctx = ctx
        self.settings = ctx.settings.quality
        rows = known if known is not None else ctx.store.render_fingerprints(FINGERPRINT_WINDOW)
        self.known: list[tuple[str, str, str | None]] = list(rows)  # (sticker id, render pHash, source id)
        self.counts: Counter[str] = Counter()
        self.judge_stopped = ""
        self.sticker_judge_waiting = ""  # why the sticker judge cannot answer in this run ("" while it can)
        self.caption_judge_down = ""  # why the caption safety judge is out for this run (create.py sets it)
        self.sticker_judge_broken = ""  # why it is switched off for this run (wrong key, model or address)

    # ------------------------------------------------------------ scoring
    def check(self, data: bytes, *, kind: str, source_id: str | None, caption_box: Box4 | None = None,
              caption: str = "", hints: Sequence[str] = (), caption_boxes: Sequence[Box4] = (),
              facts: ChatFacts | None = None, editorial: bool = True) -> QualityReport:
        """Score one validated sticker that is about to publish (rejected variants never reach the gate).
        `caption_boxes`: every caption box, top first (a two-part joke has two); `caption_box` is one of them.
        Community uploads get local scoring only; their safety check has already run."""
        try:
            image, durations = decode_frames(data)
            phash = render_phash(image)
            others = [(sid, ph) for sid, ph, src in self.known if source_id is None or src != source_id]
            duplicate = nearest(phash, others, limit=RENDER_NEAR_DUPLICATE)
            report = score_image(image, caption_box=caption_box, durations=durations, duplicate=duplicate,
                                 phash=phash, caption_boxes=caption_boxes, facts=facts)
        except (OSError, ValueError, ArithmeticError) as error:
            self.ctx.log(f"quality: check failed ({type(error).__name__}); score 0 is recorded")
            report = QualityReport(0, ("quality_check_failed",), {"error": type(error).__name__}, 0, 0)
            self._count(report)
            return report
        if editorial:
            if self._judge_wanted(report):
                report = self._judge(report, image, data, kind=kind, caption=caption, hints=hints)
            report = self._ask_sticker_judge(report, data, kind=kind, caption=caption)
        self._count(report)
        return report

    # ------------------------------------------------------------ the sticker judge
    @property
    def _sticker_judge_on(self) -> bool:
        return (self.ctx.judge is not None and self.settings.sticker_judge != "off"
                and not self.sticker_judge_broken)

    @property
    def waiting(self) -> bool:
        """True when stickers must wait for a later run: the judge decides what publishes and cannot answer now."""
        return (self._sticker_judge_on and self.settings.sticker_judge == "enforce"
                and bool(self.sticker_judge_waiting))

    def _ask_sticker_judge(self, report: QualityReport, data: bytes, *, kind: str, caption: str) -> QualityReport:
        judge = self.ctx.judge
        if judge is None or not self._sticker_judge_on:
            return report
        if not self.sticker_judge_waiting:
            try:
                verdict = judge.judge(chat_sheet(data), kind=kind, caption=caption)
            except JudgeBroken as error:
                self.sticker_judge_broken = str(error)
                self.ctx.log(f"quality: the sticker judge is OFF for this run ({error}): check JUDGE_API_KEY, "
                             "JUDGE_MODEL and JUDGE_BASE_URL. Stickers publish without it.")
                return report
            except (JudgeWaiting, OSError, ValueError) as error:
                self.sticker_judge_waiting = str(error) or type(error).__name__
                self.ctx.log(f"quality: the sticker judge cannot answer ({self.sticker_judge_waiting}); "
                             "the rest of this run waits for the next one")
            else:
                passed = verdict.send and verdict.score >= self.settings.judge_min_score
                self.counts["sticker_judged"] += 1
                if not passed:
                    self.counts["sticker_judge_no"] += 1
                seen = {"send": verdict.send, "score": verdict.score, "problems": list(verdict.problems),
                        "passed": passed, "model": judge.model}
                return replace(report, signals={**report.signals, "sticker_judge": seen})
        return replace(report, signals={**report.signals, "sticker_judge": {"waiting": self.sticker_judge_waiting}})

    def held_by_judge(self, report: QualityReport) -> str:
        """"" when the sticker may publish; "wait" when the judge must see it in a later run; otherwise the reason it
        is kept back ("judge_small_text"). Only "enforce" ever holds."""
        seen = report.signals.get("sticker_judge")
        if self.settings.sticker_judge != "enforce" or not isinstance(seen, dict):
            return ""
        if "waiting" in seen:
            return "wait"
        if seen.get("passed") is not False:
            return ""
        problems = seen.get("problems") or []
        return "judge_" + (problems[0] if problems else "low_score")

    def already_live(self, report: QualityReport, data: bytes, *, kind: str, rating: str, caption: str) -> bool:
        """Is the sticker this one looks like (`near_duplicate`) live and the same, picture and words? A still and a
        moving one, the general and the 18+ lane, and two jokes on one picture are never the same."""
        other_id = report.signals.get("duplicate_of")
        if not self.settings.refuse_duplicates or not other_id:
            return False
        try:
            other = next(iter(self.ctx.store.stickers_by_id([other_id])), None)
            if (other is None or other.get("status") != "published" or other.get("kind") != kind
                    or other.get("rating") != rating):
                return False
            words = str(other.get("caption") or "")
            if (words.strip() or caption.strip()) and text_overlap(caption, words) < SAME_WORDS:
                return False
            match = compare(finished(data), finished(self.ctx.store.download(STICKERS_BUCKET, other["file_path"])))
        except (StoreError, OSError, ValueError) as error:
            self.ctx.log(f"quality: could not compare with {other_id} ({type(error).__name__}); it publishes")
            return False
        if not match.same(self.ctx.settings.screening.same_picture or SAME_STICKER):
            return False
        self.counts["same_as_live"] += 1
        return True

    def _count(self, report: QualityReport) -> None:
        if self.settings.enabled and report.score < self.settings.min_score:
            self.counts["below_min"] += 1

    def _judge_wanted(self, report: QualityReport) -> bool:
        gate = self.settings
        return (gate.enabled and gate.vision_judge and not report.capped
                and gate.min_score - gate.judge_band <= report.score < gate.min_score + gate.judge_band)

    def _skip(self, report: QualityReport, why: str) -> QualityReport:
        self.counts["judge_skipped"] += 1
        return replace(report, signals={**report.signals, "judge": {"skipped": why}})

    def _judge(self, report: QualityReport, image: Image.Image, data: bytes, *, kind: str, caption: str,
               hints: Sequence[str]) -> QualityReport:
        ai = self.ctx.ai
        if not self.judge_stopped:
            if ai is None or not callable(getattr(ai, "judge_quality", None)):
                self.judge_stopped = "no_ai_provider"
            elif ai.remaining("vision") <= 0:
                self.judge_stopped = "vision_budget_exhausted"
        if self.judge_stopped or ai is None:
            return self._skip(report, self.judge_stopped)
        item = QualityInput(hashlib.sha256(data).hexdigest()[:16],
                            vision_jpeg(image, max_side=512, quality=85, background=JUDGE_BACKGROUND),
                            kind, caption, tuple(hints))
        try:
            verdict = ai.judge_quality(item)
        except AIError as error:
            self.judge_stopped = ("vision_budget_exhausted" if isinstance(error, BudgetExhausted)
                                  else "ai_unavailable" if isinstance(error, AIUnavailable) else "judge_error")
            self.ctx.log(f"quality: vision judge stopped for this run ({error}); local scores decide")
            return self._skip(report, self.judge_stopped)
        self.counts["judged"] += 1
        return with_judge(report, verdict.score, verdict.issues)

    # ------------------------------------------------------------ bookkeeping
    def remember(self, sticker_id: str, report: QualityReport, source_id: str | None, status: str) -> None:
        """Stickers made in this run count as existing for the near-duplicate check."""
        if status in DUPLICATE_STATUSES and report.render_phash:
            self.known.insert(0, (sticker_id, report.render_phash, source_id))

    def summary(self) -> dict[str, Any]:
        out: dict[str, Any] = {f"quality_{key}": value for key, value in self.counts.items() if value}
        if self.judge_stopped:
            out["quality_judge_stopped"] = self.judge_stopped
        if self.sticker_judge_waiting:
            out["sticker_judge_waiting"] = self.sticker_judge_waiting
        if self.caption_judge_down:
            out["caption_judge_down"] = self.caption_judge_down
        if self.sticker_judge_broken:
            out["sticker_judge_broken"] = self.sticker_judge_broken
        return out
