package app.stickerdock.core

/**
 * "Fonts" for chat text: plain letters swapped for Unicode look-alikes (bold, script, double-struck, small caps,
 * circled…), so the styled message survives being pasted into WhatsApp. Sticker.ly 3.29 has this as its Fonts tab.
 * Characters a style has no look-alike for (Hindi, emoji, punctuation) pass through unchanged.
 */
object FancyText {
    data class Style(val name: String, val convert: (String) -> String)

    /** Maps A–Z, a–z and optionally 0–9 from the start of a Mathematical Alphanumeric block, with its holes. */
    private fun alphabet(upper: Int, lower: Int, digits: Int? = null, holes: Map<Char, Int> = emptyMap()): (String) -> String = { text ->
        buildString {
            for (c in text) {
                val cp = holes[c] ?: when (c) {
                    in 'A'..'Z' -> upper + (c - 'A')
                    in 'a'..'z' -> lower + (c - 'a')
                    in '0'..'9' -> digits?.let { it + (c - '0') }
                    else -> null
                }
                if (cp == null) append(c) else addCodePoint(cp)
            }
        }
    }

    private fun table(from: String, to: List<String>): (String) -> String = { text ->
        buildString { for (c in text) { val i = from.indexOf(c); append(if (i >= 0) to[i] else c.toString()) } }
    }

    private fun StringBuilder.addCodePoint(cp: Int): StringBuilder {
        if (cp < 0x10000) append(cp.toChar())
        else { val v = cp - 0x10000; append((0xD800 + (v shr 10)).toChar()); append((0xDC00 + (v and 0x3FF)).toChar()) }
        return this
    }

    private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
    private val smallCaps = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀsᴛᴜᴠᴡxʏᴢ".map { it.toString() }

    val styles: List<Style> = listOf(
        Style("Bold", alphabet(0x1D400, 0x1D41A, 0x1D7CE)),
        Style("Italic", alphabet(0x1D434, 0x1D44E, holes = mapOf('h' to 0x210E))),
        Style("Bold italic", alphabet(0x1D468, 0x1D482)),
        Style("Script", alphabet(0x1D4D0, 0x1D4EA)),  // the bold script block has no holes
        Style("Double", alphabet(0x1D538, 0x1D552, 0x1D7D8, holes = mapOf(
            'C' to 0x2102, 'H' to 0x210D, 'N' to 0x2115, 'P' to 0x2119, 'Q' to 0x211A, 'R' to 0x211D, 'Z' to 0x2124))),
        Style("Gothic", alphabet(0x1D56C, 0x1D586)),  // bold fraktur, also without holes
        Style("Sans bold", alphabet(0x1D5D4, 0x1D5EE, 0x1D7EC)),
        Style("Mono", alphabet(0x1D670, 0x1D68A, 0x1D7F6)),
        Style("Small caps", { t -> table(LETTERS, smallCaps)(t.lowercase()) }),
        Style("Circled", alphabet(0x24B6, 0x24D0, holes = mapOf('0' to 0x24EA) + ('1'..'9').associateWith { 0x2460 + (it - '1') })),
        Style("Boxed", { t -> alphabet(0x1F170, 0x1F170)(t) }),
        Style("Wide", { t -> buildString { for (c in t) if (c in '!'..'~') append((c.code + 0xFEE0).toChar()) else if (c == ' ') append('　') else append(c) } }),
    )

    fun all(text: String): List<Pair<String, String>> = styles.map { it.name to it.convert(text) }
}
