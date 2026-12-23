package app.stickerdock.create

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.LayoutDirection
import app.stickerdock.core.FrameRect
import java.io.File
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/**
 * The creator's tools on this PC, with the same Skia encoder calls as iosMain's `IosTools.encode` and
 * `SkiaWebpEncoder` (JVM tests can't see iosMain; keep the two the same). The "cut-out" removes a green background.
 */
internal class SkiaTools(private val encoder: Boolean = true) : CreatorTools {
    override val measurer by lazy { TextMeasurer(createFontFamilyResolver(), StickerPainter.DENSITY, LayoutDirection.Ltr) }

    override fun cutOut(photo: ImageBitmap): ImageBitmap? {
        val pixels = IntArray(photo.width * photo.height).also { photo.readPixels(it) }
        val out = StickerMaking.copy(photo)
        val clear = BrushMath.Dot(0f, 0f)
        if (pixels[0] != GREEN) return null
        for (y in 0 until photo.height step 4) for (x in 0 until photo.width step 4) {
            if (pixels[y * photo.width + x] == GREEN) stamp(out, photo, erase = true, clear.copy(x = x + 2f, y = y + 2f), radius = 3f)
        }
        return out
    }

    override fun encode(image: ImageBitmap, rect: FrameRect, quality: Int): ByteArray? {
        if (!encoder) return null
        val info = ImageInfo(ColorInfo(ColorType.RGBA_8888, ColorAlphaType.UNPREMUL, null), rect.width, rect.height)
        val rgba = image.asSkiaBitmap().readPixels(info, rect.width * 4, rect.x, rect.y) ?: return null
        return Image.makeRaster(info, rgba, rect.width * 4).encodeToData(EncodedImageFormat.WEBP, quality)?.bytes
    }

    override fun seal(image: ImageBitmap): ImageBitmap = image.also { it.asSkiaBitmap().setImmutable() }

    companion object {
        const val GREEN = 0xFF00B140.toInt()

        /** A cartoon face on a green background: something to cut out. */
        fun photo(width: Int = 600, height: Int = 800, mood: Float = 0f): ImageBitmap = ImageBitmap(width, height).also { image ->
            StickerPainter.onto(image) {
                drawRect(Color(GREEN))
                val c = Offset(width / 2f, height / 2f)
                val r = width * 0.36f
                drawCircle(Color(0xFF7A3E12), r * 1.12f, c + Offset(0f, -r * 0.15f))
                drawCircle(Color(0xFFF2B27A), r, c)
                for (side in listOf(-1, 1)) drawCircle(Color.Black, r * 0.11f, c + Offset(side * r * 0.38f, -r * 0.2f + mood * 12))
                drawArc(Color(0xFFB3202C), 10f, 160f, true, c + Offset(-r * 0.45f, -r * 0.05f), Size(r * 0.9f, r * (0.5f + mood * 0.4f)))
                drawRect(Color(0xFF2456A6), Offset(c.x - r * 0.7f, c.y + r * 1.02f), Size(r * 1.4f, height - c.y - r * 1.02f - 20))
            }
        }

        /** Looked at by hand after a change; Gradle's build folder, never committed. */
        fun shot(name: String, image: ImageBitmap) {
            val out = File("build/ui-snapshots").apply { mkdirs() }
            File(out, "creator-$name.png").writeBytes(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }
}
