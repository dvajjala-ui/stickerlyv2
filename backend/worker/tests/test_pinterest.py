"""The Pinterest lane, end to end: an image collected from Pinterest reaches the sticker queue with its credit.

Pinterest is collected by HandNavigate driving a real browser, never by the worker's own `harvest` stage
(owner decision 2026-12-03; see AGENTS.md and docs/research/sourcing-and-selection.md). Pinterest's own pages
are a JavaScript shell, so a plain HTTP GET of a search page returns no pins — which is exactly why the
browser-driven collector exists. The images themselves live on the `i.pinimg.com` CDN and are ordinary files.

So there are two things worth testing, and they are different:
  * offline (always runs, including CI): a Pinterest-collected image goes through `library` into `source_images`
    with its page and image URLs kept, is queued once however often the stage runs, and is refused once its
    fingerprint is on the takedown list — the credit-and-takedown promise the owner made.
  * live (opt-in): really fetch an image from the Pinterest CDN and decode it. Run it with
        STICKERDOCK_LIVE_PINTEREST=1 python -m pytest tests/test_pinterest.py -k live -q
    It is skipped by default so the suite stays offline and CI never calls Pinterest.
"""
from __future__ import annotations

import hashlib
import io
import os

import pytest
from PIL import Image

from stickerworker.imaging.decode import decode_image, sniff_mime
from stickerworker.pipeline import harvest, library
from stickerworker.pipeline.intake import MAX_BYTES
from stickerworker.settings import parse_settings
from stickerworker.store.base import SOURCES_BUCKET

PIN_PAGE = "https://in.pinterest.com/pin/1125968811766517/"
PIN_SEARCH = "https://in.pinterest.com/search/pins/?q=funny%20memes"
# A real file on Pinterest's image CDN, used only by the opt-in live test below.
PIN_IMAGE = "https://i.pinimg.com/originals/d5/3b/01/d53b014d86a6b6761bf649a0ed813c2b.png"

LIVE = os.environ.get("STICKERDOCK_LIVE_PINTEREST") == "1"
live_only = pytest.mark.skipif(not LIVE, reason="set STICKERDOCK_LIVE_PINTEREST=1 to really call Pinterest")


def png(color: tuple[int, int, int], size: tuple[int, int] = (512, 512)) -> bytes:
    buffer = io.BytesIO()
    Image.new("RGB", size, color).save(buffer, "PNG")
    return buffer.getvalue()


def collect_from_pinterest(store, data: bytes, *, topic: str = "funny memes") -> str:
    """What HandNavigate writes after it saves a pin: the bytes plus where they came from."""
    sha = hashlib.sha256(data).hexdigest()
    store.add_handnavigate_image({
        "source": "pinterest", "topic_key": topic, "source_page_url": PIN_PAGE,
        "source_image_url": f"https://i.pinimg.com/originals/{sha[:2]}/{sha[2:4]}/{sha}.png",
        "storage_path": f"pinterest/{topic}/{sha}.png", "sha256": sha, "mime_type": "image/png"}, data)
    return sha


# --------------------------------------------------------------------------- offline: the lane works
def test_a_pinterest_image_reaches_the_queue_with_its_credit(ctx, store):
    sha = collect_from_pinterest(store, png((220, 40, 60)))

    assert library.run(ctx)["queued"] == 1

    row = store._select("source_images", "select * from source_images", ())[0]
    assert row["sha256"] == sha
    assert row["site"] == "pinterest" and row["collector"] == "handnavigate"
    assert row["status"] == "new"
    # Credit is mandatory for anything published from a collected source (AGENTS.md).
    assert row["page_url"] == PIN_PAGE
    assert row["source_url"].startswith("https://i.pinimg.com/")
    # The original is copied into the worker's own private bucket, so a later takedown can remove it.
    assert store.download(SOURCES_BUCKET, row["storage_path"]) == png((220, 40, 60))


def test_the_same_pin_is_never_queued_twice(ctx, store):
    collect_from_pinterest(store, png((10, 120, 200)))

    first = library.run(ctx)
    second = library.run(ctx)

    assert first["queued"] == 1
    assert second.get("queued", 0) == 0  # counts are sparse: a zero key is simply absent
    assert len(store._select("source_images", "select * from source_images", ())) == 1


def test_a_taken_down_pin_is_not_ingested_again(ctx, store):
    """The takedown flow has to block re-ingestion, not just hide the sticker (owner decision 2026-11-05)."""
    data = png((30, 30, 30))
    sha = collect_from_pinterest(store, data)
    store.add_takedown(reason="owner request", sha256=sha)

    counts = library.run(ctx)

    assert counts.get("queued", 0) == 0
    assert counts["skipped_takedown"] == 1
    assert store._select("source_images", "select * from source_images", ()) == []


def test_the_workers_own_collector_never_fetches_pinterest():
    """`harvest` is the permitted-sources lane. Pinterest must not be reachable from it even if asked for."""
    parsed = parse_settings({"harvest": {"sources": ["pinterest", "imgflip"], "risk_sources": ["pinterest"]}})

    assert "pinterest" not in parsed.harvest.sources
    assert "pinterest" not in parsed.harvest.risk_sources
    assert parsed.harvest.sources == ("imgflip",)


# --------------------------------------------------------------------------- live: really call Pinterest
@live_only
def test_live_fetch_an_image_from_the_pinterest_cdn():
    """Download a real pin image and check it is something we could actually turn into a sticker."""
    import httpx

    with httpx.Client(headers={"User-Agent": "Mozilla/5.0 (compatible; StickerDockBot/1.0)"},
                      timeout=30.0, follow_redirects=True) as http:
        response = http.get(PIN_IMAGE)

    assert response.status_code == 200, f"Pinterest CDN returned {response.status_code}"
    data = response.content
    assert 0 < len(data) <= MAX_BYTES, f"{len(data)} bytes is outside the sources-bucket limit"

    # Trust the bytes, not the extension or the content-type header.
    mime = sniff_mime(data)
    assert mime in ("image/png", "image/jpeg", "image/webp", "image/gif"), mime

    decoded = decode_image(data)
    assert decoded.width >= 100 and decoded.height >= 100, f"{decoded.width}x{decoded.height} is too small"


@live_only
def test_live_a_pinterest_page_needs_a_real_browser():
    """Documents why HandNavigate exists: the HTML a plain GET returns carries no pins.

    If this ever starts failing, Pinterest has begun server-rendering results and the collector could be simpler.
    """
    import re

    import httpx

    with httpx.Client(headers={"User-Agent": "Mozilla/5.0 (compatible; StickerDockBot/1.0)"},
                      timeout=30.0, follow_redirects=True) as http:
        response = http.get(PIN_SEARCH)

    assert response.status_code == 200
    pins = {url for url in re.findall(r"https://i\.pinimg\.com/[^\"'\\ )]+\.(?:jpg|png|gif)", response.text)}
    assert len(pins) <= 2, f"Pinterest now server-renders {len(pins)} images; revisit the collector"


@live_only
def test_live_a_fetched_pin_goes_through_the_lane(ctx, store):
    """The whole thing at once: fetch from Pinterest, hand it to the collector's path, land in the queue."""
    import httpx

    with httpx.Client(headers={"User-Agent": "Mozilla/5.0 (compatible; StickerDockBot/1.0)"},
                      timeout=30.0, follow_redirects=True) as http:
        data = http.get(PIN_IMAGE).content

    sha = collect_from_pinterest(store, data)

    assert library.run(ctx)["queued"] == 1
    row = store._select("source_images", "select * from source_images", ())[0]
    assert row["sha256"] == sha and row["site"] == "pinterest"
    assert row["page_url"] == PIN_PAGE
    assert row["width"] >= 100 and row["height"] >= 100
