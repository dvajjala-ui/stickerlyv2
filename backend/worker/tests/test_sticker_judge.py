"""The sticker judge (10 Dec 2026): a cheap vision model sees each finished sticker at chat size and says send or keep.

No test here reaches a real service: the HTTP client gets a mock transport and the pipeline a stand-in judge."""
from __future__ import annotations

import io
import json

import httpx
import pytest
from conftest import make_analysis
from PIL import Image
from test_create import add_analyzed

from stickerworker.ai.sticker_judge import (
    JudgeBroken,
    JudgeWaiting,
    StickerJudge,
    StickerVerdict,
    parse_verdict,
)
from stickerworker.config import Env
from stickerworker.imaging.chatsize import GAP, TILE, chat_sheet, moments
from stickerworker.imaging.encode import encode_animated, encode_static
from stickerworker.pipeline import create
from stickerworker.settings import parse_settings

GOOD = '{"send": true, "score": 8, "problems": []}'
BAD = '{"send": false, "score": 3, "problems": ["small_text", "several_panels"]}'


def answer(content: str, status: int = 200) -> httpx.Response:
    body = {"choices": [{"message": {"content": content}}], "usage": {"prompt_tokens": 700, "completion_tokens": 20}}
    return httpx.Response(status, json=body)


def judge_with(handler, **kwargs) -> StickerJudge:
    return StickerJudge("test-key-not-real", transport=httpx.MockTransport(handler), **kwargs)


# ------------------------------------------------------------------ the answer
def test_a_verdict_is_read_strictly():
    assert parse_verdict(GOOD) == StickerVerdict(True, 8)
    assert parse_verdict(BAD) == StickerVerdict(False, 3, ("small_text", "several_panels"))
    # A code fence and words around the JSON are tolerated; problems we do not know are dropped; the score is clamped.
    fenced = '```json\n{"send": false, "score": 14, "problems": ["made_up", "cluttered"]}\n```'
    assert parse_verdict(fenced) == StickerVerdict(False, 10, ("cluttered",))


@pytest.mark.parametrize("text", [None, "", "looks fine to me", '{"send": "yes", "score": 8}', '{"send": true}',
                                  '{"score": 9}', '{"send": true, "score": true}', "[1, 2]"])
def test_an_answer_that_is_not_a_verdict_is_never_a_pass(text):
    with pytest.raises(JudgeWaiting):
        parse_verdict(text)


# ------------------------------------------------------------------ the request
def test_one_request_carries_the_small_picture_the_caption_and_the_key_only_in_the_header():
    seen: list[httpx.Request] = []
    ledger: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return answer(GOOD)

    judge = judge_with(handler, base_url="https://judge.test/v1/", model="cheap-vision", ledger=ledger.append)
    assert judge.judge(b"\xff\xd8jpeg", kind="static", caption="Kal se gym pakka") == StickerVerdict(True, 8)
    [request] = seen
    assert str(request.url) == "https://judge.test/v1/chat/completions"
    assert request.headers["authorization"] == "Bearer test-key-not-real"
    body = json.loads(request.content)
    assert body["model"] == "cheap-vision" and body["temperature"] == 0
    assert body["response_format"] == {"type": "json_object"}
    text, image = body["messages"][1]["content"]
    assert json.loads(text["text"])["caption"] == "Kal se gym pakka"
    assert image["image_url"]["url"].startswith("data:image/jpeg;base64,")
    assert "test-key-not-real" not in request.content.decode() and "test-key-not-real" not in repr(judge)
    # The call is in the AI ledger under its own purpose, so it never eats the vision budget, and without the key.
    [row] = ledger
    assert (row["provider"], row["purpose"], row["model"], row["status"], row["ok"]) == \
        ("judge", "sticker_judge", "cheap-vision", 200, True)
    assert (row["input_tokens"], row["output_tokens"]) == (700, 20) and "test-key-not-real" not in json.dumps(row)


def test_an_endpoint_without_json_mode_is_asked_again_plainly_and_remembered():
    bodies: list[dict] = []

    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content)
        bodies.append(body)
        return httpx.Response(400, json={"error": "unknown field"}) if "response_format" in body else answer(BAD)

    judge = judge_with(handler)
    assert judge.judge(b"x").send is False and judge.judge(b"x").send is False
    assert ["response_format" in body for body in bodies] == [True, False, False]


@pytest.mark.parametrize("status", [401, 403, 404])
def test_a_wrong_key_model_or_address_is_broken_not_waiting(status):
    judge = judge_with(lambda request: httpx.Response(status, json={}))
    with pytest.raises(JudgeBroken):
        judge.judge(b"x")


@pytest.mark.parametrize("status", [429, 500, 503])
def test_a_busy_service_means_wait(status):
    judge = judge_with(lambda request: httpx.Response(status, json={}))
    with pytest.raises(JudgeWaiting):
        judge.judge(b"x")


def test_a_timeout_means_wait():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectTimeout("slow")

    with pytest.raises(JudgeWaiting):
        judge_with(handler).judge(b"x")


def test_the_per_run_cap_stops_before_the_request():
    calls: list[int] = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append(1)
        return answer(GOOD)

    judge = judge_with(handler, per_run=2)
    judge.judge(b"x")
    judge.judge(b"x")
    with pytest.raises(JudgeWaiting, match="per_run_cap"):
        judge.judge(b"x")
    assert len(calls) == 2


def test_the_judge_is_configured_only_by_its_key():
    assert not Env.from_environ({}).has_judge
    env = Env.from_environ({"JUDGE_API_KEY": " zz-not-a-real-key ", "JUDGE_MODEL": "glm-4.6v-flash",
                            "JUDGE_BASE_URL": "https://api.z.ai/api/paas/v4"})
    assert env.has_judge and env.judge_key == "zz-not-a-real-key"
    assert (env.judge_model, env.judge_base_url) == ("glm-4.6v-flash", "https://api.z.ai/api/paas/v4")
    assert "zz-not-a-real-key" not in repr(env)  # secrets never appear in repr()
    blank = Env.from_environ({"JUDGE_API_KEY": "k", "JUDGE_MODEL": "", "JUDGE_BASE_URL": ""})
    assert blank.judge_model == Env.judge_model and blank.judge_base_url == Env.judge_base_url


# ------------------------------------------------------------------ the picture it sees
def test_a_still_is_shown_at_chat_size_on_light_and_dark():
    sticker = encode_static(Image.new("RGBA", (512, 512), (200, 30, 30, 255)))
    sheet = Image.open(io.BytesIO(chat_sheet(sticker)))
    assert sheet.format == "JPEG" and sheet.size == (2 * TILE + 3 * GAP, TILE + 2 * GAP)
    assert len(moments(sticker)) == 1


def test_an_animated_sticker_is_shown_as_three_moments():
    frames = [Image.new("RGBA", (512, 512), (40 * i, 90, 200, 255)) for i in range(6)]
    sticker = encode_animated(frames, [120] * 6)
    assert len(moments(sticker)) == 3
    assert Image.open(io.BytesIO(chat_sheet(sticker))).size == (3 * TILE + 4 * GAP, TILE + 2 * GAP)


# ------------------------------------------------------------------ in the pipeline
class StandIn:
    """Answers like StickerJudge.judge(), from a list of verdicts or errors."""
    model = "stand-in"

    def __init__(self, *answers):
        self.answers = list(answers)
        self.asked: list[tuple[bytes, str, str]] = []

    def judge(self, tile_jpeg, *, kind="static", caption=""):
        self.asked.append((tile_jpeg, kind, caption))
        result = self.answers.pop(0) if len(self.answers) > 1 else self.answers[0]
        if isinstance(result, Exception):
            raise result
        return result


def analysed(store, seed, **fields):
    sid = add_analyzed(store, seed)
    store.update_source(sid, {"analysis": make_analysis(**fields).to_json()})
    return sid


def test_a_sticker_the_judge_would_not_send_is_not_published_and_its_source_is_kept(ctx, store):
    ctx.judge = StandIn(StickerVerdict(False, 3, ("small_text",)))
    sid = analysed(store, 201, has_text=True, text="Ruk jaa", best_recipe="direct")
    summary = create.run(ctx, 10)
    assert summary.get("published", 0) == 0 and store.rows("stickers") == []
    assert (summary["quality_sticker_judged"], summary["quality_sticker_judge_no"]) == (1, 1)
    row = store.source(sid)
    assert (row["status"], row["last_error"]) == ("rejected", "no_sticker:judge_small_text") and row["analysis"]
    [(tile, kind, _)] = ctx.judge.asked
    assert kind == "static" and Image.open(io.BytesIO(tile)).size[1] == TILE + 2 * GAP  # it saw the chat-size sheet


def test_a_sticker_the_judge_likes_is_published_with_the_verdict_on_it(ctx, store):
    ctx.judge = StandIn(StickerVerdict(True, 8))
    sid = analysed(store, 202, has_text=True, text="Ruk jaa", best_recipe="direct")
    assert create.run(ctx, 10)["published"] == 1 and store.source(sid)["status"] == "used"
    [sticker] = store.rows("stickers")
    assert sticker["quality_signals"]["sticker_judge"] == {"send": True, "score": 8, "problems": [], "passed": True,
                                                           "model": "stand-in"}


def test_a_yes_with_a_score_under_the_bar_is_a_no(ctx, store):
    ctx.judge = StandIn(StickerVerdict(True, 5))
    sid = analysed(store, 203, has_text=True, text="Ruk jaa", best_recipe="direct")
    assert create.run(ctx, 10).get("published", 0) == 0
    assert store.source(sid)["last_error"] == "no_sticker:judge_low_score"


def test_in_record_mode_the_verdict_is_stored_and_nothing_is_held(ctx, store):
    ctx.settings = parse_settings({"quality_gate": {"sticker_judge": "record"}})
    ctx.judge = StandIn(StickerVerdict(False, 2, ("several_panels",)))
    analysed(store, 204, has_text=True, text="Ruk jaa", best_recipe="direct")
    assert create.run(ctx, 10)["published"] == 1
    [sticker] = store.rows("stickers")
    assert sticker["quality_signals"]["sticker_judge"]["passed"] is False


def test_switched_off_the_judge_is_never_asked(ctx, store):
    ctx.settings = parse_settings({"quality_gate": {"sticker_judge": "off"}})
    ctx.judge = StandIn(StickerVerdict(False, 0))
    analysed(store, 205, has_text=True, text="Ruk jaa", best_recipe="direct")
    assert create.run(ctx, 10)["published"] == 1 and ctx.judge.asked == []


def test_while_the_judge_cannot_answer_nothing_is_published_and_every_source_waits(ctx, store):
    ctx.judge = StandIn(JudgeWaiting("http_429"))
    ids = [analysed(store, seed, has_text=True, text="Ruk jaa", best_recipe="direct") for seed in (206, 207, 208)]
    summary = create.run(ctx, 10)
    assert summary.get("published", 0) == 0 and store.rows("stickers") == []
    assert summary["sticker_judge_waiting"] == "http_429" and len(ctx.judge.asked) == 1  # asked once, then it stops
    for sid in ids:  # back in the queue, no attempt used up, nothing rejected
        row = store.source(sid)
        assert (row["status"], row["attempts"], row["locked_until"]) == ("analyzed", 0, None)
    # The next run, with the judge back, publishes them.
    ctx.judge = StandIn(StickerVerdict(True, 9))
    assert create.run(ctx, 10)["published"] == 3


def test_a_broken_judge_is_switched_off_for_the_run_and_says_so(ctx, store):
    said: list[str] = []
    ctx.log = said.append
    ctx.judge = StandIn(JudgeBroken("http_401"))
    for seed in (209, 210):
        analysed(store, seed, has_text=True, text="Ruk jaa", best_recipe="direct")
    summary = create.run(ctx, 10)
    assert summary["published"] == 2 and summary["sticker_judge_broken"] == "http_401"
    assert len(ctx.judge.asked) == 1 and any("JUDGE_API_KEY" in line for line in said)
    assert all("sticker_judge" not in s["quality_signals"] for s in store.rows("stickers"))


def test_without_a_key_there_is_no_judge_and_stickers_publish_as_before(ctx, store):
    assert ctx.judge is None
    analysed(store, 211, has_text=True, text="Ruk jaa", best_recipe="direct")
    summary = create.run(ctx, 10)
    assert summary["published"] == 1 and not [key for key in summary if "judge" in key]


def test_the_judge_settings_are_read_with_safe_defaults():
    gate = parse_settings({}).quality
    assert (gate.sticker_judge, gate.judge_min_score, gate.judge_per_run) == ("enforce", 6, 60)
    odd = {"sticker_judge": "loud", "judge_min_score": 99, "judge_per_run": -4}
    gate = parse_settings({"quality_gate": odd}).quality
    assert (gate.sticker_judge, gate.judge_min_score, gate.judge_per_run) == ("enforce", 10, 0)
    fit = parse_settings({"sticker_fit": {"enabled": False, "min_score": 6, "max_words": 8, "stock_min_score": 9}})
    assert fit.sticker_fit.enabled is False and (fit.sticker_fit.min_score, fit.sticker_fit.max_words,
                                                 fit.sticker_fit.stock_min_score) == (6, 8, 9)
    assert parse_settings({"sticker_fit": "nonsense"}).sticker_fit.enabled is True
