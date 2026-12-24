package app.stickerdock.create

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.ui.StickerDockTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone creator screens, driven as a person would. */
@OptIn(ExperimentalTestApi::class)
class CreatorScreensTest {
    private var saved: Pair<ByteArray, String>? = null
    private var closed = 0

    private fun screen(content: @androidx.compose.runtime.Composable () -> Unit, script: ComposeUiTest.() -> Unit) =
        runDesktopComposeUiTest(780, 1688) {
            mainClock.autoAdvance = false // progress bars and the preview animate for ever
            setContent { CompositionLocalProvider(LocalDensity provides Density(2f)) { StickerDockTheme(dark = false) { content() } } }
            script()
        }

    /** Lets background work finish while the test clock is driven by hand. */
    private fun ComposeUiTest.until(what: String, done: () -> Boolean) {
        repeat(400) {
            mainClock.advanceTimeBy(100)
            if (done()) return
            Thread.sleep(25)
        }
        throw AssertionError("still waiting for: $what")
    }

    private fun ComposeUiTest.has(text: String) = onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    /**
     * Scrolls [node] to the middle of every scrolling area around it. The library's performScrollTo never returns here: it
     * asks again and again until the scroll has happened, and the scroll waits for the clock this test drives by hand.
     */
    private fun ComposeUiTest.show(node: SemanticsNodeInteraction): SemanticsNodeInteraction {
        val target = node.fetchSemanticsNode()
        for (area in generateSequence(target.parent) { it.parent }) {
            val scroll = area.config.getOrNull(SemanticsActions.ScrollBy)?.action ?: continue
            runOnUiThread {
                scroll(target.positionInRoot.x + target.size.width / 2f - area.positionInRoot.x - area.size.width / 2f,
                    target.positionInRoot.y + target.size.height / 2f - area.positionInRoot.y - area.size.height / 2f)
            }
            mainClock.advanceTimeBy(1_000)
        }
        return node
    }
    private fun ComposeUiTest.tap(text: String) {
        show(onAllNodes(hasText(text) and hasClickAction()).onFirst()).performClick()
        mainClock.advanceTimeBy(300)
    }
    private fun ComposeUiTest.shot(name: String) = SkiaTools.shot(name, onAllNodes(isRoot()).onFirst().captureToImage())
    private fun problem(kind: StickerKind) = saved?.first.let { StickerRules.problem(kind, it?.let(Webp::inspect), it?.size ?: 0) }

    @Test fun aPhotoIsCutOutTouchedUpAndSaved() = screen({
        PhotoCreatorScreen(SkiaTools(), { PhotoLoad.Ready(Subject(SkiaTools.photo(), false)) }, { b, c -> saved = b to c }, { closed++ })
    }) {
        until("the editor") { has("Remove background") }
        assertTrue(!has("White outline"), "a full photo has no shape to outline")
        shot("1-photo")
        show(onAllNodes(hasContentDescription("Remove background")).onFirst()).performClick()
        until("the cut-out") { has("Touch up cutout (erase / bring back)") }
        tap("Touch up cutout (erase / bring back)")
        onAllNodes(hasContentDescription("Cutout. Drag to paint.")).onFirst().performTouchInput { swipe(center, center.copy(x = width * 0.9f), 200) }
        mainClock.advanceTimeBy(300)
        shot("2-touch-up")
        tap("Undo"); tap("Done")
        until("the sticker again") { has("White outline") }
        show(onAllNodes(hasSetTextAction()).onFirst()).performTextInput("Kya scene hai")
        until("the looks") { has("Caption style") }
        repeat(20) { mainClock.advanceTimeBy(100); Thread.sleep(40) }
        show(onAllNodes(hasContentDescription("Sticker preview")).onFirst())
        mainClock.advanceTimeBy(300)
        shot("3-cut-out")
        tap("Save sticker")
        until("the save") { saved != null }
        assertEquals("Kya scene hai", saved?.second)
        assertNull(problem(StickerKind.STATIC))
        assertEquals(0, closed)
    }

    @Test fun aTextStickerNeedsWordsThenSaves() = screen({
        PhotoCreatorScreen(SkiaTools(), null, { b, c -> saved = b to c }, { closed++ })
    }) {
        mainClock.advanceTimeBy(300)
        tap("Save sticker") // greyed out: nothing happens
        assertNull(saved)
        show(onAllNodes(hasContentDescription("Sunburst look")).onFirst()).performClick()
        until("the sample line") { has("Kya baat hai!") }
        shot("4-text")
        tap("Save sticker")
        until("the save") { saved != null }
        assertNull(problem(StickerKind.STATIC))
    }

    @Test fun withoutAnEncoderItSaysSoAndKeepsTheSticker() = screen({
        PhotoCreatorScreen(SkiaTools(encoder = false), null, { b, c -> saved = b to c }, { closed++ })
    }) {
        mainClock.advanceTimeBy(300)
        show(onAllNodes(hasSetTextAction()).onFirst()).performTextInput("Hello ji")
        mainClock.advanceTimeBy(300)
        tap("Save sticker")
        until("the reason") { has(CreateText.NO_ENCODER) }
        assertNull(saved)
        // Leaving now asks first, because the words would be lost.
        onAllNodes(hasContentDescription("Back")).onFirst().performClick()
        until("the question") { has("Leave without saving?") }
        tap("Discard")
        assertEquals(1, closed)
    }

    @Test fun aClipIsTrimmedPreviewedAndSaved() = screen({
        VideoCreatorScreen(SkiaTools(), { ClipLoad.Ready(TalkingClip) }, { b, c -> saved = b to c }, { closed++ })
    }) {
        until("the editor") { has("0.0 to 2.0 s · 2.0 s") }
        show(onAllNodes(hasContentDescription("End 0.1 seconds later")).onFirst())
        tap("Preview")
        until("the sticker") { onAllNodes(hasContentDescription("Moving sticker preview")).fetchSemanticsNodes().isNotEmpty() }
        shot("5-video")
        tap("Save sticker")
        until("the save") { saved != null }
        assertNull(problem(StickerKind.ANIMATED))
        assertNotNull(saved)
    }

    @Test fun aClipThatCantBeOpenedSaysWhy() = screen({
        VideoCreatorScreen(SkiaTools(), { ClipLoad.Failed(CreateText.CANT_OPEN_CLIP) }, { b, c -> saved = b to c }, { closed++ })
    }) {
        until("the reason") { has(CreateText.CANT_OPEN_CLIP) }
        tap("Go back")
        assertEquals(1, closed)
    }

    private object TalkingClip : MovingClip {
        override val durationMs = 4_000L
        override fun frame(ms: Long, side: Int, exact: Boolean) = SkiaTools.photo(side * 3 / 4, side, mood = ((ms / 100) % 8) / 8f)
    }
}
