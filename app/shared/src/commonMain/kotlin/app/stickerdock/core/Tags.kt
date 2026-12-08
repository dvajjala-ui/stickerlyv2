package app.stickerdock.core

/** Normalizes labels, tags and emojis so search, WhatsApp emoji fields and sync agree. */
object Tags {
    const val MAX_LABEL = 80
    const val MAX_TAGS = 24
    const val MAX_TAG_LENGTH = 32

    fun cleanLabel(raw: String): String =
        raw.replace(Regex("\\.(webp|png|jpe?g|gif)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
            .replace(Regex("\\s+"), " ").trim().take(MAX_LABEL)

    /** Lowercase, split on separators, drop junk, dedupe, keep order. */
    fun normalize(raw: String): String = split(raw).joinToString(" ")

    fun split(raw: String): List<String> =
        raw.lowercase()
            .split(Regex("[\\s,;#|/]+"))
            .map { it.trim('.', '-', '_', '"', '\'', '(', ')', '[', ']') }
            .filter { it.length in 2..MAX_TAG_LENGTH && it.none { ch -> ch.code < 32 } && !isEmojiOnly(it) }
            .distinct()
            .take(MAX_TAGS)

    /** Terms for LIKE search; each must match somewhere. */
    fun searchPattern(query: String): String? {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return null
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        return "%$escaped%"
    }

    /**
     * Folds a word to a forgiving canonical form so Hinglish spellings and small typos still match: letters
     * and digits only, repeated letters collapsed (pyaar→pyar, sahiii→sahi) and a few transliteration pairs
     * unified (ph→f, w→v, x→ks, ck→k). Deliberately conservative — it must not merge genuinely different words.
     */
    fun fold(word: String): String {
        val b = StringBuilder()
        for (ch in word.lowercase()) {
            if (ch in 'a'..'z' || ch in '0'..'9') {
                if (b.isEmpty() || b.last() != ch) b.append(ch)
            }
        }
        var t = b.toString()
        for ((from, to) in foldPairs) if (t.contains(from)) t = t.replace(from, to)
        if (t.length <= 1) return t
        val c = StringBuilder()
        for (ch in t) if (c.isEmpty() || c.last() != ch) c.append(ch)
        return c.toString()
    }

    private val foldPairs = listOf("ph" to "f", "w" to "v", "x" to "ks", "ck" to "k")

    /**
     * A forgiving match, used only as a fallback when the strict LIKE search finds nothing: every word of
     * [query] must match some word of [haystack] by folded containment or a small typo (one edit, two for
     * longer words). Keeps "no results" from being a dead end for Hinglish spellings and fat-finger typos.
     */
    fun looseMatch(query: String, haystack: String): Boolean {
        val qs = foldedWords(query)
        if (qs.isEmpty()) return false
        val hs = foldedWords(haystack)
        if (hs.isEmpty()) return false
        return qs.all { q -> hs.any { h -> near(q, h) } }
    }

    private fun foldedWords(text: String): List<String> = split(text).map { fold(it) }.filter { it.isNotEmpty() }

    private fun near(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.length >= 3 && b.contains(a)) return true
        if (b.length >= 3 && a.contains(b)) return true
        if (a.length <= 3 || b.length <= 3) return false
        return withinEdits(a, b, if (maxOf(a.length, b.length) >= 6) 2 else 1)
    }

    /** Bounded Levenshtein: true when [a] and [b] are within [max] single-character edits. */
    private fun withinEdits(a: String, b: String, max: Int): Boolean {
        if (a.length - b.length > max || b.length - a.length > max) return false
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            var rowMin = curr[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
                if (curr[j] < rowMin) rowMin = curr[j]
            }
            if (rowMin > max) return false
            val tmp = prev; prev = curr; curr = tmp
        }
        return prev[b.length] <= max
    }

    // ---------- typo-tolerant search (phone check 8 Dec: "drma" found nothing although "drama" was there) ----------

    /** Words shorter than this must be typed right: one slip in "lol" or "sad" is a different word. */
    const val TYPO_MIN_LENGTH = 4

    /** Whether [query] has a word long enough for [typoRank] to forgive a slip in it. */
    fun typoCandidate(query: String): Boolean = plainWords(query).any { it.length >= TYPO_MIN_LENGTH }

    /**
     * How [query] matches [haystack] when one typing slip per word is forgiven. Every query word must be found:
     * 0 = each is there as typed (inside any word, so whole words and beginnings count), 1 = at least one needed
     * a slip forgiven, null = no match. A slip is one missing, extra or wrong letter, or two neighbours swapped,
     * and only words of [TYPO_MIN_LENGTH]+ letters get one; another Hinglish spelling of the same word
     * ([fold]: pyaar/pyar) counts as a slip too. The library lists rank-0 hits first.
     */
    fun typoRank(query: String, haystack: String): Int? {
        val wanted = plainWords(query)
        if (wanted.isEmpty()) return null
        val words = plainWords(haystack)
        if (words.isEmpty()) return null
        var rank = 0
        for (q in wanted) {
            if (words.any { it.contains(q) }) continue
            val folded = fold(q)
            val close = words.any { w -> (q.length >= TYPO_MIN_LENGTH && oneSlip(q, w)) || (folded.length >= 2 && folded == fold(w)) }
            if (!close) return null
            rank = 1
        }
        return rank
    }

    /** True when [a] and [b] differ by at most one missing, extra or wrong letter, or one swap of neighbours. */
    fun oneSlip(a: String, b: String): Boolean {
        val extra = a.length - b.length
        if (extra > 1 || extra < -1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        if (i == a.length && i == b.length) return true
        return when (extra) {
            1 -> a.substring(i + 1) == b.substring(i)
            -1 -> a.substring(i) == b.substring(i + 1)
            else -> a.substring(i + 1) == b.substring(i + 1) ||
                (i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.substring(i + 2) == b.substring(i + 2))
        }
    }

    /** Lowercase runs of letters and digits, in order (no length limits, unlike [split]). */
    private fun plainWords(text: String): List<String> {
        val words = mutableListOf<String>()
        val b = StringBuilder()
        for (ch in text.lowercase()) {
            if (ch.isLetterOrDigit()) b.append(ch)
            else if (b.isNotEmpty()) { words += b.toString(); b.clear() }
        }
        if (b.isNotEmpty()) words += b.toString()
        return words
    }

    // ---------- emoji ----------

    /** Extracts up to [max] emoji grapheme-ish clusters (base + modifiers/ZWJ sequences). */
    fun emojis(text: String, max: Int = StickerRules.MAX_EMOJIS): List<String> {
        val result = mutableListOf<String>()
        var i = 0
        while (i < text.length && result.size < max) {
            val cp = codePointAt(text, i)
            val width = if (cp > 0xffff) 2 else 1
            if (isEmojiBase(cp)) {
                val sb = StringBuilder(text.substring(i, i + width))
                var j = i + width
                while (j < text.length) {
                    val next = codePointAt(text, j)
                    val nw = if (next > 0xffff) 2 else 1
                    val joinsNext = next == 0x200d && j + 1 < text.length
                    if (next == 0xfe0f || next in 0x1f3fb..0x1f3ff || next == 0x20e3 || next in 0xe0020..0xe007f) {
                        sb.append(text, j, j + nw); j += nw
                    } else if (joinsNext) {
                        val after = codePointAt(text, j + 1)
                        val aw = if (after > 0xffff) 2 else 1
                        sb.append(text, j, j + 1 + aw); j += 1 + aw
                    } else if (isRegionalIndicator(cp) && isRegionalIndicator(next) && sb.length == width) {
                        sb.append(text, j, j + nw); j += nw
                    } else break
                }
                val emoji = sb.toString()
                if (emoji !in result) result += emoji
                i = j
            } else i += width
        }
        return result
    }

    /** WhatsApp wants 1–3 emojis per sticker; infer from text when the user gave none. */
    fun whatsAppEmojis(emojiField: String, label: String, tags: String): List<String> {
        val explicit = emojis(emojiField)
        if (explicit.isNotEmpty()) return explicit
        val fromText = emojis("$label $tags")
        if (fromText.isNotEmpty()) return fromText
        val words = split("$label $tags")
        val inferred = words.firstNotNullOfOrNull { word -> keywordEmoji.entries.firstOrNull { (k, _) -> word.startsWith(k) }?.value }
        return listOf(inferred ?: "😀")
    }

    private val keywordEmoji = linkedMapOf(
        "lol" to "😂", "haha" to "😂", "funny" to "😂", "hasi" to "😂", "laugh" to "😂", "rofl" to "🤣",
        "love" to "❤️", "pyar" to "❤️", "heart" to "❤️", "kiss" to "😘", "miss" to "🥺",
        "sad" to "😢", "cry" to "😭", "rona" to "😭", "dukh" to "😢", "sorry" to "🙏",
        "angry" to "😡", "gussa" to "😡", "mad" to "😠", "thank" to "🙏", "dhanyavad" to "🙏", "shukriya" to "🙏",
        "ok" to "👍", "yes" to "👍", "haan" to "👍", "done" to "👍", "no" to "🙅", "nahi" to "🙅",
        "wow" to "😮", "shock" to "😱", "omg" to "😱", "sleep" to "😴", "neend" to "😴", "tired" to "😩",
        "party" to "🎉", "birthday" to "🎂", "congrat" to "🎉", "cool" to "😎", "swag" to "😎",
        "think" to "🤔", "soch" to "🤔", "confus" to "😕", "facepalm" to "🤦", "bye" to "👋", "hello" to "👋",
        "hi" to "👋", "namaste" to "🙏", "morning" to "☀️", "night" to "🌙", "chai" to "☕", "food" to "🍲",
        "money" to "💰", "paisa" to "💰", "fire" to "🔥", "savage" to "🔥", "cute" to "🥰", "baby" to "👶",
        "dance" to "💃", "fight" to "🥊", "work" to "💼", "office" to "💼", "exam" to "📚", "study" to "📚",
    )

    private fun isEmojiOnly(s: String) = s.isNotEmpty() && emojis(s, 8).joinToString("").length == s.length

    private fun isRegionalIndicator(cp: Int) = cp in 0x1f1e6..0x1f1ff

    private fun isEmojiBase(cp: Int) = cp in 0x1f000..0x1faff || cp in 0x2600..0x27bf || cp in 0x2300..0x23ff ||
        cp in 0x2b00..0x2bff || cp == 0x00a9 || cp == 0x00ae || cp in 0x2190..0x21ff || cp == 0x203c ||
        cp == 0x2049 || cp in 0x3297..0x3299

    private fun codePointAt(s: String, i: Int): Int {
        val c = s[i]
        if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
            return 0x10000 + ((c.code - 0xd800) shl 10) + (s[i + 1].code - 0xdc00)
        }
        return c.code
    }
}
