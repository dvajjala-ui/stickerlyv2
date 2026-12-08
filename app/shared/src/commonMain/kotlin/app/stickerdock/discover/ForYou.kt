package app.stickerdock.discover

import app.stickerdock.core.Tags
import app.stickerdock.library.StickerItem

/**
 * Home's "For you" row (owner, 9 Dec, TODO 13): Discover stickers for what this person likes, with no tricks. The
 * taste comes only from what they chose themselves: the moods picked on the first-run page, then the search words
 * that keep coming back on the stickers they send. The row says which words it used, so nothing about it is hidden,
 * and only those words go to Discover's search, as a typed search would.
 */
object ForYou {
    /** Searches per refresh: a few words cover a taste, and each one is a request. */
    const val MAX_TERMS = 3

    /** Stickers the row shows. */
    const val SHOWN = 12

    /** A word has to be on this many recently sent stickers to count as taste rather than chance. */
    const val MIN_SENDS = 2

    /** Words on many stickers that say nothing about taste (pack and file words, app names, filler). */
    private val NOISE = setOf(
        "sticker", "stickers", "whatsapp", "pack", "packs", "image", "img", "stk", "wa", "new", "the", "and", "for",
        "you", "with", "from", "this", "that", "hai", "ka", "ki", "ke", "se", "me", "na", "to", "ho",
    )

    /**
     * Up to [MAX_TERMS] search words: the picked moods first, in the order picked, then the words most often found on
     * the recently sent stickers ([recent], newest first), ties going to the word sent most recently.
     */
    fun terms(picks: List<String>, recent: List<StickerItem>): List<String> {
        val chosen = picks.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().take(MAX_TERMS)
        if (chosen.size == MAX_TERMS) return chosen
        val counts = LinkedHashMap<String, Int>()   // first seen = most recently sent, which breaks ties
        recent.forEach { sticker ->
            Tags.split(sticker.tags).distinct()
                .filter { word -> word.length >= 3 && word !in NOISE && word.any { it.isLetter() } }
                .forEach { word -> counts[word] = (counts[word] ?: 0) + 1 }
        }
        val learned = counts.entries.filter { it.value >= MIN_SENDS && it.key !in chosen }
            .sortedByDescending { it.value }   // stable: equal counts keep their recency order
            .map { it.key }
        return (chosen + learned).take(MAX_TERMS)
    }

    /**
     * The row from one answer per term: taken in turns, so every word gets a place near the start; each sticker once;
     * none already in the library or deleted from it ([owned] holds their Discover ids); 18+ only when [includeAdult].
     */
    fun pick(answers: List<List<RemoteSticker>>, owned: Set<String>, includeAdult: Boolean, limit: Int = SHOWN): List<RemoteSticker> {
        val seen = HashSet<String>()
        val out = ArrayList<RemoteSticker>()
        val longest = answers.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (answer in answers) {
                val sticker = answer.getOrNull(i) ?: continue
                if (sticker.adult && !includeAdult) continue
                if (sticker.id in owned || !seen.add(sticker.id)) continue
                out += sticker
                if (out.size == limit) return out
            }
        }
        return out
    }
}
