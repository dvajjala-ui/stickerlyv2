package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.discover.RemotePack
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import java.util.Properties
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Followed Discover packs against a fake feed (review A7). */
class DiscoverSaverTest {
    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private var clock = 1_000L
    private var seq = 0
    private var version = 1L
    private var packPublic = true
    private val removals = mutableMapOf<String, String>()
    private var broken: String? = null           // this file answers with an error
    private var gate: CompletableDeferred<Unit>? = null   // when set, s3 waits for it
    private val published = mutableListOf("s1", "s2", "s3")
    private val bytes = (1..9).associate { "s$it" to TestWebp.vp8(salt = it) }

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        lib = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
    }

    private fun saver(): DiscoverSaver {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            when {
                path.endsWith("/rest/v1/discover_packs") ->
                    respond(if (packPublic) """[{"id":"P","title":"Office","version":$version,"sticker_count":${published.size}}]""" else "[]",
                        HttpStatusCode.OK, json)
                path.endsWith("/rest/v1/rpc/discover_pack_stickers") ->
                    respond(published.joinToString(",", "[", "]") { """{"id":"$it","file_path":"$it.webp"}""" }, HttpStatusCode.OK, json)
                path.endsWith("/rest/v1/rpc/discover_pack_removals") ->
                    respond(removals.entries.joinToString(",", "[", "]") { (id, sha) ->
                        """{"sticker_id":"$id","sha256":"$sha"}"""
                    }, HttpStatusCode.OK, json)
                "/storage/v1/object/public/stickers/" in path && broken != null && path.endsWith(broken!!) ->
                    respondError(HttpStatusCode.NotFound)
                "/storage/v1/object/public/stickers/" in path -> {
                    if (path.endsWith("s3.webp")) gate?.await()
                    respond(bytes.getValue(path.substringAfterLast('/').removeSuffix(".webp")), HttpStatusCode.OK)
                }
                else -> respondError(HttpStatusCode.NotFound)
            }
        }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) } }
        return DiscoverSaver(lib, DiscoverClient.withHttp("https://feed.test", http))
    }

    @Test fun aStickerThatDidNotDownloadIsCountedAndArrivesLater() = runBlocking {
        val saver = saver()
        broken = "s2.webp"
        val saved = saver.savePack(RemotePack("P", "Office", version = 1, stickerCount = 3))
        assertEquals(1, saved.missing)
        assertEquals(2, lib.packStickers(saved.id).size)
        broken = null
        saver.refreshFollowed()
        assertEquals(3, lib.packStickers(saved.id).size)
    }

    @Test fun aStoppedDownloadLeavesNothingBehind() = runBlocking {
        gate = CompletableDeferred()
        val job = async { saver().savePack(RemotePack("P", "Office", version = 1, stickerCount = 3)) }
        delay(500)   // s1 and s2 are here, s3 is still coming
        job.cancelAndJoin()
        assertTrue(lib.stickers(StickerFilter()).isEmpty())
        assertEquals(null, lib.packByRemote("P"))
    }

    @Test fun updatesBringOnlyNewStickersAndKeepTheUsersEdits() = runBlocking {
        val saver = saver()
        val packId = saver.savePack(RemotePack("P", "Office", version = 1, stickerCount = 3)).id
        val (s1, s2, s3) = lib.packStickers(packId).map { it.id }
        assertEquals(setOf("s1", "s2", "s3"), lib.remoteOffered(packId))

        lib.removeFromPack(packId, listOf(s1))  // the user took one out of the pack
        lib.deleteStickers(listOf(s2))           // and deleted another

        version = 2; published += "s4"
        assertEquals(1, saver.refreshFollowed())
        val now = lib.packStickers(packId)
        assertEquals(listOf(s3), now.take(1).map { it.id })
        assertEquals(2, now.size, "only the new sticker arrived")
        assertTrue(now.none { it.id == s1 || it.id == s2 })
        assertTrue(lib.stickers(StickerFilter()).none { it.id == s2 }, "a deleted sticker stays deleted")
        assertEquals(2L, lib.remoteVersion(packId))

        // Nothing new: the next version changes nothing.
        version = 3
        saver.refreshFollowed()
        assertEquals(2, lib.packStickers(packId).size)
    }

    @Test fun explicitPackRemovalReachesSavedCopiesWithoutDeletingTheSticker() = runBlocking {
        lib.addSticker(bytes.getValue("s1"), Origin.IMPORT)
        val saver = saver()
        val packId = saver.savePack(RemotePack("P", "Office", version = 1, stickerCount = 3)).id
        val (first, second, third) = lib.packStickers(packId)
        assertEquals(Origin.IMPORT.name, first.origin, "The same file was already in the user's library")

        removals["s1"] = first.sha256
        packPublic = false
        assertEquals(1, saver.refreshFollowed())
        assertEquals(listOf(second.id, third.id), lib.packStickers(packId).map { it.id })
        assertEquals(first.id, lib.sticker(first.id)?.id)

        lib.setFollowUpdates(packId, false)
        removals["s2"] = second.sha256
        assertEquals(1, saver.refreshFollowed())
        assertEquals(listOf(third.id), lib.packStickers(packId).map { it.id })
        assertEquals(second.id, lib.sticker(second.id)?.id)
        assertEquals(0, saver.refreshFollowed(), "The same removal can be fetched again without touching the pack")
    }
}
