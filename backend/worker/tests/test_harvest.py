"""Harvest (permitted-source collector) and the selection math behind it, plus prescreen's ranking signals."""
from __future__ import annotations

import dataclasses
import hashlib
import random

import httpx
import pytest
from samples import encode, gif, photo

from stickerworker.imaging.metrics import phash_hex
from stickerworker.pipeline import harvest, prescreen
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

from conftest import make_analysis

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
    # The permitted-lane tests predate the video + take-risk lanes, so default those off here; the lanes have
    # their own tests below that enable them explicitly.
    base = {"video": False, "risk_sources": ()}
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
    assert -0.5 <= yield_bonus(stats, "pinterest", "memes")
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


def imgur_rows(query: str) -> list[dict]:
    base = query.replace(" ", "-")
    return [
        {"hash": f"{base}gif1", "ext": ".gif", "animated": True, "nsfw": False, "is_album": False,
         "points": 9000, "title": f"{query} reaction gif", "width": 480, "height": 480, "account_url": "gifuser"},
        {"hash": f"{base}img1", "ext": ".jpg", "animated": False, "nsfw": False, "is_album": False,
         "points": 5000, "title": f"A {query} moment", "width": 700, "height": 600, "account_url": "someuser"},
        {"hash": f"{base}nsfwx", "ext": ".jpg", "animated": False, "nsfw": True, "is_album": False,
         "points": 10, "title": "nope", "width": 500, "height": 500},
        {"hash": f"{base}albumx", "ext": ".jpg", "animated": False, "nsfw": False, "is_album": True,
         "points": 3000, "title": "album", "width": 500, "height": 500},
    ]


class ClipRiskProvider:
    """Fake Commons WebM search, Imgur public search, a blocked Reddit, and the media hosts."""

    def __init__(self) -> None:
        self.calls: list[str] = []
        self.seed = 500

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.calls.append(str(request.url))
        host = request.url.host
        if host == "commons.wikimedia.org":
            gsrsearch = request.url.params.get("gsrsearch", "")
            video = "filetype:video" in gsrsearch
            return httpx.Response(200, json={"query": {"pages": commons_video_pages(gsrsearch) if video else []}})
        if host == "imgur.com":
            return httpx.Response(200, json={"data": imgur_rows(request.url.params.get("q", ""))})
        if host == "www.reddit.com":
            return httpx.Response(403, text="blocked")  # Reddit blocks anonymous reads from most hosts now
        if host == "upload.wikimedia.org":
            return httpx.Response(200, content=WEBM_BYTES, headers={"content-type": "video/webm"})
        if host == "i.imgur.com":
            if request.url.path.endswith(".gif"):
                return httpx.Response(200, content=gif(), headers={"content-type": "image/gif"})
            self.seed += 1
            return httpx.Response(200, content=encode(photo(700, 600, seed=self.seed), "JPEG"))
        return httpx.Response(404)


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


def test_imgur_risk_lane_stages_credited_animations_for_the_clip_recipe(ctx, store, clip_web):
    _, http = clip_web
    configure(ctx, sources=(), topics=("funny cat",), risk_sources=("imgur",), per_run=4)
    harvest.run(ctx, http=http, rng=random.Random(6))
    rows = [r for r in store.rows("source_images") if r["site"] == "imgur"]
    assert rows and all(r["collector"] == "harvest" and r["license"] and r["page_url"] for r in rows)
    assert any(r["mime"] == "image/gif" for r in rows)  # animated imgur posts feed the clip recipe
    urls = " ".join(r["source_url"] for r in rows)
    assert "nsfw" not in urls and "album" not in urls  # nsfw and album entries are never staged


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
