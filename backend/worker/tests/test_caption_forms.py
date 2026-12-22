"""Owner, 9 Dec 2026 (TODO 9): every captioned sticker had the same layout, the picture with a line under it. Checked
on live the same day: the 10 captioned stickers made since the writer could put a line on top or write a two-part joke
were all one line at the bottom, and a probe of the live writer gave 18 of 18 lines that way. The writer now gives its
general lines three forms, and a third of sources each lean to the best line, a top line or a two-part joke."""
from __future__ import annotations

import hashlib
from collections import Counter

from conftest import make_analysis
from samples import encode, gif, photo

from stickerworker.ai.prompts import CAPTION_SYSTEM, PROMPT_LINES
from stickerworker.analysis import Caption, two_part
from stickerworker.imaging import clip, compose
from stickerworker.imaging.layout import CANVAS, MARGIN
from stickerworker.pipeline import create
from stickerworker.pipeline.captions import MAX_CAPTION_WORDS, choose, form_of, get_captions, layout_pick
from stickerworker.textutil import tokens

REPLY = Caption("Ye chashma utarne wala nahi", place="bottom", fit=9)
SITUATION = Caption("Jab teacher bole surprise test", place="top", fit=8)
JOKE = two_part("Result aane se pehle", "Bas ek din aur", fit=7)


class WriterAI:
    provider = "spy"

    def __init__(self, captions: list[Caption]) -> None:
        self.captions = captions

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        return list(self.captions)

    def judge_captions(self, analysis, captions):
        return [True] * len(captions)


def key_leaning(form: str) -> str:
    return next(key for key in (f"source-{i}" for i in range(100)) if layout_pick(key) == form)


def test_the_writer_gives_its_general_lines_three_forms_and_its_examples_pass_the_craft_gate():
    for words in ("three forms", 'place "bottom"', 'place "top"', "a two-part joke", 'setup: "" except in a two-part',
                  "Score fit for each line on its own"):
        assert words in CAPTION_SYSTEM
    # The old top-text example ("Jab salary aate hi khatam ho jaaye") was 7 words, one over the craft gate's limit.
    for example in PROMPT_LINES:
        assert f'"{example}"' in CAPTION_SYSTEM and len(tokens(example)) <= MAX_CAPTION_WORDS
    assert "khatam ho jaaye" not in CAPTION_SYSTEM and "Salary aate hi" not in CAPTION_SYSTEM


def test_the_form_of_a_line():
    assert [form_of(c) for c in (REPLY, SITUATION, JOKE)] == ["bottom", "top", "two_part"]
    assert form_of(Caption("Bas kar pagle")) == "bottom"  # no place: the layout puts it under or where there is room


def test_a_source_leaning_to_a_form_takes_that_line_when_it_scores_at_most_one_below():
    ranked = [REPLY, SITUATION, JOKE]
    assert choose(ranked) == choose(ranked, "") == (REPLY,)
    assert choose(ranked, "top") == (SITUATION,)
    assert choose(ranked, "two_part") == (REPLY,), "7 is two under the best line's 9: the best line stays"
    assert choose([JOKE, REPLY], "top") == (JOKE,), "no line of the leaning form: the best line stays"
    assert choose([Caption("Bas kar pagle"), SITUATION], "top") == (SITUATION,), "unscored lines count as 5"


def test_the_leaning_works_per_rating():
    adult_reply = Caption("Raat ko baat karte hain", rating="adult", place="bottom", fit=8)
    adult_joke = two_part("Raat ke do baje", "Sirf ek message", rating="adult", fit=8)
    assert choose([REPLY, SITUATION, adult_reply, adult_joke], "two_part") == (REPLY, adult_joke)


def test_a_leaning_line_with_a_worn_ending_does_not_beat_a_fresh_best_line():
    worn_top = Caption("Jab Monday aaye, full on", place="top", fit=9)
    fresh = Caption("Aaj chhutti chahiye bas", place="bottom", fit=9)
    assert choose([fresh, worn_top], "top", worn={"full on"}) == (fresh,)
    assert choose([fresh, worn_top], "top") == (worn_top,)
    worn_reply = Caption("Office ka drama, full on", place="bottom", fit=9)
    assert choose([worn_reply, worn_top], "top", worn={"full on"}) == (worn_top,), "both worn: the leaning holds"


def test_a_third_of_sources_lean_to_each_form_and_a_rerun_leans_the_same_way():
    keys = [f"source-{i}" for i in range(600)]
    counts = Counter(layout_pick(key) for key in keys)
    assert set(counts) == {"", "top", "two_part"} and all(150 <= n <= 250 for n in counts.values()), counts
    assert [layout_pick(key) for key in keys] == [layout_pick(key) for key in keys]
    assert layout_pick("") == ""


def test_a_line_that_copies_the_prompts_own_examples_is_dropped(ctx):
    assert all(f'"{line}"' in CAPTION_SYSTEM for line in PROMPT_LINES), "the list follows the prompt"
    ctx.ai = WriterAI([two_part("Kal se gym pakka", "Ball wapas do", fit=9),  # the setup is the prompt's example
                       Caption("Aaj mujhse baat mat karna", fit=9), two_part("Ball gayi", "Kal kabhi nahi aata", fit=9),
                       Caption("Ye ball meri thi", place="bottom", fit=7)])
    assert [c.text for c in get_captions(ctx, make_analysis(), []).captions] == ["Ye ball meri thi"]


def test_get_captions_leans_by_the_source(ctx):
    ctx.ai = WriterAI([REPLY, SITUATION, JOKE])
    by_form = {form: get_captions(ctx, make_analysis(), [], source_key=key_leaning(form)).captions
               for form in ("", "top", "two_part")}
    assert {form: [c.text for c in found] for form, found in by_form.items()} == {
        "": [REPLY.text], "top": [SITUATION.text], "two_part": [REPLY.text]}
    assert by_form["top"][0].place == "top"
    assert [c.text for c in get_captions(ctx, make_analysis(), []).captions] == [REPLY.text], "no source: best line"


def test_a_sticker_records_its_captions_form(ctx, store, monkeypatch):
    data = encode(photo(seed=76), "JPEG")
    sha = hashlib.sha256(data + b"76").hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                         "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                         "analysis": make_analysis(category="office").to_json()})
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [SITUATION])
    create.run(ctx, 10)
    [sticker] = [s for s in store.rows("stickers") if s["caption"]]
    assert sticker["caption"] == SITUATION.text and sticker["quality_signals"]["caption_form"] == "top"


def test_a_top_line_goes_above_a_moving_sticker_and_a_reply_below_it():
    # Moving stickers drew every one-line caption under the clip, whatever place the writer gave it.
    frames = clip.clip_frames(gif(frames=24, size=400), "image/gif")
    _, drawn, topped = create._clip_variant(frames, SITUATION)
    _, _, replied = create._clip_variant(frames, REPLY)
    (above,), (below,) = topped.caption_boxes, replied.caption_boxes
    assert drawn == SITUATION
    assert above[3] < CANVAS // 2 < below[1], "the situation line on top, the reply at the bottom"
    assert min(above[0], above[1]) >= MARGIN and max(below[2], below[3]) <= CANVAS - MARGIN
    on_top = compose.clip_composed(frames, SITUATION.text, where="top")
    assert on_top is not None and on_top.caption_boxes == (above,)
