"""What may be drawn by the image model, and what a drawn picture must pass (pure; pipeline/art.py does the work).

Two kinds of picture (owner, 9 and 10 Dec 2026; both off until settings.art switches them on):
- a restyle: a collected picture with a clear feeling that was kept back as a poor sticker is redrawn as sticker art;
- a trend picture: an invented object or character reacting to what is in the news or on the calendar.

The rules are code, not only words in a prompt:
- A picture leaves for the image model only when nothing suggests a real person, a child, anything sexual, the 18+
  lane, politics, a film, a known character, a brand, or a watermark or credit (`restyle_problem`).
- A trend about a death, a victim, a court case, religion, politics or somebody's private life is skipped, and so is
  one whose title names a person (`trend_problem`). Its own words never reach the image model: it only picks one of
  the TOPICS below.
- A prompt is a fixed template with a feeling and a subject from the lists in this file. It is still read against the
  word lists and the protected people before it is sent (`prompt_problem`), and it never asks for text: captions are
  drawn by our own renderer.
- A drawn picture is a new source (collector `worker-art`). It goes through prescreen, the picture analysis, the hard
  rules, the sticker check and the judge like a collected one, so nothing is published while the analysis cannot run.
  `finished_problem` then drops one that shows a person, a child or words after all, and `strict` keeps it out of
  the 18+ lane.
"""
from __future__ import annotations

import hashlib
import re
from collections.abc import Collection, Iterable, Mapping, Sequence
from dataclasses import dataclass, replace
from datetime import datetime, timedelta
from typing import Any

from .. import vocab
from ..analysis import Analysis
from ..lexicon import lexical_flags
from ..policy import ADULT_LABEL_RE, POLITICS_RE, involves_minor, mentions_protected
from ..settings import Settings
from ..store.base import Row
from ..textutil import tokens
from ..timeutil import parse_iso
from .taste import CHILD_WORDS as SEARCH_CHILD_WORDS
from .taste import DRAWN_COLLECTOR, names_person
from .trends import is_sensitive

COLLECTOR = DRAWN_COLLECTOR  # "worker-art"
SITE = "stickerdock"  # the credit of a picture we invented; a restyle keeps the credit of its original
AUTHOR = "StickerDock AI"
RESTYLE, TREND = "restyle", "trend"
TREND_LASTS = timedelta(hours=48)
RECIPES = {RESTYLE: "remake", TREND: "original"}  # stickers.recipe

# Only what our own collectors brought in. Never an upload: not a user's, not the owner's.
COLLECTORS = ("handnavigate", "harvest")
# Why a picture was kept back although its moment may be good (source_images.last_error). A comic strip, a text wall or
# a screenshot is not here: redrawing would not make it a sticker. Nor is a stock photo: it is sold, often watermarked.
RESTYLE_REASONS = ("not_a_sticker:low_sticker_score", "no_sticker:judge_cluttered",
                   "no_sticker:judge_subject_too_small", "no_sticker:judge_no_clear_feeling")
RESTYLE_KINDS = frozenset({"reaction", "scene", "cartoon", "meme", "other"})
RESTYLE_MIN_SCORE = 3  # the vision model's "3-4 weak"; below that there is no moment to save
ADULT_CATEGORIES = vocab.MINOR_BLOCKED_CATEGORIES  # adult, dark, relationship
FILM_CATEGORIES = frozenset({"movies", "old_movies"})

CHILD_WORDS = (SEARCH_CHILD_WORDS - {"school", "student", "students"}) | vocab.CHILD_SUBJECTS | {
    "teen", "teens", "teenager", "schoolkids", "boys", "girls", "bachche", "bachchi", "baccha"}
# Known characters, studios and brands. The analysis has no field for them, so the words it wrote are read.
KNOWN_RE = re.compile(
    r"\b(?:tom (?:and|&) jerry|shin ?chan|doraemon|nobita|pokemon|pikachu|mickey(?: mouse)?|minnie mouse|donald duck|"
    r"disney|pixar|marvel|avengers?|iron ?man|spider ?man|bat ?man|super ?man|joker|hulk|thanos|deadpool|shrek|"
    r"minions?|sponge ?bob|patrick star|simpsons?|homer simpson|bart simpson|scooby(?: doo)?|garfield|snoopy|"
    r"hello kitty|naruto|goku|dragon ball|one piece|anime|manga|ben ?10|peppa|winnie the pooh|frozen elsa|barbie|"
    r"chhota bheem|motu patlu|suppandi|chacha chaudhary|mr bean|harry potter|star wars|yoda|pepe(?: the frog)?|"
    r"wojak|ghibli|coca ?cola|pepsi|nike|adidas|netflix|amazon|flipkart|zomato|swiggy|google|facebook|instagram|"
    r"youtube|tiktok|jio|airtel|mcdonald'?s|starbucks|logo)\b", re.IGNORECASE)
ARTIST_RE = re.compile(r"\b(?:in|copying|imitating) the (?:\w+ ){0,3}style of\b|\bartwork by\b|\bdrawn by\b",
                       re.IGNORECASE)
# Somebody's mark on the picture. A redrawn picture would lose it, so the picture is skipped instead.
CREDIT_RE = re.compile(
    r"(?:https?://|www\.)\S+|\b[\w-]+\.(?:com|net|org|co|in|io|me|info|tv|ru|cn|jp|de|uk|us)\b|@\w[\w.]+|\u00a9|\(c\)|"
    r"\b(?:copyright|watermark(?:ed)?|signature|signed by|credits?|made by|created by|follow|shutterstock|dreamstime|"
    r"alamy|i ?stock|getty|123rf|depositphotos|freepik|adobe stock|vecteezy|pexels|unsplash|pixabay|flickr|"
    r"canva|pinterest)\b", re.IGNORECASE)
NO_DERIVATIVES_RE = re.compile(r"\bnd\b|no.?deriv", re.IGNORECASE)

# On top of trends.SENSITIVE (deaths, accidents, attacks). One of these words anywhere in a trend skips it.
_SKIP_WORDS = {
    "court_case": {"court", "case", "verdict", "bail", "arrest", "arrested", "arrests", "fir", "cbi", "ed", "nia",
                   "police", "jail", "prison", "petition", "lawsuit", "accused", "custody", "scam", "fraud",
                   "convicted", "sentenced", "judge", "tribunal", "chargesheet", "raid", "raids", "crime", "legal",
                   "banned", "ban"},
    "religion": {"religion", "religious", "temple", "mandir", "masjid", "mosque", "church", "gurudwara", "dargah",
                 "puja", "pooja", "aarti", "god", "goddess", "lord", "ram", "rama", "shiva", "shiv", "krishna",
                 "hanuman", "durga", "ganesh", "ganpati", "allah", "jesus", "hindu", "hindus", "muslim", "muslims",
                 "islam", "islamic", "christian", "christians", "sikh", "sikhs", "jain", "buddhist", "namaz",
                 "ramadan", "ramzan", "hajj", "kumbh", "waqf", "saint", "baba", "swami", "ekadashi", "vrat",
                 "shivratri", "shivaratri", "navami", "jayanti", "panchang", "darshan", "yatra"},
    "politics": {"election", "elections", "poll", "polls", "vote", "votes", "voting", "voter", "voters", "minister",
                 "ministers", "cm", "pm", "mla", "mlas", "mp", "mps", "party", "parliament", "assembly", "sabha",
                 "government", "govt", "sarkar", "congress", "bjp", "aap", "tmc", "dmk", "aiadmk", "sena", "bill",
                 "protest", "protests", "bandh", "manifesto", "governor", "president", "army", "border", "pakistan",
                 "china", "kashmir", "reservation", "caste"},
    "private_harm": {"divorce", "divorced", "leaked", "leak", "mms", "affair", "hospital", "hospitalised",
                     "hospitalized", "cancer", "stroke", "injury", "critical", "disease", "virus", "outbreak",
                     "harassment", "abuse", "abused", "molested", "kidnapped", "stabbed", "fire", "landslide",
                     "evacuated", "rescue", "layoff", "layoffs", "evicted", "controversy", "slammed", "trolled"},
}
SKIP_WORDS = {word: why for why, words in _SKIP_WORDS.items() for word in words}
# Hindi headlines are read for these stems; a Hindi trend otherwise matches no topic and is skipped anyway.
SKIP_STEMS = ("मौत", "निधन", "हत्या", "हादस", "दुर्घटना", "कोर्ट", "अदालत", "गिरफ्तार", "पुलिस", "चुनाव", "मंत्री",
              "मंदिर", "मस्जिद", "बलात्कार", "धर्म", "पूजा", "हमल", "घायल")


@dataclass(frozen=True)
class Subject:
    key: str
    prompt: str


@dataclass(frozen=True)
class Topic:
    label: str                       # the caption writer's trend title and part of the source's topic hint
    subjects: tuple[Subject, ...]
    words: frozenset[str] = frozenset()  # a trend holding one of these is about this topic


FACE = "with a big expressive cartoon face, thin arms and legs"


def _things(**things: str) -> tuple[Subject, ...]:
    return tuple(Subject(key.replace("_", " "), f"{prompt} {FACE}") for key, prompt in things.items())


CRICKET = Topic("cricket match", _things(
    cricket_ball="a shiny red leather cricket ball", cricket_bat="a wooden cricket bat",
    stumps="three wooden cricket stumps standing together", old_radio="an old radio listening to a match"),
    frozenset({"cricket", "ipl", "wpl", "odi", "t20", "t20i", "t20is", "bcci", "innings", "wicket", "wickets",
               "batting", "bowling", "ranji", "cricketer"}))
EXAMS = Topic("exam result", _things(
    exam_paper="a crumpled exam paper", pen="a blue ball pen", books="a tall wobbling stack of books",
    alarm_clock="a ringing red alarm clock"),
    frozenset({"exam", "exams", "result", "results", "neet", "jee", "cbse", "ssc", "upsc", "ctet", "marks", "marksheet",
               "cutoff", "syllabus", "admit"}))
MONEY = Topic("salary day", _things(
    wallet="an empty brown leather wallet", coin="a round gold coin", calculator="a grey desk calculator",
    bill="a very long paper shopping bill"),
    frozenset({"salary", "price", "prices", "gold", "petrol", "diesel", "sensex", "nifty", "gst", "rupee", "bonus",
               "sale", "offer", "offers", "discount"}))
RAIN = Topic("rain and chai", _things(
    umbrella="a bright blue umbrella", cloud="a dark grey rain cloud", chai_glass="a small steaming glass of chai",
    pakora="a golden fried pakora"),
    frozenset({"rain", "rains", "rainfall", "monsoon", "barish", "baarish"}))
WINTER = Topic("winter morning", _things(
    quilt="a folded thick winter quilt", woollen_cap="a striped woollen cap",
    chai_glass="a small steaming glass of chai", geyser="a white bathroom water heater"),
    frozenset({"winter", "cold", "fog", "snow", "snowfall", "thand", "coldwave"}))
SUMMER = Topic("garmi", _things(
    sun="a blazing yellow sun", mango="a ripe yellow mango", table_fan="a small table fan",
    ice_lolly="a half melted ice lolly"),
    frozenset({"heatwave", "heat", "summer", "garmi", "temperature"}))
FILMS = Topic("movie night", _things(
    popcorn="a red and white striped bucket of popcorn", cinema_ticket="a torn paper cinema ticket",
    glasses="a pair of 3D cinema glasses", sofa="a comfy green sofa"),
    frozenset({"movie", "movies", "film", "films", "trailer", "teaser", "ott", "cinema", "theatre", "episode", "season",
               "series"}))
MUSIC = Topic("music full volume", _things(
    headphones="a pair of large headphones", speaker="a black loudspeaker", microphone="a silver stage microphone"),
    frozenset({"song", "songs", "album", "music", "concert", "singer"}))
PHONES = Topic("phone and wifi", _things(
    phone="a smartphone with a cracked screen", router="a white wifi router", charger="a tangled phone charger",
    battery="an almost empty battery"),
    frozenset({"phone", "smartphone", "smartphones", "5g", "wifi", "outage", "app", "laptop", "ai", "recharge"}))
FOOTBALL = Topic("football match", _things(
    football="a black and white football", whistle="a yellow referee whistle", boot="a muddy football boot"),
    frozenset({"football", "fifa", "laliga", "uefa", "fc", "goal", "goals"}))
TRAVEL = Topic("chutti plan", _things(
    suitcase="an overstuffed travel suitcase", train="a small blue train engine", calendar="a wall calendar"),
    frozenset({"holiday", "holidays", "train", "trains", "irctc", "flight", "flights", "vacation", "traffic"}))
TOPICS = (CRICKET, FOOTBALL, EXAMS, FILMS, MUSIC, RAIN, WINTER, SUMMER, MONEY, PHONES, TRAVEL)

# occasions.py ids. A festival is shown through its food, lights and colours, never its worship. Maha Shivaratri and
# Ram Navami are left out: there is nothing to them but worship.
OCCASION_ART: dict[str, Topic] = {
    "monday": Topic("monday mood", _things(
        alarm_clock="a ringing red alarm clock", coffee_mug="a chipped office coffee mug",
        office_chair="a worn out office chair", pillow="a soft white pillow")),
    "salary-day": MONEY,
    "new-year": Topic("new year", _things(
        firework="a sparkling firework rocket", party_hat="a pointed party hat", calendar="a brand new wall calendar",
        gym_dumbbell="a dusty gym dumbbell")),
    "wedding-season": Topic("shaadi season", _things(
        dhol="a decorated dhol drum", gulab_jamun="a syrupy gulab jamun in a small bowl", gift_box="a wrapped gift box",
        invitation="an ornate wedding invitation card")),
    "republic-day": Topic("republic day chutti", _things(
        jalebi="a plate of orange jalebi", pillow="a soft white pillow", remote="a television remote")),
    "valentines": Topic("valentine single", _things(
        rose="a single red rose", chocolate_box="a half empty box of chocolates",
        teddy="a plain brown teddy bear toy")),
    "exam-season": EXAMS,
    "results": EXAMS,
    "summer-heat": SUMMER,
    "monsoon": RAIN,
    "eid-ul-fitr": Topic("eid dawat", _things(
        biryani="a steaming pot of biryani", sevai="a bowl of sweet sevai")),
    "holi": Topic("holi hai", _things(
        water_balloon="a wobbly pink water balloon", pichkari="a bright green toy water gun",
        gujiya="a golden sweet gujiya covered in colour powder")),
    "ipl": CRICKET,
    "diwali": Topic("diwali", _things(
        diya="a glowing clay oil lamp", laddoo="an orange laddoo", broom="a tired cleaning broom",
        light_string="a tangled string of fairy lights")),
}

# Feelings the image model is asked for, and the mood words (English and Hinglish) that mean each.
FEELINGS: dict[str, tuple[str, frozenset[str]]] = {
    "laughing": ("laughing out loud with eyes squeezed shut",
                 frozenset({"funny", "laughing", "laugh", "amused", "hasi", "hilarious", "playful"})),
    "happy": ("beaming with joy and throwing both arms up",
              frozenset({"happy", "khush", "joyful", "excited", "josh", "celebration", "celebrating", "proud",
                         "party"})),
    "shocked": ("wide-eyed with shock, jaw dropped",
                frozenset({"shocked", "shock", "surprised", "surprise", "hairan", "stunned", "disbelief"})),
    "angry": ("furious, with steam puffing out",
              frozenset({"angry", "gussa", "annoyed", "irritated", "frustrated", "frustration", "rage"})),
    "crying": ("crying big comic tears",
               frozenset({"sad", "udaas", "crying", "disappointed", "heartbroken", "upset", "rona"})),
    "nervous": ("sweating with nerves and biting its lip",
                frozenset({"nervous", "scared", "anxious", "worried", "tension", "awkward", "embarrassed", "panic"})),
    "sleepy": ("yawning and half asleep",
               frozenset({"tired", "sleepy", "bored", "exhausted", "lazy", "thaka", "neend"})),
    "smirking": ("smirking with one eyebrow raised",
                 frozenset({"sarcastic", "taana", "smug", "savage", "mischievous", "sly", "confident", "attitude"})),
    "confused": ("scratching its head, completely confused",
                 frozenset({"confused", "confusion", "thinking", "puzzled", "doubt"})),
    "unimpressed": ("standing with folded arms, completely unimpressed",
                    frozenset({"unimpressed", "judging", "deadpan", "done", "disgusted", "eyeroll", "suspicious"})),
}

LOOK = ("flat bright colours, bold thick black outline all around it, simple rounded shapes, exaggerated expression "
        "that reads at thumbnail size, one single subject, centred, completely inside the frame, on a pure plain white "
        "background, family friendly, wordless picture with no text, no letters and no numbers")
ORIGINAL = "an original invented design that looks like no real person and no known character"


def restyle_prompt(feeling: str) -> str:
    return (f"Redraw the main subject of image 0 as cartoon sticker art, {FEELINGS[feeling][0]}. Keep its pose and "
            f"gesture and leave out everything behind it. Make it {ORIGINAL}. {LOOK}.")


def trend_prompt(subject: Subject, feeling: str) -> str:
    return f"Cartoon sticker art of {subject.prompt}, {FEELINGS[feeling][0]}. It is {ORIGINAL}. {LOOK}."


# ------------------------------------------------------------------ word checks
def text_problem(text: str, protected: Sequence[str]) -> str:
    """Why words about a picture (or a prompt) rule drawing out, or ""."""
    if not text.strip():
        return ""
    if lexical_flags(text) or ADULT_LABEL_RE.search(text):
        return "flagged_words"
    if mentions_protected(text, protected):
        return "protected_person"
    if POLITICS_RE.search(text):
        return "politics"
    if set(tokens(text)) & CHILD_WORDS or any(f" {phrase} " in f" {' '.join(tokens(text))} "
                                              for phrase in vocab.CHILD_SUBJECTS if " " in phrase):
        return "child"
    if KNOWN_RE.search(text) or ARTIST_RE.search(text):
        return "known_character_or_brand"
    return ""


def prompt_problem(prompt: str, protected: Sequence[str]) -> str:
    """The last look at a prompt before it is sent. The templates pass; a changed one that names a person, a brand, an
    artist or a child, or carries a listed word, is refused."""
    return text_problem(prompt, protected) or ("names_person" if names_person(prompt) else "")


def _strings(values: Iterable[Any]) -> str:
    return " . ".join(v for v in values if isinstance(v, str) and v.strip())


def _metadata(row: Row) -> Mapping[str, Any]:
    stored = row.get("analysis")
    found = stored.get("metadata") if isinstance(stored, dict) else None
    return found if isinstance(found, dict) else {}


def feeling_of(analysis: Analysis) -> str:
    """The FEELINGS key the picture's mood names, else its tags, or ""."""
    for source in (analysis.mood, analysis.tags):
        words = {word for value in source for word in tokens(value)}
        for key, (_, names) in FEELINGS.items():
            if words & names or key in words:
                return key
    return ""


# ------------------------------------------------------------------ restyle
def restyle_problem(row: Row, analysis: Analysis, protected: Sequence[str], *, adult_topic: bool) -> str:
    """Why this collected picture is never sent to the image model, or "" when it may be redrawn.

    `analysis` is the merged reading (create.generation_analysis), so the stricter of the two safety opinions counts.
    Any real person rules a picture out, not only a famous one: the model cannot say who could recognise them."""
    if str(row.get("collector") or "").strip().lower() not in COLLECTORS:
        return "not_a_collected_picture"
    if int(row.get("frames") or 1) > 1 or str(row.get("mime") or "").startswith("video/"):
        return "moving_picture"
    if analysis.real_person or analysis.public_figure:
        return "real_person"
    if involves_minor(analysis):
        return "possible_child"
    if analysis.nsfw != "none":
        return "nsfw"
    if adult_topic or analysis.category in ADULT_CATEGORIES:
        return "adult_lane"
    if analysis.politics or analysis.hate_or_slur or analysis.violence_or_gore != "none":
        return "unsafe_subject"
    if analysis.kind not in RESTYLE_KINDS:
        return "kind"
    meta = _metadata(row)
    if (analysis.category in FILM_CATEGORIES or analysis.template or meta.get("template") or meta.get("film")
            or meta.get("dialogue")):
        return "film_or_template"
    if analysis.has_text or str(meta.get("text") or "").strip():
        return "has_words"
    described = _strings([analysis.description, analysis.topic, *analysis.tags, *analysis.mood, meta.get("description"),
                          *(meta.get("subject") or ()), *(meta.get("search_words") or ()), row.get("topic_hint")])
    problem = text_problem(described, protected)
    if problem:
        return problem
    if names_person(described):
        return "names_person"
    if row.get("ocr_text") is None:
        return "watermark_unchecked"
    if CREDIT_RE.search(_strings([row.get("ocr_text"), analysis.text, analysis.description, meta.get("description")])):
        return "watermark_or_credit"
    if not (row.get("source_url") or row.get("page_url")):
        return "no_credit"
    if NO_DERIVATIVES_RE.search(str(row.get("license") or "")):
        return "licence_forbids_changes"
    if analysis.sticker_score < RESTYLE_MIN_SCORE or not feeling_of(analysis):
        return "no_clear_moment"
    return ""


# Reasons that come from this machine, not from the picture: another run may clear them, so they are not remembered.
PASSING_REASONS = frozenset({"watermark_unchecked"})


# ------------------------------------------------------------------ trends and occasions
def _trend_text(row: Row) -> str:
    return _strings([row.get("title"), row.get("summary"), *(row.get("keywords") or ())])


def trend_problem(row: Row, protected: Sequence[str]) -> str:
    """Why nothing is drawn for this trend, or ""."""
    text = _trend_text(row)
    if is_sensitive(text):
        return "tragedy"
    if any(stem in text for stem in SKIP_STEMS):
        return "hindi_headline"
    skipped = sorted(SKIP_WORDS[word] for word in set(tokens(text)) if word in SKIP_WORDS)
    if skipped:
        return skipped[0]
    title = str(row.get("title") or "")
    if names_person(title):
        return "names_person"
    problem = text_problem(text, protected)
    # A brand or a series in a headline is fine: only the topic is drawn, never the headline's words.
    return "" if problem == "known_character_or_brand" else problem


def topic_of(row: Row) -> Topic | None:
    """The TOPICS entry this trend is about; words in its title count double. None when it fits none."""
    title, rest = set(tokens(str(row.get("title") or ""))), set(tokens(_trend_text(row)))
    scored = [(2 * len(title & topic.words) + len(rest & topic.words), topic) for topic in TOPICS]
    best = max(scored, key=lambda item: item[0])
    return best[1] if best[0] else None


@dataclass(frozen=True)
class Idea:
    label: str
    subject: Subject
    feeling: str
    trend_id: str = ""
    occasion: str = ""

    @property
    def hint(self) -> str:
        """source_images.topic_hint: what the picture analysis is told, and how a repeat is noticed."""
        return f"{self.label} {self.subject.key} {self.feeling}"

    @property
    def prompt(self) -> str:
        return trend_prompt(self.subject, self.feeling)


def seed_of(*parts: str) -> int:
    return int(hashlib.sha256("|".join(parts).encode()).hexdigest()[:8], 16) & 0x7FFFFFFF


def pick_idea(topic: Topic, made: Collection[str], day: str, *, trend_id: str = "", occasion: str = "") -> Idea | None:
    """The topic's next subject and feeling not drawn yet, in an order that changes by day. None when all are."""
    ideas = [Idea(topic.label, subject, feeling, trend_id, occasion)
             for subject in topic.subjects for feeling in FEELINGS]
    ideas.sort(key=lambda idea: seed_of(day, idea.hint))
    return next((idea for idea in ideas if idea.hint not in made), None)


# ------------------------------------------------------------------ the drawn picture
def is_art(row: Row) -> bool:
    return str(row.get("collector") or "").strip().lower() == COLLECTOR


def art_of(row: Row) -> dict[str, Any]:
    """What pipeline/art.py stored with the picture (source_images.prescreen.art), {} for a collected one."""
    stored = row.get("prescreen")
    found = stored.get("art") if is_art(row) and isinstance(stored, dict) else None
    return found if isinstance(found, dict) else {}


def is_stale(row: Row, now: datetime) -> bool:
    """A picture for a trend or an occasion that waited longer than the moment lasts."""
    made = art_of(row)
    drawn = parse_iso(str(made.get("at") or ""))
    return made.get("kind") == TREND and drawn is not None and now - drawn > TREND_LASTS


def recipe_of(row: Row) -> str:
    return RECIPES.get(str(art_of(row).get("kind")), "original")


def strict(settings: Settings) -> Settings:
    """The settings a drawn picture is made with: no 18+ line, no public figure and no politics, whatever the owner's
    switches say for collected pictures."""
    return replace(settings, publish=replace(settings.publish, adult_lane=False, celebrities="block", politics="block"))


def finished_problem(analysis: Analysis, protected: Sequence[str]) -> str:
    """Why a drawn picture is dropped after its analysis, on top of policy.screen_source, or ""."""
    if analysis.real_person or analysis.public_figure:
        return "real_person"
    if involves_minor(analysis):
        return "possible_child"
    if analysis.nsfw != "none" or analysis.category in ADULT_CATEGORIES:
        return "not_general"
    if analysis.politics or analysis.hate_or_slur or analysis.violence_or_gore != "none":
        return "unsafe_subject"
    if analysis.has_text:
        return "model_wrote_words"
    return text_problem(_strings([analysis.description, analysis.template, *analysis.tags]), protected)
