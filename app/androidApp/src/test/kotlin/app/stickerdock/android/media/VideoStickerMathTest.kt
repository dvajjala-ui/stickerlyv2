package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The video-creator maths: clip options, span clamping, frame timing and the size-reduction ladder. */
class VideoStickerMathTest {

    @Test fun defaultLengthIsTwoSecondsOrTheWholeShortClip() {
        assertEquals(2_000L, VideoStickerMath.defaultLength(10_000))
        assertEquals(2_000L, VideoStickerMath.defaultLength(2_000))
        assertEquals(1_200L, VideoStickerMath.defaultLength(1_200))
        // A clip shorter than the two-frame floor still gets a usable default, not zero.
        assertTrue(VideoStickerMath.defaultLength(120) >= VideoStickerMath.MIN_CLIP_MS)
    }

    @Test fun lengthOptionsFitInsideTheVideoAndAreNeverEmpty() {
        assertEquals(listOf(1_000L, 2_000L, 3_000L), VideoStickerMath.lengthOptions(10_000))
        // A 2.4 s clip: 1 s and 2 s fit, and the whole clip is offered because it is ≤3 s.
        assertEquals(listOf(1_000L, 2_000L, 2_400L), VideoStickerMath.lengthOptions(2_400))
        // Exactly 3 s: 1 s, 2 s and the whole 3 s (no duplicate).
        assertEquals(listOf(1_000L, 2_000L, 3_000L), VideoStickerMath.lengthOptions(3_000))
        // A very short clip still offers one choice.
        assertEquals(listOf(600L), VideoStickerMath.lengthOptions(600))
        assertTrue(VideoStickerMath.lengthOptions(120).isNotEmpty())
        // No option ever exceeds 3 s even for a long video.
        assertTrue(VideoStickerMath.lengthOptions(60_000).all { it <= VideoStickerMath.MAX_CLIP_MS })
    }

    @Test fun clampLengthStaysWithinTheVideoAndTheThreeSecondCap() {
        assertEquals(3_000L, VideoStickerMath.clampLength(5_000, 10_000))     // capped at 3 s
        assertEquals(1_500L, VideoStickerMath.clampLength(5_000, 1_500))      // capped at the clip
        assertEquals(VideoStickerMath.MIN_CLIP_MS, VideoStickerMath.clampLength(10, 10_000)) // floor
    }

    @Test fun clampStartKeepsTheSectionInsideTheVideo() {
        assertEquals(0L, VideoStickerMath.clampStart(-100, 2_000, 5_000))
        assertEquals(3_000L, VideoStickerMath.clampStart(9_000, 2_000, 5_000)) // 5000 - 2000
        assertEquals(1_000L, VideoStickerMath.clampStart(1_000, 2_000, 5_000))
        // Length equals the whole video: the only valid start is 0.
        assertEquals(0L, VideoStickerMath.clampStart(400, 2_000, 2_000))
    }

    @Test fun canMoveStartOnlyWhenThereIsRoom() {
        assertTrue(VideoStickerMath.canMoveStart(2_000, 5_000))
        assertFalse(VideoStickerMath.canMoveStart(2_000, 2_000))
        assertFalse(VideoStickerMath.canMoveStart(3_000, 2_000))
    }

    @Test fun frameCountGivesAtLeastTwoFramesForAnyLoop() {
        assertEquals(2, VideoStickerMath.frameCount(100))   // rounds to 1 → floored to 2
        assertEquals(2, VideoStickerMath.frameCount(200))
        assertEquals(20, VideoStickerMath.frameCount(2_000))
        assertEquals(30, VideoStickerMath.frameCount(3_000))
    }

    @Test fun frameDurationNeverDipsBelowWhatsAppsFloor() {
        assertTrue(VideoStickerMath.frameDurationMs() >= StickerRules.MIN_FRAME_MS)
        assertEquals(100, VideoStickerMath.frameDurationMs(10))
    }

    @Test fun frameOffsetsAreEvenlySpaced() {
        assertEquals(0L, VideoStickerMath.frameOffsetMs(0))
        assertEquals(100L, VideoStickerMath.frameOffsetMs(1))
        assertEquals(500L, VideoStickerMath.frameOffsetMs(5))
    }

    @Test fun sizeLoopStopsWhenAlreadyUnderBudget() {
        val start = VideoStickerMath.firstEncode(20)
        assertNull(VideoStickerMath.nextEncode(start, lastSize = 400_000, maxBytes = 500_000, keptFrames = 20))
    }

    @Test fun sizeLoopDropsQualityFirst() {
        val start = VideoStickerMath.firstEncode(20)
        val next = VideoStickerMath.nextEncode(start, lastSize = 600_000, maxBytes = 500_000, keptFrames = 20)!!
        assertTrue("quality should drop", next.quality < start.quality)
        assertEquals("frame rate untouched on the first step", start.step, next.step)
    }

    @Test fun sizeLoopThenHalvesFrameRateThenFloorsQualityThenTrims() {
        var state = VideoStickerMath.Encode(quality = 40, step = 1, frameCap = 20)
        // Way over budget and quality already low: halve the frame rate.
        val halved = VideoStickerMath.nextEncode(state, lastSize = 2_000_000, maxBytes = 500_000, keptFrames = 20)!!
        assertTrue("step increases", halved.step > state.step)

        // Few frames left and quality still above the floor: take quality to the floor.
        state = VideoStickerMath.Encode(quality = 40, step = 10, frameCap = 20)
        val floored = VideoStickerMath.nextEncode(state, lastSize = 900_000, maxBytes = 500_000, keptFrames = 2)!!
        assertEquals(VideoStickerMath.MIN_QUALITY, floored.quality)

        // At the floor, with the frame rate already halved down to a few frames: shorten by trimming
        // trailing frames rather than halving again (which would drop below a loop).
        state = VideoStickerMath.Encode(quality = VideoStickerMath.MIN_QUALITY, step = 5, frameCap = 20)
        val trimmed = VideoStickerMath.nextEncode(state, lastSize = 900_000, maxBytes = 500_000, keptFrames = 3)!!
        assertTrue("frame cap shrinks", trimmed.frameCap < 20)
        assertTrue("at least two frames remain", trimmed.frameCap >= 2)

        // At the floor with only two frames: give up rather than loop forever.
        state = VideoStickerMath.Encode(quality = VideoStickerMath.MIN_QUALITY, step = 1, frameCap = 2)
        assertNull(VideoStickerMath.nextEncode(state, lastSize = 900_000, maxBytes = 500_000, keptFrames = 2))
    }

    @Test fun halvesTheRateWhileEnoughDecimatedFramesRemainToKeepALoop() {
        // Already decimated (step 3) with five frames kept and quality at the floor. [keptFrames] is the
        // decimated count, so halving it still leaves ~2-3 frames — a loop. The guard must look at keptFrames
        // itself, not divide by step again (which double-counts the decimation and trims too early).
        val state = VideoStickerMath.Encode(quality = VideoStickerMath.MIN_QUALITY, step = 3, frameCap = 30)
        val next = VideoStickerMath.nextEncode(state, lastSize = 900_000, maxBytes = 500_000, keptFrames = 5)!!
        assertTrue("halves the frame rate (step increases) before trimming", next.step > state.step)
        assertEquals("still a full frame cap, not a trim", 30, next.frameCap)

        // With only three frames left, halving would drop below a loop, so trimming is correct instead.
        val trim = VideoStickerMath.nextEncode(state, lastSize = 900_000, maxBytes = 500_000, keptFrames = 3)!!
        assertEquals("rate stays", state.step, trim.step)
        assertTrue("shortens by trimming", trim.frameCap < 30)
    }

    @Test fun sizeLoopConvergesWithinAFewPasses() {
        // Model a clip that shrinks ~35% per quality/rate drop; the ladder must reach ≤500 KB within six passes.
        var state = VideoStickerMath.firstEncode(30)
        var size = 1_300_000
        var passes = 0
        while (size > 500_000 && passes < 6) {
            val next = VideoStickerMath.nextEncode(state, size, 500_000, keptFrames = state.frameCap.coerceAtMost(30 / state.step)) ?: break
            // Each lever removes bytes: quality or frame-rate or trim roughly cuts a third.
            size = (size * 0.62).toInt()
            state = next
            passes++
        }
        assertTrue("converged in $passes passes at $size bytes", size <= 500_000)
    }
}
