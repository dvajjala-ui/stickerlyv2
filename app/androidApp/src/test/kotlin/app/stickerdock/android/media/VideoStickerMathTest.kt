package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The video-encoder maths: span limits, frame timing, the size-reduction ladder and what the user is told. */
class VideoStickerMathTest {

    @Test fun defaultLengthIsTwoSecondsOrTheWholeShortClip() {
        assertEquals(2_000L, VideoStickerMath.defaultLength(10_000))
        assertEquals(2_000L, VideoStickerMath.defaultLength(2_000))
        assertEquals(1_200L, VideoStickerMath.defaultLength(1_200))
        // A clip shorter than the two-frame floor still gets a usable default, not zero.
        assertTrue(VideoStickerMath.defaultLength(120) >= VideoStickerMath.MIN_CLIP_MS)
    }

    @Test fun clampLengthStaysWithinTheVideoAndTheFiveSecondCap() {
        assertEquals(5_000L, VideoStickerMath.clampLength(8_000, 10_000))     // capped at 5 s
        assertEquals(4_000L, VideoStickerMath.clampLength(4_000, 10_000))     // 3–5 s is allowed now
        assertEquals(1_500L, VideoStickerMath.clampLength(5_000, 1_500))      // capped at the clip
        assertEquals(VideoStickerMath.MIN_CLIP_MS, VideoStickerMath.clampLength(10, 10_000)) // floor
        // A clip shorter than the two-frame floor is used whole rather than stretched past its end.
        assertEquals(120L, VideoStickerMath.clampLength(2_000, 120))
    }

    @Test fun frameCountGivesAtLeastTwoFramesForAnyLoop() {
        assertEquals(2, VideoStickerMath.frameCount(100))   // rounds to 1 → floored to 2
        assertEquals(2, VideoStickerMath.frameCount(200))
        assertEquals(20, VideoStickerMath.frameCount(2_000))
        assertEquals(30, VideoStickerMath.frameCount(3_000))
        assertEquals(50, VideoStickerMath.frameCount(5_000))
        // A clip shorter than half a second still loops: 0.3 s is three frames, and none is sampled past its end.
        assertEquals(3, VideoStickerMath.frameCount(300))
        assertTrue(VideoStickerMath.frameOffsetMs(VideoStickerMath.frameCount(300) - 1) < 300)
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

    @Test fun aFiveSecondVideoStartsWithEveryFrameWhileImportsStillThinLongAnimations() {
        // Video: 50 sampled frames, all kept on the first pass (10 fps).
        assertEquals(1, VideoStickerMath.firstEncode(50, VideoStickerMath.VIDEO_MAX_FRAMES).step)
        assertEquals(50, VideoStickerMath.VIDEO_MAX_FRAMES)
        // Imported animations keep the old 32-frame ceiling.
        assertEquals(2, VideoStickerMath.firstEncode(50).step)
        assertEquals(1, VideoStickerMath.firstEncode(30).step)
    }

    @Test fun videoNeverDropsBelowFiveFramesASecond() {
        assertEquals(2, VideoStickerMath.VIDEO_MAX_STEP)
        // Four times over budget: an import would jump to every fourth frame, a video stops at every second (5 fps).
        val start = VideoStickerMath.Encode(quality = 40, step = 1, frameCap = 50)
        val free = VideoStickerMath.nextEncode(start, lastSize = 2_000_000, maxBytes = 500_000, keptFrames = 50)!!
        val video = VideoStickerMath.nextEncode(start, 2_000_000, 500_000, keptFrames = 50, maxStep = VideoStickerMath.VIDEO_MAX_STEP)!!
        assertEquals(4, free.step)
        assertEquals(2, video.step)
        assertEquals(5, VideoStickerMath.fpsFor(video.step))

        // Already at 5 fps and still too big: quality goes to the floor, the rate is left alone…
        val floored = VideoStickerMath.nextEncode(video, 900_000, 500_000, keptFrames = 25, maxStep = 2)!!
        assertEquals(2, floored.step)
        assertEquals(VideoStickerMath.MIN_QUALITY, floored.quality)
        // …and after that the clip is shortened, not slowed further.
        val trimmed = VideoStickerMath.nextEncode(floored, 700_000, 500_000, keptFrames = 25, maxStep = 2)!!
        assertEquals(2, trimmed.step)
        assertEquals(17, trimmed.frameCap) // 25 frames × 500/700
    }

    @Test fun aHeavyFiveSecondClipFitsWithinTheVideoPasses() {
        // Model: size is proportional to frames kept and falls with quality (72 → 1.0, 55 → 0.75, 40 → 0.6, 28 → 0.45).
        fun size(e: VideoStickerMath.Encode, kept: Int) = (kept * 60_000 * when {
            e.quality >= 72 -> 1.0; e.quality >= 55 -> 0.75; e.quality >= 40 -> 0.6; else -> 0.45
        }).toInt()
        fun kept(e: VideoStickerMath.Encode) = minOf(e.frameCap, VideoStickerMath.fullFrames(50, e.step))

        var state = VideoStickerMath.firstEncode(50, VideoStickerMath.VIDEO_MAX_FRAMES)
        var passes = 1
        while (size(state, kept(state)) > 500_000) {
            val next = VideoStickerMath.nextEncode(state, size(state, kept(state)), 500_000, kept(state), VideoStickerMath.VIDEO_MAX_STEP)
            assertNotNull("ladder gave up at $state", next)
            state = next!!
            passes++
            assertTrue("took more than ${VideoStickerMath.VIDEO_PASSES} passes", passes <= VideoStickerMath.VIDEO_PASSES)
        }
        // 3 MB at full settings cannot fit at 5 fps alone: the result is both slower and shorter, never under 5 fps.
        assertEquals(5, VideoStickerMath.fpsFor(state.step))
        assertTrue(kept(state) < VideoStickerMath.fullFrames(50, state.step))
        assertTrue(kept(state) >= 2)
    }

    @Test fun fullFramesCountsEveryStepthFrame() {
        assertEquals(50, VideoStickerMath.fullFrames(50, 1))
        assertEquals(25, VideoStickerMath.fullFrames(50, 2))
        assertEquals(17, VideoStickerMath.fullFrames(50, 3)) // frames 0, 3, … 48
        assertEquals(10, VideoStickerMath.fpsFor(1))
        assertEquals(5, VideoStickerMath.fpsFor(2))
        assertEquals(1, VideoStickerMath.fpsFor(40))
    }

    @Test fun theUserIsToldWhenTheStickerWasSlowedOrShortened() {
        // Exactly what was asked for: nothing to say.
        assertNull(VideoStickerMath.fitNote(madeMs = 2_000, fps = 10, shortened = false))
        assertEquals("Made at 5 frames a second instead of 10 to fit WhatsApp's 500 KB limit.",
            VideoStickerMath.fitNote(5_000, 5, shortened = false))
        assertEquals("Shortened to 3.4 s to fit WhatsApp's 500 KB limit.",
            VideoStickerMath.fitNote(3_400, 10, shortened = true))
        assertEquals("Shortened to 3.4 s, at 5 frames a second, to fit WhatsApp's 500 KB limit.",
            VideoStickerMath.fitNote(3_400, 5, shortened = true))
    }

    @Test fun anUprightVideoFrameKeepsWhatsAppsMarginOnEverySide() {
        // The phone check of 8 Dec: a 720×1280 clip filled the canvas from top to bottom (rows 0 and 511).
        val p = VideoStickerMath.placement(288, 512, VideoStickerMath.VIDEO_MARGIN)
        assertEquals(16f, p.top, 0.01f)
        assertEquals(496f, p.bottom, 0.01f)
        assertTrue(p.left >= 16f && StickerRules.PIXELS - p.right >= 16f)
        assertEquals(p.left, StickerRules.PIXELS - p.right, 0.01f) // centred
        assertEquals(288f / 512f, (p.right - p.left) / (p.bottom - p.top), 0.001f) // never stretched
    }

    @Test fun aWideOrSquareFrameIsFittedInsideTheMarginToo() {
        val wide = VideoStickerMath.placement(1920, 1080, VideoStickerMath.VIDEO_MARGIN)
        assertEquals(16f, wide.left, 0.01f)
        assertEquals(496f, wide.right, 0.01f)
        assertEquals(256f, (wide.top + wide.bottom) / 2, 0.01f)
        val square = VideoStickerMath.placement(512, 512, VideoStickerMath.VIDEO_MARGIN)
        assertEquals(VideoStickerMath.Placement(16f, 16f, 496f, 496f), square)
    }

    @Test fun importedAnimationsStillFillTheCanvasAndOddInputIsSafe() {
        // Re-encoded imports bring their own margins: no extra inset for them.
        assertEquals(VideoStickerMath.Placement(0f, 0f, 512f, 512f), VideoStickerMath.placement(256, 256))
        // A zero-sized or absurd margin never produces an empty or inverted rectangle.
        val zero = VideoStickerMath.placement(0, 0, VideoStickerMath.VIDEO_MARGIN)
        assertTrue(zero.right > zero.left && zero.bottom > zero.top)
        val huge = VideoStickerMath.placement(100, 100, 10_000)
        assertTrue(huge.right - huge.left >= StickerRules.PIXELS / 2f)
    }
}
