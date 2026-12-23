package app.stickerdock.create

import app.stickerdock.core.StickerRules
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure maths for the video → moving sticker creator: how long a section may be, which moments of it become frames,
 * where a frame sits on the canvas, and the sentence that says what fitting 500 KB cost. The search for a size that
 * fits is [app.stickerdock.core.AnimationEncoder]'s; the trimmer's window is [TrimMath]'s.
 */
object ClipMath {
    /** Sampling rate of the section. 10 fps keeps size down while staying clearly animated. */
    const val FPS = 10

    /**
     * The longest section offered on iPhone. WhatsApp allows up to 10 s and Android's creator offers 5 s; 3 s keeps
     * every sampled frame in memory (30 of at most 1 MB) and usually fits 500 KB without thinning frames.
     */
    const val MAX_CLIP_MS = 3_000L

    /** A sticker needs a visible loop: at least two sampled frames (0.1 s apart at 10 fps). */
    const val MIN_CLIP_MS = 200L

    /** A video never drops below 5 frames a second; past that the clip gets shorter instead. */
    const val MIN_FPS = 5

    /** The default section: 2 s, or the whole clip when it is shorter (never under the two-frame floor). */
    fun defaultLength(durationMs: Long): Long =
        if (durationMs <= 0) 2_000L else min(2_000L, max(MIN_CLIP_MS, durationMs))

    /** Number of frames a [lengthMs] section samples; always at least two so there is a loop. */
    fun frameCount(lengthMs: Long): Int = max(2, (lengthMs * FPS / 1000.0).roundToInt())

    /** Time (ms) of sampled frame [index] in a clip of [durationMs] for a section starting at [startMs]. */
    fun frameTimeMs(startMs: Long, index: Int, durationMs: Long): Long =
        (startMs + index * 1000L / FPS).coerceIn(0L, max(0L, durationMs - 1))

    /** How long each sampled frame shows (ms). */
    const val FRAME_MS = 1000 / FPS

    /** Clear space WhatsApp asks for around every sticker, video stickers included. */
    const val VIDEO_MARGIN = 16

    /**
     * A [width]×[height] picture fitted inside the canvas less [margin] on every side, shape kept and centred.
     * Imported pictures use no margin (they bring their own); the video creator uses [VIDEO_MARGIN].
     */
    fun placement(width: Int, height: Int, margin: Int = 0): StickerPlacement.Box {
        val canvas = StickerRules.PIXELS.toFloat()
        val room = canvas - 2 * margin.coerceIn(0, StickerRules.PIXELS / 4)
        val scale = min(room / max(1, width), room / max(1, height))
        val w = max(1, width) * scale
        val h = max(1, height) * scale
        val left = (canvas - w) / 2
        val top = (canvas - h) / 2
        return StickerPlacement.Box(left, top, left + w, top + h)
    }

    /**
     * What the user is told when fitting 500 KB cost something they can see: fewer frames a second, a shorter clip,
     * or both. Null when the sticker is what they asked for. [madeMs] is the length of the finished sticker.
     */
    fun fitNote(madeMs: Long, fps: Int, shortened: Boolean): String? {
        val length = TrimMath.seconds(madeMs)
        return when {
            shortened && fps < FPS -> "Shortened to $length s, at $fps frames a second, to fit WhatsApp's 500 KB limit."
            shortened -> "Shortened to $length s to fit WhatsApp's 500 KB limit."
            fps < FPS -> "Made at $fps frames a second instead of $FPS to fit WhatsApp's 500 KB limit."
            else -> null
        }
    }

    /** Which picture of an animation shows at [ms], given how long each one lasts. */
    fun frameAt(ms: Long, durations: List<Int>): Int {
        var end = 0L
        durations.forEachIndexed { i, d -> end += d; if (ms < end) return i }
        return max(0, durations.lastIndex)
    }

    /** A GIF's own frame time; 10 ms and less means "not set" and plays at 100 ms, as browsers and WhatsApp do. */
    fun gifFrameMs(seconds: Double): Int {
        val ms = (seconds * 1000).roundToInt()
        return if (ms <= 10) 100 else ms
    }
}
