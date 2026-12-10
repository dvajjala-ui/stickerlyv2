"""Cloudflare Workers AI image generation (FLUX). No test reaches a real service: a mock transport stands in.
The restyle flow that uses this (pipeline/restyle.py) sends the generated picture back through the normal safety
pipeline; this file only covers the client: it returns image bytes, and fails safe on errors."""
from __future__ import annotations

import base64

import httpx
import pytest

from stickerworker.ai.cloudflare_image import FluxBroken, FluxClient, FluxWaiting, sticker_art_prompt

PNG = b"\x89PNG\r\n\x1a\n" + b"fake-image-bytes"


def client(handler, **kw) -> FluxClient:
    return FluxClient("ACC", "tok", transport=httpx.MockTransport(handler), **kw)


def json_image(status: int = 200) -> httpx.Response:
    return httpx.Response(status, json={"result": {"image": base64.b64encode(PNG).decode()}, "success": True})


def test_generate_returns_image_bytes_from_json_base64():
    calls = []
    c = client(lambda r: json_image(), ledger=calls.append)
    assert c.generate("a cat") == PNG
    assert calls[0]["provider"] == "cloudflare" and calls[0]["purpose"] == "image" and calls[0]["ok"] is True


def test_generate_accepts_raw_image_bytes():
    c = client(lambda r: httpx.Response(200, content=PNG, headers={"content-type": "image/png"}))
    assert c.generate("a dog") == PNG


def test_the_prompt_carries_url_and_token_shape():
    seen = {}

    def handler(r: httpx.Request) -> httpx.Response:
        seen["url"] = str(r.url)
        seen["auth"] = r.headers.get("authorization")
        return json_image()

    client(handler).generate("x")
    assert seen["url"].endswith("/ai/run/@cf/black-forest-labs/flux-2-klein-4b")
    assert seen["auth"] == "Bearer tok"


@pytest.mark.parametrize("status", [400, 401, 403, 404])
def test_bad_key_or_model_is_broken(status):
    with pytest.raises(FluxBroken):
        client(lambda r: httpx.Response(status, json={})).generate("x")


@pytest.mark.parametrize("status", [429, 500, 503])
def test_rate_limit_or_server_error_waits(status):
    with pytest.raises(FluxWaiting):
        client(lambda r: httpx.Response(status, json={})).generate("x")


def test_a_broken_answer_is_waiting_not_a_fake_image():
    with pytest.raises(FluxWaiting):
        client(lambda r: httpx.Response(200, json={"result": {}})).generate("x")


def test_per_run_cap():
    c = client(lambda r: json_image(), per_run=1)
    c.generate("x")
    with pytest.raises(FluxWaiting):
        c.generate("x")


def test_sticker_art_prompt_has_no_text_and_names_the_subject():
    p = sticker_art_prompt("a man looking shocked", ["gussa", "office"])
    assert "shocked" in p and "no text" in p and "sticker" in p.lower()
