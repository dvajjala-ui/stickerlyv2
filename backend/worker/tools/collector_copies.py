"""Frees the storage HandNavigate's pictures take up twice.

HandNavigate keeps each picture in `handnavigate-images`; the library stage copies it to `sources`, which every later
stage reads. On 25 Dec 2026 that was 322 MB twice, in a project whose free plan includes 1 GB of files.

    python tools/collector_copies.py --env ../../.env            counts only, changes nothing
    python tools/collector_copies.py --env ../../.env --apply    deletes HandNavigate's copies (the owner must agree)

A copy goes only when `sources` holds the same picture: its `source_images` row has the same SHA-256, and storage
reports the same size and checksum for both files. Pictures newer than a day stay, so nothing is taken from a run
that is still going. No table row changes. Deleted files cannot be brought back, but the picture is still in `sources`.
"""
from __future__ import annotations

import argparse
from pathlib import Path

import httpx

COPIES = "handnavigate-images"
BATCH = 100
PAIRS = """
select h.name, (h.metadata->>'size')::bigint
from storage.objects h
join public.collected_images c on c.storage_path = h.name
join public.source_images s on s.sha256 = c.sha256
join storage.objects o on o.bucket_id = 'sources' and o.name = s.storage_path
where h.bucket_id = %s and h.created_at < now() - interval '1 day' and position(c.sha256 in h.name) > 0
  and h.metadata->>'size' = o.metadata->>'size' and h.metadata->>'eTag' = o.metadata->>'eTag'
order by h.name"""


def read_env(path: Path) -> dict[str, str]:
    lines = (line.strip() for line in path.read_text(encoding="utf-8").splitlines())
    pairs = (line.split("=", 1) for line in lines if "=" in line and not line.startswith("#"))
    return {key.strip(): value.strip().strip('"') for key, value in pairs}


def twice_stored(env: dict[str, str]) -> tuple[list[tuple[str, int]], int]:
    import psycopg  # only here: the worker itself never needs it (pip install "psycopg[binary]")

    with psycopg.connect(host=env["SUPABASE_DB_HOST"], port=env["SUPABASE_DB_PORT"], user=env["SUPABASE_DB_USER"],
                         password=env["SUPABASE_DB_PASSWORD"], dbname=env["SUPABASE_DB_NAME"], sslmode="require",
                         options="-c default_transaction_read_only=on") as db:
        total = db.execute("select count(*) from storage.objects where bucket_id = %s", (COPIES,)).fetchone()
        return db.execute(PAIRS, (COPIES,)).fetchall(), total[0] if total else 0


def delete(client: httpx.Client, names: list[str]) -> int:
    """Through the storage service: deleting rows of storage.objects would leave the files behind."""
    gone = 0
    for start in range(0, len(names), BATCH):
        answer = client.request("DELETE", f"/storage/v1/object/{COPIES}", json={"prefixes": names[start:start + BATCH]})
        answer.raise_for_status()
        gone += len(answer.json())
    return gone


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--env", type=Path, required=True, help="the .env with the database and storage settings")
    parser.add_argument("--apply", action="store_true", help="delete the copies; without it nothing changes")
    args = parser.parse_args()
    env = read_env(args.env)
    pairs, total = twice_stored(env)
    size = sum(size for _, size in pairs) / 2**20
    print(f"{len(pairs)} of {total} pictures in {COPIES} are also in sources: {size:.0f} MB")
    if not args.apply:
        print("Nothing changed. --apply deletes these copies.")
        return
    key = env["SUPABASE_SECRET_KEY"]
    with httpx.Client(base_url=env["SUPABASE_URL"], timeout=60,
                      headers={"apikey": key, "Authorization": f"Bearer {key}"}) as client:
        print(f"{delete(client, [name for name, _ in pairs])} deleted")


if __name__ == "__main__":
    main()
