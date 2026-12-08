package app.stickerdock.android.media

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Pure maths for the filmstrip trimmer in the video creator: the selected window and how each drag changes it
 * (clamping, the 0.5–5 s length limits, snapping to the 0.1 s frame grid), the time readout, which frames the
 * filmstrip shows, and which part of the trimmer a touch grabs. No Android types, so every rule is unit-tested
 * in [TrimMathTest]; the composable only draws and forwards touches.
 */
object TrimMath {
    /** The shortest window offered. A clip shorter than this is used whole (see [minLength]). */
    const val MIN_WINDOW_MS = 500L

    /** The longest window offered; the encoder then lowers frame rate or length if 5 s won't fit 500 KB. */
    const val MAX_WINDOW_MS = VideoStickerMath.MAX_CLIP_MS

    /** Handles snap to the encoder's 10 fps frame grid, so the readout matches what is sampled. */
    const val SNAP_MS = 1000L / VideoStickerMath.FPS

    const val MIN_STRIP_FRAMES = 8
    const val MAX_STRIP_FRAMES = 10

    /** The selected part of the clip, in milliseconds from its start. */
    data class Window(val startMs: Long, val endMs: Long) {
        val lengthMs: Long get() = endMs - startMs
    }

    /** What a touch on the trimmer takes hold of. */
    enum class Grab { START, END, WINDOW, NONE }

    /** Shortest allowed window: 0.5 s, or the whole clip when the clip itself is shorter. */
    fun minLength(durationMs: Long): Long = min(MIN_WINDOW_MS, max(0L, durationMs))

    /** Longest allowed window: 5 s, or the whole clip when it is shorter. */
    fun maxLength(durationMs: Long): Long = min(MAX_WINDOW_MS, max(0L, durationMs))

    /** False for a clip of 0.5 s or less: there is nothing to trim, the whole clip is the sticker. */
    fun adjustable(durationMs: Long): Boolean = durationMs > MIN_WINDOW_MS

    /** The window a freshly opened clip starts with: its first 2 s, or all of a shorter clip. */
    fun initial(durationMs: Long): Window =
        clamp(Window(0L, VideoStickerMath.defaultLength(durationMs)), durationMs)

    /** Forces any window (a restored one, say) inside the clip and the length limits, keeping its start if it can. */
    fun clamp(window: Window, durationMs: Long): Window {
        val length = window.lengthMs.coerceIn(minLength(durationMs), maxLength(durationMs))
        val start = window.startMs.coerceIn(0L, max(0L, durationMs - length))
        return Window(start, start + length)
    }

    /**
     * Rounds a time to the 0.1 s grid. The very end of the clip is rarely on the grid, so a time nearer to the end
     * than to the last grid line snaps to the end itself — otherwise the final fraction could never be selected.
     */
    fun snap(ms: Long, durationMs: Long): Long {
        val duration = max(0L, durationMs)
        val clamped = ms.coerceIn(0L, duration)
        if (duration - clamped < SNAP_MS / 2) return duration
        return min(duration, (clamped + SNAP_MS / 2) / SNAP_MS * SNAP_MS)
    }

    /**
     * The start handle dragged to [toMs]. The handle goes wherever the finger does (inside the clip); the end
     * follows only when it must — pushed along to keep the minimum length, pulled along to keep the maximum. That
     * way either handle alone can reach any part of a long clip.
     */
    fun dragStart(window: Window, toMs: Long, durationMs: Long): Window {
        val minLen = minLength(durationMs); val maxLen = maxLength(durationMs)
        val start = snap(toMs, durationMs).coerceIn(0L, max(0L, durationMs - minLen))
        val end = window.endMs.coerceIn(start + minLen, start + maxLen)
        return Window(start, min(end, durationMs))
    }

    /** The end handle dragged to [toMs]; mirrors [dragStart]. */
    fun dragEnd(window: Window, toMs: Long, durationMs: Long): Window {
        val minLen = minLength(durationMs); val maxLen = maxLength(durationMs)
        val end = snap(toMs, durationMs).coerceIn(min(minLen, durationMs), max(0L, durationMs))
        val start = window.startMs.coerceIn(end - maxLen, end - minLen)
        return Window(max(0L, start), end)
    }

    /** The whole window dragged so that it starts at [startMs]; its length never changes. */
    fun moveTo(window: Window, startMs: Long, durationMs: Long): Window {
        val length = window.lengthMs
        val start = snap(startMs, durationMs).coerceIn(0L, max(0L, durationMs - length))
        return Window(start, start + length)
    }

    /** One tap of a fine-adjust button: moves an edge by [deltaMs] (±0.1 s) under the same rules as a drag. */
    fun nudge(window: Window, edge: Grab, deltaMs: Long, durationMs: Long): Window = when (edge) {
        Grab.START -> dragStart(window, window.startMs + deltaMs, durationMs)
        Grab.END -> dragEnd(window, window.endMs + deltaMs, durationMs)
        Grab.WINDOW -> moveTo(window, window.startMs + deltaMs, durationMs)
        Grab.NONE -> window
    }

    /** Seconds with one decimal ("2.0"), built from integers so no locale turns the point into a comma. */
    fun seconds(ms: Long): String {
        val tenths = (max(0L, ms) + 50) / 100
        return "${tenths / 10}.${tenths % 10}"
    }

    /** The line under the filmstrip: where the window sits and how long it is, e.g. "0.8 to 2.8 s · 2.0 s". */
    fun readout(window: Window): String =
        "${seconds(window.startMs)} to ${seconds(window.endMs)} s · ${seconds(window.lengthMs)} s"

    /** How many frames the filmstrip shows: as many roughly square cells as fit, kept between 8 and 10. */
    fun stripFrames(stripPx: Float, cellPx: Float): Int =
        if (cellPx <= 0f) MIN_STRIP_FRAMES else (stripPx / cellPx).roundToInt().coerceIn(MIN_STRIP_FRAMES, MAX_STRIP_FRAMES)

    /** The moment each filmstrip cell shows: the middle of its share of the clip. */
    fun stripTimes(durationMs: Long, count: Int): List<Long> {
        if (count <= 0 || durationMs <= 0) return emptyList()
        return List(count) { i -> ((2L * i + 1) * durationMs / (2L * count)).coerceIn(0L, durationMs - 1) }
    }

    /** The clip time under a horizontal position on a filmstrip [stripPx] wide. */
    fun msAt(xPx: Float, stripPx: Float, durationMs: Long): Long =
        if (stripPx <= 0f || durationMs <= 0) 0L else (xPx / stripPx * durationMs).roundToLong().coerceIn(0L, durationMs)

    /** Where a clip time sits on a filmstrip [stripPx] wide. */
    fun pxAt(ms: Long, stripPx: Float, durationMs: Long): Float =
        if (durationMs <= 0) 0f else (ms.coerceIn(0L, durationMs).toDouble() / durationMs * stripPx).toFloat()

    /**
     * What a touch at [xPx] grabs. Each handle is drawn outside its edge of the window and answers touches from
     * [outerPx] outside the edge to [innerPx] inside it (48 dp in all). When the window is so narrow that both
     * handles claim the touch, the nearer side wins; between the handles the touch moves the whole window.
     */
    fun grabAt(xPx: Float, startPx: Float, endPx: Float, outerPx: Float, innerPx: Float): Grab {
        val onStart = xPx >= startPx - outerPx && xPx <= startPx + innerPx
        val onEnd = xPx >= endPx - innerPx && xPx <= endPx + outerPx
        return when {
            onStart && onEnd -> if (xPx < (startPx + endPx) / 2f) Grab.START else Grab.END
            onStart -> Grab.START
            onEnd -> Grab.END
            xPx > startPx && xPx < endPx -> Grab.WINDOW
            else -> Grab.NONE
        }
    }
}
