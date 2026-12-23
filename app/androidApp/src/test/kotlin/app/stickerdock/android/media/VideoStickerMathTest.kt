package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The video-encoder maths: span limits, frame timing and what the user is told. */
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

    @Test fun frameOffsetsAreEvenlySpaced() {
        assertEquals(0L, VideoStickerMath.frameOffsetMs(0))
        assertEquals(100L, VideoStickerMath.frameOffsetMs(1))
        assertEquals(500L, VideoStickerMath.frameOffsetMs(5))
    }

    @Test fun aShortClipStartsAtFifteenFramesASecondAndALongOneAtTen() {
        assertEquals(15, VideoStickerMath.fpsFor(VideoStickerMath.firstStep(2_000)))
        assertEquals(15, VideoStickerMath.fpsFor(VideoStickerMath.firstStep(VideoStickerMath.SMOOTH_CLIP_MS)))
        assertEquals(10, VideoStickerMath.fpsFor(VideoStickerMath.firstStep(5_000)))
        // Either way about 50 pictures at most are read in the first pass.
        for (length in longArrayOf(2_000, 3_000, 5_000))
            assertTrue(VideoStickerMath.frameCount(length, VideoStickerMath.GRID_FPS) / VideoStickerMath.firstStep(length) <= 50)
    }

    @Test fun videoNeverDropsBelowFiveFramesASecond() {
        assertEquals(5, VideoStickerMath.fpsFor(VideoStickerMath.SLOWEST_STEP))
        assertEquals(7, VideoStickerMath.fpsFor(4))
        assertEquals(1, VideoStickerMath.fpsFor(40))
    }

    @Test fun gridFramesAddUpToTheClipAndLastLongEnough() {
        val fps = VideoStickerMath.GRID_FPS
        val count = VideoStickerMath.frameCount(2_000, fps)
        assertEquals(2_000L, VideoStickerMath.frameOffsetMs(count, fps))
        for (i in 0 until count)
            assertTrue(VideoStickerMath.frameOffsetMs(i + 1, fps) - VideoStickerMath.frameOffsetMs(i, fps) >= StickerRules.MIN_FRAME_MS)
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
