"""Does this picture need words? (pure)

Owner, 24 Dec 2026, about the live moving stickers: the raised eyebrow, the slow clap, the wave and the furious typing
already say it, and our line under them only made them smaller and weaker. So a picture whose face or gesture answers a
chat by itself goes out without words, as large as the canvas allows, and a picture that says little alone still gets
a line.

The analysis may answer it (`works_without_words`); older analyses do not have that field, and the rule below reads
what they do have. Measured on the 61 sources of the 69 moving stickers live that day: a sticker score of 9 is a
reaction that needs nothing, 7 and less is a scene that only works with a line, and at 8 the description decides.

What always keeps our line: a blank template (a setup without its joke), a real child (rules of docs/CONTENT_POLICY.md:
only ever published with our caption), and an 18+ source, where the line is the joke.
"""
from __future__ import annotations

import re

from ..analysis import Analysis
from ..policy import involves_minor

NEEDED = ""  # ask for a line, as before
BARE = "bare"  # no words
STRONG = "strong"  # no words either, unless the ranked line needs exactly this picture (STRONG_FIT)
STRONG_FIT = 8  # the caption prompt: "a line that only lands with this face or action is 8 or more"

SURE_SCORE = 9  # "instantly sendable"
CLEAR_SCORE = 8
TOLD_SCORE = 7  # enough when the model itself says the picture works without words
SPEAKS = frozenset({"reaction", "meme", "cartoon", "animal"})  # one face or character; a scene or couple says little
ADULT_CATEGORIES = frozenset({"adult", "dark", "relationship"})

GESTURE = re.compile(
    r"\b(?:clap\w*|applau\w+|laugh\w*|giggl\w+|cry\w*|cries|tears?|teary\w*|sob\w*|scream\w*|yell\w*|shout\w*|"
    r"shock\w*|gasp\w*|stunned|surpris\w+|facepalm\w*|thumbs|wav(?:es?|ing)|shrug\w*|point(?:s|ing)|smirk\w*|smug\w*|"
    r"wink\w*|danc\w+|jump\w*|eyebrows?|star(?:es|ing)|frown\w*|scowl\w*|glar\w+|grin\w*|broad(?:ly)?|pout\w*|"
    r"blush\w*|hug(?:s|ging)|salut\w+|bow(?:s|ing)|nod\w*|typing|panick?\w*|angry|angrily|furious\w*|rage|disgust\w*|"
    r"cring\w+|bored|tongue|heart[- ](?:shaped|eyes)|thoughtful|thinking|nervous\w*|celebrat\w+|yawn\w*)\b",
    re.IGNORECASE)
TALK = re.compile(r"\b(?:speak\w*|talk\w*|interview\w*|explain\w*|conversation\w*|microphone|discuss\w*)\b",
                  re.IGNORECASE)


def choose(analysis: Analysis, *, template: bool = False, adult: bool = False) -> tuple[str, str]:
    """(NEEDED or BARE, why) for a picture without words of its own. `template`: a blank meme template. `adult`: the
    source came from an 18+ topic or search."""
    if template:
        return NEEDED, "blank_template"
    if involves_minor(analysis) and (analysis.real_person or analysis.kind == "baby"):
        return NEEDED, "child"
    if adult or analysis.category in ADULT_CATEGORIES:
        return NEEDED, "adult_joke"
    if analysis.works_without_words is False:
        return NEEDED, "model_wants_words"
    if analysis.kind not in SPEAKS:
        return NEEDED, "scene"
    score = analysis.sticker_score
    if analysis.works_without_words and score >= TOLD_SCORE:
        return BARE, "model_wants_no_words"
    if score >= SURE_SCORE:
        return BARE, "strong_reaction"
    if score < CLEAR_SCORE:
        return NEEDED, "weak_alone"
    said = " ".join((analysis.description, analysis.template, *analysis.mood))
    if TALK.search(said):
        return NEEDED, "talking"
    return (BARE, "clear_gesture") if GESTURE.search(said) else (NEEDED, "says_little")
