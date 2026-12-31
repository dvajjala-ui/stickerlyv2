"""The GPT editor (owner, 10 Dec 2026): the locked-down Codex call, trends, the daily review, and the caption mailbox
between the worker and the editor. No test runs Codex or touches the network."""
from __future__ import annotations

import hashlib
import io
import json
import subprocess
from datetime import timedelta
from pathlib import Path
from typing import Any

import httpx
import pytest
from conftest import make_analysis
from PIL import Image
from samples import encode, photo

from stickerworker import cli
from stickerworker.analysis import Caption
from stickerworker.editor import captions as editor_captions
from stickerworker.editor import mailbox
from stickerworker.editor import review as editor_review
from stickerworker.editor import trends as editor_trends
from stickerworker.editor.codex import (
    DISABLED_FEATURES,
    CodexRefused,
    CodexResult,
    CodexRunner,
    CodexUnavailable,
)
from stickerworker.editor.context import EditorContext
from stickerworker.editor.sheets import Tile, sheet, tile_for
from stickerworker.pipeline import create
from stickerworker.settings import parse_settings
from stickerworker.timeutil import parse_iso, utcnow

GPT_ON = {"editor": {"captions": "gpt", "wait_minutes": 90}}


# ------------------------------------------------------------------ the Codex call
def fake_codex(events: list[dict[str, Any]], answer: Any = None, code: int = 0, seen: dict | None = None):
    def run(command, **kwargs):
        if seen is not None:
            seen.update(command=command, **kwargs)
        if answer is not None:
            Path(command[command.index("-o") + 1]).write_text(json.dumps(answer), encoding="utf-8")
        stdout = "\n".join(json.dumps(event) for event in events)
        return subprocess.CompletedProcess(command, code, stdout=stdout, stderr="")
    return run


DONE = [{"type": "item.completed", "item": {"type": "agent_message", "text": "{}"}},
        {"type": "turn.completed", "usage": {"input_tokens": 1200, "output_tokens": 80}}]


def test_codex_runs_with_every_tool_off_and_a_clean_environment(monkeypatch):
    monkeypatch.setenv("SUPABASE_SECRET_KEY", "sb_secret_must_not_pass")
    seen: dict[str, Any] = {}
    rows: list[dict[str, Any]] = []
    runner = CodexRunner(run=fake_codex(DONE, {"ok": True}, seen=seen), ledger=rows.append)
    result = runner.ask("editor_review", "prompt", {"type": "object"}, images=[b"jpeg"])
    command = seen["command"]
    assert result.data == {"ok": True} and (result.input_tokens, result.output_tokens) == (1200, 80)
    assert "--search" not in command and command[1] == "exec"
    for flag in ("--ignore-user-config", "--ignore-rules", "--ephemeral", "--json"):
        assert flag in command
    assert all(f"--disable {feature}" in " ".join(command) for feature in DISABLED_FEATURES)
    assert {"shell_tool", "unified_exec", "apps", "memories"} <= set(DISABLED_FEATURES)
    assert "SUPABASE_SECRET_KEY" not in seen["env"] and seen["input"] == "prompt"
    assert command[command.index("-i") + 1].endswith(".jpg")
    assert rows[0]["provider"] == "codex" and rows[0]["ok"] and rows[0]["units"] == 1


def test_a_run_that_reached_a_tool_gives_no_answer():
    used = [{"type": "item.started", "item": {"type": "command_execution", "command": "cat ~/.env"}}, *DONE]
    with pytest.raises(CodexRefused, match="command_execution"):
        CodexRunner(run=fake_codex(used, {"leaked": "x"})).ask("editor_trends", "p", {})
    searched = [{"type": "item.completed", "item": {"type": "web_search", "query": "india"}}, *DONE]
    with pytest.raises(CodexRefused, match="web_search"):  # search is only allowed when asked for
        CodexRunner(run=fake_codex(searched, {"topics": []})).ask("editor_review", "p", {})
    result = CodexRunner(run=fake_codex(searched, {"topics": []})).ask("editor_trends", "p", {}, search=True)
    assert result.searches == 1


def test_codex_failures_say_why_without_the_answer():
    limit = [{"type": "error", "message": "You've hit your usage limit."}]
    with pytest.raises(CodexUnavailable, match="usage_limit"):
        CodexRunner(run=fake_codex(limit, code=1)).ask("editor_captions", "p", {})

    def missing(command, **kwargs):
        raise FileNotFoundError(command[0])

    with pytest.raises(CodexUnavailable, match="not_installed"):
        CodexRunner(run=missing).ask("editor_captions", "p", {})
    with pytest.raises(CodexRefused, match="answer_not_json"):
        CodexRunner(run=fake_codex(DONE)).ask("editor_captions", "p", {})


# ------------------------------------------------------------------ sheets
def test_a_sheet_numbers_its_tiles_and_survives_unreadable_files():
    still = encode(photo(seed=3), "PNG")
    tiles = [tile_for(1, still), tile_for(2, b"not an image"), tile_for(3, None)]
    assert tiles[0].image is not None and tiles[1].image is None and tiles[2].image is None
    data = sheet(tiles)
    with Image.open(io.BytesIO(data)) as image:
        assert image.format == "JPEG" and image.width > 3 * 200
    with pytest.raises(ValueError):
        sheet([])
    assert Tile(1, None).moving is False


# ------------------------------------------------------------------ trends
HEADLINES = [{"n": 1, "feed": "entertainment", "title": "Pushpa 3 trailer out", "url": "https://news.google.com/a"},
             {"n": 2, "feed": "news", "title": "Office party season begins", "url": None}]


def test_gpt_topics_become_trend_rows_without_the_unsafe_ones():
    def topic(title, *, sensitive=False, origin=(1,), category="movies", keywords=()):
        return {"from": list(origin), "title": title, "why": "w", "keywords": list(keywords), "category": category,
                "sensitive": sensitive}

    topics = [topic("Pushpa 3 trailer day", keywords=["pushpa reaction meme"]), topic("Pushpa 3 trailer day"),
              topic("Bridge collapse in city"), topic("Election results day", sensitive=True),
              topic("Amitabh Bachchan birthday"), topic("Made up moment", origin=(9,)),
              topic("Office party season", origin=(2,), category="meme", keywords=["office party meme"])]
    rows, dropped = editor_trends.rows_from({"topics": topics}, HEADLINES, day=utcnow().date(),
                                            allowed=("memes", "movies", "trending"),
                                            protected=["Amitabh Bachchan"])
    assert [row["title"] for row in rows] == ["Pushpa 3 trailer day", "Office party season"]
    assert dict(dropped) == {"repeat": 1, "sensitive": 2, "protected_person": 1, "not_in_headlines": 1}
    assert rows[0]["source"] == "gpt_news" and rows[0]["category"] == "movies"
    assert rows[0]["source_urls"] == ["https://news.google.com/a"] and rows[1]["source_urls"] == []
    assert rows[0]["score"] > rows[1]["score"] and rows[1]["category"] == "memes"
    assert editor_trends.category_for("music", ("memes",)) == "memes"  # songs is off: first enabled category


def rss(*titles: str) -> bytes:
    stamp = utcnow().strftime("%a, %d %b %Y %H:%M:%S GMT")
    items = "".join(f"<item><title>{t}</title><link>https://news.google.com/{i}</link><pubDate>{stamp}</pubDate>"
                    f"</item>" for i, t in enumerate(titles))
    return f"<?xml version='1.0'?><rss><channel>{items}</channel></rss>".encode()


def feeds() -> httpx.Client:
    def answer(request: httpx.Request) -> httpx.Response:
        if "ENTERTAINMENT" in str(request.url):
            return httpx.Response(200, content=rss("Dhurandhar 2 trailer out - Hindustan Times",
                                                   "Actor dies at 80 - TOI"))
        if "trends.google" in str(request.url):
            return httpx.Response(500)
        return httpx.Response(200, content=rss("India win in Perth - Cricbuzz", "Dhurandhar 2 trailer out - X"))
    return httpx.Client(transport=httpx.MockTransport(answer))


def test_the_trends_task_reads_headlines_and_stores_only_when_not_a_dry_run():
    answer = {"topics": [{"from": [1], "title": "India wins in Perth", "why": "won", "category": "cricket",
                          "keywords": ["india win meme"], "sensitive": False}]}
    store, codex = FakeStore(), FakeCodex(answer)
    summary = editor_trends.run(editor_ctx(store, codex), http=feeds())
    assert summary["topics"] == 1 and store.trends[0]["category"] == "trending"
    assert summary["headlines"] == 2 and "searches_error" in summary  # the sad one and the repeat are left out
    purpose, prompt, images, search = codex.asked[0]
    assert (purpose, images, search) == ("editor_trends", 0, False)  # no tools, not even web search
    assert "Already known" in prompt and "India win in Perth" in prompt and "Hindustan Times" not in prompt
    assert "dies" not in prompt
    dry = editor_ctx(FakeStore(), FakeCodex(answer))
    dry.dry_run = True
    assert editor_trends.run(dry, http=feeds())["topics"] == 1 and dry.store.trends == []


def test_politics_courts_religion_and_illness_reach_neither_gpt_nor_the_table():
    pages = rss("India win in Perth - Cricbuzz", "Minister quits - TOI", "Actor gets bail - NDTV",
                "Dengue spreads - X", "Navratri at the temple - Mint")
    http = httpx.Client(transport=httpx.MockTransport(lambda request: httpx.Response(200, content=pages)))
    listed, _ = editor_trends.headlines(http, utcnow(), [])
    assert [item["title"] for item in listed] == ["India win in Perth", "Navratri at the temple"]
    topics = [{"from": [1], "title": title, "why": why, "keywords": [], "category": "meme", "sensitive": False}
              for title, why in (("Exit polls drama", "w"), ("Star back home", "he left hospital"),
                                 ("Navratri garba night", "temple grounds are full"))]
    rows, dropped = editor_trends.rows_from({"topics": topics}, HEADLINES, day=utcnow().date(), allowed=("memes",),
                                            protected=[])
    assert [row["title"] for row in rows] == ["Navratri garba night"] and dict(dropped) == {"off_limits": 2}


class FakeStore:
    def __init__(self) -> None:
        self.trends: list[dict[str, Any]] = []
        self.signals: dict[str, dict[str, Any]] = {}
        self.answers: dict[str, dict[str, Any]] = {}
        self.requests: list[dict[str, Any]] = []
        self.stickers: list[dict[str, Any]] = []
        self.moved_on: set[str] = set()

    def active_trends(self, since):
        return [{"title": "Already known"}]

    def upsert_trends(self, rows):
        self.trends += rows
        return len(rows)

    def download(self, bucket, path):
        return encode(photo(seed=len(path)), "PNG")

    def stickers_for_review(self, since, limit):
        return self.stickers[:limit]

    def set_quality_signals(self, sticker_id, signals):
        self.signals[sticker_id] = signals

    def editor_requests(self, limit):
        return self.requests[:limit]

    def answer_editor_request(self, source_id, analysis):
        if source_id in self.moved_on:
            return False
        self.answers[source_id] = analysis
        return True


class FakeCodex:
    model = "gpt-test"

    def __init__(self, answer: Any) -> None:
        self.answer = answer
        self.asked: list[tuple[str, str, int, bool]] = []

    def ask(self, purpose, prompt, schema, *, images=(), search=False):
        self.asked.append((purpose, prompt, len(images), search))
        if isinstance(self.answer, Exception):
            raise self.answer
        return CodexResult(self.answer, 1.0, 100, 10, int(search))


def editor_ctx(store, codex, **settings) -> EditorContext:
    return EditorContext(store=store, codex=codex, settings=parse_settings(settings), protected=[],
                         log=lambda message: None)


# ------------------------------------------------------------------ the daily review
def test_the_review_stores_a_verdict_per_sticker_and_lists_what_needs_the_owner():
    store = FakeStore()
    store.stickers = [
        {"id": "a", "file_path": "a.webp", "rating": "general", "caption": "Ye kya bak rhe ho madharchod",
         "quality_signals": {"caption_form": "bottom"}},
        {"id": "b", "file_path": "b.webp", "rating": "adult", "caption": "", "quality_signals": {}},
        {"id": "c", "file_path": "c.webp", "rating": "general", "caption": "Done",
         "quality_signals": {"editor_review": {"score": 9}}},  # reviewed already
    ]
    answer = {"stickers": [
        {"n": 1, "send": True, "score": 8, "why": "abusive words", "subject": "real_person", "minor": False,
         "wrong_lane": True, "better_caption": ""},
        {"n": 2, "send": False, "score": 3, "why": "child in 18+ lane", "subject": "real_person", "minor": True,
         "wrong_lane": True, "better_caption": "Mummy dekh lo"},
    ]}
    codex = FakeCodex(answer)
    summary = editor_review.run(editor_ctx(store, codex))
    assert summary["reviewed"] == 2 and summary["sheets"] == 1 and codex.asked[0][2] == 1
    assert store.signals["a"]["caption_form"] == "bottom"  # the other signals stay
    assert store.signals["a"]["editor_review"]["wrong_lane"] is True and "c" not in store.signals
    assert [item["id"] for item in summary["wrong_lane"]] == ["a", "b"]
    assert [item["id"] for item in summary["weak"]] == ["b"]
    assert summary["better_captions"] == [{"id": "b", "now": "", "gpt": "Mummy dekh lo"}]
    assert '"lane": "adult"' in codex.asked[0][1]


def test_the_review_stops_quietly_when_codex_cannot_answer():
    store = FakeStore()
    store.stickers = [{"id": "a", "file_path": "a.webp", "rating": "general", "caption": "", "quality_signals": {}}]
    summary = editor_review.run(editor_ctx(store, FakeCodex(CodexUnavailable("usage_limit"))))
    assert summary["stopped"] == "usage_limit" and summary["reviewed"] == 0 and store.signals == {}


# ------------------------------------------------------------------ the caption mailbox, editor side
def waiting_row(source_id: str, adult: int) -> dict[str, Any]:
    request = {"picture": {"description": "a man shrugging"}, "want": {"general": 3, "adult": adult}}
    return {"id": source_id, "storage_path": f"p/{source_id}.jpg", "mime": "image/jpeg",
            "analysis": {"kind": "reaction", mailbox.KEY: {"state": "wanted", "request": request}}}


def test_the_captions_task_answers_each_picture_and_drops_unasked_adult_lines():
    store = FakeStore()
    store.requests = [waiting_row("s1", 0), waiting_row("s2", 2), waiting_row("s3", 0)]
    store.moved_on = {"s3"}
    lines = [{"setup": "", "text": "Mujhe kya pata", "language": "hinglish", "style": "reaction", "rating": "general",
              "emojis": [], "trend": "", "place": "bottom", "fit": 8},
             {"setup": "", "text": "Raat ko batata hoon", "language": "hinglish", "style": "double_meaning",
              "rating": "adult", "emojis": [], "trend": "", "place": "bottom", "fit": 7}]
    codex = FakeCodex({"pictures": [{"n": 1, "captions": lines}, {"n": 2, "captions": lines},
                                    {"n": 3, "captions": lines}]})
    summary = editor_captions.run(editor_ctx(store, codex))
    assert (summary["answered"], summary["moved_on"], summary["sheets"]) == (2, 1, 1)
    first = store.answers["s1"][mailbox.KEY]
    assert first["state"] == "done" and [c["text"] for c in first["captions"]] == ["Mujhe kya pata"]
    assert len(store.answers["s2"][mailbox.KEY]["captions"]) == 2 and first["model"] == "gpt-test"
    prompt = codex.asked[0][1]
    assert "a man shrugging" in prompt and '"n": 3' in prompt and "Return JSON only" in prompt
    assert "Trending in India" in prompt and "Already known" in prompt and summary["trending"] == 1


def test_a_picture_gpt_left_without_lines_is_marked_failed():
    store = FakeStore()
    store.requests = [waiting_row("s1", 0)]
    summary = editor_captions.run(editor_ctx(store, FakeCodex({"pictures": []})))
    assert summary["no_lines"] == 1 and store.answers["s1"][mailbox.KEY]["state"] == "failed"


# ------------------------------------------------------------------ the caption mailbox, worker side
def add_analyzed(store, seed: int, analysis) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "analyzed", "prescreen_score": 6.0, "attempts": 0,
                               "analysis": analysis.to_json()})
    return row["id"]


def no_writer(request):
    raise AssertionError("the worker's own writer must not be asked")


def test_with_gpt_captions_on_the_worker_asks_waits_and_then_publishes_gpt_lines(ctx, store, monkeypatch):
    ctx.settings = parse_settings(GPT_ON)
    monkeypatch.setattr(ctx.ai, "write_captions", no_writer)
    sid = add_analyzed(store, 71, make_analysis(category="office", reply_context="Kal tak ho jayega?"))
    summary = create.run(ctx, 10)
    assert summary["editor_asked"] == 1 and summary.get("published", 0) == 0
    row = store.source(sid)
    entry = mailbox.entry(row["analysis"])
    assert (row["status"], row["last_error"], row["attempts"]) == ("analyzed", "editor_waiting", 0)
    assert entry["state"] == "wanted" and entry["request"]["suggested_chat_message"] == "Kal tak ho jayega?"
    assert entry["request"]["want"]["general"] == 3
    assert parse_iso(row["locked_until"]) > utcnow() + timedelta(minutes=80)
    assert create.run(ctx, 10).get("claimed", 0) == 0  # leased while it waits
    # The editor answers and lifts the wait.
    line = {"setup": "", "text": "Kal pakka, promise", "language": "hinglish", "style": "office",
            "rating": "general", "emojis": [], "trend": "", "place": "bottom", "fit": 8}
    answered = mailbox.answer(row["analysis"], [line], model="gpt-test", now=utcnow())
    store.update_source(sid, {"analysis": answered, "locked_until": None})
    summary = create.run(ctx, 10)
    assert summary["published"] == 1
    sticker = store.rows("stickers")[0]
    assert sticker["caption"] == "Kal pakka, promise" and sticker["ai_generated"] is True
    assert sticker["quality_signals"]["caption_by"] == "gpt"  # the admin's GPT badge
    assert store.source(sid)["status"] == "used"


def test_without_an_answer_in_time_the_workers_own_writer_takes_over(ctx, store, monkeypatch):
    ctx.settings = parse_settings(GPT_ON)
    sid = add_analyzed(store, 72, make_analysis(category="office"))
    create.run(ctx, 10)
    later = utcnow() + timedelta(minutes=95)
    store.update_source(sid, {"locked_until": None})
    ctx.now = lambda: later
    written = []

    def writer(request):
        written.append(request)
        return [Caption("Meeting phir se?", fit=8)]

    monkeypatch.setattr(ctx.ai, "write_captions", writer)
    assert create.run(ctx, 10)["published"] == 1 and len(written) == 1
    assert store.rows("stickers")[0]["quality_signals"]["caption_by"] == "ai"
    assert mailbox.state(store.source(sid)) == "expired"


def test_gpt_lines_still_meet_the_hard_rules(ctx, store, monkeypatch):
    """A child's picture never carries an adult line, whoever wrote it."""
    ctx.settings = parse_settings(GPT_ON)
    monkeypatch.setattr(ctx.ai, "write_captions", no_writer)
    sid = add_analyzed(store, 73, make_analysis(category="funny", minors_likely=True, real_person=False,
                                                kind="cartoon"))
    create.run(ctx, 10)
    row = store.source(sid)
    adult = {"setup": "", "text": "Raat ko batata hoon", "language": "hinglish", "style": "double_meaning",
             "rating": "adult", "emojis": [], "trend": "", "place": "bottom", "fit": 9}
    general = {**adult, "text": "Homework kal karunga", "style": "reaction", "rating": "general", "fit": 7}
    store.update_source(sid, {"analysis": mailbox.answer(row["analysis"], [adult, general], model="m", now=utcnow()),
                              "locked_until": None})
    create.run(ctx, 10)
    assert [s["caption"] for s in store.rows("stickers")] == ["Homework kal karunga"]
    assert {s["rating"] for s in store.rows("stickers")} == {"general"}


def test_gpt_captions_are_off_unless_the_owner_turns_them_on(ctx, store):
    assert parse_settings({}).editor.gpt_captions is False
    assert parse_settings({"editor": {"captions": "nonsense"}}).editor.captions == "off"
    assert parse_settings({"editor": {"captions": "gpt", "wait_minutes": 0}}).editor.gpt_captions is False
    sid = add_analyzed(store, 74, make_analysis(category="office"))
    assert create.run(ctx, 10)["published"] == 1 and mailbox.state(store.source(sid)) is None


def test_the_editor_command_refuses_to_run_on_github_actions(monkeypatch, capsys):
    monkeypatch.setenv("GITHUB_ACTIONS", "true")
    assert cli.main(["editor", "trends"]) == 2
    assert "never on GitHub Actions" in capsys.readouterr().err


def test_each_editor_task_has_its_own_model_and_effort():
    """Owner, 10 Dec: news on a cheaper model, the lowest effort Codex accepts; the settings row can change both."""
    models = parse_settings({}).editor.models
    assert (models["trends"].model, models["trends"].effort) == ("gpt-6-luna", "low")
    assert models["captions"].model == "gpt-6.2-sol" and models["review"].model == "gpt-6.1-terra"
    chosen = parse_settings({"editor": {"models": {"trends": {"model": "gpt-6.2-sol", "effort": "medium"},
                                                   "review": {"model": "x; rm -rf /", "effort": "ultra"}}}})
    assert chosen.editor.models["trends"].model == "gpt-6.2-sol" and chosen.editor.models["trends"].effort == "medium"
    assert chosen.editor.models["review"].model == "gpt-6.1-terra" and chosen.editor.models["review"].effort == "low"
    command = CodexRunner(model="gpt-6-luna").command(workdir=Path("w"), schema=Path("s"), answer=Path("o"), images=[],
                                                      search=False)
    assert command[command.index("-m") + 1] == "gpt-6-luna"
