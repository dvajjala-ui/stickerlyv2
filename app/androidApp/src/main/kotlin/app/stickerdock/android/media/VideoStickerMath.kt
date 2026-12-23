package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure maths for the video → moving sticker encoder: how long a span may be, how many frames it samples and
 * where they are drawn, plus the sentence that tells the user what fitting WhatsApp's 500 KB cost. Choosing quality
 * and frame rate is [app.stickerdock.core.AnimationPlan]. The trimmer's own maths (the window and its
 * handles) is in [TrimMath]. No Android types here, so every decision is unit-tested in [VideoStickerMathTest].
 */
object VideoStickerMath {
    /** The frame rate a video sticker is expected to reach; slower ones come with a note. Also the trimmer's step. */
    const val FPS = 10

    /** Frames are picked from this grid: every 2nd is 15 a second, every 3rd is 10, every 6th is 5. */
    const val GRID_FPS = 30

    /** Up to this length a clip starts at 15 frames a second; more pictures than that rarely fit from real footage. */
    const val SMOOTH_CLIP_MS = 3_000L

    /** Every how many grid frames the first pass keeps. */
    fun firstStep(lengthMs: Long): Int = if (lengthMs <= SMOOTH_CLIP_MS) 2 else 3

    /**
     * WhatsApp allows up to 10 s, but a sticker reads best as a short loop and 5 s of ordinary video is about what
     * fits 500 KB at 10 fps (a 2 s test clip came to 168 KB), so the creator offers at most 5 s.
     */
    const val MAX_CLIP_MS = 5_000L

    /** A sticker needs a visible loop: at least two sampled frames (0.1 s apart at 10 fps). */
    const val MIN_CLIP_MS = 200L

    /** The default span: 2 s, or the whole clip when it is shorter (never under the two-frame floor). */
    fun defaultLength(durationMs: Long): Long =
        if (durationMs <= 0) 2_000L else min(2_000L, max(MIN_CLIP_MS, durationMs))

    /** Clamps a chosen length to something that fits the video and samples at least two frames. */
    fun clampLength(lengthMs: Long, durationMs: Long): Long {
        val ceiling = if (durationMs <= 0) MAX_CLIP_MS else min(MAX_CLIP_MS, durationMs)
        return lengthMs.coerceIn(min(MIN_CLIP_MS, ceiling), ceiling)
    }

    /** Number of frames a [lengthMs] span samples at [fps]; always at least two so there is a loop. */
    fun frameCount(lengthMs: Long, fps: Int = FPS): Int =
        max(2, (lengthMs * fps / 1000.0).roundToInt())

    /** Time offset (ms) of sampled frame [index] within the span. */
    fun frameOffsetMs(index: Int, fps: Int = FPS): Long = index * 1000L / fps

    /** A video never drops below 5 frames a second; past that quality drops and then the clip gets shorter. */
    const val VIDEO_MIN_FPS = 5
    const val SLOWEST_STEP = GRID_FPS / VIDEO_MIN_FPS

    /** Passes the size search may take. */
    const val VIDEO_PASSES = 8

    /** Frames a second left after keeping every [step]-th grid frame. */
    fun fpsFor(step: Int, fps: Int = GRID_FPS): Int = max(1, fps / max(1, step))

    /**
     * Clear space around a sticker made from a video. WhatsApp asks for 16 px around every sticker; photo stickers
     * already keep it (StickerPlacement), and a video frame drawn edge to edge did not (8 Dec, phone check: the
     * picture touched the top and bottom of the 512² canvas).
     */
    const val VIDEO_MARGIN = 16

    /** Where a frame is drawn on the 512² canvas, in canvas pixels. */
    data class Placement(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /**
     * A [width]×[height] frame fitted inside the canvas less [margin] on every side, aspect kept and centred.
     * Imported animated stickers use no margin (they bring their own); the video creator uses [VIDEO_MARGIN].
     */
    fun placement(width: Int, height: Int, margin: Int = 0): Placement {
        val canvas = StickerRules.PIXELS.toFloat()
        val room = canvas - 2 * margin.coerceIn(0, StickerRules.PIXELS / 4)
        val scale = minOf(room / max(1, width), room / max(1, height))
        val w = max(1, width) * scale
        val h = max(1, height) * scale
        val left = (canvas - w) / 2
        val top = (canvas - h) / 2
        return Placement(left, top, left + w, top + h)
    }

    /**
     * What the user is told when the ladder had to give something up to fit 500 KB: fewer frames a second, a
     * shorter clip, or both. Null when the sticker is what they asked for (lower picture quality alone is not
     * worth a sentence). [madeMs] is the length of the finished sticker.
     */
    fun fitNote(madeMs: Long, fps: Int, shortened: Boolean): String? {
        val slower = fps < FPS
        val length = TrimMath.seconds(madeMs)
        return when {
            shortened && slower -> "Shortened to $length s, at $fps frames a second, to fit WhatsApp's 500 KB limit."
            shortened -> "Shortened to $length s to fit WhatsApp's 500 KB limit."
            slower -> "Made at $fps frames a second instead of $FPS to fit WhatsApp's 500 KB limit."
            else -> null
        }
    }
}
