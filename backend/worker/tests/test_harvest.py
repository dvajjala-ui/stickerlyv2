"""Harvest (permitted-source collector) and the selection math behind it, plus prescreen's ranking signals."""
from __future__ import annotations

import dataclasses
import hashlib
import random

import httpx
import pytest
from conftest import make_analysis
from samples import encode, gif, photo

from stickerworker.imaging.metrics import phash_hex
from stickerworker.pipeline import harvest, prescreen, source_search, taste
from stickerworker.pipeline.create import quality_of
from stickerworker.pipeline.selection import (
    OutcomeStats,
    rank_percentiles,
    relevance,
    spread,
    text_overlap,
    thompson_order,
    yield_bonus,
)
from stickerworker.settings import Harvest, parse_settings
from stickerworker.store.base import SOURCES_BUCKET

TEMPLATES = [
    {"id": "181913649", "name": "Drake Hotline Bling", "url": "https://i.imgflip.com/30b1gx.jpg",
     "width": 640, "height": 640, "box_count": 2, "captions": 900000},
    {"id": "87743020", "name": "Two Buttons", "url": "https://i.imgflip.com/1g8my4.jpg",
     "width": 600, "height": 600, "box_count": 3, "captions": 500000},
    {"id": "112126428", "name": "Distracted Boyfriend", "url": "https://i.imgflip.com/1ur9b0.jpg",
     "width": 640, "height": 480, "box_count": 3, "captions": 700000},
    {"id": "4087833", "name": "Waiting Skeleton", "url": "https://i.imgflip.com/2fm6x.jpg",
     "width": 298, "height": 403, "box_count": 2, "captions": 100000},
]


def openverse_rows(query: str) -> list[dict]:
    slug = query.replace(" ", "-")
    return [
        {"id": f"{slug}-1", "title": f"A {query}", "url": f"https://live.staticflickr.com/{slug}-1.jpg",
         "foreign_landing_url": f"https://www.flickr.com/photos/x/{slug}-1", "creator": "Asha",
         "license": "by", "license_version": "2.0", "license_url": "https://creativecommons.org/licenses/by/2.0/",
         "tags": [{"name": w} for w in query.split()], "width": 800, "height": 700},
        {"id": f"{slug}-2", "title": "Unrelated landscape", "url": f"https://live.staticflickr.com/{slug}-2.jpg",
         "foreign_landing_url": f"https://www.flickr.com/photos/x/{slug}-2", "creator": "Ravi",
         "license": "cc0", "license_version": "1.0", "tags": [], "width": 800, "height": 700},
        {"id": f"{slug}-3", "title": f"{query} all rights", "url": f"https://live.staticflickr.com/{slug}-3.jpg",
         "foreign_landing_url": f"https://www.flickr.com/photos/x/{slug}-3", "creator": "Mo",
         "license": "by-nc", "license_version": "2.0", "tags": [], "width": 800, "height": 700},
    ]


class Provider:
    """A fake internet: Imgflip, Openverse and image hosts, with request counts."""

    def __init__(self) -> None:
        self.calls: list[str] = []
        self.seed = 100

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.calls.append(str(request.url))
        host = request.url.host
        if host == "api.imgflip.com":
            return httpx.Response(200, json={"success": True, "data": {"memes": TEMPLATES}})
        if host == "api.openverse.org":
            assert request.url.params["license"] == "cc0,pdm,by,by-sa"
            assert request.url.params["mature"] == "false"
            return httpx.Response(200, json={"results": openverse_rows(request.url.params["q"])})
        if host in ("i.imgflip.com", "live.staticflickr.com"):
            self.seed += 1
            return httpx.Response(200, content=encode(photo(640, 560, seed=self.seed), "JPEG"))
        return httpx.Response(404)


@pytest.fixture
def web():
    provider = Provider()
    return provider, httpx.Client(transport=httpx.MockTransport(provider))


def configure(ctx, **overrides):
    # The permitted-lane tests predate the video + take-risk lanes and the learned/18+ searches (2026-12-08), so
    # default those off here; they have their own tests below that enable them explicitly.
    # They also predate the `stock` switch (10 Dec 2026, off by default): these tests exercise the Openverse and
    # Wikimedia still searches themselves, so it is on here; test_stock_photo_libraries_* covers the default.
    base = {"video": False, "risk_sources": (), "learned": 0, "adult_share": 0.0, "stock": True}
    base.update(overrides)
    ctx.settings = dataclasses.replace(ctx.settings, harvest=dataclasses.replace(Harvest(), **base))
    return ctx


# --------------------------------------------------------------------- selection math

def test_outcome_stats_count_finished_sources_per_arm_and_site():
    stats = OutcomeStats.from_rows([
        {"site": "imgflip", "topic_hint": "meme templates", "status": "used"},
        {"site": "imgflip", "topic_hint": "Meme_Templates", "status": "rejected"},
        {"site": "openverse", "topic_hint": "chai", "status": "screened"},  # still queued: not counted
        {"site": "openverse", "topic_hint": "chai", "status": "taken_down"},
    ])
    assert stats.arm("imgflip", "meme templates") == (1, 1)
    assert stats.arm("openverse", "chai") == (0, 1)
    assert stats.site("imgflip") == (1, 1) and stats.overall() == (1, 2)


def test_thompson_sampling_favours_productive_arms_but_keeps_exploring():
    arms = ["good", "bad", "new"]
    counts = {"good": (30, 3), "bad": (1, 30)}
    firsts = [thompson_order(arms, counts, random.Random(seed))[0] for seed in range(200)]
    assert firsts.count("good") > 120
    assert firsts.count("bad") < 10
    assert firsts.count("new") > 5  # an untried arm still gets its turn


def test_yield_bonus_needs_evidence_and_is_bounded():
    rows = ([{"site": "openverse", "topic_hint": "chai", "status": "used"}] * 8
            + [{"site": "pinterest", "topic_hint": "memes", "status": "rejected"}] * 12
            + [{"site": "pinterest", "topic_hint": "memes", "status": "used"}] * 2)
    stats = OutcomeStats.from_rows(rows)
    assert yield_bonus(stats, "openverse", "chai") > 0.5
    assert yield_bonus(stats, "pinterest", "memes") < 0
    assert yield_bonus(stats, "pinterest", "memes") >= -0.5
    assert yield_bonus(stats, "openverse", "new topic") > 0  # falls back to the site's record
    assert yield_bonus(OutcomeStats.from_rows(rows[:2]), "openverse", "chai") == 0.0  # too little history


def test_relevance_overlap_percentiles_and_spread():
    assert relevance("surprised cat", "A very surprised cat", "") == 1.0
    assert relevance("surprised cat", "Cats sleeping") == 0.5
    assert relevance("surprised cat", "Mountain view") == 0.0
    assert text_overlap("kya scene hai", "KYA SCENE HAI!") == 1.0
    assert text_overlap("kya scene hai", "monday again bro") == 0.0
    assert rank_percentiles([5, 1, 9]) == [0.5, 0.0, 1.0]
    assert spread([[1, 2, 3], ["a"], ["x", "y"]], 5) == [1, "a", "x", 2, "y"]


# --------------------------------------------------------------------- harvest stage

def test_harvest_queues_ranked_credited_sources_from_permitted_providers(ctx, store, web):
    provider, http = web
    configure(ctx, sources=("imgflip", "openverse"), topics=("masala chai",), per_run=4, daily_images=30)
    summary = harvest.run(ctx, http=http, rng=random.Random(7))
    assert summary["queued"] == 4, summary
    rows = store.rows("source_images")
    assert {r["collector"] for r in rows} == {"harvest"}
    assert all(r["status"] == "new" and r["license"] and r["page_url"] and r["author"] for r in rows)
    for row in rows:
        signals = row["prescreen"]["harvest"]
        assert 0 <= signals["score"] <= 1 and signals["arm"] == row["topic_hint"]
        assert store.download(SOURCES_BUCKET, row["storage_path"])
    licences = " ".join(r["license"] for r in rows)
    assert "by-nc" not in licences.lower()  # non-commercial licences are never requested or accepted
    assert "Unrelated landscape" not in str([r["prescreen"] for r in rows])
    imgflip_rows = [r for r in rows if r["site"] == "imgflip"]
    # The tiny 298px template and the 3-panel comics rank below the clean 2-panel template.
    assert all("30b1gx" in r["source_url"] or "1g8my4" in r["source_url"] or "1ur9b0" in r["source_url"]
               for r in imgflip_rows)
    assert len({r["topic_hint"] for r in rows}) >= 2  # spread across arms, not one search

    again = harvest.run(ctx, http=http, rng=random.Random(7))
    new_urls = [r["source_url"] for r in store.rows("source_images")]
    assert len(new_urls) == len(set(new_urls))  # known URLs are skipped before download
    assert again.get("queued", 0) <= 4


def test_harvest_respects_daily_cap_offline_disabled_and_takedowns(ctx, store, web):
    _, http = web
    configure(ctx, sources=("imgflip",), per_run=10, daily_images=2)
    assert harvest.run(ctx, http=http, rng=random.Random(1))["queued"] == 2
    assert harvest.run(ctx, http=http, rng=random.Random(1))["skipped"] == "daily_cap"
    assert harvest.run(ctx, http=http, offline=True)["skipped"] == "offline"
    configure(ctx, enabled=False)
    assert harvest.run(ctx, http=http)["skipped"] == "harvest_disabled"


def test_harvest_skips_taken_down_urls_and_dry_run_downloads_nothing(ctx, store, web):
    provider, http = web
    store.add_takedown(reason="owner request", source_url=TEMPLATES[0]["url"])
    configure(ctx, sources=("imgflip",), per_run=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(2))
    assert summary["skipped_takedown"] == 1
    assert TEMPLATES[0]["url"] not in [r["source_url"] for r in store.rows("source_images")]

    dry = dataclasses.replace(ctx, dry_run=True)
    before = len(provider.calls)
    configure(dry, sources=("openverse",), topics=("samosa",), per_run=2)
    planned = harvest.run(dry, http=http, rng=random.Random(3))
    assert planned["planned"] >= 1
    assert not any("staticflickr" in url for url in provider.calls[before:])  # nothing downloaded


def test_harvest_searches_drop_children_slurs_and_protected_people(ctx):
    configure(ctx, topics=("cute baby laughing", "school kids", "chai time", ctx.protected[0] + " dance"))
    topics = harvest.searches(ctx)
    assert "chai time" in topics
    assert not any(word in topic for topic in topics for word in ("baby", "kids", ctx.protected[0].lower()))


def test_harvest_searches_include_seasonal_occasions_and_no_animals(ctx, monkeypatch):
    from datetime import UTC, datetime

    from stickerworker.pipeline.occasions import OCCASIONS
    monkeypatch.setattr(ctx, "now", lambda: datetime(2027, 3, 22, 12, tzinfo=UTC))  # Holi 2027
    configure(ctx, topics=("chai time",))
    topics = harvest.searches(ctx)
    holi = {s for o in OCCASIONS if o.id == "holi" for s in o.searches}
    assert holi & set(topics)  # the seasonal occasion feeds the harvest searches
    assert "chai time" in topics  # owner topic still comes first
    assert not any(animal in topic for topic in topics for animal in ("cat", "dog", "owl", "puppy", "parrot"))


def test_harvest_settings_parse_and_reject_unknown_sources():
    parsed = parse_settings({"harvest": {"enabled": True, "daily_images": 999, "per_run": 0,
                                         "sources": ["imgflip", "pinterest", "openverse"], "topics": ["Chai"]}})
    assert parsed.harvest.sources == ("imgflip", "openverse")  # pinterest scraping is never a harvest source
    assert parsed.harvest.daily_images == 200 and parsed.harvest.per_run == 1
    assert parsed.harvest.topics == ("Chai",)  # searches() lowercases


# --------------------------------------------------------------------- prescreen signals

def add_source(store, image, *, site="openverse", topic="masala chai", prescreen_json=None, ocr_text=None, seed=0):
    data = encode(image, "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"{site}/{sha[:2]}/{sha}.jpg"
    store.upload(SOURCES_BUCKET, path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": site, "topic_hint": topic, "collector": "harvest",
                               "prescreen": prescreen_json, "ocr_text": ocr_text})
    return row


def test_signal_bonus_ranks_but_never_lifts_publish_quality(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    signals = {"harvest": {"score": 0.9, "arm": "masala chai"}}
    add_source(store, photo(640, 560, seed=41), prescreen_json=signals, seed=41)
    result = prescreen.run(ctx, 10)
    assert result["screened"] == 1
    row = store.rows("source_images")[0]
    assert row["prescreen"]["harvest"]["score"] == 0.9  # carried through
    assert row["prescreen"]["signal_bonus"] == 0.9
    raw = row["prescreen_score"] - 0.9
    analysis = make_analysis(sticker_score=8)
    assert quality_of(analysis, row) == quality_of(analysis, {**row, "prescreen_score": raw, "prescreen": {}})


def test_near_duplicate_with_a_new_caption_is_kept_as_a_template_variant(ctx, store, monkeypatch):
    base = photo(640, 560, seed=51)
    first = add_source(store, base, seed=1, ocr_text="when the boss says quick call")
    texts = iter(["monday ko chhutti chahiye yaar"])
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: next(texts, "monday ko chhutti chahiye yaar"))
    store.update_source(first["id"], {"status": "screened", "phash": phash_hex(base)})
    add_source(store, base.resize((630, 551)), seed=2)
    assert prescreen.run(ctx, 10)["screened"] == 1
    kept = [r for r in store.rows("source_images") if r["id"] != first["id"]][0]
    assert kept["prescreen"]["template_of"] == f"source:{first['id']}"

    same = iter(["when the boss says quick call!"])
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: next(same, "when the boss says quick call"))
    add_source(store, base.resize((620, 542)), seed=3)
    assert prescreen.run(ctx, 10)["rejected"] == 1  # same picture, same words: a real duplicate


def test_prescreen_uses_past_yield_when_there_is_history(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    for i in range(6):
        add_source(store, photo(400, 400, seed=200 + i), site="pinterest", topic="dank memes", seed=200 + i)
    for row in store.rows("source_images"):
        store.update_source(row["id"], {"status": "rejected"})
    for i in range(6):
        add_source(store, photo(400, 400, seed=300 + i), site="openverse", topic="masala chai", seed=300 + i)
    for row in store.rows("source_images", "status = 'new'"):
        store.update_source(row["id"], {"status": "used"})
    good = add_source(store, photo(640, 560, seed=61), site="openverse", topic="masala chai", seed=61)
    bad = add_source(store, photo(640, 560, seed=62), site="pinterest", topic="dank memes", seed=62)
    prescreen.run(ctx, 10)
    good_row, bad_row = store.source(good["id"]), store.source(bad["id"])
    assert good_row["prescreen"].get("signal_bonus", 0) > 0
    assert bad_row["prescreen"].get("signal_bonus", 0) < 0


# --------------------------------------------------------------------- video + take-risk lanes

WEBM_BYTES = b"\x1a\x45\xdf\xa3" + b"\x00" * 64  # valid WebM magic; probe() does not decode video


def commons_video_pages(query: str) -> list[dict]:
    topic = query.replace(" filetype:video", "").strip() or "clip"

    def page(idx, suffix, size, duration):
        stem = f"{topic} {suffix}"
        slug = stem.replace(" ", "_")
        return {"pageid": 1000 + idx, "index": idx, "title": f"File:{stem}.webm",
                "imageinfo": [{"url": f"https://upload.wikimedia.org/wikipedia/commons/a/aa/{slug}.webm",
                               "descriptionurl": f"https://commons.wikimedia.org/wiki/File:{slug}.webm",
                               "size": size, "mime": "video/webm", "width": 320, "height": 240, "duration": duration,
                               "extmetadata": {"LicenseShortName": {"value": "CC BY-SA 4.0"},
                                               "Artist": {"value": "A Wikipedian"},
                                               "LicenseUrl": {"value": "https://creativecommons.org/licenses/by-sa/4.0/"}}}]}
    return [page(1, "reaction", 500_000, 9.0),      # kept: short and light
            page(2, "longclip", 500_000, 40.0),     # dropped: too long
            page(3, "bigclip", 9_000_000, 8.0)]     # dropped: too large


MP4_BYTES = b"\x00\x00\x00\x18ftypmp42" + b"\x00" * 64  # valid MP4 magic; probe() does not decode video
OVER_CAPACITY = {"data": {"error": "Imgur is temporarily over capacity. Please try again later."},
                 "success": False, "status": 403}


def imgur_posts(query: str) -> list[dict]:
    """An Imgur API v3 gallery search answer (the shapes the adapter must handle)."""
    base = "".join(ch for ch in query.title() if ch.isalnum())[:10] or "Q"
    return [
        # an animated post inside a one-image album: staged as its small MP4 rendition, not the 9.5 MB GIF
        {"id": f"{base}A1", "is_album": True, "nsfw": False, "points": 9000, "title": f"{query} reaction",
         "account_url": "gifuser", "tags": [{"name": "reaction"}],
         "images": [{"id": f"{base}a1", "type": "image/gif", "animated": True, "width": 480, "height": 480,
                     "size": 9_500_000, "mp4_size": 400_000, "link": f"https://i.imgur.com/{base}a1.gif",
                     "mp4": f"https://i.imgur.com/{base}a1.mp4"}]},
        # a plain still post
        {"id": f"{base}S1", "is_album": False, "nsfw": False, "points": 5000, "title": f"A {query} moment",
         "type": "image/jpeg", "animated": False, "width": 700, "height": 600, "size": 120_000,
         "link": f"https://i.imgur.com/{base}s1.jpg", "account_url": "someuser"},
        # never staged: an NSFW post, a multi-image album (a story, not one reaction), an NSFW image inside a
        # one-image album, and a link that leaves Imgur's media host
        {"id": f"{base}N1", "is_album": False, "nsfw": True, "points": 10, "title": f"{query} nope",
         "type": "image/jpeg", "width": 500, "height": 500, "link": f"https://i.imgur.com/{base}nsfwx.jpg"},
        {"id": f"{base}M1", "is_album": True, "nsfw": False, "points": 3000, "title": f"{query} album story",
         "images": [{"id": f"{base}m{i}", "type": "image/jpeg", "width": 500, "height": 500,
                     "link": f"https://i.imgur.com/{base}albumx{i}.jpg"} for i in (1, 2)]},
        {"id": f"{base}K1", "is_album": True, "nsfw": False, "points": 2500, "title": f"{query} flagged",
         "images": [{"id": f"{base}k1", "type": "image/jpeg", "nsfw": True, "width": 500, "height": 500,
                     "link": f"https://i.imgur.com/{base}nsfwy.jpg"}]},
        {"id": f"{base}E1", "is_album": False, "nsfw": False, "points": 2000, "title": f"{query} elsewhere",
         "type": "image/jpeg", "width": 600, "height": 600, "link": f"https://example.org/{base}hostx.jpg"},
    ]


class ClipRiskProvider:
    """Fake Commons WebM search, Imgur (API v3 and the dead keyless endpoint), a blocked Reddit, and the media
    hosts. `imgur_status` makes the API refuse (401/403/429/5xx)."""

    def __init__(self) -> None:
        self.calls: list[str] = []
        self.imgur_auth: list[str | None] = []
        self.imgur_status = 200
        self.seed = 500

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.calls.append(str(request.url))
        host = request.url.host
        if host == "commons.wikimedia.org":
            gsrsearch = request.url.params.get("gsrsearch", "")
            video = "filetype:video" in gsrsearch
            return httpx.Response(200, json={"query": {"pages": commons_video_pages(gsrsearch) if video else []}})
        if host == "api.imgur.com":
            self.imgur_auth.append(request.headers.get("authorization"))
            if self.imgur_status != 200:
                return httpx.Response(self.imgur_status, json=OVER_CAPACITY)
            return httpx.Response(200, json={"data": imgur_posts(request.url.params.get("q", "")), "success": True,
                                             "status": 200})
        if host == "imgur.com":  # the old keyless search JSON: "over capacity" for every client since Dec 2026
            return httpx.Response(429, json=OVER_CAPACITY, headers={"retry-after": "0"})
        if host == "www.reddit.com":
            return httpx.Response(403, text="blocked")  # Reddit blocks anonymous reads from most hosts now
        if host == "upload.wikimedia.org":
            return httpx.Response(200, content=WEBM_BYTES, headers={"content-type": "video/webm"})
        if host == "i.imgur.com":
            if request.url.path.endswith(".mp4"):
                return httpx.Response(200, content=MP4_BYTES, headers={"content-type": "video/mp4"})
            if request.url.path.endswith(".gif"):
                return httpx.Response(200, content=gif(), headers={"content-type": "image/gif"})
            self.seed += 1
            return httpx.Response(200, content=encode(photo(700, 600, seed=self.seed), "JPEG"))
        return httpx.Response(404)


def with_imgur_key(ctx, key="test-client"):
    ctx.env = dataclasses.replace(ctx.env, imgur_client_id=key)
    return ctx


@pytest.fixture
def clip_web():
    provider = ClipRiskProvider()
    return provider, httpx.Client(transport=httpx.MockTransport(provider))


def test_commons_webm_video_arm_stages_only_short_credited_clips(ctx, store, clip_web):
    _, http = clip_web
    configure(ctx, sources=("wikimedia",), topics=("surprised cat",), video=True, per_run=4)
    harvest.run(ctx, http=http, rng=random.Random(5))
    rows = [r for r in store.rows("source_images") if r["site"] == "wikimedia_video"]
    assert rows and all(r["mime"] == "video/webm" for r in rows)
    assert all(r["collector"] == "harvest" and r["license"] and r["page_url"] and r["author"] for r in rows)
    assert all(store.download(SOURCES_BUCKET, r["storage_path"]) for r in rows)
    urls = " ".join(r["source_url"] for r in rows)
    assert "longclip" not in urls and "bigclip" not in urls  # duration/size caps filtered them before download


def test_a_commons_clip_needs_every_search_word_in_its_title(monkeypatch):
    # Live, 2 to 6 Dec: all six clips this arm brought in missed a search word in their titles, and the AI rated
    # none of them usable. Commons had matched the missing word somewhere else on the file page.
    titles = ["File:Sahara Dust Blown Over the Eastern Mediterranean Sea.webm",
              "File:Eragrostis Curvula Grass Blown by Wind.webm", "File:Sony Cassette Walkman II (1981).webm",
              "File:Mind blown reaction of a student.webm", "File:Minds blown at the science fair.webm"]
    asked = []

    def commons(http, search, media, limit):
        asked.append((search, media))
        return [source_search.Candidate("wikimedia", title, f"https://commons.wikimedia.org/wiki/{title}",
                                        f"https://upload.wikimedia.org/{i}.webm", "A Wikipedian", "CC BY-SA 4.0",
                                        "https://creativecommons.org/licenses/by-sa/4.0/", key=str(i),
                                        mime="video/webm", bytes=400_000, width=320, height=240, duration=4.0)
                for i, title in enumerate(titles)]

    monkeypatch.setattr(harvest, "search_commons", commons)
    picks = harvest.wikimedia_video(httpx.Client(), "mind blown gif")
    assert asked == [("mind blown", "video")]
    assert [p.title for p in picks] == ["Mind blown reaction of a student.webm", "Minds blown at the science fair.webm"]
    assert all(p.relevance == 1 for p in picks)


def test_imgur_risk_lane_stages_credited_animations_for_the_clip_recipe(ctx, store, clip_web):
    provider, http = clip_web
    with_imgur_key(configure(ctx, sources=(), topics=("facepalm",), risk_sources=("imgur",), per_run=4))
    summary = harvest.run(ctx, http=http, rng=random.Random(6))
    rows = [r for r in store.rows("source_images") if r["site"] == "imgur"]
    assert rows and all(r["collector"] == "harvest" and r["license"] and r["page_url"] for r in rows), summary
    assert all(r["page_url"].startswith("https://imgur.com/gallery/") for r in rows)
    assert any(r["mime"] == "video/mp4" for r in rows)  # animated posts feed the clip recipe, as MP4
    assert any(r["mime"] == "image/jpeg" for r in rows)
    urls = " ".join(r["source_url"] for r in rows)
    assert not any(word in urls for word in ("nsfw", "album", "hostx", ".gif"))  # never staged
    assert provider.imgur_auth and set(provider.imgur_auth) == {"Client-ID test-client"}  # official API v3 auth
    assert not any("imgur.com/search" in url for url in provider.calls)  # the dead keyless endpoint is never used


def test_imgur_without_a_key_is_inert_before_any_request(ctx, store, clip_web):
    # The live provider_error_imgur noise: the keyless search JSON answers 429 "over capacity" to everyone now.
    # Without IMGUR_CLIENT_ID the provider is recorded inert once, with the reason, and its arms never run.
    provider, http = clip_web
    assert ctx.env.imgur_client_id == ""
    configure(ctx, sources=("wikimedia",), video=True, topics=("facepalm",), risk_sources=("imgur",), per_run=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(9))
    assert summary["risk_inert_imgur"] == 1
    assert summary["risk_inert_reason_imgur"] == "needs_key:IMGUR_CLIENT_ID"
    assert "provider_error_imgur" not in summary
    assert not any("imgur.com" in url for url in provider.calls)
    assert summary.get("arms_tried", 0) >= 1  # the other arms still ran
    with pytest.raises(harvest.RiskSourceUnavailable, match="needs_key:IMGUR_CLIENT_ID"):
        harvest.imgur(http, "facepalm", ctx.env)


@pytest.mark.parametrize("status, reason", [(429, "rate_limited:HTTP 429"), (401, "key_rejected:HTTP 401"),
                                            (403, "key_rejected:HTTP 403")])
def test_imgur_refusal_makes_it_inert_for_the_run_with_a_clear_reason(ctx, store, clip_web, status, reason):
    provider, http = clip_web
    provider.imgur_status = status
    with_imgur_key(configure(ctx, sources=(), topics=("facepalm", "eye roll"), risk_sources=("imgur",), per_run=3))
    summary = harvest.run(ctx, http=http, rng=random.Random(4))
    assert summary["risk_inert_imgur"] == 1 and summary["risk_inert_reason_imgur"] == reason
    assert "provider_error_imgur" not in summary
    assert sum("api.imgur.com" in url for url in provider.calls) == 1  # asked once, not once per arm


def test_an_overloaded_commons_is_asked_once_a_run(ctx, store, clip_web, monkeypatch):
    asked = []

    def busy(http, search, media, limit):
        asked.append(search)
        raise source_search.SourceBusy("provider error: cirrussearch-too-busy-error")

    monkeypatch.setattr(harvest, "search_commons", busy)
    configure(ctx, sources=("wikimedia",), topics=("facepalm", "clapping", "waiting"), video=True, per_run=4)
    summary = harvest.run(ctx, http=clip_web[1], rng=random.Random(6))
    assert len(asked) == 1  # stills and clips are one service
    [reason] = [value for key, value in summary.items() if key.startswith("provider_error_reason_")]
    assert "too-busy" in reason


def test_imgur_server_error_is_a_provider_error_with_its_reason(ctx, store, clip_web):
    provider, http = clip_web
    provider.imgur_status = 503
    with_imgur_key(configure(ctx, sources=(), topics=("facepalm",), risk_sources=("imgur",), per_run=3))
    summary = harvest.run(ctx, http=http, rng=random.Random(4))
    assert summary["provider_error_imgur"] >= 1 and summary["provider_error_reason_imgur"] == "HTTP 503"
    assert harvest.IMGUR_API.startswith("https://api.imgur.com/3/gallery/search/")


def test_reddit_risk_lane_ships_but_stays_inert_when_the_host_is_blocked(ctx, store, clip_web):
    _, http = clip_web
    configure(ctx, sources=(), topics=("funny cat",), risk_sources=("reddit",), per_run=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(7))
    assert summary.get("risk_inert_reddit", 0) >= 1  # recorded once, not treated as a crash
    assert [r for r in store.rows("source_images") if r["site"] == "reddit"] == []


def test_giphy_risk_lane_is_inert_until_its_key_is_set(ctx, store, clip_web):
    _, http = clip_web
    assert ctx.env.giphy_key == ""  # no key in tests
    configure(ctx, sources=(), topics=("funny cat",), risk_sources=("giphy",), per_run=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(8))
    assert summary.get("risk_inert_giphy", 0) >= 1
    assert [r for r in store.rows("source_images") if r["site"] == "giphy"] == []


def test_video_and_risk_lane_settings_parse_and_default():
    defaults = parse_settings({})
    assert defaults.harvest.video is True and defaults.harvest.risk_sources == ("imgur",)
    assert defaults.recipes.clip is True and defaults.recipes.motion is False  # clip on, fake-zoom off
    parsed = parse_settings({"harvest": {"video": False,
                                         "risk_sources": ["imgur", "reddit", "pinterest", "giphy", "imgur"]}})
    assert parsed.harvest.video is False
    assert parsed.harvest.risk_sources == ("imgur", "reddit", "giphy")  # pinterest dropped, order kept, deduped
    assert parse_settings({"harvest": {"risk_sources": []}}).harvest.risk_sources == ()  # explicit empty disables
    assert parse_settings({"harvest": {"risk_sources": "x"}}).harvest.risk_sources == ("imgur",)  # invalid -> default


# --------------------------------------------------------------------- learned / 18+ arms (2026-12-08)

PROFILE = taste.Profile(still=("office boss meme", "exam tension meme"), motion=("monday office reaction gif",),
                        adult=("dark humour meme", "savage reply meme", "double meaning meme hindi"),
                        adult_motion=("savage reaction gif",))


def all_lanes(ctx, **overrides):
    return configure(ctx, **{"sources": ("imgflip", "openverse", "wikimedia"), "video": True,
                             "risk_sources": ("imgur", "giphy"), "learned": 4, "adult_share": 0.25, **overrides})


def test_stock_photo_libraries_are_not_searched_for_stills_unless_switched_on(ctx):
    # Owner, 10 Dec: 41 of the 47 stock photos published were not stickers, and each cost a vision image.
    assert parse_settings({}).harvest.stock is False
    assert parse_settings({"harvest": {"sources": ["imgflip", "openverse", "wikimedia"]}}).harvest.stock is False
    assert parse_settings({"harvest": {"stock": True}}).harvest.stock is True
    all_lanes(ctx, stock=False)
    sites = {site for site, _ in harvest.arm_plan(ctx, PROFILE, adult=True).arms}
    assert "imgflip" in sites and not {"openverse", "wikimedia"} & sites
    assert "wikimedia_video" in sites  # the clip arm is a separate switch (`video`)
    all_lanes(ctx, stock=True)
    assert {"openverse", "wikimedia"} <= {site for site, _ in harvest.arm_plan(ctx, PROFILE, adult=True).arms}


def test_learned_searches_go_to_the_providers_that_serve_them(ctx):
    all_lanes(ctx)
    plan = harvest.arm_plan(ctx, PROFILE, adult=True)
    priority = set(plan.priority)
    # stills: permitted still providers + imgur; never the video arm or GIPHY
    assert {("openverse", "office boss meme"), ("wikimedia", "office boss meme"), ("imgur", "office boss meme")} \
        <= priority
    assert ("wikimedia_video", "office boss meme") not in plan.arms and ("giphy", "office boss meme") not in plan.arms
    # "<situation> reaction gif": the motion providers only
    gif_arms = {arm for arm in plan.arms if arm[1] == "monday office reaction gif"}
    assert gif_arms == {("wikimedia_video", "monday office reaction gif"), ("imgur", "monday office reaction gif"),
                        ("giphy", "monday office reaction gif")}
    assert gif_arms <= plan.motion and gif_arms <= plan.learned
    assert set(plan.adult) >= {("openverse", "dark humour meme"), ("giphy", "savage reaction gif")}
    assert ("imgflip", harvest.IMGFLIP_ARM) in priority
    # occasions and the built-in themes are the second tier
    assert all(topic in harvest.searches(ctx) for _, topic in plan.rest)
    assert ("openverse", "facepalm reaction") in plan.rest


def test_learned_tier_is_tried_ahead_of_themes_and_adult_arms_are_capped(ctx):
    all_lanes(ctx)
    plan = harvest.arm_plan(ctx, PROFILE, adult=True)
    stats = OutcomeStats.from_rows([])
    cap = round(0.25 * harvest.MAX_ARMS_PER_RUN)
    for seed in range(40):
        ordered = harvest.order_arms(plan, stats, random.Random(seed), adult_cap=cap)
        head = ordered[:harvest.PRIORITY_SLOTS]
        assert all(arm in plan.priority for arm in head)  # learned/owner/imgflip before occasions and themes
        assert all(arm in plan.rest for arm in ordered[harvest.PRIORITY_SLOTS:][:harvest.EXPLORE_SLOTS])
        assert sum(arm in plan.adult for arm in ordered) <= cap  # 18+ searches capped at adult_share of the calls
    none = harvest.order_arms(plan, stats, random.Random(1), adult_cap=0)
    assert not any(arm in plan.adult for arm in none)
    assert not harvest.arm_plan(ctx, PROFILE, adult=False).adult


def test_adult_lane_off_or_zero_share_runs_no_adult_searches(ctx, store, web, monkeypatch):
    provider, http = web
    monkeypatch.setattr(harvest.taste, "build", lambda ctx: PROFILE)
    configure(ctx, sources=("openverse",), learned=2, adult_share=0.0, per_run=10)
    summary = harvest.run(ctx, http=http, rng=random.Random(2))
    assert summary.get("arms_adult", 0) == 0
    queries = [httpx.URL(url).params.get("q") for url in provider.calls if "api.openverse.org" in url]
    assert not set(queries) & set(PROFILE.adult)
    ctx.settings = dataclasses.replace(ctx.settings, publish=dataclasses.replace(ctx.settings.publish,
                                                                                 adult_lane=False))
    configure(ctx, sources=("openverse",), learned=2, adult_share=1.0, per_run=10)
    assert harvest.run(ctx, http=http, rng=random.Random(2)).get("arms_adult", 0) == 0


def test_adult_searches_run_within_their_share_when_the_lane_is_on(ctx, store, web, monkeypatch):
    provider, http = web
    monkeypatch.setattr(harvest.taste, "build", lambda ctx: PROFILE)
    configure(ctx, sources=("openverse",), learned=2, adult_share=0.25, per_run=30)
    summary = harvest.run(ctx, http=http, rng=random.Random(8))
    queries = [httpx.URL(url).params.get("q") for url in provider.calls if "api.openverse.org" in url]
    adult = [q for q in queries if q in PROFILE.adult]
    assert 1 <= len(adult) <= round(0.25 * harvest.MAX_ARMS_PER_RUN) == summary["arms_adult"]


def test_harvest_tries_learned_searches_first_from_real_evidence(ctx, store, web):
    provider, http = web
    # Two sources about the same situation became stickers: the profile learns "monday office meme".
    for seed in (1, 2):
        row = add_source(store, photo(640, 560, seed=700 + seed), site="openverse", topic="whatever", seed=700 + seed)
        store.update_source(row["id"], {"status": "used", "category": "office",
                                        "analysis": {"topic": "monday office", "category": "office"}})
    configure(ctx, sources=("openverse",), learned=2, per_run=10)
    summary = harvest.run(ctx, http=http, rng=random.Random(3))
    queries = [httpx.URL(url).params.get("q") for url in provider.calls if "api.openverse.org" in url]
    assert queries[:2] and set(queries[:2]) <= {"monday office meme", "office memes india"}, queries
    assert summary["arms_learned"] >= 1 and summary["taste_evidence"] == 2


def test_video_arm_searches_commons_without_the_gif_word(ctx, store, clip_web, monkeypatch):
    provider, http = clip_web
    monkeypatch.setattr(harvest.taste, "build", lambda ctx: taste.Profile(motion=("surprised reaction gif",)))
    configure(ctx, sources=("wikimedia",), video=True, learned=2, per_run=4)
    harvest.run(ctx, http=http, rng=random.Random(5))
    searches = [httpx.URL(url).params.get("gsrsearch", "") for url in provider.calls
                if httpx.URL(url).host == "commons.wikimedia.org"]
    assert "surprised reaction filetype:video" in searches
    assert not any("gif" in search for search in searches)
    rows = [r for r in store.rows("source_images") if r["topic_hint"] == "surprised reaction gif"]
    assert rows and all(r["site"] == "wikimedia_video" for r in rows)  # the arm keeps its own name for its stats
    assert harvest.motion_search("monday office reaction gif") == "monday office reaction"


# --------------------------------------------------------------------- HandNavigate first: harvest steps back

def add_handnavigate_backlog(store, count, status="screened"):
    for i in range(count):
        row = add_source(store, photo(400, 400, seed=900 + i), site="pinterest", topic="dank memes", seed=900 + i)
        store.update_source(row["id"], {"status": status, "collector": "handnavigate"})


def test_harvest_steps_back_while_a_handnavigate_backlog_waits(ctx, store, web):
    provider, http = web
    add_handnavigate_backlog(store, 3)
    configure(ctx, sources=("imgflip", "openverse"), topics=("masala chai",), per_run=6, backlog_pause=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(1))
    assert summary["skipped"] == "handnavigate_backlog" and summary["backlog"] == 3
    assert provider.calls == []  # stills come from HandNavigate while it has a backlog
    assert {r["collector"] for r in store.rows("source_images")} == {"handnavigate"}


def test_harvest_still_fetches_a_few_clips_during_the_backlog(ctx, store, clip_web):
    provider, http = clip_web
    add_handnavigate_backlog(store, 4)
    configure(ctx, sources=("wikimedia",), video=True, topics=("surprised",), per_run=6, backlog_pause=3)
    summary = harvest.run(ctx, http=http, rng=random.Random(2))
    assert summary["stepped_back"] == "motion_only" and summary["quota"] == harvest.BACKLOG_MOTION_QUOTA
    searches = [httpx.URL(url).params.get("gsrsearch", "") for url in provider.calls
                if httpx.URL(url).host == "commons.wikimedia.org"]
    assert searches and all("filetype:video" in s for s in searches)  # no still arm ran
    staged = [r for r in store.rows("source_images") if r["collector"] == "harvest"]
    assert staged and len(staged) <= harvest.BACKLOG_MOTION_QUOTA and {r["site"] for r in staged} == {"wikimedia_video"}


def test_a_small_backlog_shrinks_the_quota_and_zero_pause_disables_the_step_back(ctx, store, web):
    _, http = web
    add_handnavigate_backlog(store, 1)
    configure(ctx, sources=("imgflip",), per_run=8, backlog_pause=4)
    summary = harvest.run(ctx, http=http, rng=random.Random(1))
    assert summary["stepped_back"] == "shrunk" and summary["quota"] == 6  # floor(8 * (1 - 1/4))
    assert summary.get("queued", 0) <= 6
    configure(ctx, sources=("imgflip",), per_run=8, backlog_pause=0)
    again = harvest.run(ctx, http=http, rng=random.Random(1))
    assert "stepped_back" not in again and again["quota"] == 8
    # Finished HandNavigate sources are not a backlog.
    assert harvest.handnavigate_backlog([{"collector": "handnavigate", "status": "used"},
                                         {"collector": "HandNavigate", "status": "new"},
                                         {"collector": "harvest", "status": "new"}]) == 1


def test_new_harvest_and_collect_settings_default_and_parse():
    defaults = parse_settings({})
    assert (defaults.harvest.learned, defaults.harvest.adult_share, defaults.harvest.backlog_pause) == (4, 0.25, 20)
    assert (defaults.collect.learned, defaults.collect.adult_share) == (6, 0.33)
    assert defaults.publish.adult_caption_share == 0.5
    assert defaults.budgets.collector_bonus == (("handnavigate", 2.0), ("creator", 5.0))
    # The live rows omit the new keys: every other value is kept and the new ones come from the defaults.
    live = parse_settings({"harvest": {"enabled": True, "per_run": 8, "daily_images": 60,
                                       "sources": ["imgflip", "openverse", "wikimedia"], "topics": []},
                           "collect": {"enabled": True, "sources": ["pinterest"], "job_size": 25}})
    assert live.harvest.per_run == 8 and live.harvest.learned == 4 and live.harvest.backlog_pause == 20
    assert live.collect.enabled and live.collect.learned == 6 and live.collect.adult_share == 0.33
    parsed = parse_settings({"harvest": {"learned": 99, "adult_share": 7, "backlog_pause": -3},
                             "collect": {"learned": "many", "adult_share": True},
                             "publish_policy": {"adult_caption_share": -1},
                             "budgets": {"collector_bonus": {"HandNavigate": 99, "admin": -9, "bad key!": 1,
                                                             "harvest": "x", "local": True}}})
    assert (parsed.harvest.learned, parsed.harvest.adult_share, parsed.harvest.backlog_pause) == (8, 1.0, 0)
    assert (parsed.collect.learned, parsed.collect.adult_share) == (6, 0.33)  # invalid -> default
    assert parsed.publish.adult_caption_share == 0.0
    assert parsed.budgets.collector_bonus == (("handnavigate", 5.0), ("admin", -5.0))  # clamped, junk dropped
    assert parse_settings({"budgets": {"collector_bonus": {}}}).budgets.collector_bonus == ()  # owner switch-off
    fallback = parse_settings({"budgets": {"collector_bonus": [1]}}).budgets.collector_bonus
    assert fallback == defaults.budgets.collector_bonus
    assert parsed.budgets.bonus_for("HandNavigate ") == 5.0 and parsed.budgets.bonus_for(None) == 0.0
