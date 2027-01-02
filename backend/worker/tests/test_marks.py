"""A creator's mark stays on the sticker (docs/STICKER_RULES.md): a picture with a known mark is used whole, and is not
cut out of the background its mark lies on."""
from __future__ import annotations

import io

import numpy as np
import pytest
from conftest import make_analysis
from PIL import Image
from test_create import add_analyzed

from stickerworker.analysis import Caption, Crop
from stickerworker.imaging import cutout
from stickerworker.pipeline import create, marks
from stickerworker.pipeline.recipes import Plan

MARK = (255, 0, 200)  # stands for a handle in the lower right corner, far outside the subject's box
SUBJECT = Crop(0.1, 0.1, 0.5, 0.5)


def signed() -> Image.Image:
    noise = np.random.default_rng(3).integers(60, 160, (600, 600), dtype=np.uint8)
    image = Image.fromarray(np.stack([noise // 2, noise, noise // 3], axis=2))
    image.paste(MARK, (480, 550, 590, 590))
    return image


def shows_mark(draft: create.Draft) -> bool:
    with Image.open(io.BytesIO(draft.data)) as sticker:
        pixels = np.asarray(sticker.convert("RGBA"), dtype=np.int16)
    near = np.abs(pixels[..., :3] - np.array(MARK)).max(axis=2) < 40
    return bool((near & (pixels[..., 3] > 200)).sum() > 200)


def drafts(ctx, mark: str, recipe: str, monkeypatch) -> list[create.Draft]:
    monkeypatch.setattr(ctx.ai, "write_captions", lambda request: [Caption("Kal se pakka gym", place="top", fit=9)])
    buffer = io.BytesIO()
    signed().save(buffer, "PNG")
    row = {"id": "s1", "mime": "image/png", "prescreen": {"mark": mark} if mark else {}}
    return create.render(ctx, row, make_analysis(crop=SUBJECT), Plan((recipe,)), buffer.getvalue(), [])


@pytest.mark.parametrize("recipe", ["direct", "caption"])
def test_a_marked_picture_is_used_whole(ctx, monkeypatch, recipe):
    assert [shows_mark(d) for d in drafts(ctx, "@asha.draws", recipe, monkeypatch)] == [True]


def test_a_picture_without_a_mark_is_still_cropped_to_its_subject(ctx, monkeypatch):
    assert [shows_mark(d) for d in drafts(ctx, "", "direct", monkeypatch)] == [False]


@pytest.mark.parametrize("mark", ["@asha.draws", ""])
def test_a_marked_picture_is_not_cut_out(ctx, store, monkeypatch, mark):
    asked: list[str] = []

    def cut(image, model):
        asked.append(model)
        raise cutout.CutoutUnavailable("test")

    monkeypatch.setattr(cutout, "available", lambda: True)
    monkeypatch.setattr(cutout, "cut_subject", cut)
    source = add_analyzed(store, 501)
    store.update_source(source, {"analysis": make_analysis(best_recipe="cutout").to_json(),
                                 "prescreen": {"mark": mark} if mark else {}})
    create.run(ctx, 1)
    assert store.source(source)["status"] == "used"
    assert len(asked) == (0 if mark else 1)


def test_the_models_crop_counts_only_without_a_mark():
    assert marks.crop_of({"prescreen": {}}, SUBJECT) == SUBJECT
    assert marks.crop_of({"prescreen": {"mark": "asha-draws.com"}}, SUBJECT) == Crop()
