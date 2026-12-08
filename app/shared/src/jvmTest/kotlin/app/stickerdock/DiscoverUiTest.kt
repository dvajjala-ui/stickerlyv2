package app.stickerdock

import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.FeedPager
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchHistory
import app.stickerdock.host.Prefs
import app.stickerdock.ui.DiscoverUi
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Discover's session state: recent searches on the device, lists kept across screens, pack thumbnails. */
class DiscoverUiTest {
    private class MemoryPrefs : Prefs {
        val strings = mutableMapOf<String, String?>()
        override fun getBoolean(key: String, default: Boolean) = default
        override fun putBoolean(key: String, value: Boolean) {}
        override fun getString(key: String) = strings[key]
        override fun putString(key: String, value: String?) { if (value == null) strings.remove(key) else strings[key] = value }
    }

    private val requests = mutableListOf<String>()
    private val bodies = mutableListOf<String>()

    private fun ui(prefs: Prefs = MemoryPrefs(), previews: String? = null, failStickers: Boolean = false): DiscoverUi {
        val headers = headersOf(HttpHeaders.ContentType, "application/json")
        val engine = MockEngine { request ->
            val path = request.url.encodedPath.substringAfter("/rest/v1/")
            requests += path
            bodies += request.body.toByteArray().decodeToString()
            when {
                path == "rpc/pack_previews" && previews != null -> respond(previews, HttpStatusCode.OK, headers)
                path == "rpc/discover_pack_stickers" && !failStickers -> respond(
                    (1..7).joinToString(",", "[", "]") { """{"id":"s$it","file_path":"s$it.webp","rating":"${if (it == 2) "adult" else "general"}"}""" },
                    HttpStatusCode.OK, headers)
                else -> respond("""{"code":"PGRST202"}""", HttpStatusCode.NotFound, headers)
            }
        }
        val http = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) } }
        return DiscoverUi(DiscoverClient.withHttp("https://feed.test", http), prefs)
    }

    @Test fun recentSearchesLiveInTheDevicesSettingsAndNowhereElse() {
        val prefs = MemoryPrefs()
        val first = ui(prefs)
        first.noteSearch("gussa"); first.noteSearch("  office   memes "); first.noteSearch("GUSSA")
        assertEquals(listOf("GUSSA", "office memes"), first.history)
        assertEquals(first.history, ui(prefs).history, "the next start reads them back")
        first.forgetSearch("gussa")
        assertEquals(listOf("office memes"), ui(prefs).history)
        first.clearHistory()
        assertEquals(emptyList(), ui(prefs).history)
        assertFalse(SearchHistory.KEY in prefs.strings, "clearing leaves nothing behind")
        assertTrue(requests.isEmpty(), "history never touches the network")
    }

    @Test fun aListIsKeptWhileItsFiltersStayTheSame() {
        val ui = ui()
        var made = 0
        fun make() = FeedPager<RemoteSticker>(10, { it.id }) { _, _ -> emptyList() }.also { made++ }
        val first = ui.stickerPager(listOf(null, "ALL", "", false), ::make)
        assertSame(first, ui.stickerPager(listOf(null, "ALL", "", false), ::make), "back from a pack page: the same list, the same place")
        assertNotSame(first, ui.stickerPager(listOf("office", "ALL", "", false), ::make))
        assertNotSame(first, ui.stickerPager(listOf(null, "ALL", "", false), ::make), "only the current list is kept")
        assertEquals(3, made)
    }

    @Test fun seenPacksAndStickersOpenTheirPagesWithoutAFetch() {
        val ui = ui()
        assertNull(ui.pack(PACK))
        ui.keep(RemotePack(PACK, "Office"))
        ui.keep(RemoteSticker("s1", filePath = "s1.webp"))
        assertEquals("Office", ui.pack(PACK)?.title)
        assertEquals("s1.webp", ui.sticker("s1")?.filePath)
        repeat(300) { ui.keep(RemoteSticker("x$it", filePath = "x.webp")) }
        assertNull(ui.sticker("s1"), "the oldest are let go")
        assertEquals("x.webp", ui.sticker("x299")?.filePath)
    }

    @Test fun thumbnailsComeFromOneRequestWhenTheBackendHasIt() = runBlocking {
        val ui = ui(previews = """[{"pack_id":"$PACK","file_path":"a.webp","position":1},{"pack_id":"$PACK","file_path":"b.webp","position":2}]""")
        val full = RemotePack(PACK, "Office")
        val empty = RemotePack(OTHER, "Quiet", coverPath = "cover.webp")
        ui.loadPreviews(listOf(full, empty), includeAdult = false)
        assertTrue(ui.batchPreviews)
        assertEquals(listOf("a.webp", "b.webp"), ui.thumbs[ui.thumbKey(full)])
        assertEquals(listOf("cover.webp"), ui.thumbs[ui.thumbKey(empty)], "a pack the call says nothing about shows its cover")
        ui.loadPreviews(listOf(full, empty), includeAdult = false)
        ui.loadThumbs(full)
        assertEquals(listOf("rpc/pack_previews"), requests, "loaded once, and never per pack")
    }

    @Test fun anAdultPacksThumbnailsAreOnlyAskedForOnceTheViewerOptedIn() = runBlocking {
        val ui = ui(previews = """[{"pack_id":"$OTHER","file_path":"spicy.webp","position":1}]""")
        val general = RemotePack(PACK, "Office", coverPath = "cover.webp")
        val adult = RemotePack(OTHER, "Savage", rating = "adult", coverPath = "adult-cover.webp")
        // 18+ off: the 18+ pack is not asked for and nothing is remembered for it, not even its cover.
        ui.loadPreviews(listOf(general, adult), includeAdult = false)
        assertTrue("\"include_adult\":false" in bodies.single())
        assertTrue(PACK in bodies.single() && OTHER !in bodies.single())
        assertNull(ui.thumbs[ui.thumbKey(adult)])
        ui.loadPreviews(listOf(adult), includeAdult = false)
        assertEquals(1, requests.size, "an 18+ pack alone is no request while 18+ is off")
        // Opted in: it is asked for, and the call carries the setting.
        ui.loadPreviews(listOf(general, adult), includeAdult = true)
        assertEquals(2, requests.size)
        assertTrue("\"include_adult\":true" in bodies.last())
        assertTrue(OTHER in bodies.last() && PACK !in bodies.last(), "what is already loaded is not asked for again")
        assertEquals(listOf("spicy.webp"), ui.thumbs[ui.thumbKey(adult)])
    }

    @Test fun thumbnailsFallBackToEachPacksStickersThenToItsCover() = runBlocking {
        val ui = ui()
        val pack = RemotePack(PACK, "Office", coverPath = "cover.webp")
        ui.loadPreviews(listOf(pack), includeAdult = false)
        assertFalse(ui.batchPreviews, "rows are told to fetch their own")
        assertNull(ui.thumbs[ui.thumbKey(pack)])
        ui.loadThumbs(pack)
        assertEquals(listOf("s1.webp", "s3.webp", "s4.webp", "s5.webp", "s6.webp"), ui.thumbs[ui.thumbKey(pack)],
            "the first five, and never an 18+ sticker on a pack that is not 18+")
        // A newer version of the pack is a new key, so its thumbnails are fetched again.
        assertNull(ui.thumbs[ui.thumbKey(pack.copy(version = 2))])

        val offline = ui(failStickers = true)
        offline.loadThumbs(pack)
        assertEquals(listOf("cover.webp"), offline.thumbs[offline.thumbKey(pack)])
        offline.loadThumbs(RemotePack(OTHER, "No cover"))
        assertEquals(emptyList(), offline.thumbs[offline.thumbKey(RemotePack(OTHER, "No cover"))], "nothing to show, but no longer waiting")
    }

    private companion object {
        const val PACK = "11111111-1111-4111-8111-111111111111"
        const val OTHER = "22222222-2222-4222-8222-222222222222"
    }
}
