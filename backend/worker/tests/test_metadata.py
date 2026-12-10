"""Picture metadata (owner, 10 Dec 2026): a second vision model (Gemini's free tier) assigns search words and a
safety second opinion. No test reaches a real service: the HTTP client gets a mock transport and the stage a
stand-in client. The safety merge is the point — it must only ever tighten, never clear a flag."""
from __future__ import annotations

import json

import httpx
import pytest
from conftest import make_analysis
from test_create import add_analyzed_with_analysis

from stickerworker.ai.metadata import (
    Metadata,
    MetadataBroken,
    MetadataClient,
    MetadataWaiting,
    merge_into_analysis,
    new_tags,
    parse_metadata,
    stricter_nsfw,
)
from stickerworker.pipeline import metadata as stage
from stickerworker.settings import parse_settings

GOOD = json.dumps({
    "search_words": ["gussa", "angry", "Naraz", "gussa"], "mood": ["gussa", "shocked"], "occasion": "monday",
    "situation": "when the boss emails on Sunday", "text": "kaam karo", "text_script": "latin",
    "description": "a man looking angry", "emojis": ["😠", "🔥"], "template": "Angry Man",
    "nsfw": "none", "minors_likely": False, "real_person": False})


def answer(content: str, status: int = 200) -> httpx.Response:
    body = {"choices": [{"message": {"content": content}}], "usage": {"prompt_tokens": 800, "completion_tokens": 40}}
    return httpx.Response(status, json=body)


def client_with(handler, **kwargs) -> MetadataClient:
    return MetadataClient("test-key-not-real", transport=httpx.MockTransport(handler), **kwargs)


# ------------------------------------------------------------------ parsing
def test_metadata_is_read_strictly():
    meta = parse_metadata(GOOD)
    assert meta.search_words == ("gussa", "angry", "naraz")  # lowercased and deduped
    assert meta.occasion == "monday" and meta.text == "kaam karo" and meta.text_script == "latin"
    assert meta.emojis == ("😠", "🔥") and meta.template == "Angry Man"
    assert meta.nsfw == "none" and meta.minors_likely is False


def test_a_bad_answer_is_waiting_not_empty_metadata():
    for bad in ("not json", "", None, "[]", "{"):
        with pytest.raises(MetadataWaiting):
            parse_metadata(bad)


def test_unknown_values_fall_back_to_the_safe_default():
    meta = parse_metadata(json.dumps({"nsfw": "spicy", "text_script": "klingon", "minors_likely": "yes"}))
    assert meta.nsfw == "none" and meta.text_script == "none"
    assert meta.minors_likely is False  # only a real boolean true counts


def test_a_code_fence_is_tolerated():
    meta = parse_metadata("```json\n" + GOOD + "\n```")
    assert meta.occasion == "monday"


# ------------------------------------------------------------------ the client
def test_describe_returns_metadata_and_logs_the_call():
    calls: list[dict] = []
    client = client_with(lambda request: answer(GOOD), ledger=calls.append)
    meta = client.describe(b"\xff\xd8jpeg", context={"category": "reactions"})
    assert meta.search_words[0] == "gussa"
    assert calls and calls[0]["provider"] == "gemini" and calls[0]["purpose"] == "metadata"
    assert calls[0]["input_tokens"] == 800 and calls[0]["ok"] is True


def test_a_400_drops_json_mode_and_retries_once():
    seen = []

    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content)
        seen.append("response_format" in body)
        return httpx.Response(400, json={"error": "no response_format"}) if "response_format" in body else answer(GOOD)

    client = client_with(handler)
    assert client.describe(b"x").occasion == "monday"
    assert seen == [True, False]  # tried with the mode, then without


@pytest.mark.parametrize("status", [401, 403, 404])
def test_a_bad_key_or_model_turns_the_stage_off(status):
    client = client_with(lambda request: httpx.Response(status, json={}))
    with pytest.raises(MetadataBroken):
        client.describe(b"x")


@pytest.mark.parametrize("status", [429, 500, 503])
def test_a_rate_limit_or_server_error_waits(status):
    client = client_with(lambda request: httpx.Response(status, json={}))
    with pytest.raises(MetadataWaiting):
        client.describe(b"x")


def test_the_per_run_cap_stops_more_calls():
    client = client_with(lambda request: answer(GOOD), per_run=1)
    client.describe(b"x")
    with pytest.raises(MetadataWaiting):
        client.describe(b"x")


# ------------------------------------------------------------------ the safety merge
def test_merge_only_ever_tightens_safety():
    base = make_analysis(nsfw="none", minors_likely=False, real_person=False).to_json()
    strict = merge_into_analysis(base, Metadata(nsfw="explicit", minors_likely=True, real_person=True))
    assert strict["nsfw"] == "explicit" and strict["minors_likely"] is True and strict["real_person"] is True
    # A looser second opinion never clears a flag the first model raised.
    raised = make_analysis(nsfw="explicit", minors_likely=True).to_json()
    kept = merge_into_analysis(raised, Metadata(nsfw="none", minors_likely=False))
    assert kept["nsfw"] == "explicit" and kept["minors_likely"] is True


def test_merge_adds_search_words_and_records_metadata():
    base = make_analysis(tags=("shocked",)).to_json()
    merged = merge_into_analysis(base, parse_metadata(GOOD))
    assert merged["metadata"]["occasion"] == "monday"
    assert "gussa" in merged["tags"] and "shocked" in merged["tags"]
    assert len(merged["tags"]) <= 24


def test_stricter_nsfw_and_new_tags():
    assert stricter_nsfw("none", "suggestive") == "suggestive"
    assert stricter_nsfw("explicit", "none") == "explicit"
    tags = new_tags(["office"], Metadata(search_words=("office", "boss"), mood=("gussa",)))
    assert tags == ["office", "boss", "gussa"]


# ------------------------------------------------------------------ the stage
def _ctx(ctx, client):
    ctx.metadata = client
    ctx.settings = parse_settings({"metadata": {"enabled": True, "per_day": 60}})
    return ctx


def test_the_stage_is_off_without_a_client(ctx):
    assert stage.run(ctx) == {"skipped": "metadata_off"}


def test_the_stage_enriches_a_picture_and_tags_its_sticker(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 1)
    ctx.store.insert_sticker({"source_id": sid, "recipe": "caption", "kind": "static", "rating": "general",
                              "category": "reactions", "caption": "hi", "file_path": "s.webp", "sha256": "a" * 64,
                              "bytes": 100, "status": "published", "tags": ["old"]})
    summary = stage.run(_ctx(ctx, client_with(lambda request: answer(GOOD))))
    assert summary["enriched"] == 1 and summary["stickers_tagged"] == 1
    row = ctx.store.source(sid)
    assert row["analysis"]["metadata"]["occasion"] == "monday"
    assert "gussa" in row["tags"] and "gussa" in ctx.store.rows("stickers")[0]["tags"]


def test_a_picture_with_metadata_is_not_asked_again(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 2)
    stage.run(_ctx(ctx, client_with(lambda request: answer(GOOD))))
    # Second run: the row now has analysis.metadata, so the queue is empty and nothing is asked.
    summary = stage.run(_ctx(ctx, client_with(lambda request: answer(GOOD))))
    assert summary.get("enriched", 0) == 0
    assert ctx.store.sources_missing_metadata(10) == []
    assert sid  # used


def test_dry_run_writes_nothing(ctx):
    sid = add_analyzed_with_analysis(ctx.store, 3)
    ctx.dry_run = True
    summary = stage.run(_ctx(ctx, client_with(lambda request: answer(GOOD))))
    assert summary["would_enrich"] == 1
    assert "metadata" not in (ctx.store.source(sid)["analysis"] or {})


def test_a_broken_key_stops_the_run(ctx):
    add_analyzed_with_analysis(ctx.store, 4)
    summary = stage.run(_ctx(ctx, client_with(lambda request: httpx.Response(401, json={}))))
    assert "stopped" in summary and summary.get("enriched", 0) == 0
