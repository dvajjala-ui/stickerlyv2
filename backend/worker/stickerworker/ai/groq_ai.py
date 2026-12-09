"""AI protocol implemented on Groq: vision analysis, captions, caption judge, pack names."""
from __future__ import annotations

import json
from collections.abc import Sequence
from typing import Any

from .. import vocab
from ..analysis import Analysis, Caption, InvalidAnalysis, normalize_batch, normalize_caption
from ..config import Env
from ..textutil import clean_text, strip_emoji
from . import prompts, schemas
from .base import (
    AIInvalid,
    CaptionRequest,
    PackName,
    PackNameRequest,
    QualityInput,
    QualityVerdict,
    Ranking,
    VisionInput,
    ranking_from,
)
from .groq import IMAGE_TOKENS, ChatResult, GroqClient, GroqError, InvalidResponse, RequestTooLarge, SchemaRejected


def _reasoning(value: str) -> dict[str, Any]:
    return {"reasoning_effort": value} if value else {}


def parse_quality_verdict(content: Any) -> QualityVerdict:
    """Strict reading of the quality judge's answer: an integer score 0-10 is required; unknown issues are dropped."""
    score = content.get("score") if isinstance(content, dict) else None
    if isinstance(score, float) and score.is_integer():
        score = int(score)
    if isinstance(score, bool) or not isinstance(score, int):
        raise AIInvalid("quality_score_missing")
    raw = content.get("issues")
    issues = [str(i).strip().lower() for i in raw] if isinstance(raw, list) else []
    known = tuple(dict.fromkeys(i for i in issues if i in schemas.QUALITY_ISSUES))
    return QualityVerdict(max(0, min(10, score)), known)


def _inline(messages: list[dict[str, Any]], schema: dict[str, Any]) -> list[dict[str, Any]]:
    """json_object fallback: put the schema into the system prompt instead of response_format."""
    first = dict(messages[0])
    first["content"] = f"{first['content']}\nThe JSON must match this JSON schema exactly:\n" \
                       f"{json.dumps(schema, separators=(',', ':'))}"
    return [first, *messages[1:]]


# The safety model allows 2000 tokens a minute on this account (x-ratelimit-limit-tokens, 9 Dec 2026). Groq answers
# HTTP 413 when its own estimate of a request passes that, and the estimate counts most of max_completion_tokens: a
# probe got 413 for 1042 input tokens at 1500 ("Requested 2042") but 200 for 722, 882 and 1202, and 200 for 1042 at
# 1000. Live judge inputs of about 500 tokens at 1500 sit at that edge: 413 on 3 of 130 calls, and the run of 9 Dec
# 09:16 IST published two stickers with the judge unavailable. The room stays 1500, since the judge reasons longer on
# hard lines (live answers reached 752 tokens; a probe's line about leaving through a window ran out at 1000), and a
# 413, which consumes nothing, is sent again once with 1000.
JUDGE_MAX_TOKENS = 1500
JUDGE_RETRY_TOKENS = 1000


class GroqAI:
    provider = "groq"

    def __init__(self, client: GroqClient, env: Env) -> None:
        self.client = client
        self.env = env
        self._judge_plain = False

    def remaining(self, kind: str) -> int:
        return self.client.budget.remaining(kind)

    def images_per_request(self) -> int:
        """Largest batch whose image tokens + prompt + output fit one minute of TPM."""
        per_image = IMAGE_TOKENS + prompts.PER_IMAGE_OUTPUT
        fit = (self.env.vision_tpm - prompts.PROMPT_OVERHEAD - 150) // per_image
        return max(1, min(self.env.vision_batch, fit))

    def _structured(self, *, purpose: str, model: str, messages: list[dict[str, Any]], schema: dict[str, Any],
                    name: str, kind: str, units: int, max_tokens: int, temperature: float,
                    reasoning: str, validate: Any = None) -> ChatResult:
        common = dict(purpose=purpose, model=model, kind=kind, units=units, max_tokens=max_tokens,
                      temperature=temperature, extra=_reasoning(reasoning), validate=validate)
        try:
            return self.client.chat_json(messages=messages, schema=schema, schema_name=name, **common)
        except SchemaRejected:
            # The model rejects response_format=json_schema outright: ask for a plain JSON object instead.
            return self.client.chat_json(messages=_inline(messages, schema), schema=None, **common)
        except InvalidResponse as error:
            # The model accepted the strict schema but produced JSON the grammar rejected (common on vision
            # models like qwen). Retry once in json_object mode with the schema inlined in the prompt, which the
            # same model usually satisfies. Other invalid responses (truncation, refusal) are not retried here.
            if error.code != "json_validate_failed":
                raise
            # The failed strict attempt already consumed its budget units (HTTP 200-style accounting); refund them
            # so this retry of the *same* image(s) costs one unit, not two, against the daily cap.
            self.client.budget.refund(kind, units)
            return self.client.chat_json(messages=_inline(messages, schema), schema=None, **common)

    def analyze(self, items: Sequence[VisionInput], categories: Sequence[str],
                protected: Sequence[str]) -> list[Analysis]:
        result = self._structured(
            purpose="analyze", model=self.env.vision_model, name="sticker_analysis",
            messages=prompts.analyze_messages(items, categories, protected),
            schema=schemas.analysis_schema(categories), kind="vision", units=len(items),
            max_tokens=prompts.vision_max_tokens(len(items)), temperature=0.2, reasoning=self.env.vision_reasoning,
            validate=lambda content: normalize_batch(content, categories, len(items)))
        try:
            return normalize_batch(result.content, categories, len(items))
        except InvalidAnalysis as error:
            raise AIInvalid(f"analysis_invalid:{error}") from None

    def write_captions(self, request: CaptionRequest) -> list[Caption]:
        result = self._structured(
            purpose="caption", model=self.env.text_model, name="sticker_captions",
            messages=prompts.caption_messages(request), schema=schemas.caption_schema(), kind="text", units=1,
            max_tokens=1400, temperature=0.8, reasoning=self.env.text_reasoning)
        raw = result.content.get("captions")
        if not isinstance(raw, list):
            raise AIInvalid("captions_missing")
        captions = [c for c in (normalize_caption(item) for item in raw[:8]) if c is not None]
        if raw and not captions:
            raise AIInvalid("captions_invalid")
        return captions

    def judge_captions(self, analysis: Analysis, captions: Sequence[Caption]) -> list[bool]:
        if not captions:
            return []
        if not self.env.safety_model:
            return [True] * len(captions)  # judge disabled by configuration
        common = dict(purpose="judge", model=self.env.safety_model, kind="text", units=1, max_tokens=JUDGE_MAX_TOKENS,
                      temperature=0.0, messages=prompts.judge_messages(analysis, captions))
        try:
            result = self.client.chat_json(json_mode=not self._judge_plain, **common)
        except InvalidResponse as error:
            # json_validate_failed is billed like an HTTP-200 call, so chat_json did not refund it. Refund here so
            # the plain retry of the same captions costs one unit, not two (P14). Other invalid responses propagate.
            if error.code != "json_validate_failed" or self._judge_plain:
                raise
            self.client.budget.refund("text", 1)
            self._judge_plain = True
            result = self.client.chat_json(json_mode=False, **common)
        except RequestTooLarge:
            result = self.client.chat_json(json_mode=not self._judge_plain,
                                           **{**common, "max_tokens": JUDGE_RETRY_TOKENS})
        except GroqError as error:
            if error.status != 400 or self._judge_plain:
                raise
            self._judge_plain = True  # model rejects response_format: plain JSON; chat_json already refunded this
            result = self.client.chat_json(json_mode=False, **common)
        verdicts = result.content.get("verdicts")
        allowed: dict[int, bool] = {}
        if isinstance(verdicts, list):
            for verdict in verdicts:
                if isinstance(verdict, dict) and isinstance(verdict.get("index"), int):
                    allowed[verdict["index"]] = verdict.get("allowed") is True
        return [allowed.get(i, False) for i in range(len(captions))]  # missing verdict = not allowed

    def judge_quality(self, item: QualityInput) -> QualityVerdict:
        """One sticker per call, so each ledger row is exactly one image of budgets.vision_per_day."""
        result = self._structured(
            purpose=vocab.QUALITY_PURPOSE, model=self.env.vision_model, name="sticker_quality",
            messages=prompts.quality_messages(item), schema=schemas.quality_schema(), kind="vision", units=1,
            max_tokens=prompts.QUALITY_MAX_TOKENS, temperature=0.0, reasoning=self.env.vision_reasoning)
        return parse_quality_verdict(result.content)

    def rank_captions(self, analysis: Analysis, captions: Sequence[Caption]) -> Ranking:
        result = self._structured(
            purpose="rank", model=self.env.text_model, name="caption_ranking",
            messages=prompts.rank_messages(analysis, captions), schema=schemas.rank_schema(), kind="text", units=1,
            max_tokens=1000, temperature=0.2, reasoning=self.env.text_reasoning)
        ranking = ranking_from(result.content, len(captions))
        if ranking is None:
            raise AIInvalid("ranking_invalid")
        return ranking

    def name_pack(self, request: PackNameRequest) -> PackName:
        result = self._structured(
            purpose="pack_title", model=self.env.small_text_model, name="pack_name",
            messages=prompts.pack_messages(request), schema=schemas.pack_name_schema(), kind="text", units=1,
            max_tokens=600, temperature=0.9, reasoning=self.env.text_reasoning)
        if result.content.get("coherent") is False:  # members share no one situation: keep our own title
            return PackName("", "", coherent=False)
        title = clean_text(strip_emoji(clean_text(result.content.get("title"), 80)).strip("\"'“”"), 40)
        description = clean_text(strip_emoji(clean_text(result.content.get("description"), 200)), 120)
        if not title:
            raise AIInvalid("pack_title_missing")
        return PackName(title, description)
