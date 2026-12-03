package app.stickerdock.android.create

import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure geometry for the cutout touch-up brush: how the subject bitmap is fitted into the square editor, how a
 * view touch maps back to a bitmap pixel, how big the brush is, how a drag is turned into evenly spaced stamps
 * (so a fast swipe leaves no gaps), and how the undo history is bounded. No Android types, so it is all
 * unit-tested in [BrushMathTest]; the activity only does the actual bitmap painting.
 */
object BrushMath {
    /** Brush radius as a fraction of the longer bitmap side, from the slider's 0..1. */
    const val MIN_RADIUS_FRACTION = 0.03f
    const val MAX_RADIUS_FRACTION = 0.18f

    /** Stamp spacing along a drag, as a fraction of the radius. Smaller = smoother but more stamps. */
    const val STAMP_SPACING_FRACTION = 0.35f

    /** How many strokes of undo history to keep (each stroke is one press-drag-release). */
    const val UNDO_LIMIT = 40

    /** A point in some coordinate space (view pixels or bitmap pixels). */
    data class Dot(val x: Float, val y: Float)

    /** Where a [srcW]×[srcH] bitmap sits when fitted (letterboxed) into a [boxW]×[boxH] view. */
    data class Fit(val left: Float, val top: Float, val scale: Float)

    fun fit(srcW: Int, srcH: Int, boxW: Float, boxH: Float): Fit {
        if (srcW <= 0 || srcH <= 0 || boxW <= 0 || boxH <= 0) return Fit(0f, 0f, 1f)
        val scale = min(boxW / srcW, boxH / srcH)
        return Fit((boxW - srcW * scale) / 2, (boxH - srcH * scale) / 2, scale)
    }

    /**
     * A view-space touch mapped to bitmap pixels, or null when it falls in the letterbox margin outside the
     * image (so the brush never paints where there is nothing to paint).
     */
    fun toBitmap(x: Float, y: Float, fit: Fit, srcW: Int, srcH: Int): Dot? {
        if (fit.scale <= 0f) return null
        val bx = (x - fit.left) / fit.scale
        val by = (y - fit.top) / fit.scale
        return if (bx in 0f..srcW.toFloat() && by in 0f..srcH.toFloat()) Dot(bx, by) else null
    }

    /** Brush radius in bitmap pixels for a slider [fraction] (0..1) on a bitmap whose longer side is [maxSide]. */
    fun radiusPx(fraction: Float, maxSide: Int): Float {
        val f = fraction.coerceIn(0f, 1f)
        return (MIN_RADIUS_FRACTION + (MAX_RADIUS_FRACTION - MIN_RADIUS_FRACTION) * f) * max(1, maxSide)
    }

    /**
     * Evenly spaced stamp centres from [from] to [to] (the endpoint always included), so a drag paints a
     * continuous line of circles rather than dots wherever the finger happened to be sampled.
     */
    fun stamps(from: Dot, to: Dot, radiusPx: Float): List<Dot> {
        val spacing = max(1f, radiusPx * STAMP_SPACING_FRACTION)
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dist = hypot(dx, dy)
        if (dist < spacing) return listOf(to)
        val steps = floor(dist / spacing).toInt()
        val mids = (1..steps).map { i ->
            val t = (i * spacing) / dist
            Dot(from.x + dx * t, from.y + dy * t)
        }
        return if (mids.lastOrNull() == to) mids else mids + to
    }

    /** The new undo history after adding a stroke, and any stroke pushed off the end that must be kept. */
    data class Advance<T>(val history: List<T>, val flushed: T?)

    /**
     * Adds a finished stroke. The undo history is bounded at [limit], but the stroke that falls off the end is
     * returned as [Advance.flushed] so the caller can bake it permanently into the mask — the cap bounds how far
     * you can undo, never how much paint survives.
     */
    fun <T> advance(history: List<T>, stroke: T, limit: Int = UNDO_LIMIT): Advance<T> {
        val next = history + stroke
        return if (next.size > limit) Advance(next.drop(1), next.first()) else Advance(next, null)
    }

    /** Removes the most recent stroke (undo); unchanged when there is nothing to undo. */
    fun <T> undo(history: List<T>): List<T> = if (history.isEmpty()) history else history.dropLast(1)
}
