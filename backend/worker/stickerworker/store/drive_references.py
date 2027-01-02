"""Private Drive storage for content-addressed editorial reference files."""
from __future__ import annotations

import hashlib
import json
import re
import time
from collections.abc import Mapping
from uuid import uuid4

import httpx

from .base import StoreError

MAX_BYTES = 10 * 1024 * 1024
REFERENCE = re.compile(r"(?:pinterest|handnavigate|imgflip|openverse|wikimedia|wikimedia_video)/"
                       r"([0-9a-f]{2})/([0-9a-f]{64})\.(?:png|jpg|jpeg|webp|gif|mp4|webm)")
DRIVE = "https://www.googleapis.com/drive/v3/files"
UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
TOKEN = "https://oauth2.googleapis.com/token"


def reference_hash(path: str) -> str | None:
    match = REFERENCE.fullmatch(path)
    if match is None or not match[2].startswith(match[1]):
        return None
    return match[2]


class DriveReferences:
    def __init__(self, env: Mapping[str, str], *, transport: httpx.BaseTransport | None = None) -> None:
        self.folder = env.get("REFERENCE_DRIVE_FOLDER_ID", "")
        if not re.fullmatch(r"[A-Za-z0-9_-]+", self.folder):
            raise StoreError("Set a private reference Drive folder ID")
        self.credentials = {key: env.get(f"REFERENCE_DRIVE_{key.upper()}", "")
                            for key in ("client_id", "client_secret", "refresh_token")}
        if not all(self.credentials.values()):
            raise StoreError("Reference Drive OAuth credentials are incomplete")
        self.http = httpx.Client(timeout=45, transport=transport)
        self.token = ""
        self.expiry = 0.0
        self.folder_verified = False

    def close(self) -> None:
        self.http.close()

    def _check(self, response: httpx.Response) -> None:
        if not response.is_success:
            raise StoreError(f"Reference Drive request failed (HTTP {response.status_code})")

    def _headers(self) -> dict[str, str]:
        if time.monotonic() >= self.expiry:
            response = self.http.post(TOKEN, data={**self.credentials, "grant_type": "refresh_token"})
            self._check(response)
            data = response.json()
            self.token = data["access_token"]
            self.expiry = time.monotonic() + max(0, int(data.get("expires_in", 3600)) - 60)
        return {"Authorization": f"Bearer {self.token}"}

    def _find(self, digest: str) -> str | None:
        response = self.http.get(DRIVE, headers=self._headers(), params={
            "q": f"'{self.folder}' in parents and trashed = false and appProperties has "
                 f"{{ key='sha256' and value='{digest}' }}",
            "fields": "files(id,sha256Checksum,size),nextPageToken", "pageSize": 100,
        })
        self._check(response)
        for file in response.json()["files"]:
            if (file.get("sha256Checksum") == digest and 0 < int(file.get("size", 0)) <= MAX_BYTES
                    and re.fullmatch(r"[A-Za-z0-9_-]+", file["id"])):
                return file["id"]
        return None

    def _verify_folder(self) -> None:
        if self.folder_verified:
            return
        response = self.http.get(f"{DRIVE}/{self.folder}", headers=self._headers(), params={
            "fields": "mimeType,trashed,shared,permissions(type,role)",
        })
        self._check(response)
        folder = response.json()
        if (folder.get("mimeType") != "application/vnd.google-apps.folder" or folder.get("trashed") is not False
                or folder.get("shared") is not False
                or folder.get("permissions") != [{"type": "user", "role": "owner"}]):
            raise StoreError("Reference Drive folder must be private and owned by the authorized account")
        self.folder_verified = True

    def download(self, path: str) -> bytes | None:
        digest = reference_hash(path)
        if digest is None:
            return None
        try:
            file_id = self._find(digest)
            if file_id is None:
                return None
            with self.http.stream("GET", f"{DRIVE}/{file_id}", headers=self._headers(),
                                  params={"alt": "media"}) as response:
                self._check(response)
                data = bytearray()
                for block in response.iter_bytes():
                    data.extend(block)
                    if len(data) > MAX_BYTES:
                        raise StoreError("Reference Drive file exceeds the source size limit")
        except (httpx.HTTPError, KeyError, TypeError, ValueError):
            raise StoreError("Reference Drive could not read the source") from None
        if hashlib.sha256(data).hexdigest() != digest:
            raise StoreError("Reference Drive download checksum does not match")
        return bytes(data)

    def upload(self, path: str, data: bytes, mime: str) -> str:
        digest = reference_hash(path)
        if digest is None or not 0 < len(data) <= MAX_BYTES or hashlib.sha256(data).hexdigest() != digest:
            raise StoreError("Reference Drive upload requires an eligible path and matching bytes")
        if mime not in {"image/jpeg", "image/png", "image/webp", "image/gif", "video/mp4", "video/webm"}:
            raise StoreError("Reference Drive upload has an unsupported file type")
        boundary = uuid4().hex
        metadata = {"name": path.rsplit("/", 1)[-1], "parents": [self.folder],
                    "appProperties": {"sha256": digest, "sourceKey": path}}
        body = (f"--{boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".encode()
                + json.dumps(metadata).encode()
                + f"\r\n--{boundary}\r\nContent-Type: {mime}\r\n\r\n".encode()
                + data + f"\r\n--{boundary}--\r\n".encode())
        try:
            self._verify_folder()
            existing = self._find(digest)
            if existing is not None:
                return existing
            response = self.http.post(UPLOAD, headers={**self._headers(),
                                                        "Content-Type": f"multipart/related; boundary={boundary}"},
                                      params={"uploadType": "multipart", "fields": "id,sha256Checksum,size"},
                                      content=body)
            self._check(response)
            file = response.json()
            if (file.get("sha256Checksum") != digest or int(file.get("size", 0)) != len(data)
                    or not re.fullmatch(r"[A-Za-z0-9_-]+", file.get("id", ""))):
                raise StoreError("Reference Drive did not confirm the uploaded checksum and size")
            return file["id"]
        except (httpx.HTTPError, KeyError, TypeError, ValueError):
            raise StoreError("Reference Drive could not write the source") from None
