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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.create.CreateRecipe
import app.stickerdock.create.SkiaTools
import app.stickerdock.create.StickerMaking
import app.stickerdock.create.Subject
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.host.DualSetupState
import app.stickerdock.host.DualSetupStep
import app.stickerdock.host.DualState
import app.stickerdock.host.HostActions
import app.stickerdock.host.ImportProgress
import app.stickerdock.host.Prefs
import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.host.ReplyShare
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.ui.AppModel
import app.stickerdock.ui.ForYouText
import app.stickerdock.ui.HOME_STICKERS
import app.stickerdock.ui.HomeCards
import app.stickerdock.ui.HomeShelf
import app.stickerdock.ui.HomeText
import app.stickerdock.ui.KeyboardPanel
import app.stickerdock.ui.Onboarding
import app.stickerdock.ui.PackGestures
import app.stickerdock.ui.PackPageText
import app.stickerdock.ui.PanelSticker
import app.stickerdock.ui.PanelTab
import app.stickerdock.ui.RemoveInWhatsApp
import app.stickerdock.ui.StickerDockRoot
import app.stickerdock.ui.StickerDockTheme
import app.stickerdock.ui.StickerGestures
import app.stickerdock.ui.TopText
import app.stickerdock.ui.TwinText
import app.stickerdock.ui.WeeklyRecap
import app.stickerdock.ui.pickedWords
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.map.Mapper
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetSocketAddress
import java.util.Properties
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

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
        tap("Let's go"); settle(); shot("00-tour-dark")
        tap("Skip"); settle(); shot("00-onboarding-dark")   // the tour's Skip lands on the mood picker
        tap("Skip"); settle(); shot("00-home-dark")         // the mood picker's Skip lands on Home
        tab("Mine"); settle(); shot("01-library")
        tap("Packs"); settle(); shot("02-packs")
        tap("Cricket"); settle(); shot("03-pack")
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        tab("Profile"); settle(1); shot("04-profile")   // the Sticker.ly-shaped identity page
        tab("WhatsApp"); settle(); shot("04-whatsapp")  // the WhatsApp row on Profile opens the WhatsApp page
        step { scrollList().performScrollToIndex(5) }; settle(1); shot("05-whatsapp-shelf")
        step { back() }; settle(1)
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
        tap("Skip"); settle(1)   // tour -> mood picker
        tap("Skip"); settle(1)   // mood picker -> Home
        tab("Mine"); settle(1)
        tap("Newest"); settle(1); shot("09-sort-menu")
        tap("Most used"); settle(1)
        tab("Profile"); settle(1)   // the Settings gear lives on Profile now
        onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick(); settle(1); shot("10-settings")
        action("Find duplicates").performScrollTo().performClick(); settle(); shot("11-duplicates")
        tap("Merge all"); settle(); shot("12-duplicates-merged")
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        step { onAllNodes(hasText("Back") or hasContentDescription("Back")).onFirst().performClick() }; settle(1)
        tab("Mine"); settle(1)      // back to the library for the sticker sheet
        // A tap opens the sticker's sheet; "Select multiple" starts the bulk selection.
        step { onAllNodes(hasContentDescription("Monday", substring = true) and hasClickAction()).onFirst().performClick() }; settle(1)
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
            // The value tour (OnboardingTour) shows first; Skip jumps straight to the mood picker.
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("every WhatsApp", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-01a-tour-320dp")
            tap("Skip")
            // One first-run page: the picked mood leads Home's row, and the 18+ switch waits for the age check.
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-01b-onboarding-320dp")
            tap("chai")
            tap("Show my stickers")
            homeSearch().assertIsDisplayed()
            assertTrue(host.prefs.getBoolean(AppModel.KEY_WELCOME))
            assertEquals(listOf("chai"), Onboarding.picks(host.prefs))
            assertFalse(Onboarding.needed(host.prefs))
            // 18+ moved to the Profile header (owner, 12 Dec): on needs the age confirmation, off is one tap.
            tab("Profile")
            val adultSwitch = { onAllNodes(hasContentDescription("18+ humour") and hasClickAction()).onFirst() }
            adultSwitch().assertIsDisplayed().performClick()
            assertFalse(host.prefs.getBoolean(AppModel.KEY_ADULT), "not on before the age check")
            tap("I'm 18 or older")
            assertTrue(host.prefs.getBoolean(AppModel.KEY_ADULT))
            adultSwitch().performClick()
            assertFalse(host.prefs.getBoolean(AppModel.KEY_ADULT))
            tab("Home")
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-02-home-320dp")
            // The centre Create button opens the maker sheet; "as they are" imports pictures without editing.
            onAllNodes(hasContentDescription("Make a sticker") and hasClickAction()).onFirst().performClick()
            tap("Use pictures as they are")
            assertEquals(1, host.imageImports)
            // On a screen this short the start card fills Home and the reply button waits under it.
            scrollHome("reply")
            tap(HomeText.REPLY_TITLE)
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
            tab("Profile")
            tab("WhatsApp")  // the WhatsApp row on Profile opens the WhatsApp page
            // The keyboard is surfaced plainly, and no raw developer commands (adb) leak into the setup screen.
            onAllNodes(hasText("StickerDock keyboard")).onFirst().assertIsDisplayed()
            onAllNodes(hasText("adb", substring = true)).assertCountEquals(0)
            back()  // back to Profile, where the top-bar Settings gear lives
            onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick()
            if (System.getenv("STICKERDOCK_SNAPSHOTS") == "1") shot("paper-04-settings-320dp")
            action("Reduce motion").performScrollTo().performClick()
            assertTrue(host.prefs.getBoolean(AppModel.KEY_REDUCE_MOTION))
            // No digest is sent yet, so there is no switch for one (screen review 9 Dec); notifications stay Off.
            onAllNodes(hasText("Weekly digest")).assertCountEquals(0)
            assertFalse(host.prefs.getBoolean("notify_digest"))
            onAllNodes(hasText("What's new") and hasClickAction()).onFirst().performScrollTo().performClick()
            onAllNodes(hasText("Recent updates")).onFirst().assertIsDisplayed()
            assertTrue(host.prefs.getString("whats_new_seen") != null)
            back()
            // The vault's second paragraph waits behind a link, and opening it doesn't flip the vault switch.
            onAllNodes(hasText("never reach Discover", substring = true)).assertCountEquals(0)
            action("More about the vault").performScrollTo().performClick()
            onAllNodes(hasText("never reach Discover", substring = true)).onFirst().assertIsDisplayed()
            onAllNodes(hasText("Open private vault?")).assertCountEquals(0)
            action("Private vault").performScrollTo().performClick()
            tap("Open vault")
            onAllNodes(hasText("Private vault")).onFirst().assertIsDisplayed()
            tap("Close vault")
            onAllNodes(hasText("Mine") and !hasClickAction()).onFirst().assertIsDisplayed()
        }
    }

    /** First run: the value tour swipes through its pages with Next and lands on the mood picker, not Home. */
    @Test fun firstRunTourWalksThroughItsPagesToTheMoodPicker() {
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
            tap("Let's go")
            fun seePage(text: String) = waitUntil(timeoutMillis = 5_000) {
                onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            seePage("every WhatsApp"); tap("Next")
            seePage("any photo"); tap("Next")
            seePage("you talk"); tap("Next")
            seePage("leaving WhatsApp")
            tap("Get started")
            // The tour hands off to the mood picker; onboarding is not finished until that page's button.
            onAllNodes(hasText("What do you send most?", substring = true)).onFirst().assertIsDisplayed()
            assertTrue(Onboarding.needed(host.prefs))
            assertFalse(host.prefs.getBoolean(AppModel.KEY_WELCOME))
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
            // The name shows once, in the header; the bar takes it only after scrolling (screen review 9 Dec).
            onAllNodes(hasText("Office Ke Dukh")).assertCountEquals(1)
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
            tap(HomeText.REPLY_TITLE)
            tap("Choose screenshot")
            tap("Can we move the call to tomorrow?")
            onAllNodes(hasText("Copy reply") and hasClickAction()).assertCountEquals(0)
            action("Find stickers").performScrollTo().performClick()
            val suggestion = hasContentDescription("Calendar nod") and hasClickAction()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(suggestion).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasText("Private calendar") or hasText("Adult calendar")).assertCountEquals(0)
            // Holding a suggestion shares it straight away (owner decision 9 Dec 2026)...
            onAllNodes(suggestion).onFirst().performScrollTo().hold()
            assertEquals(1, host.sharedStickers.size)
            // ...and a tap opens it, with Send on its sheet, without sharing it again.
            onAllNodes(suggestion).onFirst().tapTile()
            awaitText("Edit name, search words and emojis")
            awaitText("Send")
            assertEquals(1, host.sharedStickers.size)
        }
    }

    /**
     * Owner 12 Dec 2026: in Mine a tap opens a sticker and a long press starts multi-select (the chip-row Select
     * button is gone, Sticker.ly-style). On a pack page a long press still shares. Once selecting, a tap and a hold
     * both pick, and the pack page's bar still reorders. "Select multiple" in the sticker's ⋮ menu is a second way in.
     */
    @Test fun aTapOpensAStickerAHoldSelectsItInMineAndPackPagesShare() {
        val library = libraryWith(emptyList())
        val labels = listOf("Chai pe charcha", "Kya baat hai", "Monday mood", "Arre yaar")
        val ids = labels.mapIndexed { i, label ->
            (library.addSticker(TestWebp.vp8(salt = i + 1), Origin.IMPORT, label = label) as AddResult.Added).id
        }
        val packId = library.createPack("Office Ke Dukh", StickerKind.STATIC)
        library.addToPack(packId, ids.take(3))
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        fun tile(label: String) = hasContentDescription(label) and hasClickAction()
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Mine")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(tile("Arre yaar")).fetchSemanticsNodes().isNotEmpty() }
            val arre = onAllNodes(tile("Arre yaar")).onFirst()
            // Mine: a tap opens the sticker's sheet, a long press starts multi-select (owner, 12 Dec — the chip-row
            // Select button is gone). Neither shares.
            assertEquals(StickerGestures.OPEN, arre.fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            assertEquals(StickerGestures.select(false), arre.fetchSemanticsNode().config[SemanticsActions.OnLongClick].label)
            arre.hold()
            awaitPicked(1)
            assertTrue(host.sharedStickers.isEmpty())
            // Now selecting: the tile is a toggle, a tap picks another, and a hold belongs to the grid (drag-select,
            // DragSelectTest), so the tile itself offers no long press.
            assertEquals(StickerGestures.select(true),
                onAllNodes(tile("Arre yaar")).onFirst().fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            onAllNodes(tile("Kya baat hai")).onFirst().tapTile()
            awaitPicked(2)
            assertFalse(SemanticsActions.OnLongClick in onAllNodes(tile("Monday mood")).onFirst().fetchSemanticsNode().config)
            onAllNodes(tile("Monday mood")).onFirst().tapTile()
            awaitPicked(3)
            assertTrue(host.sharedStickers.isEmpty())
            onAllNodes(hasContentDescription("Stop selecting") and hasClickAction()).onFirst().performClick()
            // A tap opens the sheet (and shares nothing); "Select multiple" there is the second way into selection.
            onAllNodes(tile("Arre yaar")).onFirst().tapTile()
            awaitText("Edit name, search words and emojis")
            assertTrue(host.sharedStickers.isEmpty())
            onAllNodes(hasContentDescription("More") and hasClickAction()).onLast().performClick()
            tap("Select multiple")
            awaitPicked(1)
            onAllNodes(hasContentDescription("Stop selecting") and hasClickAction()).onFirst().performClick()

            // A pack page selects the same way, but there a long press still shares (owner kept hold-to-share on pack
            // pages), and its selection bar still reorders.
            tap("Packs")
            tap("Office Ke Dukh")
            // Nothing has been shared by holding yet, so the pack page still shows the hold-to-share hint.
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(PackPageText.SELECT) and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(onAllNodes(hasText(StickerGestures.HINT, substring = true)).fetchSemanticsNodes().isNotEmpty())
            val before = library.packStickers(packId).map { it.id }
            val firstLabel = labels[ids.indexOf(before[0])]
            val secondLabel = labels[ids.indexOf(before[1])]
            onAllNodes(tile(secondLabel)).onFirst().hold()
            assertEquals(listOf(before[1]), host.sharedStickers)
            onAllNodes(tile(firstLabel)).onFirst().tapTile()
            awaitText("Edit name, search words and emojis")
            onAllNodes(hasContentDescription("More") and hasClickAction()).onLast().performClick()
            tap("Select multiple")
            awaitText("1 selected. Use the bar below.")
            onAllNodes(hasContentDescription("Move later") and hasClickAction()).onFirst().performClick()
            waitUntil(timeoutMillis = 5_000) { library.packStickers(packId).map { it.id } == listOf(before[1], before[0], before[2]) }
            onAllNodes(tile(secondLabel)).onFirst().tapTile()
            awaitText("2 selected. Use the bar below.")
            onAllNodes(tile(labels[ids.indexOf(before[2])])).onFirst().hold()
            awaitText("3 selected. Use the bar below.")
            assertEquals(1, host.sharedStickers.size)

            // Select on the page itself (screen review 9 Dec) starts picking with nothing picked: no actions yet, then
            // the first tap picks instead of opening.
            onAllNodes(hasContentDescription("Clear selection") and hasClickAction()).onFirst().performClick()
            tap(PackPageText.SELECT)
            awaitText(PackPageText.PICK)
            assertTrue(onAllNodes(hasText("Remove") and hasClickAction()).fetchSemanticsNodes().isEmpty())
            onAllNodes(tile(firstLabel)).onFirst().tapTile()
            awaitText("1 selected. Use the bar below.")
            assertTrue(onAllNodes(hasText("Edit name, search words and emojis")).fetchSemanticsNodes().isEmpty())
            onAllNodes(hasContentDescription("Clear selection") and hasClickAction()).onFirst().performClick()
            awaitText(PackPageText.SELECT)
        }
    }

    @Test fun packsCanBePickedThenMergedOrDeleted() {
        val library = libraryWith(emptyList())
        val ids = (1..6).map { i -> (library.addSticker(TestWebp.vp8(salt = i), Origin.IMPORT, label = "Sticker $i") as AddResult.Added).id }
        val office = library.createPack("Office", StickerKind.STATIC)
        val friends = library.createPack("Friends", StickerKind.STATIC)
        val old = library.createPack("Old jokes", StickerKind.STATIC)
        library.addToPack(office, ids.take(2))
        library.addToPack(friends, ids.slice(2..3))
        library.addToPack(old, ids.drop(4))
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")

        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Mine")
            tap("Packs")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(packCard("Office")).fetchSemanticsNodes().isNotEmpty() }
            assertEquals(PackGestures.OPEN, onAllNodes(packCard("Office")).onFirst().fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            // A long press starts picking; then a tap picks another pack instead of opening it.
            onAllNodes(packCard("Office")).onFirst().hold()
            awaitPicked(1)
            onAllNodes(packCard("Friends")).onFirst().tapTile()
            awaitPicked(2)
            assertEquals(PackGestures.select(true),
                onAllNodes(packCard("Office")).onFirst().fetchSemanticsNode().config[SemanticsActions.OnClick].label)
            // Merge: the first pack picked keeps its place and takes the new name; every sticker stays.
            tap("Merge")
            awaitText("Merge 2 packs")
            onAllNodes(hasSetTextAction() and hasText("Office")).onFirst().performTextReplacement("Office and friends")
            onAllNodes(hasText("Merge") and hasClickAction()).onLast().performClick()
            waitUntil(timeoutMillis = 5_000) { library.packs().size == 2 }
            assertEquals("Office and friends", library.pack(office)!!.name)
            assertEquals(ids.take(4), library.packStickers(office).map { it.id })
            assertNull(library.pack(friends))
            awaitText("Merged into “Office and friends”")
            // Delete: the Select button starts picking too; the dialog says the stickers stay.
            tap("Select")
            awaitText("Tap packs to pick them")
            onAllNodes(packCard("Old jokes")).onFirst().tapTile()
            awaitPicked(1)
            // Through the button's own action: the "Merged into" snackbar may still lie over the bar.
            onAllNodes(hasContentDescription("Delete packs") and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
            awaitText("Its stickers stay in My stickers.")
            tap("Delete pack")
            waitUntil(timeoutMillis = 5_000) { library.packs().size == 1 }
            assertEquals(6, library.stickers(StickerFilter()).size)
        }
    }

    /**
     * Stickers first (owner, 9 Dec, TODO 15). Since 24 Dec the first screen opens with the big row, ready to send, and
     * the grid of nine starts under it; until then all nine stood on the first screen.
     */
    @Test fun homeOpensWithTheBigRowAndTheGridStartsOnTheFirstScreen() {
        val library = libraryWith(emptyList())
        (1..10).forEach { i -> library.addSticker(TestWebp.vp8(salt = i), Origin.IMPORT, label = "Reaction $i") }
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            awaitText("Just added")
            awaitText(HomeText.HERO_TITLE)
            val tiles = onAllNodes(hasContentDescription("Reaction ", substring = true) and hasClickAction())
            // A grid tile is a third of the screen, 104 dp; the big row's are 152 dp and their Send buttons 48 dp.
            fun grid() = tiles.fetchSemanticsNodes().filter { it.size.width in 200..216 }
            waitUntil(timeoutMillis = 5_000) { grid().size == HOME_STICKERS }
            assertTrue(grid().count { it.positionInRoot.y < 1400 - 120 } >= 3, "the first row starts above the dock")
        }
    }

    /** Home sends: a reaction fills the grid with your own matches, a tab goes back, and it never lists public packs. */
    @Test fun homeReactionsAndTabsFillTheGridWithYourOwnStickers() {
        val library = libraryWith(emptyList())
        val ids = (1..3).map { i -> (library.addSticker(TestWebp.vp8(salt = i), Origin.IMPORT, label = "Sent $i") as AddResult.Added).id }
        ids.forEach(library::markUsed)
        val liked = (library.addSticker(TestWebp.vp8(salt = 4), Origin.IMPORT, label = "Pyaar wala") as AddResult.Added).id
        library.setFavorite(liked, true)
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        fun ComposeUiTest.has(label: String) = onAllNodes(hasContentDescription(label) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            awaitText(HomeShelf.RECENT.label)
            waitUntil(timeoutMillis = 5_000) { has("Sent 1") }
            assertFalse(has("Pyaar wala"), "Recent holds only what was sent")
            tap(HomeShelf.LIKED.label)
            waitUntil(timeoutMillis = 5_000) { has("Pyaar wala") && !has("Sent 1") }
            tap(HomeShelf.RECENT.label)
            waitUntil(timeoutMillis = 5_000) { has("Sent 1") }
            tap("pyaar")
            waitUntil(timeoutMillis = 5_000) { has("Pyaar wala") && !has("Sent 1") }
            // Nothing for a reaction: one tap shows everything again.
            tap("gussa")
            awaitText("Nothing for “gussa” yet")
            tap("Show all")
            waitUntil(timeoutMillis = 5_000) { has("Sent 1") }
            onAllNodes(hasText("Fresh packs")).assertCountEquals(0)
            // The line under the grid opens the same list, whole, in Mine.
            action(HomeShelf.RECENT.all).performScrollTo().performClick()
            waitUntil(timeoutMillis = 5_000) { has("Sent 1") && !has("Pyaar wala") }
            onAllNodes(hasText("Mine") and !hasClickAction()).onFirst().assertIsDisplayed()
        }
    }

    /** A Discover that answers every feed request with [rows] and notes what it was asked; other calls are "not found". */
    private fun withFeed(rows: String, test: (discover: DiscoverClient, asked: List<String>) -> Unit) {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/rest/v1/") { request ->
            asked += "${request.requestURI} ${request.requestBody.readBytes().decodeToString()}"
            when {
                request.requestURI.path.endsWith("/discover_stickers") -> request.respond("application/json", rows.encodeToByteArray())
                request.requestURI.path.endsWith("/discover_packs") -> request.respond("application/json", "[]".encodeToByteArray())
                else -> { request.sendResponseHeaders(404, -1); request.close() }
            }
        }
        server.start()
        try {
            test(DiscoverClient.create("http://127.0.0.1:${server.address.port}", "dev"), asked)
        } finally {
            server.stop(0)
        }
    }

    /** Owner, 9 and 23 Dec: "For you" is chosen on the phone from Discover's own list; no word of the taste is sent. */
    @Test fun forYouShowsDiscoverStickersForThePickedMoodsAndSaysWhichWordsWithoutSendingThem() {
        val library = libraryWith(emptyList())
        library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Arre yaar")
        val host = FakeHost().apply {
            prefs.putBoolean(AppModel.KEY_WELCOME, true)
            prefs.putString(Onboarding.KEY_MOODS, "chai")
        }
        val rows = """[{"id":"r1","caption":"Chai time","tags":["chai"],"file_path":"r1.webp"},""" +
            """{"id":"r2","caption":"Boss aa gaya","tags":["office"],"file_path":"r2.webp"},""" +
            """{"id":"r3","caption":"Ek cutting chai","tags":["chai"],"file_path":"r3.webp"}]"""
        withFeed(rows) { discover, asked ->
            clearLinkInbox()
            runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
                }
                tab("Discover")   // on Discover since 23 Dec: Home holds only your own stickers
                waitUntil(timeoutMillis = 30_000) { onAllNodes(hasText(ForYouText.TITLE)).fetchSemanticsNodes().isNotEmpty() }
                awaitText(ForYouText.from(listOf("chai")))
                listOf("Chai time", "Ek cutting chai").forEach { caption ->
                    waitUntil(timeoutMillis = 5_000) {
                        onAllNodes(hasContentDescription(caption) and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
                    }
                }
                assertTrue(asked.isNotEmpty() && asked.none { "chai" in it.lowercase() }, asked.toString())
                onAllNodes(hasText(TopText.stickers(7))).assertCountEquals(0)
            }
        }
    }

    /** Owner, 23 Dec: Profile pairs the stickers you send most with the Discover sticker closest to each, by words. */
    @Test fun profileShowsStickerTwinsOrSaysWhatIsMissing() {
        val library = libraryWith(emptyList())
        val mine = (library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Boss aa gaya", tags = "office boss") as AddResult.Added).id
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val rows = """[{"id":"r1","caption":"Match day","tags":["cricket"],"file_path":"r1.webp"},""" +
            """{"id":"r2","caption":"Boss is here","tags":["office","boss"],"file_path":"r2.webp"},""" +
            """{"id":"r3","caption":"Spicy boss","tags":["office","boss"],"rating":"adult","file_path":"r3.webp"}]"""
        withFeed(rows) { discover, asked ->
            clearLinkInbox()
            runDesktopComposeUiTest(720, 2400, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
                }
                tab("Profile")
                awaitText(TwinText.TITLE)
                awaitText(TwinText.NOTHING_SENT)
                awaitText("Pack history")
                library.markUsed(mine)
                tab("Home")
                tab("Profile")
                awaitText(TwinText.LINE)
                val twin = hasContentDescription("Boss is here") and hasClickAction()
                waitUntil(timeoutMillis = 5_000) { onAllNodes(twin).fetchSemanticsNodes().isNotEmpty() }
                onAllNodes(hasText("Yours")).assertCountEquals(1)
                onAllNodes(hasContentDescription("Spicy boss")).assertCountEquals(0)
                assertTrue(asked.none { "boss" in it.lowercase() || mine in it }, asked.toString())
                onAllNodes(twin).onFirst().tapTile()
                awaitText("Report this sticker")
            }
        }
    }

    /** Owner, 9 Dec (TODO 13): once a week Home sums up the stickers you used and saved; its X closes it for the week. */
    @Test fun homeShowsYourStickerWeekAndItsXClosesItUntilNextWeek() {
        val library = libraryWith(emptyList())
        val ids = (1..4).map { i -> (library.addSticker(TestWebp.vp8(salt = i), Origin.IMPORT, label = "Week $i") as AddResult.Added).id }
        ids.take(3).forEach(library::markUsed)
        val since = library.nowMillis() - 8 * 24 * 60 * 60 * 1000L
        val host = FakeHost().apply {
            prefs.putBoolean(AppModel.KEY_WELCOME, true)
            prefs.putString(WeeklyRecap.KEY_SINCE, since.toString())
        }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            scrollHome("week")   // under the grid, which starts lower since the big row (24 Dec)
            awaitText(WeeklyRecap.TITLE)
            awaitText(WeeklyRecap.line(3, 4))
            press(hasContentDescription(WeeklyRecap.CLOSE) and hasClickAction())
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(WeeklyRecap.TITLE)).fetchSemanticsNodes().isEmpty() }
            assertEquals((since + WeeklyRecap.WEEK_MS).toString(), host.prefs.getString(WeeklyRecap.KEY_SINCE))
            assertNull(host.prefs.getString(WeeklyRecap.KEY_SHOWN_AT))
        }
    }

    /** Sideways the tabs stand at the left and nothing sits under the stickers; upright they are back at the bottom. */
    @Test fun sidewaysTheTabsStandAtTheLeft() {
        val library = libraryWith(emptyList())
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        for ((width, height, side) in listOf(Triple(1560, 720, true), Triple(720, 1400, false))) {
            runDesktopComposeUiTest(width, height, testTimeout = 3.minutes) {
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
                }
                homeSearch().assertIsDisplayed()   // the reply button is further down on a phone held sideways
                val create = onNode(hasContentDescription("Make a sticker") and hasClickAction()).fetchSemanticsNode().boundsInRoot
                if (side) assertTrue(create.right <= 160f, "Create ends at ${create.right}")
                else assertTrue(create.top > height - 160f, "Create starts at ${create.top}")
                tab("Mine")
                tab("Profile")
                press(hasContentDescription("Settings") and hasClickAction())
            }
        }
    }

    /**
     * The tabs and Settings, with stickers in them, on a small phone, a phone held sideways and a tablet both ways:
     * every button lies inside the screen (rows that scroll sideways may run on). The pictures are kept to look at.
     */
    @Test fun everyTabFitsPhonesAndTablets() {
        showStickerFiles()
        val pictures = File("build/ui-snapshots/made").apply { mkdirs() }
        val moods = listOf("Chai?", "Kya baat hai", "Monday phir aa gaya", "Party", "Mood kharab", "Chill maar", "Ho gaya", "Boss")
        val fixtures = moods.mapIndexed { i, words ->
            val subject = Subject(SkiaTools.photo(mood = i / 8f), false)
            val bytes = StickerMaking.still(SkiaTools(), subject, CreateRecipe(caption = words))
            File(pictures, "$i.webp").apply { writeBytes(requireNotNull(bytes)) }
        }
        for ((width, height) in listOf(320 to 568, 844 to 390, 768 to 1024, 1180 to 820)) {
            val library = libraryWith(fixtures)
            val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
            val discover = DiscoverClient.create("", "")
            clearLinkInbox()
            runDesktopComposeUiTest(width * 2, height * 2, testTimeout = 3.minutes) {
                mainClock.autoAdvance = false
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
                }
                fun look(name: String) {
                    settle(1)
                    shot("fit-${width}x$height-$name")
                    onAllNodes(hasClickAction()).fetchSemanticsNodes().forEach { node ->
                        val slides = generateSequence(node.parent) { it.parent }
                            .any { SemanticsProperties.HorizontalScrollAxisRange in it.config }
                        val left = node.positionInRoot.x
                        val label = node.config.getOrNull(SemanticsProperties.ContentDescription) ?: node.config.getOrNull(SemanticsProperties.Text)
                        if (!slides) assertTrue(left >= -1f && left + node.size.width <= width * 2 + 1f,
                            "$name at ${width}x$height: $label runs from $left to ${left + node.size.width}")
                    }
                }
                look("home")
                tab("Discover"); look("discover")
                tab("Mine"); look("mine")
                tab("Profile"); look("profile")
                // The Settings gear lines up with the page under it, not with the far edge of a tablet.
                val gear = onNode(hasContentDescription("Settings") and hasClickAction()).fetchSemanticsNode().boundsInRoot
                assertTrue(gear.right >= width && gear.right <= width + 2 * 320f + 72f, "Settings ends at ${gear.right}")
                onAllNodes(hasContentDescription("Settings") and hasClickAction()).onFirst().performClick()
                look("settings")
            }
        }
    }

    @Test fun replyIsAvailableFromHomeAndCreateEvenAfterClosingTheWhatsAppCard() {
        val library = libraryWith(emptyList())
        library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Arre yaar")
        val host = FakeHost().apply {
            prefs.putBoolean(AppModel.KEY_WELCOME, true)
            prefs.putBoolean("home_reply_closed", true)
        }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            awaitText(HomeText.REPLY_TITLE)
            assertTrue(heightOf("lol") >= 44.dp, "the lol mood chip is ${heightOf("lol")} tall")
            scrollList().performScrollToKey("whatsapp")
            press(hasContentDescription(HomeCards.CLOSE_WHATSAPP) and hasClickAction())
            assertTrue(host.prefs.getBoolean(HomeCards.KEY_WHATSAPP_CLOSED))
            awaitText("Card closed. You can bring it back in Settings.")
            scrollList().performScrollToKey("search")
            tap(HomeText.REPLY_TITLE)
            awaitText("Find a reply")
            back()
            // Profile has its own permanent door to the reply finder (TODO 28).
            tab("Profile")
            action(HomeText.REPLY_TITLE).performScrollTo().performClick()
            awaitText("Find a reply")
            back()
            tab("Profile")  // the Settings gear lives on Profile now
            press(hasContentDescription("Settings") and hasClickAction())
            action("WhatsApp status on Home").performScrollTo().performClick()
            assertFalse(host.prefs.getBoolean(HomeCards.KEY_WHATSAPP_CLOSED))
            back()
            tab("Discover")
            press(hasContentDescription("Make a sticker") and hasClickAction())
            action(HomeText.REPLY_TITLE).performScrollTo().performClick()
            awaitText("Find a reply")
            back()
            // TODO 6: WhatsApp lets no app remove a pack, so the WhatsApp page says how to do it in WhatsApp.
            tab("Profile")
            tab("WhatsApp")  // the WhatsApp row on Profile opens the WhatsApp page
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasScrollAction()).fetchSemanticsNodes().isNotEmpty() }
            scrollList().performScrollToKey("remove-help")
            press(hasText(RemoveInWhatsApp.TITLE) and hasClickAction())
            RemoveInWhatsApp.STEPS.forEach { awaitText(it) }
        }
    }

    @Test fun sharedChatTextOpensFromLaunchAndANewScreenshotReplacesIt() {
        val excerpt = "Thanks for the update"
        val line = "Can we move the call to tomorrow?"
        val library = libraryWith(emptyList())
        val host = FakeHost(ReplyScreenshot.Lines(listOf(line))).apply { postReply(ReplyShare.Text(excerpt)) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            awaitText("Find a reply")
            awaitText(excerpt)
            host.postReply(ReplyShare.Screenshot("content://example/screenshot"))
            tap(line)
            onAllNodes(hasText(excerpt)).assertCountEquals(0)
            onAllNodes(hasText("Copy reply") and hasClickAction()).assertCountEquals(0)
            back()
            awaitText(HomeText.REPLY_TITLE)
            tap(HomeText.REPLY_TITLE)
            onAllNodes(hasText(line)).assertCountEquals(0)
        }
    }

    /** A pack card in the Packs list: the clickable whose text starts with the pack's name. */
    private fun packCard(name: String) = hasText(name) and hasClickAction() and
        SemanticsMatcher("is a pack card") { node -> SemanticsActions.OnClick in node.config &&
            node.config.getOrNull(SemanticsActions.OnClick)?.label.let { it == PackGestures.OPEN || it == PackGestures.select(true) || it == PackGestures.select(false) } }

    /**
     * A tap and a long press through the tile's own actions, which are what TalkBack uses too. The test files are not
     * real pictures, so a tile can show its retry mark, which would take a pointer press; [StickerGesturesTest] presses.
     */
    private fun SemanticsNodeInteraction.tapTile() = performSemanticsAction(SemanticsActions.OnClick)

    private fun SemanticsNodeInteraction.hold() = performSemanticsAction(SemanticsActions.OnLongClick)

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
                // An empty library's Home points to Discover, which leads with a fresh pack.
                scrollHome("discover-link")
                tap("Browse Discover")
                waitUntil(timeoutMillis = 30_000) {
                    onAllNodes(hasText("Big feelings") and hasClickAction()).fetchSemanticsNodes().isNotEmpty()
                }
                assertTrue(onAllNodes(hasText("Fresh pack")).fetchSemanticsNodes().isNotEmpty())
                action("Big feelings").performClick()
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
            tap("Liked")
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

    /** Profile's quick tabs (owner, 12 Dec): Liked opens that filter in Mine; Vault asks first, then opens the vault. */
    @Test fun profileTabsOpenLikedAndTheVault() {
        val library = libraryWith(emptyList())
        val liked = (library.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, label = "Liked one") as AddResult.Added).id
        library.setFavorite(liked, true)
        library.addSticker(TestWebp.vp8(salt = 2), Origin.IMPORT, label = "Plain two")
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            // Liked tile -> Mine's Liked view: the favourited sticker shows, the plain one does not.
            tab("Profile")
            tap("Liked")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Liked one") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasContentDescription("Plain two")).assertCountEquals(0)
            // Vault tile -> a confirm, then the private vault opens.
            tab("Profile")
            tap("Vault")
            awaitText("Open private vault?")
            tap("Open vault")
            onAllNodes(hasText("Private vault")).onFirst().assertIsDisplayed()
        }
    }

    /** TODO 11: Profile's Sent tile opens Mine on the stickers you sent, newest send first; unsent ones stay out. */
    @Test fun profileSentTileShowsOnlySentStickers() {
        val library = libraryWith(emptyList())
        val sent = (library.addSticker(TestWebp.vp8(salt = 3), Origin.IMPORT, label = "Sent one") as AddResult.Added).id
        library.addSticker(TestWebp.vp8(salt = 4), Origin.IMPORT, label = "Never sent")
        library.markUsed(sent)
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Profile")
            tap("Sent")
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription("Sent one") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasContentDescription("Never sent")).assertCountEquals(0)
        }
    }

    /** Edit profile mirrors Sticker.ly's: a photo can be chosen from the avatar and removed again. */
    @Test fun theProfilePhotoCanBeChosenAndRemoved() {
        val library = libraryWith(emptyList())
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Profile")
            // Tapping the avatar picks a photo (the fake host just sets a path).
            press(hasContentDescription("Change profile photo") and hasClickAction())
            waitUntil(timeoutMillis = 5_000) { host.avatarState.value != null }
            // Edit profile offers Remove photo only once one is set, and it clears the avatar.
            tap("Edit profile")
            awaitText("Remove photo")
            tap("Remove photo")
            waitUntil(timeoutMillis = 5_000) { host.avatarState.value == null }
        }
    }

    /**
     * TODO 14: without a computer, the second WhatsApp is set up from the WhatsApp tab. Start opens the setup, the
     * code field takes only digits, and Pair hands the 6 digits to the host.
     */
    @Test fun theSecondWhatsAppCanBeSetUpOnThePhone() {
        val library = libraryWith(emptyList())
        val host = FakeHost().apply {
            prefs.putBoolean(AppModel.KEY_WELCOME, true)
            phoneSetup = true
            whatsApp.value = whatsApp.value.copy(dual = DualState(cloneUserId = 95, cloneWhatsApp = true))
        }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            tab("Profile")
            tab("WhatsApp")  // the WhatsApp row on Profile opens the WhatsApp page
            val start = hasText("Start setup") and hasClickAction()
            waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText("Your second WhatsApp")).fetchSemanticsNodes().isNotEmpty() }
            onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(start)
            press(start)
            waitUntil(timeoutMillis = 5_000) { host.setupStarts == 1 }
            awaitFragment("Waiting for")
            host.setupState.value = DualSetupState(DualSetupStep.READY_FOR_CODE)
            awaitFragment("Pairing screen found")
            onAllNodes(hasSetTextAction()).onFirst().performTextInput("12a3456")
            press(hasText("Pair") and hasClickAction())
            waitUntil(timeoutMillis = 5_000) { host.pairingCodes == listOf("123456") }
            awaitFragment("Pairing with Wireless debugging")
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
            tap("Liked")
            awaitText("Nothing liked yet")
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
            tap("Start a pack")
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
                    val labels = listOf("lol", HomeText.REPLY_TITLE, HomeText.FIRST_PACK, HomeText.KEYBOARD_ON) +
                        if (withPack) listOf("Office Ke Dukh") else listOf(HomeText.START_TITLE, "Add from WhatsApp", "Make one")
                    awaitText(labels.last())
                    labels.forEach { label -> assertNotCutOff(label, "font scale $fontScale") }
                }
            }
        }
    }

    /** The tab names must survive the phone's largest font sizes: "Discover" lost its last letter at 1.6. */
    @Test fun tabNamesAreNotCutOffAtTheLargestFontSizes() {
        val library = libraryWith(emptyList())
        val host = FakeHost().apply { prefs.putBoolean(AppModel.KEY_WELCOME, true) }
        val discover = DiscoverClient.create("", "")
        clearLinkInbox()
        runDesktopComposeUiTest(720, 1400, testTimeout = 3.minutes) {
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(2f, 2f)) { StickerDockRoot(host, library, discover, dark = false) }
            }
            listOf("Home", "Discover", "Mine", "Profile").forEach { assertNotCutOff(it, "font scale 2") }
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

    /** Waits until some text on screen contains [part] (for sentences too long to spell out in a test). */
    private fun ComposeUiTest.awaitFragment(part: String) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasText(part, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    /** The selection bar's count: a check and the number on screen, read out as "N selected". */
    private fun ComposeUiTest.awaitPicked(count: Int) =
        waitUntil(timeoutMillis = 5_000) { onAllNodes(hasContentDescription(pickedWords(count))).fetchSemanticsNodes().isNotEmpty() }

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
        showStickerFiles()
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

    /** Coil's file:// handling expects Unix paths; read local stickers as bytes instead. */
    private fun showStickerFiles() = SingletonImageLoader.setUnsafe { context ->
        ImageLoader.Builder(context).components {
            add(Mapper<String, ByteArray> { data, _ -> if (data.startsWith("file://")) File(data.removePrefix("file://")).readBytes() else null })
        }.build()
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

    /** A bottom-bar tab, by its exact label ("WhatsApp" must not match the "Add from WhatsApp" button). */
    private fun ComposeUiTest.tab(label: String) = onAllNodes(hasText(label) and hasClickAction()).onFirst().performClick()

    /** Scrolls Home to the item with [key]; waits for it, because some come with the library's answer. */
    private fun ComposeUiTest.scrollHome(key: String) {
        waitUntil(timeoutMillis = 5_000) { runCatching { onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToKey(key) }.isSuccess }
    }

    private fun ComposeUiTest.homeSearch() = onAllNodes(hasText("Search your stickers", substring = true)).onFirst()

    private fun ComposeUiTest.back() = onAllNodes(hasContentDescription("Back") and hasClickAction()).onFirst().performClick()

    /** The height of the first clickable showing [text], in the dp of its own layout. */
    private fun ComposeUiTest.heightOf(text: String): Dp {
        val node = onAllNodes(hasText(text) and hasClickAction()).onFirst().fetchSemanticsNode()
        return with(node.layoutInfo.density) { node.size.height.toDp() }
    }

    /** Waits for the first node [matcher] finds and clicks it through its own action, past any snackbar over it. */
    private fun ComposeUiTest.press(matcher: SemanticsMatcher) {
        waitUntil(timeoutMillis = 5_000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(matcher).onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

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
        override suspend fun readSharedReplyScreenshot(source: String): ReplyScreenshot = screenshot ?: ReplyScreenshot.Unreadable
        private val pendingReplies = Channel<ReplyShare>(Channel.CONFLATED)
        override val replyShares = pendingReplies.receiveAsFlow()
        fun postReply(input: ReplyShare) { pendingReplies.trySend(input) }
        val sharedStickers = mutableListOf<String>()
        var imageImports = 0
            private set
        override fun shareStickers(stickerIds: List<String>) { sharedStickers.addAll(stickerIds) }
        private val main = WhatsAppTarget("0:com.whatsapp", "WhatsApp", "com.whatsapp", 0, TargetKind.WHATSAPP, ready = true)
        private val clone = WhatsAppTarget("95:com.whatsapp", "WhatsApp · Dual Messenger", "com.whatsapp", 95, TargetKind.CLONE, ready = true)
        override val whatsApp = MutableStateFlow(WhatsAppState(listOf(main, clone), keyboardEnabled = true,
            dual = DualState(cloneUserId = 95, companionInstalled = true, crossUserAccess = true, cloneWhatsApp = true)))
        override val importProgress = MutableStateFlow<ImportProgress?>(null)
        // The real picker can't run in a test, so "picking" just sets a path; removing clears it.
        val avatarState = MutableStateFlow<String?>(null)
        override val avatar = avatarState
        override fun pickAvatar() { avatarState.value = "profile_avatar_test.png" }
        override fun removeAvatar() { avatarState.value = null }
        // The on-phone Dual Messenger setup: the fake records what the screen asked for and moves the steps along.
        var phoneSetup = false
        override val canSetUpDualOnPhone get() = phoneSetup
        val setupState = MutableStateFlow(DualSetupState())
        override val dualSetup = setupState
        var setupStarts = 0
        val pairingCodes = mutableListOf<String>()
        override fun startDualSetup() { setupStarts++; setupState.value = DualSetupState(DualSetupStep.WAITING_FOR_CODE_SCREEN) }
        override fun submitDualPairingCode(code: String) { pairingCodes += code; setupState.value = DualSetupState(DualSetupStep.PAIRING) }
        override fun cancelDualSetup() { setupState.value = DualSetupState() }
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
