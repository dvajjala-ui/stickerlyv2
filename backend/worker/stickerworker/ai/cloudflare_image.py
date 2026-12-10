"""Cloudflare Workers AI image generation (owner, 10 Dec 2026: FLUX.2 klein for sticker art).

Turns a text prompt into a picture through Cloudflare's REST `ai/run` endpoint. Used by the restyle flow to make a
clean sticker-art version of a good-but-poor-quality moment, or to redraw a blurry meme template. The generated
picture is never published straight away: it re-enters the normal pipeline as a new source and is analysed, safety
checked and judged like any collected picture, and the owner reviews it (pipeline/restyle.py).

Account-scoped REST, the API token is the key (the same CLOUDFLARE_* secrets as the metadata fallback). The free
10,000 neurons a day are shared with metadata. Hard rules live in our own pipeline, not here: never a real person
into anything sexual, never nudity, never remove a watermark or credit; restyled stickers keep the AI-generated
label and the source credit.

Failures never fabricate an image: a rate limit, timeout or server error raises FluxWaiting (try again next run); a
wrong key, model or address raises FluxBroken (off for the run). Same split as the metadata client.
"""
from __future__ import annotations

import base64
import contextlib
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any

import httpx

PROVIDER = "cloudflare"
PURPOSE = "image"
DEFAULT_MODEL = "@cf/black-forest-labs/flux-2-klein-4b"
TIMEOUT_S = 90.0
MAX_PROMPT = 1500


class FluxError(Exception):
    """No image came back."""


class FluxWaiting(FluxError):
    """Transient: rate limit, timeout or server error. Try again in a later run."""


class FluxBroken(FluxError):
    """The key, the model name or the address is wrong: off until someone fixes it."""


def _image_bytes(response: httpx.Response) -> bytes:
    """Cloudflare returns either JSON {"result":{"image":"<base64>"}} or raw image bytes, depending on the model."""
    ctype = response.headers.get("content-type", "")
    if ctype.startswith("image/"):
        data = response.content
        if not data:
            raise FluxWaiting("empty_image")
        return data
    try:
        body = response.json()
    except ValueError:
        raise FluxWaiting("answer_not_json") from None
    result = body.get("result") if isinstance(body, dict) else None
    b64 = result.get("image") if isinstance(result, dict) else None
    if not isinstance(b64, str) or not b64:
        raise FluxWaiting("no_image_in_answer")
    try:
        return base64.b64decode(b64)
    except (ValueError, TypeError):
        raise FluxWaiting("image_not_base64") from None


@dataclass
class FluxClient:
    account_id: str = field(repr=False)
    api_token: str = field(repr=False)
    model: str = DEFAULT_MODEL
    per_run: int = 20
    ledger: Callable[[dict[str, Any]], None] | None = None
    transport: httpx.BaseTransport | None = None
    clock: Callable[[], float] = time.monotonic
    calls: int = field(default=0, init=False)

    def __post_init__(self) -> None:
        self.url = f"https://api.cloudflare.com/client/v4/accounts/{self.account_id}/ai/run/{self.model}"
        self._http = httpx.Client(timeout=TIMEOUT_S, transport=self.transport)

    def __repr__(self) -> str:  # never the token
        return f"FluxClient(model={self.model!r}, calls={self.calls})"

    def close(self) -> None:
        self._http.close()

    def _log(self, started: float, *, ok: bool, status: int | None, error: str | None) -> None:
        if self.ledger is None:
            return
        row = {"provider": PROVIDER, "model": self.model, "key_slot": 0, "purpose": PURPOSE, "ok": ok,
               "status": status, "units": 1, "latency_ms": int((self.clock() - started) * 1000), "error": error,
               "input_tokens": None, "output_tokens": None}
        with contextlib.suppress(Exception):
            self.ledger(row)

    def generate(self, prompt: str, *, steps: int = 4, extra: Mapping[str, Any] | None = None) -> bytes:
        """One prompt, one picture. Raises FluxWaiting or FluxBroken when there is no image."""
        if self.calls >= self.per_run:
            raise FluxWaiting("per_run_cap")
        self.calls += 1
        payload: dict[str, Any] = {"prompt": prompt[:MAX_PROMPT], "steps": steps}
        if extra:
            payload.update(extra)
        started = self.clock()
        try:
            response = self._http.post(self.url, json=payload, headers={"Authorization": f"Bearer {self.api_token}"})
        except httpx.HTTPError as error:
            self._log(started, ok=False, status=None, error=type(error).__name__)
            raise FluxWaiting(f"network:{type(error).__name__}") from None
        status = response.status_code
        self._log(started, ok=status == 200, status=status,
                  error=None if status == 200 else f"http_{status}")
        if status in (400, 401, 403, 404):
            raise FluxBroken(f"http_{status}")
        if status != 200:
            raise FluxWaiting(f"http_{status}")
        return _image_bytes(response)


def sticker_art_prompt(description: str, tags: Sequence[str] = ()) -> str:
    """A text-to-image prompt for a clean WhatsApp-style sticker from a picture's analysis. No real names, no text
    baked in (captions are drawn later by the pipeline), plain background so cut-out is easy."""
    subject = (description or "a funny expressive character").strip()[:300]
    hint = ", ".join(t for t in tags if isinstance(t, str) and t.strip())[:120]
    return (f"Flat vector sticker illustration of {subject}. "
            f"{('Mood: ' + hint + '. ') if hint else ''}"
            "Bold clean outline, bright flat colours, simple plain background, centered, no text, no watermark, "
            "WhatsApp sticker style, expressive and funny.")
