"""The sticker judge: a cheap vision model looks at each finished sticker at chat size and says send it or keep it.

Owner, 10 Dec 2026: "out of 20 only 4-5 are good". The vision model that labels the collected picture scores a
two-panel meme with small words 8 or 9, because it sees the picture large. This judge sees the finished sticker as
small as a chat shows it (imaging/chatsize.py), so words that cannot be read and faces that are too small fail here.
It is also the chat-size check: no pixel measure told the good stickers from the bad ones on the 48 newest live
stickers (10 Dec), a model looking at the small picture does.

Any OpenAI-compatible chat-completions endpoint works, so the model can be swapped for a cheaper one without a code
change. Three environment values, all from CI secrets or the local `.env`, never from Git:
- JUDGE_API_KEY: the key. Without it there is no judge and stickers publish as before.
- JUDGE_BASE_URL: default Google's OpenAI-compatible endpoint for Gemini.
- JUDGE_MODEL: default a Gemini Flash-Lite model (about $0.1 to $0.4 for 1,000 stickers in Dec 2026, with a free
  tier). Z.ai's GLM flash vision models and OpenRouter's free Gemma models take the same request.

Failures never publish a sticker the judge has not seen while the judge is wanted: a rate limit, a timeout, a server
error or the per-run cap raise JudgeWaiting and the rest of the run waits for the next one. A wrong key, model or
address raises JudgeBroken: the judge is off for the run and the worker says so, because a typo in a secret must not
stop every sticker for ever.
"""
from __future__ import annotations

import base64
import contextlib
import json
import time
from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

import httpx

from .prompts import STICKER_JUDGE_SYSTEM

DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
DEFAULT_MODEL = "gemini-flash-lite-latest"
PURPOSE = "sticker_judge"  # ai_calls.purpose; not counted against budgets.vision_per_day (another provider)
MAX_TOKENS = 200
TIMEOUT_S = 40.0
PROBLEMS = ("several_panels", "small_text", "too_much_text", "screenshot_or_chart", "subject_too_small",
            "no_clear_feeling", "stock_photo", "caption_does_not_fit", "caption_generic", "cluttered", "other")



class JudgeError(Exception):
    """The judge gave no verdict."""


class JudgeWaiting(JudgeError):
    """Try again in a later run: rate limit, timeout, server error or the per-run cap."""


class JudgeBroken(JudgeError):
    """The key, the model name or the address is wrong: the judge is off until someone fixes it."""


@dataclass(frozen=True)
class StickerVerdict:
    send: bool
    score: int  # 0-10
    problems: tuple[str, ...] = ()


def parse_verdict(text: Any) -> StickerVerdict:
    """Strict reading of the model's answer. `send` must be a boolean and `score` a whole number 0-10; unknown
    problems are dropped. Anything else is no verdict (JudgeWaiting), never a pass."""
    if not isinstance(text, str):
        raise JudgeWaiting("no_answer")
    body = text.strip()
    if body.startswith("```"):  # some models wrap JSON in a code fence
        body = body.strip("`").removeprefix("json").strip()
    start, end = body.find("{"), body.rfind("}")
    try:
        data = json.loads(body[start:end + 1]) if start >= 0 and end > start else None
    except ValueError:
        data = None
    if not isinstance(data, dict):
        raise JudgeWaiting("answer_not_json")
    send, score = data.get("send"), data.get("score")
    if not isinstance(send, bool) or isinstance(score, bool) or not isinstance(score, (int, float)):
        raise JudgeWaiting("answer_incomplete")
    raw = data.get("problems")
    problems = tuple(dict.fromkeys(p for p in raw if isinstance(p, str) and p in PROBLEMS)) \
        if isinstance(raw, list) else ()
    return StickerVerdict(send, max(0, min(10, int(score))), problems)


def messages(tile_jpeg: bytes, *, kind: str, caption: str) -> list[dict[str, Any]]:
    data = {"sticker": "animated, three moments in order" if kind == "animated" else "still, on light and dark",
            "caption": caption[:160]}
    url = "data:image/jpeg;base64," + base64.b64encode(tile_jpeg).decode("ascii")
    return [{"role": "system", "content": STICKER_JUDGE_SYSTEM},
            {"role": "user", "content": [{"type": "text", "text": json.dumps(data, ensure_ascii=False)},
                                         {"type": "image_url", "image_url": {"url": url}}]}]


class StickerJudge:
    def __init__(self, key: str, *, base_url: str = DEFAULT_BASE_URL, model: str = DEFAULT_MODEL, per_run: int = 60,
                 ledger: Callable[[dict[str, Any]], None] | None = None,
                 transport: httpx.BaseTransport | None = None, clock: Callable[[], float] = time.monotonic) -> None:
        self._key = key
        self.url = base_url.rstrip("/") + "/chat/completions"
        self.model = model
        self.per_run = per_run
        self.calls = 0
        self._json_mode = True  # dropped for the run after a 400: not every endpoint knows response_format
        self._ledger = ledger
        self._clock = clock
        self._http = httpx.Client(timeout=TIMEOUT_S, transport=transport)

    def __repr__(self) -> str:  # never the key
        return f"StickerJudge(model={self.model!r}, calls={self.calls})"

    def _log(self, started: float, *, ok: bool, status: int | None, error: str | None,
             usage: dict[str, Any] | None = None) -> None:
        if self._ledger is None:
            return
        usage = usage or {}
        tokens = {name: usage.get(field) if isinstance(usage.get(field), int) else None
                  for name, field in (("input_tokens", "prompt_tokens"), ("output_tokens", "completion_tokens"))}
        row = {"provider": "judge", "model": self.model, "key_slot": 0, "purpose": PURPOSE, "ok": ok,
               "status": status, "units": 1, "latency_ms": int((self._clock() - started) * 1000), "error": error,
               **tokens}
        with contextlib.suppress(Exception):  # the ledger must never break a call
            self._ledger(row)

    def _post(self, payload: dict[str, Any]) -> httpx.Response:
        started = self._clock()
        try:
            response = self._http.post(self.url, json=payload, headers={"Authorization": f"Bearer {self._key}"})
        except httpx.HTTPError as error:
            self._log(started, ok=False, status=None, error=type(error).__name__)
            raise JudgeWaiting(f"network:{type(error).__name__}") from None
        usage = None
        if response.status_code == 200:
            with contextlib.suppress(ValueError):
                body = response.json()
                usage = body.get("usage") if isinstance(body, dict) else None
        self._log(started, ok=response.status_code == 200, status=response.status_code,
                  error=None if response.status_code == 200 else f"http_{response.status_code}",
                  usage=usage if isinstance(usage, dict) else None)
        return response

    def judge(self, tile_jpeg: bytes, *, kind: str = "static", caption: str = "") -> StickerVerdict:
        """One sticker, one request. Raises JudgeWaiting or JudgeBroken when there is no verdict."""
        if self.calls >= self.per_run:
            raise JudgeWaiting("per_run_cap")
        self.calls += 1
        payload: dict[str, Any] = {"model": self.model, "temperature": 0, "max_tokens": MAX_TOKENS,
                                   "messages": messages(tile_jpeg, kind=kind, caption=caption)}
        if self._json_mode:
            payload["response_format"] = {"type": "json_object"}
        response = self._post(payload)
        if response.status_code == 400 and self._json_mode:
            self._json_mode = False
            payload.pop("response_format")
            response = self._post(payload)
        status = response.status_code
        if status in (400, 401, 403, 404):
            raise JudgeBroken(f"http_{status}")
        if status != 200:
            raise JudgeWaiting(f"http_{status}")
        try:
            content = response.json()["choices"][0]["message"]["content"]
        except (ValueError, KeyError, IndexError, TypeError):
            raise JudgeWaiting("answer_shape") from None
        return parse_verdict(content)
