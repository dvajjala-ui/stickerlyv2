"""Crutch words (9 Dec 2026, TODO 9): "bhai" was in 10 of the 41 live AI captions of 7 to 9 Dec and "boss" in 6. A word
that keeps coming back across recent captions goes to the writer as overused, to use only where a line needs it."""
from __future__ import annotations

import hashlib
import json

from conftest import make_analysis
from samples import encode, photo

from stickerworker.ai.prompts import CAPTION_SYSTEM, caption_messages
from stickerworker.analysis import Caption
from stickerworker.pipeline import create
from stickerworker.pipeline.captions import CRUTCH_MIN, CaptionHistory, get_captions

BHAI = ["Bhai chill kar", "Bas kar bhai", "Bhai ye kya tha", "Sun bhai", "Bhai please"]
BOSS = ["Boss is watching", "Haan boss"]
FRESH = ["Chai pe charcha", "Monday phir aa gaya hai", "Gym kal se pakka", "Exam ki tension", "Salary kahan gayi hai",
         "Traffic mein phasa", "Barish ka mausam", "Neend puri nahi hui", "Khana thanda hai", "Phone ki battery low",
         "Wifi slow hai", "Biryani wala pyaar", "Cricket score kya hai"]
RECENT = [{"category": ("office", "funny")[i % 2], "source_id": f"old-{i}", "caption": line}
          for i, line in enumerate(BHAI + BOSS + FRESH)]


class Writer:
    provider = "spy"

    def __init__(self):
        self.requests = []

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        self.requests.append(request)
        return [Caption("Ye chashma utarne wala nahi", fit=8)]

    def judge_captions(self, analysis, captions):
        return [True] * len(captions)


def test_a_word_in_an_eighth_of_recent_captions_is_a_crutch_and_glue_words_never_are():
    assert len(RECENT) == 20  # 3 captions make an eighth: "bhai" is in 5; "boss" in 2 and "kya" in 2 are not
    assert CaptionHistory(RECENT).crutch_words() == ("bhai",)  # "hai" is in 5 too, but every line needs glue
    assert CaptionHistory(RECENT[:CRUTCH_MIN - 1]).crutch_words() == (), "too few captions say nothing about habits"
    situations = [{"category": "funny", "source_id": f"top-{i}", "caption": line}
                  for i, line in enumerate(("Jab plan cancel ho", "Jab result aaye", "Jab light chali jaaye"))]
    assert CaptionHistory(RECENT + situations).crutch_words() == ("bhai",), "the situation form's opener is glue"


def test_crutch_words_reach_the_writer_as_overused(ctx):
    ctx.ai = Writer()
    get_captions(ctx, make_analysis(), [], crutch=("bhai", "boss"))
    request = ctx.ai.requests[-1]
    assert request.avoid_words == ("bhai", "boss")
    assert json.loads(caption_messages(request)[1]["content"])["overused_words"] == ["bhai", "boss"]
    assert "use a word in overused_words only where the line cannot do without it" in CAPTION_SYSTEM


def test_create_tells_the_writer_which_words_recent_captions_lean_on(ctx, store, monkeypatch):
    monkeypatch.setattr(store, "recent_captions", lambda since, limit: RECENT)
    ctx.ai = Writer()
    data = encode(photo(seed=75), "JPEG")
    sha = hashlib.sha256(data + b"75").hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                         "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                         "analysis": make_analysis(category="office").to_json()})
    create.run(ctx, 10)
    assert ctx.ai.requests and all(request.avoid_words == ("bhai",) for request in ctx.ai.requests)
