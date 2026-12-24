package app.stickerdock.create

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import app.stickerdock.core.AnimationLimits
import app.stickerdock.core.FrameRect
import app.stickerdock.core.StickerFrames
import app.stickerdock.core.StickerRules

/** What the creator screens need from the phone. Everything here is called off the main thread, one call at a time. */
interface CreatorTools {
    /** For drawing words away from the screen; density 1 ([StickerPainter.DENSITY]). */
    val measurer: TextMeasurer

    /** Lifts the main subject out of [photo]: same size, everything else clear. Null when there is no clear subject. */
    fun cutOut(photo: ImageBitmap): ImageBitmap?

    /**
     * A still WebP of the [rect] part of [image], with straight (not premultiplied) alpha so soft white edges get no
     * dark fringe. Null when the phone's encoder isn't there or fails.
     */
    fun encode(image: ImageBitmap, rect: FrameRect, quality: Int): ByteArray?

    /** Marks [image] as finished, so drawing it doesn't copy its pixels each time. It must not be painted on again. */
    fun seal(image: ImageBitmap): ImageBitmap = image
}

/** A picked picture, ready for the photo creator, or the plain reason it can't be used. */
sealed interface PhotoLoad {
    class Ready(val photo: Subject) : PhotoLoad
    class Failed(val message: String) : PhotoLoad
}

/** A video or an animated picture. Called off the main thread, one call at a time, except [close]. */
interface MovingClip {
    val durationMs: Long

    /** The picture at [ms], fitted inside [side] pixels; null when that moment can't be decoded. [exact] costs more. */
    fun frame(ms: Long, side: Int, exact: Boolean): ImageBitmap?

    fun close() {}
}

sealed interface ClipLoad {
    class Ready(val clip: MovingClip) : ClipLoad
    class Failed(val message: String) : ClipLoad
}

/** Finished stills and moving stickers from what the creator screens hold. All of it is slow: never on the main thread. */
object StickerMaking {
    private const val SIZE = StickerRules.PIXELS
    private val WHOLE = FrameRect(0, 0, SIZE, SIZE)

    /** The creator's sticker as WhatsApp-ready WebP, or null when it can't be brought under 100 KB. */
    fun still(tools: CreatorTools, subject: Subject?, recipe: CreateRecipe): ByteArray? {
        val picture = StickerPainter.render(subject, recipe, StickerPainter.Words(tools.measurer, recipe))
        return StickerFit.still { quality -> tools.encode(picture, WHOLE, quality) }
    }

    /** Any picture, fitted and centred on the clear canvas. */
    fun still(tools: CreatorTools, picture: ImageBitmap): ByteArray? {
        val canvas = ImageBitmap(SIZE, SIZE)
        StickerPainter.frame(canvas, picture, margin = 0, caption = null)
        return StickerFit.still { quality -> tools.encode(canvas, WHOLE, quality) }
    }

    /**
     * A section of [clip] as a moving sticker with [recipe]'s caption on every frame. [step] is called before each
     * frame is read (done, of); throw from it to stop.
     */
    fun moving(tools: CreatorTools, clip: MovingClip, startMs: Long, lengthMs: Long, recipe: CreateRecipe,
               step: (done: Int, of: Int) -> Unit = { _, _ -> }): StickerFit.Moving {
        val caption = if (recipe.caption.isBlank()) null
            else CaptionLayer(tools.measurer, recipe.caption, recipe.captionAtTop, recipe.captionScale, recipe.captionStyle)
        val count = ClipMath.frameCount(lengthMs)
        val pictures = arrayOfNulls<ImageBitmap>(count)
        var last: ImageBitmap? = null
        return StickerFit.moving(DrawnFrames(tools, count, { ClipMath.FRAME_MS }, ClipMath.VIDEO_MARGIN, caption) { i ->
            val kept = pictures[i]
            step(if (kept != null) count else i, count)
            // A damaged moment repeats the picture before it rather than failing the whole clip.
            val picture = kept ?: clip.frame(ClipMath.frameTimeMs(startMs, i, clip.durationMs), SIZE, exact = true) ?: last
                ?: throw UnreadableFrameException()
            pictures[i] = picture
            last = picture
            picture
        }, StickerFit.videoLimits())
    }

    /** A whole animated picture (GIF, animated WebP) as a moving sticker, with its own timing and no margin. */
    fun animation(tools: CreatorTools, durations: List<Int>, limits: AnimationLimits = StickerFit.importLimits(durations),
                  picture: (Int) -> ImageBitmap?): StickerFit.Moving =
        StickerFit.moving(DrawnFrames(tools, durations.size, { durations[it] }, margin = 0, caption = null) { i ->
            picture(i) ?: throw UnreadableFrameException()
        }, limits)

    /** Cuts the clear border off a cut-out, so the subject fills the sticker. */
    fun trim(image: ImageBitmap): ImageBitmap {
        val w = image.width; val h = image.height
        val pixels = IntArray(w * h)
        image.readPixels(pixels)
        val box = solidBox(pixels, w, h) ?: return image
        if (box.width == w && box.height == h) return image
        return copy(image, box)
    }

    /** The rectangle around everything that isn't (nearly) clear; null for an empty picture. */
    fun solidBox(pixels: IntArray, width: Int, height: Int): FrameRect? {
        var left = width; var top = height; var right = -1; var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if ((pixels[y * width + x] ushr 24) > 16) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                bottom = y
            }
        }
        return if (right < 0) null else FrameRect(left, top, right - left + 1, bottom - top + 1)
    }

    /** A new, paintable picture holding the [rect] part of [image], pixel for pixel. */
    fun copy(image: ImageBitmap, rect: FrameRect = FrameRect(0, 0, image.width, image.height)): ImageBitmap {
        val out = ImageBitmap(rect.width, rect.height)
        val size = IntSize(rect.width, rect.height)
        Canvas(out).drawImageRect(image, IntOffset(rect.x, rect.y), size, IntOffset.Zero, size, Paint().apply { blendMode = BlendMode.Src })
        return out
    }

    /** Draws each picture on one reused canvas and hands parts of it to the encoder. */
    private class DrawnFrames(private val tools: CreatorTools, override val count: Int, private val time: (Int) -> Int,
                              private val margin: Int, private val caption: CaptionLayer?,
                              private val picture: (Int) -> ImageBitmap) : StickerFrames {
        private val canvas = ImageBitmap(SIZE, SIZE)
        override fun durationMs(index: Int) = time(index)
        override fun draw(index: Int, pixels: IntArray) {
            StickerPainter.frame(canvas, picture(index), margin, caption)
            canvas.readPixels(pixels)
        }
        override fun encode(rect: FrameRect, quality: Int): ByteArray = tools.encode(canvas, rect, quality) ?: throw NoEncoderException()
    }
}
