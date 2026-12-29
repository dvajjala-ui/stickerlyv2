"""Copy up to five explicit reference paths from Supabase, then restore and compare every byte."""
from __future__ import annotations

import argparse
import json
import os
from contextlib import nullcontext
from pathlib import Path
from typing import TextIO

from stickerworker.config import Env
from stickerworker.pipeline.fingerprints import TakedownIndex
from stickerworker.store import StoreError, SupabaseStore
from stickerworker.store.base import SOURCES_BUCKET
from stickerworker.store.drive_references import DriveReferences, reference_hash

MIMES = {"jpg": "image/jpeg", "jpeg": "image/jpeg", "png": "image/png", "gif": "image/gif",
         "webp": "image/webp", "mp4": "video/mp4", "webm": "video/webm"}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("paths", nargs="+", help="Tracked editorial source paths")
    parser.add_argument("--manifest", type=Path, help="Write a new private JSON Lines restore manifest")
    args = parser.parse_args()
    paths = list(dict.fromkeys(args.paths))
    if len(paths) > 5 or any(reference_hash(path) is None for path in paths):
        parser.error("Choose one to five eligible, content-addressed reference paths")
    env = Env.from_environ()
    store = SupabaseStore(env.supabase_url, env.supabase_key)
    try:
        drive = DriveReferences(os.environ)
        try:
            manifest_file = args.manifest.open("x", encoding="utf-8") if args.manifest else nullcontext(None)
            with manifest_file as manifest:
                copy_references(paths, store, drive, manifest)
        finally:
            drive.close()
    finally:
        store.close()
    return 0


def copy_references(paths: list[str], store: SupabaseStore, drive: DriveReferences, manifest: TextIO | None) -> None:
    for path in paths:
        reference = store.reference_archive_record(path)
        blocked = TakedownIndex(store.takedowns())
        if (blocked.match(sha256=reference["sha256"], phash=reference["phash"], url=reference["source_url"])
                or blocked.match(url=reference["page_url"])):
            raise StoreError("The selected reference is covered by a takedown")
        data = store.download(SOURCES_BUCKET, path)
        file_id = drive.upload(path, data, MIMES[path.rsplit(".", 1)[-1]])
        if drive.download(path) != data:
            raise StoreError("Restored reference does not match the original")
        print(f"Verified {len(data)} bytes for {path}")
        if manifest is not None:
            manifest.write(json.dumps({"source_key": path, "sha256": reference["sha256"],
                                       "bytes": len(data), "drive_id": file_id, "restored": True}) + "\n")
            manifest.flush()


if __name__ == "__main__":
    raise SystemExit(main())
