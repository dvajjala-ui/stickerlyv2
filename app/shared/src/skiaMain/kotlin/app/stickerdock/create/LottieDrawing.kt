package app.stickerdock.create

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import app.stickerdock.core.LottieJson
import app.stickerdock.core.StickerRules
import kotlin.math.ceil
import kotlin.math.max
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Rect
import org.jetbrains.skia.skottie.Animation

/** A Lottie drawing (Telegram's `.tgs`, WhatsApp's `.was`) as frames of 512 × 512, drawn by Skia's own Lottie player. */
internal class LottieDrawing private constructor(private val animation: Animation) {
    private val lengthMs = (animation.duration * 1000).toInt().coerceIn(200, StickerRules.MAX_ANIMATION_MS)
    private val count = max(2, ceil(lengthMs / 1000.0 * GRID_FPS).toInt())
    private val picture = ImageBitmap(StickerRules.PIXELS, StickerRules.PIXELS)
    private val canvas = Canvas(picture.asSkiaBitmap())

    /** A fine grid lets the size search pick 15, 12, 10… even frames a second. */
    val durations: List<Int> = List(count) { (it + 1) * lengthMs / count - it * lengthMs / count }

    /** The same picture each time, drawn over: use it before asking for the next. */
    fun frame(index: Int): ImageBitmap {
        canvas.clear(0)
        animation.seek(index / count.toFloat())
        animation.render(canvas, Rect.makeWH(picture.width.toFloat(), picture.height.toFloat()))
        return picture
    }

    fun close() {
        canvas.close()
        animation.close()
    }

    companion object {
        private const val GRID_FPS = 60
        private const val TOLERANCE = 2

        /** [json] as a sticker WhatsApp accepts; a still one when nothing moves. Null when it can't be drawn or made small enough. */
        fun sticker(tools: CreatorTools, json: String): ByteArray? {
            if (!LottieJson.drawable(json)) return null
            val drawing = LottieDrawing(Animation.makeFromString(json))
            return try {
                val limits = StickerFit.importLimits(drawing.durations, TOLERANCE)
                when (val made = StickerMaking.animation(tools, drawing.durations, limits, drawing::frame)) {
                    is StickerFit.Moving.Made -> made.bytes
                    StickerFit.Moving.NoMotion -> StickerMaking.still(tools, drawing.frame(0))
                    else -> null
                }
            } finally {
                drawing.close()
            }
        }
    }
}
