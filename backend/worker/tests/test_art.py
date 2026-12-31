"""AI sticker art (pipeline/art.py, artrules.py). The image model is always a fake: no test reaches Cloudflare."""
from __future__ import annotations

import base64
import hashlib
import io
import json
from dataclasses import replace
from datetime import UTC, datetime, timedelta

import httpx
import pytest
from conftest import make_analysis
from PIL import Image, ImageDraw
from samples import encode, photo

from stickerworker import cli
from stickerworker.ai.cloudflare_image import FluxClient
from stickerworker.analysis import Crop
from stickerworker.config import Env
from stickerworker.imaging.validate import require_valid
from stickerworker.pipeline import art, artrules, create, prescreen
from stickerworker.pipeline import trends as trends_stage
from stickerworker.pipeline.analyze import analysis_fields
from stickerworker.pipeline.occasions import OCCASIONS, active_occasions
from stickerworker.pipeline.recipes import plan_recipes
from stickerworker.pipeline.runner import STAGES, run_stages
from stickerworker.settings import parse_settings
from stickerworker.store.base import SOURCES_BUCKET, STICKERS_BUCKET
from stickerworker.timeutil import iso

PEOPLE = ["Virat Kohli", "Shah Rukh Khan", "Narendra Modi"]
NOW = datetime(2026, 12, 16, 6, 0, tzinfo=UTC)  # a Wednesday in the wedding season
ON = {"art": {"restyle": True, "trending": True}}


def drawing(color: str = "orange", side: int = 1024) -> bytes:
    """What the image model is asked for: one outlined subject on plain white."""
    image = Image.new("RGB", (side, side), "white")
    draw = ImageDraw.Draw(image)
    draw.ellipse((200, 200, 824, 824), fill=color, outline="black", width=28)
    for x in (400, 624):
        draw.ellipse((x - 40, 420, x + 40, 500), fill="black")
    draw.arc((380, 520, 644, 700), 10, 170, fill="black", width=28)
    buffer = io.BytesIO()
    image.save(buffer, "PNG")
    return buffer.getvalue()


class Cloud:
    """A fake Workers AI: keeps every request body and answers with a new drawing each time."""

    def __init__(self, status: int = 200, code: int = 0) -> None:
        self.bodies: list[bytes] = []
        self.status, self.code = status, code

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.bodies.append(request.read())
        if self.status != 200:
            return httpx.Response(self.status, json={"errors": [{"code": self.code, "message": ""}]})
        color = ("orange", "red", "green", "blue", "purple", "yellow")[len(self.bodies) % 6]
        return httpx.Response(200, json={"result": {"image": base64.b64encode(
            drawing(color, 1024 + len(self.bodies))).decode()}})


@pytest.fixture
def cloud() -> Cloud:
    return Cloud()


@pytest.fixture
def drawing_ctx(ctx, store, cloud, monkeypatch):
    ctx.settings = parse_settings(ON)
    ctx.artist = FluxClient("ACC", "tok", ledger=store.log_ai_call, transport=httpx.MockTransport(cloud))
    ctx._protected = list(PEOPLE)
    ctx.now = lambda: NOW
    monkeypatch.setattr(art, "signed", lambda image: False)  # tesseract is not on every PC
    return ctx


def kept_back(ctx, analysis=None, **fields) -> str:
    """A collected picture the sticker check turned down."""
    store, seed = ctx.store, int(fields.pop("seed", 5))
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data).hexdigest()
    path = f"handnavigate/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    analysis = analysis or make_analysis(category="funny", sticker_score=4, mood=("shocked",), description="a clay pot")
    row = {"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data), "site": "pinterest",
           "source_url": f"https://example.org/{seed}.jpg", "page_url": f"https://example.org/pin/{seed}",
           "author": "Asha", "collector": "handnavigate", "topic_hint": "shock reaction", "ocr_text": "", "frames": 1,
           **analysis_fields(ctx, analysis), "status": "rejected", "last_error": "not_a_sticker:low_sticker_score",
           **fields}
    return store.insert_source(row)["id"]


def trend(store, title: str, **fields) -> None:
    store.upsert_trends([{"title": title, "source": "google", "score": 5.0, "keywords": [], **fields}])


# ------------------------------------------------------------------ switches
def test_both_kinds_are_off_until_the_owner_turns_them_on():
    cfg = parse_settings({}).art
    assert (cfg.restyle, cfg.trending, cfg.per_day, cfg.neurons_per_day) == (False, False, 10, 5000)
    odd = parse_settings({"art": {"restyle": "yes", "per_day": 5000, "neurons_per_day": 99_999}}).art
    assert odd.restyle is False and odd.per_day == 90 and odd.neurons_per_day == 10_000
    assert STAGES.index("art") < STAGES.index("prescreen")


def test_while_off_the_stage_reads_nothing_and_asks_for_nothing(drawing_ctx, store, cloud):
    drawing_ctx.settings = parse_settings({})
    kept_back(drawing_ctx)
    trend(store, "mumbai rain today")
    drawing_ctx.store = None  # any read or write would fail
    assert art.run(drawing_ctx) == {"skipped": "art_off"}
    assert not cloud.bodies and not store.rows("ai_calls") and len(store.rows("source_images")) == 1


def test_the_cli_builds_no_image_client_while_off(store):
    env = Env.from_environ({"CLOUDFLARE_ACCOUNT_ID": "ACC", "CLOUDFLARE_API_TOKEN": "tok"})
    assert env.has_cloudflare
    assert cli._artist(env, store, parse_settings({}), offline=False) is None
    assert cli._artist(env, store, parse_settings(ON), offline=True) is None  # --local and --dry-run
    assert isinstance(cli._artist(env, store, parse_settings(ON), offline=False), FluxClient)


def test_the_stage_does_nothing_when_the_result_could_not_be_checked(drawing_ctx, cloud):
    drawing_ctx.settings = parse_settings(ON)
    ai, drawing_ctx.ai = drawing_ctx.ai, None
    assert art.run(drawing_ctx) == {"skipped": "no_picture_analysis"}
    drawing_ctx.ai = ai
    ai.remaining = lambda kind: 0
    assert art.run(drawing_ctx) == {"skipped": "vision_budget_exhausted"}
    drawing_ctx.artist = None
    assert art.run(drawing_ctx) == {"skipped": "no_image_model"}
    assert not cloud.bodies


# ------------------------------------------------------------------ prompts
def test_every_prompt_we_can_build_passes_our_own_rules():
    topics = {topic.label: topic for topic in (*artrules.TOPICS, *artrules.OCCASION_ART.values())}
    prompts = [artrules.trend_prompt(subject, feeling) for topic in topics.values() for subject in topic.subjects
               for feeling in artrules.FEELINGS] + [artrules.restyle_prompt(f) for f in artrules.FEELINGS]
    assert len(prompts) > 300
    for prompt in prompts:
        assert artrules.prompt_problem(prompt, PEOPLE) == "", prompt
        assert "no text" in prompt and len(prompt) < 1500


@pytest.mark.parametrize("words", [
    "Virat Kohli laughing", "a nude woman", "a sexy cat", "madarchod laughing", "a cute baby", "Pikachu crying",
    "a ball in the style of Van Gogh", "a Netflix cup", "BJP rally"])
def test_a_prompt_with_a_person_a_brand_a_child_or_a_listed_word_is_refused(words):
    assert artrules.prompt_problem(f"Cartoon sticker art of {words}. {artrules.LOOK}", PEOPLE)


def test_a_refused_prompt_is_not_sent(drawing_ctx, store, cloud, monkeypatch):
    monkeypatch.setattr(artrules, "trend_prompt", lambda subject, feeling: "Virat Kohli as a cartoon")
    drawing_ctx.settings = parse_settings({"art": {"trending": True}})
    trend(store, "India T20 innings today")
    summary = art.run(drawing_ctx)
    assert summary["prompt_refused"] > 0 and not cloud.bodies


# ------------------------------------------------------------------ trends
@pytest.mark.parametrize("title", [
    "Train accident kills 12", "Actor death shocks fans", "Supreme Court verdict on film", "Bail plea in cricket scam",
    "Assembly election results", "Prime Minister speech on salary", "Ram Navami holiday", "Temple fire",
    "Eid namaz timings",
    "Virat Kohli century", "MMS leaked from phone", "Singer divorce case", "चुनाव नतीजे"])
def test_sad_legal_religious_political_and_personal_trends_are_skipped(title):
    assert artrules.trend_problem({"title": title}, PEOPLE), title


def test_a_sad_word_in_the_summary_is_enough():
    assert artrules.trend_problem({"title": "t20 match", "summary": "Two people dead after stand collapses"}, PEOPLE)


@pytest.mark.parametrize(("title", "label"), [
    ("ind vs aus t20 live score", "cricket match"), ("cbse class 12 result date", "exam result"),
    ("mumbai rain today", "rain and chai"), ("gold price today", "salary day"),
    ("dense fog in delhi", "winter morning")])
def test_a_plain_trend_becomes_one_of_our_topics(title, label):
    assert artrules.trend_problem({"title": title}, PEOPLE) == ""
    assert artrules.topic_of({"title": title}).label == label


def test_worship_only_occasions_are_never_drawn():
    known = {occasion.id for occasion in OCCASIONS}
    assert set(artrules.OCCASION_ART) <= known
    assert known - set(artrules.OCCASION_ART) == {"maha-shivaratri", "ram-navami"}


# ------------------------------------------------------------------ what may be redrawn
OK_ROW = {"collector": "handnavigate", "ocr_text": "", "page_url": "https://example.org/pin/1", "frames": 1,
          "mime": "image/jpeg", "topic_hint": "shock reaction"}
OK = make_analysis(category="funny", description="a clay pot", sticker_score=4)


def test_a_plain_kept_back_picture_may_be_redrawn():
    assert artrules.restyle_problem(OK_ROW, OK, PEOPLE, adult_topic=False) == ""


@pytest.mark.parametrize(("changes", "why"), [
    ({"real_person": True}, "real_person"), ({"public_figure": "Somebody"}, "real_person"),
    ({"minors_likely": True}, "possible_child"), ({"kind": "baby"}, "possible_child"),
    ({"nsfw": "suggestive"}, "nsfw"), ({"nsfw": "explicit"}, "nsfw"), ({"category": "adult"}, "adult_lane"),
    ({"category": "dark"}, "adult_lane"), ({"politics": True}, "unsafe_subject"),
    ({"violence_or_gore": "mild"}, "unsafe_subject"), ({"category": "movies"}, "film_or_template"),
    ({"template": "Hera Pheri"}, "film_or_template"), ({"has_text": True}, "has_words"),
    ({"description": "Pikachu dancing"}, "known_character_or_brand"),
    ({"description": "Shin Chan dancing"}, "possible_child"),
    ({"description": "a girl in a uniform"}, "child"),
    ({"description": "a pot with a watermark"}, "watermark_or_credit"), ({"mood": (), "tags": ()}, "no_clear_moment"),
    ({"sticker_score": 2}, "no_clear_moment")])
def test_the_picture_is_not_sent(changes, why):
    assert artrules.restyle_problem(OK_ROW, replace(OK, **changes), PEOPLE, adult_topic=False) == why


@pytest.mark.parametrize(("changes", "why"), [
    ({"collector": "creator"}, "not_a_collected_picture"), ({"collector": "admin"}, "not_a_collected_picture"),
    ({"collector": artrules.COLLECTOR}, "not_a_collected_picture"), ({"mime": "video/mp4"}, "moving_picture"),
    ({"ocr_text": None}, "watermark_unchecked"), ({"ocr_text": "@asha.draws"}, "watermark_or_credit"),
    ({"ocr_text": "www.shutterstock.com"}, "watermark_or_credit"), ({"page_url": None}, "no_credit"),
    ({"license": "CC BY-ND 4.0"}, "licence_forbids_changes"),
    ({"analysis": {"metadata": {"film": "Sholay"}}}, "film_or_template"),
    ({"analysis": {"metadata": {"text": "small print"}}}, "has_words")])
def test_the_row_is_not_sent(changes, why):
    assert artrules.restyle_problem({**OK_ROW, **changes}, OK, PEOPLE, adult_topic=False) == why


def test_an_18_plus_topic_is_not_sent():
    assert artrules.restyle_problem(OK_ROW, OK, PEOPLE, adult_topic=True) == "adult_lane"


# ------------------------------------------------------------------ the stage
def test_a_restyle_keeps_the_credit_and_waits_for_the_normal_checks(drawing_ctx, store, cloud):
    drawing_ctx.settings = parse_settings({"art": {"restyle": True}})
    original = kept_back(drawing_ctx, replace(OK, crop=Crop(0.1, 0.1, 0.8, 0.8)))
    person = kept_back(drawing_ctx, replace(OK, real_person=True), seed=6)
    child = kept_back(drawing_ctx, replace(OK, description="a small girl"), seed=7)
    summary = art.run(drawing_ctx)
    assert summary["drawn_restyle"] == 1 and summary["skipped_child"] == 1 and len(cloud.bodies) == 1
    assert b'name="input_image_0"' in cloud.bodies[0]
    (made,) = [row for row in store.rows("source_images") if artrules.is_art(row)]
    assert made["status"] == "new" and not store.rows("stickers")
    assert (made["site"], made["author"], made["page_url"]) == ("pinterest", "Asha", "https://example.org/pin/5")
    info = artrules.art_of(made)
    assert info["from_source"] == original and info["kind"] == "restyle" and info["id"] and info["model"]
    assert store.source(original)["status"] == "rejected"  # still kept back itself
    assert store.source(original)["prescreen"]["restyled"]["result"] == f"source:{made['id']}"
    assert store.source(child)["prescreen"]["restyled"]["result"] == "child"
    assert not (store.source(person)["prescreen"] or {}).get("restyled")  # the query never offered it
    assert "drawn_restyle" not in art.run(drawing_ctx) and len(cloud.bodies) == 1


def test_a_taken_down_or_signed_picture_is_not_redrawn(drawing_ctx, store, cloud, monkeypatch):
    drawing_ctx.settings = parse_settings({"art": {"restyle": True}})
    sid = kept_back(drawing_ctx)
    monkeypatch.setattr(art, "signed", lambda image: True)
    assert art.run(drawing_ctx)["skipped_watermark_or_credit"] == 1
    store.update_source(sid, {"prescreen": {}})
    monkeypatch.setattr(art, "signed", lambda image: None)  # no text reader on this machine
    assert art.run(drawing_ctx)["skipped_watermark_unchecked"] == 1
    assert not store.source(sid)["prescreen"].get("restyled")  # another machine may read it
    monkeypatch.setattr(art, "signed", lambda image: False)
    monkeypatch.setattr(type(drawing_ctx.takedowns), "match", lambda self, **kw: "taken_down")
    assert art.run(drawing_ctx)["skipped_takedown"] == 1
    assert not cloud.bodies


def test_trend_pictures_are_invented_and_never_repeat(drawing_ctx, store, cloud):
    drawing_ctx.settings = parse_settings({"art": {"trending": True}})
    trend(store, "ind vs aus t20 live score")
    trend(store, "Virat Kohli century")
    summary = art.run(drawing_ctx)
    assert summary["drawn_trend"] == art.PER_RUN and "stopped" not in summary
    made = store.rows("source_images")
    assert all(row["site"] == "stickerdock" and row["author"] == "StickerDock AI" for row in made)
    assert len({row["topic_hint"] for row in made}) == len(made)
    assert not any(b"Kohli" in body or b"aus" in body for body in cloud.bodies)  # no headline word is sent
    again = art.run(drawing_ctx)
    hints = [row["topic_hint"] for row in store.rows("source_images")]
    assert again["drawn_trend"] == 5 and len(set(hints)) == 10
    assert art.run(drawing_ctx) == {"skipped": "daily_cap", "drawn_today": 10}


def test_it_stops_before_a_picture_it_cannot_afford_and_counts_the_metadata_fallback(drawing_ctx, store, cloud):
    drawing_ctx.settings = parse_settings({"art": {"trending": True, "neurons_per_day": 1000}})
    trend(store, "mumbai rain today")
    store.log_ai_call({"provider": "cloudflare", "model": "llama", "purpose": "metadata", "ok": True, "status": 200,
                       "units": 1, "input_tokens": 100_000, "output_tokens": 5_000})  # 749 neurons
    summary = art.run(drawing_ctx)
    assert summary["drawn_trend"] == 2 and summary["stopped"] == "neuron_limit" and len(cloud.bodies) == 2
    assert summary["neurons_used_today"] == 749 + 2 * 105


@pytest.mark.parametrize(("status", "code", "stopped"), [
    (429, 3036, "free_neurons_used_up"), (429, 3040, "image_model_waiting"), (403, 5016, "image_model_off")])
def test_a_failing_model_stops_the_run_and_the_pipeline_goes_on(drawing_ctx, store, cloud, status, code, stopped):
    cloud.status, cloud.code = status, code
    trend(store, "mumbai rain today")
    ok, results = run_stages(drawing_ctx, "all", offline=True, local=True)
    assert ok and results["art"]["stopped"].startswith(stopped) and len(cloud.bodies) == 1
    assert results["art"]["neurons_used_today"] >= 0 and "create" in results


# ------------------------------------------------------------------ from the drawing to a sticker
def drawn(ctx, store, **analysis) -> dict:
    """One trend picture through art and prescreen, with this analysis stored."""
    ctx.settings = parse_settings({"art": {"trending": True, "per_day": 1}})
    trend(store, "ind vs aus t20 live score")
    assert art.run(ctx, 1)["drawn_trend"] == 1
    prescreen.run(ctx, 10)
    (row,) = store.rows("source_images")
    assert row["status"] == "screened" and artrules.art_of(row)["kind"] == "trend"
    base = make_analysis(kind="cartoon", category="funny", description="an angry ball", tags=("angry", "ball"))
    store.update_source(row["id"], analysis_fields(ctx, replace(base, **analysis)))
    return row


def test_a_drawing_becomes_a_labelled_cut_out_sticker_with_our_caption(drawing_ctx, store):
    row = drawn(drawing_ctx, store)
    drawing_ctx.settings = parse_settings({**ON, "publish_policy": {"adult_lane": True}})
    summary = create.run(drawing_ctx, 5)
    (sticker,) = store.rows("stickers")
    assert store.source(row["id"])["status"] == "used", summary
    assert sticker["recipe"] == "original" and sticker["ai_generated"] and sticker["caption"]
    assert sticker["rating"] == "general" and sticker["status"] == "published"
    assert sticker["credit"]["author"] == "StickerDock AI"
    record = sticker["quality_signals"]["art"]
    assert record["id"] and record["model"].endswith("flux-2-klein-4b") and record["label"]
    image = require_valid(store.download(STICKERS_BUCKET, sticker["file_path"]), "static")
    assert image is not None
    pixels = Image.open(io.BytesIO(store.download(STICKERS_BUCKET, sticker["file_path"]))).convert("RGBA")
    assert pixels.getpixel((2, 2))[3] == 0  # the white paper is gone


@pytest.mark.parametrize(("changes", "why"), [
    ({"real_person": True}, "art:real_person"), ({"has_text": True, "text": "CRIKCET"}, "art:model_wrote_words"),
    ({"kind": "baby"}, "possible_child"), ({"nsfw": "suggestive"}, "not_general"),
    ({"category": "adult"}, "not_general"), ({"description": "Pikachu is angry"}, "art:known_character_or_brand")])
def test_a_drawing_that_shows_what_it_must_not_is_dropped(drawing_ctx, store, changes, why):
    row = drawn(drawing_ctx, store, **changes)
    create.run(drawing_ctx, 5)
    done = store.source(row["id"])
    assert done["status"] == "rejected" and not store.rows("stickers"), done["last_error"]
    assert why in done["last_error"] or done["last_error"].startswith("policy:")


def test_a_drawing_nobody_analysed_is_never_published(drawing_ctx, store):
    row = drawn(drawing_ctx, store)
    store.update_source(row["id"], {"analysis": None})
    create.run(drawing_ctx, 5)
    assert not store.rows("stickers") and store.source(row["id"])["status"] != "used"


def test_an_old_trend_picture_is_not_published(drawing_ctx, store):
    row = drawn(drawing_ctx, store)
    info = {**artrules.art_of(store.source(row["id"])), "at": iso(drawing_ctx.now() - timedelta(days=3))}
    store.update_source(row["id"], {"prescreen": {**store.source(row["id"])["prescreen"], "art": info}})
    create.run(drawing_ctx, 5)
    assert store.source(row["id"])["last_error"] == "art:trend_is_over"


def test_a_restyle_that_looks_like_its_original_is_not_a_duplicate(drawing_ctx, store, monkeypatch):
    drawing_ctx.settings = parse_settings({"art": {"restyle": True}})
    original = kept_back(drawing_ctx)
    assert art.run(drawing_ctx)["drawn_restyle"] == 1
    (made,) = [row for row in store.rows("source_images") if artrules.is_art(row)]
    picture = Image.open(io.BytesIO(store.download(SOURCES_BUCKET, made["storage_path"])))
    store.update_source(original, {"phash": prescreen.phash_hex(picture)})
    prescreen.run(drawing_ctx, 5)
    assert store.source(made["id"])["status"] == "screened"
    assert artrules.art_of(store.source(made["id"]))["from_source"] == original


def test_the_plan_for_a_drawing_is_one_captioned_still():
    plan = plan_recipes(OK, animated_source=False, cutout_available=True, motion_enabled=True, drawn=True)
    assert plan.recipes == ("caption",)
    assert plan_recipes(replace(OK, has_text=True), animated_source=False, cutout_available=True, motion_enabled=True,
                        drawn=True).reason == "model_wrote_words"


# ------------------------------------------------------------------ samples
def test_samples_write_files_and_nothing_else(drawing_ctx, store, tmp_path, monkeypatch):
    drawing_ctx.settings = parse_settings({})  # both kinds off: the samples come first
    monkeypatch.setattr(cli, "_flux", lambda env, s: drawing_ctx.artist)
    monkeypatch.setattr(cli, "_ai", lambda *a, **kw: drawing_ctx.ai)
    monkeypatch.setattr(cli, "LocalStore", lambda path: store)
    monkeypatch.setenv("CLOUDFLARE_ACCOUNT_ID", "ACC")
    monkeypatch.setenv("CLOUDFLARE_API_TOKEN", "tok")
    sid = kept_back(drawing_ctx)
    trend(store, "ind vs aus t20 live score")
    out = tmp_path / "samples"
    assert cli.main(["art-samples", "--count", "3", "--out", str(out), "--local", str(tmp_path)]) == 0
    made = json.loads((out / "samples.json").read_text(encoding="utf-8"))
    assert [item["kind"] for item in made] == ["trend", "restyle", "trend"]
    for item in made:
        assert (out / item["picture"]).is_file() and item["caption"] and item["check"] == "passes the picture rules"
        require_valid((out / item["sticker"]).read_bytes(), "static")
    assert made[1]["credit"] == "https://example.org/pin/5" and (out / made[1]["before"]).is_file()
    assert "AI-generated" in (out / "index.html").read_text(encoding="utf-8")
    assert not store.rows("stickers") and len(store.rows("source_images")) == 1
    assert not (store.source(sid)["prescreen"] or {}).get("restyled")
    assert len([call for call in store.rows("ai_calls") if call["purpose"] == "image"]) == 3  # they cost neurons


@pytest.mark.parametrize("args", [["--count", "0"], ["--count", "21"], []])
def test_samples_need_a_sane_count_and_the_keys(args, tmp_path, monkeypatch):
    monkeypatch.delenv("CLOUDFLARE_ACCOUNT_ID", raising=False)
    monkeypatch.delenv("CLOUDFLARE_API_TOKEN", raising=False)
    assert cli.main(["art-samples", "--out", str(tmp_path / "x"), "--local", str(tmp_path), *args]) == 2
    assert not (tmp_path / "x").exists()


def test_occasions_of_the_day_are_found_for_the_test_date():
    assert "wedding-season" in {occasion.id for occasion in active_occasions(NOW.date())}


# What the art stage skipped before its list was built on trends.OFF_LIMITS (31 Dec 2026).
BEFORE = """court case verdict bail arrest arrested arrests fir cbi ed nia police jail prison petition lawsuit
accused custody scam fraud convicted sentenced judge tribunal chargesheet raid raids crime legal banned ban
religion religious temple mandir masjid mosque church gurudwara dargah puja pooja aarti god goddess lord ram rama shiva
shiv krishna hanuman durga ganesh ganpati allah jesus hindu hindus muslim muslims islam islamic christian christians
sikh sikhs jain buddhist namaz ramadan ramzan hajj kumbh waqf saint baba swami ekadashi vrat shivratri shivaratri navami
jayanti panchang darshan yatra election elections poll polls vote votes voting voter voters minister ministers cm pm mla
mlas mp mps party parliament assembly sabha government govt sarkar congress bjp aap tmc dmk aiadmk sena bill protest
protests bandh manifesto governor president army border pakistan china kashmir reservation caste divorce divorced leaked
leak mms affair hospital hospitalised hospitalized cancer stroke injury critical disease virus outbreak harassment abuse
abused molested kidnapped stabbed fire landslide evacuated rescue layoff layoffs evicted controversy slammed
trolled"""
STEMS_BEFORE = ("मौत", "निधन", "हत्या", "हादस", "दुर्घटना", "कोर्ट", "अदालत", "गिरफ्तार", "पुलिस", "चुनाव", "मंत्री",
                "मंदिर", "मस्जिद", "बलात्कार", "धर्म", "पूजा", "हमल", "घायल")


def test_nothing_is_drawn_for_any_word_that_was_skipped_before():
    drawn = [w for w in (*BEFORE.split(), *STEMS_BEFORE)
             if not artrules.trend_problem({"title": f"cricket {w} today"}, PEOPLE)]
    assert drawn == []
    assert set(trends_stage.OFF_LIMITS) <= set(artrules.SKIP_WORDS)  # the shorter list is part of the longer one
