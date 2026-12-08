package app.stickerdock.android.media

import app.stickerdock.android.media.TrimMath.Grab
import app.stickerdock.android.media.TrimMath.Window
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filmstrip trimmer's rules: length limits, clamping, snapping, handle drags, the readout and touch targets. */
class TrimMathTest {

    @Test fun lengthLimitsAreHalfASecondToFiveOrTheWholeShortClip() {
        assertEquals(500L, TrimMath.minLength(12_000))
        assertEquals(5_000L, TrimMath.maxLength(12_000))
        // A 3 s clip can be used whole, never more.
        assertEquals(3_000L, TrimMath.maxLength(3_000))
        // A clip shorter than half a second is its own minimum and maximum: it is used whole.
        assertEquals(300L, TrimMath.minLength(300))
        assertEquals(300L, TrimMath.maxLength(300))
        assertFalse(TrimMath.adjustable(300))
        assertFalse(TrimMath.adjustable(500))
        assertTrue(TrimMath.adjustable(501))
        // Nonsense durations never go negative.
        assertEquals(0L, TrimMath.minLength(-5))
        assertEquals(0L, TrimMath.maxLength(0))
    }

    @Test fun aNewClipStartsWithItsFirstTwoSecondsOrAllOfAShortOne() {
        assertEquals(Window(0, 2_000), TrimMath.initial(12_000))
        assertEquals(Window(0, 1_200), TrimMath.initial(1_200))
        // Shorter than half a second: the whole clip, not a window longer than the clip.
        assertEquals(Window(0, 300), TrimMath.initial(300))
    }

    @Test fun clampPutsARestoredWindowBackInsideTheClip() {
        // Too long: cut to 5 s. Past the end: slid back.
        assertEquals(Window(0, 5_000), TrimMath.clamp(Window(0, 9_000), 12_000))
        assertEquals(Window(10_000, 12_000), TrimMath.clamp(Window(11_500, 13_500), 12_000))
        // Too short: stretched to half a second.
        assertEquals(Window(1_000, 1_500), TrimMath.clamp(Window(1_000, 1_100), 12_000))
        // Negative start.
        assertEquals(Window(0, 2_000), TrimMath.clamp(Window(-400, 1_600), 12_000))
        // A window saved for a longer clip, restored on a shorter one.
        assertEquals(Window(0, 800), TrimMath.clamp(Window(3_000, 6_000), 800))
    }

    @Test fun timesSnapToATenthOfASecondAndToTheVeryEnd() {
        assertEquals(800L, TrimMath.snap(830, 12_000))
        assertEquals(900L, TrimMath.snap(850, 12_000))
        assertEquals(0L, TrimMath.snap(-200, 12_000))
        assertEquals(12_000L, TrimMath.snap(99_999, 12_000))
        // The clip ends off the grid at 12.04 s: anything nearer the end than 0.05 s lands on the end itself.
        assertEquals(12_040L, TrimMath.snap(12_010, 12_040))
        assertEquals(12_000L, TrimMath.snap(11_960, 12_040))
        // Snapping never invents time past the end.
        assertEquals(480L, TrimMath.snap(470, 480))
    }

    @Test fun draggingTheStartHandleKeepsTheLengthWithinLimits() {
        val w = Window(2_000, 4_000)
        // An ordinary drag just moves the start.
        assertEquals(Window(1_200, 4_000), TrimMath.dragStart(w, 1_230, 12_000))
        // Dragged right up against the end: the end is pushed along so half a second remains.
        assertEquals(Window(3_800, 4_300), TrimMath.dragStart(w, 3_800, 12_000))
        // Dragged far left: the end is pulled along so the window never passes 5 s.
        assertEquals(Window(0, 5_000), TrimMath.dragStart(Window(6_000, 8_000), -50, 12_000))
        // Dragged past the end of the clip: stops where half a second still fits.
        assertEquals(Window(11_500, 12_000), TrimMath.dragStart(w, 50_000, 12_000))
    }

    @Test fun draggingTheEndHandleKeepsTheLengthWithinLimits() {
        val w = Window(2_000, 4_000)
        assertEquals(Window(2_000, 5_500), TrimMath.dragEnd(w, 5_540, 12_000))
        // Dragged left past the start: the start is pushed back.
        assertEquals(Window(1_000, 1_500), TrimMath.dragEnd(w, 1_500, 12_000))
        // Dragged far right: the start is pulled along (the window slides at 5 s), so a long clip is reachable.
        assertEquals(Window(6_000, 11_000), TrimMath.dragEnd(w, 11_000, 12_000))
        // Dragged before the clip starts: half a second from zero.
        assertEquals(Window(0, 500), TrimMath.dragEnd(w, -900, 12_000))
        // The off-grid end of the clip can be selected.
        assertEquals(Window(8_000, 12_040), TrimMath.dragEnd(Window(8_000, 10_000), 12_030, 12_040))
    }

    @Test fun everyDragLeavesAValidWindow() {
        for (duration in longArrayOf(120, 300, 500, 640, 1_000, 3_000, 5_000, 5_030, 12_040, 600_000)) {
            var w = TrimMath.initial(duration)
            val targets = longArrayOf(-1_000, 0, 49, 260, 501, 2_950, 4_999, 7_777, duration - 1, duration, duration + 5_000)
            for (t in targets) for (edge in listOf(Grab.START, Grab.END, Grab.WINDOW)) {
                w = when (edge) {
                    Grab.START -> TrimMath.dragStart(w, t, duration)
                    Grab.END -> TrimMath.dragEnd(w, t, duration)
                    else -> TrimMath.moveTo(w, t, duration)
                }
                val where = "duration=$duration target=$t edge=$edge window=$w"
                assertTrue(where, w.startMs >= 0 && w.endMs <= duration)
                assertTrue(where, w.lengthMs >= TrimMath.minLength(duration))
                assertTrue(where, w.lengthMs <= TrimMath.maxLength(duration))
            }
        }
    }

    @Test fun movingTheWindowKeepsItsLength() {
        val w = Window(2_000, 4_500)
        assertEquals(Window(3_300, 5_800), TrimMath.moveTo(w, 3_340, 12_000))
        assertEquals(Window(0, 2_500), TrimMath.moveTo(w, -700, 12_000))
        assertEquals(Window(9_500, 12_000), TrimMath.moveTo(w, 11_900, 12_000))
        // The whole clip selected: there is nowhere to move it.
        assertEquals(Window(0, 3_000), TrimMath.moveTo(Window(0, 3_000), 1_000, 3_000))
    }

    @Test fun nudgeMovesOneEdgeATenthOfASecond() {
        val w = Window(2_000, 4_000)
        assertEquals(Window(1_900, 4_000), TrimMath.nudge(w, Grab.START, -100, 12_000))
        assertEquals(Window(2_000, 4_100), TrimMath.nudge(w, Grab.END, 100, 12_000))
        assertEquals(w, TrimMath.nudge(w, Grab.NONE, 100, 12_000))
        // At the limits a nudge follows the drag rules instead of breaking them.
        assertEquals(Window(0, 500), TrimMath.nudge(Window(0, 500), Grab.END, -100, 12_000))
        assertEquals(Window(100, 5_100), TrimMath.nudge(Window(0, 5_000), Grab.END, 100, 12_000))
    }

    @Test fun readoutShowsStartEndAndLength() {
        assertEquals("0.8 to 2.8 s · 2.0 s", TrimMath.readout(Window(800, 2_800)))
        assertEquals("0.0 to 0.5 s · 0.5 s", TrimMath.readout(Window(0, 500)))
        assertEquals("10.0 to 12.0 s · 2.0 s", TrimMath.readout(Window(10_000, 12_040)))
        assertEquals("61.3", TrimMath.seconds(61_250))
        assertEquals("0.0", TrimMath.seconds(-10))
    }

    @Test fun theFilmstripShowsEightToTenEvenlySpreadFrames() {
        // 264 dp strip, 56 dp cells → 5 would fit, but never fewer than 8.
        assertEquals(8, TrimMath.stripFrames(264f, 56f))
        assertEquals(9, TrimMath.stripFrames(500f, 56f))
        assertEquals(10, TrimMath.stripFrames(2_000f, 56f))
        assertEquals(8, TrimMath.stripFrames(300f, 0f))

        val times = TrimMath.stripTimes(10_000, 10)
        assertEquals(10, times.size)
        assertEquals(500L, times.first())      // the middle of the first tenth
        assertEquals(9_500L, times.last())
        assertTrue(times.zipWithNext().all { (a, b) -> b - a == 1_000L })
        // Every time is a moment that exists in the clip, even a very short one.
        assertTrue(TrimMath.stripTimes(90, 8).all { it in 0..89 })
        assertTrue(TrimMath.stripTimes(0, 8).isEmpty())
    }

    @Test fun positionsAndTimesConvertBothWays() {
        assertEquals(6_000L, TrimMath.msAt(150f, 300f, 12_000))
        assertEquals(0L, TrimMath.msAt(-40f, 300f, 12_000))
        assertEquals(12_000L, TrimMath.msAt(900f, 300f, 12_000))
        assertEquals(0L, TrimMath.msAt(10f, 0f, 12_000)) // not laid out yet
        assertEquals(150f, TrimMath.pxAt(6_000, 300f, 12_000), 0.01f)
        assertEquals(300f, TrimMath.pxAt(99_000, 300f, 12_000), 0.01f)
        assertEquals(0f, TrimMath.pxAt(500, 300f, 0), 0.01f)
    }

    @Test fun aTouchGrabsTheNearestHandleOrTheWindow() {
        // Window from 100 to 200 px; each handle answers 32 px outside its edge and 16 px inside.
        fun grab(x: Float) = TrimMath.grabAt(x, startPx = 100f, endPx = 200f, outerPx = 32f, innerPx = 16f)
        assertEquals(Grab.START, grab(70f))
        assertEquals(Grab.START, grab(115f))
        assertEquals(Grab.WINDOW, grab(150f))
        assertEquals(Grab.END, grab(190f))
        assertEquals(Grab.END, grab(231f))
        assertEquals(Grab.NONE, grab(60f))
        assertEquals(Grab.NONE, grab(240f))

        // A window only 6 px wide (half a second of a long clip): both handles claim the middle, the nearer side wins,
        // and both stay grabbable.
        fun narrow(x: Float) = TrimMath.grabAt(x, startPx = 100f, endPx = 106f, outerPx = 32f, innerPx = 16f)
        assertEquals(Grab.START, narrow(101f))
        assertEquals(Grab.END, narrow(105f))
        assertEquals(Grab.START, narrow(80f))
        assertEquals(Grab.END, narrow(130f))
    }
}
