"""Cloudflare Workers AI pictures (FLUX.2 klein). No test reaches the real service: a mock transport stands in.
This file covers the client only: the request it sends, what it costs, and how each failure is told apart."""
from __future__ import annotations

import base64
import io

import httpx
import pytest
from PIL import Image

from stickerworker.ai.budget import FREE_NEURONS_PER_DAY, NeuronBudget, cloudflare_neurons
from stickerworker.ai.cloudflare_image import (
    FluxBroken,
    FluxClient,
    FluxRefused,
    FluxSpent,
    FluxWaiting,
    neurons_for,
)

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


def jpeg(width: int, height: int) -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", (width, height), "red").save(buffer, "JPEG")
    return buffer.getvalue()


def test_the_request_is_multipart_even_without_a_picture_and_never_sends_steps():
    seen = {}

    def handler(r: httpx.Request) -> httpx.Response:
        seen["type"], seen["body"] = r.headers["content-type"], r.read()
        return json_image()

    client(handler).generate("a red ball", width=512, height=768, seed=7)
    assert seen["type"].startswith("multipart/form-data; boundary=")
    for name, value in (("prompt", "a red ball"), ("width", "512"), ("height", "768"), ("seed", "7")):
        assert f'name="{name}"\r\n\r\n{value}\r\n'.encode() in seen["body"]
    assert b"steps" not in seen["body"] and b"input_image" not in seen["body"]


def test_a_picture_to_redraw_is_sent_as_input_image_0():
    seen = {}

    def handler(r: httpx.Request) -> httpx.Response:
        seen["body"] = r.read()
        return json_image()

    picture = jpeg(511, 300)
    client(handler).generate("redraw image 0", image=picture)
    assert b'name="input_image_0"' in seen["body"] and b"image/jpeg" in seen["body"] and picture in seen["body"]


@pytest.mark.parametrize("bad", [{"image": jpeg(512, 100)}, {"image": b"not a picture"}, {"width": 128},
                                 {"height": 4096}])
def test_what_the_api_would_refuse_is_never_sent(bad):
    c = client(lambda r: pytest.fail("a request was sent"))
    with pytest.raises(ValueError):
        c.generate("x", **bad)
    assert c.calls == 0


def errors(status: int, code: int, message: str = "") -> httpx.Response:
    return httpx.Response(status, json={"success": False, "errors": [{"code": code, "message": message}]})


def test_the_used_up_free_day_is_told_apart_from_a_busy_model():
    with pytest.raises(FluxSpent):
        client(lambda r: errors(429, 3036)).generate("x")
    with pytest.raises(FluxWaiting) as busy:
        client(lambda r: errors(429, 3040)).generate("x")
    assert not isinstance(busy.value, FluxSpent)


def test_a_refused_picture_does_not_switch_the_model_off_and_costs_nothing():
    calls = []
    with pytest.raises(FluxRefused) as refused:
        client(lambda r: errors(400, 3030, "Input was flagged: secret words"), ledger=calls.append).generate("x")
    assert "secret" not in str(refused.value) and calls[0]["units"] == 0 and calls[0]["ok"] is False
    with pytest.raises(FluxBroken):  # the model name is wrong, whatever its message says
        client(lambda r: errors(400, 5007, "no such model; see the safety page")).generate("x")


def test_neurons_are_logged_and_a_lost_answer_counts_as_paid():
    assert neurons_for(1024, 1024) == 105 and neurons_for(1024, 1024, inputs=1) == 110
    assert neurons_for(513, 512) == 53  # part of a tile is a tile
    calls = []

    def lost(r: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("slow")

    client(lambda r: json_image(), ledger=calls.append).generate("x")
    with pytest.raises(FluxWaiting):
        client(lost, ledger=calls.append).generate("x")
    assert [(c["status"], c["units"]) for c in calls] == [(200, 105), (None, 105)]
    assert cloudflare_neurons(calls) == 210


def test_the_metadata_fallback_shares_the_same_neurons():
    rows = [{"purpose": "metadata", "status": 200, "units": 1, "input_tokens": 1_000_000, "output_tokens": 0},
            {"purpose": "metadata", "status": 200, "units": 1, "input_tokens": None, "output_tokens": None},
            {"purpose": "metadata", "status": 429, "units": 1, "input_tokens": None, "output_tokens": None}]
    assert cloudflare_neurons(rows) == 4410 + 50
    budget = NeuronBudget(50_000, used=FREE_NEURONS_PER_DAY - 100)  # never more than the free day
    assert not budget.take(101) and budget.take(100) and budget.remaining == 0


def test_the_token_is_not_in_the_repr():
    assert "tok" not in repr(client(lambda r: json_image()))
