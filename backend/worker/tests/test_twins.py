"""Crops and other sizes of a picture we have, marked copies, printed checkerboards, site stamps and wasted readings."""
from __future__ import annotations

import hashlib
import io
import json

import numpy as np
import pytest
from conftest import make_analysis
from PIL import Image, ImageDraw, ImageFont
from samples import FONT, cartoon, encode, gif, photo

from stickerworker import cli
from stickerworker.imaging import stamps
from stickerworker.imaging.checkerboard import find, without_checkerboard
from stickerworker.imaging.metrics import hamming, phash_hex
from stickerworker.imaging.ocr import TextLine
from stickerworker.imaging.samepicture import compare, window_hashes
from stickerworker.pipeline import analyze, create, marks, prescreen, twins
from stickerworker.pipeline.fingerprints import NEAR_DUPLICATE, TakedownIndex
from stickerworker.pipeline.gate import QualityGate
from stickerworker.policy import site_mark
from stickerworker.settings import parse_settings


@pytest.fixture(autouse=True)
def no_words(monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: "")
    monkeypatch.setattr(prescreen.ocr, "read_lines", lambda image: [])


def cropped(image: Image.Image, left=0.12, top=0.05, right=0.93, bottom=0.9, scale=0.8) -> Image.Image:
    w, h = image.size
    part = image.crop((int(left * w), int(top * h), int(right * w), int(bottom * h)))
    return part.resize((int(part.width * scale), int(part.height * scale)), Image.Resampling.LANCZOS)


def written(image: Image.Image, text: str, y: float) -> Image.Image:
    out = image.copy()
    font = ImageFont.truetype(str(FONT), out.width // 9)
    ImageDraw.Draw(out).text((out.width // 2, int(out.height * y)), text, font=font, fill="white", stroke_width=4,
                             stroke_fill="black", anchor="ma")
    return out


def add(store, image: Image.Image | bytes, *, collector="harvest", mime="image/jpeg", **fields) -> str:
    data = image if isinstance(image, bytes) else encode(image, "JPEG", quality=88)
    sha = hashlib.sha256(data + str(fields).encode() + collector.encode()).hexdigest()
    path = f"upload/{sha}.jpg"
    store.upload("sources", path, data, mime)
    return store.insert_source({"sha256": sha, "storage_path": path, "mime": mime, "bytes": len(data),
                                "site": "pinterest", "collector": collector, "status": "new", **fields})["id"]


# --------------------------------------------------------------------- the same picture
@pytest.mark.parametrize("seed", [3, 11, 27])
def test_a_crop_in_another_size_is_the_same_picture(seed):
    whole = photo(640, 560, seed=seed)
    part = cropped(whole)
    assert hamming(phash_hex(whole), phash_hex(part)) > NEAR_DUPLICATE  # what prescreen missed until now
    assert min(hamming(phash_hex(part), known) for known in window_hashes(whole)) <= twins.CLOSE
    match = compare(whole, part)
    assert match.same(0.8) and match.shared > 0.9 and match.common < 0.85
    assert compare(part, whole).same(0.8)


def test_other_pictures_are_not_the_same():
    pictures = [photo(600, 500, seed=seed) for seed in range(40, 47)] + [cartoon().convert("RGB")]
    for index, one in enumerate(pictures):
        for other in pictures[index + 1:]:
            assert compare(one, other).alike < 0.6


def test_another_face_on_the_same_background_is_not_the_same():
    one = photo(600, 500, seed=9)
    other = one.copy()
    other.paste(photo(600, 500, seed=10).crop((150, 80, 450, 420)), (150, 80))
    assert not compare(one, other).same(0.8)


def test_plain_pictures_are_never_called_the_same():
    paper = Image.new("RGB", (500, 500), "white")
    ImageDraw.Draw(paper).line((100, 250, 400, 250), fill="black", width=3)
    assert not compare(paper, paper.copy()).same(0.8)


# --------------------------------------------------------------------- prescreen
def test_a_crop_of_a_picture_we_have_is_not_read_again(ctx, store):
    whole = photo(640, 560, seed=11)
    first, crop = add(store, whole), add(store, cropped(whole))
    other = add(store, photo(640, 560, seed=12))
    prescreen.run(ctx, 10)
    assert store.source(first)["status"] == store.source(other)["status"] == "screened"
    assert len(store.source(first)["prescreen"]["windows"]) == 28 * 16
    row = store.source(crop)
    assert row["status"] == "rejected" and row["last_error"].startswith(f"duplicate_of:source:{first}:")
    larger = add(store, cropped(whole, 0, 0, 1, 1, 1.4))
    prescreen.run(ctx, 10)
    assert store.source(larger)["status"] == "rejected"


def test_a_larger_version_of_a_source_from_before_window_hashes_is_found(ctx, store):
    whole = photo(640, 560, seed=11)
    old = add(store, cropped(whole, 0.04, 0.04, 0.94, 0.94, 1.0))
    prescreen.run(ctx, 10)
    store.update_source(old, {"prescreen": {"raw_score": 5.0}, "status": "used"})
    new = add(store, whole)
    prescreen.run(ctx, 10)
    assert store.source(new)["last_error"].startswith(f"duplicate_of:source:{old}:")


@pytest.mark.parametrize("off", [{"same_picture": 0}, {"duplicates": False}, {"scan": False}])
def test_crops_pass_when_the_check_is_off(ctx, store, off):
    ctx.settings = parse_settings({"screening": off})
    whole = photo(640, 560, seed=11)
    add(store, whole)
    crop = add(store, cropped(whole))
    prescreen.run(ctx, 10)
    assert store.source(crop)["status"] == "screened"


def test_a_users_own_upload_is_not_held_against_a_crop_or_a_mark(ctx, store, monkeypatch):
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: "@my_name")
    whole = photo(640, 560, seed=11)
    add(store, whole)
    mine = add(store, cropped(whole), collector="creator")
    prescreen.run(ctx, 10)
    row = store.source(mine)
    assert row["status"] == "screened" and "mark" not in row["prescreen"]


def test_a_new_joke_on_a_cropped_template_is_kept(ctx, store, monkeypatch):
    texts = iter(["monday morning again bhai", "exam results aa gaye yaar"])
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image, t={}: t.setdefault(image.size, None) or
                        t.__setitem__(image.size, next(texts, "")) or t[image.size])
    whole = photo(640, 560, seed=11)
    first = add(store, whole)
    prescreen.run(ctx, 10)
    joke = add(store, cropped(whole))
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: "exam results aa gaye yaar")
    prescreen.run(ctx, 10)
    row = store.source(joke)
    assert row["status"] == "screened" and row["prescreen"]["template_of"] == f"source:{first}"


def test_a_crop_of_a_picture_that_was_taken_down_is_refused_even_with_other_words(ctx, store, monkeypatch):
    whole = photo(640, 560, seed=11)
    gone = add(store, whole)
    prescreen.run(ctx, 10)
    store.update_source(gone, {"status": "taken_down", "ocr_text": "quite other words here"})
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: "a completely new joke")
    crop = add(store, cropped(whole))
    prescreen.run(ctx, 10)
    assert store.source(crop)["status"] == "rejected"


@pytest.mark.parametrize(("reason", "again"), [("not_a_sticker:model_skip", "rejected"),
                                               ("policy:explicit_image,minor_unsafe", "rejected"),
                                               ("policy:animal_content_off", "screened"), ("too_small", "screened")])
def test_a_picture_refused_after_reading_is_not_read_twice(ctx, store, reason, again):
    whole = photo(640, 560, seed=11)
    before = add(store, whole)
    prescreen.run(ctx, 10)
    store.update_source(before, {"status": "rejected", "last_error": reason})
    copy = add(store, whole.resize((600, 525)))
    prescreen.run(ctx, 10)
    row = store.source(copy)
    assert row["status"] == again
    if again == "rejected":
        assert row["last_error"].startswith(f"refused_before:source:{before}:")


def test_a_picture_that_was_no_sticker_is_read_again_once_that_rule_is_off(ctx, store):
    whole = photo(640, 560, seed=11)
    before = add(store, whole)
    prescreen.run(ctx, 10)
    store.update_source(before, {"status": "rejected", "last_error": "not_a_sticker:model_skip"})
    ctx.settings = parse_settings({"sticker_fit": {"enabled": False}})
    copy = add(store, whole.resize((600, 525)))
    prescreen.run(ctx, 10)
    assert store.source(copy)["status"] == "screened"


def test_a_candidate_that_cannot_be_read_decides_nothing(ctx, store):
    whole = photo(640, 560, seed=11)
    first = add(store, whole)
    prescreen.run(ctx, 10)
    store.update_source(first, {"storage_path": "gone.jpg"})
    crop = add(store, cropped(whole))
    prescreen.run(ctx, 10)
    assert store.source(crop)["status"] == "screened"


# --------------------------------------------------------------------- marks
def test_what_counts_as_a_mark():
    assert site_mark("haha gif-finder.com") == "gif-finder.com"
    assert site_mark("@NAME STICKERS") == "@NAME"
    assert site_mark("bro is typing... ok") == "" and site_mark("") == ""


def _marked(monkeypatch, marked_width: int, mark="@theangryop"):
    """Tesseract sees the mark on every picture (or strip) of this width."""
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: mark if image.width == marked_width else "")


def test_a_marked_picture_waits_behind_clean_ones_and_keeps_its_mark(ctx, store, monkeypatch):
    _marked(monkeypatch, 640)
    marked, clean = add(store, photo(640, 560, seed=5)), add(store, photo(641, 560, seed=5))
    ctx.settings = parse_settings({"screening": {"duplicates": False}})
    prescreen.run(ctx, 10)
    a, b = store.source(marked), store.source(clean)
    assert a["prescreen"]["mark"] == "@theangryop" and "mark" not in b["prescreen"]
    assert a["prescreen_score"] == pytest.approx(b["prescreen_score"] - 1.5, abs=0.1)
    assert create.raw_prescreen(a) == pytest.approx(create.raw_prescreen(b), abs=0.1)  # quality is not touched


def test_a_clean_copy_takes_the_place_of_a_marked_one_that_waits(ctx, store, monkeypatch):
    _marked(monkeypatch, 640)
    whole = photo(640, 560, seed=5)
    marked = add(store, whole)
    prescreen.run(ctx, 10)
    clean = add(store, whole.resize((720, 630)))
    prescreen.run(ctx, 10)
    old, new = store.source(marked), store.source(clean)
    assert old["status"] == "rejected" and old["last_error"] == f"unmarked_copy:source:{clean}"
    assert new["status"] == "screened" and new["prescreen"]["instead_of"] == f"source:{marked}"
    assert old["locked_until"] is None


@pytest.mark.parametrize("why", ["used", "taken_down", "leased", "smaller", "crop", "also_marked", "no_ocr"])
def test_a_marked_copy_keeps_its_place_when(ctx, store, monkeypatch, why):
    _marked(monkeypatch, 640)
    whole = photo(640, 560, seed=5)
    marked = add(store, whole)
    prescreen.run(ctx, 10)
    image = whole.resize((720, 630))
    if why in ("used", "taken_down"):
        store.update_source(marked, {"status": why})
    elif why == "leased":
        store.update_source(marked, {"locked_until": "2999-01-01T00:00:00+00:00"})
    elif why == "smaller":
        image = whole.resize((400, 350))
    elif why == "crop":
        image = cropped(whole, scale=1.6)
    elif why == "also_marked":
        _marked(monkeypatch, 720)
    else:
        monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: None)
    before = store.source(marked)
    copy = add(store, image)
    prescreen.run(ctx, 10)
    assert store.source(copy)["status"] == "rejected"
    after = store.source(marked)
    assert (after["status"], after["last_error"]) == (before["status"], before["last_error"])


def test_a_marked_sticker_ranks_lower_and_keeps_its_credit(ctx, store):
    rows = {}
    for mark in ("", "gif-finder.com"):
        source = add(store, photo(640, 560, seed=5 if mark else 6), status="analyzed", page_url="https://p.example/1",
                     prescreen={"raw_score": 8.0, **({"mark": mark} if mark else {})})
        row = store.source(source)
        analysis = make_analysis(best_recipe="direct", has_text=True, text="kya baat hai")
        draft = create.Draft("direct", "static", create.encode_static(
            create.compose.direct(photo(640, 560, seed=5 if mark else 6), analysis.crop).image), text="kya baat hai",
            ai_generated=False)
        assert create.publish_draft(ctx, row, analysis, draft, [], QualityGate(ctx, [])) == "published"
        rows[mark] = next(s for s in store.rows("stickers") if s["source_id"] == source)
    assert rows["gif-finder.com"]["rank"] == rows[""]["rank"] - marks.RANK_LOSS
    assert rows["gif-finder.com"]["quality_signals"]["mark"] == "gif-finder.com"
    assert rows["gif-finder.com"]["credit"]["url"] == "https://p.example/1"


# --------------------------------------------------------------------- a site's stamp in a plain bar
def test_only_a_hosting_sites_address_is_a_stamp():
    assert stamps.only_a_site("gif-finder.com") and stamps.only_a_site("Made with www.imgflip.com")
    for text in ("@NAME STICKERS", "gif-finder.com @name", "gif-finder.com by Asha", "asha-draws.com", "", None,
                 "my-gifs.com", "Hello gifs.com"):
        assert not stamps.only_a_site(text), text


def _barred(text: str, y=0.35, size=30) -> Image.Image:
    image = Image.new("RGB", (500, 460), "white")
    image.paste(photo(500, 400, seed=5), (0, 0))
    font = ImageFont.truetype(str(FONT), size)
    ImageDraw.Draw(image).text((250, 400 + 60 * y), text, font=font, fill="black", anchor="mm")
    return image


def test_a_stamp_is_cut_only_with_the_plain_bar_it_lies_in():
    read = {"site": lambda image: "gif-finder.com", "name": lambda image: "@NAME STICKERS", "none": lambda image: None}
    top, bottom = stamps.stamped_bars([_barred("gif-finder.com", 0.5)], read["site"])
    assert top == 0 and 40 <= bottom <= 61
    assert stamps.stamped_bars([_barred("@NAME", 0.5)], read["name"]) == (0, 0)
    assert stamps.stamped_bars([_barred("gif-finder.com", 0.5)], read["none"]) == (0, 0)
    touching = _barred("gif-finder.com", 0.0, 60)  # half on the picture
    cut = stamps.stamped_bars([touching], read["site"])[1]
    assert cut < 45 or cut == 0
    on_picture = written(photo(500, 400, seed=5), "gif-finder.com", 0.85)
    assert stamps.stamped_bars([on_picture], read["site"]) == (0, 0)
    moving = [_barred("gif-finder.com", 0.5), _barred("other words here", 0.5)]
    assert stamps.stamped_bars(moving, read["site"]) == (0, 0)


def test_the_crop_moves_along_when_a_stamp_is_cut(ctx, monkeypatch):
    monkeypatch.setattr(create.ocr, "read_text", lambda image: "gif-finder.com")
    crop = create.Crop.parse({"x": 0.1, "y": 0.2, "w": 0.6, "h": 0.5})
    image, analysis, lifted = create.cleaned(ctx, _barred("gif-finder.com", 0.5), make_analysis(crop=crop))
    assert image.height <= 420 and not lifted
    assert analysis.crop.y * image.height == pytest.approx(0.2 * 460, abs=1)
    assert analysis.crop.h * image.height == pytest.approx(0.5 * 460, abs=1)


# --------------------------------------------------------------------- printed checkerboards
def board(w: int, h: int, cell: int, light=255, dark=204, shift=0) -> Image.Image:
    y, x = np.mgrid[:h, :w]
    squares = ((x + shift) // cell + (y + shift) // cell) % 2
    return Image.fromarray(np.where(squares, light, dark).astype(np.uint8)).convert("RGB")


def on_board(cell=16, light=255, dark=204, scale=1.0, quality=85) -> tuple[Image.Image, np.ndarray]:
    image, drawing = board(600, 640, cell, light, dark, 5).convert("RGBA"), cartoon(520)
    image.alpha_composite(drawing, (40, 60))
    shape = Image.new("L", image.size)
    shape.paste(drawing.getchannel("A"), (40, 60))
    size = round(600 * scale), round(640 * scale)
    data = encode(image.resize(size, Image.Resampling.BILINEAR), "JPEG", quality=quality)
    return Image.open(io.BytesIO(data)).convert("RGBA"), np.asarray(shape.resize(size)) > 128


@pytest.mark.parametrize(("cell", "light", "dark", "scale", "quality"), [
    (16, 255, 204, 1.0, 90), (10, 255, 239, 1.0, 75), (25, 254, 243, 0.77, 75), (20, 153, 102, 1.31, 60)])
def test_a_printed_checkerboard_becomes_transparent(cell, light, dark, scale, quality):
    image, subject = on_board(cell, light, dark, scale, quality)
    clean, printed = without_checkerboard(image)
    assert printed and clean is not None
    kept = np.asarray(clean.getchannel("A")) > 0
    assert (kept & subject).sum() / (kept | subject).sum() > 0.95


def test_checks_that_are_part_of_a_picture_are_left_alone():
    chess, floor = board(600, 600, 75, 255, 0), board(800, 800, 25, 255, 205)
    shirt = np.asarray(board(600, 600, 20, 250, 205), np.float32) * np.linspace(0.75, 1, 600)[None, :, None]
    gingham = np.asarray(board(600, 600, 20)).copy()
    gingham[..., 1:][gingham[..., 1:] == 204] = 120
    stripes = np.full((600, 600, 3), 255, np.uint8)
    stripes[(np.arange(600) // 10) % 2 == 0] = 205
    small = photo(600, 500, seed=4)
    small.paste(board(200, 200, 12), (200, 150))  # a checked cushion in a room
    leaning = floor.transform((600, 600), Image.Transform.PERSPECTIVE, (1, .25, 0, 0, 1.1, 0, 0, .0006))
    for picture in (chess, leaning, Image.fromarray(shirt.astype(np.uint8)), Image.fromarray(gingham),
                    Image.fromarray(stripes), small, photo(seed=2), cartoon(), Image.new("RGB", (500, 500), "white")):
        assert find(picture) is None


def test_a_checkerboard_is_lifted_for_the_reader_and_the_sticker(ctx, store):
    image, _ = on_board()
    source = add(store, encode(image, "PNG"), mime="image/png")
    prescreen.run(ctx, 10)
    row = store.source(source)
    assert row["status"] == "screened" and row["prescreen"]["checkerboard"] is True
    seen = Image.open(io.BytesIO(analyze.prepare(ctx, row)[0].jpeg)).convert("L")
    assert min(seen.crop((0, 0, 200, 60)).tobytes()) > 245  # plain white, no squares
    analysis = make_analysis(best_recipe="direct", has_text=True, text="wah")
    (draft,) = create.render(ctx, row, analysis, create.plan_for(ctx, row, analysis), encode(image, "PNG"), [])
    corner = Image.open(io.BytesIO(draft.data)).convert("RGBA").getchannel("A").crop((20, 20, 90, 60))
    assert corner.getextrema() == (0, 0)


def test_a_checkerboard_without_a_subject_or_in_a_clip_ends_in_prescreen(ctx, store):
    bare = add(store, encode(board(500, 500, 16), "PNG"), mime="image/png")
    frames = []
    for index in range(6):
        frame = on_board()[0].convert("RGB")
        ImageDraw.Draw(frame).ellipse((200 + 20 * index, 300, 300 + 20 * index, 400), fill="red")
        frames.append(frame)
    buffer = io.BytesIO()
    frames[0].save(buffer, "WEBP", save_all=True, append_images=frames[1:], duration=100, quality=90)
    moving = add(store, buffer.getvalue(), mime="image/webp")
    prescreen.run(ctx, 10)
    assert store.source(bare)["last_error"] == store.source(moving)["last_error"] == "fake_transparency"
    ctx.settings = parse_settings({"screening": {"checkerboard": False}})
    store.update_source(bare, {"status": "new"})
    prescreen.run(ctx, 10)
    assert store.source(bare)["status"] == "screened"


def test_create_keeps_back_a_checkerboard_it_cannot_lift(ctx, store):
    source = add(store, encode(board(500, 500, 16), "PNG"), mime="image/png", status="analyzed", attempts=1,
                 analysis=make_analysis(best_recipe="direct", has_text=True, text="wah").to_json())
    fields, _ = create.process(ctx, store.source(source), [], 5)
    assert fields["status"] == "rejected" and fields["last_error"] == "fake_transparency"


# --------------------------------------------------------------------- readings that would be wasted
def test_a_page_of_words_is_refused_before_it_is_read(ctx, store, monkeypatch):
    page = " ".join(f"word{i}" for i in range(40))
    monkeypatch.setattr(prescreen.ocr, "read_text", lambda image: page)
    monkeypatch.setattr(prescreen.ocr, "read_lines", lambda image: [TextLine(8, 12.0)] * 5)
    post = add(store, photo(seed=14))
    prescreen.run(ctx, 10)
    assert store.source(post)["last_error"] == "not_a_sticker:too_much_text"
    monkeypatch.setattr(prescreen.ocr, "read_lines", lambda image: [TextLine(3, 12.0)])  # the rest was texture
    noisy = add(store, photo(seed=15))
    ctx.settings = parse_settings({})
    prescreen.run(ctx, 10)
    assert store.source(noisy)["status"] == "screened"


class Reader:
    provider = "stub"

    def __init__(self):
        self.batches = []

    def remaining(self, kind):
        return 100

    def images_per_request(self):
        return 2

    def analyze(self, items, categories, protected):
        self.batches.append([item.ref for item in items])
        return [make_analysis() for _ in items]


def _still_clip() -> bytes:
    frame = photo(360, 360, seed=9)
    buffer = io.BytesIO()
    frame.save(buffer, "WEBP", save_all=True, append_images=[frame.point(lambda v: min(255, v + 3))] * 5, duration=100,
               lossless=True)
    return buffer.getvalue()


def test_free_refusals_come_before_the_reading_and_leave_no_half_empty_request(ctx, store, monkeypatch):
    def screened(image, score, **fields):
        return add(store, image, status="screened", prescreen_score=score, **fields)

    gone = screened(photo(seed=31), 9.0, source_url="https://x.example/gone")
    still = screened(_still_clip(), 8.0, mime="image/webp", frames=6)
    player = screened(gif(), 7.0, mime="image/gif", frames=16)
    a, b, c = (screened(photo(seed=seed), 5.0 - seed / 100) for seed in (33, 34, 35))
    ctx._takedowns = TakedownIndex([{"source_url": "https://x.example/gone"}])
    real = analyze.clip.clip_frames

    def frames(data, mime):
        if data == gif():
            raise analyze.clip.PlayerControls("player_controls")
        return real(data, mime)

    monkeypatch.setattr(analyze.clip, "clip_frames", frames)
    ctx.ai = Reader()
    summary = analyze.run(ctx, 10)
    assert ctx.ai.batches == [[a, b], [c]]  # not [], [player, a], [b, c]: three requests
    assert summary["analyzed"] == 3 and summary["taken_down"] == 1 and summary["player_controls"] == 1
    assert store.source(gone)["status"] == "taken_down"
    assert store.source(still)["last_error"] == "prepare:clip_no_visible_motion"
    assert store.source(player)["last_error"] == "player_controls"


# --------------------------------------------------------------------- finished stickers and the report
def _publish(ctx, store, image, seed_fields, text, rating="general", gate=None):
    source = add(store, image, status="analyzed", **seed_fields)
    analysis = make_analysis(best_recipe="direct", has_text=bool(text), text=text)
    if rating == "adult":
        analysis = make_analysis(best_recipe="direct", has_text=True, text=text, category="adult")
    data = create.encode_static(create.compose.direct(image, analysis.crop).image)
    draft = create.Draft("direct", "static", data, text=text, ai_generated=False)
    return create.publish_draft(ctx, store.source(source), analysis, draft, [], gate or QualityGate(ctx))


def test_a_finished_sticker_that_is_already_live_is_not_published_again(ctx, store):
    image = photo(640, 560, seed=5)
    again = image.resize((620, 543))
    assert _publish(ctx, store, image, {}, "kya baat hai") == "published"
    assert _publish(ctx, store, again, {}, "kya baat hai") == "rejected:near_duplicate"
    assert _publish(ctx, store, again, {"topic_hint": "x"}, "ghar kab aaoge bhai") == "published"  # another joke
    ctx.settings = parse_settings({"quality_gate": {"refuse_duplicates": False}})
    assert _publish(ctx, store, image.resize((610, 534)), {}, "kya baat hai") == "published"


def test_the_twins_command_lists_groups_and_writes_nothing(ctx, store, capsys, tmp_path):
    ctx.settings = parse_settings({"quality_gate": {"refuse_duplicates": False}})
    whole = photo(640, 560, seed=5)
    for image, text in ((whole, "one"), (cropped(whole), "two"), (photo(640, 560, seed=6), "three")):
        assert _publish(ctx, store, image, {}, text) == "published"
    before = store.rows("stickers"), store.rows("source_images")
    assert cli.main(["twins", "--local", str(tmp_path / "out")]) == 0
    seen = json.loads(capsys.readouterr().out)
    assert seen["looked_at"] == 3 and seen["extra_stickers"] == 1
    assert [sorted(s["caption"] for s in group["stickers"]) for group in seen["groups"]] == [["one", "two"]]
    assert (store.rows("stickers"), store.rows("source_images")) == before
    assert cli.main(["twins", "--at-least", "0.2", "--local", str(tmp_path / "out")]) == 2


def test_the_new_settings_have_defaults_and_limits():
    s = parse_settings({})
    assert (s.screening.same_picture, s.screening.checkerboard, s.screening.mark_penalty) == (0.8, True, 1.5)
    assert s.quality.refuse_duplicates is True
    given = parse_settings({"screening": {"same_picture": 0.2, "mark_penalty": 99, "checkerboard": "no"}}).screening
    assert (given.same_picture, given.mark_penalty, given.checkerboard) == (0.7, 5.0, True)
    assert parse_settings({"screening": {"same_picture": 0}}).screening.same_picture == 0


def test_supabase_reads_only_what_the_twin_search_needs():
    import httpx

    from stickerworker.store import SupabaseStore
    asked = []

    def answer(request):
        asked.append(dict(request.url.params))
        return httpx.Response(200, json=[{"id": "a", "phash": "0" * 16, "windows": None}])

    remote = SupabaseStore("https://x.supabase.co", "sb_secret_k", transport=httpx.MockTransport(answer),
                           sleep=lambda s: None)
    assert remote.window_fingerprints(10) == [("a", "0" * 16, "")]
    assert remote.refused_fingerprints(("low_sticker_score", "policy:explicit*"), 10) == [("a", "0" * 16)]
    assert asked[0]["select"] == "id,phash,windows:prescreen->>windows"
    assert asked[1]["or"] == '(last_error.eq."low_sticker_score",last_error.like."policy:explicit*")'
    assert asked[1]["status"] == "eq.rejected"
