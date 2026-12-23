package app.stickerdock.sync

import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverRules
import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** How many people liked Discover stickers: totals only, never who. */
class LikeCounts(private val discover: DiscoverClient) {
    @Serializable
    private data class Ask(val ids: List<String>)

    @Serializable
    private data class Row(@SerialName("sticker_id") val stickerId: String, val likes: Int)

    /**
     * Sticker id to likes. A sticker nobody liked, or that is not on Discover now, is left out. Best effort: without a
     * connection, or on a server that does not count likes yet, the map is empty and the page simply shows no count.
     */
    suspend fun likeCounts(ids: List<String>): Map<String, Int> {
        if (!discover.configured) return emptyMap()
        return try {
            ids.filter(DiscoverRules::isId).distinct().chunked(200).flatMap { batch ->
                val response = discover.client().post("${discover.base}/rest/v1/rpc/sticker_like_counts") {
                    contentType(ContentType.Application.Json); setBody(Ask(batch))
                }
                if (response.status.isSuccess()) response.body<List<Row>>() else emptyList()
            }.associate { it.stickerId to it.likes }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
