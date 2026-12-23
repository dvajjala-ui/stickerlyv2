package app.stickerdock.create

import app.stickerdock.create.TrimMath.Grab
import app.stickerdock.create.TrimMath.Window
import app.stickerdock.core.StickerRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone creators' rules that need no picture: placement, looks, the trimmer, timing and the size ladder. */
class StickerMathTest {
    private val shapes = listOf(400 to 400, 1024 to 300, 300 to 1024, 37 to 911, 2 to 2)

    @Test fun anOutlinedSubjectIsCentredWithSixteenPixelsClearAllRound() {
        for ((w, h) in shapes) {
            val drawn = StickerPlacement.place(w, h, CreateRecipe(), outlined = true).grow(StickerPlacement.OUTLINE_REACH)
            val margins = listOf(drawn.left, drawn.top, 512 - drawn.right, 512 - drawn.bottom)
            assertTrue(margins.all { it >= 15.99f }, "$w×$h margins $margins")
            assertEquals(16f, margins.min(), 0.01f)
            assertEquals(drawn.left, 512 - drawn.right, 0.01f)
        }
    }

    @Test fun aCaptionTakesItsBandAndTheSubjectKeepsItsShape() {
        val low = StickerPlacement.place(300, 600, CreateRecipe(caption = "garam chai"), outlined = true)
        val high = StickerPlacement.place(300, 600, CreateRecipe(caption = "garam chai", captionAtTop = true), outlined = true)
        assertTrue(low.bottom < 512 - 16 - 512 * 0.24f)
        assertEquals(low.top, 512 - high.bottom, 0.01f)
        assertEquals(0.5f, low.width / low.height, 0.001f)
    }

    @Test fun aLookChangesTheStyleAndKeepsWhatTheUserMade() {
        val mine = CreateRecipe(caption = "Aaj mood nahi hai", zoom = 1.4f, offsetX = 0.1f, captionScale = 1.2f)
        Look.ALL.forEach { look ->
            val styled = look.applyTo(mine)
            assertEquals("Aaj mood nahi hai", styled.caption)
            assertEquals(listOf(1.4f, 0.1f, 1.2f), listOf(styled.zoom, styled.offsetX, styled.captionScale))
            assertEquals(listOf(look), Look.ALL.filter { it.matches(styled) })
            assertTrue(look.stamp in STAMPS, "${look.name}'s stamp can be picked by hand too")
        }
        assertEquals("Pyaar ho gaya", Look.ALL.single { it.name == "Love" }.applyTo(CreateRecipe()).caption)
    }

    @Test fun theTrimmerOffersHalfASecondToThree() {
        assertEquals(Window(0, 2_000), TrimMath.initial(12_000))
        assertEquals(Window(0, 300), TrimMath.initial(300))
        assertEquals(Window(0, 3_000), TrimMath.clamp(Window(0, 9_000), 12_000))
        assertEquals(Window(1_000, 1_500), TrimMath.clamp(Window(1_000, 1_100), 12_000))
        // Dragging the end past the limit pulls the start along; nudging the start keeps the shortest length.
        assertEquals(Window(5_000, 8_000), TrimMath.dragEnd(Window(0, 2_000), 8_000, 12_000))
        assertEquals(Window(100, 600), TrimMath.nudge(Window(0, 500), Grab.START, 100, 12_000))
        assertEquals("0.8 to 2.8 s · 2.0 s", TrimMath.readout(Window(800, 2_800)))
        assertEquals(8, TrimMath.stripTimes(2_000, 8).size)
    }

    @Test fun everySampledFrameLiesInsideTheClip() {
        assertEquals(30, ClipMath.frameCount(ClipMath.MAX_CLIP_MS))
        assertEquals(2, ClipMath.frameCount(120))
        assertEquals(1_300L, ClipMath.frameTimeMs(1_000, 3, 12_000))
        assertEquals(1_999L, ClipMath.frameTimeMs(1_900, 5, 2_000))
        assertTrue(30 * ClipMath.FRAME_MS <= StickerRules.MAX_ANIMATION_MS)
    }

    @Test fun aGifFrameIsFoundByItsTime() {
        val times = listOf(100, 50, 200)
        assertEquals(listOf(0, 0, 1, 2, 2, 2), listOf(0L, 99L, 100L, 150L, 349L, 9_999L).map { ClipMath.frameAt(it, times) })
        assertEquals(listOf(100, 100, 20, 1_500), listOf(0.0, 0.01, 0.02, 1.5).map(ClipMath::gifFrameMs))
    }

    @Test fun aWidePictureIsFittedAndCentred() {
        val box = ClipMath.placement(1_920, 1_080, ClipMath.VIDEO_MARGIN)
        assertEquals(480f, box.width, 0.01f)
        assertEquals(270f, box.height, 0.01f)
        assertEquals(256f, box.centerY, 0.01f)
    }

    @Test fun theNoteSaysWhatFittingCost() {
        assertNull(ClipMath.fitNote(2_000, 10, shortened = false))
        assertEquals("Made at 5 frames a second instead of 10 to fit WhatsApp's 500 KB limit.", ClipMath.fitNote(2_000, 5, shortened = false))
        assertEquals("Shortened to 1.2 s, at 5 frames a second, to fit WhatsApp's 500 KB limit.", ClipMath.fitNote(1_200, 5, shortened = true))
    }

    /** A 512 × 512 lossy WebP header padded to [size] bytes: enough for the size and header checks. */
    private fun webp(size: Int, side: Int = 512): ByteArray {
        val out = ByteArray(size)
        fun put(at: Int, vararg b: Int) = b.forEachIndexed { i, v -> out[at + i] = v.toByte() }
        fun put32(at: Int, v: Int) = put(at, v, v shr 8, v shr 16, v shr 24)
        "RIFF".encodeToByteArray().copyInto(out); put32(4, size - 8)
        "WEBPVP8 ".encodeToByteArray().copyInto(out, 8); put32(16, size - 20)
        put(23, 0x9d, 0x01, 0x2a, side, side shr 8, side, side shr 8)
        return out
    }

    @Test fun qualityStepsDownUntilTheStickerFits() {
        val asked = mutableListOf<Int>()
        val out = StickerFit.still { quality -> asked += quality; webp(quality * 1_500) }
        assertEquals(listOf(92, 85, 78, 70, 62), asked)
        assertEquals(93_000, out?.size)
        assertTrue(StickerFit.QUALITIES.all { it < 100 } && StickerFit.QUALITIES == StickerFit.QUALITIES.sortedDescending())
    }

    @Test fun aPictureThatNeverFitsOrIsWrongIsRefused() {
        var tries = 0
        assertNull(StickerFit.still { tries++; webp(100_002) })
        assertEquals(StickerFit.QUALITIES.size, tries)
        assertNull(StickerFit.still { webp(5_000, side = 300) }, "a wrong size never leaves the creator")
        assertNull(StickerFit.still { ByteArray(500) }, "nor does something that isn't WebP")
    }

    @Test fun aMissingEncoderIsToldApart() {
        assertFailsWith<NoEncoderException> { StickerFit.still { null } }
    }

    @Test fun leavingAsksOnlyWhenThereIsSomethingToLose() {
        assertEquals(Leave.NOW, leaveRule(edited = false, making = false, saving = false))
        assertEquals(Leave.ASK, leaveRule(edited = true, making = false, saving = false))
        assertEquals(Leave.ASK_STOP, leaveRule(edited = true, making = true, saving = false))
        assertEquals(Leave.WAIT, leaveRule(edited = true, making = true, saving = true))
    }

    @Test fun aFastSwipeLeavesNoGapsAndOldStrokesAreKept() {
        val stamps = BrushMath.stamps(BrushMath.Dot(0f, 0f), BrushMath.Dot(100f, 0f), radiusPx = 20f)
        assertEquals(BrushMath.Dot(100f, 0f), stamps.last())
        assertTrue((listOf(BrushMath.Dot(0f, 0f)) + stamps).zipWithNext().all { (a, b) -> b.x - a.x <= 7.01f })
        val full = List(BrushMath.UNDO_LIMIT) { it }
        assertEquals(0, BrushMath.advance(full, 99).flushed)
        assertNull(BrushMath.toBitmap(5f, 50f, BrushMath.fit(100, 200, 100f, 100f), 100, 200), "beside the picture")
    }
}
