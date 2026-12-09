"""Owner, 9 Dec 2026 (TODO 9): lines read generic. Probes of the live writer the same day showed its own fit score
mostly follows the order it writes in (8, 7, 6). After the safety judge the text model now orders a picture's lines
against each other (HUMOR, 2025: compare captions for the same picture) and names weak ones; its order replaces the
writer's fit."""
from __future__ import annotations

import hashlib
import json

import httpx
import pytest
from conftest import make_analysis
from samples import encode, photo
from test_groq_client import make, ok_body

from stickerworker import vocab
from stickerworker.ai import AIInvalid, Ranking
from stickerworker.ai.base import ranking_from
from stickerworker.ai.groq_ai import GroqAI
from stickerworker.ai.prompts import RANK_SYSTEM
from stickerworker.analysis import Caption, two_part
from stickerworker.config import Env
from stickerworker.pipeline import create
from stickerworker.pipeline.captions import choose, get_captions, layout_pick, rank_lines

REPLY = Caption("Ye chashma utarne wala nahi", place="bottom", fit=9)
SITUATION = Caption("Jab teacher bole surprise test", place="top", fit=8)
JOKE = two_part("Result aane se pehle", "Bas ek din aur", fit=7)
GENERIC = Caption("Kya scene hai", place="bottom", fit=9)  # the prompt's own example of a line for any picture


class Ranker:
    """Writes `lines`, allows them all, and ranks them best first as `best_first` says (texts), calling the texts in
    `weak` weak; or raises `error` when asked to rank."""
    provider = "spy"

    def __init__(self, lines, best_first=(), weak=(), error=None):
        self.lines, self.best_first, self.weak, self.error = list(lines), list(best_first), set(weak), error
        self.ranked: list[list[str]] = []

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        return list(self.lines)

    def judge_captions(self, analysis, captions):
        return [True] * len(captions)

    def rank_captions(self, analysis, captions):
        texts = [c.text for c in captions]
        self.ranked.append(texts)
        if self.error is not None:
            raise self.error
        order = tuple(texts.index(text) for text in self.best_first if text in texts)
        return Ranking(order, frozenset(i for i, text in enumerate(texts) if text in self.weak))


def key_leaning(form: str) -> str:
    return next(key for key in (f"source-{i}" for i in range(100)) if layout_pick(key) == form)


def texts(found) -> list[str]:
    return [c.text for c in found.captions]


def test_the_rankers_order_replaces_the_writers_fit(ctx):
    ctx.ai = Ranker([REPLY, SITUATION, JOKE], best_first=[JOKE.text, SITUATION.text, REPLY.text])
    found = get_captions(ctx, make_analysis(), [])
    assert texts(found) == [JOKE.text] and found.ranked
    assert ctx.ai.ranked == [[REPLY.text, SITUATION.text, JOKE.text]], "one call, with the judged lines"


def test_weak_lines_go_while_a_line_the_ranker_kept_is_left(ctx):
    logged: list[str] = []
    ctx.log = logged.append
    ctx.ai = Ranker([GENERIC, REPLY], best_first=[GENERIC.text, REPLY.text], weak={GENERIC.text})
    assert texts(get_captions(ctx, make_analysis(), [])) == [REPLY.text]
    assert "captions: the ranker called 1 of 2 lines weak (bottom)" in logged
    assert not any(GENERIC.text in line for line in logged), "the log carries no caption text"
    plain = Caption("Bas kar pagle", fit=8)
    ctx.ai = Ranker([GENERIC, plain], best_first=[plain.text, GENERIC.text], weak={GENERIC.text, plain.text})
    assert texts(get_captions(ctx, make_analysis(), [])) == [plain.text], "all weak: the picture keeps its best line"


def test_lines_are_ranked_within_their_rating_and_worn_endings_stay_last(ctx):
    adult_fresh = Caption("Raat ko baat karte hain", rating="adult", fit=9)
    adult_worn = Caption("Sirf ek message, full on", rating="adult", fit=7)
    worn_top = Caption("Jab Monday aaye, full on", place="top", fit=9)
    lines = [REPLY, worn_top, SITUATION, adult_fresh, adult_worn]
    ctx.ai = Ranker(lines, best_first=[adult_worn.text, worn_top.text, SITUATION.text, adult_fresh.text, REPLY.text])
    ranked, ok = rank_lines(ctx, make_analysis(), lines, worn={"full on"})
    assert ok
    assert [c.text for c in ranked] == [SITUATION.text, REPLY.text, worn_top.text, adult_fresh.text, adult_worn.text]


def test_no_ranking_call_without_two_lines_of_one_rating(ctx):
    adult = Caption("Raat ko baat karte hain", rating="adult", fit=9)
    ctx.ai = Ranker([REPLY, adult], best_first=[adult.text, REPLY.text])
    assert rank_lines(ctx, make_analysis(), [REPLY, adult]) == ([REPLY, adult], False)
    assert rank_lines(ctx, make_analysis(), []) == ([], False)
    assert ctx.ai.ranked == []


def test_without_a_ranker_the_writers_fit_order_stands(ctx):
    ctx.ai = Ranker([REPLY, SITUATION, JOKE], best_first=[JOKE.text], error=AIInvalid("ranking_invalid"))
    found = get_captions(ctx, make_analysis(), [])
    assert texts(found) == [REPLY.text] and not found.ranked and ctx.ai.ranked


def test_a_ranked_line_of_the_leaning_form_wins_only_right_after_the_best():
    assert choose([JOKE, SITUATION, REPLY], "top", ranked=True) == (SITUATION,)
    assert choose([JOKE, REPLY, SITUATION], "top", ranked=True) == (JOKE,), "third place: the best line stays"
    assert choose([JOKE, REPLY, SITUATION], "top") == (SITUATION,), "unranked: within one of the best line's fit"
    assert choose([JOKE, REPLY, SITUATION], "", ranked=True) == (JOKE,)


def test_get_captions_leans_by_the_rankers_places(ctx):
    ctx.ai = Ranker([REPLY, SITUATION, JOKE], best_first=[REPLY.text, JOKE.text, SITUATION.text])
    assert texts(get_captions(ctx, make_analysis(), [], source_key=key_leaning("two_part"))) == [JOKE.text]
    assert texts(get_captions(ctx, make_analysis(), [], source_key=key_leaning("top"))) == [REPLY.text]
    assert texts(get_captions(ctx, make_analysis(), [], source_key=key_leaning(""))) == [REPLY.text]


def test_ranking_from_reads_only_what_it_can_use():
    assert ranking_from({"order": [1, 0], "weak": []}, 2) == Ranking((1, 0))
    assert ranking_from({"order": [1, 1, 7, True], "weak": [0, 0, 9, False]}, 3) == Ranking((1, 0, 2), frozenset({0}))
    assert ranking_from({"order": "1,0"}, 2) is None and ranking_from([1, 0], 2) is None
    assert ranking_from({"order": [5], "weak": [0]}, 2) is None


def test_the_ranker_asks_the_text_model_and_reads_its_order():
    client, ledger, _, requests = make(lambda req, n: httpx.Response(
        200, json=ok_body({"order": [2, 2, 7, 0], "weak": [1, True, 9]})))
    ranking = GroqAI(client, Env()).rank_captions(make_analysis(template="distracted boyfriend"),
                                                 [REPLY, SITUATION, JOKE])
    assert ranking == Ranking((2, 0, 1), frozenset({1})), "repeats, unknown indices and booleans are dropped"
    body = json.loads(requests[0].content)
    assert body["model"] == Env().text_model and body["response_format"]["json_schema"]["name"] == "caption_ranking"
    assert body["messages"][0]["content"] == RANK_SYSTEM
    data = json.loads(body["messages"][1]["content"])
    assert [(line["text"], line["form"]) for line in data["lines"]] == [
        (REPLY.text, "reply"), (SITUATION.text, "situation"), (JOKE.text, "two-part")]
    assert data["meme_template"] == "distracted boyfriend" and "suggested_chat_message" in data
    assert [(row["purpose"], row["units"]) for row in ledger] == [("rank", 1)]
    assert "rank" in vocab.TEXT_PURPOSES, "the daily text budget counts it"
    client, _, _, _ = make(lambda req, n: httpx.Response(200, json=ok_body({"order": [], "weak": []})))
    with pytest.raises(AIInvalid, match="ranking_invalid"):
        GroqAI(client, Env()).rank_captions(make_analysis(), [REPLY, SITUATION])


def test_a_sticker_records_that_its_caption_won_a_ranking(ctx, store):
    data = encode(photo(seed=74), "JPEG")
    sha = hashlib.sha256(data + b"74").hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                         "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                         "analysis": make_analysis(category="office").to_json()})
    assert create.run(ctx, 10)["published"] >= 1
    captioned = [s for s in store.rows("stickers") if s["caption"]]
    assert captioned and all(s["quality_signals"].get("caption_ranked") is True for s in captioned)
    assert {s["quality_signals"]["caption_form"] for s in captioned} <= {"bottom", "top", "two_part"}
    plain = [s for s in store.rows("stickers") if not s["caption"]]
    assert all("caption_form" not in s["quality_signals"] for s in plain)
    assert "rank" in {row["purpose"] for row in store.rows("ai_calls")}
