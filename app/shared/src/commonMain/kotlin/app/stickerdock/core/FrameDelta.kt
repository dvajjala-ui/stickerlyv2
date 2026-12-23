package app.stickerdock.core

import kotlin.math.abs

/** A rectangle on the sticker canvas, in pixels. */
data class FrameRect(val x: Int, val y: Int, val width: Int, val height: Int) {
    val right get() = x + width
    val bottom get() = y + height
    val area get() = width * height

    fun union(other: FrameRect): FrameRect {
        val left = minOf(x, other.x)
        val top = minOf(y, other.y)
        return FrameRect(left, top, maxOf(right, other.right) - left, maxOf(bottom, other.bottom) - top)
    }
}

/** One picture of an animation: [webp] is a still WebP the size of [rect], and it replaces that area of the canvas. */
class FramePart(val rect: FrameRect, val durationMs: Int, val webp: ByteArray)

/**
 * Finds the part of the picture that differs between two frames, so an animated WebP only stores that part.
 * Pixels are ARGB and not premultiplied (Android `Bitmap.getPixels` order), row by row.
 */
object FrameDelta {
    /** From this share of the canvas on, the whole picture is stored: a part would save next to nothing. */
    private const val WHOLE_PERCENT = 80

    /** Faint differences in transparency show up as ghosts, so they get less slack than colours. */
    private const val MAX_ALPHA_TOLERANCE = 2

    fun whole(width: Int = StickerRules.PIXELS, height: Int = StickerRules.PIXELS) = FrameRect(0, 0, width, height)

    /** The smallest rectangle around every pixel that differs by more than [tolerance] (0 to 255); null when none does. */
    fun changed(before: IntArray, after: IntArray, width: Int, height: Int, tolerance: Int = 0): FrameRect? {
        require(before.size == width * height && after.size == width * height) { "Both frames must be $width × $height" }
        fun differsAt(i: Int) = before[i] != after[i] && differs(before[i], after[i], tolerance)
        var top = 0
        while (top < height && (0 until width).none { differsAt(top * width + it) }) top++
        if (top == height) return null
        var bottom = height - 1
        while ((0 until width).none { differsAt(bottom * width + it) }) bottom--
        var left = width
        var right = -1
        for (y in top..bottom) {
            val row = y * width
            var x = 0
            while (x < left && !differsAt(row + x)) x++
            left = minOf(left, x)
            x = width - 1
            while (x > right && !differsAt(row + x)) x--
            right = maxOf(right, x)
        }
        return FrameRect(left, top, right - left + 1, bottom - top + 1)
    }

    /** Grows [rect] to even edges. WebP stores offsets halved, and colour is stored for pixel pairs. */
    fun even(rect: FrameRect, width: Int = StickerRules.PIXELS, height: Int = StickerRules.PIXELS): FrameRect {
        val left = rect.x and 1.inv()
        val top = rect.y and 1.inv()
        return FrameRect(left, top, minOf(width, (rect.right + 1) and 1.inv()) - left,
            minOf(height, (rect.bottom + 1) and 1.inv()) - top)
    }

    /** What to store for a change: [rect] with even edges, or the whole canvas when most of it changed. */
    fun toStore(rect: FrameRect, width: Int = StickerRules.PIXELS, height: Int = StickerRules.PIXELS): FrameRect {
        val part = even(rect, width, height)
        return if (part.area.toLong() * 100 >= width.toLong() * height * WHOLE_PERCENT) whole(width, height) else part
    }

    private fun differs(a: Int, b: Int, tolerance: Int): Boolean {
        val alphaA = a ushr 24
        val alphaB = b ushr 24
        if (alphaA == 0 && alphaB == 0) return false // the colour under a clear pixel is never seen
        if (abs(alphaA - alphaB) > minOf(tolerance, MAX_ALPHA_TOLERANCE)) return true
        val slack = tolerance * 255
        for (shift in 0..16 step 8) {
            if (abs(((a ushr shift) and 255) * alphaA - ((b ushr shift) and 255) * alphaB) > slack) return true
        }
        return false
    }
}

/**
 * Walks through an animation and says which part of each frame has to be stored. It remembers what the viewer sees
 * (each pixel as it was last stored), not the frame before, so a slow fade below the tolerance is still picked up
 * once it adds up. Holds one picture, whatever the length of the animation.
 */
class FramePicker(private val width: Int = StickerRules.PIXELS, private val height: Int = StickerRules.PIXELS,
                  private val tolerance: Int = 0) {
    private val shown = IntArray(width * height)
    private var started = false

    fun restart() { started = false }

    /** The rectangle of [frame] to store (the whole canvas for the first), or null when the picture shown still stands. */
    fun next(frame: IntArray): FrameRect? {
        val rect = if (!started) FrameDelta.whole(width, height)
            else FrameDelta.changed(shown, frame, width, height, tolerance)?.let { FrameDelta.toStore(it, width, height) }
        started = true
        if (rect != null) for (y in rect.y until rect.bottom) {
            frame.copyInto(shown, y * width + rect.x, y * width + rect.x, y * width + rect.right)
        }
        return rect
    }
}
