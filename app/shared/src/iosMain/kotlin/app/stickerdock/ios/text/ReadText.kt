package app.stickerdock.ios.text

/** One line the phone read in a picture. Positions and [height] are fractions of the picture, from its top left. */
internal data class ReadLine(
    val text: String, val top: Double, val left: Double, val height: Double, val confidence: Double = 1.0,
)

/** [caption] names the sticker, [allText] makes it searchable (Android's AutoTagger.Reading, without image labels). */
internal data class StickerReading(val caption: String, val allText: String)

/** Turns raw text recognition into what the app stores or shows, by Android's rules. Each pass is one language's reading. */
internal object ReadText {
    /** Caption lines are usually 25 to 80 px on a 512 px sticker; watermarks 8 to 18 px (as on Android). */
    const val MIN_LINE_HEIGHT = 0.045

    /** Vision reports 0.3 for guesses, which are mostly texture on a sticker; 0.5 and 1.0 are real readings. */
    const val MIN_CONFIDENCE = 0.4

    private const val CHAT_LINE = 280
    private const val CHAT_LINES = 10

    fun sticker(passes: List<List<ReadLine>>): StickerReading {
        val texts = passes.map { lines ->
            ordered(lines.filter { it.height >= MIN_LINE_HEIGHT && it.confidence >= MIN_CONFIDENCE }).joinToString("\n") { it.text }
        }
        return StickerReading(
            caption = texts.maxByOrNull { t -> t.count { it.isLetter() } }.orEmpty(),
            allText = texts.filter { it.isNotBlank() }.distinct().joinToString("\n"),
        )
    }

    /** The chat's last lines, top to bottom, from the pass that read the most (Hindi letters count for more). */
    fun chatLines(passes: List<List<ReadLine>>): List<String> {
        val best = passes.maxByOrNull { lines ->
            lines.sumOf { line -> line.text.count { it.isLetter() } + 3 * line.text.count { it in '\u0900'..'\u097F' } }
        }.orEmpty()
        return ordered(best).map { it.text.trim().take(CHAT_LINE) }.filter { line -> line.any { it.isLetter() } }
            .distinct().takeLast(CHAT_LINES)
    }

    private fun ordered(lines: List<ReadLine>) = lines.sortedWith(compareBy({ it.top }, { it.left }))
}
