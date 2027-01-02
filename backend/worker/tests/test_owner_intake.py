"""Packs the owner uploads in the admin: published byte for byte, or refused by the same rules as any picture."""
import hashlib
import io
import json
from types import SimpleNamespace
from uuid import uuid4

import httpx
import pytest
from conftest import make_analysis
from PIL import Image, ImageDraw

from stickerworker.ai.base import AIInvalid, AIUnavailable
from stickerworker.config import Env
from stickerworker.owner_intake import (
    OwnerSettings,
    Refused,
    check_file,
    ingest_owner_packs,
    parse_owner_settings,
    refusal,
)
from stickerworker.pipeline.analyze import sample_clip_frames
from stickerworker.pipeline.context import Context
from stickerworker.settings import parse_settings
from stickerworker.store.supabase import SupabaseStore

ON = {"enabled": True, "reads_per_day": 20}


def sticker(seed=0, frames=1, size=512, **save):
    made = []
    for step in range(frames):
        image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        draw = ImageDraw.Draw(image)
        draw.ellipse((60 + 9 * seed, 60 + 20 * step, 420, 400), fill=(200, 40 + seed * 20, 90, 255))
        draw.rectangle((120, 200 + 11 * seed, 300, 260 + 11 * seed), fill=(20, 20, 220, 255))
        made.append(image)
    buffer = io.BytesIO()
    more = {"save_all": True, "append_images": made[1:], "duration": 120, "loop": 0} if frames > 1 else {}
    made[0].save(buffer, "WEBP", **more, **save)
    return buffer.getvalue()


def row_of(data, **changes):
    animated = b"ANMF" in data
    return {"id": str(uuid4()), "sha256": hashlib.sha256(data).hexdigest(), "bytes": len(data), "attempts": 1,
            "kind": "animated" if animated else "static", "rating": "general", "category": "office",
            "source_url": None, **changes}


class Reader:
    """A vision model that answers from a list, in order."""
    provider = "fake"

    def __init__(self, *answers, left=100):
        self.answers, self.left, self.seen = list(answers), left, []

    def remaining(self, kind):
        return self.left

    def images_per_request(self):
        return 2

    def analyze(self, items, categories, protected):
        self.seen += items
        out = [self.answers.pop(0) for _ in items]
        for answer in out:
            if isinstance(answer, Exception):
                raise answer
        return out


class Server:
    """The parts of the project the intake talks to."""

    def __init__(self, files, *, reads=0, takedowns=(), packs=(), known=()):
        self.files = {row["id"]: (row, data) for row, data in files}
        self.reads, self.takedowns, self.packs, self.known = reads, list(takedowns), list(packs), set(known)
        self.claimed = None
        self.done, self.released, self.public, self.finished = {}, {}, {}, []

    def __call__(self, req):
        path, args = req.url.path, json.loads(req.content or b"{}") if "/rpc/" in req.url.path else {}
        if path.endswith("/rpc/claim_owner_items"):
            self.claimed = args["p_limit"]
            return httpx.Response(200, json=[row for row, _ in self.files.values()][:args["p_limit"]])
        if path.endswith("/rpc/finish_owner_item"):
            self.done[args["p_item"]] = args
            return httpx.Response(200, json="refused" if args["p_reason"] else "public")
        if path.endswith("/rpc/release_owner_item"):
            self.released[args["p_item"]] = args["p_minutes"]
            return httpx.Response(204)
        if path.endswith("/rpc/ready_owner_packs"):
            return httpx.Response(200, json=self.packs)
        if path.endswith("/rpc/finish_owner_pack"):
            self.finished.append((args["p_pack"], args["p_note"]))
            return httpx.Response(200, json=None if args["p_note"] else str(uuid4()))
        if path.endswith("/owner_pack_items"):
            return httpx.Response(200, json=[], headers={"content-range": f"*/{self.reads}"})
        if path.endswith("/takedowns"):
            return httpx.Response(200, json=self.takedowns)
        if path.endswith("/protected_people"):
            return httpx.Response(200, json=[{"name": "Anil Kapoor"}])
        if path.endswith(("/stickers", "/source_images", "/pack_items")):
            hits = [sha for sha in self.known if sha in str(req.url)]
            return httpx.Response(200, json=[{"id": sha, "sha256": sha} for sha in hits],
                                  headers={"content-range": f"*/{len(hits)}"})
        if "/object/sources/owner/" in path:
            return httpx.Response(200, content=self.files[path.rsplit("/", 1)[-1][:-5]][1])
        assert "/object/stickers/" in path, path
        self.public[path.rsplit("/", 1)[-1][:-5]] = req.content
        return httpx.Response(200)


def run(server, reader, raw=ON, limit=10):
    store = SupabaseStore("http://localhost", "local", transport=httpx.MockTransport(server), sleep=lambda _: None)
    ctx = Context(store=store, settings=parse_settings({}), env=Env(), ai=reader, log=lambda _: None)
    try:
        return ingest_owner_packs(ctx, raw, limit)
    finally:
        store.close()


def test_settings_are_off_until_switched_on():
    assert parse_owner_settings(None) == OwnerSettings(False, 20)
    assert parse_owner_settings({"enabled": "yes", "reads_per_day": -1}) == OwnerSettings(False, 20)
    assert parse_owner_settings({"enabled": True, "reads_per_day": 5}) == OwnerSettings(True, 5)
    server = Server([])
    assert run(server, Reader(), {"enabled": False}) == {"skipped": "owner_packs_off"}
    assert server.claimed is None


def test_a_passing_file_is_published_exactly_as_uploaded():
    still, moving = sticker(1), sticker(2, frames=3)
    rows = [row_of(still), row_of(moving)]
    server = Server(list(zip(rows, (still, moving), strict=True)))
    reader = Reader(make_analysis(has_text=True, text="Boss aa gaya"),
                    make_analysis(best_recipe="skip", sticker_score=1))
    assert run(server, reader) == {"public": 2}
    assert server.public == {rows[0]["id"]: still, rows[1]["id"]: moving}  # a low score is taste, not a refusal
    made = server.done[rows[0]["id"]]
    assert (made["p_reason"], made["p_sticker"]["caption"]) == (None, "Boss aa gaya")
    assert made["p_source"]["analysis"]["provider"] == "fake"
    assert not {"kind", "rating", "category", "credit", "ai_generated"} & set(made["p_sticker"])  # from the pack row
    # Clips are off in these settings, yet the moving sticker was judged on all its frames.
    assert server.done[rows[1]["id"]]["p_source"]["analysis"]["frames_analyzed"] == 3


def test_frame_numbers_and_the_channels_stamp_are_no_caption():
    still, moving = sticker(1), sticker(2, frames=3)
    rows = [row_of(still), row_of(moving)]
    server = Server(list(zip(rows, (still, moving), strict=True)))
    numbers = " ".join(str(n + 1) for n in range(len(sample_clip_frames(moving, "image/webp"))))
    reader = Reader(make_analysis(has_text=True, text="STJCKERS", language="en"),
                    make_analysis(has_text=True, text=f"{numbers} @ARC021", language="en"))
    assert run(server, reader) == {"public": 2}
    for row, stamp in zip(rows, ("STJCKERS", "@ARC021"), strict=True):
        made = server.done[row["id"]]
        assert (made["p_sticker"]["caption"], made["p_sticker"]["language"]) == (None, None)
        assert made["p_source"]["analysis"]["text"] == stamp


def test_free_checks_refuse_before_any_reading():
    good, dupe, gone = sticker(1), sticker(2), sticker(3)
    private = sticker(4, exif=b"private camera")
    files = [(row_of(dupe), dupe), (row_of(gone), gone), (row_of(private), private),
             (row_of(good, sha256="0" * 64), good), (row_of(good, attempts=9), good)]
    server = Server(files, known={files[0][0]["sha256"]}, takedowns=[{"sha256": files[1][0]["sha256"]}])
    reader = Reader()
    assert run(server, reader) == {"refused": 5}
    assert [server.done[row["id"]]["p_reason"] for row, _ in files] == [
        "duplicate", "taken_down", "hidden_details", "damaged", "not_read"]
    assert not reader.seen and not server.public


@pytest.mark.parametrize(("data", "changes", "why"), [
    (b"junk", {}, "not_a_sticker_file"), (sticker() + b"extra", {}, "not_a_sticker_file"),
    (sticker(size=256), {}, "invalid_file:not_512x512"), (sticker(), {"kind": "animated"}, "invalid_file:wrong_kind"),
])
def test_file_rules(data, changes, why):
    with pytest.raises(Refused, match=f"^{why}$"):
        check_file(row_of(data, **changes), data)


CHILD = {"minors_likely": True}


@pytest.mark.parametrize(("analysis", "changes", "why"), [
    ({}, {}, ""),
    ({"nsfw": "explicit"}, {}, "policy:explicit_image"),
    ({"hate_or_slur": True}, {}, "policy:hate_or_slur"),
    ({"public_figure": "Anil Kapoor", "real_person": True}, {}, "policy:protected_person:Anil Kapoor"),
    ({"real_person": True, "nsfw": "suggestive"}, {"rating": "adult"}, "policy:real_person_sexualised"),
    (CHILD, {}, ""),
    (CHILD, {"rating": "adult"}, "policy:minor_unsafe"),
    (CHILD, {"category": "dark"}, "policy:minor_unsafe"),
    ({**CHILD, "real_person": True}, {}, "policy:private_child_photo"),
    ({"nsfw": "suggestive", "kind": "cartoon"}, {}, "policy:adult_in_general"),
    ({"nsfw": "suggestive", "kind": "cartoon"}, {"rating": "adult"}, ""),
    ({}, {"rating": "adult"}, ""),
])
def test_hard_rules_and_lane(analysis, changes, why):
    ctx = SimpleNamespace(protected=["Anil Kapoor"], settings=parse_settings({}))
    row = {"rating": "general", "category": "office", **changes}
    assert refusal(make_analysis(**analysis), row, ctx) == why


def test_refused_files_are_not_uploaded_to_the_public_bucket():
    data = sticker(1)
    server = Server([(row_of(data), data)])
    assert run(server, Reader(make_analysis(nsfw="explicit"))) == {"refused": 1}
    assert not server.public


def test_the_daily_share_leaves_the_rest_for_collected_pictures():
    files = [(row_of(data), data) for data in map(sticker, range(4))]
    server = Server(files, reads=17)
    assert run(server, Reader(*[make_analysis()] * 3)) == {"public": 3}
    assert server.claimed == 3
    server = Server(files, reads=20)
    assert run(server, Reader()) == {"stopped": "daily_reads_used"}
    assert server.claimed is None


def test_a_spent_budget_hands_the_files_back_and_a_bad_answer_waits():
    files = [(row_of(data), data) for data in map(sticker, range(4))]
    ids = [row["id"] for row, _ in files]
    server = Server(files)
    out = run(server, Reader(AIInvalid("nonsense"), make_analysis(), AIUnavailable("rate limit"), make_analysis()))
    assert out == {"errors": 2, "released": 2, "stopped": "rate limit"}
    assert server.released == {ids[0]: 60, ids[1]: 60, ids[2]: 0, ids[3]: 0}


def test_finished_packs_go_public_unless_the_title_breaks_a_rule():
    packs = [{"id": "a", "title": "Office reactions", "volume": 2, "rating": "general"},
             {"id": "b", "title": "Anil Kapoor faces", "volume": 1, "rating": "general"}]
    server = Server([], packs=packs)
    assert run(server, Reader()) == {"packs_public": 1, "packs_waiting_for_a_title": 1}
    assert server.finished == [("a", None), ("b", "title_blocked")]


def test_nothing_happens_before_the_migration():
    def missing(req):
        return httpx.Response(404, json={"code": "PGRST205", "message": "no table"})
    assert run(missing, Reader()) == {"skipped": "owner_packs_not_migrated"}


def test_the_search_words_of_an_upload_hold_no_name_and_no_listed_word():
    still = sticker(3)
    row = row_of(still)
    server = Server([(row, still)])
    reading = make_analysis(tags=("gussa", "raju srivastav", "akshay kumar", "boss"), mood=("pussy", "angry"),
                            public_figure="Raju Srivastav")
    assert run(server, Reader(reading)) == {"public": 1}
    done = server.done[row["id"]]
    assert done["p_sticker"]["tags"] == ["gussa", "boss", "angry"]
    assert "raju srivastav" in done["p_source"]["tags"]  # the stored reading stays whole for the safety rules
