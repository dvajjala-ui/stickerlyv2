import hashlib

import httpx
import pytest

from stickerworker.store.base import SOURCES_BUCKET, STICKERS_BUCKET, StoreError
from stickerworker.store.drive_references import DriveReferences, reference_hash
from stickerworker.store.supabase import SupabaseStore

BYTES = b"original reference bytes"
DIGEST = hashlib.sha256(BYTES).hexdigest()
PATH = f"pinterest/{DIGEST[:2]}/{DIGEST}.jpg"
ENV = {"REFERENCE_DRIVE_FOLDER_ID": "test-folder", "REFERENCE_DRIVE_CLIENT_ID": "test-id",
       "REFERENCE_DRIVE_CLIENT_SECRET": "test-secret", "REFERENCE_DRIVE_REFRESH_TOKEN": "test-refresh"}


@pytest.mark.parametrize("path", [f"owner/{DIGEST[:2]}/{DIGEST}.jpg", f"creators/{DIGEST[:2]}/{DIGEST}.jpg",
                                  f"pinterest/zz/{DIGEST}.jpg", "other.png"])
def test_only_editorial_content_addressed_paths_are_eligible(path):
    assert reference_hash(path) is None
    assert reference_hash(PATH) == DIGEST


def test_verified_upload_is_reused_and_restore_checks_the_original_bytes():
    exists = False
    uploads = 0
    read_bytes = BYTES

    def respond(request):
        nonlocal exists, uploads
        if request.url.host == "oauth2.googleapis.com":
            return httpx.Response(200, json={"access_token": "token", "expires_in": 3600})
        assert request.headers["Authorization"] == "Bearer token"
        file = {"id": "saved", "sha256Checksum": DIGEST, "size": str(len(BYTES))}
        if request.url.path.endswith("/test-folder"):
            return httpx.Response(200, json={"mimeType": "application/vnd.google-apps.folder", "trashed": False,
                                             "shared": False, "permissions": [{"type": "user", "role": "owner"}]})
        if request.method == "POST":
            uploads += 1
            assert DIGEST.encode() in request.content and BYTES in request.content
            exists = True
            return httpx.Response(200, json=file)
        if request.url.path.endswith("/saved"):
            return httpx.Response(200, content=read_bytes)
        return httpx.Response(200, json={"files": [file] if exists else []})

    drive = DriveReferences(ENV, transport=httpx.MockTransport(respond))
    try:
        assert drive.download(PATH) is None
        drive.upload(PATH, BYTES, "image/jpeg")
        drive.upload(PATH, BYTES, "image/jpeg")
        assert uploads == 1
        assert drive.download(PATH) == BYTES
        read_bytes = b"changed"
        with pytest.raises(StoreError, match="checksum"):
            drive.download(PATH)
    finally:
        drive.close()


def test_shared_destination_is_refused_before_any_file_upload():
    def respond(request):
        if request.url.host == "oauth2.googleapis.com":
            return httpx.Response(200, json={"access_token": "token"})
        assert request.method == "GET"
        return httpx.Response(200, json={"mimeType": "application/vnd.google-apps.folder", "trashed": False,
                                         "shared": True})

    drive = DriveReferences(ENV, transport=httpx.MockTransport(respond))
    try:
        with pytest.raises(StoreError, match="private"):
            drive.upload(PATH, BYTES, "image/jpeg")
    finally:
        drive.close()


def test_storage_routing_keeps_stickers_and_private_user_uploads_on_supabase():
    supabase_calls = []
    drive_calls = []

    def respond(request):
        supabase_calls.append((request.method, request.url.path))
        return httpx.Response(200, content=BYTES)

    class FakeDrive:
        def download(self, path):
            drive_calls.append(("read", path))
            return None

        def upload(self, path, data, mime):
            drive_calls.append(("write", path))

        def close(self):
            pass

    store = SupabaseStore("https://example.test", "test-key", transport=httpx.MockTransport(respond),
                          reference_drive=FakeDrive(), write_references_to_drive=True)
    try:
        assert store.download(SOURCES_BUCKET, PATH) == BYTES
        store.upload(SOURCES_BUCKET, PATH, BYTES, "image/jpeg")
        store.upload(SOURCES_BUCKET, "creators/example.webp", BYTES, "image/webp")
        store.upload(STICKERS_BUCKET, PATH, BYTES, "image/webp")
        assert drive_calls == [("read", PATH), ("write", PATH)]
        assert supabase_calls == [("GET", f"/storage/v1/object/sources/{PATH}"),
                                  ("POST", "/storage/v1/object/sources/creators/example.webp"),
                                  ("POST", f"/storage/v1/object/stickers/{PATH}")]
    finally:
        store.close()
