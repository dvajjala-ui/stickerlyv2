"""8 Dec catalogue misses: an empty template panel and bare blank templates must not become stickers."""
from __future__ import annotations

from conftest import make_analysis
from PIL import Image, ImageDraw
from samples import cartoon

from stickerworker.imaging.encode import encode_static
from stickerworker.imaging.metrics import emptiness, is_empty_card
from stickerworker.imaging.validate import inspect_sticker
from stickerworker.pipeline.create import is_template
from stickerworker.pipeline.recipes import plan_recipes


def card(fill=(255, 255, 255, 255), strip=None, drawing=False) -> Image.Image:
    """A 512 canvas with a white card like compose.direct's, optionally a coloured strip or a line drawing."""
    canvas = Image.new("RGBA", (512, 512), (0, 0, 0, 0))
    draw = ImageDraw.Draw(canvas)
    draw.rounded_rectangle((16, 140, 496, 372), radius=24, fill=fill)
    if strip:
        draw.rectangle((30, 344, 482, 358), fill=strip)  # ~6% of the card, as in the live sticker
    if drawing:  # a sparse line drawing spread over the whole card, like the shocked-face sticker
        for x in range(40, 480, 36):
            draw.line((x, 150, x + 20, 360), fill=(0, 0, 0, 255), width=3)
        for y in range(160, 360, 30):
            draw.line((30, y, 480, y + 6), fill=(0, 0, 0, 255), width=2)
    return canvas


def test_an_empty_panel_with_a_sliver_of_colour_is_an_empty_card():
    image = card(strip=(70, 90, 160, 255))
    assert is_empty_card(image)
    assert "empty_card" in inspect_sticker(encode_static(image)).problems


def test_a_sparse_line_drawing_on_white_is_not_empty():
    image = card(drawing=True)
    near, flat = emptiness(image)
    assert near >= 0.85 and flat < 0.6
    assert not is_empty_card(image)
    assert "empty_card" not in inspect_sticker(encode_static(image)).problems


def test_a_real_picture_is_not_empty():
    picture = cartoon().convert("RGBA").resize((512, 512))
    assert not is_empty_card(picture)


def test_nothing_visible_stays_blank_not_empty_card():
    problems = inspect_sticker(encode_static(Image.new("RGBA", (512, 512), (0, 0, 0, 0)))).problems
    assert "blank" in problems and "empty_card" not in problems


def test_blank_templates_are_captioned_never_published_bare():
    bare = make_analysis(has_text=False, best_recipe="direct")
    assert plan_recipes(bare, animated_source=False, cutout_available=True, template=True).recipes[0] == "caption"
    assert plan_recipes(bare, animated_source=False, cutout_available=True).recipes[0] == "direct"


def test_templates_that_already_carry_text_keep_their_text():
    worded = make_analysis(has_text=True, text="THANK YOU FOR YOUR OPINION", best_recipe="direct")
    assert plan_recipes(worded, animated_source=False, cutout_available=True, template=True).recipes[0] == "direct"


def test_only_imgflip_sources_are_templates():
    assert is_template({"site": "imgflip"}) and is_template({"site": "Imgflip"})
    assert not is_template({"site": "pinterest"}) and not is_template({})
