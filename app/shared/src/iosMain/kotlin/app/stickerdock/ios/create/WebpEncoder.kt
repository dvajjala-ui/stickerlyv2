package app.stickerdock.ios.create

import app.stickerdock.ios.toByteArray
import app.stickerdock.ios.toNSData
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.Foundation.NSData

/** Turns pixels into a still WebP. Swift can implement it (see [WebpEncoders]). */
interface WebpEncoder {
    /**
     * [rgba] is [width] × [height] pixels of 4 bytes, rows without padding, colours not multiplied by alpha. [quality] is
     * 0 to 100 and lossy. Null when the picture can't be encoded.
     */
    fun encode(rgba: NSData, width: Int, height: Int, quality: Int): NSData?
}

/**
 * The encoder every sticker made on iPhone goes through. iOS itself can read WebP but not write it; Skia, which draws
 * the Compose screens and is part of the app anyway, brings Google's libwebp and is the default. Another encoder can be
 * set once at launch: `WebpEncoders.shared.current = MyEncoder()`. With none, making stickers says so and stops.
 */
object WebpEncoders {
    var current: WebpEncoder? = SkiaWebpEncoder
}

/** Skia's libwebp encoder, the one behind Android's `Bitmap.compress`. */
internal object SkiaWebpEncoder : WebpEncoder {
    /** Straight alpha and no colour profile: Skia hands the pixels to libwebp as they are and adds no profile chunk. */
    fun straightRgba(width: Int, height: Int) =
        ImageInfo(ColorInfo(ColorType.RGBA_8888, ColorAlphaType.UNPREMUL, null), width, height)

    override fun encode(rgba: NSData, width: Int, height: Int, quality: Int): NSData? {
        if (width <= 0 || height <= 0 || rgba.length != (width * height * 4).toULong()) return null
        val image = Image.makeRaster(straightRgba(width, height), rgba.toByteArray(), width * 4)
        try {
            val webp = image.encodeToData(EncodedImageFormat.WEBP, quality.coerceIn(0, 100)) ?: return null
            return try { webp.bytes.toNSData() } finally { webp.close() }
        } finally {
            image.close()
        }
    }
}
