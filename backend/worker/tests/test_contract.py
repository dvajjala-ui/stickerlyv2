"""The factory's side of contracts/catalogue.json: it must be able to fill in every field the app is promised."""
import json
from pathlib import Path

from stickerworker import vocab
from stickerworker.settings import DEFAULT_ROWS
from stickerworker.store import LocalStore

CONTRACTS = Path(__file__).resolve().parents[3] / "contracts"
WORKED_OUT_BY_THE_PLATFORM = {"feed_score", "uses_7d", "origin"}


def test_the_factory_stores_every_sticker_field_of_the_catalogue(tmp_path):
    fields = json.loads((CONTRACTS / "catalogue.json").read_text(encoding="utf-8"))["views"]["discover_stickers"]
    columns = {row[1] for row in LocalStore(tmp_path).db.execute("pragma table_info(stickers)")}
    assert set(fields) - columns <= WORKED_OUT_BY_THE_PLATFORM


def test_the_samples_use_the_factorys_own_words():
    sample = json.loads((CONTRACTS / "catalogue.sample.json").read_text(encoding="utf-8"))
    assert {s["category"] for s in sample["stickers"]} <= set(DEFAULT_ROWS["categories"]["enabled"])
    assert {s["rating"] for s in sample["stickers"]} == set(vocab.RATINGS)
