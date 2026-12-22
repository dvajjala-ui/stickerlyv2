"""How a sticker reads in a chat, about 140 px wide: framing beside a caption, bars, the cut from white paper, the size
of a picture's own words (kept back when clearly too small) and the chat-size part of the score. Pictures are drawn
here; tesseract is not needed (its word table is stood in for)."""
from __future__ import annotations

import numpy as np
import pytest
from conftest import make_analysis
from PIL import Image, ImageDraw, ImageFont
from samples import FONT, cartoon, meme, photo
from test_create import add_analyzed, add_submitted

from stickerworker.analysis import Crop
from stickerworker.imaging import compose, layout, ocr
from stickerworker.imaging.ocr import TextLine, lines_from_boxes
from stickerworker.imaging.quality import ChatFacts, panel_gutters, score_image, visible_box
from stickerworker.pipeline import create, stickerfit
from stickerworker.settings import StickerFit, parse_settings

FACE = Crop(0.15, 0.2, 0.7, 0.55)


def shown(image: Image.Image) -> float:
    box = visible_box(image)
    assert box is not None
    return (box[2] - box[0]) * (box[3] - box[1]) / 512**2


# ------------------------------------------------------------------ framing beside a caption
@pytest.mark.parametrize("size, least", [((720, 1280), 0.3), ((900, 900), 0.4), ((1280, 720), 0.5)])
@pytest.mark.parametrize("where", ["top", "bottom"])
def test_a_picture_beside_its_caption_uses_the_space(size, least, where):
    # Before 23 Dec 2026 a tall photo kept its whole height there and ended up on 21% of the canvas.
    made = compose.captioned(photo(*size), FACE, "Monday phir aa gaya", where)
    assert made is not None and made.plain is not None and shown(made.plain) >= least


def test_framing_never_cuts_the_subject_or_a_full_picture():
    picture = Image.new("RGB", (720, 1280), (40, 90, 40))
    ImageDraw.Draw(picture).rectangle((108, 256, 611, 959), fill=(250, 0, 0))  # exactly the FACE crop
    red = np.asarray(compose.framed(picture, FACE, 300))
    ys, xs = np.nonzero((red[..., 0] > 200) & (red[..., 1] < 60))
    assert (xs.max() - xs.min() + 1, ys.max() - ys.min() + 1) == (504, 704)
    assert red.shape[0] < 1280
    assert compose.framed(picture, Crop(), 300) is picture


def test_a_small_source_is_not_blown_up_by_framing():
    assert compose.framed(photo(320, 320), Crop(0.4, 0.4, 0.2, 0.2), 300).height >= 300 / compose.FRAME_UPSCALE - 1


# ------------------------------------------------------------------ bars and margins
def test_letterbox_bars_go_however_tall_they_are():
    phone = Image.new("RGB", (720, 1280), "black")
    phone.paste(photo(720, 420), (0, 430))  # bars of a third of the height each: the old limit was a fifth
    assert layout.inside_bars(phone) == (0, 430, 720, 850)
    huge = phone.resize((2880, 5120))
    left, top, right, bottom = layout.inside_bars(huge)
    assert (left, right) == (0, 2880) and abs(top - 1720) <= 12 and abs(bottom - 3400) <= 12


def test_words_in_a_bar_stay_and_keep_a_margin():
    page = Image.new("RGB", (800, 1000), "white")
    page.paste(photo(500, 400), (150, 350))
    draw = ImageDraw.Draw(page)
    draw.text((400, 180), "MOOD", font=ImageFont.truetype(str(FONT), 90), fill="black", anchor="ma")
    inked = np.nonzero((np.asarray(page.convert("L"))[:300] < 128).any(axis=1))[0].min()
    left, top, right, bottom = layout.inside_bars(page)
    assert top < inked - 10, "the first word keeps room above it"
    assert (left, bottom) == (126, 750) and right == 674, "beside a photo that fills half the height, the same"


def test_a_clip_loses_only_the_bars_all_its_frames_share():
    frames = []
    for i in range(4):
        frame = Image.new("RGB", (400, 700), "black")
        frame.paste(photo(400, 260, seed=30 + i), (0, 220))
        frames.append(frame.convert("RGBA"))
    ImageDraw.Draw(frames[2]).rectangle((150, 100, 250, 130), fill="white")  # a word that comes up once in the bar
    trimmed = layout.trim_shared_borders(frames)
    assert {f.size for f in trimmed} == {trimmed[0].size} and 380 <= trimmed[0].height <= 402
    assert (np.asarray(trimmed[2].convert("L"))[:40] > 250).any(), "the word is still there"


# ------------------------------------------------------------------ cut from white paper (recipes.cutout_default)
def on_paper(size: int = 700) -> Image.Image:
    page = Image.new("RGBA", (size, size), "white")
    page.alpha_composite(cartoon(), ((size - 520) // 2, (size - 520) // 2))
    return page


def test_a_drawing_on_white_is_lifted_whole_only_when_asked():
    assert not layout.is_cutout(compose.direct(on_paper(), Crop()).image.crop((60, 60, 450, 450)))
    lifted = layout.lift_from_paper(on_paper())
    assert lifted is not None
    kept = np.asarray(lifted)[..., 3] > 0
    drawn = np.asarray(on_paper().convert("RGB")).min(axis=2) < layout.PAPER
    assert not (drawn & ~kept).any(), "nothing drawn is lost"
    assert shown(compose.direct(on_paper(), Crop(), lift=True).image) > 0.6


def test_a_white_shirt_open_to_the_paper_keeps_its_card():
    shirt = Image.new("RGB", (700, 700), "white")
    draw = ImageDraw.Draw(shirt)
    draw.ellipse((250, 80, 450, 300), fill=(200, 140, 100))
    draw.line([(120, 700), (120, 420), (350, 320), (580, 420), (580, 700)], fill="black", width=6)
    assert layout.lift_from_paper(shirt) is None, "cut off at the edge"
    floating = Image.new("RGB", (900, 900), "white")
    floating.paste(shirt, (100, 100))
    assert layout.lift_from_paper(floating) is None, "open to the paper inside the page"
    assert layout.lift_from_paper(photo()) is None


def test_the_white_outline_has_one_width_whatever_the_source_size():
    widths = []
    for factor in (1, 4):
        art = cartoon().resize((520 * factor, 520 * factor))
        pixels = np.asarray(compose.cutout(art, None).image)
        row = pixels[300]
        solid = np.nonzero(row[:, 3] > 200)[0]
        dark = np.nonzero((row[:, 3] > 200) & (row[:, :3].max(axis=1) < 90))[0]
        widths.append(dark[0] - solid[0])
    assert all(6 <= width <= 10 for width in widths), widths


# ------------------------------------------------------------------ how large the picture's own words are
def table(*lines: tuple[str, int, float]) -> dict[str, list]:
    """tesseract's image_to_data for lines of (text, word height, confidence)."""
    out: dict[str, list] = {k: [] for k in ("text", "conf", "block_num", "par_num", "line_num", "height")}
    for number, (text, height, conf) in enumerate(lines):
        for word in text.split():
            for key, value in zip(out, (word, conf, number, 1, 1, height), strict=True):
                out[key].append(value)
    return out


def test_tesseracts_table_becomes_lines_without_the_noise():
    data = table(("WHEN THE WIFI DROPS", 60, 91.0), ("| ~ ;", 40, 95.0), ("Kx Qv", 200, 21.0), ("", 900, -1))
    assert lines_from_boxes(data, scale=2.0) == [TextLine(4, 30.0)]


@pytest.mark.parametrize("lines, words, letters", [
    ([TextLine(4, 20.0), TextLine(4, 22.0)], 8, 11.0),
    ([TextLine(2, 90.0), TextLine(6, 20.0)], 8, 45.0),  # a large line keeps a picture with small print
    ([TextLine(9, 20.0), TextLine(1, 90.0)], 10, 10.0),  # one stray large word does not
    ([TextLine(3, 20.0)], 8, None),  # most of the words were not read: nothing is concluded
    ([], 8, None), (None, 8, None)])
def test_the_letters_of_a_picture(lines, words, letters):
    assert stickerfit.letters_on_canvas(lines, words, 0.5) == letters


@pytest.mark.parametrize("words, chat_px, held", [
    (8, 4.0, True), (8, 5.5, True), (8, 6.0, False), (8, 10.0, False),  # a setup and punchline need 5.75 px
    (4, 4.5, True), (4, 5.2, False), (3, 2.0, False), (8, None, False)])
def test_only_clearly_unreadable_words_are_held(words, chat_px, held):
    letters = None if chat_px is None else chat_px * 512 / 140
    assert stickerfit.unreadable(words, letters, StickerFit()) is held
    assert not stickerfit.unreadable(words, letters, StickerFit(min_letters=0))
    assert not stickerfit.unreadable(words, letters, StickerFit(enabled=False))


def with_words(store, text: str, seed: int = 401) -> str:
    sid = add_analyzed(store, seed)
    store.update_source(sid, {"analysis": make_analysis(has_text=True, text=text, best_recipe="direct").to_json()})
    return sid


LONG = "studying the night before versus one more episode"


@pytest.mark.parametrize("height, published", [(14.0, 0), (60.0, 1)])
def test_a_picture_with_tiny_words_is_kept_with_its_analysis_and_a_reason(ctx, store, monkeypatch, height, published):
    monkeypatch.setattr(ocr, "read_lines", lambda image: [TextLine(8, height)])
    sid = with_words(store, LONG)
    summary = create.run(ctx, 5)
    row = store.source(sid)
    assert summary.get("published", 0) == published and len(store.rows("stickers")) == published
    if published:
        chat = store.rows("stickers")[0]["quality_signals"]["chat"]
        assert chat["words"] == 8 and chat["letters_px"] > 9
    else:
        assert (row["status"], row["last_error"]) == ("rejected", "not_a_sticker:small_text")
        assert row["analysis"] and summary["not_a_sticker"] == 1


def test_without_tesseract_nothing_is_held_for_its_size(ctx, store, monkeypatch):
    monkeypatch.setattr(ocr, "read_lines", lambda image: None)
    with_words(store, LONG)
    assert create.run(ctx, 5)["published"] == 1
    assert store.rows("stickers")[0]["quality_signals"]["chat"]["letters_px"] is None


def test_a_submitted_sticker_is_never_held_or_measured_for_its_words(ctx, store, monkeypatch):
    monkeypatch.setattr(ocr, "read_lines", lambda image: pytest.fail("its maker chose the size"))
    add_submitted(store, 175, has_text=True, text=LONG)
    assert create.run(ctx, 5)["published"] == 1


def test_the_min_letters_setting():
    assert parse_settings({}).sticker_fit.min_letters == 5
    assert parse_settings({"sticker_fit": {"min_letters": 0}}).sticker_fit.min_letters == 0
    assert parse_settings({"sticker_fit": {"min_letters": "big"}}).sticker_fit.min_letters == 5


# ------------------------------------------------------------------ the chat-size score
def test_the_score_tells_a_readable_meme_from_a_wall_of_tiny_words():
    image = compose.direct(meme(), Crop(), True).image
    bold = score_image(image, facts=ChatFacts(8, 40.0, 1.0))
    small = score_image(image, facts=ChatFacts(8, 25.0, 1.0))
    tiny = score_image(image, facts=ChatFacts(12, 14.0, 1.0))
    assert bold.score >= 80 > small.score > 50 > tiny.score
    assert tiny.reasons[0] == "small_text" and not tiny.capped  # it explains itself, and a judge may overrule it
    assert tiny.signals["chat"]["letters_px"] == 3.8 and tiny.signals["penalties"]["small_text"] == 45.0
    far = score_image(image, facts=ChatFacts(3, 40.0, 0.1))
    assert "distant_subject" in far.reasons and far.score < bold.score + 10


def test_gutters_between_panels_are_seen_and_words_on_white_are_not():
    comic = Image.new("RGB", (800, 1000), "white")
    comic.paste(photo(800, 490, seed=1), (0, 0))
    comic.paste(photo(800, 490, seed=2), (0, 510))
    assert panel_gutters(compose.direct(comic, Crop(), True).image) == 1
    band = Image.new("RGB", (800, 1000), "white")
    band.paste(photo(800, 700), (0, 300))
    draw = ImageDraw.Draw(band)
    for y in (40, 160):
        draw.text((400, y), "ME AFTER ONE WEEKEND", font=ImageFont.truetype(str(FONT), 70), fill="black", anchor="ma")
    for image in (band, meme(), photo()):
        assert panel_gutters(compose.direct(image, Crop(), True).image) == 0
