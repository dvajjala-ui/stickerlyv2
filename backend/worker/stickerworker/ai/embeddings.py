"""Caption embeddings (owner, 10 Dec 2026: near-duplicate captions and "more like this").

Turns a caption into a vector through an OpenAI-compatible `/embeddings` endpoint. Default provider is Gemini, the
same key and base url as the metadata client (ai/metadata.py) — no Cloudflare, so it works while the Cloudflare token
is being sorted. The vectors are stored per sticker (store.set_sticker_embedding) and compared with cosine distance
in Python; the catalogue is small enough that no vector database is needed.

Two uses: the `embed` stage backfills a vector for every published caption, and create can refuse a new caption that
is almost the same as one already published (pipeline/create.py, behind settings.embeddings.dedupe, off by default).

Failures never fabricate a vector: a rate limit, timeout or server error raises EmbeddingWaiting (try again next run);
a wrong key, model or address raises EmbeddingBroken (off for the run). Same split as the metadata client.
"""
from __future__ import annotations

import contextlib
import math
import time
from collections.abc import Callable, Sequence
from dataclasses import dataclass, field
from typing import Any

import httpx

PROVIDER = "gemini"
PURPOSE = "embedding"
DEFAULT_MODEL = "gemini-embedding-001"  # text-embedding-004 is retired in this timeline (404)
DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
TIMEOUT_S = 30.0
MAX_CHARS = 2000


class EmbeddingError(Exception):
    """No vector came back."""


class EmbeddingWaiting(EmbeddingError):
    """Transient: rate limit, timeout or server error. Try again in a later run."""


class EmbeddingBroken(EmbeddingError):
    """The key, the model name or the address is wrong: off until someone fixes it."""


def cosine(a: Sequence[float], b: Sequence[float]) -> float:
    """Cosine similarity of two vectors, in [-1, 1]; 0 when either has no length or the lengths differ."""
    if not a or not b or len(a) != len(b):
        return 0.0
    dot = sum(x * y for x, y in zip(a, b, strict=False))
    na = math.sqrt(sum(x * x for x in a))
    nb = math.sqrt(sum(y * y for y in b))
    return dot / (na * nb) if na and nb else 0.0


def _vector(body: Any) -> list[float]:
    data = body.get("data") if isinstance(body, dict) else None
    first = data[0] if isinstance(data, list) and data else None
    vec = first.get("embedding") if isinstance(first, dict) else None
    if not isinstance(vec, list) or not vec or not all(isinstance(x, (int, float)) for x in vec):
        raise EmbeddingWaiting("no_vector_in_answer")
    return [float(x) for x in vec]


@dataclass
class EmbeddingsClient:
    key: str = field(repr=False)
    base_url: str = DEFAULT_BASE_URL
    model: str = DEFAULT_MODEL
    provider: str = PROVIDER
    per_run: int = 200
    ledger: Callable[[dict[str, Any]], None] | None = None
    transport: httpx.BaseTransport | None = None
    clock: Callable[[], float] = time.monotonic
    calls: int = field(default=0, init=False)

    def __post_init__(self) -> None:
        self.url = f"{self.base_url.rstrip('/')}/embeddings"
        self._http = httpx.Client(timeout=TIMEOUT_S, transport=self.transport)

    def __repr__(self) -> str:  # never the key
        return f"EmbeddingsClient(provider={self.provider!r}, model={self.model!r}, calls={self.calls})"

    def close(self) -> None:
        self._http.close()

    def _log(self, started: float, *, ok: bool, status: int | None, error: str | None) -> None:
        if self.ledger is None:
            return
        row = {"provider": self.provider, "model": self.model, "key_slot": 0, "purpose": PURPOSE, "ok": ok,
               "status": status, "units": 1, "latency_ms": int((self.clock() - started) * 1000), "error": error,
               "input_tokens": None, "output_tokens": None}
        with contextlib.suppress(Exception):
            self.ledger(row)

    def embed(self, text: str) -> list[float]:
        """One caption, one vector. Raises EmbeddingWaiting or EmbeddingBroken when there is no vector."""
        if self.calls >= self.per_run:
            raise EmbeddingWaiting("per_run_cap")
        self.calls += 1
        started = self.clock()
        payload = {"model": self.model, "input": (text or "").strip()[:MAX_CHARS] or " "}
        try:
            response = self._http.post(self.url, json=payload, headers={"Authorization": f"Bearer {self.key}"})
        except httpx.HTTPError as error:
            self._log(started, ok=False, status=None, error=type(error).__name__)
            raise EmbeddingWaiting(f"network:{type(error).__name__}") from None
        status = response.status_code
        self._log(started, ok=status == 200, status=status, error=None if status == 200 else f"http_{status}")
        if status in (400, 401, 403, 404):
            raise EmbeddingBroken(f"http_{status}")
        if status != 200:
            raise EmbeddingWaiting(f"http_{status}")
        try:
            body = response.json()
        except ValueError:
            raise EmbeddingWaiting("answer_not_json") from None
        return _vector(body)


def most_similar(vector: Sequence[float],
                 others: Sequence[tuple[str, Sequence[float]]]) -> tuple[str | None, float]:
    """The (id, score) of the nearest vector in `others`, or (None, 0.0) when there are none."""
    best_id, best = None, 0.0
    for other_id, other in others:
        score = cosine(vector, other)
        if score > best:
            best_id, best = other_id, score
    return best_id, best
