package app.stickerdock.discover

import app.stickerdock.core.AppLog
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** Discover's Still / Moving filter. [kind] is the backend's `kind` value, null for both. */
enum class MotionFilter(val label: String, val kind: String?) {
    ALL("All", null), STILL("Still", "static"), MOVING("Moving", "animated");

    fun allows(animated: Boolean) = this == ALL || (this == MOVING) == animated
}

/** What the search field may send: one line, single-spaced, at most [MAX] characters. Blank stays blank (never sent). */
object SearchText {
    const val MAX = 80

    fun clean(text: String): String {
        val line = StringBuilder()
        for (c in text) {
            if (c.isWhitespace() || c.isISOControl()) { if (line.isNotEmpty() && line.last() != ' ') line.append(' ') } else line.append(c)
        }
        var cut = line.toString().take(MAX)
        // Never end on half an emoji: a lone surrogate isn't valid text to send.
        if (cut.isNotEmpty() && cut.last().isHighSurrogate()) cut = cut.dropLast(1)
        return cut.trim()
    }
}

/**
 * Recent Discover searches: newest first, no repeats (case ignored), at most [MAX]. Kept in the device's settings store
 * as one JSON array under [KEY]; it is never sent anywhere.
 */
object SearchHistory {
    const val KEY = "discover_recent_searches"
    const val MAX = 8
    private val LIST = ListSerializer(String.serializer())

    fun add(history: List<String>, query: String): List<String> {
        val q = SearchText.clean(query)
        if (q.isEmpty()) return history
        return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
    }

    fun remove(history: List<String>, query: String): List<String> = history.filterNot { it.equals(query, ignoreCase = true) }

    /** Null when empty, so the stored key is removed instead of holding "[]". */
    fun encode(history: List<String>): String? = if (history.isEmpty()) null else Json.encodeToString(LIST, history.take(MAX))

    /** Anything unreadable is an empty history, never a crash. */
    fun decode(stored: String?): List<String> {
        if (stored.isNullOrBlank()) return emptyList()
        val raw = try { Json.decodeFromString(LIST, stored) } catch (_: Exception) { return emptyList() }
        return raw.fold(emptyList<String>()) { kept, item ->
            val q = SearchText.clean(item)
            if (q.isEmpty() || kept.any { it.equals(q, ignoreCase = true) }) kept else kept + q
        }.take(MAX)
    }
}

/**
 * What Discover may show. Whatever a query, a fallback or a "more like this" call returned, an 18+ row is dropped
 * unless the viewer has opted in; category and motion narrow results the backend could not filter itself.
 */
object DiscoverRules {
    fun stickers(rows: List<RemoteSticker>, includeAdult: Boolean, category: String? = null,
                 motion: MotionFilter = MotionFilter.ALL): List<RemoteSticker> = rows.filter {
        (includeAdult || it.rating.equals("general", ignoreCase = true)) && (category == null || it.category == category) &&
            motion.allows(it.animated)
    }

    fun packs(rows: List<RemotePack>, includeAdult: Boolean, category: String? = null,
              motion: MotionFilter = MotionFilter.ALL): List<RemotePack> = rows.filter {
        (includeAdult || it.rating.equals("general", ignoreCase = true)) && (category == null || it.category == category) &&
            motion.allows(it.animated)
    }

    private val UUID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

    /** Backend ids are UUIDs; anything else (test fixtures, a mangled link) is never put into a `uuid` argument. */
    fun isId(text: String) = UUID.matches(text)
}

/** A sticker's source and optional editorial channel, read from the public credit. */
data class SourceCredit(val name: String, val url: String?, val editorialChannel: String? = null) {
    companion object {
        fun from(credit: JsonObject?): SourceCredit? {
            fun text(key: String) = (credit?.get(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            // Only a plain web link is ever opened.
            val url = text("url")?.takeIf {
                (it.startsWith("https://") || it.startsWith("http://")) && it.length <= 500 && it.none(Char::isWhitespace)
            }
            // Some sites come as a bare word ("pinterest").
            val site = text("site")?.let { if ('.' in it) it else it.replaceFirstChar(Char::uppercaseChar) } ?: url?.substringAfter("://")?.substringBefore('/')?.substringBefore('?')?.removePrefix("www.")
            val name = listOfNotNull(text("author"), site).distinct().joinToString(" · ")
            val channel = text("editorial_channel")?.take(80)
            return if (name.isEmpty() && channel == null) null else SourceCredit(name.take(80), url, channel)
        }
    }
}

@Serializable
private data class PreviewRow(@SerialName("pack_id") val packId: String, @SerialName("file_path") val filePath: String, val position: Int = 0)

/**
 * Discover's filtered lists, search and "more like this".
 *
 * The newer backend functions ([RPC_SEARCH], [RPC_SEARCH_PACKS], [RPC_RELATED_PACKS], [RPC_RELATED_STICKERS],
 * [RPC_PREVIEWS], [RPC_TOP_STICKERS], [RPC_TOP_PACKS]) may be missing on a backend that has not had their migration, or may fail. Each call therefore
 * falls back to what the first backend already offers. A function that answers "not found" (HTTP 404, PostgREST
 * PGRST202) is not asked again this session, so typing doesn't pay for a failing request on every keystroke; any
 * other error answer counts, and [MAX_STRIKES] in a row retire the function for the session as well. No answer at
 * all (offline, a timeout) never counts: a spell without signal must not switch the better search off.
 */
class DiscoverSearch(private val client: DiscoverClient) {
    private val missing = mutableSetOf<String>()
    private val strikes = mutableMapOf<String, Int>()

    /** False once [rpc] has been given up on for this session. */
    fun available(rpc: String) = rpc !in missing

    private fun failed(rpc: String, notFound: Boolean) {
        val count = (strikes[rpc] ?: 0) + 1
        strikes[rpc] = count
        if (notFound || count >= MAX_STRIKES) missing += rpc
    }

    /** Rows from a new backend function, or null when the caller should use its fallback. */
    private suspend inline fun <reified T> rpc(name: String, args: JsonObject): List<T>? {
        if (name in missing) return null
        val response = try {
            client.client().post("${client.base}/rest/v1/rpc/$name") { contentType(ContentType.Application.Json); setBody(args) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            // The backend was not reached: says nothing about the function. Logged, because the fallback's answer
            // looks like a normal (worse) result on screen (8 Dec: a phone on mobile data got the older search).
            AppLog.warn("discover", "$name not reached, using the fallback", e)
            return null
        }
        if (!response.status.isSuccess()) {
            AppLog.warn("discover", "$name answered ${response.status.value}, using the fallback")
            failed(name, notFound = response.status.value == 404)
            return null
        }
        val rows = try {
            response.body<List<T>>()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            AppLog.warn("discover", "$name answered in a shape the app can't read", e)
            failed(name, notFound = false)   // an answer of the wrong shape
            return null
        }
        strikes.remove(name)
        return rows
    }

    /** The public sticker feed, best first ([STICKER_FEED_ORDER]), with the Still / Moving filter as a `kind` filter. */
    suspend fun feed(includeAdult: Boolean, category: String? = null, motion: MotionFilter = MotionFilter.ALL,
                     offset: Int = 0, limit: Int = 60): List<RemoteSticker> {
        val response = client.client().get("${client.base}/rest/v1/discover_stickers") {
            parameter("select", "*"); parameter("order", STICKER_FEED_ORDER)
            parameter("limit", limit); parameter("offset", offset)
            if (!includeAdult) parameter("rating", "eq.general")
            if (category != null) parameter("category", "eq.$category")
            motion.kind?.let { parameter("kind", "eq.$it") }
        }
        check(response.status.isSuccess()) { "Discover didn't load (${response.status.value})" }
        return DiscoverRules.stickers(response.body(), includeAdult)
    }

    /** Published packs, newest first; [title] is a case-insensitive title match (already cleaned by [titleFilter]). */
    suspend fun packs(includeAdult: Boolean, category: String? = null, motion: MotionFilter = MotionFilter.ALL,
                      offset: Int = 0, limit: Int = 20, title: String? = null): List<RemotePack> {
        val response = client.client().get("${client.base}/rest/v1/discover_packs") {
            parameter("select", "*"); parameter("order", "updated_at.desc")
            parameter("limit", limit); if (offset > 0) parameter("offset", offset)
            if (!includeAdult) parameter("rating", "eq.general")
            if (category != null) parameter("category", "eq.$category")
            motion.kind?.let { parameter("kind", "eq.$it") }
            if (!title.isNullOrEmpty()) parameter("title", "ilike.*$title*")
        }
        check(response.status.isSuccess()) { "Packs didn't load (${response.status.value})" }
        return DiscoverRules.packs(response.body(), includeAdult)
    }

    /** One published sticker by id (a sticker page reopened after the app was put away), or null when it is gone. */
    suspend fun sticker(id: String): RemoteSticker? {
        val response = client.client().get("${client.base}/rest/v1/discover_stickers") {
            parameter("select", "*"); parameter("id", "eq.$id"); parameter("limit", 1)
        }
        check(response.status.isSuccess()) { "Sticker didn't load (${response.status.value})" }
        return response.body<List<RemoteSticker>>().firstOrNull()
    }

    /**
     * Stickers ranked by what people used and liked in the last [days] (7 or 30), number 1 first. Empty when the
     * backend can't rank yet ([RPC_TOP_STICKERS]) or too little happened to call anything number 1.
     */
    suspend fun topStickers(days: Int, includeAdult: Boolean, limit: Int = TOP_ROWS): List<RemoteSticker> =
        DiscoverRules.stickers(rpc<RemoteSticker>(RPC_TOP_STICKERS, topArgs(days, includeAdult, limit)).orEmpty(), includeAdult)

    /** Packs ranked the same way, by the average of their stickers, so a big pack has no head start. */
    suspend fun topPacks(days: Int, includeAdult: Boolean, limit: Int = TOP_ROWS): List<RemotePack> =
        DiscoverRules.packs(rpc<RemotePack>(RPC_TOP_PACKS, topArgs(days, includeAdult, limit)).orEmpty(), includeAdult)

    private fun topArgs(days: Int, includeAdult: Boolean, limit: Int) = buildJsonObject {
        put("p_days", days); put("include_adult", includeAdult); put("max_rows", limit)
    }

    /** Refresh bookmarks from the published view so withdrawn stickers never appear from saved metadata. */
    suspend fun likedStickers(ids: List<String>, includeAdult: Boolean): List<RemoteSticker> {
        val safeIds = ids.filter(DiscoverRules::isId).distinct()
        val rows = safeIds.chunked(100).flatMap { batch ->
            val response = client.client().get("${client.base}/rest/v1/discover_stickers") {
                parameter("select", "*")
                parameter("id", "in.(${batch.joinToString(",")})")
                if (!includeAdult) parameter("rating", "eq.general")
            }
            check(response.status.isSuccess()) { "Liked stickers didn't load (${response.status.value})" }
            DiscoverRules.stickers(response.body(), includeAdult)
        }.associateBy { it.id }
        return safeIds.mapNotNull(rows::get)
    }

    /**
     * Sticker search inside the chosen category and motion. Without [RPC_SEARCH] the first search function answers
     * and the two filters are applied here, over as many rows as it will give ([FALLBACK_ROWS]).
     */
    suspend fun searchStickers(query: String, includeAdult: Boolean, category: String? = null,
                               motion: MotionFilter = MotionFilter.ALL, offset: Int = 0, limit: Int = 60): List<RemoteSticker> {
        val q = SearchText.clean(query)
        if (q.isEmpty()) return emptyList()
        rpc<RemoteSticker>(RPC_SEARCH, buildJsonObject {
            put("q", q); put("include_adult", includeAdult); put("p_category", category); put("p_kind", motion.kind)
            put("max_rows", limit); put("p_offset", offset)
        })?.let { return DiscoverRules.stickers(it, includeAdult) }
        val filtered = category != null || motion != MotionFilter.ALL
        val rows = client.search(q, includeAdult, limit = if (filtered) FALLBACK_ROWS else minOf(FALLBACK_ROWS, offset + limit))
        return DiscoverRules.stickers(rows, includeAdult, category, motion).drop(offset).take(limit)
    }

    /** Pack search. Without [RPC_SEARCH_PACKS] it is the older title match; words that leave no title filter find nothing. */
    suspend fun searchPacks(query: String, includeAdult: Boolean, category: String? = null,
                            motion: MotionFilter = MotionFilter.ALL, limit: Int = 40): List<RemotePack> {
        val q = SearchText.clean(query)
        if (q.isEmpty()) return emptyList()
        rpc<RemotePack>(RPC_SEARCH_PACKS, buildJsonObject {
            put("q", q); put("include_adult", includeAdult); put("p_category", category); put("p_kind", motion.kind)
            put("max_rows", limit)
        })?.let { return DiscoverRules.packs(it, includeAdult) }
        val title = titleFilter(q)
        if (title.isEmpty()) return emptyList()   // only symbols or emoji: an empty title filter would match every pack
        return packs(includeAdult, category, motion, limit = limit, title = title)
    }

    /**
     * Packs like [pack], never the pack itself. The newest packs of its category stand in when the function is
     * missing, fails, or knows nothing related (it answers with no rows for a pack that shares nothing with another).
     */
    suspend fun relatedPacks(pack: RemotePack, includeAdult: Boolean, limit: Int = 6): List<RemotePack> {
        fun others(rows: List<RemotePack>) = DiscoverRules.packs(rows, includeAdult).filter { it.id != pack.id }.take(limit)
        val related = if (DiscoverRules.isId(pack.id)) rpc<RemotePack>(RPC_RELATED_PACKS, buildJsonObject {
            put("p_pack", pack.id); put("include_adult", includeAdult); put("max_rows", limit)
        }) else null
        related?.let(::others)?.takeIf { it.isNotEmpty() }?.let { return it }
        return others(packs(includeAdult, pack.category, limit = limit + 1))
    }

    /**
     * Stickers like [sticker], never the sticker itself or a copy of it. The newest stickers of its category stand in
     * when the function is missing, fails, or knows nothing related.
     */
    suspend fun relatedStickers(sticker: RemoteSticker, includeAdult: Boolean, limit: Int = 30): List<RemoteSticker> {
        fun others(rows: List<RemoteSticker>) = DiscoverRules.stickers(rows, includeAdult)
            .filter { it.id != sticker.id && (sticker.sha256 == null || it.sha256 != sticker.sha256) }.take(limit)
        val related = if (DiscoverRules.isId(sticker.id)) rpc<RemoteSticker>(RPC_RELATED_STICKERS, buildJsonObject {
            put("p_sticker", sticker.id); put("include_adult", includeAdult); put("max_rows", limit)
        }) else null
        related?.let(::others)?.takeIf { it.isNotEmpty() }?.let { return it }
        return others(feed(includeAdult, sticker.category, limit = limit + 1))
    }

    /**
     * The first [perPack] sticker images of each pack, in pack order, for pack rows that show thumbnails: one request
     * for a whole page of packs. [includeAdult] is the viewer's 18+ setting; without it the backend sends nothing for
     * an 18+ pack. Null when [RPC_PREVIEWS] isn't there or failed; the caller then shows what it could before.
     */
    suspend fun packPreviews(packIds: List<String>, includeAdult: Boolean, perPack: Int = 5): Map<String, List<String>>? {
        val ids = packIds.filter(DiscoverRules::isId).distinct()
        if (ids.isEmpty()) return if (available(RPC_PREVIEWS)) emptyMap() else null
        val found = LinkedHashMap<String, List<String>>()
        // The function reads the first PREVIEW_IDS ids of a call, so a longer list is asked for in parts.
        for (part in ids.chunked(PREVIEW_IDS)) {
            val rows = rpc<PreviewRow>(RPC_PREVIEWS, buildJsonObject {
                putJsonArray("p_packs") { part.forEach { add(it) } }; put("per_pack", perPack); put("include_adult", includeAdult)
            }) ?: return null
            // Positions can have gaps; their order is what matters.
            rows.groupBy { it.packId }.forEach { (pack, items) -> found[pack] = items.sortedBy { it.position }.map { it.filePath }.take(perPack) }
        }
        return found
    }

    companion object {
        const val RPC_SEARCH = "search_stickers_v2"
        const val RPC_SEARCH_PACKS = "search_packs"
        const val RPC_RELATED_PACKS = "related_packs"
        const val RPC_RELATED_STICKERS = "related_stickers"
        const val RPC_PREVIEWS = "pack_previews"
        const val RPC_TOP_STICKERS = "top_stickers"
        const val RPC_TOP_PACKS = "top_packs"
        const val TOP_ROWS = 10
        /** The first search function's own ceiling. */
        const val FALLBACK_ROWS = 200
        /** How many pack ids one [RPC_PREVIEWS] call reads. */
        const val PREVIEW_IDS = 60
        const val MAX_STRIKES = 3
    }
}
