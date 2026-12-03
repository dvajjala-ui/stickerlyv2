"""Recipe planning and caption sourcing."""
from __future__ import annotations

import json

import pytest
from conftest import make_analysis

from stickerworker.ai.base import AIUnavailable, CaptionRequest
from stickerworker.ai.prompts import caption_messages
from stickerworker.analysis import Caption
from stickerworker.pipeline.captions import choose, get_captions, weak_caption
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


@pytest.mark.parametrize("fields, reason", [({"best_recipe": "skip"}, "model_skip"),
                                            ({"sticker_score": 2}, "low_sticker_score")])
def test_unusable_pictures_get_no_recipe(fields, reason):
    plan = plan_recipes(make_analysis(**fields), animated_source=False, cutout_available=True)
    assert plan.recipes == () and plan.reason == reason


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
    assert spy.requests[0].adult == 1
    assert set(spy.requests[0].adult_styles) == {"savage", "dark"}
    assert all(c.style != "flirty" for c in found.captions)


def test_judge_failure_marks_captions_unjudged(ctx):
    ctx.ai = SpyAI(fail_judge=True)
    found = get_captions(ctx, make_analysis(), [])
    assert found.captions and found.judged is False


def test_without_ai_falls_back_to_caption_ideas(ctx):
    ctx.ai = None
    found = get_captions(ctx, make_analysis(caption_ideas=("Sach mein?", "Arre waah")), [])
    assert found.origin == "ideas" and found.captions[0].text == "Sach mein?"
    assert found.judged is False  # nobody judged them: they become drafts


# Live Discover lines the owner flagged as generic/explainer (2026-12-03): none of them is a sendable reply.
@pytest.mark.parametrize("line, reason", [
    ("Kya hua, boss? Mood off hai?", "weak_opener"),
    ("Chai ki thandi, dog ki nind", "describes_picture"),
    ("Ullu ka eye contact, boss!", "describes_picture"),
    ("Kuch bhi nahi, bas dekho.", "filler"),
    ("Me when the chai is cold", "weak_opener"),
    ("Ye toh bilkul wahi scene hai jo kal hua tha", "too_long"),
])
def test_flagged_generic_lines_are_dropped(line, reason):
    assert weak_caption(line) == reason


@pytest.mark.parametrize("line", ["Aaj mujhse baat mat karna", "Chai ke bina system down", "Main kuch nahi bolunga",
                                  "Bas kar pagle rulayega kya", "Sach mein?"])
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
