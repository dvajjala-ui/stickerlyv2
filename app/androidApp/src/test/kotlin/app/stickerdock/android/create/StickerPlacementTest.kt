package app.stickerdock.android.create

import app.stickerdock.android.create.StickerPlacement.SAFE_MARGIN
import app.stickerdock.android.create.StickerPlacement.SIZE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the photo creator puts the subject: centred, with WhatsApp's 16 px margin even once the outline is drawn. */
class StickerPlacementTest {
    private val shapes = listOf(400 to 400, 1024 to 300, 300 to 1024, 37 to 911, 2 to 2)

    /** Clear pixels on each side of [box]: left, top, right, bottom. */
    private fun margins(box: StickerPlacement.Box) = listOf(box.left, box.top, SIZE - box.right, SIZE - box.bottom)

    @Test fun theOutlineReachesFourteenPixelsPastTheSubject() {
        // 7 px of stamp offset + the 7 px soft edge of a 3 px blur — what the S24 sticker measured (18 − 4).
        assertEquals(14f, StickerPlacement.OUTLINE_REACH, 0.001f)
    }

    @Test fun anOutlinedSubjectIsCentredWithSixteenPixelsClearAllRound() {
        for ((w, h) in shapes) {
            val drawn = StickerPlacement.place(w, h, CreateRecipe(), outlined = true).grow(StickerPlacement.OUTLINE_REACH)
            val (left, top, right, bottom) = margins(drawn)
            // Defect 18: the top margin was 4 px while the others were 18 px or more.
            assertTrue("$w×$h margins ${margins(drawn)}", margins(drawn).all { it >= SAFE_MARGIN - 0.01f })
            assertEquals("$w×$h left/right", left, right, 0.01f)
            assertEquals("$w×$h top/bottom", top, bottom, 0.01f)
            // The longer side uses all the room there is: exactly 16 px left outside the outline.
            assertEquals("$w×$h", SAFE_MARGIN, minOf(left, top), 0.01f)
        }
    }

    @Test fun aSubjectWithoutAnOutlineGetsTheSameSixteenPixels() {
        for ((w, h) in shapes) {
            val box = StickerPlacement.place(w, h, CreateRecipe(outline = false), outlined = false)
            val (left, top, right, bottom) = margins(box)
            assertEquals(left, right, 0.01f)
            assertEquals(top, bottom, 0.01f)
            assertEquals(SAFE_MARGIN, minOf(left, top), 0.01f)
        }
    }

    @Test fun theSubjectKeepsItsShape() {
        for ((w, h) in shapes) for (outlined in listOf(true, false)) {
            val box = StickerPlacement.place(w, h, CreateRecipe(caption = "kya scene"), outlined)
            assertEquals("$w×$h", w.toFloat() / h, box.width / box.height, 0.001f * w / h + 0.001f)
        }
    }

    @Test fun aCaptionTakesItsBandAndTheSubjectIsCentredInTheRest() {
        val bottom = CreateRecipe(caption = "garam chai")
        val top = bottom.copy(captionAtTop = true)
        val space = StickerPlacement.captionSpace(bottom)
        assertEquals(SIZE * 0.24f, space, 0.01f)
        assertEquals(0f, StickerPlacement.captionSpace(CreateRecipe()), 0f)

        for ((w, h) in shapes) {
            val low = StickerPlacement.place(w, h, bottom, outlined = true).grow(StickerPlacement.OUTLINE_REACH)
            // Outline and all, the subject stays above the caption's band and inside the margin.
            assertTrue(low.top >= SAFE_MARGIN - 0.01f)
            assertTrue(low.bottom <= SIZE - SAFE_MARGIN - space + 0.01f)
            assertEquals(low.left, SIZE - low.right, 0.01f)
            // Top caption: the mirror image.
            val high = StickerPlacement.place(w, h, top, outlined = true).grow(StickerPlacement.OUTLINE_REACH)
            assertEquals(low.top, SIZE - high.bottom, 0.01f)
            assertEquals(low.bottom, SIZE - high.top, 0.01f)
        }
        // A bigger caption leaves less room; the scale is limited to 0.6–1.6.
        assertEquals(SIZE * 0.24f * 1.6f, StickerPlacement.captionSpace(bottom.copy(captionScale = 9f)), 0.01f)
        assertEquals(SIZE * 0.24f * 0.6f, StickerPlacement.captionSpace(bottom.copy(captionScale = 0.1f)), 0.01f)
    }

    @Test fun zoomAndDragMoveTheSubjectFromTheSameCentre() {
        val base = StickerPlacement.place(400, 300, CreateRecipe(), outlined = false)
        val zoomed = StickerPlacement.place(400, 300, CreateRecipe(zoom = 2f), outlined = false)
        assertEquals(base.width * 2f, zoomed.width, 0.01f)
        assertEquals(base.centerX, zoomed.centerX, 0.01f)
        assertEquals(base.centerY, zoomed.centerY, 0.01f)

        val dragged = StickerPlacement.place(400, 300, CreateRecipe(offsetX = 0.25f, offsetY = -0.1f), outlined = false)
        assertEquals(base.centerX + 0.25f * SIZE, dragged.centerX, 0.01f)
        assertEquals(base.centerY - 0.1f * SIZE, dragged.centerY, 0.01f)
        assertEquals(base.width, dragged.width, 0.01f)

        // Zoom is limited to 0.5–3×, as in the creator's pinch gesture.
        assertEquals(base.width * 3f, StickerPlacement.place(400, 300, CreateRecipe(zoom = 50f), outlined = false).width, 0.01f)
        assertEquals(base.width * 0.5f, StickerPlacement.place(400, 300, CreateRecipe(zoom = 0.01f), outlined = false).width, 0.01f)
    }

    @Test fun theSafeAreaIsTheCanvasLessSixteenPixels() {
        assertEquals(StickerPlacement.Box(16f, 16f, 496f, 496f), StickerPlacement.SAFE)
        assertEquals(480f, StickerPlacement.SAFE.width, 0f)
    }
}
