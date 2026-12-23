"""Candidate discovery and reviewed Wikimedia file staging via the worker CLI."""
from __future__ import annotations

import json

import httpx
import pytest
from samples import encode, photo

from stickerworker.cli import main
from stickerworker.pipeline import source_search
from stickerworker.pipeline.intake import intake_folder

TITLE = "File:Red panda.jpg"
PAGE_URL = "https://commons.wikimedia.org/wiki/File:Red_panda.jpg"
SOURCE_URL = "https://upload.wikimedia.org/wikipedia/commons/a/ab/Red_panda.jpg"


def commons_page(size, *, license_label="CC BY 4.0"):
    return {"pageid": 17, "title": TITLE, "imageinfo": [{
        "url": SOURCE_URL, "descriptionurl": PAGE_URL, "size": size, "mime": "image/jpeg",
        "extmetadata": {
            "Artist": {"value": "<a href=\"https://example.org\">A &amp; B</a>"},
            "LicenseShortName": {"value": license_label},
            "LicenseUrl": {"value": "https://creativecommons.org/licenses/by/4.0/"},
        },
    }]}


def test_source_search_lists_both_providers_and_filters_license_labels(monkeypatch, capsys):
    def handler(request):
        if request.url.host == "commons.wikimedia.org":
            assert request.url.params["gsrsearch"] == "red panda"
            return httpx.Response(200, json={"query": {"pages": [commons_page(2048),
                commons_page(2048, license_label="All rights reserved")]}})
        assert request.url.host == "api.openverse.org"
        return httpx.Response(200, json={"results": [
            {"title": "A panda", "source": "flickr", "creator": "Example photographer", "license": "by",
             "license_version": "2.0", "foreign_landing_url": "https://www.flickr.com/photos/example/123"},
        ]})

    monkeypatch.setattr(source_search, "client", lambda: httpx.Client(transport=httpx.MockTransport(handler)))
    assert main(["source-search", "red panda"]) == 0
    sources = json.loads(capsys.readouterr().out)["sources"]
    (commons,) = sources["wikimedia"]["candidates"]
    (indexed,) = sources["openverse"]["candidates"]
    assert (commons["page_url"], commons["author"], commons["license"]) == (PAGE_URL, "A & B", "CC BY 4.0")
    assert indexed["site"] == "flickr" and indexed["license"] == "BY 2.0"


def test_source_search_keeps_success_when_another_provider_is_rate_limited(monkeypatch, capsys):
    def handler(request):
        if request.url.host == "commons.wikimedia.org":
            return httpx.Response(200, json={"query": {"pages": [commons_page(2048)]}})
        return httpx.Response(429)

    monkeypatch.setattr(source_search, "client", lambda: httpx.Client(transport=httpx.MockTransport(handler)))
    assert main(["source-search", "red panda"]) == 0
    sources = json.loads(capsys.readouterr().out)["sources"]
    assert sources["wikimedia"]["candidates"] and sources["openverse"]["error"] == "HTTP 429"


def test_stage_commons_feeds_existing_intake_with_provenance(monkeypatch, capsys, store, tmp_path):
    image = encode(photo(seed=17), "JPEG")

    def handler(request):
        if request.url.host == "commons.wikimedia.org":
            assert request.url.params["titles"] == TITLE
            return httpx.Response(200, json={"query": {"pages": [commons_page(len(image))]}})
        assert str(request.url) == SOURCE_URL
        return httpx.Response(200, content=image)

    monkeypatch.setattr(source_search, "client", lambda: httpx.Client(transport=httpx.MockTransport(handler)))
    inbox = tmp_path / "inbox"
    command = ["stage-commons", TITLE, "--out", str(inbox), "--topic", "animal reactions"]
    assert main(command) == 0
    assert json.loads(capsys.readouterr().out)["source"]["bytes"] == len(image)
    assert main(command) == 2  # retry leaves the staged file intact
    assert intake_folder(store, inbox)["inserted"] == 1
    (row,) = store.rows("source_images")
    assert (row["site"], row["page_url"], row["author"]) == ("wikimedia", PAGE_URL, "A & B")
    assert row["topic_hint"] == "animal reactions" and row["license"].startswith("CC BY 4.0 https://")
    assert store.download("sources", row["storage_path"]) == image


def test_a_slow_provider_gets_one_slower_retry():
    import httpx

    from stickerworker.pipeline import source_search
    calls: list[float | None] = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(request.extensions.get("timeout", {}).get("read"))
        if len(calls) == 1:
            raise httpx.ReadTimeout("slow", request=request)
        return httpx.Response(200, json={"results": []})

    client = httpx.Client(transport=httpx.MockTransport(handler), timeout=15)
    assert source_search._json(client, "https://api.openverse.org/v1/images/", {"q": "x"}) == {"results": []}
    assert calls == [15, 35.0]


@pytest.mark.parametrize("code, busy", [("cirrussearch-too-busy-error", True), ("maxlag", True), ("badvalue", False)])
def test_an_error_answer_keeps_its_reason(code, busy):
    answer = httpx.Response(200, json={"error": {"code": code}})
    http = httpx.Client(transport=httpx.MockTransport(lambda request: answer))
    with pytest.raises(source_search.SourceSearchError, match=code) as caught:
        source_search.search_commons(http, "facepalm", "video", 5)
    assert isinstance(caught.value, source_search.SourceBusy) is busy


def test_a_second_timeout_is_a_provider_error():
    import httpx
    import pytest

    from stickerworker.pipeline import source_search

    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("slow", request=request)

    client = httpx.Client(transport=httpx.MockTransport(handler), timeout=15)
    with pytest.raises(source_search.SourceSearchError, match="ReadTimeout"):
        source_search._json(client, "https://api.openverse.org/v1/images/", {"q": "x"})
