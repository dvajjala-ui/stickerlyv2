"""Corrects the public words of stickers made before 25 Dec 2026.

A clip is shown to the AI as a grid of numbered frames, and some readings copied our numbers ("1 2 3 4 5 6"), the grid
("A grid of six frames showing...") or a channel's corner stamp ("STJCKERS") as if they were the sticker's own words.
Tags and descriptions made before 23 Dec can also hold a swear word, which people then find by searching.
New stickers are right (analysis.strip_frame_numbers, textutil.printed_words, lexicon.public_words); this puts the same
rules on old ones.

    python tools/sticker_words.py --env ../../.env            prints each change, changes nothing
    python tools/sticker_words.py --env ../../.env --apply    writes them (the owner must agree)

`--status published` keeps to the live ones. `--apply` first saves the old words in `out/` (not in Git).

Only `caption`, `picture_text`, `description` and `tags` change; a caption we wrote ourselves is never touched, nor the
picture. Search follows by its own trigger.
"""
from __future__ import annotations

import argparse
import json
import sys
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

sys.path.insert(0, str(Path(__file__).resolve().parent))
from collector_copies import read_env  # noqa: E402

from stickerworker.analysis import plain_description, strip_frame_numbers  # noqa: E402
from stickerworker.lexicon import public_words, without_gaali  # noqa: E402
from stickerworker.pipeline.analyze import FILMSTRIP_FRAMES  # noqa: E402
from stickerworker.textutil import printed_words  # noqa: E402

READ_WORDS = ("direct", "upload")  # recipes whose caption is what the picture itself says
ROWS = """
select s.id::text as id, s.status, s.kind, s.recipe, s.caption, s.picture_text, s.description, s.tags,
       (i.analysis->>'frames_analyzed')::int as frames
from public.stickers s left join public.source_images i on i.id = s.source_id
where s.status <> 'taken_down' and (%(status)s::text is null or s.status = %(status)s) order by s.created_at"""


def corrected(row: dict[str, Any]) -> dict[str, Any]:
    """The columns of one sticker that should change, with their new values."""
    # An uploaded pack recorded the file's own frame count, which can be more than the grid held.
    frames = min(int(row.get("frames") or FILMSTRIP_FRAMES), FILMSTRIP_FRAMES) if row["kind"] == "animated" else None
    new: dict[str, Any] = {}
    for key in ("caption", "picture_text"):
        if row[key] and row["recipe"] in READ_WORDS:
            new[key] = printed_words(strip_frame_numbers(row[key], frames)) or None
    if row["description"]:
        plain = plain_description(row["description"]) if row["kind"] == "animated" else row["description"]
        new["description"] = without_gaali(plain) or None
    changed = {key: value for key, value in new.items()
               if " ".join((value or "").split()) != " ".join(row[key].split())}
    tags = row.get("tags") or []
    # A tag is only taken out or shortened, never added or moved.
    return {**changed, "tags": kept} if (kept := public_words(tags)) != list(dict.fromkeys(tags)) else changed


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--env", type=Path, required=True)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--status", help="only stickers with this status, e.g. published")
    args = parser.parse_args()
    env = read_env(args.env)
    import psycopg  # only here: the worker itself never needs it (pip install "psycopg[binary]")
    from psycopg.rows import dict_row

    with psycopg.connect(host=env["SUPABASE_DB_HOST"], port=env["SUPABASE_DB_PORT"], user=env["SUPABASE_DB_USER"],
                         password=env["SUPABASE_DB_PASSWORD"], dbname=env["SUPABASE_DB_NAME"], sslmode="require",
                         options="" if args.apply else "-c default_transaction_read_only=on",
                         row_factory=dict_row) as db:
        rows = [(row, corrected(row)) for row in db.execute(ROWS, {"status": args.status}).fetchall()]
        if args.apply:
            backup = Path("out") / f"sticker-words-{datetime.now(UTC):%Y%m%d-%H%M%S}.json"
            backup.parent.mkdir(exist_ok=True)
            old = [{"id": row["id"], **{key: row[key] for key in new}} for row, new in rows if new]
            backup.write_text(json.dumps(old, ensure_ascii=False, indent=1), encoding="utf-8")
            print(f"old words saved in {backup}")
        changed = 0
        for row, new in rows:
            for key, value in new.items():
                print(f"{row['id'][:8]} {row['status']} {key}: {row[key]!r} -> {value!r}")
            changed += bool(new)
            if new and args.apply:
                sets = ", ".join(f"{key} = %({key})s" for key in new)  # the four names in corrected()
                db.execute(f"update public.stickers set {sets} where id = %(id)s", {**new, "id": row["id"]})
        print(f"{changed} stickers " + ("corrected" if args.apply else "would change; nothing was written"))


if __name__ == "__main__":
    main()
