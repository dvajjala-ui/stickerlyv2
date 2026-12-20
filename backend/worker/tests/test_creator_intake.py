import hashlib
import io
import json
from uuid import uuid4

import httpx
import pytest
from PIL import Image

from stickerworker.creator_intake import clean_static, ingest_submissions, valid_credit
from stickerworker.store.supabase import SupabaseStore


def webp(size=512, animated=False, xmp=b"secret"):
    pixels = Image.new("RGB", (size, size), "blue")
    buf = io.BytesIO()
    frames = [Image.new("RGB", (size, size), "red")] if animated else []
    pixels.save(buf, "WEBP", save_all=animated, append_images=frames, exif=b"private camera", xmp=xmp)
    return buf.getvalue()


def test_private_uploads():
    good = webp()
    bad = b"junk"
    blocked = webp(xmp=b"blocked")
    uploads = {str(uuid4()): data for data in (good, bad, blocked, None)}
    staged = {}
    finalized = {}

    def serve(req):
        path = req.url.path
        if path.endswith("/pending_creator_uploads"):
            return httpx.Response(200, json=[dict(id=k, source_url=None) for k in uploads])
        if path == "/rest/v1/takedowns":
            return httpx.Response(200, json=[dict(sha256=hashlib.sha256(blocked).hexdigest())])
        if path.startswith("/storage/v1/object/submissions/"):
            data = uploads[path.split("/")[-1][:-5]]
            return httpx.Response(404 if data is None else 200, content=data)
        if path.startswith("/storage/v1/object/sources/creators/"):
            staged[path.split("/")[-2]] = req.content
            return httpx.Response(200)
        assert path.endswith("/finish_creator_upload")
        args = json.loads(req.content)
        finalized[args["p_id"]] = args
        return httpx.Response(200, json="queued" if args["p_sha"] else "rejected")

    store = SupabaseStore("http://localhost", "local", transport=httpx.MockTransport(serve))
    try:
        assert ingest_submissions(store) == dict(queued=1, rejected=2, errors=1, skipped=0)
    finally:
        store.close()
    key = next(iter(uploads))
    assert list(staged) == [key]
    assert b"private camera" in good and b"private camera" not in staged[key]
    assert b"secret" not in staged[key]
    assert finalized[key]["p_sha"] == hashlib.sha256(staged[key]).hexdigest()
    assert finalized[key]["p_original"] == hashlib.sha256(good).hexdigest()
    assert len(finalized) == 3


@pytest.mark.parametrize("raw", [webp(511), webp(animated=True), webp() + b"extra", b"bad", bytes(100001)])
def test_rejected_webp(raw):
    with pytest.raises(ValueError):
        clean_static(raw)


def test_credit():
    assert valid_credit("https://example.org/page")
    assert valid_credit(None)
    assert not valid_credit("https://me@example.org/page")
    assert not valid_credit("http://example.org/page")
    assert not valid_credit("https://127.0.0.1/path")
