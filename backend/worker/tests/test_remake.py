"""`stickerworker remake` on the local store: replace a live sticker, keep its packs, delete nothing."""
from __future__ import annotations

import json

import pytest
from samples import photo
from test_player import boxed, scene, with_player
from test_words import CHILD, CLAP, add_clip

from stickerworker import cli
from stickerworker.ai.fake import FakeAI
from stickerworker.imaging import clip, compose
from stickerworker.imaging.encode import encode_animated
from stickerworker.pipeline import create, remake
from stickerworker.pipeline.gate import QualityGate
from stickerworker.settings import parse_settings
from stickerworker.store import DryRunStore

SCENE = {**CLAP, "kind": "scene"}


def publish_old(ctx, store, row: dict) -> dict:
    """A sticker as it was made before the rule: always with our line."""
    ctx.settings = parse_settings({"recipes": {"bare_reactions": False}, "publish_policy": {"adult_caption_share": 0}})
    before = {s["id"] for s in store.rows("stickers")}
    fields, _ = create.process(ctx, row, [], 1, QualityGate(ctx))
    store.update_source(row["id"], fields)
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 0}})
    [made] = [s for s in store.rows("stickers") if s["id"] not in before]
    assert made["caption"] and "words" not in made["quality_signals"]
    store.update_sticker(made["id"], {"published_at": "2026-12-01T00:00:00+00:00"})
    return store.sticker(made["id"])


def pack_of(store, *ids: str) -> str:
    pack = store.insert_pack({"title": "Taali", "slug": "taali", "category": "reactions", "kind": "animated",
                              "status": "published"})
    store.add_pack_items([{"pack_id": pack["id"], "sticker_id": i, "position": 3 + n} for n, i in enumerate(ids)])
    return pack["id"]


def live(store) -> list[dict]:
    return store.rows("stickers", "status = 'published'")


def test_a_needless_line_goes_and_the_new_sticker_takes_the_old_ones_place(ctx, store):
    old = publish_old(ctx, store, add_clip(store, 401, **CLAP))
    pack = pack_of(store, old["id"])
    summary = remake.run(ctx)
    [made] = summary["replaced"]
    [new] = live(store)
    assert made == {"old": old["id"], "new": new["id"], "reason": "no_words", "caption": old["caption"], "packs": 1}
    assert new["caption"] is None and new["description"] and new["published_at"] == old["published_at"]
    assert new["quality_signals"]["replaces"] == old["id"] and new["source_id"] == old["source_id"]
    hidden = store.sticker(old["id"])  # still there, with its file
    assert (hidden["status"], hidden["hidden_reason"]) == ("hidden", "replaced:no_words")
    assert store.download("stickers", hidden["file_path"])
    places = {i["sticker_id"]: i["position"] for i in store.pack_items([pack])}
    assert places[new["id"]] == places[old["id"]] == 3
    assert store.packs()[0]["sticker_count"] == 1
    assert remake.run(ctx)["replaced"] == []  # nothing left to do


def test_a_line_about_faith_goes_even_where_words_were_wanted(ctx, store):
    old = publish_old(ctx, store, add_clip(store, 440, **SCENE))
    store.update_sticker(old["id"], {"caption": "Jab baraat mein beef ho", "quality_signals": {"words": "needed"}})
    [made] = remake.run(ctx)["replaced"]
    [new] = live(store)
    assert made["reason"] == "touchy_line" and new["caption"] is None
    assert store.sticker(old["id"])["hidden_reason"] == "replaced:touchy_line"


def test_two_lines_on_one_picture_become_one_sticker(ctx, store):
    row = add_clip(store, 402, **CLAP)
    first = publish_old(ctx, store, row)
    twin = store.insert_sticker({**{k: v for k, v in first.items() if k != "search_text"}, "id": "twin",
                                 "file_path": "twin.webp", "sha256": "f" * 64, "caption": "Another line"})
    pack = pack_of(store, first["id"], twin["id"])
    assert len(remake.run(ctx)["replaced"]) == 2
    [new] = live(store)
    assert [i["sticker_id"] for i in store.pack_items([pack])].count(new["id"]) == 1


def test_a_run_that_stopped_halfway_is_finished_by_the_next(ctx, store, monkeypatch):
    old = publish_old(ctx, store, add_clip(store, 403, **CLAP))
    pack = pack_of(store, old["id"])
    with monkeypatch.context() as patch:
        patch.setattr(store, "add_pack_items", lambda rows: (_ for _ in ()).throw(remake.StoreError("down")))
        assert "down" in remake.run(ctx)["kept"][old["id"]]
    assert len(live(store)) == 2  # the old one is hidden last, so nothing was lost
    assert len(remake.run(ctx)["replaced"]) == 1
    [new] = live(store)
    assert new["id"] in {i["sticker_id"] for i in store.pack_items([pack])}


@pytest.mark.parametrize("fields", [CHILD, SCENE, {**CLAP, "sticker_score": 6}])
def test_what_needs_its_line_keeps_it(ctx, store, fields):
    old = publish_old(ctx, store, add_clip(store, 404, **fields))
    assert remake.run(ctx)["replaced"] == []
    assert remake.run(ctx, [old["id"]])["kept"] == {old["id"]: "nothing_to_change"}
    assert store.sticker(old["id"])["status"] == "published"


def test_an_18plus_line_a_chosen_line_and_a_taken_down_source_stay(ctx, store):
    old = publish_old(ctx, store, add_clip(store, 405, **CLAP))
    store.update_sticker(old["id"], {"rating": "adult"})
    assert remake.run(ctx)["replaced"] == []
    store.update_sticker(old["id"], {"rating": "general", "quality_signals": {"words": "caption:strong_line"}})
    assert remake.run(ctx)["replaced"] == []
    store.update_sticker(old["id"], {"quality_signals": {}})
    store.add_takedown(reason="asked", sha256=store.source(old["source_id"])["sha256"])
    ctx._takedowns = None  # read once per run
    assert remake.run(ctx)["kept"] == {old["id"]: "takedown"}
    assert live(store)[0]["id"] == old["id"]


def test_a_sticker_taken_down_while_it_is_remade_does_not_come_back(ctx, store, monkeypatch):
    old = publish_old(ctx, store, add_clip(store, 408, **CLAP))
    assert ctx.takedowns is not None  # read at the start of the run
    real = remake.Remaker._draft

    def meanwhile(self, sticker, row, *rest):
        draft = real(self, sticker, row, *rest)
        store.update_sticker(old["id"], {"status": "taken_down"})
        store.update_source(row["id"], {"status": "taken_down"})
        store.add_takedown(reason="asked", sha256=row["sha256"])
        return draft

    monkeypatch.setattr(remake.Remaker, "_draft", meanwhile)
    assert remake.run(ctx)["kept"] == {old["id"]: "changed_meanwhile"}
    assert live(store) == [] and len(store.rows("stickers")) == 1


def test_a_takedown_while_the_judge_looks_hides_the_new_one(ctx, store, monkeypatch):
    old = publish_old(ctx, store, add_clip(store, 411, **CLAP))
    real = create.publish_draft

    def meanwhile(*args, **kwargs):
        result = real(*args, **kwargs)
        store.update_sticker(old["id"], {"status": "taken_down"})
        return result

    monkeypatch.setattr(create, "publish_draft", meanwhile)
    summary = remake.run(ctx)
    assert summary["replaced"] == [] and summary["kept"] == {old["id"]: "changed_meanwhile"}
    assert live(store) == []


def test_a_refused_remake_is_judged_once(ctx, store, monkeypatch):
    old = publish_old(ctx, store, add_clip(store, 409, **CLAP))
    asked = []
    monkeypatch.setattr(QualityGate, "held_by_judge", lambda self, report: asked.append(1) or "judge_other")
    assert remake.run(ctx)["kept"] == {old["id"]: "rejected:judge_other"}
    assert remake.run(ctx)["kept"] == {} and len(asked) == 1
    assert remake.run(ctx, [old["id"]])["kept"] and len(asked) == 2  # named: tried again


def test_a_wordless_sticker_takes_the_place_of_its_own_lane_only(ctx, store):
    general = publish_old(ctx, store, add_clip(store, 410, **CLAP))
    adult = {k: v for k, v in general.items() if k != "search_text"}
    store.insert_sticker({**adult, "id": "adult", "file_path": "adult.webp", "sha256": "f" * 64, "rating": "adult",
                          "caption": "Jab baraat mein beef ho", "published_at": "2026-11-01T00:00:00+00:00"})
    pack = pack_of(store, "adult")
    summary = remake.run(ctx)
    assert [made["old"] for made in summary["replaced"]] == [general["id"]]
    assert summary["kept"] == {"adult": "lane_would_change"}
    assert [i["sticker_id"] for i in store.pack_items([pack])] == ["adult"]


def redraw(store, sticker: dict, row: dict, frames) -> None:
    """The live file as an older worker made it (controls and bars and all), and its source as collected."""
    made = compose.to_canvas(frames, box_h=380)[0]
    store.upload("stickers", sticker["file_path"], encode_animated(made, [100] * len(made)), "image/webp")
    store.upload("sources", row["storage_path"], encode_source(frames), "image/webp")


def encode_source(frames) -> bytes:
    import io

    buffer = io.BytesIO()
    frames[0].save(buffer, format="WEBP", save_all=True, append_images=frames[1:], duration=100, loop=0, quality=95)
    return buffer.getvalue()


@pytest.mark.parametrize("reason", ["bars", "player_controls"])
def test_bars_and_controls_go_and_the_line_stays(ctx, store, reason):
    row = add_clip(store, 406, **SCENE)
    store.update_source(row["id"], {"mime": "image/webp"})
    old = publish_old(ctx, store, store.source(row["id"]))
    size = (300, 420) if reason == "player_controls" else (320, 220)
    frames = scene(24, size)
    frames = ([boxed(f, 0, 25, 0, 25) for f in frames] if reason == "bars"
              else [with_player(f) for f in frames[:6]] + frames[6:])
    redraw(store, old, row, frames)
    assert remake.seen_on(store.download("stickers", old["file_path"])) == reason
    [made] = remake.run(ctx)["replaced"]
    new = store.sticker(made["new"])
    assert made["reason"] == reason and new["caption"] == old["caption"] and new["recipe"] == "caption"
    assert remake.seen_on(store.download("stickers", new["file_path"])) == ""
    assert store.sticker(old["id"])["hidden_reason"] == f"replaced:{reason}"
    assert remake.run(ctx)["replaced"] == []


def test_the_kept_line_goes_past_the_safety_judge_again(ctx, store, monkeypatch):
    row = add_clip(store, 407, **SCENE)
    store.update_source(row["id"], {"mime": "image/webp"})
    old = publish_old(ctx, store, store.source(row["id"]))
    redraw(store, old, row, [boxed(f, 0, 25, 0, 25) for f in scene(24, (320, 220))])
    monkeypatch.setattr(FakeAI, "judge_captions", lambda self, analysis, captions: [False] * len(captions))
    assert remake.run(ctx)["kept"] == {old["id"]: "line_not_allowed_any_more"}
    ctx.ai = None
    assert "caption_safety_waiting" in remake.run(ctx)["kept"][old["id"]]
    assert [s["id"] for s in live(store)] == [old["id"]]


def test_the_picture_area_of_a_finished_sticker():
    frames = [photo(400, 300, seed=2)] * 2
    made = compose.clip_composed(frames, "Kya baat hai")
    area = remake.picture_area(made.frames[0])
    _, box = compose.to_canvas(frames, box_h=480 - made.layout.height - 6)
    assert area is not None and all(abs(a - b) <= 10 for a, b in zip(area, box, strict=True))
    assert clip.has_visible_motion(frames) is False


def test_a_dry_run_writes_nothing_live(ctx, store, tmp_path):
    old = publish_old(ctx, store, add_clip(store, 408, **CLAP))
    pack_of(store, old["id"])
    before = store.rows("stickers"), store.rows("pack_items")
    ctx.store = DryRunStore(store, tmp_path / "preview")
    assert len(remake.run(ctx)["replaced"]) == 1
    assert (store.rows("stickers"), store.rows("pack_items")) == before
    assert list((tmp_path / "preview" / "stickers").glob("*.webp"))


def test_cutouts_only_leaves_the_rest_alone(ctx, store):
    clip_sticker = publish_old(ctx, store, add_clip(store, 441, **CLAP))
    assert remake.run(ctx, cutouts=True)["looked_at"] == 0
    store.update_sticker(clip_sticker["id"], {"recipe": "cutout", "kind": "static"})
    assert remake.run(ctx, cutouts=True)["looked_at"] == 1


def test_the_command_is_a_dry_run_unless_told(ctx, store, tmp_path, capsys):
    old = publish_old(ctx, store, add_clip(store, 409, **CLAP))
    base = ["remake", "--local", str(store.root), "--out", str(tmp_path / "o")]
    assert cli.main([*base, old["id"]]) == 0
    assert json.loads(capsys.readouterr().out)["dry_run"] is True
    assert store.sticker(old["id"])["status"] == "published"
    assert cli.main([*base, "--apply"]) == 0
    assert store.sticker(old["id"])["status"] == "hidden"
    assert cli.main([*base, "b2514745"]) == 2  # a short id could name another sticker
    assert cli.main([*base, "--apply", "--dry-run"]) == 2
