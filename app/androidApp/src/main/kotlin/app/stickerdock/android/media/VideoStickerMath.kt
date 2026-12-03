package app.stickerdock.android.media

import app.stickerdock.core.StickerRules
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure maths for the video → animated sticker creator: which clip lengths to offer, how to keep the chosen
 * span inside the video, how many frames a span samples, how to merge frame times when frames are dropped,
 * and the size-reduction ladder that lowers quality / frame rate / length until the sticker fits WhatsApp's
 * 500 KB budget. No Android types here, so every decision is unit-tested in [VideoStickerMathTest].
 */
object VideoStickerMath {
    /** Sampling rate of the span. 10 fps keeps size down while staying clearly animated. */
    const val FPS = 10

    /** WhatsApp allows up to 10 s, but a sticker reads best as a short loop; the creator offers at most 3 s. */
    const val MAX_CLIP_MS = 3_000L

    /** A sticker needs a visible loop: at least two sampled frames (0.1 s apart at 10 fps). */
    const val MIN_CLIP_MS = 200L

    private val LENGTH_CHOICES = listOf(1_000L, 2_000L, 3_000L)

    /** The default span: 2 s, or the whole clip when it is shorter. */
    fun defaultLength(durationMs: Long): Long =
        if (durationMs <= 0) 2_000L else min(2_000L, max(MIN_CLIP_MS, durationMs))

    /**
     * Whole-second lengths that fit inside the video, plus the whole clip when it is 3 s or shorter — the chips
     * shown under the preview. Always at least one option.
     */
    fun lengthOptions(durationMs: Long): List<Long> {
        if (durationMs <= 0) return listOf(2_000L)
        val whole = LENGTH_CHOICES.filter { it < durationMs }
        val wholeClip = durationMs.takeIf { it in MIN_CLIP_MS..MAX_CLIP_MS }
        return (whole + listOfNotNull(wholeClip)).distinct().ifEmpty {
            // Video shorter than 1 s and under the whole-clip floor: offer the whole thing anyway.
            listOf(min(durationMs, MAX_CLIP_MS))
        }
    }

    /** Clamps a chosen length to something that fits the video and samples at least two frames. */
    fun clampLength(lengthMs: Long, durationMs: Long): Long {
        val ceiling = if (durationMs <= 0) MAX_CLIP_MS else min(MAX_CLIP_MS, durationMs)
        return lengthMs.coerceIn(min(MIN_CLIP_MS, ceiling), ceiling)
    }

    /** Keeps the start so that start + length never runs past the end of the video. */
    fun clampStart(startMs: Long, lengthMs: Long, durationMs: Long): Long =
        startMs.coerceIn(0, max(0, durationMs - lengthMs))

    /** True when the length slider should be usable (there is room to move the start). */
    fun canMoveStart(lengthMs: Long, durationMs: Long): Boolean = durationMs > lengthMs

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

    /** The first attempt: start quality, no frame dropping, every frame kept. */
    fun firstEncode(sampledFrames: Int): Encode =
        Encode(START_QUALITY, max(1, ceil(sampledFrames / MAX_FRAMES.toDouble()).toInt()), sampledFrames)

    /**
     * Given the size of the last attempt, the next [Encode] to try, or null to give up. The ladder, cheapest
     * loss of quality first: drop WebP quality while it stays reasonable, then halve the frame rate, then take
     * quality to the floor, then shorten the clip (drop trailing frames). [keptFrames] is how many frames the
     * last attempt actually wrote.
     */
    fun nextEncode(current: Encode, lastSize: Int, maxBytes: Int, keptFrames: Int): Encode? {
        if (lastSize <= maxBytes) return null
        val ratio = maxBytes.toDouble() / lastSize
        return when {
            // Quality still has useful room: scale it toward the target, but don't overshoot below 40 here.
            ratio >= 0.7 && current.quality > 40 ->
                current.copy(quality = max(40, (current.quality * ratio).toInt() - 5))
            // Enough frames to drop one in two and still keep a loop: halve the rate, reset quality mid-range.
            // [keptFrames] is already the decimated count, so halving it (not dividing by step again) is the test.
            keptFrames / 2 >= 2 ->
                current.copy(step = max(current.step + 1, ceil(current.step / ratio).toInt()), quality = 55)
            // Quality to the floor.
            current.quality > MIN_QUALITY -> current.copy(quality = MIN_QUALITY)
            // Last resort: shorten the clip by trimming trailing frames, keeping at least two.
            keptFrames > 2 -> current.copy(frameCap = max(2, (keptFrames * ratio).toInt()))
            else -> null
        }
    }
}
