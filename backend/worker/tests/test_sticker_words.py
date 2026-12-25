"""tools/sticker_words.py: which words of an old sticker change."""
from __future__ import annotations

import pytest

from tools.sticker_words import corrected

ROW = {"kind": "animated", "recipe": "upload", "caption": None, "picture_text": None, "description": None, "frames": 6}


@pytest.mark.parametrize(("row", "changes"), [
    ({"caption": "1 2 3 4 5 6 @ARC021", "picture_text": "1 2 3 4 5 6", "frames": 45},
     {"caption": None, "picture_text": None}),
    ({"caption": "STICKERS", "kind": "static", "frames": None}, {"caption": None}),
    ({"description": "A grid of six frames showing an older man."}, {"description": "An older man."}),
    ({"caption": "Chal hat", "picture_text": "Chal hat", "description": "A man waves."}, {}),
    ({"recipe": "caption", "caption": "@boss dekh", "description": "A grid of frames showing a cat."},
     {"description": "A cat."}),  # our own line stays
    ({"caption": "1 2 3 4 5 6", "kind": "static", "frames": None}, {}),  # a still: its own numbers
    ({"tags": ["cat", "wtf", "pussy", "chhod do", "cat", "kya bc"]}, {"tags": ["cat", "chhod do", "kya"]}),
    ({"tags": ["billi", "gussa"], "kind": "static"}, {}),
    ({"description": "A man says chutiya", "kind": "static"}, {"description": "A man says"}),
])
def test_only_wrong_words_change(row, changes):
    assert corrected({**ROW, **row}) == changes
