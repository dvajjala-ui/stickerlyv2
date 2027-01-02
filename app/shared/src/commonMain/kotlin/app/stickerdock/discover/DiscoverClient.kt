package app.stickerdock.discover

import app.stickerdock.core.AnimatedWebpFixer
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Webp
import app.stickerdock.core.StickerRules
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A published sticker in the public feed (backend view `discover_stickers`). */
@Serializable
data class RemoteSticker(
    val id: String,
    val kind: String = "static",
    val rating: String = "general",
    val category: String? = null,
    val caption: String? = null,
    val tags: List<String> = emptyList(),
    val emojis: List<String> = emptyList(),
    @SerialName("file_path") val filePath: String,
    val sha256: String? = null,
    val credit: JsonObject? = null,
    @SerialName("ai_generated") val aiGenerated: Boolean = false,
    @SerialName("published_at") val publishedAt: String? = null,
    /** The film or show it is from. A backend without the column (before 20261224000005) sends nothing. */
    val film: String? = null,
    /** What it says without words, and when it is sent ("facepalm", "exam result"); as optional as [film]. */
    val reaction: String? = null,
    val occasion: String? = null,
) {
    val animated get() = kind.equals("animated", true)
    val adult get() = rating.equals("adult", true)
}

/** A published pack (backend view `discover_packs`). */
@Serializable
data class RemotePack(
    val id: String,
    val title: String,
    val description: String? = null,
    val kind: String = "static",
    val rating: String = "general",
    val category: String? = null,
    val version: Long = 1,
    @SerialName("sticker_count") val stickerCount: Int = 0,
    @SerialName("cover_path") val coverPath: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    /** The film or show the pack is made from, when it is about one. Optional, as on [RemoteSticker]. */
    val film: String? = null,
) {
    val animated get() = kind.equals("animated", true)
    val adult get() = rating.equals("adult", true)
}

@Serializable
private data class SearchArgs(val q: String, @SerialName("include_adult") val includeAdult: Boolean, @SerialName("max_rows") val maxRows: Int)

@Serializable
private data class PackArgs(@SerialName("p_pack") val pack: String)

@Serializable
internal data class RemotePackRemoval(@SerialName("sticker_id") val stickerId: String, val sha256: String)

@Serializable
private data class ReportArgs(
    @SerialName("target_type") val targetType: String,
    @SerialName("target_id") val targetId: String,
    val reason: String,
    val details: String,
)

/**
 * Discover's sticker order: best first, then newest. `feed_score` is the worker's stored rank (words on the sticker,
 * the AI's own pick, its sticker score), a freshness bonus that fades over ten days and a popularity bonus from the
 * last 7 days' saves, WhatsApp adds and shares (migrations 20261209000002_discover_rank.sql and
 * 20261209000003_discover_trending.sql); date and id settle ties, so pages never overlap. Newest first had put the
 * last worker run's uncaptioned photos on top (9 Dec).
 */
internal const val STICKER_FEED_ORDER = "feed_score.desc,published_at.desc,id.desc"

/** What a person did with a Discover sticker, as its rank counts it ([DiscoverClient.countUse]). */
enum class UseKind(internal val wire: String) { SAVE("save"), WHATSAPP("whatsapp"), SHARE("share") }

@Serializable
private data class UseArgs(@SerialName("p_sticker") val sticker: String, @SerialName("p_kind") val kind: String)

/**
 * Read-only client for the public Discover feed (Supabase PostgREST + public storage).
 * Everything is optional: with no URL configured the app works fully offline.
 */
class DiscoverClient private constructor(internal val base: String, private val anonKey: String, private val http: HttpClient?) {
    val configured: Boolean get() = http != null

    fun imageUrl(path: String) = "$base/storage/v1/object/public/stickers/$path"

    suspend fun feed(includeAdult: Boolean, category: String? = null, offset: Int = 0, limit: Int = 60): List<RemoteSticker> =
        client().get("$base/rest/v1/discover_stickers") {
            parameter("select", "*")
            parameter("order", STICKER_FEED_ORDER)
            parameter("limit", limit); parameter("offset", offset)
            if (!includeAdult) parameter("rating", "eq.general")
            if (category != null) parameter("category", "eq.$category")
        }.body()

    /**
     * Published packs, newest first. [category] filters; [query] matches the title (case-insensitive substring through
     * PostgREST's `ilike`, with its wildcard and list characters stripped from what the user typed).
     */
    suspend fun packs(includeAdult: Boolean, limit: Int = 40, category: String? = null, offset: Int = 0,
                      query: String? = null): List<RemotePack> =
        client().get("$base/rest/v1/discover_packs") {
            parameter("select", "*"); parameter("order", "updated_at.desc")
            parameter("limit", limit); if (offset > 0) parameter("offset", offset)
            if (!includeAdult) parameter("rating", "eq.general")
            if (category != null) parameter("category", "eq.$category")
            val words = query?.let(::titleFilter)
            if (!words.isNullOrEmpty()) parameter("title", "ilike.*$words*")
        }.body()

    suspend fun pack(id: String): RemotePack? =
        client().get("$base/rest/v1/discover_packs") { parameter("select", "*"); parameter("id", "eq.$id") }
            .body<List<RemotePack>>().firstOrNull()

    internal suspend fun packsByIds(ids: Collection<String>, includeAdult: Boolean): List<RemotePack> {
        val valid = ids.filter(StickerRules::validIdentifier).distinct()
        return valid.chunked(80).flatMap { chunk ->
            client().get("$base/rest/v1/discover_packs") {
                parameter("select", "*")
                parameter("id", "in.(${chunk.joinToString(",")})")
                if (!includeAdult) parameter("rating", "eq.general")
            }.body<List<RemotePack>>()
        }
    }

    suspend fun packStickers(packId: String): List<RemoteSticker> =
        client().post("$base/rest/v1/rpc/discover_pack_stickers") { contentType(ContentType.Application.Json); setBody(PackArgs(packId)) }.body()

    internal suspend fun packRemovals(packId: String): List<RemotePackRemoval> {
        val response = client().post("$base/rest/v1/rpc/discover_pack_removals") {
            contentType(ContentType.Application.Json)
            setBody(PackArgs(packId))
        }
        if (response.status == HttpStatusCode.NotFound) return emptyList() // Older catalogue without pack removals.
        check(response.status.isSuccess()) { "Pack removals unavailable" }
        return response.body()
    }

    suspend fun search(query: String, includeAdult: Boolean, limit: Int = 60): List<RemoteSticker> =
        client().post("$base/rest/v1/rpc/search_stickers") {
            contentType(ContentType.Application.Json); setBody(SearchArgs(query, includeAdult, limit))
        }.body()

    suspend fun report(targetType: String, targetId: String, reason: String, details: String) {
        val response = client().post("$base/rest/v1/rpc/report_content") {
            contentType(ContentType.Application.Json); setBody(ReportArgs(targetType, targetId, reason, details.take(500)))
        }
        check(response.status.isSuccess()) { "Report failed (${response.status.value})" }
    }

    /**
     * Counts one use of a Discover sticker for its rank: saved to the library, put in the WhatsApp tray, or shared.
     * The server keeps a hash that changes every day, never the caller, and counts each caller once per sticker a
     * day, so a retry is harmless. Best effort: a failed count changes nothing for the person.
     */
    suspend fun countUse(stickerId: String, kind: UseKind) {
        if (!configured) return
        try {
            client().post("$base/rest/v1/rpc/count_sticker_use") {
                contentType(ContentType.Application.Json); setBody(UseArgs(stickerId, kind.wire))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Not counted; nothing to tell the person.
        }
    }

    suspend fun download(path: String): ByteArray {
        val response = client().get(imageUrl(path))
        check(response.status.isSuccess()) { "Download failed (${response.status.value})" }
        return response.readRawBytes().also { require(it.size <= MAX_DOWNLOAD_BYTES) { "Sticker too large" } }
    }

    /** Internal so the search and related calls in DiscoverSearch.kt share this client. */
    internal fun client() = http ?: error("Discover isn't configured in this build")

    companion object {
        /** Above WhatsApp's 500 KB so an animation just over the limit can still be repaired (see DiscoverSaver.repairAnimated). */
        const val MAX_DOWNLOAD_BYTES = 1_000_000

        /** Tests hand in a client on a mock engine. */
        internal fun withHttp(base: String, http: HttpClient) = DiscoverClient(base.trimEnd('/'), "test", http)

        fun create(url: String, anonKey: String): DiscoverClient {
            val base = url.trim().trimEnd('/')
            // https only, except a loopback dev server reached through `adb reverse` (debug builds allow it).
            val local = base.startsWith("http://127.0.0.1:") || base.startsWith("http://localhost:")
            if (base.isEmpty() || anonKey.isBlank() || !(base.startsWith("https://") || local)) return DiscoverClient("", "", null)
            val http = HttpClient {
                install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
                install(HttpTimeout) { requestTimeoutMillis = 20_000; connectTimeoutMillis = 10_000 }
                // After the app sits idle the pooled connection is often dead, and the first request failed with
                // "Couldn't load Discover" although the network was fine. One quick retry opens a fresh connection.
                // Reports are not repeated: a retry there could file the same report twice.
                install(HttpRequestRetry) {
                    retryOnExceptionIf(maxRetries = 1) { request, cause ->
                        cause !is kotlinx.coroutines.CancellationException && !request.url.encodedPath.endsWith("/report_content")
                    }
                    constantDelay(millis = 250)
                }
                defaultRequest {
                    header("apikey", anonKey)
                    // New publishable keys (sb_publishable_…) aren't JWTs: Supabase wants them in `apikey` only.
                    if (!anonKey.startsWith("sb_")) header("Authorization", "Bearer $anonKey")
                }
            }
            return DiscoverClient(base, anonKey, http)
        }
    }
}

/** Saves Discover stickers and packs into the local library. */
class DiscoverSaver(private val library: Library, private val client: DiscoverClient) {

    companion object {
        /**
         * A genuine animated sticker can still miss one of WhatsApp's numbers (a 0 ms frame, over 10 s, a canvas under
         * 512², a few KB over 500 KB). Repair it losslessly (no re-encode) instead of rejecting the save; anything
         * the repair can't fix, or that is already valid, is returned unchanged.
         */
        fun repairAnimated(bytes: ByteArray): ByteArray {
            val info = Webp.inspect(bytes) ?: return bytes
            if (!info.animated || info.frames < 2) return bytes
            if (StickerRules.problem(StickerKind.ANIMATED, info, bytes.size) == null) return bytes
            return AnimatedWebpFixer.fix(bytes) ?: bytes
        }
    }

    suspend fun saveSticker(sticker: RemoteSticker): AddResult {
        val bytes = client.download(sticker.filePath).let(::repairAnimated)
        // Database work stays off the main thread the UI calls this from (review A30).
        return withContext(Dispatchers.Default) {
            val result = library.addSticker(bytes, Origin.DISCOVER, originRef = sticker.id, label = sticker.caption.orEmpty(),
                tags = (sticker.tags + listOfNotNull(sticker.category)).joinToString(" "), emojis = sticker.emojis.joinToString(","),
                rating = if (sticker.adult) Rating.ADULT else Rating.GENERAL)
            val id = (result as? AddResult.Added)?.id ?: (result as? AddResult.Duplicate)?.id ?: return@withContext result
            library.addToPack(library.savedPack(if (sticker.animated) StickerKind.ANIMATED else StickerKind.STATIC,
                if (sticker.adult) Rating.ADULT else Rating.GENERAL), listOf(id))
            library.connectDiscoverLike(sticker.id, id, if (sticker.adult) Rating.ADULT else Rating.GENERAL)
            result
        }
    }

    /**
     * Pulls new stickers into followed packs whose published version moved on. Each change bumps the local
     * pack version, so WhatsApp reloads it without the user doing anything. Only stickers the pack never offered
     * before arrive, and a sticker the user deleted stays deleted, so the user's edits hold (review A7).
     * Publisher removals apply to linked packs even if they have stopped following new stickers or the pack is
     * now too small to show in Discover. Returns packs updated.
     */
    suspend fun refreshFollowed(): Int {
        var updated = 0
        val linked = library.packs(includeAdult = true).filter { it.fromDiscover }
        for (local in linked) {
            val remoteId = requireNotNull(local.remoteId)
            val offered = library.remoteOffered(local.id)
            val removed = try {
                client.packRemovals(remoteId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Leave the version unchanged so a failed moderation check is retried.
                continue
            }
            val removedRefs = removed.mapTo(mutableSetOf()) { it.stickerId }
            val removedHashes = removed.filter { it.stickerId in offered }.mapTo(mutableSetOf()) { it.sha256 }
            val removedMembers = library.packStickerIdsMatching(local.id, removedRefs, removedHashes)
            if (removedMembers.isNotEmpty()) {
                library.removeFromPack(local.id, removedMembers)
                updated++
            }
            if (!local.followUpdates) continue
            val remote = try {
                client.pack(remoteId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                continue
            } ?: continue
            if (remote.version <= (library.remoteVersion(local.id) ?: 0L)) continue
            val newOnes = client.packStickers(remote.id)
                .filter { it.id !in offered && it.id !in removedRefs && it.adult == remote.adult && it.animated == remote.animated }
            val fetched = mutableListOf<String>()
            val ids = newOnes.mapNotNull { s ->
                val bytes = runCatching { client.download(s.filePath) }.getOrNull()?.let(::repairAnimated) ?: return@mapNotNull null
                fetched += s.id
                val id = when (val r = library.addSticker(bytes, Origin.DISCOVER, originRef = s.id, label = s.caption.orEmpty(),
                    tags = s.tags.joinToString(" "), emojis = s.emojis.joinToString(","),
                    rating = if (s.adult) Rating.ADULT else Rating.GENERAL, undelete = false)) {
                    is AddResult.Added -> r.id
                    is AddResult.Duplicate -> r.id
                    is AddResult.Rejected -> null
                }
                id?.also { library.connectDiscoverLike(s.id, it, if (s.adult) Rating.ADULT else Rating.GENERAL) }
            }
            val fresh = ids.filterNot { library.isInPack(local.id, it) }
            if (fresh.isNotEmpty()) library.addToPack(local.id, fresh)
            library.recordRemoteOffered(local.id, fetched)
            // A failed download is tried again next time instead of being skipped for good.
            if (fetched.size == newOnes.size) library.setRemoteVersion(local.id, remote.version)
            if (removedMembers.isEmpty()) updated++
        }
        return updated
    }

    /** A saved pack; [missing] stickers did not download and are tried again with the next update check. */
    data class SavedPack(val id: String, val missing: Int)

    /**
     * Downloads the pack and follows it so new stickers arrive with later versions. Everything is downloaded before
     * anything is saved, so a download that is stopped halfway leaves no loose stickers behind.
     */
    suspend fun savePack(pack: RemotePack): SavedPack {
        val kind = if (pack.animated) StickerKind.ANIMATED else StickerKind.STATIC
        val rating = if (pack.adult) Rating.ADULT else Rating.GENERAL
        val remoteStickers = client.packStickers(pack.id).filter { it.adult == pack.adult && it.animated == pack.animated }
        val downloads = remoteStickers.mapNotNull { s ->
            try {
                s to repairAnimated(client.download(s.filePath))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
        val fetched = downloads.map { it.first.id }
        val ids = downloads.mapNotNull { (s, bytes) ->
            val id = when (val r = library.addSticker(bytes, Origin.DISCOVER, originRef = s.id, label = s.caption.orEmpty(),
                tags = s.tags.joinToString(" "), emojis = s.emojis.joinToString(","), rating = rating)) {
                is AddResult.Added -> r.id
                is AddResult.Duplicate -> r.id
                is AddResult.Rejected -> return@mapNotNull null
            }
            val local = library.sticker(id)
            id.takeIf { local != null && !local.vault && local.kind == kind && local.rating == rating }
                ?.also { library.connectDiscoverLike(s.id, it, rating) }
        }
        check(ids.isNotEmpty()) { "No stickers could be saved from this pack" }
        val packId = library.packByRemote(pack.id)?.id ?: library.createPack(pack.title, kind, rating,
            origin = "DISCOVER", remoteId = pack.id, followUpdates = true)
        library.addToPack(packId, ids)
        library.recordRemoteOffered(packId, fetched)
        val saved = library.packStickers(packId).map { it.id }.toSet()
        check(saved.isNotEmpty()) { "No stickers could be saved from this pack" }
        if (ids.size == remoteStickers.size && ids.all { it in saved } && pack.version > (library.remoteVersion(packId) ?: 0L)) {
            library.setRemoteVersion(packId, pack.version)
        }
        return SavedPack(packId, remoteStickers.size - fetched.size)
    }
}

/** What a typed pack search may put into a PostgREST `ilike` filter: words only, single-spaced. */
internal fun titleFilter(text: String): String =
    text.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '!' || it == '?') it else ' ' }
        .joinToString("").trim().split(' ').filter { it.isNotEmpty() }.joinToString(" ")
