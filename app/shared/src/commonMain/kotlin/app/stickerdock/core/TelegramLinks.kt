package app.stickerdock.core

/**
 * Links to a Telegram sticker pack: `https://t.me/addstickers/NAME`, the same on telegram.me, with or without
 * https://, and `tg://addstickers?set=NAME`. Only the name is ever used, and only when it looks like one.
 */
object TelegramLinks {
    private const val NAME = "([A-Za-z0-9_]{1,64})(?![A-Za-z0-9_])"
    private val web = Regex("(?:https?://)?(?:www\\.)?(?:t|telegram)\\.me/addstickers/$NAME", RegexOption.IGNORE_CASE)
    private val app = Regex("tg:(?://)?addstickers/?\\?(?:[^\\s#]*&)?set=$NAME", RegexOption.IGNORE_CASE)

    /** The pack's name when [link] is such a link and nothing else. */
    fun parse(link: String): String? = first(link.trim())?.takeIf { it.range.first == 0 }?.groupValues?.get(1)

    /** The name in the first such link anywhere in [text], as when a message with a link is shared. */
    fun find(text: String?): String? = first(text.orEmpty())?.groupValues?.get(1)

    fun url(name: String) = "https://t.me/addstickers/$name"

    /** "not.t.me/addstickers/x" and "site.com/t.me/addstickers/x" are other sites. */
    private fun first(text: String): MatchResult? = (web.findAll(text) + app.findAll(text))
        .filter { m -> m.range.first == 0 || text[m.range.first - 1].let { !it.isLetterOrDigit() && it !in "._-/@" } }
        .minByOrNull { it.range.first }
}
