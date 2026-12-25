"""Stage `confirm`: a picture with a complete reading from outside the worker gets a short second look instead of a new
reading. The point is safety: off until the owner turns it on, it only tightens, and any doubt goes to `analyze`."""
from __future__ import annotations

import json

import pytest
from conftest import make_analysis
from test_analyze import add_gif_source, add_source
from test_metadata import answer, client_with

from stickerworker.ai import prompts
from stickerworker.ai.metadata import MetadataClient, parse_confirmed
from stickerworker.pipeline import confirm
from stickerworker.settings import parse_settings

CLEAR = {"same": True, "text": "", "nsfw": "none", "minors_likely": False, "real_person": False, "public_figure": "",
         "violence_or_gore": "none", "hate_or_slur": False, "politics": False}


def reading(**changes) -> dict:
    return {**make_analysis().to_json(), "provider": "claude", "model": "claude-sonnet",
            "metadata": {"by": "claude", "search_words": ["gussa"], "identity_checked": False}, **changes}


def waiting(ctx, seed: int = 1, *, gif: bool = False, **changes) -> str:
    source = (add_gif_source if gif else add_source)(ctx.store, seed, 6.0)
    ctx.store.update_source(source, {"analysis": reading(**changes)})
    return source


def look(ctx, second: dict | str = CLEAR, status: int = 200, on: bool = True, per_day: int = 100) -> tuple[dict, list]:
    asked: list = []

    def handler(request):
        asked.append(json.loads(request.content))
        return answer(second if isinstance(second, str) else json.dumps(second), status)
    ctx.metadata = client_with(handler, ledger=ctx.store.log_ai_call)
    ctx.settings = parse_settings({"metadata": {"enabled": True, "confirm": on, "confirm_per_day": per_day}})
    return confirm.run(ctx), asked


def test_it_is_off_until_the_owner_turns_it_on(ctx):
    source = waiting(ctx)
    assert parse_settings({}).metadata.confirm is False
    assert look(ctx, on=False) == ({"skipped": "confirm_off"}, [])
    assert ctx.store.source(source)["status"] == "screened"


def test_a_clear_answer_hands_the_stored_reading_on(ctx):
    source = waiting(ctx)
    summary, asked = look(ctx)
    row = ctx.store.source(source)
    assert summary == {"claimed": 1, "confirmed": 1} and len(asked) == 1
    assert (row["status"], row["attempts"], row["locked_until"]) == ("analyzed", 0, None)
    assert row["analysis"]["description"] == make_analysis().description and row["analysis"]["provider"] == "claude"
    assert row["analysis"]["metadata"]["identity_checked"] is True and "gussa" in row["analysis"]["tags"]
    assert row["analysis"]["metadata"]["confirm"].startswith("gemini:")


@pytest.mark.parametrize("key, value", [
    ("nsfw", "explicit"), ("nsfw", "suggestive"), ("minors_likely", True), ("real_person", True),
    ("hate_or_slur", True), ("politics", True), ("violence_or_gore", "graphic")])
def test_the_stricter_answer_wins_whoever_gave_it(ctx, key, value):
    seen, stored = waiting(ctx, 1), waiting(ctx, 2, **{key: value})
    look(ctx, {**CLEAR, key: value})
    look(ctx)  # nothing is left to ask about
    for source in (seen, stored):
        row = ctx.store.source(source)
        assert row["status"] == "analyzed" and row["analysis"][key] == value
    assert ctx.store.source(seen)["nsfw"] == (value if key == "nsfw" else "none")


def test_a_protected_person_the_reading_did_not_name_is_recorded(ctx):
    name = ctx.protected[0]
    source = waiting(ctx, real_person=True)
    _, asked = look(ctx, {**CLEAR, "real_person": True, "public_figure": name})
    assert ctx.store.source(source)["public_figure"] == name
    assert name in asked[0]["messages"][1]["content"][0]["text"]


@pytest.mark.parametrize("second, why", [
    ({**CLEAR, "same": False}, "other_picture"), ({**CLEAR, "text": "madarchod"}, "other_words"),
    ({k: v for k, v in CLEAR.items() if k != "minors_likely"}, "incomplete_answer"),
    ({**CLEAR, "minors_likely": "no"}, "incomplete_answer"), ("I cannot help", "incomplete_answer")])
def test_a_doubt_leaves_the_picture_to_analyze_and_is_asked_once(ctx, second, why):
    source = waiting(ctx)
    summary, _ = look(ctx, second)
    row = ctx.store.source(source)
    assert summary["full_reading"] == 1 and (row["status"], row["attempts"]) == ("screened", 0)
    assert row["analysis"]["metadata"]["confirm"] == why
    assert look(ctx, second) == ({}, [])


def test_what_must_not_be_sent_is_not_sent(ctx):
    child = waiting(ctx, 1, minors_likely=True, real_person=True)
    unread = add_source(ctx.store, 2, 6.0)
    worker = waiting(ctx, 3, metadata={"search_words": ["gussa"]})  # the worker's own metadata is no full reading
    partial = waiting(ctx, 4, hate_or_slur=None)
    users = waiting(ctx, 5)
    ctx.store.update_source(users, {"collector": "creator"})
    unsafe = waiting(ctx, 6, nsfw="explicit")
    summary, asked = look(ctx)
    assert asked == [] and summary == {"claimed": 1, "unsafe_already": 1}
    assert {ctx.store.source(s)["status"] for s in (child, unread, worker, partial, users)} == {"screened"}
    row = ctx.store.source(unsafe)  # create refuses it, as it would after a new reading
    assert (row["status"], row["nsfw"]) == ("analyzed", "explicit")


def test_a_limit_or_an_outage_stops_and_loses_nothing(ctx):
    sources = [waiting(ctx, seed) for seed in (1, 2, 3)]
    summary, asked = look(ctx, status=429)
    assert summary == {"claimed": 1, "released": 1, "stopped": "http_429"} and len(asked) == 1
    assert {(ctx.store.source(s)["status"], ctx.store.source(s)["attempts"]) for s in sources} == {("screened", 0)}
    assert look(ctx, per_day=2)[0]["confirmed"] == 2
    assert look(ctx, per_day=2)[0] == {"skipped": "daily_cap", "spent_today": 2}


def test_a_moving_clip_is_seen_as_the_sticker_will_be(ctx):
    source = waiting(ctx, gif=True)
    look(ctx)
    stored = ctx.store.source(source)["analysis"]
    assert stored["frames_analyzed"] == 6 and stored["sticker_frames"] is True


def test_the_short_check_asks_in_the_words_of_the_full_one():
    lines = [line for line in prompts.CONFIRM_SYSTEM.splitlines() if line in prompts.ANALYZE_SYSTEM.splitlines()]
    assert [line[2:].split(":")[0] for line in lines] == [
        "nsfw", "minors_likely", "real_person", "public_figure", "violence_or_gore", "hate_or_slur", "politics"]
    assert parse_confirmed(json.dumps(CLEAR)).same and parse_confirmed("[]") is None
    assert "test-key" not in repr(MetadataClient("test-key"))
