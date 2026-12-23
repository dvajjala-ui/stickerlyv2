"""Recipe planning and caption sourcing."""
from __future__ import annotations

import dataclasses
import json

import pytest
from conftest import make_analysis

from stickerworker.ai.base import AIUnavailable, CaptionRequest
from stickerworker.ai.prompts import caption_messages
from stickerworker.analysis import Caption
from stickerworker.pipeline.captions import (
    ADULT_VARIANTS,
    CaptionHistory,
    CaptionSafetyWaiting,
    adult_wanted,
    choose,
    ending,
    get_captions,
    share_pick,
    weak_caption,
)
from stickerworker.pipeline.recipes import plan_recipes


@pytest.mark.parametrize("best", ["caption", "cutout", "direct"])
def test_pictures_with_text_always_go_direct(best):
    plan = plan_recipes(make_analysis(has_text=True, text="WHEN THE WIFI DROPS", best_recipe=best),
                        animated_source=False, cutout_available=True)
    assert plan.recipes[0] == "direct"
    assert "caption" not in plan.recipes and "cutout" not in plan.recipes


def test_reaction_without_text_gets_caption_and_motion():
    assert plan_recipes(make_analysis(), animated_source=False, cutout_available=False,
                        motion_enabled=True).recipes == ("caption", "motion")


def test_motion_only_for_strong_stickers():
    assert plan_recipes(make_analysis(sticker_score=5), animated_source=False, cutout_available=False,
                        motion_enabled=True).recipes == ("caption",)


def test_animated_recipes_paused_by_default():
    # Owner 2026-11-11: no motion variants, no GIF clips until real video stickers exist.
    assert plan_recipes(make_analysis(), animated_source=False, cutout_available=False).recipes == ("caption",)
    paused = plan_recipes(make_analysis(has_text=True), animated_source=True, cutout_available=True)
    assert paused.recipes == () and paused.reason == "animated_paused"
    assert plan_recipes(make_analysis(), animated_source=True, cutout_available=False,
                        motion_enabled=True).reason == "animated_paused"


def test_cutout_only_when_installed():
    wants_cutout = make_analysis(best_recipe="cutout")
    assert plan_recipes(wants_cutout, animated_source=False, cutout_available=True).recipes[0] == "cutout"
    assert plan_recipes(wants_cutout, animated_source=False, cutout_available=False).recipes[0] == "caption"


def test_animated_sources_become_clips():
    assert plan_recipes(make_analysis(has_text=True), animated_source=True, cutout_available=True,
                        clip_enabled=True).recipes == ("clip",)


@pytest.mark.parametrize("fields", [{"best_recipe": "skip"}, {"best_recipe": "skip", "sticker_score": 3}])
def test_doubtful_pictures_are_used_as_found(fields):
    # Owner decision 2026-12-09: no selection rounds. The model's "skip" no longer drops a picture: a still is
    # published as found (direct), never captioned over or turned into a motion variant.
    plan = plan_recipes(make_analysis(**fields), animated_source=False, cutout_available=True, motion_enabled=True)
    assert plan.recipes == ("direct",) and plan.reason == "model_skip"


@pytest.mark.parametrize("fields", [{"sticker_score": 2}, {"best_recipe": "skip", "sticker_score": 0},
                                    {"best_recipe": "caption", "sticker_score": 1}])
def test_pictures_scored_below_three_are_kept_not_published(fields):
    # TODO 3 (9 Dec): "not a sticker" pictures (cardigans, line graphs) went out on the first run and were taken back.
    # Until the owner decides, a still scored 0 to 2 gets no recipe; create parks it with this reason.
    plan = plan_recipes(make_analysis(**fields), animated_source=False, cutout_available=True, motion_enabled=True)
    assert plan.recipes == () and plan.reason == "low_sticker_score"


@pytest.mark.parametrize("fields", [{"best_recipe": "skip"}, {"sticker_score": 1}])
def test_a_doubtful_blank_template_is_still_captioned(fields):
    plan = plan_recipes(make_analysis(has_text=False, **fields), animated_source=False, cutout_available=True,
                        template=True)
    assert plan.recipes == ("caption",)
    worded = plan_recipes(make_analysis(has_text=True, text="WHEN THE WIFI DROPS", **fields),
                          animated_source=False, cutout_available=True, template=True)
    # A template that already carries its joke is used as found, unless the model scored it below 3 (kept, TODO 3).
    assert worded.recipes == (() if fields.get("sticker_score", 8) < 3 else ("direct",))


@pytest.mark.parametrize("fields", [{"best_recipe": "skip"}, {"best_recipe": "skip", "sticker_score": 3}])
def test_doubtful_clips_still_become_clips_while_clips_are_on(fields):
    assert plan_recipes(make_analysis(**fields), animated_source=True, cutout_available=True,
                        clip_enabled=True).recipes == ("clip",)
    paused = plan_recipes(make_analysis(**fields), animated_source=True, cutout_available=True)
    assert paused.recipes == () and paused.reason == "animated_paused"  # the owner's clip switch still decides


@pytest.mark.parametrize("score", [0, 2])
def test_a_clip_the_model_scores_below_three_is_kept_not_published(score):
    # 9 Dec: a "mind blown" search on Wikimedia brought satellite videos of dust blown over the sea, scored 2. Like
    # such stills they are kept with their analysis until the owner decides (TODO 3), not published as stickers.
    plan = plan_recipes(make_analysis(best_recipe="skip", sticker_score=score), animated_source=True,
                        cutout_available=True, clip_enabled=True)
    assert plan.recipes == () and plan.reason == "low_sticker_score"
    paused = plan_recipes(make_analysis(sticker_score=score), animated_source=True, cutout_available=True)
    assert paused.reason == "animated_paused"  # the owner's clip switch is read first


CHILD_PHOTO = {"real_person": True, "minors_likely": True}


@pytest.mark.parametrize("best", ["skip", "direct"])
@pytest.mark.parametrize("child", [{"minors_likely": True}, {"kind": "baby"}, {"category": "baby"}])
def test_a_plain_photo_of_a_private_child_is_never_published_unchanged(best, child):
    # 9 Dec: five photos of strangers' children (Openverse, Pinterest) went out as found and were taken back.
    plan = plan_recipes(make_analysis(best_recipe=best, real_person=True, **child), animated_source=False,
                        cutout_available=True, motion_enabled=True)
    assert plan.recipes == () and plan.reason == "private_child_photo"


@pytest.mark.parametrize("watermark", ["TUCIAL.COM", "@baby.pics", "\u00a9 Shutterstock"])
def test_a_watermark_does_not_make_a_child_photo_a_meme(watermark):
    # 9 Dec: a retoucher's before/after of a stranger's crying baby went out because "TUCIA.COM" counted as words.
    plan = plan_recipes(make_analysis(best_recipe="skip", has_text=True, text=watermark, **CHILD_PHOTO),
                        animated_source=False, cutout_available=True)
    assert plan.recipes == () and plan.reason == "private_child_photo"


@pytest.mark.parametrize("fields", [
    {"real_person": False},  # a drawing or cartoon of a child
    {"public_figure": "a famous child actor"},
    {"has_text": True, "text": "MUMMY NE MANA KIYA THA"},  # already a meme
    {"template": "success kid"},  # a known meme template
])
def test_children_in_drawings_memes_and_known_templates_are_still_used_as_found(fields):
    plan = plan_recipes(make_analysis(**{"best_recipe": "skip", **CHILD_PHOTO, **fields}), animated_source=False,
                        cutout_available=True)
    assert plan.recipes == ("direct",) and plan.reason == "model_skip"


@pytest.mark.parametrize("watermark", ["@funny.kids.tiktok", "TUCIAL.COM"])
def test_a_private_childs_clip_with_only_a_watermark_is_kept(watermark):
    # A clip with text of its own is never captioned over, so this one would go out unchanged (9 Dec: Pinterest's
    # video pins bring TikTok re-uploads of strangers' children with nothing on them but the uploader's @handle).
    plan = plan_recipes(make_analysis(has_text=True, text=watermark, **CHILD_PHOTO), animated_source=True,
                        cutout_available=True, clip_enabled=True)
    assert plan.recipes == () and plan.reason == "private_child_photo"


@pytest.mark.parametrize("fields", [
    {},  # no text: it becomes a clip, and create publishes it only with our caption on it
    {"has_text": True, "text": "MUMMY NE MANA KIYA THA"},  # already a meme
    {"has_text": True, "text": "@kids.tiktok", "template": "success kid"},  # a known meme template
    {"has_text": True, "text": "@kids.tiktok", "real_person": False},  # a cartoon child
])
def test_other_clips_with_children_still_become_clips(fields):
    plan = plan_recipes(make_analysis(**{**CHILD_PHOTO, **fields}), animated_source=True, cutout_available=True,
                        clip_enabled=True)
    assert plan.recipes == ("clip",)


def test_a_child_photo_the_model_asks_a_caption_for_is_still_captioned():
    # Only the unchanged photo is held back; a caption on a child picture follows the caption rules for children.
    plan = plan_recipes(make_analysis(**CHILD_PHOTO), animated_source=False, cutout_available=False)
    assert plan.recipes == ("caption",)
    blank = plan_recipes(make_analysis(best_recipe="skip", **CHILD_PHOTO), animated_source=False,
                         cutout_available=False, template=True)
    assert blank.recipes == ("caption",)  # a blank meme template is always captioned


def test_choose_keeps_the_first_ranked_caption_per_rating():
    captions = [Caption("हद है यार", "hi"), Caption("Bas kar pagle"), Caption("Raat ko baat", rating="adult"),
                Caption("Second adult", rating="adult")]
    assert [c.text for c in choose(captions)] == ["हद है यार", "Raat ko baat"]
    assert [c.text for c in choose(captions[:2])] == ["हद है यार"]


class SpyAI:
    """Records caption requests; returns a caption set including an unsafe line."""
    provider = "spy"

    def __init__(self, fail_judge: bool = False) -> None:
        self.requests: list[CaptionRequest] = []
        self.fail_judge = fail_judge

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        self.requests.append(request)
        return [Caption("Kya scene hai"), Caption("lund le lo"), Caption("Raat ko baat", style="flirty",
                                                                        rating="adult")]

    def judge_captions(self, analysis, captions):
        if self.fail_judge:
            raise AIUnavailable("budget")
        return [True] * len(captions)


def test_minor_pictures_never_request_or_keep_adult_captions(ctx):
    spy = SpyAI()
    ctx.ai = spy
    found = get_captions(ctx, make_analysis(kind="baby", category="baby", minors_likely=True), [])
    assert spy.requests[0].adult == 0 and spy.requests[0].adult_styles == ()
    assert [c.text for c in found.captions] == ["Kya scene hai"]  # explicit and adult lines filtered


def test_real_people_only_get_non_sexual_adult_styles(ctx):
    spy = SpyAI()
    ctx.ai = spy
    found = get_captions(ctx, make_analysis(real_person=True, category="relationship"), [])
    assert spy.requests[0].adult == ADULT_VARIANTS  # two asked, at most one kept (choose)
    assert set(spy.requests[0].adult_styles) == {"savage", "dark"}
    assert all(c.style != "flirty" for c in found.captions)


@pytest.mark.parametrize("written", [None, [Caption("Bas kar pagle", origin="gpt")]])
def test_no_line_leaves_without_the_safety_judge(ctx, written):
    # Until 23 Dec 2026 these went out on the hard rules alone. The writer's lines and the GPT editor's wait alike.
    ctx.ai = SpyAI(fail_judge=True)
    with pytest.raises(CaptionSafetyWaiting) as waiting:
        get_captions(ctx, make_analysis(), [], written=written)
    assert waiting.value.outage


def test_without_ai_caption_ideas_wait_and_a_picture_without_any_has_nothing_to_judge(ctx):
    ctx.ai = None
    with pytest.raises(CaptionSafetyWaiting):
        get_captions(ctx, make_analysis(caption_ideas=("Sach mein?", "Arre waah")), [])
    found = get_captions(ctx, make_analysis(), [])
    assert (found.captions, found.origin) == ((), "none")


def test_when_the_writer_fails_stored_ideas_are_used_once_judged(ctx, monkeypatch):
    def writer_down(request):
        raise AIUnavailable("writer down")

    monkeypatch.setattr(ctx.ai, "write_captions", writer_down)
    found = get_captions(ctx, make_analysis(caption_ideas=("Sach mein?", "Arre waah")), [])
    assert found.origin == "ideas" and found.captions[0].text == "Sach mein?"


# Live Discover lines the owner flagged as generic/explainer (2026-12-03): none of them is a sendable reply.
@pytest.mark.parametrize("line, reason", [
    ("Kya hua, boss? Mood off hai?", "weak_opener"),
    ("Chai ki thandi, dog ki nind", "describes_picture"),
    ("Ullu ka eye contact, boss!", "describes_picture"),
    ("Kuch bhi nahi, bas dekho.", "filler"),
    ("Me when the chai is cold", "weak_opener"),
    ("Ye toh bilkul wahi scene hai jo kal hua tha", "too_long"),
    ("Yeh baat samajh le, warna... *wink*", "stage_direction"),  # a live 18+ caption, seen on the S24 (10 Dec)
    ("*sips chai* Haan bolo", "stage_direction"),
    ("Jab baraat mein beef ho", "touches_faith"),  # live until 24 Dec 2026
])
def test_flagged_generic_lines_are_dropped(line, reason):
    assert weak_caption(line) == reason


@pytest.mark.parametrize("line", ["Aaj mujhse baat mat karna", "Chai ke bina system down", "Main kuch nahi bolunga",
                                  "Bas kar pagle rulayega kya", "Sach mein?", "Kya f*ck hai yaar",
                                  "Hey Bhagwan, bacha lo"])
def test_short_send_as_reply_lines_pass_the_craft_gate(line):
    assert weak_caption(line) is None


def test_craft_gate_runs_on_writer_output(ctx, monkeypatch):
    spy = SpyAI()
    ctx.ai = spy
    lines = ["Ullu ka eye contact, boss!", "Kya hua, boss? Mood off hai?", "Main sab dekh raha hoon"]
    monkeypatch.setattr(spy, "write_captions", lambda request: [Caption(line) for line in lines])
    found = get_captions(ctx, make_analysis(), [])
    assert [c.text for c in found.captions] == ["Main sab dekh raha hoon"]


def test_caption_request_carries_the_topic(ctx):
    spy = SpyAI()
    ctx.ai = spy
    get_captions(ctx, make_analysis(topic="exam result"), [])
    assert json.loads(caption_messages(spy.requests[0])[1]["content"])["topic"] == "exam result"


def test_writer_can_choose_to_keep_a_reaction_caption_free(ctx, monkeypatch):
    spy = SpyAI()
    ctx.ai = spy
    monkeypatch.setattr(spy, "write_captions", lambda request: [])
    found = get_captions(ctx, make_analysis(caption_ideas=("Sach mein?",)), [])
    assert found.origin == "ai" and found.captions == ()


# --------------------------------------------------------------------- 18+ humour share (owner 2026-12-08)

def with_share(ctx, share, *, lane=True):
    ctx.settings = dataclasses.replace(ctx.settings, publish=dataclasses.replace(
        ctx.settings.publish, adult_caption_share=share, adult_lane=lane))
    return ctx


def test_share_pick_is_stable_per_source_and_close_to_the_share():
    keys = [f"source-{i}" for i in range(2000)]
    half = [share_pick(key, 0.5) for key in keys]
    assert 900 <= sum(half) <= 1100 and half == [share_pick(key, 0.5) for key in keys]  # a rerun asks the same
    assert sum(share_pick(key, 0.1) for key in keys) < sum(half)
    assert share_pick("x", 1.0) and not share_pick("x", 0.0) and not share_pick("", 1.0)


def test_adult_variants_are_asked_for_a_share_of_everyday_humour_sources(ctx):
    office = make_analysis(category="office")
    assert adult_wanted(with_share(ctx, 1.0), office, source_key="a")
    assert not adult_wanted(with_share(ctx, 0.0), office, source_key="a")
    assert adult_wanted(with_share(ctx, 0.0), make_analysis(category="dark"), source_key="a")  # 18+ categories: always
    assert adult_wanted(with_share(ctx, 0.0), office, source_key="a", adult_floor=True)  # an 18+ topic or search
    assert not adult_wanted(with_share(ctx, 1.0), make_analysis(category="festivals"), source_key="a")
    assert not adult_wanted(with_share(ctx, 1.0), make_analysis(public_figure="A Film Star"), source_key="a")
    assert not adult_wanted(with_share(ctx, 1.0), office, source_key="")
    minor = make_analysis(category="office", minors_likely=True)
    assert not adult_wanted(with_share(ctx, 1.0), minor, source_key="a", adult_floor=True)  # never with minors
    assert not adult_wanted(with_share(ctx, 1.0, lane=False), make_analysis(category="dark"), source_key="a")


def test_caption_runs_ask_for_adult_lines_only_for_the_chosen_share(ctx):
    spy = SpyAI()
    ctx.ai = spy
    get_captions(with_share(ctx, 1.0), make_analysis(category="office"), [], source_key="abc")
    found = get_captions(with_share(ctx, 0.0), make_analysis(category="office"), [], source_key="abc")
    assert [request.adult for request in spy.requests] == [ADULT_VARIANTS, 0]
    assert all(caption.rating == "general" for caption in found.captions)  # unasked adult lines are dropped


# --------------------------------------------------------------------- worn endings (2026-12-08)

def test_worn_endings_are_counted_across_categories():
    recent = [{"category": "office", "source_id": "a", "caption": "Monday ka drama, full on!"},
              {"category": "funny", "source_id": "b", "caption": "Chai ka swag, full on!"},
              {"category": "funny", "source_id": "c", "caption": "Aaj mujhse baat mat karna"},
              {"category": "love", "source_id": "d", "caption": "Sach mein?"}]
    assert CaptionHistory(recent).worn_endings() == ("full on",)
    assert ending("Chai ka swag, full on!") == "full on" and ending("Sach mein?") == ""


def test_worn_endings_go_last_and_are_passed_to_the_writer(ctx, monkeypatch):
    spy = SpyAI()
    ctx.ai = spy
    lines = ["Bas kar pagle rulayega kya", "Main sab dekh raha hoon"]
    real_write = spy.write_captions
    monkeypatch.setattr(spy, "write_captions",
                        lambda request: (real_write(request), [Caption(line) for line in lines])[1])
    found = get_captions(ctx, make_analysis(), [], worn=("rulayega kya",))
    assert found.captions[0].text == "Main sab dekh raha hoon"
    assert spy.requests[-1].avoid_endings == ("rulayega kya",)
    assert json.loads(caption_messages(spy.requests[-1])[1]["content"])["avoid_endings"] == ["rulayega kya"]
    alone = get_captions(ctx, make_analysis(), [], worn=("rulayega kya", "raha hoon"))
    assert [c.text for c in alone.captions][:1] == ["Bas kar pagle rulayega kya"]  # all worn: writer order holds


def test_cutout_by_default_only_for_single_subjects_when_switched_on():
    face = make_analysis(kind="reaction", best_recipe="caption")
    assert plan_recipes(face, animated_source=False, cutout_available=True).recipes[0] == "caption"  # off by default
    on = {"animated_source": False, "cutout_available": True, "cutout_default": True}
    for kind in ("reaction", "cartoon", "animal", "baby"):
        assert plan_recipes(make_analysis(kind=kind, best_recipe="caption"), **on).recipes[0] == "cutout"
    for kind in ("couple", "scene", "meme", "text_post"):
        assert plan_recipes(make_analysis(kind=kind, best_recipe="caption"), **on).recipes[0] == "caption"
    assert plan_recipes(make_analysis(has_text=True), **on).recipes[0] == "direct"  # never cut words away
    plan = plan_recipes(face, animated_source=False, cutout_available=False, cutout_default=True)
    assert plan.recipes[0] == "caption"
    from stickerworker.settings import parse_settings
    assert parse_settings({}).recipes.cutout_default is False
    assert parse_settings({"recipes": {"cutout_default": True}}).recipes.cutout_default is True


@pytest.mark.parametrize("best", ["caption", "cutout", "direct", "skip"])
def test_a_finished_sticker_gets_no_variants(best):
    plan = plan_recipes(make_analysis(best_recipe=best), animated_source=False, cutout_available=True,
                        motion_enabled=True, cutout_default=True, finished=True)
    assert plan.recipes == ("direct",)
