"""Catalog-first reaction packs: preview the real catalog, then make only what is missing (pipeline/theme_gaps.py)."""
from __future__ import annotations

import dataclasses
import hashlib
import json

from conftest import make_analysis
from samples import encode, photo

from stickerworker.cli import main
from stickerworker.pipeline import create, theme_gaps
from stickerworker.settings import PackTheme, parse_settings

THEME = PackTheme("playful", "baby", "Playful Reactions", "Wholesome reactions", (),
                  reactions=(("Sleepy", "neend"), ("Thankful", "thank you", "shukriya"), ("Laugh", "hahaha")))


def sticker(sid: str, caption: str, *, kind: str = "static", **extra):
    return {"id": sid, "status": "published", "rating": "general", "category": "baby", "kind": kind, "bytes": 20_000,
            "caption": caption, "description": "", "tags": [], "quality": 7, "source_id": f"src-{sid}",
            "sha256": sid * 8, **extra}


def test_preview_reports_covered_and_missing_reactions_per_format():
    published = [sticker("a", "Neend aa rahi hai"), sticker("b", "Hahaha mast"),
                 sticker("c", "Thank you ji", rating="adult"),        # wrong lane: does not count
                 sticker("d", "Shukriya", category="office")]        # wrong category: does not count
    static, animated = theme_gaps.preview([THEME], published, 15)
    assert static.covered == (("Sleepy", "a"), ("Laugh", "b"))
    assert static.missing == ("Thankful",)
    assert animated.missing == ("Sleepy", "Thankful", "Laugh")
    gaps = theme_gaps.gaps([THEME], [static])
    assert [(g.reaction, g.aliases) for g in gaps] == [("Thankful", ("Thankful", "thank you", "shukriya"))]


def source(sid: str, **analysis):
    data = {"category": "baby", "nsfw": "none", "description": "", "tags": [], "mood": [], **analysis}
    return {"id": sid, "mime": "image/jpeg", "frames": 1, "analysis": data}


def test_a_source_fills_a_gap_only_by_its_own_reading_and_in_the_themes_lane():
    gap = theme_gaps.Gap("playful", "baby", "static", "Thankful", ("Thankful", "thank you", "shukriya"))
    assert theme_gaps.source_matches(source("1", metadata={"reaction": "thank you"}), gap)
    assert theme_gaps.source_matches(source("2", reply_context="Shukriya beta"), gap)
    assert not theme_gaps.source_matches(source("3", tags=["thanks giving"]), gap)          # not the alias
    assert not theme_gaps.source_matches(source("4", category="office", tags=["shukriya"]), gap)
    assert not theme_gaps.source_matches(source("5", nsfw="suggestive", tags=["shukriya"]), gap)
    moving = {**source("6", tags=["shukriya"]), "frames": 12}
    assert not theme_gaps.source_matches(moving, gap)                                       # static gap
    picks = theme_gaps.gap_sources([source("1", tags=["shukriya"]), source("2", tags=["shukriya"])], [gap, gap], 5)
    assert [row["id"] for _, row in picks] == ["1", "2"]  # one source per gap, never the same source twice


def add_source(store, seed: int, analysis: dict, topic: str | None = None) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    return store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                                "site": "upload", "status": "analyzed", "prescreen_score": 6.0, "topic_hint": topic,
                                "analysis": analysis})["id"]


def baby(**overrides) -> dict:
    return make_analysis(kind="baby", category="baby", **overrides).to_json()


def test_gap_mode_leases_the_matching_sources_first(ctx, store):
    sleepy = add_source(store, 1, baby(tags=("neend", "baby")))
    plain = add_source(store, 2, baby(tags=("baby",)))
    adult = add_source(store, 3, baby(tags=("hahaha",)), topic="dirty jokes")  # an 18+ topic never fills a slot
    ctx.settings = dataclasses.replace(ctx.settings, pack_themes=(THEME,), create_gaps=True)
    claimed = create.claim_gap_sources(ctx, 5, None)
    assert [row["id"] for row in claimed] == [sleepy]
    assert store.source(sleepy)["locked_until"] is not None
    assert store.source(plain)["locked_until"] is None and store.source(adult)["locked_until"] is None
    assert create.claim_gap_sources(ctx, 5, None) == []  # already leased: not claimed twice


def test_gap_mode_is_off_unless_asked():
    assert parse_settings({}).create_gaps is False
    assert parse_settings({"create_focus": {"gaps": True}}).create_gaps is True
    assert parse_settings({"create_focus": {"gaps": "yes"}}).create_gaps is False


def test_theme_gaps_command_reads_and_writes_nothing(store, tmp_path, capsys, monkeypatch):
    monkeypatch.setenv("STICKERWORKER_NO_DOTENV", "1")
    add_source(store, 4, baby(tags=("shukriya",)))
    themes = tmp_path / "themes.json"
    themes.write_text(json.dumps([{"id": "playful", "category": "baby", "title": "Playful Reactions",
                                   "description": "Wholesome", "reactions": [["Thankful", "shukriya"]]}]))
    before = store.peek_sources("analyzed", 10)
    assert main(["theme-gaps", "--local", str(store.root), "--themes", str(themes)]) == 0
    out = json.loads(capsys.readouterr().out)
    assert out["missing"] == 2 and out["fillable_now"][0]["reaction"] == "Thankful"
    assert store.peek_sources("analyzed", 10) == before
