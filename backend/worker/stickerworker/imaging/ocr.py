"""Optional OCR (extra `ocr` + the tesseract binary). Returns None when unavailable."""
from __future__ import annotations

import importlib.util
import shutil
import statistics
from dataclasses import dataclass
from functools import lru_cache

from PIL import Image, ImageOps

from .decode import flatten


@lru_cache(maxsize=1)
def languages() -> str | None:
    if importlib.util.find_spec("pytesseract") is None or shutil.which("tesseract") is None:
        return None
    import pytesseract  # type: ignore[import-not-found]

    try:
        installed = set(pytesseract.get_languages(config=""))
    except Exception:  # noqa: BLE001 - any tesseract failure means "no OCR"
        return None
    wanted = [lang for lang in ("eng", "hin") if lang in installed]
    return "+".join(wanted) if wanted else None


MIN_CONFIDENCE = 60.0  # tesseract's 0-100 per word; textures read as letters score low


@dataclass(frozen=True)
class TextLine:
    words: int
    height: float  # its letters, about a capital's height, in pixels of the picture that was read


def _readable(image: Image.Image) -> tuple[Image.Image, float]:
    """The picture in grey, enlarged for tesseract when it is small, and by how much."""
    gray = ImageOps.autocontrast(flatten(image).convert("L"))
    scale = max(1.0, 600 / min(gray.size))
    if scale > 1.0:
        gray = gray.resize((round(gray.width * scale), round(gray.height * scale)), Image.Resampling.LANCZOS)
    return gray, scale


def lines_from_boxes(data: dict[str, list], scale: float = 1.0) -> list[TextLine]:
    """Tesseract's word table (image_to_data) as lines. A line's height is its median word box: "me" is a little
    shorter than a capital and "checking" a little taller."""
    found: dict[tuple[int, int, int], list[float]] = {}
    for i, word in enumerate(data["text"]):
        if float(data["conf"][i]) < MIN_CONFIDENCE or sum(ch.isalnum() for ch in str(word)) < 2:
            continue
        line = (data["block_num"][i], data["par_num"][i], data["line_num"][i])
        found.setdefault(line, []).append(float(data["height"][i]) / scale)
    return [TextLine(len(heights), statistics.median(heights)) for heights in found.values()]


def read_lines(image: Image.Image) -> list[TextLine] | None:
    """How large the words on a picture are, line by line; None when tesseract is missing or fails."""
    langs = languages()
    if langs is None:
        return None
    import pytesseract  # type: ignore[import-not-found]

    gray, scale = _readable(image)
    try:  # psm 11: words anywhere on a picture, not a page of text
        data = pytesseract.image_to_data(gray, lang=langs, config="--psm 11", timeout=20,
                                         output_type=pytesseract.Output.DICT)
    except Exception:  # noqa: BLE001 - OCR is best effort
        return None
    return lines_from_boxes(data, scale)


def read_text(image: Image.Image, limit: int = 1000) -> str | None:
    langs = languages()
    if langs is None:
        return None
    import pytesseract  # type: ignore[import-not-found]

    gray, _ = _readable(image)
    try:
        text = pytesseract.image_to_string(gray, lang=langs, timeout=20)
    except Exception:  # noqa: BLE001 - OCR is best effort
        return None
    words = [w for w in text.split() if sum(ch.isalnum() for ch in w) >= 2]
    return " ".join(words)[:limit] if words else ""
