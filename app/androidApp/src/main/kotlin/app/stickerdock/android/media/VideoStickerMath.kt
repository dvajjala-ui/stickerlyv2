package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure maths for the video → moving sticker encoder: how long a span may be, how many frames it samples, and the
 * size-reduction ladder that lowers quality / frame rate / length until the sticker fits WhatsApp's 500 KB
 * budget, plus the sentence that tells the user what the ladder did. The trimmer's own maths (the window and its
 * handles) is in [TrimMath]. No Android types here, so every decision is unit-tested in [VideoStickerMathTest].
 */
object VideoStickerMath {
    /** Sampling rate of the span. 10 fps keeps size down while staying clearly animated. */
    const val FPS = 10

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

    /** Per-sampled-frame duration (ms), never below WhatsApp's 8 ms floor. */
    fun frameDurationMs(fps: Int = FPS): Int = max(StickerRules.MIN_FRAME_MS, 1000 / fps)

    /**
     * Where the size loop stands. [quality] is the WebP quality, [step] keeps every step-th sampled frame
     * (so step 2 halves the frame rate), and [frameCap] trims the span to its first [frameCap] kept frames.
     */
    data class Encode(val quality: Int, val step: Int, val frameCap: Int)

    const val START_QUALITY = 72
    const val MIN_QUALITY = 28
    const val MAX_FRAMES = 32

    /** A 5 s video span starts with all of its 50 sampled frames; only the size ladder may thin them. */
    const val VIDEO_MAX_FRAMES = (MAX_CLIP_MS * FPS / 1000).toInt()

    /** A video never drops below 5 frames a second; past that the ladder shortens the clip instead. */
    const val VIDEO_MIN_FPS = 5
    const val VIDEO_MAX_STEP = FPS / VIDEO_MIN_FPS

    /** Passes the video ladder may take: quality, frame rate, quality floor, then a few trims. */
    const val VIDEO_PASSES = 8

    /** The first attempt: start quality, frames thinned only if there are more than [maxFrames], every frame kept. */
    fun firstEncode(sampledFrames: Int, maxFrames: Int = MAX_FRAMES): Encode =
        Encode(START_QUALITY, max(1, ceil(sampledFrames / maxFrames.toDouble()).toInt()), sampledFrames)

    /**
     * Given the size of the last attempt, the next [Encode] to try, or null to give up. The ladder, cheapest
     * loss of quality first: drop WebP quality while it stays reasonable, then halve the frame rate, then take
     * quality to the floor, then shorten the clip (drop trailing frames). [keptFrames] is how many frames the
     * last attempt actually wrote. [maxStep] is the frame-rate floor: once [Encode.step] reaches it the ladder
     * stops thinning frames and moves on (video uses [VIDEO_MAX_STEP]; imported animations have no floor).
     */
    fun nextEncode(current: Encode, lastSize: Int, maxBytes: Int, keptFrames: Int, maxStep: Int = Int.MAX_VALUE): Encode? {
        if (lastSize <= maxBytes) return null
        val ratio = maxBytes.toDouble() / lastSize
        return when {
            // Quality still has useful room: scale it toward the target, but don't overshoot below 40 here.
            ratio >= 0.7 && current.quality > 40 ->
                current.copy(quality = max(40, (current.quality * ratio).toInt() - 5))
            // Enough frames to drop one in two and still keep a loop: halve the rate, reset quality mid-range.
            // [keptFrames] is already the decimated count, so halving it (not dividing by step again) is the test.
            keptFrames / 2 >= 2 && current.step < maxStep ->
                current.copy(step = min(maxStep, max(current.step + 1, ceil(current.step / ratio).toInt())), quality = 55)
            // Quality to the floor.
            current.quality > MIN_QUALITY -> current.copy(quality = MIN_QUALITY)
            // Last resort: shorten the clip by trimming trailing frames, keeping at least two.
            keptFrames > 2 -> current.copy(frameCap = max(2, (keptFrames * ratio).toInt()))
            else -> null
        }
    }

    /** Frames a second left after keeping every [step]-th sampled frame. */
    fun fpsFor(step: Int, fps: Int = FPS): Int = max(1, fps / max(1, step))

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

    /** How many frames a pass keeps when nothing is trimmed: every [step]-th of [sampledFrames]. */
    fun fullFrames(sampledFrames: Int, step: Int): Int = ceil(sampledFrames / max(1, step).toDouble()).toInt()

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
