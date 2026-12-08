package app.stickerdock

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.stickerdock.ui.KeyboardPanel
import app.stickerdock.ui.PanelSticker
import app.stickerdock.ui.PanelTab
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.host.DualState
import app.stickerdock.host.HostActions
import app.stickerdock.host.ImportProgress
import app.stickerdock.host.Prefs
import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.ui.AppModel
import app.stickerdock.ui.StickerDockRoot
import app.stickerdock.ui.StickerDockTheme
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.map.Mapper
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.net.InetSocketAddress
import java.util.Properties
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Renders the shared screens to PNG on the JVM (Compose Desktop + Skia), so layouts can be reviewed without a phone.
 * Opt-in: `STICKERDOCK_SNAPSHOTS=1 gradlew :shared:jvmTest --tests '*UiSnapshotTest*'`. Stickers come from
 * `work/dev-feed/stickers`; Discover shots need `tools/dev_discover.py` on :8787. Output: `shared/build/ui-snapshots/`.
 * Desktop fonts differ a little from Android; spacing, wrapping and states are what to look at.
 *
 * Runs on the v2 test API on purpose. The older `runDesktopComposeUiTest` runs the app's coroutines on an unconfined
 * test dispatcher: a library flow that fetches its rows on `Dispatchers.Default` then carries on, and writes Compose
 * state, on that worker thread while the UI thread lays out the frame. Home's list was left half-updated that way
 * (an empty row where "Just added" belonged) and `replyScreenshotReview…` failed. v2 queues coroutines back to the
 * UI thread, as the phone does; what the library answers therefore arrives a frame or two later, so lookups wait
 * for their node ([action]) instead of expecting it in the same frame.
 */
@OptIn(ExperimentalTestApi::class)
class UiSnapshotTest {
    private val out = File("build/ui-snapshots").apply { mkdirs() }

    // Each test gets the runner's one-minute budget, so the tour is split in two.
    @Test fun libraryWhatsAppAndDiscover() = app { _ ->
        settle(); shot("00-welcome-dark")
        tap("Let's go"); settle(); shot("00-home-dark")
        tab("Mine"); settle(); shot("01-library")
        tap("Packs"); settle(); shot("02-packs")
        tap("Cricket"); settle(); shot("03-pack")
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        tab("WhatsApp"); settle(); shot("04-whatsapp")
        step { scrollList().performScrollToIndex(5) }; settle(1); shot("05-whatsapp-shelf")
        tab("Discover"); settle(seconds = 3); shot("06-discover")
        // Scroll in steps so each page load can finish, then jump to the last item (footer).
        listOf(40, 61, 100).forEach { step { scrollList().performScrollToIndex(it) }; settle(seconds = 3) }
        shot("07-discover-page3")
        for (index in 200 downTo 100) if (step { scrollList().performScrollToIndex(index) }.isSuccess) break
        settle(1); shot("08-discover-end")
    }

    @Test fun sortSettingsAndDuplicates() = app { _ ->
        settle(1)
        tap("Let's go"); settle(1)
        tab("Mine"); settle(1)
        tap("Newest"); settle(1); shot("09-sort-menu")
        tap("Most used"); settle(1)
        onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick(); settle(1); shot("10-settings")
        action("Find duplicates").performScrollTo().performClick(); settle(); shot("11-duplicates")
        tap("Merge all"); settle(); shot("12-duplicates-merged")
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        // Long-press opens the send-first sheet; "Select multiple" starts the bulk selection.
        step { onAllNodes(hasContentDescription("Monday", substring = true) and hasClickAction()).onFirst().performTouchInput { longClick() } }; settle(1)
        shot("13-sticker-sheet")
        step { onAllNodes(hasContentDescription("More") and hasClickAction()).onLast().performClick() }; settle(1)
        step { onAllNodes(hasText("Select multiple") and hasClickAction()).onFirst().performClick() }; settle(1)
        shot("14-selection")
        step { onAllNodes(hasContentDescription("More actions") and hasClickAction()).onFirst().performClick() }; settle(1)
        shot("15-selection-more")
    }

    @Test fun paperNavigationAtNarrowPhoneWidth() {
        val library = libraryWith(emptyList())
        val host = FakeHost()
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(640, 1180, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    StickerDockRoot(host, library, discover, dark = false)
                }
            }
            action("Let's go").assertIsDisplayed()
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-01-welcome-320dp")
            tap("Let's go")
            homeSearch().assertIsDisplayed()
            assertTrue(host.prefs.getBoolean(AppModel.KEY_WELCOME))
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-02-home-320dp")
            // The centre Create button opens the maker sheet; "as they are" imports pictures without editing.
            onAllNodes(hasContentDescription("Make a sticker") and hasClickAction()).onFirst().performClick()
            tap("Use pictures as they are")
            assertEquals(1, host.imageImports)
            action("Find a reply").performScrollTo().performClick()
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("reply-entry-320dp")
            action("Warm").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("No warm stickers in your library yet.")).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("No warm stickers in your library yet.")).onFirst().performScrollTo().assertIsDisplayed()
            action("Try an example").performScrollTo().performClick()
            action("Find stickers").performScrollTo().performClick()
            action("Copy reply").performScrollTo().assertIsDisplayed()
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-03-reply-320dp")
            action("Clear message").performScrollTo().performClick()
            onAllNodes(hasText("Copy reply") and hasClickAction()).assertCountEquals(0)
            back()
            tab("WhatsApp")
            // The keyboard is surfaced plainly, and no raw developer commands (adb) leak into the setup screen.
            onAllNodes(hasText("StickerDock keyboard")).onFirst().assertIsDisplayed()
            onAllNodes(hasText("adb", substring = true)).assertCountEquals(0)
            onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick()
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-04-settings-320dp")
            action("Reduce motion").performScrollTo().performClick()
            assertTrue(host.prefs.getBoolean(AppModel.KEY_REDUCE_MOTION))
            assertFalse(host.prefs.getBoolean("notify_digest"))   // notifications start Off
            action("Weekly digest").performScrollTo().performClick()
            assertTrue(host.prefs.getBoolean("notify_digest"))
            onAllNodes(hasText("What's new") and hasClickAction()).onFirst().performScrollTo().performClick()
            onAllNodes(hasText("Recent updates")).onFirst().assertIsDisplayed()
            assertTrue(host.prefs.getString("whats_new_seen") != null)
            back()
            action("Private vault").performScrollTo().performClick()
            tap("Open vault")
            onAllNodes(hasText("Private vault")).onFirst().assertIsDisplayed()
            tap("Close vault")
            onAllNodes(hasText("My stickers") and !hasClickAction()).onFirst().assertIsDisplayed()
        }
    }

    @Test fun sharedPackLinkOpensThePackOrFailsGracefully() {
        val library = libraryWith(emptyList())
        val added = library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Kya baat hai") as AddResult.Added
        val packId = library.createPack("Office Ke Dukh", StickerKind.STATIC, remoteId = "sharedpack1")
        library.addToPack(packId, listOf(added.id))
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(640, 1180, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    StickerDockRoot(host, library, discover, dark = false)
                }
            }
            homeSearch().assertIsDisplayed()
            // A shared link (stickerdock://pack/<id>, or the storefront's ?pack=<id>) lands the viewer on that pack.
            DeepLinkInbox.post("stickerdock://pack/sharedpack1")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Office Ke Dukh")).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("Office Ke Dukh")).onFirst().assertIsDisplayed()
            // An unknown or taken-down id never dead-ends on the wrong pack: it returns to a home surface with a plain note.
            DeepLinkInbox.post("stickerdock://pack/doesnotexist")
            waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText("available right now", substring = true)).fetchSemanticsNodes().isNotEmpty() ||
                    onAllNodes(hasText("Office Ke Dukh")).fetchSemanticsNodes().isEmpty()
            }
        }
    }

    @Test fun replyScreenshotReviewRequiresConfirmationAndFiltersPrivateStickers() {
        val library = libraryWith(emptyList())
        library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Calendar nod")
        library.addSticker(TestWebp.vp8(salt = 2), Origin.IMPORT, label = "Private calendar", vault = true)
        library.addSticker(TestWebp.vp8(salt = 3), Origin.IMPORT, label = "Adult calendar", rating = Rating.ADULT)
        val host = FakeHost(ReplyScreenshot.Lines(listOf("Can we move the call to tomorrow?"))).apply {
            prefs.putBoolean(AppModel.KEY_WELCOME, true)
            prefs.putBoolean(AppModel.KEY_ADULT, true)
        }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(640, 1180, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    StickerDockRoot(host, library, discover, dark = true)
                }
            }
            // The library loads off the main thread; Home shows the "Just added" strip once it has answered.
            runCatching { waitUntil(timeoutMillis = 30_000) { onAllNodes(hasText("Just added")).fetchSemanticsNodes().isNotEmpty() } }
                .onFailure { File("build/debug-tree.txt").writeText(onAllNodes(isRoot()).onFirst().printToString(maxDepth = 40)); throw it }
            onAllNodes(hasText("Just added")).onFirst().performScrollTo().assertIsDisplayed()
            action("Find a reply").performScrollTo().performClick()
            tap("Choose screenshot")
            tap("Can we move the call to tomorrow?")
            onAllNodes(hasText("Copy reply") and hasClickAction()).assertCountEquals(0)
            action("Find stickers").performScrollTo().performClick()
            val suggestion = hasContentDescription("Calendar nod") and hasClickAction()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(suggestion).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("Private calendar") or hasText("Adult calendar")).assertCountEquals(0)
            onAllNodes(suggestion).onFirst().performScrollTo().performClick()
            // Zero friction: tapping a suggestion sends it straight away (no preview step in between).
            assertEquals(1, host.sharedStickers.size)
        }
    }

    @Test fun paperShowsSuccessAfterTheFirstDiscoverPackIsStored() {
        val library = libraryWith(emptyList())
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val fixtures = (1..3).map { TestWebp.vp8(salt = it) }
        server.createContext("/rest/v1/discover_packs") { request ->
            val json = """[{"id":"warm","title":"Big feelings","sticker_count":3}]"""
            request.respond("application/json", json.encodeToByteArray())
        }
        server.createContext("/rest/v1/rpc/discover_pack_stickers") { request ->
            val json = fixtures.indices.joinToString(",", "[", "]") { i ->
                """{"id":"sticker-$i","file_path":"$i.webp","caption":"Sticker ${i + 1}"}"""
            }
            request.respond("application/json", json.encodeToByteArray())
        }
        fixtures.forEachIndexed { i, bytes ->
            server.createContext("/storage/v1/object/public/stickers/$i.webp") { request ->
                request.respond("image/webp", bytes)
            }
        }
        server.start()
        try {
            val discover = DiscoverClient.create("http://127.0.0.1:${server.address.port}", "dev")
            clearLinkInbox()
        runDesktopComposeUiTest(640, 1180, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) {
                        StickerDockRoot(host, library, discover, dark = false)
                    }
                }
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodes(hasText("Big feelings") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
                }
                // Content-first Home: fresh Discover packs surface as cards under a "Fresh packs" header.
                assertTrue(onAllNodes(hasText("Fresh packs")).fetchSemanticsNodes().isNotEmpty())
                action("Big feelings").performScrollTo().performClick()
                tap("Save only")
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodes(hasText("Pack saved")).fetchSemanticsNodes().isNotEmpty()
                }
                val saved = requireNotNull(library.packByRemote("warm"))
                assertEquals(3, library.packStickers(saved.id).size)
                assertTrue(host.prefs.getBoolean(AppModel.KEY_PACK_CELEBRATION))
                if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-05-first-pack-320dp")
                tap("See all my packs")
                action("Big feelings").assertIsDisplayed()
            }
        } finally {
            server.stop(0)
        }
    }

    /** ★ Saved → "Add to WhatsApp": the line says which ones go, the button builds the pack and hands it to the host. */
    @Test fun savedViewAddsItsNewestStickersToWhatsApp() {
        val library = libraryWith(emptyList())
        val saved = (1..4).map { n ->
            (library.addSticker(TestWebp.vp8(salt = n), Origin.IMPORT, label = "Saved $n") as AddResult.Added).id
                .also { library.setFavorite(it, true) }
        }
        library.addSticker(TestWebp.vp8(salt = 9), Origin.IMPORT, label = "Not saved")
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Mine")
            tap("★ Saved")
            awaitText("Goes to WhatsApp: 4 still stickers.")
            tap("Add to WhatsApp")
            waitUntil(timeoutMillis = 5_000) { host.addedToAll.isNotEmpty() || host.addedToOne.isNotEmpty() }
            // One pack, the saved stickers newest first, offered through the same host call a pack page uses.
            val pack = library.packs().single { it.origin == Library.STARRED }
            assertEquals(saved.reversed(), library.packStickers(pack.id).map { it.id })
            assertTrue(pack.onShelf)
            assertEquals(listOf(pack.id), host.addedToAll)
            assertTrue(host.addedToOne.isEmpty())
            // WhatsApp has it everywhere and nothing new was saved: the button gives way to the state.
            host.whatsApp.value = host.whatsApp.value.copy(added = mapOf(pack.id to setOf("0:com.whatsapp", "95:com.whatsapp")))
            awaitText("In WhatsApp ✓ · up to date")
            onAllNodes(hasText("Add to WhatsApp") and hasClickAction()).assertCountEquals(0)
        }
    }

    /** Phone check 8 Dec: empty lists said nothing useful, and "drma" did not find "drama". */
    @Test fun emptyListsOfferTheWayOutAndSearchForgivesATypo() {
        val library = libraryWith(emptyList())
        library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Full drama")
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        val sticker = hasContentDescription("Full drama") and hasClickAction()
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Mine")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(sticker).fetchSemanticsNodes().isNotEmpty() }
            // Nothing saved yet: how to save, and the way back to the stickers.
            tap("★ Saved")
            awaitText("Nothing saved yet")
            tap("Show all stickers")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(sticker).fetchSemanticsNodes().isNotEmpty() }
            // A word that matches nothing says so; with one letter missing ("drma") the sticker is found again.
            val search = onAllNodes(hasSetTextAction()).onFirst()
            search.performTextInput("zzzz")
            awaitText("Nothing for “zzzz”")
            onAllNodes(sticker).assertCountEquals(0)
            search.performTextReplacement("drma")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(sticker).fetchSemanticsNodes().isNotEmpty() }
            // The empty search offers to clear itself.
            search.performTextReplacement("zzzz")
            awaitText("Nothing for “zzzz”")
            tap("Clear search")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(sticker).fetchSemanticsNodes().isNotEmpty() }
            // No packs yet: the empty list starts one.
            tap("Packs")
            awaitText("No packs yet")
            tap("New pack")
            onAllNodes(hasSetTextAction()).onLast().performTextInput("Office pain")
            tap("Create pack")
            waitUntil(timeoutMillis = 5_000) { library.packs().any { it.name == "Office pain" } }
            // The new pack opens, empty, with its own next step.
            awaitText("This pack is empty")
            action("Add stickers").assertIsDisplayed()
        }
    }

    /**
     * Phone check 8 Dec: labels on Home were cut off ("Keyboard on — every sticker works in every acco…", a pack name
     * after 14 letters). At the default font size and at 1.3 the fixed labels must show in full.
     */
    @Test fun homeLabelsAreNotCutOffAtLargeFontSizes() {
        listOf(1f, 1.3f).forEach { fontScale ->
            listOf(false, true).forEach { withPack ->
                val library = libraryWith(emptyList())
                if (withPack) {
                    val id = (library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Kya baat hai") as AddResult.Added).id
                    library.addToPack(library.createPack("Office Ke Dukh", StickerKind.STATIC), listOf(id))
                }
                val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
                val discover = DiscoverClient.create("", "")
                clearLinkInbox()
                runDesktopComposeUiTest(720, 2000, testTimeout = 3.minutes) {
                    setContent {
                        CompositionLocalProvider(LocalDensity provides Density(2f, fontScale)) {
                            StickerDockRoot(host, library, discover, dark = false)
                        }
                    }
                    val labels = listOf("lol", "Find a reply", "Paste a message, get the sticker that answers it",
                        "Add your first pack to WhatsApp", "Keyboard on — every sticker works in every account") +
                        if (withPack) listOf("Office Ke Dukh") else listOf("Start your collection", "From WhatsApp", "Make one")
                    awaitText(labels.last())
                    labels.forEach { label -> assertNotCutOff(label, "font scale $fontScale") }
                }
            }
        }
    }

    /**
     * The check itself: it must catch a label that is cut, and leave a short one alone in a wide box or an endless row.
     * Inside the app's theme, like the labels it is used on (see [cutOff] for why that matters).
     */
    @Test fun theCutOffCheckCatchesCutLabelsAndOnlyThose() {
        runDesktopComposeUiTest(400, 400) {
            setContent {
                StickerDockTheme(dark = false) {
                    Column {
                        Text("short")
                        Row(Modifier.horizontalScroll(rememberScrollState())) { Text("in a row") }
                        Box(Modifier.width(80.dp)) { Text("wraps onto as many lines as it needs") }
                        Box(Modifier.width(80.dp)) { Text("this one ends in three dots", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        Box(Modifier.width(80.dp)) { Text("this one loses its second line", maxLines = 1) }
                        Box(Modifier.size(80.dp, 10.dp)) { Text("too tall for its box") }
                    }
                }
            }
            val whole = listOf("short", "in a row", "wraps onto as many lines as it needs")
            val cut = listOf("this one ends in three dots", "this one loses its second line", "too tall for its box")
            val verdicts = (whole + cut).associateWith { cutOff(it, "self-check") }
            assertTrue(whole.all { verdicts[it] == null } && cut.all { verdicts[it] != null }, verdicts.entries.joinToString("\n"))
        }
    }

    /** Fails when a text on screen needed more lines than it was given (an ellipsis included) or is taller than its box. */
    private fun ComposeUiTest.assertNotCutOff(text: String, where: String) {
        val why = cutOff(text, where)
        assertTrue(why == null, "“$text” is cut off ($where): it $why")
    }

    /**
     * What keeps [text] from showing in full, or null when all of it shows. For a plain string the semantics lay the
     * text out a second time, at the widest width it was offered, so two of that layout's own answers cannot be used:
     * `hasVisualOverflow` counts every label narrower than that width, a three-letter chip included, as overflowing,
     * and the height only matches the first layout when the style sets a line height, as all of the app's do (a bare
     * `Text` outside the theme comes out two pixels a line taller the second time). On desktop `isLineEllipsized` is
     * always false; an ellipsis shows up as a line limit that was hit.
     */
    private fun ComposeUiTest.cutOff(text: String, where: String): String? {
        val nodes = onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty(), "“$text” is not on screen ($where)")
        return nodes.firstNotNullOfOrNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            assertTrue(layouts.isNotEmpty(), "“$text” has no text layout ($where)")
            layouts.firstNotNullOfOrNull { layout ->
                val paragraph = layout.multiParagraph
                val detail = "box ${layout.size}, text ${paragraph.width} x ${paragraph.height}, ${layout.lineCount} lines, " +
                    "limit ${layout.layoutInput.maxLines}, ${layout.layoutInput.constraints}"
                when {
                    paragraph.didExceedMaxLines -> "needs more lines than it may use ($detail)"
                    layout.size.height < paragraph.height -> "is taller than its box ($detail)"
                    else -> null
                }
            }
        }
    }

    /** Waits until [text] is on screen. */
    private fun ComposeUiTest.awaitText(text: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun com.sun.net.httpserver.HttpExchange.respond(contentType: String, body: ByteArray) {
        requestBody.close()
        responseHeaders.set("Content-Type", contentType)
        sendResponseHeaders(200, body.size.toLong())
        responseBody.use { it.write(body) }
    }

    /** The sticker keyboard panel at phone width (310 dp tall, as the IME shows it). */
    @Test fun keyboardPanel() {
        if (System.getenv("STICKERDOCK_SNAPSHOTS") != "1") return
        val fixtures = File("../../work/dev-feed/stickers").listFiles { f -> f.extension == "webp" }.orEmpty().sortedBy { it.name }
        require(fixtures.size >= 6)
        val models = fixtures.map { it.readBytes() }
        val stickers = models.mapIndexed { i, bytes -> PanelSticker("s$i", listOf("Chai pe charcha", "Kya baat hai", "Monday")[i % 3], bytes, i % 2 == 0) }
        val tabs = listOf(PanelTab("for_you", "For you"), PanelTab("favorites", "Favourites", symbol = "★"),
            PanelTab("recent", "Recent", symbol = "🕘")) +
            listOf("Office Ke Dukh", "From WhatsApp", "Cricket", "Bollywood", "Chai time", "Party", "Exam season")
                .mapIndexed { i, name -> PanelTab("pack:$i", name, icon = models[i % models.size]) }
        runDesktopComposeUiTest(720, 620) {
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) {
                    var selected by remember { mutableStateOf("for_you") }
                    var searching by remember { mutableStateOf(false) }
                    var query by remember { mutableStateOf("") }
                    KeyboardPanel(tabs, selected, if (searching) stickers.take(5) else stickers, searching, query,
                        onSelectTab = { selected = it }, onSearching = { searching = it }, onQuery = { query = it },
                        onSend = {}, onSwitchKeyboard = {}, modifier = Modifier.fillMaxSize())
                }
            }
            settle(1); shot("20-keyboard")
            step { onAllNodes(hasContentDescription("Office Ke Dukh") and hasClickAction()).onFirst().performClick() }; settle(1)
            shot("21-keyboard-pack-tab")
            step { onAllNodes(hasContentDescription("Kya baat hai") and hasClickAction()).onFirst().performTouchInput { longClick() } }; settle(1)
            shot("22-keyboard-preview")
            step { onAllNodes(hasText("Send") and hasClickAction()).onFirst().performClick() }; settle(1)
            tap("🔍"); settle(1)
            listOf("c", "h", "a").forEach { key -> step { onAllNodes(hasText(key) and hasClickAction()).onFirst().performClick() } }
            settle(1); shot("23-keyboard-search")
        }
    }

    private fun app(script: ComposeUiTest.(Library) -> Unit) {
        if (System.getenv("STICKERDOCK_SNAPSHOTS") != "1") return
        val fixtures = File("../../work/dev-feed/stickers").listFiles { f -> f.extension == "webp" }.orEmpty().sortedBy { it.name }
        require(fixtures.size >= 6) { "Put a few WhatsApp-ready .webp files in work/dev-feed/stickers" }
        // Coil's file:// handling expects Unix paths; read local stickers as bytes instead.
        SingletonImageLoader.setUnsafe { context ->
            ImageLoader.Builder(context).components {
                add(Mapper<String, ByteArray> { data, _ -> if (data.startsWith("file://")) File(data.removePrefix("file://")).readBytes() else null })
            }.build()
        }
        val library = libraryWith(fixtures)
        val host = FakeHost()
        val discover = DiscoverClient.create(System.getenv("STICKERDOCK_DISCOVER") ?: "http://127.0.0.1:8787", "dev")
        runDesktopComposeUiTest(720, 1560) {
            // Progress indicators animate forever; drive the clock by hand so the test never waits for "idle".
            mainClock.autoAdvance = false
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = true) }
            }
            script(library)
        }
    }

    /** The link inbox is a process-wide singleton: a link one test leaves behind would open in the next test's app. */
    private fun clearLinkInbox() { DeepLinkInbox.pending.value?.let { DeepLinkInbox.consume(it) } }

    private fun ComposeUiTest.scrollList() = onAllNodes(hasScrollAction()).onFirst()

    /** The first clickable with [text]; waits for it, because some arrive with a library answer, not with the tap. */
    private fun ComposeUiTest.action(text: String): SemanticsNodeInteraction {
        val matcher = hasText(text, substring = true) and hasClickAction()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        return onAllNodes(matcher).onFirst()
    }

    private fun ComposeUiTest.tap(text: String) = action(text).performClick()

    /** A bottom-bar tab, by its exact label ("WhatsApp" must not match the "From WhatsApp" button). */
    private fun ComposeUiTest.tab(label: String) = onAllNodes(hasText(label) and hasClickAction()).onFirst().performClick()

    private fun ComposeUiTest.homeSearch() = onAllNodes(hasText("Search your stickers", substring = true)).onFirst()

    private fun ComposeUiTest.back() = onAllNodes(hasContentDescription("Back") and hasClickAction()).onFirst().performClick()

    /** A scripted step that may not apply (e.g. fewer Discover items than expected): carry on. */
    private fun step(action: () -> Unit) = runCatching(action)

    /** Lets flows, Coil loads and network requests finish (they run on real dispatchers, not the test clock). */
    private fun ComposeUiTest.settle(seconds: Int = 2) {
        repeat(seconds * 5) { Thread.sleep(200); mainClock.advanceTimeBy(200) }
    }

    /** Saves the screen; an open menu or dialog is its own root and is saved next to it as `-popup`. */
    private fun ComposeUiTest.shot(name: String) {
        val roots = onAllNodes(isRoot())
        val count = roots.fetchSemanticsNodes().size
        (0 until count).forEach { i ->
            val bitmap = roots[i].captureToImage().asSkiaBitmap()
            val suffix = if (i == 0) "" else "-popup$i"
            File(out, "$name$suffix.png").writeBytes(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    private fun libraryWith(fixtures: List<File>): Library {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        val dir = File("build/ui-snapshots/files").apply { deleteRecursively(); mkdirs() }
        val files = object : StickerFiles {
            override fun write(id: String, bytes: ByteArray) = File(dir, "$id.webp").writeBytes(bytes)
            override fun read(id: String) = File(dir, "$id.webp").takeIf { it.isFile }?.readBytes()
            override fun delete(id: String) { File(dir, "$id.webp").delete() }
            override fun path(id: String) = File(dir, "$id.webp").absolutePath
        }
        var clock = 1_700_000_000_000
        val lib = Library(StickerDatabase(driver), files, now = { clock++ }, newId = { UUID.randomUUID().toString() })
        val labels = listOf("Monday phir aa gaya", "Chai pe charcha", "Kya baat hai boss", "Mood kharab mat karo",
            "Aaj toh party banti hai", "Chill maar yaar", "Ye kya ho raha hai", "Office ke dukh")
        fixtures.forEachIndexed { i, f -> lib.addSticker(f.readBytes(), Origin.IMPORT, label = labels[i % labels.size]) as? AddResult.Added }
        val all = lib.stickers(StickerFilter(limit = 1000))
        // Two near-duplicate groups, as if imported before hashing existed.
        all.filter { it.kind == StickerKind.STATIC }.let { statics ->
            statics.take(2).forEach { lib.setHash(it.id, 42L) }
            statics.drop(2).take(3).forEach { lib.setHash(it.id, 4242L) }
        }
        val names = listOf("From WhatsApp", "From WhatsApp · Animated", "Office Ke Dukh", "Hinglish reactions", "Monday mood",
            "Chai time", "Party", "Savage replies", "Good morning", "Bollywood", "Cricket", "Exam season")
        names.forEachIndexed { i, name ->
            val kind = if (i % 2 == 1) StickerKind.ANIMATED else StickerKind.STATIC
            val pool = all.filter { it.kind == kind }
            if (pool.size < 3) return@forEachIndexed
            val pack = lib.createPack(name, kind)
            lib.addToPack(pack, pool.shuffled(kotlin.random.Random(i)).take(minOf(pool.size, 3 + i % 4)).map { it.id })
            lib.setShelf(pack, true)
        }
        return lib
    }

    private class FakeHost(private val screenshot: ReplyScreenshot? = null) : HostActions {
        override val canReadReplyScreenshot: Boolean get() = screenshot != null
        override suspend fun readReplyScreenshot(): ReplyScreenshot? = screenshot
        val sharedStickers = mutableListOf<String>()
        var imageImports = 0
            private set
        override fun shareStickers(stickerIds: List<String>) { sharedStickers.addAll(stickerIds) }
        private val main = WhatsAppTarget("0:com.whatsapp", "WhatsApp", "com.whatsapp", 0, TargetKind.WHATSAPP, ready = true)
        private val clone = WhatsAppTarget("95:com.whatsapp", "WhatsApp · Dual Messenger", "com.whatsapp", 95, TargetKind.CLONE, ready = true)
        override val whatsApp = MutableStateFlow(WhatsAppState(listOf(main, clone), keyboardEnabled = true,
            dual = DualState(cloneUserId = 95, companionInstalled = true, crossUserAccess = true, cloneWhatsApp = true)))
        override val importProgress = MutableStateFlow<ImportProgress?>(null)
        override val prefs = object : Prefs {
            val map = mutableMapOf<String, Any?>()
            override fun getBoolean(key: String, default: Boolean) = map[key] as? Boolean ?: default
            override fun putBoolean(key: String, value: Boolean) { map[key] = value }
            override fun getString(key: String) = map[key] as? String
            override fun putString(key: String, value: String?) { map[key] = value }
        }
        override val appVersion = "snapshot"
        override val appId = "app.stickerdock.dev"
        override fun refreshWhatsApp() {}
        val addedToOne = mutableListOf<Pair<String, String>>()
        val addedToAll = mutableListOf<String>()
        override fun addToWhatsApp(packId: String, targetId: String) { addedToOne += packId to targetId }
        override fun addToAllWhatsApps(packId: String) { addedToAll += packId }
        override fun importPhoneFolder() {}
        override fun importArchives() {}
        override fun importImages() { imageImports++ }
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
}
