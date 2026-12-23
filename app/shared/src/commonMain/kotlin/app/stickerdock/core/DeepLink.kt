package app.stickerdock.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A link the app opens. */
sealed interface DeepLink {
    data class Pack(val id: String) : DeepLink
    /** A Telegram sticker pack to bring in, by its name there ([TelegramLinks]). */
    data class Telegram(val name: String) : DeepLink
}

/**
 * Parses share links: `stickerdock://pack/<id>`, `stickerdock:///pack/<id>`, `stickerdock://pack?id=<id>` and the
 * storefront's web link `https://host/path?pack=<id>`; and links to a Telegram sticker pack ([TelegramLinks]). Pure and strict: the id must look like an id (letters, digits,
 * `-` and `_`, up to 64), so a malformed link can never reach a query or a route.
 */
object DeepLinks {
    const val SCHEME = "stickerdock"
    private val ID = Regex("[A-Za-z0-9_-]{1,64}")

    fun parse(uri: String?): DeepLink? {
        val raw = uri?.trim().orEmpty()
        if (raw.isEmpty()) return null
        TelegramLinks.parse(raw)?.let { return DeepLink.Telegram(it) }
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = raw.substring(0, schemeEnd).lowercase()
        val rest = raw.substring(schemeEnd + 3).substringBefore('#')
        val path = rest.substringBefore('?')
        val query = queryParams(rest.substringAfter('?', ""))
        val id: String? = when (scheme) {
            SCHEME -> {
                val segments = path.split('/').filter { it.isNotEmpty() }
                if (segments.firstOrNull().equals("pack", ignoreCase = true)) segments.getOrNull(1) ?: query["id"] else null
            }
            "http", "https" -> query["pack"]
            else -> null
        }
        return id?.let(::decode)?.takeIf { ID.matches(it) }?.let { DeepLink.Pack(it) }
    }

    private val PACK_CODE = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    /**
     * What someone pasted into search: a share link, a Telegram pack link, or a bare pack code (a Discover pack's id, shown on its sheet).
     * Ordinary words return null and stay a search.
     */
    fun fromSearch(text: String?): DeepLink? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        return parse(t) ?: t.takeIf { PACK_CODE.matches(it) }?.let { DeepLink.Pack(it.lowercase()) }
    }

    private fun queryParams(query: String): Map<String, String> =
        query.split('&').filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun decode(value: String): String {
        if (!value.contains('%')) return value
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val code = if (value[i] == '%' && i + 3 <= value.length) value.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (code != null) { out.append(code.toChar()); i += 3 } else { out.append(value[i]); i++ }
        }
        return out.toString()
    }
}

/**
 * Hand-off from the platform (an Android intent) to the shared UI: the host posts a link here, the root consumes it.
 * A StateFlow keeps a link that arrives before the UI is composed (cold start) until it is handled.
 */
object DeepLinkInbox {
    private val state = MutableStateFlow<DeepLink?>(null)
    val pending: StateFlow<DeepLink?> get() = state

    fun post(uri: String?) { DeepLinks.parse(uri)?.let { state.value = it } }
    fun open(link: DeepLink) { state.value = link }
    fun consume(link: DeepLink) { if (state.value == link) state.value = null }
}
