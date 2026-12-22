"""Content labels and the other metadata facets stay out of sticker generation (owner, 20 Dec); a child named in the
metadata subject only ever makes generation stricter."""
from __future__ import annotations

import json

from conftest import make_analysis

from stickerworker import vocab
from stickerworker.ai.base import CaptionRequest
from stickerworker.ai.prompts import caption_messages, judge_messages, rank_messages
from stickerworker.analysis import Caption
from stickerworker.editor.mailbox import request_payload
from stickerworker.pipeline.create import generation_analysis

META = {"reaction": "smirk", "subject": ["man"], "region": "north_india",
        "content_labels": ["innuendo", "flirty", "profanity"], "search_words": ["smirk"]}


def labelled():
    # Labels can reach the tags and mood through older analyses or search words; none of them may reach a writer.
    return make_analysis(tags=("smirk", "innuendo", "Flirty", "office"), mood=("smug", "savage"))


def test_the_writer_and_the_gpt_editor_never_see_content_labels():
    request = CaptionRequest(labelled(), general=3)
    sent = [caption_messages(request)[1]["content"], json.dumps(request_payload(request)),
            rank_messages(labelled(), [Caption("Haan haan", "hinglish", "reaction", "general")])[1]["content"],
            judge_messages(labelled(), [Caption("Haan haan", "hinglish", "reaction", "general")])[1]["content"]]
    for text in sent:
        picture = json.loads(text)["picture"]
        words = {w.lower() for w in [*picture["tags"], *picture["mood"]]}
        assert not words & set(vocab.CONTENT_LABELS), text
        assert "smirk" in picture["tags"] and "office" in picture["tags"]  # ordinary tags still go
        assert "content_labels" not in text and "north_india" not in text


def test_a_child_in_the_metadata_subject_marks_the_picture_as_showing_a_minor():
    row = {"analysis": {"metadata": {**META, "subject": ["Little  Girl", "dog"]}}}
    assert generation_analysis(row, make_analysis()).minors_likely is True


def test_metadata_without_a_child_changes_nothing():
    analysis = make_analysis()
    for stored in ({"metadata": META}, {}, {"metadata": {"subject": "baby"}}, None):
        assert generation_analysis({"analysis": stored}, analysis) is analysis


def test_the_metadata_never_clears_a_minor():
    analysis = make_analysis(minors_likely=True)
    assert generation_analysis({"analysis": {"metadata": {"subject": ["man"]}}}, analysis).minors_likely is True
