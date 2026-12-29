"""Caption embeddings: the client, the embed stage, and the near-duplicate guard in create. No test reaches a real
service — the HTTP client gets a mock transport and the stage a stand-in embedder. Vectors are tiny and hand-built so
the cosine maths is checkable by eye."""
from __future__ import annotations

import httpx
import pytest

from stickerworker.ai.embeddings import (
    DEFAULT_BASE_URL,
    EmbeddingBroken,
    EmbeddingsClient,
    EmbeddingWaiting,
    cosine,
    most_similar,
)
from stickerworker.pipeline import embed as stage
from stickerworker.settings import parse_settings
from stickerworker.store.local import LocalStore

# --- cosine / most_similar ---

def test_cosine_is_one_for_identical_and_zero_for_orthogonal():
    assert cosine([1.0, 0.0], [1.0, 0.0]) == pytest.approx(1.0)
    assert cosine([1.0, 0.0], [0.0, 1.0]) == pytest.approx(0.0)
    assert cosine([1.0, 2.0], []) == 0.0  # mismatched / empty is 0, never a crash


def test_most_similar_picks_the_nearest():
    best_id, score = most_similar([1.0, 0.0], [("a", [0.9, 0.1]), ("b", [0.0, 1.0])])
    assert best_id == "a" and score > 0.9


# --- client ---

def client(handler, **kw) -> EmbeddingsClient:
    return EmbeddingsClient("key", transport=httpx.MockTransport(handler), **kw)


def vector_answer(vec=(0.1, 0.2, 0.3)):
    return httpx.Response(200, json={"data": [{"embedding": list(vec)}]})


def test_embed_returns_the_vector_and_logs():
    calls = []
    seen = {}

    def handler(r: httpx.Request) -> httpx.Response:
        seen["url"] = str(r.url)
        return vector_answer()

    c = client(handler, ledger=calls.append)
    assert c.embed("hello") == [0.1, 0.2, 0.3]
    assert seen["url"] == DEFAULT_BASE_URL + "/embeddings"
    assert calls[0]["provider"] == "gemini" and calls[0]["purpose"] == "embedding" and calls[0]["ok"] is True


@pytest.mark.parametrize("status", [400, 401, 403, 404])
def test_bad_key_or_model_is_broken(status):
    with pytest.raises(EmbeddingBroken):
        client(lambda r: httpx.Response(status, json={})).embed("x")


@pytest.mark.parametrize("status", [429, 500, 503])
def test_rate_limit_or_server_error_waits(status):
    with pytest.raises(EmbeddingWaiting):
        client(lambda r: httpx.Response(status, json={})).embed("x")


def test_a_broken_answer_is_waiting_not_a_fake_vector():
    with pytest.raises(EmbeddingWaiting):
        client(lambda r: httpx.Response(200, json={"data": []})).embed("x")


def test_per_run_cap():
    c = client(lambda r: vector_answer(), per_run=1)
    c.embed("one")
    with pytest.raises(EmbeddingWaiting):
        c.embed("two")


# --- a stand-in embedder for the stage/create tests ---

class FakeEmbedder:
    """Maps a caption to a vector by its first character, so same-first-letter captions are 'duplicates'."""
    model = "fake-embed"

    def __init__(self, answers=None):
        self.answers = answers or {}
        self.n = 0

    def embed(self, text: str) -> list[float]:
        self.n += 1
        if text in self.answers:
            return self.answers[text]
        base = ord((text.strip()[:1] or " ").lower())
        return [float(base), 1.0]


def published(store: LocalStore, sticker_id: str, caption: str, category: str = "reactions") -> None:
    store.insert_sticker({"id": sticker_id, "source_id": None, "recipe": "caption", "kind": "static",
                          "rating": "general", "category": category, "caption": caption,
                          "file_path": f"{sticker_id}.webp", "sha256": sticker_id.ljust(64, "0"),
                          "bytes": 100, "status": "published"})


# --- store methods ---

def test_store_backfill_and_read_back_roundtrips(store):
    published(store, "s1", "hello there")
    published(store, "s2", "another one")
    assert {r["id"] for r in store.stickers_missing_embedding(10)} == {"s1", "s2"}
    store.set_sticker_embedding("s1", "m", [0.5, 0.5])
    assert {r["id"] for r in store.stickers_missing_embedding(10)} == {"s2"}  # s1 now has one
    rows = store.caption_embeddings(10)
    assert rows[0]["sticker_id"] == "s1" and rows[0]["vector"] == [0.5, 0.5] and rows[0]["caption"] == "hello there"


# --- embed stage ---

def test_embed_stage_backfills_published_captions(ctx):
    published(ctx.store, "s1", "hello")
    published(ctx.store, "s2", "world")
    ctx.embedder = FakeEmbedder()
    ctx.settings = parse_settings({"embeddings": {"enabled": True, "per_day": 100}})
    summary = stage.run(ctx)
    assert summary["embedded"] == 2
    assert len(ctx.store.caption_embeddings(10)) == 2


def test_embed_stage_leaves_community_upload_captions_out(ctx):
    published(ctx.store, "editorial", "hello")
    published(ctx.store, "community", "private submitter text")
    ctx.store.update_sticker("community", {"credit": {"site": "community", "author": "creator"}})
    ctx.embedder = FakeEmbedder()
    ctx.settings = parse_settings({"embeddings": {"enabled": True, "per_day": 100}})
    assert stage.run(ctx)["embedded"] == 1
    assert [row["sticker_id"] for row in ctx.store.caption_embeddings(10)] == ["editorial"]


def test_embed_stage_is_off_without_an_embedder(ctx):
    assert stage.run(ctx) == {"skipped": "embeddings_off"}


# --- near-duplicate guard (create) ---

def test_dedupe_check_finds_a_near_duplicate(ctx):
    from stickerworker.pipeline.create import caption_embedding_check
    published(ctx.store, "s1", "good morning")
    ctx.store.set_sticker_embedding("s1", "m", [1.0, 0.0])
    ctx.embedder = FakeEmbedder({"good morning vibes": [1.0, 0.01]})
    ctx.settings = parse_settings({"embeddings": {"enabled": True, "dedupe": True, "threshold": 0.9}})
    vector, dup_id, score = caption_embedding_check(ctx, "good morning vibes", "reactions")
    assert dup_id == "s1" and score > 0.9 and vector == [1.0, 0.01]


def test_dedupe_check_is_off_by_default(ctx):
    from stickerworker.pipeline.create import caption_embedding_check
    published(ctx.store, "s1", "hello")
    ctx.store.set_sticker_embedding("s1", "m", [1.0, 0.0])
    ctx.embedder = FakeEmbedder()
    assert caption_embedding_check(ctx, "hello", "reactions") == (None, None, 0.0)


def test_dedupe_check_only_compares_within_the_same_category(ctx):
    from stickerworker.pipeline.create import caption_embedding_check
    published(ctx.store, "s1", "same words", category="animals")
    ctx.store.set_sticker_embedding("s1", "m", [1.0, 0.0])
    ctx.embedder = FakeEmbedder({"same words": [1.0, 0.0]})
    ctx.settings = parse_settings({"embeddings": {"enabled": True, "dedupe": True, "threshold": 0.9}})
    _, dup_id, _ = caption_embedding_check(ctx, "same words", "reactions")  # different category
    assert dup_id is None
