"""Two-part jokes (TODO point 9, owner 9 Dec 2026): a short setup at the top and the punchline at the bottom.

Both halves travel as one line, "setup / punchline", so every check that reads a caption reads the whole joke; the
renderer draws the setup at the top and the punchline at the bottom without covering the face, inside WhatsApp's
512x512 canvas and 16 px margin."""
from __future__ import annotations

import hashlib
import json

import numpy as np
import pytest
from conftest import make_analysis, policy
from PIL import Image, ImageDraw
from samples import cartoon, encode, gif, photo

from stickerworker.ai.base import CaptionRequest
from stickerworker.ai.prompts import ANALYZE_SYSTEM, CAPTION_SYSTEM, JUDGE_SYSTEM
from stickerworker.ai.schemas import analysis_schema, caption_schema
from stickerworker.analysis import TWO_PART_JOIN, Caption, Crop, normalize_caption, two_part
from stickerworker.imaging import clip, compose, motion
from stickerworker.imaging.encode import ANIMATED_LIMIT, STATIC_LIMIT, encode_animated, encode_static
from stickerworker.imaging.layout import CANVAS, MARGIN
from stickerworker.imaging.quality import score_image
from stickerworker.imaging.validate import inspect_sticker
from stickerworker.pipeline import create
from stickerworker.pipeline.captions import TWO_PART_MAX_WORDS, craft_problem, get_captions
from stickerworker.policy import decide, screen_caption
from stickerworker.settings import DEFAULT_PROTECTED_PEOPLE

PROTECTED = [name for name, _ in DEFAULT_PROTECTED_PEOPLE]
JOKE = two_part("Salary aate hi", "Kahan gayi pata nahi")
FACE = (255, 0, 255)


class WriterAI:
    provider = "spy"

    def __init__(self, captions: list[Caption]) -> None:
        self.captions = captions
        self.requests: list[CaptionRequest] = []
        self.judged: list[list[str]] = []

    def remaining(self, kind):
        return 10

    def write_captions(self, request):
        self.requests.append(request)
        return list(self.captions)

    def judge_captions(self, analysis, captions):
        self.judged.append([c.text for c in captions])
        return [True] * len(captions)


# ------------------------------------------------------------------ the caption form
def test_a_two_part_caption_is_one_line_with_both_halves():
    assert JOKE.text == "Salary aate hi / Kahan gayi pata nahi" and TWO_PART_JOIN == " / "
    assert JOKE.parts == ("Salary aate hi", "Kahan gayi pata nahi") and JOKE.is_two_part
    single = Caption("Kya scene hai")
    assert single.parts == ("", "Kya scene hai") and not single.is_two_part
    assert two_part("", "Kya scene hai") == single
    assert Caption("Pehle chai / phir kaam").parts == ("", "Pehle chai / phir kaam")  # no setup: one line as written


def test_the_writer_output_is_read_into_two_parts_forgivingly():
    made = normalize_caption({"setup": " Salary aate hi ", "text": "Kahan gayi pata nahi", "place": "top", "fit": 9})
    assert made is not None and made.parts == ("Salary aate hi", "Kahan gayi pata nahi")
    assert made.place == "" and made.fit == 9  # a two-part joke always goes setup on top, punchline at the bottom
    joined = normalize_caption({"text": "Salary aate hi / Kahan gayi pata nahi"})
    assert joined is not None and joined.parts == made.parts  # written as one "top / bottom" line
    assert normalize_caption({"text": "Kaam 24/7 chalta hai"}).parts == ("", "Kaam 24/7 chalta hai")
    assert normalize_caption({"setup": "Kya scene hai", "text": "Kya scene hai!"}).parts == ("", "Kya scene hai!")
    assert normalize_caption({"setup": "Salary aate hi", "text": " "}) is None
    odd = normalize_caption({"setup": "Salary / aate hi", "text": "Kahan / gayi"})
    assert odd is not None and odd.parts == ("Salary aate hi", "Kahan gayi")  # a stray slash is not a third part
    plain = normalize_caption({"setup": "", "text": "Bas kar pagle", "place": "bottom"})
    assert plain is not None and (plain.parts, plain.place) == (("", "Bas kar pagle"), "bottom")


def test_the_writer_is_asked_for_two_parts_only_when_both_fit():
    for words in ("setup:", "two-part joke", "one line is the default", "applies to both halves"):
        assert words in CAPTION_SYSTEM
    item = caption_schema()["properties"]["captions"]["items"]
    assert "setup" in item["required"] and item["properties"]["setup"] == {"type": "string"}
    assert "template:" in ANALYZE_SYSTEM
    assert "template" in analysis_schema(["reactions"])["properties"]["images"]["items"]["required"]
    assert '"setup / punchline" is one two-part joke' in JUDGE_SYSTEM  # the safety judge reads it as one joke


@pytest.mark.parametrize("caption, problem", [
    (two_part("Salary aate hi", "Kahan gayi pata nahi"), None),
    (two_part("Ek do teen char paanch chhe", "saat aath nau das gyarah"), "too_long"),  # 11 words in all
    (two_part("Ek do teen char paanch chhe saat", "Bas"), "too_long"),  # the setup alone is over the line cap
    (two_part("Me when", "Chai thandi ho gayi"), "weak_opener"),
    (two_part("Salary aate hi", "lol"), "filler"),
    (two_part("Jab boss aaye", "Ullu ban gaya"), "describes_picture"),
    (Caption("Ye toh bilkul wahi scene hai jo kal hua tha"), "too_long"),  # one line keeps its own cap
])
def test_the_craft_gate_reads_each_half_and_both_together(caption, problem):
    assert TWO_PART_MAX_WORDS == 10
    assert craft_problem(caption) == problem


# ------------------------------------------------------------------ hard rules see both halves
@pytest.mark.parametrize("punchline, reason", [
    ("lund le lo", "explicit_caption"),
    ("ye sab katua hai", "slur_caption"),
    ("Amitabh Bachchan be like", "protected_person_caption"),
])
def test_a_bad_punchline_rejects_the_whole_joke(punchline, reason):
    verdict = screen_caption(make_analysis(), two_part("Jab dost bole", punchline), PROTECTED, policy())
    assert not verdict.allowed and reason in verdict.reasons
    # and a bad setup the same way
    verdict = screen_caption(make_analysis(), two_part(punchline, "Main toh chala"), PROTECTED, policy())
    assert not verdict.allowed and reason in verdict.reasons


def test_politics_and_child_rules_read_both_halves():
    split = two_part("Rahul", "Gandhi ka bhashan")  # a name split across the halves still counts
    assert "politics_caption_blocked" in screen_caption(make_analysis(), split, [], policy(politics="block")).reasons
    child = make_analysis(kind="baby", category="baby", minors_likely=True)
    rude = two_part("Jab mummy bole", "bc kya bakwas hai")  # adult language only in the punchline
    assert "minor_adult_caption" in screen_caption(child, rude, PROTECTED, policy()).reasons
    decision = decide(child, rude, protected=PROTECTED, policy=policy())
    assert decision.status == "rejected"
    assert decide(make_analysis(), rude, protected=PROTECTED, policy=policy()).rating == "adult"


def test_get_captions_keeps_two_part_lines_and_drops_one_with_a_bad_punchline(ctx):
    ai = WriterAI([two_part("Jab dost bole", "lund le lo", fit=10),
                   two_part("Ek do teen char paanch chhe", "saat aath nau das gyarah", fit=10),
                   JOKE, Caption("Mood off hai", fit=3)])
    ctx.ai = ai
    found = get_captions(ctx, make_analysis(), [])
    assert [c.text for c in found.captions] == ["Salary aate hi / Kahan gayi pata nahi"]
    assert found.captions[0].parts == JOKE.parts
    assert ai.judged == [["Salary aate hi / Kahan gayi pata nahi", "Mood off hai"]]  # the judge reads both halves


def test_the_fake_writer_answers_a_template_with_a_two_part_joke(ctx):
    found = get_captions(ctx, make_analysis(template="distracted boyfriend"), [])
    assert found.captions and found.captions[0].is_two_part
    assert craft_problem(found.captions[0]) is None


# ------------------------------------------------------------------ renderer
def face_picture(face: Crop, size: tuple[int, int] = (600, 600)) -> Image.Image:
    """A noisy photo with a flat magenta 'face' exactly where the analysis crop says the subject is."""
    image = photo(*size, seed=5)
    w, h = image.size
    ImageDraw.Draw(image).rectangle((face.x * w, face.y * h, (face.x + face.w) * w, (face.y + face.h) * h), fill=FACE)
    return image


def face_box(plain: Image.Image) -> tuple[int, int, int, int]:
    pixels = np.asarray(plain.convert("RGBA")).astype(int)
    mask = (pixels[..., 0] > 200) & (pixels[..., 1] < 60) & (pixels[..., 2] > 200) & (pixels[..., 3] > 200)
    ys, xs = np.nonzero(mask)
    assert ys.size, "the face is on the canvas"
    return int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1


def overlap(a: tuple[int, int, int, int], b: tuple[int, int, int, int]) -> int:
    return max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))


def within_margins(box: tuple[int, int, int, int]) -> bool:
    return min(box[0], box[1]) >= MARGIN and max(box[2], box[3]) <= CANVAS - MARGIN


def inked(made, box: tuple[int, int, int, int]) -> bool:
    drawn = np.asarray(made.image)[box[1]:box[3], box[0]:box[2]]
    bare = np.asarray(made.plain)[box[1]:box[3], box[0]:box[2]]
    return int((drawn != bare).any(axis=2).sum()) > 500


def check_static(image: Image.Image) -> None:
    data = encode_static(image)
    result = inspect_sticker(data)
    assert result.ok, result.problems
    assert result.kind == "static" and len(data) <= STATIC_LIMIT


@pytest.mark.parametrize("face, size, position", [
    (Crop(0.3, 0.3, 0.4, 0.4), (600, 600), "top-bottom"),  # face in the middle: meme-style text over the picture
    (Crop(0.25, 0.0, 0.5, 0.3), (600, 600), "stacked-top-bottom"),  # face up top: the picture shrinks between
    (Crop(0.25, 0.7, 0.5, 0.3), (600, 600), "stacked-top-bottom"),  # face at the bottom
    (Crop(0.3, 0.3, 0.4, 0.4), (900, 450), "around"),  # a wide picture keeps its size, one half above, one below
    (Crop(0.1, 0.05, 0.8, 0.4), (450, 800), "stacked-top-bottom"),
])
def test_setup_on_top_punchline_at_the_bottom_never_over_the_face(face, size, position):
    made = compose.captioned_two_part(face_picture(face, size), face, *JOKE.parts)
    assert made is not None and made.position == position
    setup_box, punch_box = made.caption_boxes
    assert setup_box[3] <= punch_box[1], "setup above the punchline"
    assert setup_box[1] < CANVAS // 2 < punch_box[3]
    assert within_margins(setup_box) and within_margins(punch_box)
    assert inked(made, setup_box) and inked(made, punch_box), "both halves are drawn"
    face_on_canvas = face_box(made.plain)
    covered = overlap(setup_box, face_on_canvas) + overlap(punch_box, face_on_canvas)
    area = (face_on_canvas[2] - face_on_canvas[0]) * (face_on_canvas[3] - face_on_canvas[1])
    assert covered <= compose.OVERLAY_MAX_OVERLAP * area
    if position != "top-bottom":
        assert covered == 0, "stacked or around: no part of either half is over the face"
    check_static(made.image)


def test_both_halves_share_one_font_size_and_long_halves_wrap_inside_the_margins():
    made = compose.captioned_two_part(face_picture(Crop(0.3, 0.3, 0.4, 0.4)), Crop(0.3, 0.3, 0.4, 0.4),
                                      "Jab boss bole kal se pakka", "Main bhi bolta hoon kal se pakka")
    assert made is not None and made.setup_layout is not None and made.layout is not None
    assert made.setup_layout.size == made.layout.size
    assert len(made.layout.lines) <= 2 and len(made.setup_layout.lines) <= 2
    assert all(within_margins(box) for box in made.caption_boxes)
    assert compose.captioned_two_part(photo(), Crop(), "Salary", "x" * 60) is None  # a half that cannot fit


def test_a_cutout_gets_the_setup_above_and_the_punchline_below():
    made = compose.cutout_two_part(cartoon(), "Plan tha gym jaana", "Bistar ne mana kiya")
    assert made is not None and made.position == "stacked-top-bottom"
    setup_box, punch_box = made.caption_boxes
    alpha = np.asarray(made.plain)[..., 3]
    rows = np.nonzero(alpha.max(axis=1) > 0)[0]
    assert setup_box[3] <= rows.min() and punch_box[1] >= rows.max(), "neither half covers the subject"
    assert within_margins(setup_box) and within_margins(punch_box)
    assert inked(made, setup_box) and inked(made, punch_box)
    check_static(made.image)


def test_a_clip_gets_the_setup_above_and_the_punchline_below():
    frames = clip.clip_frames(gif(frames=24, size=400), "image/gif")
    made = compose.clip_composed(frames, "Kahan gayi pata nahi", "Salary aate hi")
    assert made is not None and len(made.caption_boxes) == 2
    setup_box, punch_box = made.caption_boxes
    assert setup_box[3] <= punch_box[1] and within_margins(setup_box) and within_margins(punch_box)
    data = encode_animated(made.frames, [1000 // clip.FPS] * len(made.frames))
    result = inspect_sticker(data)
    assert result.ok, result.problems
    assert result.kind == "animated" and len(data) <= ANIMATED_LIMIT


def test_the_typewriter_types_the_setup_then_holds_then_the_punchline():
    made = compose.captioned_two_part(face_picture(Crop(0.3, 0.3, 0.4, 0.4)), Crop(0.3, 0.3, 0.4, 0.4), *JOKE.parts)
    assert made is not None and made.setup_layout is not None and made.setup_top is not None
    frames, durations = motion.typewriter(made.image, made.plain, made.layout, made.caption_top,
                                          setup=(made.setup_layout, made.setup_top))
    assert frames[0].tobytes() == made.image.tobytes()  # first frame is the complete sticker
    beat = durations.index(motion.SETUP_BEAT_MS)
    setup_box, punch_box = made.caption_boxes
    held = np.asarray(frames[beat])
    plain = np.asarray(made.plain)
    assert (held[setup_box[1]:setup_box[3]] == np.asarray(made.image)[setup_box[1]:setup_box[3]]).all()
    assert (held[punch_box[1]:punch_box[3]] == plain[punch_box[1]:punch_box[3]]).all(), "punchline not yet typed"
    data = encode_animated(frames, durations)
    result = inspect_sticker(data)
    assert result.ok, result.problems
    assert result.duration_ms <= 10_000 and len(data) <= ANIMATED_LIMIT


def test_the_quality_gate_checks_every_caption_box():
    made = compose.captioned_two_part(face_picture(Crop(0.3, 0.3, 0.4, 0.4)), Crop(0.3, 0.3, 0.4, 0.4), *JOKE.parts)
    assert made is not None
    report = score_image(made.image, caption_boxes=made.caption_boxes)
    assert not {"caption_clipped", "caption_low_contrast"} & set(report.reasons)
    assert report.signals["caption_boxes"] == [list(box) for box in made.caption_boxes]
    setup_box, punch_box = made.caption_boxes
    pushed = (punch_box[0], punch_box[1] + 60, punch_box[2], punch_box[3] + 60)  # the second box off the canvas
    assert "caption_clipped" in score_image(made.image, caption_boxes=(setup_box, pushed)).reasons


# ------------------------------------------------------------------ create: stored as one line, halves recorded
def add_source(store, seed: int, analysis) -> str:
    data = encode(photo(seed=seed), "JPEG")
    sha = hashlib.sha256(data + str(seed).encode()).hexdigest()
    path = f"upload/{sha[:2]}/{sha}.jpg"
    store.upload("sources", path, data, "image/jpeg")
    row = store.insert_source({"sha256": sha, "storage_path": path, "mime": "image/jpeg", "bytes": len(data),
                               "site": "upload", "status": "analyzed", "prescreen_score": 6.0,
                               "analysis": analysis.to_json()})
    return row["id"]


def test_a_two_part_joke_publishes_as_one_line_with_its_halves_and_boxes_recorded(ctx, store, monkeypatch):
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [two_part(*JOKE.parts, fit=9)])
    drawn = []
    real = create.compose.captioned_two_part

    def spy(image, crop, setup, punchline):
        drawn.append((setup, punchline))
        return real(image, crop, setup, punchline)

    monkeypatch.setattr(create.compose, "captioned_two_part", spy)
    checked = []
    real_check = create.QualityGate.check

    def check(self, data, **kwargs):
        checked.append(kwargs["caption"])
        return real_check(self, data, **kwargs)

    monkeypatch.setattr(create.QualityGate, "check", check)
    add_source(store, 71, make_analysis(category="office", crop=Crop(0.3, 0.3, 0.4, 0.4)))
    assert create.run(ctx, 10)["published"] == 1
    assert drawn == [JOKE.parts]
    assert checked == ["Salary aate hi Kahan gayi pata nahi"]  # the quality judge gets the words as drawn
    (sticker,) = store.rows("stickers")
    assert sticker["caption"] == "Salary aate hi / Kahan gayi pata nahi"
    assert "salary aate hi / kahan gayi pata nahi" in sticker["search_text"].lower()
    signals = sticker["quality_signals"]
    assert signals["caption_parts"] == ["Salary aate hi", "Kahan gayi pata nahi"]
    assert len(signals["caption_boxes"]) == 2 and signals["caption_box"] == signals["caption_boxes"][0]
    assert json.loads(json.dumps(signals)) == signals


def test_a_one_line_caption_records_no_parts(ctx, store, monkeypatch):
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [Caption("Aaj mujhse baat mat karna", fit=9)])
    add_source(store, 72, make_analysis(category="office"))
    assert create.run(ctx, 10)["published"] == 1
    (sticker,) = store.rows("stickers")
    assert sticker["caption"] == "Aaj mujhse baat mat karna"
    assert "caption_parts" not in sticker["quality_signals"] and "caption_boxes" not in sticker["quality_signals"]
