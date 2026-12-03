package app.stickerdock.android.create

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** The cutout touch-up brush geometry: fit, view→bitmap mapping, radius, drag stamping and undo history. */
class BrushMathTest {

    @Test fun fitCentresASquareBitmapInASquareBox() {
        val f = BrushMath.fit(512, 512, 1000f, 1000f)
        assertEquals(1000f / 512f, f.scale, 1e-4f)
        assertEquals(0f, f.left, 1e-4f)
        assertEquals(0f, f.top, 1e-4f)
    }

    @Test fun fitLetterboxesAWideBitmap() {
        // 400×200 into a 1000 square: scale 2.5, height 500, so 250 px of top/bottom margin.
        val f = BrushMath.fit(400, 200, 1000f, 1000f)
        assertEquals(2.5f, f.scale, 1e-4f)
        assertEquals(0f, f.left, 1e-4f)
        assertEquals(250f, f.top, 1e-4f)
    }

    @Test fun fitIsSafeOnDegenerateInputs() {
        assertEquals(1f, BrushMath.fit(0, 0, 100f, 100f).scale, 1e-4f)
        assertEquals(1f, BrushMath.fit(100, 100, 0f, 0f).scale, 1e-4f)
    }

    @Test fun viewPointMapsBackToBitmapPixels() {
        val f = BrushMath.fit(400, 200, 1000f, 1000f) // scale 2.5, top margin 250
        // Centre of the box → centre of the bitmap.
        assertEquals(BrushMath.Dot(200f, 100f), BrushMath.toBitmap(500f, 500f, f, 400, 200))
        // A touch 250 px down from the top is the top edge of the image.
        assertEquals(0f, BrushMath.toBitmap(0f, 250f, f, 400, 200)!!.y, 1e-3f)
    }

    @Test fun touchesInTheLetterboxMarginArePaintNothing() {
        val f = BrushMath.fit(400, 200, 1000f, 1000f) // 250 px top/bottom margins
        assertNull("above the image", BrushMath.toBitmap(500f, 100f, f, 400, 200))
        assertNull("below the image", BrushMath.toBitmap(500f, 900f, f, 400, 200))
    }

    @Test fun radiusGrowsWithTheSliderAndScalesToTheBitmap() {
        val small = BrushMath.radiusPx(0f, 512)
        val big = BrushMath.radiusPx(1f, 512)
        assertEquals(BrushMath.MIN_RADIUS_FRACTION * 512, small, 1e-3f)
        assertEquals(BrushMath.MAX_RADIUS_FRACTION * 512, big, 1e-3f)
        assertTrue(big > small)
        // Clamped outside 0..1.
        assertEquals(small, BrushMath.radiusPx(-5f, 512), 1e-3f)
        assertEquals(big, BrushMath.radiusPx(5f, 512), 1e-3f)
    }

    @Test fun aShortMoveStampsJustTheEndpoint() {
        val stamps = BrushMath.stamps(BrushMath.Dot(10f, 10f), BrushMath.Dot(11f, 10f), radiusPx = 40f)
        assertEquals(listOf(BrushMath.Dot(11f, 10f)), stamps)
    }

    @Test fun aLongDragStampsEvenlyWithNoGaps() {
        val from = BrushMath.Dot(0f, 0f)
        val to = BrushMath.Dot(300f, 0f)
        val radius = 40f
        val stamps = BrushMath.stamps(from, to, radius)
        val spacing = radius * BrushMath.STAMP_SPACING_FRACTION // 14
        // The endpoint is always the last stamp.
        assertEquals(to, stamps.last())
        // No two consecutive stamps are more than one spacing apart (continuous line).
        var prev = from
        for (dot in stamps) {
            assertTrue("gap ${hypot(dot.x - prev.x, dot.y - prev.y)} > $spacing", hypot(dot.x - prev.x, dot.y - prev.y) <= spacing + 1e-3f)
            prev = dot
        }
    }

    @Test fun undoHistoryIsBoundedAndPopsTheNewest() {
        var history = emptyList<Int>()
        repeat(BrushMath.UNDO_LIMIT + 10) { history = BrushMath.advance(history, it).history }
        assertEquals(BrushMath.UNDO_LIMIT, history.size)
        // The oldest strokes fell off the undo history; the newest is last.
        assertEquals(BrushMath.UNDO_LIMIT + 9, history.last())

        val after = BrushMath.undo(history)
        assertEquals(history.size - 1, after.size)
        assertEquals(history[history.size - 2], after.last())
        // Undo on empty is a no-op, never a crash.
        assertTrue(BrushMath.undo(emptyList<Int>()).isEmpty())
    }

    @Test fun belowTheLimitNothingIsFlushed() {
        val history = (0 until BrushMath.UNDO_LIMIT - 1).toList()
        val advanced = BrushMath.advance(history, 99)
        assertNull("nothing should be flushed while there is room", advanced.flushed)
        assertEquals(BrushMath.UNDO_LIMIT, advanced.history.size)
        assertEquals(99, advanced.history.last())
    }

    @Test fun overflowStrokeIsFlushedNotDropped() {
        // Fill the history to the cap, then add one more.
        val full = (0 until BrushMath.UNDO_LIMIT).toList()
        val advanced = BrushMath.advance(full, 999)
        // The oldest stroke is handed back so the caller can bake it in permanently — never silently lost.
        assertEquals(0, advanced.flushed)
        assertEquals(BrushMath.UNDO_LIMIT, advanced.history.size)
        assertEquals(1, advanced.history.first())
        assertEquals(999, advanced.history.last())
    }
}
