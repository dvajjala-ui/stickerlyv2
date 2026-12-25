"""Does a picture need words? (pipeline/words.py, 24 Dec 2026) and what create makes of the answer."""
from __future__ import annotations

import json

import numpy as np
import pytest
from conftest import make_analysis
from samples import encode, gif, photo
from test_create import add_analyzed_clip

from stickerworker.ai.base import AIUnavailable, Ranking
from stickerworker.ai.fake import FakeAI
from stickerworker.ai.prompts import ANALYZE_SYSTEM
from stickerworker.ai.schemas import analysis_schema
from stickerworker.analysis import Caption, normalize_analysis, plain_description, without_frame_numbers
from stickerworker.imaging import clip, compose
from stickerworker.pipeline import create, words
from stickerworker.pipeline.gate import QualityGate
from stickerworker.pipeline.rank import feed_rank
from stickerworker.pipeline.recipes import plan_recipes
from stickerworker.settings import parse_settings
from stickerworker.textutil import printed_words

CLAP = {"kind": "reaction", "sticker_score": 9, "mood": ("smug",), "description": "A man in a suit claps slowly.",
        "works_without_words": None}
CHILD = {"minors_likely": True, "real_person": True, "sticker_score": 9, "works_without_words": None}


@pytest.mark.parametrize(("fields", "choice", "why"), [
    (CLAP, words.BARE, "strong_reaction"),
    ({**CLAP, "sticker_score": 8}, words.BARE, "clear_gesture"),
    ({**CLAP, "sticker_score": 8, "mood": ("relaxed",), "description": "A man sits on a sofa."},
     words.NEEDED, "says_little"),
    ({**CLAP, "sticker_score": 8, "description": "A smug man explaining something."}, words.NEEDED, "talking"),
    ({**CLAP, "sticker_score": 7}, words.NEEDED, "weak_alone"),
    ({**CLAP, "kind": "scene"}, words.NEEDED, "scene"),
    ({**CLAP, "category": "dark"}, words.NEEDED, "adult_joke"),
    # the model's own answer, when the analysis has one
    ({**CLAP, "sticker_score": 7, "works_without_words": True}, words.BARE, "model_wants_no_words"),
    ({**CLAP, "sticker_score": 6, "works_without_words": True}, words.NEEDED, "weak_alone"),
    ({**CLAP, "works_without_words": False}, words.NEEDED, "model_wants_words"),
    # a real child is never bare, whatever the model says, famous or not
    ({**CHILD, "works_without_words": True}, words.NEEDED, "child"),
    ({**CHILD, "public_figure": "A Child Star"}, words.NEEDED, "child"),
    ({"kind": "baby", "sticker_score": 9, "works_without_words": None}, words.NEEDED, "child"),
])
def test_which_pictures_need_words(fields, choice, why):
    assert words.choose(make_analysis(**fields)) == (choice, why)


def test_a_blank_template_and_an_18plus_source_always_get_a_line():
    assert words.choose(make_analysis(**CLAP), template=True)[0] == words.NEEDED
    assert words.choose(make_analysis(**CLAP), adult=True) == (words.NEEDED, "adult_joke")


def plan(analysis, **options):
    return plan_recipes(analysis, **{"animated_source": False, "cutout_available": True, "clip_enabled": True,
                                     "bare": True, **options})


def test_the_plan_for_a_strong_reaction():
    strong = make_analysis(**CLAP)
    assert (plan(strong).recipes, plan(strong).words) == (("direct",), words.BARE)
    assert plan(strong, animated_source=True).words == words.BARE
    assert plan(make_analysis(**CLAP, best_recipe="cutout")).recipes == ("cutout",)
    assert (plan(strong, try_caption=True).recipes, plan(strong, try_caption=True).words) == (("caption",),
                                                                                           words.STRONG)
    assert plan(strong, bare=False).recipes == ("caption",)  # the owner's switch
    assert plan(strong, template=True).recipes == ("caption",)
    assert plan(strong, drawn=True).words == words.NEEDED and plan(strong, drawn=True).recipes == ("caption",)
    assert plan(strong, finished=True).words == words.NEEDED
    child = plan(make_analysis(**CHILD))
    assert (child.recipes, child.words) == (("caption",), words.NEEDED)


def test_settings_default_on_and_old_rows_read():
    assert parse_settings({}).recipes.bare_reactions and parse_settings({}).recipes.caption_share == 0.25
    live = parse_settings({"recipes": {"motion": False, "clip": True, "clip_review": "auto"}}).recipes
    assert live.bare_reactions and live.caption_share == 0.25
    off = parse_settings({"recipes": {"bare_reactions": False, "caption_share": 7}}).recipes
    assert not off.bare_reactions and 0 <= off.caption_share <= 1


def test_the_new_analysis_field_is_asked_for_and_optional():
    item = analysis_schema(["reactions"])["properties"]["images"]["items"]
    assert "works_without_words" in item["required"] and "works_without_words" in ANALYZE_SYSTEM
    stored = {**make_analysis().to_json(), "works_without_words": True}
    assert normalize_analysis(stored, ["reactions"]).works_without_words is True
    assert normalize_analysis({**stored, "works_without_words": "maybe"}, ["reactions"]).works_without_words is None
    del stored["works_without_words"]
    assert normalize_analysis(stored, ["reactions"]).works_without_words is None


@pytest.mark.parametrize(("said", "kept"), [
    ("A grid of six frames showing a man in a car.", "A man in a car."),
    ("A 5-panel clip of a dancing skeleton.", "A dancing skeleton."),
    ("A six-panel grid showing a bald man.", "A bald man."),
    ("A man points to his temple in a sequence of frames.", "A man points to his temple."),
    ("A man is shown in a six-panel grid, typing fast.", "A man, typing fast."),
    ("A numbered grid displaying six variations of a pink cat with heart eyes.", "A pink cat with heart eyes."),
    ("Six variations of a brown cartoon cat face.", "A brown cartoon cat face."),
    ("A woman clips a grid of wires.", "A woman clips a grid of wires."),
])
def test_the_label_describes_the_picture_and_not_the_grid(said, kept):
    assert plain_description(said) == kept


@pytest.mark.parametrize(("read", "frames", "kept"), [
    ("1 2 3 4 5 6", 6, ""),
    ("1 2 3 4 5 6 @ARC021", 6, "@ARC021"),       # the stamp stays in the reading: the credit check needs it
    ("1\n2\n3\n4 Chal hat", 4, "Chal hat"),
    ("Bas 5 minute", 6, "Bas 5 minute"),
    ("1 2 3 GO", 6, "1 2 3 GO"),                 # the clip's own count, not our row of six
    ("1 2 3 4 5 6 7", 6, "1 2 3 4 5 6 7"),
    ("1 2 3 4 5 6", None, "1 2 3 4 5 6"),        # a still has no numbers of ours
])
def test_our_frame_numbers_are_not_the_stickers_words(read, frames, kept):
    out = without_frame_numbers(make_analysis(has_text=True, text=read, language="en"), frames)
    assert (out.text, out.has_text, out.language) == (kept, bool(kept), "en" if kept else "none")


@pytest.mark.parametrize(("read", "kept"), [
    ("STICKERS", ""), ("STJCKERS @ARCO21", ""), ("STJLICKERS", ""), ("Stinkers", "Stinkers"), ("@mydhav", ""), ("", ""),
    ("jorge @NoOneCorrectMe Legit batman", "jorge Legit batman"), ("Stickers chahiye?", "Stickers chahiye?"),
    ("Achaaaaaa jiii 😂", "Achaaaaaa jiii 😂"),
])
def test_a_channels_stamp_is_not_the_stickers_words(read, kept):
    assert printed_words(read) == kept


def add_clip(store, seed: int, **fields) -> dict:
    sid = add_analyzed_clip(store, seed, frames_analyzed=6)
    row = store.source(sid)
    store.update_source(sid, {"analysis": {**row["analysis"], **json.loads(json.dumps(fields))}})
    return store.source(sid)


def share(ctx, value: float) -> None:
    ctx.settings = parse_settings({"recipes": {"caption_share": value}})


def test_a_strong_clip_goes_out_bare_without_asking_the_writer(ctx, store, monkeypatch):
    share(ctx, 0)
    monkeypatch.setattr(FakeAI, "write_captions", lambda self, request: pytest.fail("no line is needed"))
    row = add_clip(store, 301, **CLAP)
    fields, _ = create.process(ctx, row, [], 5, QualityGate(ctx))
    [sticker] = store.rows("stickers")
    assert fields["status"] == "used" and sticker["recipe"] == "direct" and sticker["caption"] is None
    assert sticker["quality_signals"]["words"] == "no_words:strong_reaction"
    assert sticker["description"] == CLAP["description"] and "claps" in sticker["search_text"]
    assert sticker["rank"] == feed_rank(make_analysis(**CLAP), "a line")  # it does not sink in Discover for it


def test_a_strong_still_goes_out_bare_and_a_weak_one_gets_a_line(ctx):
    share(ctx, 0)
    row = {"id": "s", "sha256": "ab", "mime": "image/jpeg"}
    data = encode(photo(), "JPEG")
    for score, caption in ((9, False), (6, True)):
        analysis = make_analysis(**{**CLAP, "sticker_score": score})
        plan = create.plan_for(ctx, row, analysis)
        [draft] = [d for d in create.render(ctx, row, analysis, plan, data, []) if not d.caption
                   or d.caption.rating == "general"]
        assert (draft.caption is not None) is caption
        assert create.words_note(plan, draft) == ("caption:weak_alone" if caption else "no_words:strong_reaction")


class Writer(FakeAI):
    fits = (9, 6)

    def write_captions(self, request):
        return [Caption("Taali bajao iske liye", fit=self.fits[0]), Caption("Kya baat hai bhai", fit=self.fits[1])]

    def rank_captions(self, analysis, captions):
        return Ranking((0, 1))


@pytest.mark.parametrize(("fits", "note"), [((9, 6), "caption:strong_line"), ((7, 6), "no_words:strong_reaction")])
def test_the_share_wears_only_a_truly_strong_line(ctx, store, monkeypatch, fits, note):
    share(ctx, 1)
    ctx.ai = Writer()
    monkeypatch.setattr(Writer, "fits", fits)
    create.process(ctx, add_clip(store, 302, **CLAP), [], 5, QualityGate(ctx))
    [sticker] = store.rows("stickers")
    assert sticker["quality_signals"]["words"] == note
    assert (sticker["caption"] is None) is note.startswith("no_words")


def test_a_strong_reaction_does_not_wait_for_the_caption_judge(ctx, store, monkeypatch):
    share(ctx, 1)

    def down(self, analysis, captions):
        raise AIUnavailable("rate limited")

    monkeypatch.setattr(FakeAI, "judge_captions", down)
    gate = QualityGate(ctx)
    for seed in (303, 304):
        fields, _ = create.process(ctx, add_clip(store, seed, **CLAP, tags=["clap", str(seed)]), [], 5, gate)
        assert fields["status"] in ("used", "rejected")  # the second is the same file: rejected as a duplicate
    assert gate.caption_judge_down and [s["caption"] for s in store.rows("stickers")] == [None]


def test_a_childs_clip_is_still_never_bare(ctx, store, monkeypatch):
    share(ctx, 0)
    monkeypatch.setattr(FakeAI, "write_captions", lambda self, request: [])
    row = add_clip(store, 305, **{**CHILD, "works_without_words": True})
    fields, _ = create.process(ctx, row, [], 5, QualityGate(ctx))
    assert store.rows("stickers") == [] and fields["last_error"] == "private_child_without_caption"
    # and no way around the plan: a child's clip without a line makes nothing
    assert create._clip(ctx, make_analysis(**CHILD), gif(), "image/gif", [], (), adult_floor=False,
                        wear=words.BARE) == []


def visible(image) -> float:
    return float((np.asarray(image)[..., 3] > 0).mean())


def test_a_bare_sticker_fills_the_canvas():
    frames = clip.clip_frames(gif(), "image/gif")
    bare = compose.clip_composed(frames, None).frames[0]
    lined = compose.clip_composed(frames, "Kal meeting kab hai", "Maine toh best try kiya")
    x0, y0, x1, y1 = bare.getchannel("A").getbbox()
    assert (x1 - x0, y1 - y0) == (480, 480)  # 512 less the 16 px margin on every side
    assert visible(bare) > 0.85
    picture = compose.to_canvas(frames, box_h=300)[1]
    assert lined is not None and (x1 - x0) * (y1 - y0) > 2 * (picture[2] - picture[0]) * (picture[3] - picture[1])


def test_a_transparent_clip_loses_its_empty_space():
    small = []
    for step in range(4):
        frame = photo(60, 60, seed=step).convert("RGBA")
        page = compose.blank()
        page.alpha_composite(frame, (200 + 10 * step, 220))
        small.append(page)
    made = compose.clip_composed(small, None)
    boxes = [f.getchannel("A").getbbox() for f in made.frames]
    assert min(b[0] for b in boxes) <= 17 and max(b[2] for b in boxes) >= 495
