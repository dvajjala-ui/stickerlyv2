"""Content-safety policy: pure functions, no I/O. Owner decisions are encoded here.

Hard rules (never adjustable): no sexually explicit material, no hate/slurs, no
graphic violence, no protected people (court orders), never sexualise a real
person, and anything showing a minor is never adult and never carries adult text.
Adult lane = adult *humour* (double meaning, spicy, flirty, savage, dark) on clothed art,
suggestive never explicit; flirty/spicy/double-meaning never ride on a real person or a minor.
Owner decision 2026-12-09: there are no review rounds. A sticker either breaks a rule and is
rejected, or it is published (collected memes as found, with credit). The owner's content
switches (celebrities, politics, adult lane, animals) can only block, never hold.
"""
from __future__ import annotations

import re
from collections.abc import Iterable, Sequence
from dataclasses import dataclass, replace
from difflib import SequenceMatcher

from . import vocab
from .analysis import TWO_PART_JOIN, Analysis, Caption
from .lexicon import aims_at_people, lexical_flags, mask_line, spelled_gaali
from .settings import PublishPolicy
from .textutil import normalize_name

# Catch-phrases and nicknames named in the court orders, keyed to the protected name.
ALIASES: dict[str, str] = {
    "big b": "Amitabh Bachchan",
    "jhakaas": "Anil Kapoor",
    "jhakas": "Anil Kapoor",
    "jhakkas": "Anil Kapoor",
    "bhidu": "Jackie Shroff",
    "jaggu dada": "Jackie Shroff",
}

ADULT_SIGNALS = frozenset({"suggestive", "profanity"})


@dataclass(frozen=True)
class Verdict:
    allowed: bool
    reasons: tuple[str, ...] = ()


@dataclass(frozen=True)
class Decision:
    status: str  # published | rejected (no review state since 2026-12-09)
    rating: str  # general | adult
    reasons: tuple[str, ...] = ()

    @property
    def rejected(self) -> bool:
        return self.status == "rejected"


# ------------------------------------------------------------------ protected people
def _close(a: str, b: str, threshold: float) -> bool:
    return SequenceMatcher(None, a, b).ratio() >= threshold


def name_matches(candidate: str, protected_name: str) -> bool:
    """Case-insensitive, honorific-free, typo-tolerant person-name match."""
    cand, prot = normalize_name(candidate), normalize_name(protected_name)
    if not cand or not prot:
        return False
    if cand == prot:
        return True
    ct, pt = cand.split(), prot.split()
    if set(pt) <= set(ct):
        return True  # "shri amitabh harivansh bachchan"
    if len(ct) >= 2 and set(ct) <= set(pt):
        return True  # "aishwarya rai" for "aishwarya rai bachchan"
    if _close(cand, prot, 0.88):
        return True  # "amitab bachan"
    if len(ct) >= 2 and all(any(_close(p, c, 0.8) for c in ct) for p in pt):
        return True  # "hritik roshen"
    # A lone name ("Hrithik", "Kapoor") is matched conservatively: court orders win over recall.
    return len(ct) == 1 and len(ct[0]) >= 4 and any(_close(ct[0], p, 0.9) for p in pt)


def mentions_protected(text: str, protected: Sequence[str]) -> str | None:
    """Full protected names (or court-order aliases) inside free text."""
    normalized = normalize_name(text)
    if not normalized:
        return None
    words = normalized.split()
    padded = f" {normalized} "
    for name in protected:
        target = normalize_name(name).split()
        if not target:
            continue
        spans = {len(target)} | ({len(target) - 1} if len(target) >= 3 else set())
        for span in spans:
            goal = " ".join(target[:span])
            for i in range(len(words) - span + 1):
                window = " ".join(words[i:i + span])
                if window == goal or (span >= 2 and _close(window, goal, 0.9)):
                    return name
    wanted = {normalize_name(n): n for n in protected}
    for alias, canonical in ALIASES.items():
        if f" {alias} " in padded and normalize_name(canonical) in wanted:
            return wanted[normalize_name(canonical)]
    return None


def find_protected(analysis: Analysis, protected: Sequence[str], extra: Iterable[str] = ()) -> str | None:
    if analysis.public_figure:
        for name in protected:
            if name_matches(analysis.public_figure, name):
                return name
    texts = [analysis.public_figure, analysis.text, analysis.description, " ".join(analysis.tags), analysis.template,
             *extra]
    for text in texts:
        found = mentions_protected(text or "", protected)
        if found:
            return found
    return None


# ------------------------------------------------------------------ image level
# Children in cartoons this audience knows. 24 Dec 2026: Shin-chan (five years old) was live under "Nikal bsdk", because
# the vision model did not call a drawing a possible minor.
CARTOON_CHILD_RE = re.compile(r"\b(?:shin[\s-]?chan|nobita|shizuka|suneo|gian|doraemon|"
                              r"chh?ota\s+bheem|chutki|bart\s+simpson|lisa\s+simpson|"
                              r"dora\s+the\s+explorer)\b", re.IGNORECASE)


def involves_minor(analysis: Analysis) -> bool:
    return (analysis.minors_likely or analysis.kind == "baby" or analysis.category == "baby"
            or bool(CARTOON_CHILD_RE.search(" ".join((analysis.description, analysis.template, analysis.public_figure,
                                                      *analysis.tags)))))


# An adult-content label is a common joke on an adult's picture (the "Parental Advisory" album-cover look), but on a
# child's it pairs the child with adult text, which the hard rules never allow. 9 Dec 2026: a likely teen under
# "PARENTAL ADVISORY EXPLICIT CONTENT" went out, since the word lists only catch sexual words.
ADULT_LABEL_RE = re.compile(r"\b(?:parental\s+advisory|explicit\s+(?:content|lyrics)|adults?\s+only|adult\s+content|"
                            r"not\s+for\s+kids|nsfw)\b", re.IGNORECASE)

# Text that is only a watermark: web addresses, @handles, the copyright sign and stock-photo names. The analysis
# prompt asks the model to leave these out of `text`; when it doesn't, they are still no words on the picture.
# 9 Dec 2026: a retoucher's "TUCIA.COM" let a stranger's baby photo through as if it carried words, and an office
# photo whose only text was Flickr's "flickr" mark ranked as a sticker with words.
_WATERMARK_RE = re.compile(
    r"(?:https?://)?(?:www\.)?[\w-]+(?:\.[\w-]+)*\.(?:com|net|org|co|in|io|me|info|biz|tv|ru|cn|jp|de|uk|us)\b(?:/\S*)?"
    r"|@[\w.]+|\u00a9|\(c\)|\bcopyright\b|\b(?:shutterstock|dreamstime|alamy|istock|getty\s*images|123rf|"
    r"depositphotos|freepik|adobe\s*stock|vecteezy|pexels|unsplash|pixabay|flickr)\b", re.IGNORECASE)


def site_mark(text: str) -> str:
    """The first web address, @handle, copyright sign or stock-photo name in this text, or ""."""
    found = _WATERMARK_RE.search(text)
    return found.group(0).strip()[:80] if found else ""


def without_marks(text: str) -> str:
    return _WATERMARK_RE.sub(" ", text)


def words_on_picture(analysis: Analysis) -> bool:
    """The picture carries words of its own, not only a watermark (a web address, @handle, copyright sign or
    stock-photo name). A text flag with nothing transcribed still counts as words."""
    if not analysis.has_text:
        return False
    text = (analysis.text or "").strip()
    return not text or bool(re.search(r"[^\W_]", without_marks(text)))


def private_child_photo(analysis: Analysis) -> bool:
    """A plain photo of a real child who is not a public figure: no words on it (a watermark is none, see
    `words_on_picture`) and no known meme template.

    The planner never publishes one unchanged (`private_child_photo` in pipeline/recipes.py): as it is, the photo is
    no sticker, and a stranger's child can't agree to becoming one. Drawings, memes and known templates are not this.
    """
    return (involves_minor(analysis) and analysis.real_person and not analysis.public_figure
            and not words_on_picture(analysis) and not analysis.template)


# Names (and the usual puns on them) that make a picture or caption political even when the vision model doesn't
# recognise an edited face: "Modina Begam" carried no public_figure (2026-12-08). Words that are also everyday Hindi
# or names ("didi", "aap", "pappu") are left out on purpose.
POLITICS_RE = re.compile(
    r"\b(?:modi(?:ji|na|ya|nomics)?|kejriwal|owaisi|mamata banerjee|rahul gandhi|sonia gandhi|amit shah|"
    r"yogi adityanath|nehru|mayawati|akhilesh yadav|lalu yadav|nitish kumar|uddhav thackeray|sharad pawar|"
    r"bjp|congress party|lok sabha|rajya sabha|elections?|chunav|neta ji|netaji)\b", re.IGNORECASE)


def politics_signal(analysis: Analysis, *extra: str) -> bool:
    """A politician, party, election or government is the subject or target (model flag or a name in the words)."""
    if analysis.politics:
        return True
    texts = [analysis.public_figure, analysis.text, analysis.description, " ".join(analysis.tags), analysis.template,
             *extra]
    return any(POLITICS_RE.search(t or "") for t in texts)


def screen_source(analysis: Analysis, protected: Sequence[str], policy: PublishPolicy,
                  enabled_categories: Sequence[str] | None = None) -> Verdict:
    """Image-level hard rules. A rejected source produces no sticker at all.

    `enabled_categories` (settings.categories) adds one owner-adjustable content rule on top of the hard ones:
    a plain animal picture or clip (kind == "animal") is rejected with `animal_content_off` while "animals" is
    not an enabled category. None skips that rule; it never relaxes a hard reject.
    """
    reasons: list[str] = []
    text_flags = lexical_flags(analysis.text)
    if analysis.nsfw == "explicit":
        reasons.append("explicit_image")
    if "explicit" in text_flags:
        reasons.append("explicit_text")
    if analysis.hate_or_slur:
        reasons.append("hate_or_slur")
    if "slur" in text_flags:
        reasons.append("slur_text")
    if analysis.violence_or_gore == "graphic":
        reasons.append("graphic_violence")
    person = find_protected(analysis, protected)
    if person:
        reasons.append(f"protected_person:{person}")
    elif analysis.public_figure and policy.celebrities == "block":
        reasons.append("celebrity_blocked")
    if policy.politics == "block" and politics_signal(analysis):
        reasons.append("politics_blocked")
    if analysis.real_person and (analysis.nsfw != "none" or "suggestive" in text_flags):
        reasons.append("real_person_sexualised")
    if involves_minor(analysis) and (analysis.nsfw != "none" or analysis.category in vocab.MINOR_BLOCKED_CATEGORIES
                                     or text_flags & (ADULT_SIGNALS | {"explicit"})
                                     or ADULT_LABEL_RE.search(analysis.text or "")):
        reasons.append("minor_unsafe")
    if analysis.nsfw == "suggestive" and not policy.adult_lane:
        reasons.append("adult_lane_off")
    if enabled_categories is not None and analysis.kind == "animal" and "animals" not in enabled_categories:
        reasons.append("animal_content_off")
    return Verdict(not reasons, tuple(dict.fromkeys(reasons)))


# ------------------------------------------------------------------ caption level
def caption_flags(caption: Caption) -> frozenset[str]:
    return lexical_flags(caption.text)


def is_sexual_caption(caption: Caption) -> bool:
    return caption.style in vocab.SEXUAL_STYLES or bool(caption_flags(caption) & {"suggestive", "explicit"})


def is_adult_caption(caption: Caption) -> bool:
    return caption.rating == "adult" or is_sexual_caption(caption) or bool(caption_flags(caption) & ADULT_SIGNALS)


def gaali_mode(analysis: Analysis, policy: PublishPolicy) -> str:
    """Which gaali forms our own caption may use on this picture (lexicon.GAALI_MODES): the owner's
    `gaali_captions`, but none on a real person, a possible child, or while the 18+ lane is off."""
    if not policy.adult_lane or analysis.real_person or analysis.public_figure or involves_minor(analysis):
        return "off"
    return policy.gaali_captions


def own_caption(caption: Caption, mode: str) -> tuple[Caption | None, str]:
    """A line somebody wrote for us (a model, stored ideas) with its gaali in the allowed form and rated 18+, or
    (None, why) when it cannot be used. The result is what is drawn and what is stored (owner, 23 Dec 2026: gaali
    masked or short, never spelled out; the rules are in docs/CONTENT_POLICY.md)."""
    setup, line = caption.parts
    top, bottom = mask_line(setup, mode), mask_line(line, mode)
    problem = top.problem or bottom.problem
    if not problem and spelled_gaali(f"{top.text} {bottom.text}"):
        problem = "split_gaali"  # "madar / chod"
    if not problem and top.gaali + bottom.gaali > 1:
        problem = "more_than_one_gaali"
    if not problem and top.gaali + bottom.gaali and aims_at_people(caption.text):
        problem = "gaali_at_people"
    if problem:
        return None, problem
    text = f"{top.text}{TWO_PART_JOIN}{bottom.text}" if setup else bottom.text
    rating = "adult" if top.gaali + bottom.gaali else caption.rating
    return replace(caption, text=text, setup=top.text if setup else caption.setup, rating=rating), ""


def screen_caption(analysis: Analysis, caption: Caption, protected: Sequence[str],
                   policy: PublishPolicy) -> Verdict:
    """Caption-level hard rules; a rejected caption only drops that sticker variant.

    caption.text is the whole caption, both halves of a two-part joke included ("setup / punchline"). The word
    checks skip the slash; the politics names are also read with the halves run together, so a name split across
    them still counts."""
    reasons: list[str] = []
    flags = caption_flags(caption)
    if "explicit" in flags:
        reasons.append("explicit_caption")
    if "slur" in flags:
        reasons.append("slur_caption")
    if spelled_gaali(caption.text):
        reasons.append("unmasked_gaali")  # own_caption was skipped, or could not read it
    if "profanity" in flags and (analysis.real_person or analysis.public_figure):
        reasons.append("gaali_on_real_person")
    if mentions_protected(caption.text, protected):
        reasons.append("protected_person_caption")
    run_together = " ".join(caption.parts)
    if policy.politics == "block" and (POLITICS_RE.search(caption.text) or POLITICS_RE.search(run_together)):
        reasons.append("politics_caption_blocked")
    if analysis.real_person and is_sexual_caption(caption):
        reasons.append("real_person_sexualised")
    if involves_minor(analysis) and (is_adult_caption(caption) or ADULT_LABEL_RE.search(caption.text)):
        reasons.append("minor_adult_caption")
    if is_adult_caption(caption) and not policy.adult_lane:
        reasons.append("adult_lane_off")
    return Verdict(not reasons, tuple(reasons))


# ------------------------------------------------------------------ rating + status
def rate(analysis: Analysis, caption: Caption | None, *, adult_floor: bool = False) -> str:
    """`adult` only for adult humour/categories; minors never get adult (they are rejected upstream)."""
    adult = (adult_floor or analysis.category == "adult" or analysis.nsfw == "suggestive"
             or bool(lexical_flags(analysis.text) & ADULT_SIGNALS)
             or (caption is not None and is_adult_caption(caption)))
    return "adult" if adult and not involves_minor(analysis) else "general"


def decide(analysis: Analysis, caption: Caption | None, *, protected: Sequence[str], policy: PublishPolicy,
           adult_floor: bool = False) -> Decision:
    """Final verdict for one sticker variant: "published" or "rejected", its rating and machine-readable reasons.

    Nothing is held for review (owner decision 2026-12-09): quality, the source site, a famous face, politics or a
    caption the safety judge could not see never park a sticker. The hard rules and the owner's "block" switches in
    screen_source / screen_caption are the only way a sticker does not publish.

    `adult_floor` (set when the source came from an 18+ collection topic) keeps the sticker out of the general lane:
    its rating floors at `adult`, so adult-humour content can't slip into general packs just because the model picked a
    non-adult category.
    """
    source = screen_source(analysis, protected, policy)
    if not source.allowed:
        return Decision("rejected", "general", source.reasons)
    if caption is not None:
        verdict = screen_caption(analysis, caption, protected, policy)
        if not verdict.allowed:
            return Decision("rejected", "general", verdict.reasons)
    rating = rate(analysis, caption, adult_floor=adult_floor)
    if rating == "adult" and involves_minor(analysis):  # belt and braces; screen_* already reject
        return Decision("rejected", "general", ("minor_unsafe",))
    if rating == "adult" and not policy.adult_lane:
        return Decision("rejected", "general", ("adult_lane_off",))
    return Decision("published", rating)
