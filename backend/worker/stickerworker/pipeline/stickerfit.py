"""Is this picture a sticker? (pure)

Owner, 10 Dec 2026: "they are not basically stickers, they are memes ... out of 20 only 4-5 are good". Of the 150
stickers live that day, 107 were someone's picture used as found, 55 were pictures the vision model itself said to
skip, 47 were stock photos from Openverse and Wikimedia, and none was a cut-out
(docs/research/sticker-quality-bottleneck.md). So the "use everything" rule of 9 Dec ends here: a picture that is
not a sticker is kept with its analysis and not published. Nothing is deleted, and the owner can switch every rule
off in settings.sticker_fit.

A sticker is one face, character or short line that reads in a chat at about 140 px. What is kept back:
- `model_skip`: the vision model says skip (comic strips, screenshots, ads, text walls);
- `text_post`: a post, tweet or article, which is text to read and not a reaction to send;
- `too_much_text`: more words on the picture than fit at chat size (settings.StickerFit.max_words);
- `low_sticker_score`: the model's own "would someone send this" score is below `min_score`;
- `stock_photo`: a picture from a stock library that the model does not score as a strong sticker. Stock photos
  are staged scenes (an office meeting, gloves on a shelf); only the rare clear reaction among them is a sticker;
- `small_text` (23 Dec 2026, `unreadable`): the picture's own words are too small to read in a chat. Measured on the
  rendered sticker from tesseract's word boxes, because the vision model reads the picture large: the nightly GPT
  review called 66 published stickers weak, 64 of them pictures used as found, mostly for tiny or long text.

A blank meme template is a setup we caption, and the caption makes the sticker, so its score and its lack of words
are not held against it. One the model says to skip is still kept back: those are the several-panel templates (the
boardroom meeting, the expanding brain) whose panels are too small to read in a chat.

Backtest on the 177 stickers live on 10 Dec: 70 would have been kept back (62 model_skip, 5 too_much_text,
3 stock_photo), 41 of the 47 stock photos among them. Of the newest 48, 19; the rest need the judge of the finished
sticker (pipeline/gate.py), because the vision model scores a two-panel meme with small words 8 or 9.
"""
from __future__ import annotations

from collections.abc import Sequence

from ..analysis import Analysis
from ..imaging.chatsize import in_chat
from ..imaging.ocr import TextLine
from ..settings import StickerFit

# Libraries of stock and reference photos. A source from one of these needs `stock_min_score`.
STOCK_SITES = frozenset({"openverse", "wikimedia"})
PREFIX = "not_a_sticker:"


def words_on_picture(analysis: Analysis) -> int:
    return len(analysis.text.split()) if analysis.has_text else 0


SHORT_LINE = 4  # fewer words than this are never held for their size: a name on a shirt, "OK", a small watermark
LONG_LINE = 7  # from here a line takes reading, so it needs letters a little larger
LONG_EXTRA = 0.75
MOSTLY = 0.8  # share of the words that must be too small: one large line keeps a picture with small print
WELL_READ = 0.6  # tesseract must have found this share of the words the vision model read, else nothing is concluded


def letters_on_canvas(lines: Sequence[TextLine] | None, words: int, scale: float) -> float | None:
    """Capital height, in canvas px, that at least MOSTLY of the picture's words stay within: the largest line that is
    not an exception. None when tesseract is missing or did not read enough of the `words` the vision model saw."""
    read = sum(line.words for line in lines or ())
    if not lines or words <= 0 or read < WELL_READ * words:
        return None
    seen = 0
    for line in sorted(lines, key=lambda line: line.height):
        seen += line.words
        if seen >= MOSTLY * read:
            return line.height * scale
    return None


def unreadable(words: int, letters: float | None, rules: StickerFit) -> bool:
    """The picture's own words are clearly too small to read in a chat. Never on a guess: unmeasured is readable."""
    if not rules.enabled or rules.min_letters <= 0 or letters is None or words < SHORT_LINE:
        return False
    return in_chat(letters) < rules.min_letters + (LONG_EXTRA if words >= LONG_LINE else 0.0)


def problem(analysis: Analysis, *, site: str, template: bool, rules: StickerFit) -> str:
    """Why this picture is not a sticker, or "" when it is one (or the check is off)."""
    if not rules.enabled:
        return ""
    if analysis.best_recipe == "skip":
        return "model_skip"
    if template and not analysis.has_text:
        return ""
    if analysis.kind == "text_post":
        return "text_post"
    if words_on_picture(analysis) > rules.max_words:
        return "too_much_text"
    if analysis.sticker_score < rules.min_score:
        return "low_sticker_score"
    if site.strip().lower() in STOCK_SITES and analysis.sticker_score < rules.stock_min_score:
        return "stock_photo"
    return ""
