package app.stickerdock.discover

import app.stickerdock.core.AutoTags
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.library.StickerItem
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/** What a caption is written in, as far as its letters and small words tell. */
enum class CaptionLanguage {
    HINDI, HINGLISH, ENGLISH;

    companion object {
        /** Small words that Hinglish lines nearly always carry and English ones never do. */
        private val HINGLISH_WORDS = setOf(
            "hai", "hain", "hu", "hoon", "tha", "thi", "ka", "ki", "ke", "ko", "se", "mein", "mera", "meri", "mere", "tera",
            "teri", "tere", "kya", "kyu", "kyun", "kab", "kaise", "nahi", "nahin", "mat", "bhai", "yaar", "yar", "arre", "bas",
            "aaj", "kal", "ab", "bhi", "toh", "ye", "yeh", "woh", "wo", "tum", "tu", "hum", "aap", "sab", "kuch", "kar", "karo",
            "gaya", "gayi", "raha", "rahi", "rahe", "accha", "acha", "haan", "chal", "chalo", "dekho", "paisa", "kaam", "ghar",
        )

        /** Null for a sticker without words. */
        fun of(caption: String?): CaptionLanguage? {
            if (caption.isNullOrBlank()) return null
            if (caption.any { it in '\u0900'..'\u097F' }) return HINDI
            val words = Tags.split(caption)
            return when {
                words.any { it in HINGLISH_WORDS } -> HINGLISH
                words.any { word -> word.any { it in 'a'..'z' } } -> ENGLISH
                else -> null
            }
        }
    }
}

/**
 * A sticker as the words that describe it, each with a weight: its tags (Discover's carry the mood too), category,
 * reaction, occasion and film, what is written on it, and what its emojis stand for. Spellings of one Hinglish word count as one ([Tags.fold]).
 * [spoken] is each word as it was written, for the line that names them.
 */
class StickerWords private constructor(
    val weights: Map<String, Double>,
    val spoken: Map<String, String>,
    val language: CaptionLanguage?,
    val animated: Boolean,
) {
    private val size = sqrt(weights.values.sumOf { it * it })

    /** 0 (nothing in common) to 1 (the same words); [rare] says how much a shared word counts. */
    fun likeness(other: StickerWords, rare: (String) -> Double = { 1.0 }): Double {
        fun length(words: StickerWords) = sqrt(words.weights.entries.sumOf { (word, weight) -> (weight * rare(word)).pow(2) })
        val shared = weights.entries.sumOf { (word, weight) -> weight * (other.weights[word] ?: 0.0) * rare(word).pow(2) }
        val both = length(this) * length(other)
        return if (both == 0.0) 0.0 else shared / both
    }

    fun shared(other: StickerWords): Int = weights.keys.count { it in other.weights }

    /** The weight of [word] in a sticker with few words is higher than in one tagged with everything. */
    fun share(word: String): Double = if (size == 0.0) 0.0 else (weights[word] ?: 0.0) / size

    companion object {
        private const val TAG = 1.0
        private const val CAPTION = 0.7
        private const val EMOJI = 0.4

        /** Words on many stickers that say nothing about taste (pack and file words, app names, filler). */
        private val NOISE = setOf(
            "sticker", "stickers", "whatsapp", "pack", "packs", "image", "img", "stk", "wa", "new", "the", "and", "for",
            "you", "with", "from", "this", "that", "are", "was", "not", "but", "hai", "ka", "ki", "ke", "se", "me", "na", "to",
            "ho", "indian", "text", "caption", "photo", "picture", "person", "man", "woman",
        )

        fun keyOf(word: String): String = Tags.fold(word).ifEmpty { word }

        fun of(sticker: RemoteSticker) = build(
            tags = (listOfNotNull(sticker.category, sticker.reaction, sticker.occasion, sticker.film) + sticker.tags).joinToString(","),
            caption = sticker.caption.orEmpty(),
            emojis = sticker.emojis.joinToString(","), animated = sticker.animated)

        fun of(sticker: StickerItem) = build(
            tags = sticker.tags, caption = "${AutoTags.displayName(sticker.label)} ${sticker.autoCaption} ${sticker.autoTags}",
            emojis = sticker.emojis, animated = sticker.kind == StickerKind.ANIMATED,
            line = AutoTags.displayName(sticker.label).ifBlank { sticker.autoCaption })

        private fun build(tags: String, caption: String, emojis: String, animated: Boolean, line: String = caption): StickerWords {
            val weights = LinkedHashMap<String, Double>()
            val spoken = LinkedHashMap<String, String>()
            fun add(words: List<String>, weight: Double) = words.forEach { word ->
                if (word.length < 3 || word in NOISE || word.none { it.isLetter() }) return@forEach
                val key = keyOf(word)
                if (key !in weights) spoken[key] = word
                weights[key] = maxOf(weights[key] ?: 0.0, weight)
            }
            add(Tags.split(tags), TAG)
            add(Tags.split(caption).map { word -> word.trim('!', '?', ':', '…', '“', '”') }, CAPTION)
            add(AutoTags.wordsForEmojis(emojis), EMOJI)
            return StickerWords(weights, spoken, CaptionLanguage.of(line), animated)
        }
    }
}

/**
 * Discover's "For you" row (owner, 9 Dec, TODO 13; better suggestions, 23 Dec). The taste comes from what the person
 * chose themselves: the moods picked on the first-run page, and the stickers they send, like and save.
 *
 * Everything is worked out on the phone. Discover is asked for its best stickers, the same request everybody's phone
 * makes ([POOL] rows), and this object orders them; no word, sticker or number about the person is sent. The row says
 * which words it used, so it is never a mystery why a sticker is there.
 */
object ForYou {
    /** Discover's best stickers to choose from, in one request that is the same for everyone. */
    const val POOL = 300

    /** Stickers the row shows. */
    const val SHOWN = 12

    /** Words the row names under its title. */
    const val NAMED = 3

    /** At most this many of the row from one category, while others are left to choose from. */
    const val PER_CATEGORY = 5

    const val DAY_MS = 24L * 60 * 60 * 1000

    // How much one choice says, for the newest of its kind; each step back in time counts a little less.
    private const val PICKED = 3.0
    private const val SENT = 3.0
    private const val LIKED = 2.0
    private const val SAVED = 1.0
    /** Every this many stickers back, a send, like or save counts half. */
    private const val HALF_AFTER = 10.0

    // What decides a place in the row. The words lead; the rest settles between stickers with similar words.
    private const val WORDS = 1.0
    private const val LANGUAGE = 0.2
    private const val MOTION = 0.15
    private const val DISCOVER_ORDER = 0.15
    private const val TODAY = 0.1
    /** What a sticker loses for being like one already chosen. */
    private const val SAMENESS = 0.6

    /** What the person did, newest first in each list. The caller never puts a vault sticker in here. */
    class Signals(
        val picks: List<String> = emptyList(),
        val sent: List<StickerItem> = emptyList(),
        val liked: List<StickerItem> = emptyList(),
        val saved: List<StickerItem> = emptyList(),
        /** Discover stickers liked without saving them. */
        val likedInDiscover: List<RemoteSticker> = emptyList(),
    )

    class Taste internal constructor(
        internal val words: Map<String, Double>,
        internal val spoken: Map<String, String>,
        internal val languages: Map<CaptionLanguage, Double>,
        /** The share of moving stickers in what they chose, or null when nothing is known. */
        internal val moving: Double?,
    ) {
        /** Without a single word there is no taste, and no row: "for you" built on nothing would be false. */
        val known get() = words.isNotEmpty()
    }

    class Row(val stickers: List<RemoteSticker>, val terms: List<String>)

    fun day(nowMillis: Long): Long = nowMillis / DAY_MS

    fun taste(signals: Signals): Taste {
        val words = LinkedHashMap<String, Double>()
        val spoken = LinkedHashMap<String, String>()
        val languages = LinkedHashMap<CaptionLanguage, Double>()
        var moving = 0.0
        var all = 0.0
        fun learn(chosen: List<StickerWords>, weight: Double) = chosen.forEachIndexed { index, sticker ->
            val counts = weight * 0.5.pow(index / HALF_AFTER)
            sticker.weights.keys.forEach { word ->
                words[word] = (words[word] ?: 0.0) + counts * sticker.share(word)
                sticker.spoken[word]?.let { if (word !in spoken) spoken[word] = it }
            }
            sticker.language?.let { languages[it] = (languages[it] ?: 0.0) + counts }
            if (sticker.animated) moving += counts
            all += counts
        }
        signals.picks.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().forEach { pick ->
            val key = StickerWords.keyOf(pick)
            words[key] = (words[key] ?: 0.0) + PICKED
            spoken[key] = pick
        }
        learn(signals.sent.map(StickerWords::of), SENT)
        learn(signals.liked.map(StickerWords::of), LIKED)
        learn(signals.likedInDiscover.map(StickerWords::of), LIKED)
        learn(signals.saved.map(StickerWords::of), SAVED)
        val written = languages.values.sum()
        return Taste(words, spoken, languages.mapValues { it.value / written }, if (all > 0) moving / all else null)
    }

    /** How telling a word is in [pool]: one on every other sticker says little, one on a few says a lot. */
    internal fun rarity(pool: List<StickerWords>): (String) -> Double {
        val seen = HashMap<String, Int>()
        pool.forEach { sticker -> sticker.weights.keys.forEach { seen[it] = (seen[it] ?: 0) + 1 } }
        return { word -> ln(1.0 + pool.size.toDouble() / (seen[word] ?: 1)) }
    }

    /**
     * The row: stickers from [pool] (Discover's order, best first) that share words with [taste], best match first,
     * each one a little different from those before it. Never one that is [owned] (saved, or saved and deleted), never
     * 18+ unless [includeAdult]. The same input gives the same row all [day]; the next day it moves on a little.
     */
    fun pick(pool: List<RemoteSticker>, taste: Taste, includeAdult: Boolean, day: Long, limit: Int = SHOWN,
             owned: (RemoteSticker) -> Boolean): Row {
        val offered = pool.filter { (includeAdult || it.rating.equals("general", ignoreCase = true)) && !owned(it) }.distinctBy { it.id }
        if (!taste.known || offered.isEmpty()) return Row(emptyList(), emptyList())
        val described = offered.map(StickerWords::of)
        val rare = rarity(described)
        val matches = described.map { words -> words.weights.keys.sumOf { (taste.words[it] ?: 0.0) * rare(it) * words.share(it) } }
        val best = matches.max()
        if (best <= 0.0) return Row(emptyList(), emptyList())
        val scores = offered.indices.map { i ->
            val moving = taste.moving
            WORDS * matches[i] / best +
                LANGUAGE * (described[i].language?.let { taste.languages[it] } ?: 0.0) +
                (if (moving == null) 0.0 else MOTION * if (offered[i].animated) moving else 1 - moving) +
                DISCOVER_ORDER * (1 - i.toDouble() / offered.size) +
                TODAY * chance(offered[i].id, day)
        }
        // Only what shares a word with the taste: a sticker that is merely popular is not "for you".
        val open = offered.indices.filter { matches[it] > 0.0 }.toMutableList()
        val chosen = mutableListOf<Int>()
        val perCategory = HashMap<String?, Int>()
        while (chosen.size < limit && open.isNotEmpty()) {
            val fresh = open.filter { (perCategory[offered[it].category] ?: 0) < PER_CATEGORY }.ifEmpty { open }
            val next = fresh.maxBy { i ->
                scores[i] - SAMENESS * (chosen.maxOfOrNull { described[it].likeness(described[i]) } ?: 0.0)
            }
            chosen += next
            open -= next
            // The same words again are the same joke, whatever the picture.
            open.removeAll { i -> described[i].likeness(described[next]) > 0.97 && sameLine(offered[i], offered[next]) }
            perCategory[offered[next].category] = (perCategory[offered[next].category] ?: 0) + 1
        }
        val reasons = HashMap<String, Double>()
        chosen.forEach { i -> described[i].weights.keys.forEach { word ->
            taste.words[word]?.let { reasons[word] = (reasons[word] ?: 0.0) + it * rare(word) * described[i].share(word) }
        } }
        val terms = reasons.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
            .mapNotNull { taste.spoken[it.key] }.take(NAMED)
        return Row(chosen.map { offered[it] }, terms)
    }

    private fun sameLine(a: RemoteSticker, b: RemoteSticker) =
        !a.caption.isNullOrBlank() && a.caption.trim().equals(b.caption?.trim(), ignoreCase = true)

    /** 0 to 1, always the same for one sticker on one day. */
    private fun chance(id: String, day: Long): Double {
        var hash = 1469598103934665603L xor day
        for (c in "$id|$day") hash = (hash xor c.code.toLong()) * 1099511628211L
        hash = hash xor (hash ushr 32)
        return (hash and 0xFFFF).toDouble() / 0xFFFF
    }
}

/**
 * "Your sticker twins" (owner, 23 Dec): the Discover stickers closest to the ones a person sends most. A sticker is
 * matched with a sticker, never a person with a person: nothing here knows that anybody else exists.
 */
object StickerTwins {
    /** Most used stickers looked at, and pairs shown. */
    const val SEEDS = 12
    const val SHOWN = 6

    /** Closest candidates need this much in common; below it "twin" would be a guess. */
    private const val CLOSE = 0.3
    private const val CLOSE_WITH_TWO_WORDS = 0.18

    data class Match(val mine: StickerItem, val twin: RemoteSticker)

    /**
     * One twin per sticker in [mine] (most used first): the closest of its [candidates], and each Discover sticker
     * only once. A sticker nothing comes close to has no pair. [owned] and 18+ work as in [ForYou.pick].
     */
    fun pairs(mine: List<StickerItem>, pool: List<RemoteSticker>, candidates: Map<String, List<RemoteSticker>>,
              includeAdult: Boolean, limit: Int = SHOWN, owned: (RemoteSticker) -> Boolean): List<Match> {
        val words = HashMap<String, StickerWords>()
        fun describe(sticker: RemoteSticker) = words.getOrPut(sticker.id) { StickerWords.of(sticker) }
        val rare = ForYou.rarity((pool + candidates.values.flatten()).distinctBy { it.id }.map(::describe))
        val taken = HashSet<String>()
        val out = mutableListOf<Match>()
        for (sticker in mine) {
            if (out.size == limit) break
            val own = StickerWords.of(sticker)
            val twin = (candidates[sticker.id] ?: pool).asSequence()
                .filter { it.id !in taken && it.id != sticker.originRef && it.sha256 != sticker.sha256 }
                .filter { includeAdult || it.rating.equals("general", ignoreCase = true) }
                .map { it to own.likeness(describe(it), rare) }
                .filter { (other, near) -> near >= CLOSE || (near >= CLOSE_WITH_TWO_WORDS && own.shared(describe(other)) >= 2) }
                // Equally close: the one that moves if this one does, then Discover's own order (the sort is stable).
                .sortedWith(compareByDescending<Pair<RemoteSticker, Double>> { it.second }
                    .thenByDescending { (other, _) -> other.animated == own.animated })
                .map { it.first }
                .firstOrNull { !owned(it) } ?: continue
            taken += twin.id
            out += Match(sticker, twin)
        }
        return out
    }
}
