"""Picture metadata from a cheap vision model (owner, 10 Dec 2026: use Gemini's free tier to assign metadata).

A second model looks at a collected picture and fills the fields that help search and Discover: Hinglish and English
search words, the mood and the chat situation it answers, the exact words on the picture and their script, a short
description, emoji, and a meme-template name. It also gives a second opinion on the three safety flags (explicit,
child, real person); the metadata stage keeps the stricter of the two opinions, never the looser, so this can only
tighten safety, never loosen it (pipeline/metadata.py).

Any OpenAI-compatible chat-completions endpoint works, so the model is a setting, not code. The defaults are
Google's Gemini (free tier; the free tier uses the data to improve Google's products, so never send a user's own
upload or the 18+ vault here, only collected public pictures). Three values, from CI secrets or the local `.env`,
never Git:
- GEMINI_API_KEY: the key. Without it the metadata stage does nothing.
- GEMINI_BASE_URL: default Google's OpenAI-compatible endpoint.
- GEMINI_MODEL: default a Gemini Flash-Lite model.

Failures never make up metadata: a rate limit, timeout, server error or the per-run cap raise MetadataWaiting and the
stage stops cleanly for the next run; a wrong key, model or address raises MetadataBroken so the stage turns itself
off for the run instead of failing every picture for ever (the same split as the sticker judge).
"""
from __future__ import annotations

import base64
import contextlib
import json
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any

import httpx

from ..textutil import clean_text
from .prompts import METADATA_SYSTEM

DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
DEFAULT_MODEL = "gemini-flash-lite-latest"
PROVIDER = "gemini"
CF_VISION_MODEL = "@cf/meta/llama-3.2-11b-vision-instruct"  # Cloudflare Workers AI fallback (zero data retention)
PURPOSE = "metadata"
MAX_TOKENS = 500
TIMEOUT_S = 40.0
NSFW_VALUES = ("none", "suggestive", "explicit")
# Descriptive catalog facets (owner, 20 Dec: index region, reaction and subject; keep content tags separate from
# eligibility). These label the picture for the admin catalog and never decide whether it can be published: nsfw,
# minors_likely and real_person (above) are the only safety flags the policy reads. content_labels are the mild-mature
# tones acceptable humour can carry (innuendo, romantic, flirty, strong language, savage, dark); explicit stays in nsfw.
REGIONS = ("north_india", "south_india", "east_india", "west_india", "pan_india", "global")
CONTENT_LABELS = ("innuendo", "romantic", "flirty", "profanity", "savage", "dark")


class MetadataError(Exception):
    """No metadata came back."""


class MetadataWaiting(MetadataError):
    """Try again in a later run: rate limit, timeout, server error or the per-run cap."""


class MetadataBroken(MetadataError):
    """The key, the model name or the address is wrong: the stage is off until someone fixes it."""


@dataclass(frozen=True)
class Metadata:
    """What the vision model read off one picture. Safety fields are a second opinion, merged stricter-only."""
    search_words: tuple[str, ...] = ()       # Hinglish and English words people would type to find it
    mood: tuple[str, ...] = ()
    occasion: str = ""                        # monday, salary day, exam result, diwali, ""
    situation: str = ""                       # the chat moment it answers
    text: str = ""                            # the exact words on the picture
    text_script: str = "none"                 # latin | devanagari | mixed | none
    description: str = ""
    emojis: tuple[str, ...] = ()
    template: str = ""                        # meme-template name, or ""
    reaction: str = ""                        # the one chat reaction it sends (facepalm, agree, laughing, ...)
    subject: tuple[str, ...] = ()             # who or what is shown (baby, couple, dog, actor, group, ...)
    region: str = ""                          # cultural region it reads as (one of REGIONS, or "")
    content_labels: tuple[str, ...] = ()      # mild-mature tones, descriptive only (subset of CONTENT_LABELS)
    nsfw: str = "none"                        # none | suggestive | explicit (second opinion)
    minors_likely: bool = False               # second opinion
    real_person: bool = False                 # second opinion

    def to_json(self) -> dict[str, Any]:
        return {"search_words": list(self.search_words), "mood": list(self.mood), "occasion": self.occasion,
                "situation": self.situation, "text": self.text, "text_script": self.text_script,
                "description": self.description, "emojis": list(self.emojis), "template": self.template,
                "reaction": self.reaction, "subject": list(self.subject), "region": self.region,
                "content_labels": list(self.content_labels),
                "nsfw": self.nsfw, "minors_likely": self.minors_likely, "real_person": self.real_person}


def _words(value: Any, limit: int, each: int = 40) -> tuple[str, ...]:
    if not isinstance(value, list):
        return ()
    out: list[str] = []
    for item in value:
        word = clean_text(item, each).lower() if isinstance(item, str) else ""
        if word and word not in out:
            out.append(word)
        if len(out) >= limit:
            break
    return tuple(out)


def parse_metadata(text: Any) -> Metadata:
    """Strict reading of the model's JSON. A missing or malformed answer is MetadataWaiting, never empty metadata."""
    if not isinstance(text, str):
        raise MetadataWaiting("no_answer")
    body = text.strip()
    if body.startswith("```"):
        body = body.strip("`").removeprefix("json").strip()
    start, end = body.find("{"), body.rfind("}")
    try:
        data = json.loads(body[start:end + 1]) if start >= 0 and end > start else None
    except ValueError:
        data = None
    if not isinstance(data, dict):
        raise MetadataWaiting("answer_not_json")
    nsfw = data.get("nsfw")
    script = data.get("text_script")
    region = data.get("region")
    return Metadata(
        search_words=_words(data.get("search_words"), 24),
        mood=_words(data.get("mood"), 8),
        occasion=clean_text(data.get("occasion"), 40).lower(),
        situation=clean_text(data.get("situation"), 160),
        text=clean_text(data.get("text"), 240),
        text_script=script if script in ("latin", "devanagari", "mixed", "none") else "none",
        description=clean_text(data.get("description"), 240),
        emojis=tuple(e for e in (data.get("emojis") or []) if isinstance(e, str) and e.strip())[:5],
        template=clean_text(data.get("template"), 60),
        reaction=clean_text(data.get("reaction"), 40).lower(),
        subject=_words(data.get("subject"), 4),
        region=region if region in REGIONS else "",
        content_labels=tuple(label for label in _words(data.get("content_labels"), 6) if label in CONTENT_LABELS),
        nsfw=nsfw if nsfw in NSFW_VALUES else "none",
        minors_likely=data.get("minors_likely") is True,
        real_person=data.get("real_person") is True,
    )


def messages(jpeg: bytes, context: Mapping[str, Any]) -> list[dict[str, Any]]:
    url = "data:image/jpeg;base64," + base64.b64encode(jpeg).decode("ascii")
    return [{"role": "system", "content": METADATA_SYSTEM},
            {"role": "user", "content": [
                {"type": "text", "text": json.dumps(dict(context), ensure_ascii=False)},
                {"type": "image_url", "image_url": {"url": url}}]}]


@dataclass
class MetadataClient:
    key: str = field(repr=False)
    base_url: str = DEFAULT_BASE_URL
    model: str = DEFAULT_MODEL
    provider: str = PROVIDER  # "gemini" or "cloudflare"; ai_calls.provider
    per_run: int = 60
    ledger: Callable[[dict[str, Any]], None] | None = None
    transport: httpx.BaseTransport | None = None
    clock: Callable[[], float] = time.monotonic
    calls: int = field(default=0, init=False)

    def __post_init__(self) -> None:
        self.url = self.base_url.rstrip("/") + "/chat/completions"
        self._json_mode = True
        self._http = httpx.Client(timeout=TIMEOUT_S, transport=self.transport)

    def __repr__(self) -> str:  # never the key
        return f"MetadataClient(provider={self.provider}, model={self.model!r}, calls={self.calls})"

    def close(self) -> None:
        self._http.close()

    def _log(self, started: float, *, ok: bool, status: int | None, error: str | None,
             usage: Mapping[str, Any] | None = None) -> None:
        if self.ledger is None:
            return
        usage = usage or {}
        tokens = {name: usage.get(field_) if isinstance(usage.get(field_), int) else None
                  for name, field_ in (("input_tokens", "prompt_tokens"), ("output_tokens", "completion_tokens"))}
        row = {"provider": self.provider, "model": self.model, "key_slot": 0, "purpose": PURPOSE, "ok": ok,
               "status": status, "units": 1, "latency_ms": int((self.clock() - started) * 1000), "error": error,
               **tokens}
        with contextlib.suppress(Exception):
            self.ledger(row)

    def _post(self, payload: dict[str, Any]) -> httpx.Response:
        started = self.clock()
        try:
            response = self._http.post(self.url, json=payload, headers={"Authorization": f"Bearer {self.key}"})
        except httpx.HTTPError as error:
            self._log(started, ok=False, status=None, error=type(error).__name__)
            raise MetadataWaiting(f"network:{type(error).__name__}") from None
        usage: Any = None
        if response.status_code == 200:
            with contextlib.suppress(ValueError):
                body = response.json()
                usage = body.get("usage") if isinstance(body, dict) else None
        self._log(started, ok=response.status_code == 200, status=response.status_code,
                  error=None if response.status_code == 200 else f"http_{response.status_code}",
                  usage=usage if isinstance(usage, Mapping) else None)
        return response

    def describe(self, jpeg: bytes, *, context: Mapping[str, Any] | None = None) -> Metadata:
        """One picture, one request. Raises MetadataWaiting or MetadataBroken when there is no usable answer."""
        if self.calls >= self.per_run:
            raise MetadataWaiting("per_run_cap")
        self.calls += 1
        payload: dict[str, Any] = {"model": self.model, "temperature": 0, "max_tokens": MAX_TOKENS,
                                   "messages": messages(jpeg, context or {})}
        if self._json_mode:
            payload["response_format"] = {"type": "json_object"}
        response = self._post(payload)
        if response.status_code == 400 and self._json_mode:  # not every endpoint knows response_format
            self._json_mode = False
            payload.pop("response_format")
            response = self._post(payload)
        status = response.status_code
        if status in (400, 401, 403, 404):
            raise MetadataBroken(f"http_{status}")
        if status != 200:
            raise MetadataWaiting(f"http_{status}")
        try:
            content = response.json()["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError):
            raise MetadataWaiting("answer_shape") from None
        return parse_metadata(content)


def stricter_nsfw(current: str, second: str) -> str:
    order = {v: i for i, v in enumerate(NSFW_VALUES)}
    return current if order.get(current, 0) >= order.get(second, 0) else second


def merge_into_analysis(analysis: Mapping[str, Any], meta: Metadata) -> dict[str, Any]:
    """analysis.json with meta recorded under `metadata` and its safety opinion merged stricter-only.

    Search words and emoji extend tags/emojis (deduped, capped); the safety flags only ever tighten: a looser second
    opinion is ignored, so a picture can be held or re-rated unsafe but never cleared by this stage."""
    merged = dict(analysis)
    merged["metadata"] = meta.to_json()
    tags = [*(merged.get("tags") or []), *(meta.search_words), *(meta.mood)]
    merged["tags"] = list(dict.fromkeys(t for t in tags if isinstance(t, str) and t.strip()))[:24]
    emojis = [*(merged.get("emojis") or []), *meta.emojis]
    merged["emojis"] = list(dict.fromkeys(e for e in emojis if isinstance(e, str) and e.strip()))[:5]
    if meta.template and not clean_text(merged.get("template"), 60):
        merged["template"] = meta.template
    if not clean_text(merged.get("topic"), 80) and meta.occasion:
        merged["topic"] = meta.occasion
    merged["nsfw"] = stricter_nsfw(str(merged.get("nsfw") or "none"), meta.nsfw)
    merged["minors_likely"] = bool(merged.get("minors_likely")) or meta.minors_likely
    merged["real_person"] = bool(merged.get("real_person")) or meta.real_person
    return merged


def new_tags(existing: Sequence[str], meta: Metadata, cap: int = 24) -> list[str]:
    """`existing` sticker tags plus the picture's search words and mood, deduped and capped."""
    out = [t for t in existing if isinstance(t, str) and t.strip()]
    for word in (*meta.search_words, *meta.mood):
        if word and word not in out:
            out.append(word)
    return out[:cap]


def cloudflare_client(account_id: str, api_token: str, *, model: str = CF_VISION_MODEL, per_run: int = 60,
                      ledger: Callable[[dict[str, Any]], None] | None = None,
                      transport: httpx.BaseTransport | None = None) -> MetadataClient:
    """A Cloudflare Workers AI metadata client (OpenAI-compatible endpoint), the fallback when Gemini is unavailable.
    Account-scoped base URL; the API token is the key. Logs as provider "cloudflare"."""
    base_url = f"https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1"
    return MetadataClient(api_token, base_url=base_url, model=model, provider="cloudflare",
                          per_run=per_run, ledger=ledger, transport=transport)
