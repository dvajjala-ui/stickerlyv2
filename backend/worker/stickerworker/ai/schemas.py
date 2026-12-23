"""Strict JSON schemas (Groq `response_format: json_schema, strict: true`).

Strict mode requires every property to be listed in `required` and
`additionalProperties: false` on every object. Length limits are enforced in
code (analysis.normalize_*), not in the schema, to stay within the supported subset.
"""
from __future__ import annotations

from collections.abc import Sequence
from typing import Any

from .. import vocab


def strict_object(properties: dict[str, Any]) -> dict[str, Any]:
    return {"type": "object", "additionalProperties": False, "required": list(properties), "properties": properties}


def _array(items: dict[str, Any]) -> dict[str, Any]:
    return {"type": "array", "items": items}


STRING = {"type": "string"}
BOOLEAN = {"type": "boolean"}


def _enum(values: Sequence[str]) -> dict[str, Any]:
    return {"type": "string", "enum": list(values)}


def analysis_schema(categories: Sequence[str]) -> dict[str, Any]:
    item = strict_object({
        "image": {"type": "integer"},
        "kind": _enum(vocab.KINDS),
        "has_text": BOOLEAN,
        "text": STRING,
        "language": _enum(vocab.LANGUAGES),
        "category": _enum(categories),
        "topic": STRING,
        "template": STRING,
        "mood": _array(STRING),
        "tags": _array(STRING),
        "emojis": _array(STRING),
        "description": STRING,
        "reply_context": STRING,
        "nsfw": _enum(vocab.NSFW_LEVELS),
        "minors_likely": BOOLEAN,
        "real_person": BOOLEAN,
        "public_figure": STRING,
        "violence_or_gore": _enum(vocab.VIOLENCE_LEVELS),
        "hate_or_slur": BOOLEAN,
        # The prompt asks for `politics`, but strict output only returns listed fields, so until 9 Dec it was always
        # missing (read as false). policy.politics_signal and the "Never" politics setting read it.
        "politics": BOOLEAN,
        "sticker_score": {"type": "integer"},
        "best_recipe": _enum(vocab.BEST_RECIPES),
        "works_without_words": BOOLEAN,
        "crop": strict_object({k: {"type": "number"} for k in ("x", "y", "w", "h")}),
        "caption_ideas": _array(STRING),
    })
    return strict_object({"images": _array(item)})


def caption_schema() -> dict[str, Any]:
    item = strict_object({
        "setup": STRING,  # "" for a one-line caption; else the top half of a two-part joke and `text` its punchline
        "text": STRING,
        "language": _enum(vocab.CAPTION_LANGUAGES),
        "style": _enum(vocab.CAPTION_STYLES),
        "rating": _enum(vocab.RATINGS),
        "emojis": _array(STRING),
        "trend": STRING,
        "place": _enum(("top", "bottom")),
        "fit": {"type": "integer"},
    })
    return strict_object({"captions": _array(item)})


def rank_schema() -> dict[str, Any]:
    return strict_object({"order": _array({"type": "integer"}), "weak": _array({"type": "integer"})})


def pack_name_schema() -> dict[str, Any]:
    return strict_object({"coherent": BOOLEAN, "title": STRING, "description": STRING})


JUDGE_REASONS = ("ok", "sexual", "slur", "real_person", "minor", "defamation", "tragedy", "violence", "other")


def judge_schema() -> dict[str, Any]:
    item = strict_object({"index": {"type": "integer"}, "allowed": BOOLEAN, "reason": _enum(JUDGE_REASONS)})
    return strict_object({"verdicts": _array(item)})


# Technical/visual problems only: the quality judge never rates the joke, topic or taste.
QUALITY_ISSUES = ("blurry", "pixelated", "subject_cut_off", "subject_too_small", "unreadable_text", "text_cut_off",
                  "text_covers_subject", "compression_artifacts", "watermark", "mostly_empty", "other")


def quality_schema() -> dict[str, Any]:
    return strict_object({"score": {"type": "integer"}, "issues": _array(_enum(QUALITY_ISSUES))})
