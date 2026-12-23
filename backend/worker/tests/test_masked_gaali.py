"""Masked gaali (owner, 23 Dec 2026; docs/research/masked-gaali-and-implied-humour.md): a starred word counts as the
word it hides, our own captions carry gaali only masked or as a short form, and names, tags and descriptions have none.
Implied humour: the ways of implying a joke that the 18+ writer is given."""
from __future__ import annotations

import json
from dataclasses import replace

import pytest
from conftest import make_analysis, policy

from stickerworker.ai.base import AIUnavailable, CaptionRequest
from stickerworker.ai.prompts import (
    ADULT_PROMPT_LINES,
    CAPTION_SYSTEM,
    GAALI_RULE,
    IMPLIED,
    JUDGE_GAALI,
    caption_messages,
    judge_messages,
)
from stickerworker.analysis import Caption, normalize_analysis, two_part
from stickerworker.editor import captions as editor_captions
from stickerworker.editor.prompts import captions_prompt
from stickerworker.editor.review import verdict as review_verdict
from stickerworker.imaging.text import DEVANAGARI_FONT, LATIN_FONT, has_glyph, layout_caption
from stickerworker.lexicon import lexical_flags, mask_line, mask_word, spelled_gaali, without_gaali
from stickerworker.pipeline.captions import caption_request, craft_problem, get_captions, implied_ways
from stickerworker.policy import decide, gaali_mode, own_caption, screen_source
from stickerworker.settings import parse_settings

CARTOON = make_analysis(kind="cartoon", category="adult")

# The research note's word table: spelling, "Write as", mask.
TABLE = [
    ("madarchod", "MC", "m*******d"), ("maderchod", "MC", "m*******d"), ("madar chod", "MC", "m*******d"),
    ("behenchod", "BC", "b*******d"), ("bhosdike", "BSDK", "b******e"), ("bhosdi ke", "BSDK", "b******e"),
    ("bhosdiwale", "BSDK wale", "b********e"), ("bhosdi wale", "BSDK wale", "b********e"),
    ("chutiya", "chu***a", "chu***a"), ("chutia", "chu**a", "chu**a"), ("chutya", "chu**a", "chu**a"),
    ("chutiye", "chu***e", "chu***e"), ("chutiyo", "chu***o", "chu***o"), ("chutiyapa", "chu*****a", "chu*****a"),
    ("gandu", "g***u", "g***u"), ("gaandu", "g****u", "g****u"), ("fuck", "f**k", "f**k"),
    ("fucking", "f*****g", "f*****g"), ("bastard", "b*****d", "b*****d"), ("asshole", "a*****e", "a*****e"),
    ("motherfucker", "MF", "m**********r"),
    ("मादरचोद", "MC", "मा***द"), ("मादर चोद", "MC", "मा***द"), ("बहनचोद", "BC", "ब***द"), ("बहिनचोद", "BC", "ब***द"),
    ("बेहनचोद", "BC", "बे***द"), ("भैनचोद", "BC", "भै**द"), ("भोसड़ीके", "BSDK", "भो**के"),
    ("भोसड़ी के", "BSDK", "भो**के"), ("भोसड़ीवाले", "BSDK wale", "भो***ले"),
]


@pytest.mark.parametrize("word, form, mask", TABLE)
def test_every_row_of_the_word_table(word, form, mask):
    assert mask_word(word) == mask
    assert mask_line(word).text == form and not mask_line(word).problem
    assert mask_line(form) == mask_line(word), "writing it again changes nothing"
    # Spelled, masked and short, it is the same gaali: 18+ and nothing worse.
    assert lexical_flags(word) == lexical_flags(mask) == lexical_flags(form) == {"profanity"}
    assert spelled_gaali(word) and not spelled_gaali(form) and not spelled_gaali(mask)
    assert without_gaali(f"office {word} boss") == without_gaali(f"office {mask} boss") == "office boss"


@pytest.mark.parametrize("text", [
    "CHU***A hai", "chu＊＊＊a", "chu•••a", "ch*tiya", "chut***", "m***r ch*d", "madar c**d", "behen ch**", "madar****",
    "m*d*rch*d", "m@d@rch0d", "m******d", "F**K!", "(f***ing)", "*f**k*", "f***", "f#ck", "f@ck", "sh!t", "b_tch",
    "ch.tiya", "f--k", "f.u.c.k", "**madar chod**", "मा**द", "मादर***", "fucked", "mf, traffic"])
def test_masked_gaali_is_18plus_profanity(text):
    assert lexical_flags(text) == {"profanity"}


@pytest.mark.parametrize("text, flag", [
    ("l**d", "explicit"), ("ch*t", "explicit"), ("maa ki ch**", "explicit"), ("c**k", "explicit"),
    ("p***y", "explicit"), ("n*des", "explicit"), ("ल*ड", "explicit"), ("MKC", "explicit"), ("tmkc", "explicit"),
    ("behen ke laude", "explicit"), ("behen ke l***e", "explicit"),
    ("r***i", "slur"), ("bh***i", "slur"), ("ch***r", "slur"), ("k***a", "slur"), ("m***e", "slur"), ("n****r", "slur"),
    ("र*डी", "slur"), ("s*x", "suggestive")])
def test_stars_never_launder_a_slur_or_an_explicit_word(text, flag):
    assert flag in lexical_flags(text)
    assert mask_line(text).problem, "and no caption of ours may have it"


def test_devanagari_chutiya_reads_the_same_spelled_and_masked():
    assert lexical_flags("चूतिया") == lexical_flags("चू*या") == {"explicit"}  # owner question 5 is still open


@pytest.mark.parametrize("text", [
    "5***", "5* rating", "4*s", "M*A*S*H", "S.H.I.E.L.D", "*wow*", "**kya baat**", "*kya scene hai*", "98****1234",
    "+91 98765*****", "2*3=6", "a*b", "x*x", "5*x", "E=m*c*c", "5 x 3", "Trailer out - X", "Rs.500/-", "₹99*",
    "T&C* apply", "Pak* 182", "Kohli 82*", "so gir.I ran.I fell", "e-mail", "co-ed", "t-shirt", "www.site.com",
    "ra***h@gmail.com", "#mondayblues", "@handle", "C#", "a.m.", "main...dekh", "ha-ha", "behen ke log",
    "behen ke liye", "cum laude", "MF sahi hai", "SIP in MF", "नमस्ते*", "*हद है*"])
def test_ordinary_text_with_stars_and_signs_is_left_alone(text):
    assert lexical_flags(text) == frozenset()
    assert without_gaali(text) == text


def test_a_collected_picture_with_masked_words_follows_the_rules_of_the_words():
    def source(text, **fields):
        return make_analysis(has_text=True, text=text, **fields)

    found = decide(source("kya chu***a boss hai"), None, protected=[], policy=policy())
    assert (found.status, found.rating) == ("published", "adult")  # as found, 18+ only (owner, 10 Dec)
    assert "minor_unsafe" in screen_source(source("chu***a", minors_likely=True), [], policy()).reasons
    assert "slur_text" in screen_source(source("saala bh***i"), [], policy()).reasons
    assert "explicit_text" in screen_source(source("maa ki ch**"), [], policy()).reasons


# ------------------------------------------------------------------ our own captions
@pytest.mark.parametrize("text, written", [
    ("Bhosdike, phir Monday", "BSDK, phir Monday"), ("CHUTIYA traffic", "CHU***A traffic"),
    ("Chutia sa Monday", "Chu**a sa Monday"), ("M.C. traffic", "MC traffic"), ("m*******d traffic", "MC traffic"),
    ("what the f*ck", "what the f**k"), ("wtf yaar", "WTF yaar"), ("Kamina Monday", "Kamina Monday"),
    ("Main toh chala", "Main toh chala"), ("warna... *wink*", "warna... *wink*")])
def test_a_line_is_written_in_the_allowed_form(text, written):
    assert (mask_line(text).text, mask_line(text).problem) == (written, "")


@pytest.mark.parametrize("text, why", [
    ("bkl ruk ja", "word_never_written"), ("bitch please", "word_never_written"),
    ("gaand phat gayi", "word_never_written"),
    ("fucked up din", "word_never_written"), ("g**di baat", "unreadable_mask"), ("s*x education", "masked_word"),
    ("MC, chutiya traffic", "more_than_one_gaali"), ("lund le lo", "explicit_or_slur")])
def test_a_line_without_an_allowed_form_is_dropped(text, why):
    assert mask_line(text).problem == why
    assert own_caption(Caption(text, rating="adult"), "masked") == (None, why)


def test_the_setting_chooses_short_forms_masks_or_none():
    assert parse_settings({}).publish.gaali_captions == "masked"
    assert parse_settings({"publish_policy": {"gaali_captions": "short"}}).publish.gaali_captions == "short"
    assert parse_settings({"publish_policy": {"gaali_captions": "loud"}}).publish.gaali_captions == "masked"
    short = [mask_line(t, "short") for t in ("madarchod Monday", "chutiya Monday")]
    assert (short[0].text, short[0].problem, short[1].problem) == ("MC Monday", "", "only_short_forms")
    assert mask_line("MC Monday", "off").problem == mask_line("kamina Monday", "off").problem == "gaali_off"
    assert mask_line("Phir se Monday", "off").problem == ""


def test_a_two_part_joke_is_read_whole():
    ours, _ = own_caption(two_part("Monday aate hi", "Chutiya alarm", rating="general"), "masked")
    assert ours is not None and (ours.text, ours.setup) == ("Monday aate hi / Chu***a alarm", "Monday aate hi")
    assert ours.parts == ("Monday aate hi", "Chu***a alarm") and ours.rating == "adult"
    assert own_caption(two_part("MC traffic", "BC phir se"), "masked")[1] == "more_than_one_gaali"
    assert own_caption(two_part("Uski madar", "chod Monday"), "masked")[0] is None


@pytest.mark.parametrize("text", ["Teri behen, MC", "MC, ladki dekho", "BC, saare bihari", "MC, maa ka phone"])
def test_a_gaali_never_targets_a_woman_a_relative_or_a_group(text):
    assert own_caption(Caption(text, rating="adult"), "masked") == (None, "gaali_at_people")


def test_no_gaali_on_a_real_person_or_a_possible_child():
    assert gaali_mode(CARTOON, policy()) == "masked"
    for picture in (make_analysis(real_person=True), make_analysis(public_figure="Someone Famous"),
                    make_analysis(minors_likely=True), make_analysis(kind="baby")):
        assert gaali_mode(picture, policy()) == "off"
    assert gaali_mode(CARTOON, policy(adult_lane=False)) == "off"


@pytest.mark.parametrize("wrote", ["writer", "editor", "ideas"])
def test_every_writer_goes_through_the_masker(ctx, monkeypatch, wrote):
    rude = "Bhosdike, phir Monday"
    lines = [Caption("Kaam kal karenge", fit=8), Caption(rude, style="savage", rating="adult", fit=9)]
    logged: list[str] = []
    ctx.log = logged.append
    picture = CARTOON
    if wrote == "ideas":
        def down(request):
            raise AIUnavailable("no budget")
        monkeypatch.setattr(ctx.ai, "write_captions", down)
        picture = replace(CARTOON, caption_ideas=(rude,))
    else:
        monkeypatch.setattr(ctx.ai, "write_captions", lambda request: list(lines))
    found = get_captions(ctx, picture, [], written=lines if wrote == "editor" else None)
    assert [c.text for c in found.captions if c.rating == "adult"] == ["BSDK, phir Monday"]
    # The same words on a real person's picture: the line goes, and the log says why without its words.
    get_captions(ctx, replace(picture, real_person=True), [], written=lines)
    assert "captions: dropped 1 gaali_off" in logged and not any("hosdike" in line for line in logged)


def test_a_masked_word_is_one_word_and_no_stage_direction():
    assert craft_problem(Caption("Chu***a traffic, phir se late ho gaya")) == "too_long"  # seven words
    assert craft_problem(Caption("Phir se chu***a traffic mein phase")) is None  # six
    assert craft_problem(Caption("Chu***a traffic *wink*")) == "stage_direction"


@pytest.mark.parametrize("path, text", [(LATIN_FONT, "Chu***a traffic"), (DEVANAGARI_FONT, "मा***द सोमवार")])
def test_both_fonts_draw_the_star_and_the_drawn_text_is_the_stored_one(path, text):
    assert has_glyph(str(path), "*")
    layout = layout_caption(text, 480, 200)
    assert layout is not None and layout.text == text and layout.font_path == str(path)


# ------------------------------------------------------------------ the writers' prompts
def test_the_adult_rules_are_sent_only_to_pictures_that_need_them(ctx):
    plain = caption_messages(CaptionRequest(make_analysis()))
    assert plain[0]["content"] == CAPTION_SYSTEM and "gaali" not in json.loads(plain[1]["content"])["want"]
    request = caption_request(ctx, CARTOON, [], source_key="abc")
    system, user = (m["content"] for m in caption_messages(request))
    data = json.loads(user)
    assert GAALI_RULE in system and data["want"]["gaali"] == "masked"
    assert len(data["implied_ways"]) == 3 and all(f"- {way}: " in system for way in data["implied_ways"])
    assert (len(system) - len(CAPTION_SYSTEM)) / 4 < 230  # tokens; Groq has a daily token limit
    person = caption_request(ctx, replace(CARTOON, real_person=True), [], source_key="abc")
    assert (person.implied, person.gaali, person.adult_styles) == ((), "off", ("savage", "dark"))
    assert "gaali" in CAPTION_SYSTEM, "the general writer is told not to spell one out"


def test_the_ways_vary_by_picture_and_are_stable():
    assert implied_ways("a", "masked") == implied_ways("a", "masked")
    assert {way for n in range(60) for way in implied_ways(str(n), "masked")} == set(IMPLIED)
    assert all("minced_oath" not in implied_ways(str(n), "off") for n in range(60))


def test_the_prompt_examples_pass_our_own_rules():
    rules = "\n".join([*IMPLIED.values(), GAALI_RULE])
    for line in ADULT_PROMPT_LINES:
        assert f'"{line}"' in rules and craft_problem(Caption(line)) is None
        assert own_caption(Caption(line), "short")[0] is not None
        assert not lexical_flags(line) & {"explicit", "suggestive"}
    assert not spelled_gaali(rules) and not spelled_gaali(JUDGE_GAALI)


def test_the_judge_reads_the_gaali_rule_only_when_a_line_has_one():
    clean, rude = Caption("Main toh chala"), Caption("BC, phir se", rating="adult")
    assert JUDGE_GAALI not in judge_messages(CARTOON, [clean])[0]["content"]
    assert JUDGE_GAALI in judge_messages(CARTOON, [clean, rude])[0]["content"]


def test_the_gpt_editor_gets_the_same_rules_and_its_lines_are_masked():
    want = {"general": 3, "adult": 2, "gaali": "masked"}
    prompt = captions_prompt([{"want": {"general": 3, "adult": 0}}, {"want": want, "implied_ways": ["beep"]}])
    assert GAALI_RULE in prompt and "- beep: " in prompt and "- cutaway: " not in prompt
    assert GAALI_RULE not in captions_prompt([{"want": {"general": 3, "adult": 0}}])
    line = {"setup": "", "text": "Chutiya traffic", "rating": "adult", "style": "savage"}
    assert [x["text"] for x in editor_captions.lines_for({"want": want}, [line])] == ["Chu***a traffic"]
    assert editor_captions.lines_for({"want": {"general": 3, "adult": 2}}, [line]) == []
    # A gaali the model rated general is still 18+, so a picture that wants no adult line does not get it.
    assert editor_captions.lines_for({"want": {"general": 3, "adult": 0}}, [{**line, "rating": "general"}]) == []


def test_the_reviews_better_caption_is_masked_too():
    answer = {"send": True, "score": 7, "why": "ok", "subject": "cartoon_or_drawn", "minor": False,
              "better_caption": "Madarchod Monday"}

    def better(**fields):
        return review_verdict({**answer, **fields}, model="m", day="d", gaali="masked")["better_caption"]
    assert better() == "MC Monday"
    assert better(subject="real_person") == better(minor=True) == ""
    assert review_verdict(answer, model="m", day="d")["better_caption"] == ""  # general lane


# ------------------------------------------------------------------ names, tags and descriptions
def test_what_is_written_about_a_picture_has_no_gaali_but_its_own_words_stay():
    found = normalize_analysis({
        "kind": "meme", "has_text": True, "text": "Ye kya bak rhe ho madharchod", "category": "funny", "nsfw": "none",
        "minors_likely": False, "real_person": False, "hate_or_slur": False, "violence_or_gore": "none",
        "tags": ["gussa", "madarchod", "bc", "chu***a boss", "angry", "office", "yelling"], "mood": ["angry"],
        "description": "A man shouting madarchod at a phone", "topic": "chutiya boss", "template": "bsdk uncle"},
        ("funny",))
    assert found.text == "Ye kya bak rhe ho madharchod"
    assert found.tags == ("gussa", "boss", "angry", "office", "yelling")
    assert (found.description, found.topic, found.template) == ("A man shouting at a phone", "boss", "uncle")


def test_without_gaali_tidies_what_is_left():
    assert without_gaali("Ye kya, madarchod!") == "Ye kya!"
    assert without_gaali("bc, kya hai") == "kya hai"
    assert without_gaali("#bsdk") == without_gaali("chu***a") == without_gaali("") == ""
    assert without_gaali("मादरचोद रुक") == "रुक"
