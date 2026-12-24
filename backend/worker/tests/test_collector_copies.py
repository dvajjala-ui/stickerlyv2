"""tools/collector_copies.py: deletes through the storage service, in batches, only from HandNavigate's bucket."""
from __future__ import annotations

import json

import httpx

from tools import collector_copies


def test_copies_are_deleted_in_batches_from_the_collectors_bucket_only():
    asked: list[list[str]] = []

    def answer(request: httpx.Request) -> httpx.Response:
        assert (request.method, request.url.path) == ("DELETE", "/storage/v1/object/handnavigate-images")
        asked.append(json.loads(request.content)["prefixes"])
        return httpx.Response(200, json=[{"name": n} for n in asked[-1]])

    names = [f"pinterest/memes/{n}.png" for n in range(250)]
    with httpx.Client(base_url="https://project.test", transport=httpx.MockTransport(answer)) as client:
        assert collector_copies.delete(client, names) == 250
    assert [len(batch) for batch in asked] == [100, 100, 50] and sum(asked, []) == names


def test_the_list_needs_the_same_picture_in_sources():
    for part in ("s.sha256 = c.sha256", "'eTag' = o.metadata->>'eTag'", "'size' = o.metadata->>'size'",
                 "o.bucket_id = 'sources'", "interval '1 day'"):
        assert part in collector_copies.PAIRS
