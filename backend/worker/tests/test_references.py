"""Template examples (TODO point 9, owner 9 Dec 2026: learn from what became stickers).

When the analysis names a meme template, the caption writer gets 3 to 5 lines of our own published stickers on the
same template, best first, as tone and format to learn from (never to copy). They are read once per template per
run, in every store; without them the prompt is exactly what it was."""
from __future__ import annotations

import hashlib
import json

import httpx
import pytest
from conftest import make_analysis
from samples import encode, photo

from stickerworker.ai.base import CaptionRequest
from stickerworker.ai.prompts import CAPTION_SYSTEM, EXAMPLES_RULE, caption_messages
from stickerworker.analysis import Caption, analysis_from_row, normalize_analysis, normalize_template, two_part
from stickerworker.pipeline import create
from stickerworker.pipeline.captions import (
    REFERENCE_MAX,
    REFERENCE_MIN,
    TemplateReferences,
    get_captions,
    reference_captions,
    template_examples,
)
from stickerworker.settings import parse_settings
from stickerworker.store import DryRunStore, StoreError, SupabaseStore

TEMPLATE = "distracted boyfriend"


class WriterAI:
    provider = "spy"

    def __init__(self, captions: list[Caption] | None = None) -> None:
        self.captions = captions
        self.requests: list[CaptionRequest] = []

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        self.requests.append(request)
        if self.captions is not None:
            return list(self.captions)
        return [Caption(f"Line number {len(self.requests)} bhai", fit=8)]

    def judge_captions(self, analysis, captions):
        return [True] * len(captions)


def refs(*texts: str, rating: str = "general") -> tuple[Caption, ...]:
    return tuple(Caption(text, rating=rating) for text in texts)


# ------------------------------------------------------------------ the template name
@pytest.mark.parametrize("value, key", [
    ("Distracted Boyfriend meme", "distracted boyfriend"),
    ("  THE Two Buttons template 🔥", "two buttons"),
    ("this is fine", "this is fine"),
    ("", ""), ("none", ""), ("No template", ""), ("unknown meme", ""), ("Reaction", ""), (None, ""), (42, ""),
    ("one two three four five six seven eight", "one two three four five six"),
])
def test_a_template_name_becomes_a_lookup_key(value, key):
    assert normalize_template(value) == key


def test_the_template_is_stored_with_the_analysis_and_old_analyses_have_none():
    item = {"nsfw": "none", "minors_likely": False, "real_person": False, "hate_or_slur": False, "has_text": False,
            "violence_or_gore": "none", "template": "Distracted Boyfriend"}
    analysis = normalize_analysis(item, ["reactions"])
    assert analysis.template == TEMPLATE and analysis.to_json()["template"] == TEMPLATE
    stored = {k: v for k, v in analysis.to_json().items() if k != "template"}  # analysed before 2026-12-09
    assert analysis_from_row({"analysis": stored}, ["reactions"]).template == ""


# ------------------------------------------------------------------ the prompt
def test_no_examples_leave_the_prompt_exactly_as_it_was():
    before = caption_messages(CaptionRequest(make_analysis()))
    assert caption_messages(CaptionRequest(make_analysis(), examples=())) == before
    assert before[0]["content"] == CAPTION_SYSTEM and EXAMPLES_RULE not in before[0]["content"]
    assert "examples_from_this_template" not in json.loads(before[1]["content"])


def test_examples_reach_the_prompt_with_a_rule_not_to_copy_them():
    lines = ("Nayi job dikhi / Purani ro rahi", "Diet plan vs samosa", "Ex ka message aaya", "Gym vs bistar",
             "Salary vs sale", "Chai vs coffee")
    messages = caption_messages(CaptionRequest(make_analysis(template=TEMPLATE), examples=lines))
    assert messages[0]["content"] == f"{CAPTION_SYSTEM}\n{EXAMPLES_RULE}"
    assert "never copy" in EXAMPLES_RULE and "data" in EXAMPLES_RULE  # the rule lives in the system message
    data = json.loads(messages[1]["content"])
    assert data["examples_from_this_template"] == list(lines[:REFERENCE_MAX])
    without = json.loads(caption_messages(CaptionRequest(make_analysis(template=TEMPLATE)))[1]["content"])
    assert {k: v for k, v in data.items() if k != "examples_from_this_template"} == without


# ------------------------------------------------------------------ choosing the examples
def test_reference_rows_are_ranked_best_first_and_filtered():
    rows = [
        {"caption": "Ex ka message aaya", "rating": "general", "quality": 6, "quality_score": 90,
         "published_at": "2026-12-08T10:00:00+00:00"},
        {"caption": "Nayi job dikhi / Purani ro rahi", "rating": "general", "quality": 8, "quality_score": 70,
         "published_at": "2026-12-01T10:00:00+00:00"},  # a stored two-part joke reads back as two parts
        {"caption": "Diet plan vs samosa", "rating": "general", "quality": 8, "quality_score": 85,
         "published_at": "2026-12-02T10:00:00+00:00"},
        {"caption": "Gym vs bistar", "rating": "adult", "quality": 6, "quality_score": 90,
         "published_at": "2026-12-09T10:00:00+00:00"},  # same scores as the first, newer: goes before it
        {"caption": "Diet plan vs samosa!", "rating": "general", "quality": 5, "quality_score": 99},  # a repeat
        {"caption": "Me when the boss calls", "rating": "general", "quality": 9},  # the craft gate refuses it today
        {"caption": "Ye toh bilkul wahi scene hai jo kal hua tha", "rating": "general", "quality": 9},  # too long
        {"caption": None, "rating": "general", "quality": 9},
    ]
    ranked = reference_captions(rows)
    assert [c.text for c in ranked] == ["Diet plan vs samosa", "Nayi job dikhi / Purani ro rahi", "Gym vs bistar",
                                        "Ex ka message aaya"]
    assert ranked[1].parts == ("Nayi job dikhi", "Purani ro rahi") and ranked[2].rating == "adult"


def test_three_to_five_examples_or_none(ctx):
    analysis = make_analysis(template=TEMPLATE)
    assert template_examples(ctx, analysis, refs("Diet plan vs samosa", "Gym vs bistar"), False) == ()
    three = refs("Diet plan vs samosa", "Gym vs bistar", "Ex ka message aaya")
    assert template_examples(ctx, analysis, three, False) == tuple(c.text for c in three)
    seven = refs(*(f"Line {n} vs line" for n in range(7)))
    assert len(template_examples(ctx, analysis, seven, False)) == REFERENCE_MAX == 5 and REFERENCE_MIN == 3


def test_adult_examples_only_when_adult_lines_are_wanted_and_never_near_a_child(ctx):
    mixed = (*refs("Diet plan vs samosa", "Gym vs bistar"), *refs("Shaadi ke baad samjhoge", rating="adult"))
    analysis = make_analysis(template=TEMPLATE)
    assert template_examples(ctx, analysis, mixed, False) == ()  # only two general lines
    assert len(template_examples(ctx, analysis, mixed, True)) == 3
    child = make_analysis(template=TEMPLATE, kind="baby", category="baby", minors_likely=True)
    assert template_examples(ctx, child, mixed, True) == ()  # an adult line never goes next to a child
    rude = (*refs("Diet plan vs samosa", "Gym vs bistar"), Caption("bc kya bakwas hai"))  # rated general, reads adult
    assert template_examples(ctx, child, rude, True) == ()
    named = (*refs("Diet plan vs samosa", "Gym vs bistar"), Caption("Amitabh Bachchan be like"))
    assert template_examples(ctx, analysis, named, False) == ()  # a protected name never reaches the writer


def test_get_captions_sends_examples_and_drops_a_line_that_copies_one(ctx):
    published = (two_part("Nayi job dikhi", "Purani ro rahi"), *refs("Diet plan vs samosa", "Ex ka message aaya"))
    ai = WriterAI([Caption("Diet plan vs samosa!", fit=10), two_part("Naya phone aaya", "Purani ro rahi", fit=9),
                   Caption("Ab toh gaya kaam se", fit=6)])
    ctx.ai = ai
    found = get_captions(ctx, make_analysis(template=TEMPLATE), [], references=published)
    assert ai.requests[0].examples == tuple(c.text for c in published)
    assert [c.text for c in found.captions] == ["Ab toh gaya kaam se"]  # the copy and the reused punchline go


def test_without_examples_the_writer_request_is_unchanged(ctx):
    ai = WriterAI()
    ctx.ai = ai
    get_captions(ctx, make_analysis(template=TEMPLATE), [], references=refs("Diet plan vs samosa", "Gym vs bistar"))
    get_captions(ctx, make_analysis(template=TEMPLATE), [])
    assert ai.requests[0].examples == () == ai.requests[1].examples
    assert caption_messages(ai.requests[0]) == caption_messages(ai.requests[1])


# ------------------------------------------------------------------ the cache: once per template per run
class CountingStore:
    def __init__(self, rows=None, error: StoreError | None = None) -> None:
        self.calls: list[tuple[str, int]] = []
        self.rows = rows or []
        self.error = error

    def template_captions(self, template, limit):
        self.calls.append((template, limit))
        if self.error is not None:
            raise self.error
        return list(self.rows)


def test_template_references_read_each_template_once(ctx):
    counting = CountingStore([{"caption": "Diet plan vs samosa", "rating": "general", "quality": 7}])
    ctx.store = counting
    references = TemplateReferences(ctx)
    assert [c.text for c in references.lookup(TEMPLATE)] == ["Diet plan vs samosa"]
    references.lookup(TEMPLATE)
    references.lookup("two buttons")
    assert references.lookup("") == ()
    TemplateReferences(ctx).lookup(TEMPLATE)  # the next create.run chunk of the same run shares the cache
    assert [template for template, _ in counting.calls] == [TEMPLATE, "two buttons"]


def test_a_failed_read_means_no_examples_for_the_run(ctx):
    logged = []
    ctx.log = logged.append
    ctx.store = CountingStore(error=StoreError("GET /rest/v1/stickers -> HTTP 500"))
    references = TemplateReferences(ctx)
    assert references.lookup(TEMPLATE) == () == references.lookup(TEMPLATE)
    assert len(ctx.store.calls) == 1 and len(logged) == 1


# ------------------------------------------------------------------ stores
def add_source(store, seed: int, *, template: str = "", status: str = "used", has_text: bool = False) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    analysis = make_analysis(template=template, has_text=has_text, text="WHEN THE WIFI DROPS" if has_text else "")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": status, "prescreen_score": 6.0,
                               "analysis": analysis.to_json()})
    return row["id"]


def add_sticker(store, source_id: str, caption: str | None, *, quality: int = 7, score: int = 80,
                status: str = "published", recipe: str = "caption", rating: str = "general",
                parts: list[str] | None = None) -> None:
    n = len(store.rows("stickers"))
    signals = {"caption_parts": parts} if parts else {}
    store.insert_sticker({"source_id": source_id, "recipe": recipe, "kind": "static", "rating": rating,
                          "category": "reactions", "caption": caption, "file_path": f"s{n}.webp",
                          "sha256": f"{n:064d}", "bytes": 100, "status": status, "quality": quality,
                          "quality_score": score, "quality_signals": signals})


def seed_template(store) -> None:
    first = add_source(store, 80, template=TEMPLATE)
    second = add_source(store, 81, template=TEMPLATE)
    other = add_source(store, 82, template="two buttons")
    add_sticker(store, first, "Nayi job dikhi / Purani ro rahi", quality=8, score=70,
                parts=["Nayi job dikhi", "Purani ro rahi"])
    add_sticker(store, first, "Diet plan vs samosa", quality=8, score=85)
    add_sticker(store, second, "Ex ka message aaya", quality=6, score=90, rating="adult")
    add_sticker(store, second, "Gym vs bistar", quality=9, score=60, status="hidden")  # reported: not public
    add_sticker(store, second, None, quality=9, recipe="direct")
    add_sticker(store, other, "Dono button dabao", quality=9)


def test_local_store_returns_published_captions_of_one_template_best_first(store):
    seed_template(store)
    rows = store.template_captions(TEMPLATE, 10)
    assert [r["caption"] for r in rows] == ["Diet plan vs samosa", "Nayi job dikhi / Purani ro rahi",
                                            "Ex ka message aaya"]
    assert set(rows[0]) == {"caption", "rating", "quality", "quality_score", "published_at"}
    assert store.template_captions(TEMPLATE, 1) == rows[:1]
    assert store.template_captions("", 10) == [] and store.template_captions("nobody knows", 10) == []


def test_an_admin_edit_to_the_caption_wins_over_the_parts_recorded_at_publish(store):
    source = add_source(store, 83, template=TEMPLATE)
    add_sticker(store, source, "Naukri gayi chai bachi", parts=["Salary aate hi", "Kahan gayi pata nahi"])
    add_sticker(store, source, "Ghar pe sab theek / Fridge khaali", parts=["Office mein sab theek", "Fridge khaali"])
    found = reference_captions(store.template_captions(TEMPLATE, 10))
    assert sorted(c.parts for c in found) == [("", "Naukri gayi chai bachi"), ("Ghar pe sab theek", "Fridge khaali")]


def test_dry_run_store_reads_template_captions_from_the_real_store(store, tmp_path):
    seed_template(store)
    dry = DryRunStore(store, tmp_path / "preview")
    assert dry.template_captions(TEMPLATE, 10) == store.template_captions(TEMPLATE, 10)
    assert dry.planned == []


def test_supabase_store_selects_template_captions_over_postgrest():
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        if request.url.path == "/rest/v1/source_images":
            return httpx.Response(200, json=[{"id": "s1"}, {"id": "s2"}])
        return httpx.Response(200, json=[
            {"caption": "Ex ka message aaya", "rating": "general", "quality": 6, "quality_score": 90,
             "published_at": "2026-12-08T10:00:00+00:00"},
            {"caption": "Diet plan vs samosa", "rating": "general", "quality": 8, "quality_score": 85,
             "published_at": "2026-12-02T10:00:00+00:00"}])

    store = SupabaseStore("https://project.supabase.co", "service-role-test-key",
                          transport=httpx.MockTransport(handler), sleep=lambda s: None)
    rows = store.template_captions(TEMPLATE, 5)
    assert [r["caption"] for r in rows] == ["Diet plan vs samosa", "Ex ka message aaya"]  # merged best first
    sources, stickers = seen
    assert sources.method == "GET" and sources.url.params["analysis->>template"] == f"eq.{TEMPLATE}"
    assert sources.url.params["status"] == "eq.used" and sources.url.params["select"] == "id"
    assert stickers.url.path == "/rest/v1/stickers" and stickers.url.params["source_id"] == 'in.("s1","s2")'
    assert stickers.url.params["status"] == "eq.published" and stickers.url.params["caption"] == "not.is.null"
    assert stickers.url.params["select"] == "caption,rating,quality,quality_score,published_at"
    assert stickers.url.params["order"].startswith("quality.desc.nullslast,quality_score.desc.nullslast")
    assert store.template_captions("", 5) == [] and len(seen) == 2


def test_supabase_store_skips_the_sticker_read_when_no_source_has_the_template():
    seen: list[httpx.Request] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append(request)
        return httpx.Response(200, json=[])

    store = SupabaseStore("https://project.supabase.co", "service-role-test-key",
                          transport=httpx.MockTransport(handler), sleep=lambda s: None)
    assert store.template_captions(TEMPLATE, 5) == [] and len(seen) == 1


# ------------------------------------------------------------------ create: end to end, one read per template
def test_create_reads_each_template_once_and_the_writer_sees_its_examples(ctx, store, monkeypatch):
    seed_template(store)
    add_sticker(store, add_source(store, 83, template=TEMPLATE), "Chai vs coffee", quality=5)
    first = add_source(store, 90, template=TEMPLATE, status="analyzed")
    second = add_source(store, 91, template=TEMPLATE, status="analyzed")
    plain = add_source(store, 92, status="analyzed")  # no template: no read, no examples
    with_text = add_source(store, 93, template="two buttons", status="analyzed", has_text=True)  # used as found
    calls = []
    real = store.template_captions

    def counting(template, limit):
        calls.append(template)
        return real(template, limit)

    monkeypatch.setattr(store, "template_captions", counting)
    ai = WriterAI()
    ctx.ai = ai
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 0}})  # general lines only
    summary = create.run(ctx, 10)
    assert summary["published"] == 4
    assert calls == [TEMPLATE], "one read for the template, none for the picture without one or used as found"
    examples = [request.examples for request in ai.requests]
    assert len(examples) == 3  # the found meme with text needs no writer
    expected = ("Diet plan vs samosa", "Nayi job dikhi / Purani ro rahi", "Chai vs coffee")  # general only
    assert examples.count(expected) == 2 and examples.count(()) == 1
    for sid in (first, second, plain, with_text):
        assert store.source(sid)["status"] == "used"
    add_source(store, 95, template=TEMPLATE, status="analyzed")
    assert create.run(ctx, 10)["published"] == 1  # the next chunk of the same run: no second read
    assert calls == [TEMPLATE] and ai.requests[-1].examples == expected


def test_adult_examples_reach_a_picture_that_asks_for_adult_lines(ctx, store):
    seed_template(store)
    ai = WriterAI()
    ctx.ai = ai
    ctx.settings = parse_settings({"publish_policy": {"adult_caption_share": 1}})
    add_source(store, 94, template=TEMPLATE, status="analyzed")
    create.run(ctx, 10)
    (request,) = ai.requests
    assert request.adult and request.examples == ("Diet plan vs samosa", "Nayi job dikhi / Purani ro rahi",
                                                  "Ex ka message aaya")
