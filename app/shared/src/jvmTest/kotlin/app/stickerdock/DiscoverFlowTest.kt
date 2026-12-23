package app.stickerdock

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.SearchHistory
import app.stickerdock.host.HostActions
import app.stickerdock.host.ImportProgress
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.Prefs
import app.stickerdock.host.ReadySticker
import app.stickerdock.host.ReplyShare
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.Library
import app.stickerdock.library.StickerFiles
import app.stickerdock.ui.AppModel
import app.stickerdock.ui.DiscoverPackPage
import app.stickerdock.ui.DiscoverStickerPage
import app.stickerdock.ui.StickerDockRoot
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.StickerGestures
import app.stickerdock.ui.TypeChipText
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import app.stickerdock.ui.TopText
import app.stickerdock.ui.WallText
import app.stickerdock.ui.DiscoverScreen
import app.stickerdock.ui.Onboarding
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.Modifier
import androidx.compose.runtime.rememberCoroutineScope
import java.io.File
import org.jetbrains.skia.Image
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.EncodedImageFormat
import java.net.InetSocketAddress
import java.util.Properties
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Discover end to end on the desktop Compose runtime, against a local fake backend. By default the fake is the first
 * backend: the feed, packs and the first search function, and "not found" for every newer function, so those flows
 * prove the fallbacks. With `modern = true` it also has the five newer functions, as the live project does.
 *
 * Runs on the v2 test API, like UiSnapshotTest. The older runner carries the app's coroutines on after a network
 * answer on the network thread, where they write Compose state while the test thread lays out the frame: lists were
 * left half-updated and nothing further loaded. v2 queues them back to the UI thread, as the phone does.
 */
@OptIn(ExperimentalTestApi::class)
class DiscoverFlowTest {
    /** The fake backend. [down] makes every data request fail; images still load. */
    private class Feed(private val modern: Boolean) : AutoCloseable {
        @Volatile var down = false
        /** Whether enough happened to rank this week. */
        @Volatile var ranked = false
        /** Whether the owner has set up the Telegram bot. */
        @Volatile var telegram = false
        /** "Sticker 2" is a moving one, so the wall gives it the big place. */
        @Volatile var moving = false
        /** More than nought: the feed holds this many stickers, "Wall 1" onwards, in pages. */
        @Volatile var wall = 0
        /** Draws real-looking pictures, for the screenshots. */
        @Volatile var art = false
        /** Every request, as `path?query`. */
        val seen = CopyOnWriteArrayList<String>()
        /** What was posted to each function: its path and the JSON arguments. */
        val posted = CopyOnWriteArrayList<Pair<String, String>>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url get() = "http://127.0.0.1:${server.address.port}"

        private val stickers = (1..3).joinToString(",", "[", "]") { i ->
            """{"id":"${STICKER.replace('0', '0' + i)}","file_path":"$i.webp","caption":"Sticker $i","category":"office",
                "tags":["office","monday"],"credit":{"site":"Imgflip","url":"https://imgflip.com/i/$i"}}"""
        }
        private val movingStickers get() = stickers.replace("\"caption\":\"Sticker 2\"", "\"kind\":\"animated\",\"caption\":\"Sticker 2\"")

        private fun wallPage(query: String): String {
            fun number(name: String, or: Int) = Regex("(?:^|&)$name=(\\d+)").find(query)?.groupValues?.get(1)?.toInt() ?: or
            val from = number("offset", 0)
            return (from + 1..minOf(wall, from + number("limit", 60))).joinToString(",", "[", "]") { i ->
                """{"id":"${wallId(i)}","file_path":"${i % 10}-$i.webp","caption":"Wall $i","kind":"${if (i % 4 == 3) "animated" else "static"}","tags":["chai"],"credit":{"site":"Pinterest"}}"""
            }
        }

        private val general = listOf(
            """{"id":"$PACK","title":"Big feelings","category":"office","sticker_count":3,"film":"Hera Pheri"}""",
            """{"id":"$SECOND","title":"Office hours","category":"office","sticker_count":3}""")
        private val adult = """{"id":"$ADULT","title":"Savage replies","category":"dark","rating":"adult","sticker_count":3}"""

        private fun packs(query: String): String {
            val id = Regex("id=eq\\.([0-9a-f-]+)").find(query)?.groupValues?.get(1)
            val rows = when {
                id != null -> (general + adult).filter { "\"$id\"" in it }
                "kind=eq.animated" in query || "title=" in query -> emptyList()
                "rating=eq.general" in query -> general
                else -> general + adult
            }
            return rows.joinToString(",", "[", "]")
        }

        /** Two thumbnails for every pack asked for, in the order asked, with a gap in the positions. */
        private fun previews(body: String) = ID.findAll(body).map { it.value }.filter { it != ADULT || "\"include_adult\":true" in body }
            .joinToString(",", "[", "]") { """{"pack_id":"$it","file_path":"1.webp","position":1},{"pack_id":"$it","file_path":"2.webp","position":5}""" }

        /** The newer functions, when this backend has them. The new search understands one typo ("ofice"). */
        private fun newer(path: String, body: String): String? = if (!modern) null else when (path) {
            "/rest/v1/rpc/search_stickers_v2" -> if ("ofice" in body) stickers else "[]"
            "/rest/v1/rpc/search_packs" -> if ("ofice" in body) "[${general[1]}]" else "[]"
            "/rest/v1/rpc/related_packs" -> "[${if (PACK in body) general[1] else general[0]}]"
            "/rest/v1/rpc/related_stickers" -> stickers
            "/rest/v1/rpc/pack_previews" -> previews(body)
            // Two stickers are no ranking for a week; the month has all three.
            "/rest/v1/rpc/top_stickers" -> if (!ranked) "[]" else if ("\"p_days\":7," in body) stickers.substringBefore(",{\"id\":\"${STICKER.replace('0', '3')}") + "]" else stickers
            "/rest/v1/rpc/top_packs" -> if (ranked) "[${general[1]},${general[0]},$THIRD]" else "[]"
            else -> null
        }

        init {
            server.createContext("/") { exchange ->
                val path = exchange.requestURI.path
                val query = exchange.requestURI.query.orEmpty()
                val body = exchange.requestBody.readBytes().decodeToString()
                seen += "$path?$query"
                if (exchange.requestMethod == "POST") posted += path to body
                val answer = newer(path, body)
                when {
                    path.startsWith("/storage/") && art -> exchange.send(200, "image/png", WallArt.png(path.substringAfterLast('/').filter(Char::isDigit).toInt()))
                    path.startsWith("/storage/") ->
                        exchange.send(200, "image/webp", TestWebp.vp8(salt = path.substringAfterLast('/').first().digitToInt()))
                    path == "/functions/v1/telegram-pack" -> when {
                        !telegram -> exchange.send(503, "application/json", """{"error":"not_configured"}""".encodeToByteArray())
                        "file=" in query -> exchange.send(200, "image/webp", TestWebp.vp8(salt = query.last().digitToInt()))
                        else -> exchange.json("""{"name":"Cats","title":"Cats at work","stickers":[${(1..3).joinToString { """{"id":"t$it","kind":"still","emoji":"😂"}""" }},{"id":"t4","kind":"tgs","emoji":""}]}""")
                    }
                    down -> exchange.send(500, "application/json", """{"message":"down"}""".encodeToByteArray())
                    answer != null -> exchange.json(answer)
                    path == "/rest/v1/discover_packs" -> exchange.json(packs(query))
                    path == "/rest/v1/discover_stickers" -> exchange.json(when {
                        wall > 0 -> wallPage(query)
                        "kind=eq.animated" in query -> "[]"
                        else -> if (moving) movingStickers else stickers
                    })
                    path == "/rest/v1/rpc/discover_pack_stickers" -> exchange.json(stickers)
                    path == "/rest/v1/rpc/search_stickers" -> exchange.json(if ("office" in body) stickers else "[]")
                    else -> exchange.send(404, "application/json", """{"code":"PGRST202","message":"Could not find the function"}""".encodeToByteArray())
                }
            }
            server.start()
        }

        private fun HttpExchange.json(text: String) = send(200, "application/json", text.encodeToByteArray())

        private fun HttpExchange.send(code: Int, contentType: String, body: ByteArray) {
            responseHeaders.set("Content-Type", contentType)
            sendResponseHeaders(code, body.size.toLong())
            responseBody.use { it.write(body) }
        }

        override fun close() = server.stop(0)
    }

    private class Host : HostActions {
        val addedToWhatsApp = mutableListOf<String>()
        /** What reached the share sheet, one entry per sticker shared. */
        val shared = CopyOnWriteArrayList<ByteArray>()
        override fun shareStickerBytes(bytes: ByteArray) { shared += bytes }
        override val whatsApp = MutableStateFlow(WhatsAppState(listOf(
            WhatsAppTarget("0:com.whatsapp", "WhatsApp", "com.whatsapp", 0, TargetKind.WHATSAPP, ready = true))))
        override val importProgress = MutableStateFlow<ImportProgress?>(null)
        override val prefs = object : Prefs {
            val map = mutableMapOf<String, Any?>()
            override fun getBoolean(key: String, default: Boolean) = map[key] as? Boolean ?: default
            override fun putBoolean(key: String, value: Boolean) { map[key] = value }
            override fun getString(key: String) = map[key] as? String
            override fun putString(key: String, value: String?) { map[key] = value }
        }
        override suspend fun readySticker(bytes: ByteArray, format: OutsideSticker) = ReadySticker(bytes, null)
        val replies = Channel<ReplyShare>(Channel.UNLIMITED)
        override val replyShares = replies.receiveAsFlow()
        override val appVersion = "test"
        override val appId = "app.stickerdock.dev"
        override fun refreshWhatsApp() {}
        override fun addToWhatsApp(packId: String, targetId: String) {}
        override fun addToAllWhatsApps(packId: String) { addedToWhatsApp += packId }
        override fun importPhoneFolder() {}
        override fun importArchives() {}
        override fun importImages() {}
        override fun createFromPhoto() {}
        override fun createFromVideo() {}
        override fun cancelImport() {}
        override fun sharePack(packId: String) {}
        override fun exportBackup() {}
        override fun openKeyboardSettings() {}
        override fun pickKeyboard() {}
        override fun openKeyboardTest() {}
        override fun showMessage(text: String) {}
        override fun diagnostics() = ""
    }

    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private var current: Feed? = null

    /**
     * Starts the app on Home against a fresh fake backend and library. The window is a phone's width and taller than
     * one, so what a page puts below the fold (related packs, suggestions) is composed without scripted scrolling.
     */
    private fun flow(modern: Boolean = false, height: Int = 2000, width: Int = 640, dark: Boolean = false, script: ComposeUiTest.(feed: Feed, host: Host, library: Library) -> Unit) {
        DeepLinkInbox.pending.value?.let { DeepLinkInbox.consume(it) }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        var clock = 1_000L
        var seq = 0
        val library = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
        val host = Host().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        Feed(modern).use { feed ->
            current = feed
            val discover = DiscoverClient.create(feed.url, "dev")
            runDesktopComposeUiTest(width, height, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = dark) }
                }
                script(feed, host, library)
            }
        }
    }

    private fun ComposeUiTest.shows(text: String, substring: Boolean = true) =
        onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty()

    /** Every text and description on screen, for a failure message. */
    private fun ComposeUiTest.screen(): String {
        val found = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.forEach { found += "[$it]" }
            node.children.forEach(::walk)
        }
        onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().forEach(::walk)
        return found.joinToString(" | ").take(2500)
    }

    /** Waits for [condition]; when it never holds, the failure says what was on screen and what the backend was asked. */
    private fun ComposeUiTest.await(what: String, condition: () -> Boolean) = try {
        waitUntil(timeoutMillis = 30_000, condition = condition)
    } catch (e: ComposeTimeoutException) {
        throw AssertionError("$what never happened. ON SCREEN: ${screen()} REQUESTS: ${current?.seen?.joinToString(" , ")}", e)
    }

    private fun ComposeUiTest.waitFor(text: String, substring: Boolean = true) = await("“$text” on screen") { shows(text, substring) }

    private fun ComposeUiTest.tap(text: String, substring: Boolean = true) =
        onAllNodes(hasText(text, substring = substring) and hasClickAction()).onFirst().performClick()

    /** A clickable item of the open dropdown menu (a popup), so a chip with the same word behind it is never hit. */
    private fun ComposeUiTest.inMenu(text: String) =
        onAllNodes(hasText(text, substring = false) and hasClickAction() and hasAnyAncestor(isPopup()))

    private fun ComposeUiTest.tapDescribed(description: String) =
        onAllNodes(hasContentDescription(description) and hasClickAction()).onFirst().performClick()

    private fun ComposeUiTest.openDiscover() {
        tap("Discover", substring = false)
        waitFor("Big feelings")
    }

    /** Opens a pack's page and waits for its action bar, which only the page has. */
    private fun ComposeUiTest.openPack(title: String) {
        tap(title)
        waitFor("Save only", substring = false)
        waitFor("Tap a sticker to open it")
    }

    private fun ComposeUiTest.searchField() = onAllNodes(hasContentDescription("Search, or paste a pack code")).onFirst()

    /**
     * A sticker tile by its spoken name. Tiles are pressed through their accessibility actions: the fake backend's
     * pictures are not real stickers, and a tile that can't show its picture puts a "tap to try again" mark over itself.
     */
    private fun ComposeUiTest.tile(description: String): SemanticsNodeInteraction {
        await("the tile “$description”") { onAllNodes(hasContentDescription(description) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodes(hasContentDescription(description) and hasClickAction()).onFirst()
    }

    private fun ComposeUiTest.tapTile(description: String) = tile(description).performSemanticsAction(SemanticsActions.OnClick)

    private fun ComposeUiTest.holdTile(description: String) = tile(description).performSemanticsAction(SemanticsActions.OnLongClick)

    /** How far down the screen the first thing called [name] is. */
    private fun ComposeUiTest.top(name: String) =
        onAllNodes(hasText(name) or hasContentDescription(name)).onFirst().fetchSemanticsNode().positionInRoot.y

    @Test fun aPackOpensItsPageAStickerOpensItsPageAndATagRunsASearch() = flow { feed, host, _ ->
        openDiscover()
        // The first category chip is All: nothing is counted to rank a Trending by.
        assertTrue(shows("All", substring = false))
        assertFalse(shows("Trending", substring = false))
        // Browse is the wall of stickers with a slim strip of packs in it, the fresh one first. The wall is pictures only:
        // who made a sticker stands in its quick look and on its page.
        tile("Sticker 1")
        waitFor("Fresh pack", substring = false)
        assertTrue(shows("Office hours"))
        assertFalse(shows("From Imgflip"))
        assertTrue(top("Sticker 1") < top("Big feelings"), "stickers come before packs")
        assertFalse(shows("Browse", substring = false), "no tabs until a search or the full pack list needs them")
        // Still or moving is one Type chip at the head of the topics; its menu holds the three choices.
        tap(TypeChipText.TYPE, substring = false)
        listOf("All", "Still", "Moving").forEach { item ->
            await("“$item” in the type menu") { inMenu(item).fetchSemanticsNodes().isNotEmpty() }
        }
        inMenu("All").onFirst().performClick()
        await("the type menu to close") { !shows("Still", substring = false) }
        // The pack's page: title, count and motion, credit, the one action, and more like it.
        openPack("Big feelings")
        assertTrue(shows("3 stickers · Still · Office"))
        assertTrue(shows("Source: Imgflip"))
        assertTrue(shows("Add to WhatsApp") && shows("Save only"))
        waitFor("More like this")
        assertTrue(shows("Office hours"), "related packs fall back to the same category")
        assertFalse(shows("Savage replies"), "an 18+ pack is never a suggestion while 18+ is off")
        // Back returns to the list as it was: the packs were kept, not fetched again.
        tapDescribed("Back")
        waitFor(TypeChipText.TYPE, substring = false)
        waitFor("Big feelings")
        assertEquals(1, feed.seen.count { it.startsWith("/rest/v1/discover_packs?") && "offset" !in it && "category" !in it && "limit=20" in it },
            "the pack list is fetched once, not again on the way back")

        openPack("Big feelings")
        tapDescribed("Sticker 1")
        waitFor("Sticker", substring = false)   // the page's own bar title
        assertTrue(shows("Sticker 1") && shows("Send", substring = false) && shows("Save", substring = false))
        assertTrue(shows("Still · Office"))
        assertTrue(shows("Source: Imgflip"))
        assertTrue(shows("#office") && shows("#monday"))
        assertTrue(shows("More like this"))
        // More like this falls back to the sticker's category: the other two stickers, never the sticker itself.
        await("the related stickers") { onAllNodes(hasContentDescription("Sticker 2")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodes(hasContentDescription("Sticker 3")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(shows("Report this sticker"))
        // A tag is a search: Discover opens on it, with a count on each tab, and the search is remembered on the device.
        tap("#office", substring = false)
        waitFor("Stickers · 3", substring = false)
        waitFor("Packs · 0", substring = false)
        assertEquals("""["office"]""", host.prefs.getString(SearchHistory.KEY))
        assertEquals(1, feed.seen.count { it.startsWith("/rest/v1/rpc/search_stickers_v2") }, "the new search is tried first, once")
    }

    /**
     * Owner decision 9 Dec 2026: a tap opens a sticker's page and a long press shares it. Since 24 Dec a long press on
     * Discover's wall holds the sticker up instead, with Send one tap away; the pages behind it share at once as before.
     */
    @Test fun aTapOpensADiscoverStickerAndAHoldSharesItOnTheDiscoverPages() = flow { _, host, _ ->
        openDiscover()
        // A pack's page.
        openPack("Big feelings")
        holdTile("Sticker 2")
        await("the held sticker to reach the share sheet") { host.shared.size == 1 }
        assertFalse(shows("Report this sticker"), "a hold shares without opening the sticker's page")
        // The hint has done its job once a sticker was shared by holding it, here and on every later screen.
        await("the hint to go after the first hold") { !shows(StickerGestures.HINT) }
        assertTrue(host.prefs.getBoolean(AppModel.KEY_HELD_TO_SHARE))
        tapTile("Sticker 1")
        waitFor("Report this sticker")
        assertEquals(1, host.shared.size, "a tap opens the page and shares nothing")

        // The sticker's page: a related sticker, then the big sticker itself, held with a real finger.
        holdTile("Sticker 3")
        await("the related sticker to reach the share sheet") { host.shared.size == 2 }
        val big = hasContentDescription("Sticker 1") and SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and !hasClickAction()
        assertEquals(StickerGestures.SHARE, onAllNodes(big).onFirst().fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
        onAllNodes(big).onFirst().performTouchInput { longClick() }
        await("the big sticker to reach the share sheet") { host.shared.size == 3 }

        // The wall of stickers in the feed.
        tapDescribed("Back")
        await("the pack's page again") { shows("Save only", substring = false) && !shows("Report this sticker") }
        tapDescribed("Back")
        await("Discover again") { shows(TypeChipText.TYPE, substring = false) && !shows("Save only", substring = false) }
        await("the feed's stickers") { onAllNodes(hasContentDescription("Sticker 1")).fetchSemanticsNodes().isNotEmpty() }
        tapTile("Sticker 1")
        waitFor("Report this sticker")
        assertEquals(3, host.shared.size)
    }

    /** Owner, 24 Dec: Discover like Instagram, where holding a tile holds the picture up. */
    @Test fun aHoldOnTheWallShowsTheStickerLargeWithSendSaveAndLike() = flow { _, host, library ->
        openDiscover()
        waitFor(WallText.HINT, substring = false)
        assertEquals(WallText.PEEK, tile("Sticker 1").fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
        fun ComposeUiTest.peek() {
            holdTile("Sticker 1")
            waitFor("From Imgflip", substring = false)   // the credit, which the wall itself does not carry
        }
        fun ComposeUiTest.closed() = await("the quick look to close") { !shows("From Imgflip") }
        peek()
        assertTrue(host.shared.isEmpty() && !shows("Report this sticker"), "a hold neither sends nor opens the page")
        assertTrue(host.prefs.getBoolean("discover_peeked"))
        val rows = listOf("Send", "Save", "Like", WallText.MORE, WallText.REPORT).map { top(it) }
        assertEquals(rows.sorted(), rows, "Send first, then the rest in this order")
        val heart = hasText("Like") and hasClickAction() and isEnabled()
        await("the like row to be ready") { onAllNodes(heart).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(heart).onFirst().performClick()
        waitFor("Unlike", substring = false)
        tap("Send", substring = false)
        await("the sticker to reach the share sheet") { host.shared.size == 1 }
        closed()
        peek()
        tap("Save", substring = false)
        closed()
        await("the sticker in the library") { library.counts().values.sum() == 1L }
        peek()
        tap(WallText.REPORT, substring = false)
        waitFor("Report this sticker", substring = false)
        tap("Cancel", substring = false)
        await("the report to close") { !shows("Report this sticker") }
        // The picture itself leads to the page.
        peek()
        onAllNodes(hasContentDescription("Sticker 1") and hasClickAction() and hasAnyAncestor(isDialog())).onFirst().performClick()
        waitFor("Report this sticker")
    }

    @Test fun theSwipeFollowsTheWallWhenAMovingStickerTookTheBigPlace() = flow { feed, _, _ ->
        feed.moving = true
        fun big(caption: String) = onAllNodes(hasContentDescription(caption) and
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and !hasClickAction())
        openDiscover()
        val sizes = (1..3).map { tile("Sticker $it").fetchSemanticsNode().size.width }
        assertTrue(sizes[1] > sizes[0] * 1.9 && sizes[0] == sizes[2], "the moving one is the big one: $sizes")
        tapTile("Sticker 2")
        waitFor("Report this sticker")
        for ((from, to) in listOf("Sticker 2" to "Sticker 1", "Sticker 1" to "Sticker 3")) {
            await("$from in the middle") { big(from).fetchSemanticsNodes().isNotEmpty() }
            big(from).onFirst().performTouchInput { swipeLeft() }
            await("$to after $from") { big(to).fetchSemanticsNodes().isNotEmpty() && big(from).fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test fun theWallGoesOnAndTheDiscoverTabLeadsBackToItsTop() = flow(height = 1300) { feed, _, _ ->
        feed.wall = 130
        val list = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        fun position() = onAllNodes(list).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()
        tap("Discover", substring = false)
        tile("Wall 1")
        // Edge to edge: the first tile starts at the screen's left edge.
        assertEquals(0f, tile("Wall 3").fetchSemanticsNode().positionInRoot.x)
        listOf(14, 34).forEach { band ->
            // The page before was asked for, but on a slow machine it may not have arrived yet.
            await("band $band on the wall") { runCatching { onAllNodes(list).onFirst().performScrollToIndex(band) }.isSuccess }
            await("the page after band $band") { feed.seen.any { it.startsWith("/rest/v1/discover_stickers?") && "offset=${if (band == 14) 60 else 120}" in it } }
            waitForIdle()
        }
        assertTrue(position() > 0f)
        tap("Discover", substring = false)
        await("the top of the wall") { position() == 0f }
        tile("Wall 1")
    }

    /** Opt-in, like UiSnapshotTest: draws the wall in light and dark, on a phone and sideways, to look at. */
    @Test fun wallPictures() {
        if (System.getenv("STICKERDOCK_SNAPSHOTS") != "1") return
        val out = File("build/ui-snapshots").apply { mkdirs() }
        fun ComposeUiTest.shot(name: String) {
            repeat(8) { Thread.sleep(250); waitForIdle() }
            val roots = onAllNodes(isRoot())
            repeat(roots.fetchSemanticsNodes().size) { i ->
                File(out, "$name${if (i == 0) "" else "-popup"}.png").writeBytes(
                    Image.makeFromBitmap(roots[i].captureToImage().asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }
        for ((name, dark, size) in listOf(Triple("light", false, 720 to 1500), Triple("dark", true, 720 to 1500), Triple("sideways", true, 1560 to 720))) {
            flow(modern = true, width = size.first, height = size.second, dark = dark) { feed, host, _ ->
                feed.wall = 130; feed.art = true; feed.ranked = true
                host.prefs.putString(Onboarding.KEY_MOODS, "chai")
                tap("Discover", substring = false)
                tile("Wall 3")
                shot("wall-$name-1")
                val list = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst()
                list.performScrollToIndex(8); shot("wall-$name-2")
                list.performScrollToIndex(14); shot("wall-$name-3")
                if (name != "dark") list.performScrollToIndex(0)
                holdTile(if (name != "dark") "Wall 3" else "Wall 39"); shot("wall-$name-peek")
            }
        }
    }

    /** Stand-ins for what Discover holds: cut-outs with a white edge, and photo stills with a caption bar. */
    private object WallArt {
        fun png(seed: Int): ByteArray {
            val surface = Surface.makeRasterN32Premul(512, 512)
            val canvas = surface.canvas
            val hue = (seed * 47 % 360).toFloat()
            fun fill(color: Int) = Paint().apply { this.color = color; isAntiAlias = true }
            val main = java.awt.Color.HSBtoRGB(hue / 360, 0.55f, 0.85f)
            val deep = java.awt.Color.HSBtoRGB(hue / 360, 0.6f, 0.4f)
            val white = 0xFFFFFFFF.toInt()
            when (seed % 3) {
                0 -> {   // a cut-out face
                    canvas.drawCircle(256f, 256f, 236f, fill(white)); canvas.drawCircle(256f, 256f, 218f, fill(main))
                    canvas.drawCircle(180f, 220f, 26f, fill(deep)); canvas.drawCircle(332f, 220f, 26f, fill(deep))
                    canvas.drawArc(160f, 220f, 352f, 380f, 20f, 140f, false, fill(deep))
                }
                1 -> {   // a wide still
                    canvas.drawRRect(RRect.makeXYWH(8f, 90f, 496f, 332f, 24f), fill(white))
                    canvas.drawRRect(RRect.makeXYWH(16f, 98f, 480f, 316f, 18f), fill(deep))
                    canvas.drawCircle(256f, 230f, 84f, fill(main)); canvas.drawRect(Rect.makeXYWH(90f, 340f, 332f, 34f), fill(white))
                }
                else -> {   // a tall still
                    canvas.drawRRect(RRect.makeXYWH(80f, 8f, 352f, 496f, 24f), fill(white))
                    canvas.drawRRect(RRect.makeXYWH(88f, 16f, 336f, 480f, 18f), fill(main))
                    canvas.drawCircle(256f, 200f, 90f, fill(deep)); canvas.drawRect(Rect.makeXYWH(130f, 410f, 252f, 34f), fill(white))
                }
            }
            return surface.makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
        }
    }

    /** Owner, 24 Dec: Discover like Instagram. A sticker opened from the wall swipes on to the one beside it. */
    @Test fun aSwipeOnAStickersPageGoesToTheNextOneInTheWall() = flow { _, host, _ ->
        fun big(caption: String) = onAllNodes(hasContentDescription(caption) and
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and !hasClickAction())
        openDiscover()
        tapTile("Sticker 1")
        waitFor("Swipe for the next sticker")
        big("Sticker 1").onFirst().performTouchInput { swipeLeft() }
        await("the next sticker's page") { big("Sticker 2").fetchSemanticsNodes().isNotEmpty() && big("Sticker 1").fetchSemanticsNodes().isEmpty() }
        await("the hint to go after the first swipe") { !shows("Swipe for the next sticker") }
        assertTrue(host.prefs.getBoolean("discover_swiped"))
        assertEquals(0, host.shared.size, "a swipe shares nothing")
        // One Back leaves the row, however far it was swiped.
        tapDescribed("Back")
        await("Discover again") { shows(TypeChipText.TYPE, substring = false) && !shows("Report this sticker") }
    }

    @Test fun relatedStickersStartAtTheTopAndBackRestoresThePreviousScroll() = flow(height = 850) { _, _, _ ->
        val grid = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        fun scrollPosition() = onAllNodes(grid).fetchSemanticsNodes().singleOrNull()
            ?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke()
        fun hasPreview(caption: String) = onAllNodes(hasContentDescription(caption) and
            SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick) and !hasClickAction()).fetchSemanticsNodes().isNotEmpty()

        openDiscover()
        tapTile("Sticker 1")
        await("the first sticker at the top") { scrollPosition() == 0f && hasPreview("Sticker 1") }
        onAllNodes(grid).onFirst().performScrollToIndex(1)
        val related = tile("Sticker 2")
        val previousPosition = requireNotNull(scrollPosition())
        assertTrue(previousPosition > 0f, "the first sticker's page is scrolled")

        related.performSemanticsAction(SemanticsActions.OnClick)
        await("the second sticker at the top") { scrollPosition() == 0f && hasPreview("Sticker 2") }
        tapDescribed("Back")
        await("the first sticker's scroll position restored") { scrollPosition() == previousPosition }
        tapTile("Sticker 2")
        await("the second sticker reopened at the top") { scrollPosition() == 0f && hasPreview("Sticker 2") }
        tap("Back to Discover", substring = false)
        await("the Discover feed directly, where it was left") { shows(TypeChipText.TYPE, substring = false) && !shows("Back to Discover") }
    }

    /**
     * TODO 27: opening a related pack reused one page (launchSingleTop), which kept the old scroll and made Back skip
     * the pack it came from. A different pack now stacks its own page (like stickers), so Back returns to the first
     * pack, not to Discover — the same fix that makes the new page open at the top.
     */
    @Test fun aRelatedPackOpensItsOwnPageSoBackReturnsToTheFirstPack() = flow { _, _, _ ->
        openDiscover()
        tap("Big feelings")                 // Discover -> the first pack's page
        waitFor("More like this")
        tap("Office hours")                 // the first pack -> a different, related pack
        waitFor("More like this")           // the related pack's own page has loaded
        tapDescribed("Back")                // with the old reuse this skipped straight to Discover
        await("back on the first pack's page, not Discover") {
            shows("Add to WhatsApp") && !shows(TypeChipText.TYPE, substring = false)
        }
        tapDescribed("Back")                // and one more Back reaches Discover
        await("Discover again") { shows(TypeChipText.TYPE, substring = false) }
    }

    @Test fun likingADiscoverStickerShowsItInMineWithoutSavingIt() = flow { _, _, library ->
        openDiscover()
        tapTile("Sticker 1")
        val heart = hasContentDescription("Like sticker") and hasClickAction() and isEnabled()
        await("the like button to be ready") { onAllNodes(heart).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(heart).onFirst().performClick()
        await("the filled heart") { onAllNodes(hasContentDescription("Unlike sticker")).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(0L, library.counts().values.sum())

        tapDescribed("Back")
        tap("Mine", substring = false)
        tap("Liked", substring = false)
        waitFor("From Discover", substring = false)
        tapTile("Sticker 1")
        val unlike = hasContentDescription("Unlike sticker") and hasClickAction() and isEnabled()
        await("the persisted like") { onAllNodes(unlike).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(unlike).onFirst().performClick()
        tapDescribed("Back")
        waitFor("Nothing liked yet", substring = false)
    }

    @Test fun aSearchWithNoResultsOffersMoodsAndNewStickersAndRecentSearchesCanBeRemoved() = flow { _, host, _ ->
        openDiscover()
        searchField().performTextInput("zzzz")
        waitFor("No stickers for “zzzz” yet.")
        assertTrue(shows("Try a mood") && shows("gussa", substring = false))
        waitFor("Newest stickers")
        await("the newest stickers") { onAllNodes(hasContentDescription("Sticker 1")).fetchSemanticsNodes().isNotEmpty() }
        assertNull(host.prefs.getString(SearchHistory.KEY), "typing alone stores nothing")

        // A mood is one tap to another search, and that one is remembered.
        tap("gussa", substring = false)
        waitFor("No stickers for “gussa” yet.")
        assertEquals("""["gussa"]""", host.prefs.getString(SearchHistory.KEY))

        // Empty the field and tap into it: the recent search is there, removable.
        tapDescribed("Clear search")
        waitFor("Big feelings")
        searchField().performClick()
        waitFor("Recent", substring = false)
        assertTrue(shows("Clear all", substring = false))
        tapDescribed("Remove gussa from recent searches")
        await("the recent searches to go") { !shows("Recent", substring = false) }
        assertNull(host.prefs.getString(SearchHistory.KEY))
    }

    @Test fun aFailedLoadSaysSoAndRetriesAndMovingFiltersBothLists() = flow { feed, _, _ ->
        feed.down = true
        tap("Discover", substring = false)
        waitFor("Couldn't load.")
        feed.down = false
        tap("Try again", substring = false)
        waitFor("Big feelings")

        // The full pack list is one tap away and has the way back.
        tap(WallText.PACKS, substring = false)
        waitFor("Browse", substring = false)
        waitFor("That's every pack for now", substring = true)
        tap("Browse", substring = false)
        waitFor("Fresh pack", substring = false)

        // Moving is a backend filter on both lists; this feed has nothing moving, so the screen offers the way back.
        // The chip then says what it narrows to.
        tap(TypeChipText.TYPE, substring = false)
        waitFor("Moving", substring = false)
        tap("Moving", substring = false)
        waitFor("Clear filters", substring = false)
        assertTrue(onAllNodes(hasContentDescription("${TypeChipText.SPOKEN}: Moving")).fetchSemanticsNodes().isNotEmpty())
        assertTrue(feed.seen.any { it.startsWith("/rest/v1/discover_packs?") && "kind=eq.animated" in it })
        assertTrue(feed.seen.any { it.startsWith("/rest/v1/discover_stickers?") && "kind=eq.animated" in it })
        waitFor("Newest stickers")
        tap("Clear filters", substring = false)
        waitFor("Big feelings")
    }

    @Test fun savingFromThePackPageStoresThePackAndSaysSo() = flow { _, host, library ->
        openDiscover()
        openPack("Big feelings")
        tap("Save only", substring = false)
        // The first pack ever saved gets the full "Pack saved" page, on Home.
        waitFor("“Big feelings” is in My stickers")
        val saved = requireNotNull(library.packByRemote(PACK))
        assertEquals(3, library.packStickers(saved.id).size)
        assertTrue(host.addedToWhatsApp.isEmpty(), "Save only does not start WhatsApp")
    }

    @Test fun anAdultPackLinkShowsTheAgeGateAndNothingElseUntilConfirmed() = flow { _, host, _ ->
        waitFor("Search your stickers")
        DeepLinkInbox.post("stickerdock://pack/$ADULT")
        waitFor("18+ stickers", substring = false)
        assertFalse(shows("Savage replies"), "not even the title before the viewer confirms")
        tap("Not now", substring = false)
        await("the gate to close") { !shows("18+ stickers", substring = false) && shows("Search your stickers") }
        assertFalse(host.prefs.getBoolean(AppModel.KEY_ADULT))

        DeepLinkInbox.post("stickerdock://pack/$ADULT")
        waitFor("18+ stickers", substring = false)
        tap("I'm 18 or older", substring = false)
        waitFor("Savage replies")
        assertTrue(host.prefs.getBoolean(AppModel.KEY_ADULT))
        assertTrue(shows("18+"))
    }

    @Test fun withTheNewerFunctionsSearchThumbnailsAndRelatedComeFromThem() = flow(modern = true) { feed, _, _ ->
        openDiscover()
        // One request brings the thumbnails for the whole page of packs, and it carries the 18+ setting.
        await("the thumbnails request") { feed.posted.any { it.first.endsWith("/pack_previews") } }
        val previews = feed.posted.single { it.first.endsWith("/pack_previews") }.second
        assertTrue(PACK in previews && SECOND in previews, "both packs in one call")
        assertTrue("\"include_adult\":false" in previews)

        // A typo only the new search understands, in packs as well as stickers.
        searchField().performTextInput("ofice")
        waitFor("Packs · 1", substring = false)
        waitFor("Stickers · 3", substring = false)
        assertTrue(shows("Office hours"))
        assertFalse(shows("Big feelings"))
        val search = feed.posted.single { it.first.endsWith("/search_stickers_v2") }.second
        assertTrue("\"q\":\"ofice\"" in search && "\"include_adult\":false" in search)

        // The found pack's page: more like it comes from the function.
        openPack("Office hours")
        waitFor("More like this")
        assertTrue(shows("Big feelings"))
        val related = feed.posted.single { it.first.endsWith("/related_packs") }.second
        assertTrue(SECOND in related && "\"include_adult\":false" in related)

        assertTrue(feed.seen.none { it.startsWith("/rest/v1/rpc/search_stickers?") }, "the first search function is not needed")
        assertTrue(feed.seen.none { "title=" in it || "category=eq." in it }, "nor the title match, nor the category stand-in")
        assertEquals(1, feed.posted.count { it.first.endsWith("/pack_previews") }, "thumbnails already loaded are not asked for again")
    }

    /** Owner, 23 Dec: what people use and like most, with a place number; nothing when there is too little to rank. */
    @Test fun rankingsShowPlacesOnlyOnceThereIsEnoughToRank() = flow(modern = true, height = 2600) { feed, _, _ ->
        openDiscover()
        await("the ranking to be asked for") { feed.posted.count { it.first.endsWith("/top_stickers") } == 2 && feed.posted.any { it.first.endsWith("/top_packs") } }
        waitFor("Fresh pack", substring = false)
        assertFalse(shows("Top this") || shows("No. "), "no ranking is made up")
        feed.ranked = true
        // Another 18+ setting is another ranking, so it is asked for again; back on Discover it is there.
        tap("Profile", substring = false)
        tapDescribed("18+ humour")
        tap("I'm 18 or older")
        tap("Discover", substring = false)
        waitFor("Top this month", substring = false)     // two stickers are too few for the week
        // Packs say their place on their own strip; the third is only known from the ranking. The fresh one says so instead.
        waitFor("Chai break", substring = false)
        listOf(TopText.pack(1, 7), TopText.pack(3, 7), "Fresh pack").forEach { waitFor(it, substring = false) }
        listOf("Number 1", "Number 2").forEach { place ->
            assertEquals(1, onAllNodes(hasContentDescription(place)).fetchSemanticsNodes().size, place)
        }
        assertTrue(feed.posted.last { it.first.endsWith("/top_packs") }.second.contains("\"include_adult\":true"))
    }

    @Test fun aFilmPackNamesItsFilmAndATapSearchesForIt() = flow(modern = true) { feed, _, _ ->
        openDiscover()
        openPack("Big feelings")
        assertTrue(shows("Film: Hera Pheri"))
        tap("Film: Hera Pheri")
        await("the search for the film") { feed.posted.any { it.first.endsWith("/search_packs") && "Hera Pheri" in it.second } }
    }

    @Test fun aTelegramLinkPastedInSearchOrSharedToTheAppBringsThePackIn() = flow { feed, host, library ->
        openDiscover()
        searchField().performTextInput("https://t.me/addstickers/Cats")
        waitFor("Telegram import isn't switched on yet.", substring = false)
        assertTrue(library.packs().isEmpty())
        tap("Close", substring = false)
        await("the sheet to close") { !shows("Telegram import") }

        // The bot is there now. This time a message with the link is shared to the app: no chat to answer.
        feed.telegram = true
        host.replies.trySend(ReplyShare.Text("Look: https://t.me/addstickers/Cats"))
        waitFor("Cats at work", substring = false)
        assertTrue(shows("4 stickers on Telegram"))
        assertTrue(shows("1 sticker can't be brought over"))
        tap("Bring in 3", substring = false)
        waitFor("3 stickers added. 1 sticker can't be brought over")
        assertTrue(feed.seen.none { "file=t4" in it }, "what can't be used is not downloaded")
        val pack = library.packs().single()
        assertEquals("Cats at work" to 3, pack.name to pack.count)
        tap("Open pack", substring = false)
        waitFor("by Telegram")
        assertTrue(feed.posted.none { "count_sticker_use" in it.first }, "nobody else hears of it")
    }

    /** The counts come from the sync package; here a stand-in answers, so the page's own rules are what is checked. */
    @Test fun likeCountsStandNextToTheHeartFromThreeOnAndOfflineShowsNone() {
        val library = Library(StickerDatabase(JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties()).also(StickerDatabase.Schema::create)),
            MemoryFiles(), now = { 1_000L }, newId = { "id" })
        Feed(modern = true).use { feed ->
            current = feed
            val app = AppModel(Host(), library, DiscoverClient.create(feed.url, "dev"))
            val asked = CopyOnWriteArrayList<List<String>>()
            app.discoverUi.likeCounts = { ids ->
                asked += ids
                mapOf(STICKER.replace('0', '1') to 12, STICKER.replace('0', '2') to 2)
            }
            var page by mutableStateOf("pack")
            val owner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
            runDesktopComposeUiTest(640, 2000, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f), LocalViewModelStoreOwner provides owner) {
                        StickerDockTheme(false) {
                            if (page == "pack") DiscoverPackPage(app, PACK, {}, {}, {}, {}, {}, {}, {})
                            else DiscoverStickerPage(app, page, {}, {}, {}, {})
                        }
                    }
                }
                await("the count on the pack page") { onAllNodes(hasContentDescription("12 likes")).fetchSemanticsNodes().size == 1 }
                assertEquals(3, asked.single().size, "one request for the whole pack")
                assertTrue(onAllNodes(hasContentDescription("2 likes")).fetchSemanticsNodes().isEmpty(), "too few to show")
                app.discoverUi.likeCounts = { error("offline") }
                page = STICKER.replace('0', '1')
                await("the count by the heart") { shows("Report this sticker") && onAllNodes(hasContentDescription("12 likes")).fetchSemanticsNodes().size == 1 }
                page = STICKER.replace('0', '2')
                await("the page without a count") { shows("Report this sticker") && onAllNodes(hasContentDescription("likes", substring = true)).fetchSemanticsNodes().isEmpty() }
            }
        }
    }

    /** The wall shows a count only where one really came back, and asks once for each page. */
    @Test fun likeCountsOnTheWallComeFromOneRequest() = flow { feed, _, library ->
        val app = AppModel(Host(), library, DiscoverClient.create(feed.url, "dev"))
        val asked = CopyOnWriteArrayList<List<String>>()
        app.discoverUi.likeCounts = { ids -> asked += ids; mapOf(STICKER.replace('0', '1') to 1_234, STICKER.replace('0', '2') to 2) }
        var here by mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                StickerDockTheme(false) { if (here) DiscoverScreen(app, Modifier, rememberCoroutineScope(), {}, {}) }
            }
        }
        await("the count") { onAllNodes(hasContentDescription("1.2k likes")).fetchSemanticsNodes().size == 1 }
        assertEquals(1, onAllNodes(hasContentDescription("likes", substring = true)).fetchSemanticsNodes().size, "a low or unknown count is not shown")
        here = false; waitForIdle(); here = true
        await("the count again") { onAllNodes(hasContentDescription("1.2k likes")).fetchSemanticsNodes().size == 1 }
        assertEquals(1, asked.size, "coming back asks nothing twice")
    }

    private companion object {
        const val THIRD = """{"id":"55555555-5555-4555-8555-555555555555","title":"Chai break","category":"funny","sticker_count":3}"""
        const val PACK = "11111111-1111-4111-8111-111111111111"
        const val SECOND = "22222222-2222-4222-8222-222222222222"
        const val ADULT = "44444444-4444-4444-8444-444444444444"
        /** Sticker ids are this with every 0 replaced by the sticker's number. */
        const val STICKER = "a000000a-0000-4000-8000-00000000000a"
        fun wallId(i: Int) = "b${i.toString().padStart(7, '0')}-0000-4000-8000-00000000000b"
        val ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}
