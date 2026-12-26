"""pipeline/copies.py: a copy of a picture already read waits behind the new ones, and is still read."""
from __future__ import annotations

import pytest
from conftest import make_analysis
from test_analyze import StubAI, add_source

from stickerworker.pipeline import analyze
from stickerworker.pipeline.copies import same_words
from stickerworker.settings import parse_settings
from stickerworker.store.base import StoreError

HASH = "81799f618a95669b"
NEAR = "81799f618a956698"  # 2 bits away
FAR = "0e6660de75aa9964"


def put(store, seed: int, score: float, phash: str = FAR, **fields) -> str:
    source = add_source(store, seed, score)
    store.update_source(source, {"phash": phash, **fields})
    return source


def read_before(store, text: str = "", phash: str = HASH, **fields) -> str:
    return put(store, 90, 5.0, phash, **{"status": "used", "analysis": {"text": text}, **fields})


def test_a_copy_goes_last_and_is_read_when_nothing_new_waits(ctx, store):
    original = read_before(store)
    copy, new = put(store, 1, 9.0, HASH, prescreen={"raw_score": 8.0}), put(store, 2, 3.0)
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert ctx.ai.batches == [[new]] and summary["copies_put_last"] == 1 and summary["analyzed"] == 1
    row = store.source(copy)
    assert (row["status"], row["attempts"], row["prescreen_score"], row["locked_until"]) == ("screened", 0, 0.0, None)
    assert row["prescreen"] == {"raw_score": 8.0, "copy_of": f"source:{original}", "score_before": 9.0}
    analyze.run(ctx, 10)
    assert ctx.ai.batches == [[new], [copy]] and store.source(copy)["status"] == "analyzed"


def test_of_two_new_copies_the_better_one_is_read(ctx, store):
    better, worse = put(store, 1, 9.0, HASH), put(store, 2, 4.0, NEAR)
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    assert ctx.ai.batches == [[better]] and store.source(worse)["prescreen"]["copy_of"] == f"source:{better}"


@pytest.mark.parametrize(("before", "fields"), [
    ({"text": "when the boss says quick call", "phash": NEAR}, {"ocr_text": "monday ko chhutti chahiye yaar"}),
    ({"text": "boss calling", "phash": NEAR}, {"analysis": {"text": ""}}),   # the plain picture of a captioned one
    ({"status": "screened"}, {"prescreen_score": 9.9}),                        # not read yet, and behind this one
    ({"status": "rejected", "last_error": "animated_paused"}, {}),             # refused for a switch, not its content
    ({}, {"collector": "creator"}),                                            # a person waits for it
    ({}, {"collector": "worker-art"}),
])
def test_these_keep_their_place(ctx, store, before, fields):
    read_before(store, **before)
    row = put(store, 1, 9.0, HASH, **fields)
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 1)
    assert ctx.ai.batches == [[row]] and "copies_put_last" not in summary


def test_a_copy_of_a_refused_picture_goes_last(ctx, store):
    read_before(store, status="rejected", last_error="policy:hate_or_slur")
    copy = put(store, 1, 9.0, HASH)
    ctx.ai = StubAI()
    assert analyze.run(ctx, 10)["copies_put_last"] == 1 and store.source(copy)["status"] == "screened"


def test_the_queue_goes_on_without_fingerprints(ctx, store, monkeypatch):
    read_before(store)
    copy = put(store, 1, 9.0, HASH)

    def broken(limit):
        raise StoreError("timeout")
    monkeypatch.setattr(store, "fingerprints", broken)
    ctx.ai = StubAI()
    analyze.run(ctx, 10)
    assert ctx.ai.batches == [[copy]]


@pytest.mark.parametrize(("mine", "theirs", "same"), [
    ({"ocr_text": "Sar Carr"}, {"analysis": {"text": "Abki baar modi sar car"}}, False),
    ({"ocr_text": None}, {"analysis": {"text": "PADH LE PUTRI"}}, True),        # tesseract saw nothing
    ({"analysis": {"text": "Allu ka paratha"}, "ocr_text": "All"}, {"analysis": {"text": "Allu ka paratha"}}, True),
    ({"analysis": {"text": ""}}, {"analysis": {"text": ""}}, True),
])
def test_same_words(mine, theirs, same):
    assert same_words(mine, theirs) is same


def test_a_picture_that_create_will_refuse_goes_last(ctx, store):
    animal = put(store, 1, 9.0, analysis=make_analysis(kind="animal").to_json())
    fine = put(store, 2, 3.0, HASH, analysis=make_analysis().to_json())
    ctx.settings = parse_settings({"categories": {"enabled": ["funny", "reactions"]}})
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 10)
    assert ctx.ai.batches == [[fine]] and summary["refusals_put_last"] == 1
    row = store.source(animal)
    assert (row["status"], row["prescreen"]) == ("screened", {"refused_as": "animal_content_off", "score_before": 9.0})
    analyze.run(ctx, 10)
    assert ctx.ai.batches == [[fine], [animal]]


def test_others_take_the_places_of_those_that_go_last(ctx, store):
    animals = [put(store, i, 9.0, analysis=make_analysis(kind="animal").to_json()) for i in range(5)]
    fine = [put(store, 10 + i, 5.0 - i, f"{i}" * 16) for i in range(3)]
    ctx.settings = parse_settings({"categories": {"enabled": ["funny", "reactions"]}})
    ctx.ai = StubAI()
    summary = analyze.run(ctx, 3)
    assert ctx.ai.batches == [fine] and (summary["refusals_put_last"], summary["analyzed"]) == (5, 3)
    assert {store.source(a)["status"] for a in animals} == {"screened"}


def test_an_animal_keeps_its_place_while_animals_are_on(ctx, store):
    animal = put(store, 1, 9.0, analysis=make_analysis(kind="animal").to_json())
    ctx.settings = parse_settings({"categories": {"enabled": ["funny", "reactions", "animals"]}})
    ctx.ai = StubAI()
    assert "refusals_put_last" not in analyze.run(ctx, 10) and ctx.ai.batches == [[animal]]
