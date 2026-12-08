"""Owner, 9 Dec 2026: captions read generic. The writer now says where a line goes (top setup or bottom punchline)
and how much it needs this exact picture (fit); lines that would suit any picture lose to ones that need it."""
from __future__ import annotations

import json

from conftest import make_analysis

from stickerworker.ai.base import CaptionRequest
from stickerworker.ai.prompts import CAPTION_SYSTEM, caption_messages
from stickerworker.ai.schemas import caption_schema
from stickerworker.analysis import Caption
from stickerworker.pipeline.captions import LOOSE_FIT, drop_loose_fits, get_captions


class WriterAI:
    provider = "spy"

    def __init__(self, captions: list[Caption]) -> None:
        self.captions = captions

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        return list(self.captions)

    def judge_captions(self, analysis, captions):
        return [True] * len(captions)


def test_the_line_that_needs_the_picture_wins(ctx):
    ctx.ai = WriterAI([Caption("Mood off hai", fit=3), Caption("Ye chashma utarne wala nahi", fit=9, place="bottom"),
                       Caption("Jab teacher bole surprise test", fit=7, place="top")])
    found = get_captions(ctx, make_analysis(), [])
    assert [c.text for c in found.captions] == ["Ye chashma utarne wala nahi"]
    assert found.captions[0].place == "bottom"


def test_a_picture_never_loses_its_only_lines_to_the_fit_rule(ctx):
    ctx.ai = WriterAI([Caption("Mood off hai", fit=2), Caption("Kya scene hai", fit=4)])
    found = get_captions(ctx, make_analysis(), [])
    assert [c.text for c in found.captions] == ["Kya scene hai"], "both loose: the higher fit is kept, none dropped"


def test_drop_loose_fits_works_per_rating_and_ignores_unscored_lines():
    general_loose = Caption("Mood off hai", fit=LOOSE_FIT)
    general_strong = Caption("Chashma utar ke baat kar", fit=LOOSE_FIT + 1)
    adult_loose = Caption("Raat ko baat", rating="adult", fit=1)
    unscored = Caption("Bas kar pagle")
    kept = drop_loose_fits([general_loose, general_strong, adult_loose, unscored])
    assert kept == [general_strong, adult_loose, unscored]


def test_the_writer_is_asked_for_place_and_fit_and_the_schema_requires_them():
    assert "place:" in CAPTION_SYSTEM and "fit:" in CAPTION_SYSTEM
    item = caption_schema()["properties"]["captions"]["items"]
    assert {"place", "fit"} <= set(item["required"]) and item["properties"]["place"]["enum"] == ["top", "bottom"]
    data = json.loads(caption_messages(CaptionRequest(make_analysis()))[1]["content"])
    assert "picture" in data and "avoid_endings" in data
