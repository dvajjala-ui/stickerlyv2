"""Cloudflare Workers AI pictures: FLUX.2 klein 4B draws sticker art and redraws a picture (owner, 10 Dec 2026).

Read on Cloudflare's pages on 23 Dec 2026:
- https://developers.cloudflare.com/changelog/post/2026-01-15-flux-2-klein-4b-workers-ai/ : the request is multipart
  form data even with only a prompt; `prompt`, `width` and `height` (256 to 1920), `guidance`, `seed`, and up to four
  pictures to edit as `input_image_0` to `input_image_3`, each smaller than 512x512. `steps` is fixed at 4.
- https://developers.cloudflare.com/workers-ai/models/flux-2-klein-4b/ : the answer's `image` is base64; no data is
  retained; the terms are Black Forest Labs' (https://bfl.ai/legal/terms-of-service: whoever sends a picture needs
  the rights to it and the consent of anyone recognisable in it; an output is never passed off as a real photo).
- https://developers.cloudflare.com/workers-ai/platform/pricing/ : 26.05 neurons per 512x512 tile drawn and 5.37 per
  tile sent; 10,000 neurons a day are free, reset at 00:00 UTC and shared with every other model of the account.
- https://developers.cloudflare.com/workers-ai/platform/errors/ : 429 with code 3036 means the free day is used up,
  429 with 3040 that the model is busy.

The client only draws. What may be drawn, and every check of the result, is in pipeline/artrules.py and the normal
pipeline. A failure never makes up a picture:
- FluxSpent (a FluxWaiting): the free neurons are used up for today;
- FluxWaiting: busy, a timeout or a server error, try again in a later run;
- FluxRefused: this one request was refused (its words or its picture), the next one may work;
- FluxBroken: the key, the model name or the plan is wrong, off until someone fixes it.
"""
from __future__ import annotations

import base64
import binascii
import contextlib
import math
import time
from collections.abc import Callable
from dataclasses import dataclass, field
from typing import Any

import httpx

from ..imaging.decode import DecodeError, open_image, sniff_mime

PROVIDER = "cloudflare"
PURPOSE = "image"
DEFAULT_MODEL = "@cf/black-forest-labs/flux-2-klein-4b"
TIMEOUT_S = 90.0
MAX_PROMPT = 1500
TILE = 512
NEURONS_PER_OUTPUT_TILE = 26.05
NEURONS_PER_INPUT_TILE = 5.37
SIDE_RANGE = (256, 1920)
MAX_INPUT_SIDE = 511  # "all input images must be smaller than 512x512"
QUOTA_CODE = 3036
FIXABLE_CODES = frozenset({3003, 3039, 5007})  # a 400 that is about our request or model name, not this picture
REFUSAL_WORDS = ("nsfw", "flagged", "safety", "moderation", "content policy")


class FluxError(Exception):
    """No image came back."""


class FluxWaiting(FluxError):
    """Transient: busy, timeout or server error. Try again in a later run."""


class FluxSpent(FluxWaiting):
    """Today's free neurons are used up."""


class FluxRefused(FluxError):
    """This prompt or picture was refused; another one may work."""


class FluxBroken(FluxError):
    """The key, the model name, the plan or the address is wrong: off until someone fixes it."""


def _tiles(width: int, height: int) -> int:
    return math.ceil(width / TILE) * math.ceil(height / TILE)


def neurons_for(width: int, height: int, *, inputs: int = 0) -> int:
    """What one request costs, rounded up: part of a tile counts as a whole one, and an input fits in one tile."""
    return math.ceil(_tiles(width, height) * NEURONS_PER_OUTPUT_TILE + inputs * NEURONS_PER_INPUT_TILE)


def _image_bytes(response: httpx.Response) -> bytes:
    """The picture from {"result": {"image": "<base64>"}}, or from raw image bytes."""
    if response.headers.get("content-type", "").startswith("image/"):
        if not response.content:
            raise FluxWaiting("empty_image")
        return response.content
    try:
        body = response.json()
    except ValueError:
        raise FluxWaiting("answer_not_json") from None
    result = body.get("result") if isinstance(body, dict) else None
    b64 = result.get("image") if isinstance(result, dict) else None
    if not isinstance(b64, str) or not b64:
        raise FluxWaiting("no_image_in_answer")
    try:
        return base64.b64decode(b64, validate=True)
    except (binascii.Error, ValueError):
        raise FluxWaiting("image_not_base64") from None


def _error_of(response: httpx.Response) -> tuple[int | None, str]:
    """Cloudflare's own error code and message, from {"errors": [{"code": 3036, "message": "..."}]}."""
    try:
        errors = response.json().get("errors")
    except (ValueError, AttributeError):
        return None, ""
    first = errors[0] if isinstance(errors, list) and errors and isinstance(errors[0], dict) else {}
    code = first.get("code")
    return code if isinstance(code, int) else None, str(first.get("message") or "").lower()


def _failure(response: httpx.Response) -> FluxError:
    status = response.status_code
    code, message = _error_of(response)
    why = f"http_{status}" + (f":{code}" if code else "")  # never the message: it can repeat our request
    if status == 429:
        return FluxSpent(why) if code == QUOTA_CODE else FluxWaiting(why)
    if status == 413 or (status == 400 and code not in FIXABLE_CODES
                         and any(word in message for word in REFUSAL_WORDS)):
        return FluxRefused(why)
    if status in (400, 401, 403, 404, 405, 410):
        return FluxBroken(why)
    return FluxWaiting(why)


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

    def _log(self, started: float, *, status: int | None, error: str | None, neurons: int) -> None:
        """One ai_calls row. `units` is the neurons it cost: a refused call costs none, a lost answer may have."""
        if self.ledger is None:
            return
        row = {"provider": PROVIDER, "model": self.model, "key_slot": 0, "purpose": PURPOSE, "ok": status == 200,
               "status": status, "units": neurons if status in (200, None) else 0,
               "latency_ms": int((self.clock() - started) * 1000), "error": error,
               "input_tokens": None, "output_tokens": None}
        with contextlib.suppress(Exception):
            self.ledger(row)

    def generate(self, prompt: str, *, image: bytes | None = None, width: int = 1024, height: int = 1024,
                 seed: int | None = None) -> bytes:
        """One prompt, one picture; with `image` the prompt says how to redraw it ("image 0"). Raises a FluxError when
        there is no picture."""
        low, high = SIDE_RANGE
        if not prompt.strip() or not (low <= width <= high and low <= height <= high):
            raise ValueError("a prompt and sides of 256 to 1920 px are needed")
        # Every field is a form part: httpx writes the multipart body and its boundary.
        parts: dict[str, Any] = {"prompt": (None, prompt[:MAX_PROMPT]), "width": (None, str(width)),
                                 "height": (None, str(height))}
        if seed is not None:
            parts["seed"] = (None, str(seed))
        if image is not None:
            try:
                size = open_image(image).size
            except DecodeError as error:
                raise ValueError(f"the picture to redraw cannot be read ({error})") from None
            if max(size) > MAX_INPUT_SIDE:
                raise ValueError(f"the picture to redraw must be smaller than 512x512, not {size[0]}x{size[1]}")
            parts["input_image_0"] = ("image", image, sniff_mime(image) or "application/octet-stream")
        if self.calls >= self.per_run:
            raise FluxWaiting("per_run_cap")
        self.calls += 1
        neurons = neurons_for(width, height, inputs=int(image is not None))
        started = self.clock()
        try:
            response = self._http.post(self.url, files=parts, headers={"Authorization": f"Bearer {self.api_token}"})
        except httpx.HTTPError as error:
            self._log(started, status=None, error=type(error).__name__, neurons=neurons)
            raise FluxWaiting(f"network:{type(error).__name__}") from None
        if response.status_code != 200:
            failure = _failure(response)
            self._log(started, status=response.status_code, error=str(failure), neurons=neurons)
            raise failure
        self._log(started, status=200, error=None, neurons=neurons)
        return _image_bytes(response)
