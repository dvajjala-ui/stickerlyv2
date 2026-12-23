@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios.create

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import app.stickerdock.create.ClipMath
import app.stickerdock.create.PhotoLoad
import app.stickerdock.create.Subject
import app.stickerdock.ios.Images
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorInfo
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSNumber
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateImageAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceGetCount
import platform.ImageIO.CGImageSourceRef
import platform.ImageIO.kCGImagePropertyGIFDelayTime
import platform.ImageIO.kCGImagePropertyGIFDictionary
import platform.ImageIO.kCGImagePropertyGIFUnclampedDelayTime
import platform.ImageIO.kCGImagePropertyWebPDelayTime
import platform.ImageIO.kCGImagePropertyWebPDictionary
import platform.ImageIO.kCGImagePropertyWebPUnclampedDelayTime

/** Pictures between iOS (CGImage, files) and the creator (ImageBitmap). */
internal object Pictures {
    /** The longest side the photo creator works at; a sticker needs half of it. */
    const val PHOTO_SIDE = 1024

    /** A picked photo in any format iOS reads (HEIC, JPEG, PNG, RAW…), upright. */
    fun photo(data: NSData): PhotoLoad {
        val image = open(data) ?: return PhotoLoad.Failed("That picture couldn't be read. It may be damaged or in a format StickerDock doesn't know.")
        return PhotoLoad.Ready(image)
    }

    fun open(data: NSData): Subject? = autoreleasepool {
        val small = Images.thumbnail(data, PHOTO_SIDE) ?: return@autoreleasepool null
        val drawn = small.CGImage?.let { pixels(it, PHOTO_SIDE) }
        small.scale // the UIImage owns the CGImage: used once more here, so it isn't collected while that is drawn
        val (rgba, width, height) = drawn ?: return@autoreleasepool null
        Subject(picture(rgba, width, height), seeThrough = hasClearPixels(rgba))
    }

    /** True when some of the picture is at least half clear, so there is a shape to draw an outline around. */
    fun hasClearPixels(rgba: ByteArray): Boolean {
        for (i in 3 until rgba.size step 4) if ((rgba[i].toInt() and 0xff) < 128) return true
        return false
    }

    /** [image] drawn no larger than [side] on its longest side. Doesn't release it. */
    fun picture(image: CGImageRef, side: Int): ImageBitmap? = pixels(image, side)?.let { (rgba, w, h) -> picture(rgba, w, h) }

    /** Premultiplied sRGB bytes, top row first, with their size. */
    private fun pixels(image: CGImageRef, side: Int): Triple<ByteArray, Int, Int>? {
        val fullWidth = CGImageGetWidth(image).toInt()
        val fullHeight = CGImageGetHeight(image).toInt()
        if (fullWidth <= 0 || fullHeight <= 0) return null
        val scale = minOf(1.0, side.toDouble() / max(fullWidth, fullHeight))
        val width = max(1, (fullWidth * scale).roundToInt())
        val height = max(1, (fullHeight * scale).roundToInt())
        val rgba = ByteArray(width * height * 4)
        val drawn = rgba.usePinned { pinned ->
            val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
            val context = CGBitmapContextCreate(pinned.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), space,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
            CGColorSpaceRelease(space)
            if (context != null) {
                CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
                CGContextDrawImage(context, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), image)
                CGContextRelease(context)
            }
            context != null
        }
        return if (drawn) Triple(rgba, width, height) else null
    }

    private fun premultiplied(width: Int, height: Int) =
        ImageInfo(ColorInfo(ColorType.RGBA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB), width, height)

    private fun picture(rgba: ByteArray, width: Int, height: Int): ImageBitmap {
        val image = Image.makeRaster(premultiplied(width, height), rgba, width * 4)
        return try { image.toComposeImageBitmap() } finally { image.close() }
    }

    /** Runs [block] on [image] as a CGImage. */
    fun <T> withCgImage(image: ImageBitmap, block: (CGImageRef) -> T): T? {
        val width = image.width
        val height = image.height
        val rgba = image.asSkiaBitmap().readPixels(premultiplied(width, height), width * 4, 0, 0) ?: return null
        val copy = rgba.usePinned { pinned ->
            val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
            val context = CGBitmapContextCreate(pinned.addressOf(0), width.toULong(), height.toULong(), 8u, (width * 4).toULong(), space,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
            CGColorSpaceRelease(space)
            context?.let { made -> CGBitmapContextCreateImage(made).also { CGContextRelease(made) } }
        } ?: return null
        return try { block(copy) } finally { CGImageRelease(copy) }
    }
}

/**
 * A GIF or animated WebP, read by ImageIO, which hands out finished pictures (what each frame adds is already put on
 * the ones before it). Not for several threads at once.
 */
internal class AnimatedPicture private constructor(private val source: CGImageSourceRef, val durations: List<Int>) {
    private var open = true

    fun frame(index: Int, side: Int): ImageBitmap? = if (!open) null else autoreleasepool {
        val image = CGImageSourceCreateImageAtIndex(source, index.toULong(), null) ?: return@autoreleasepool null
        try { Pictures.picture(image, side) } finally { CGImageRelease(image) }
    }

    fun close() {
        if (open) CFRelease(source)
        open = false
    }

    companion object {
        /** Bigger pictures are no sticker, and holding their frames could use up the phone's memory. */
        private const val MAX_PIXELS = 2048L * 2048L

        /** Null when the data isn't an animation of at least two frames. The caller closes it. */
        fun open(data: NSData): AnimatedPicture? = autoreleasepool {
            val ref = CFBridgingRetain(data)
            @Suppress("UNCHECKED_CAST")
            val source = CGImageSourceCreateWithData(ref as CFDataRef?, null)
            if (ref != null) CFRelease(ref)
            if (source == null) return@autoreleasepool null
            val count = CGImageSourceGetCount(source).toInt()
            val first = if (count < 2) null else CGImageSourceCreateImageAtIndex(source, 0u, null)
            val pixels = if (first == null) 0L else CGImageGetWidth(first).toLong() * CGImageGetHeight(first).toLong()
            if (first != null) CGImageRelease(first)
            val times = if (pixels in 1..MAX_PIXELS) times(source, count) else null
            if (times == null) {
                CFRelease(source)
                return@autoreleasepool null
            }
            AnimatedPicture(source, times)
        }

        /** Null for pictures that hold several images but no timing, such as a photo with a depth map. */
        private fun times(source: CGImageSourceRef, count: Int): List<Int>? {
            val times = List(count) { index -> seconds(CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(source, index.toULong(), null)) as? Map<*, *>) }
            return if (times.all { it == null }) null else times.map { ClipMath.gifFrameMs(it ?: 0.0) }
        }

        private fun seconds(properties: Map<*, *>?): Double? {
            for ((kind, exact, clamped) in listOf(
                Triple(kCGImagePropertyGIFDictionary, kCGImagePropertyGIFUnclampedDelayTime, kCGImagePropertyGIFDelayTime),
                Triple(kCGImagePropertyWebPDictionary, kCGImagePropertyWebPUnclampedDelayTime, kCGImagePropertyWebPDelayTime),
            )) {
                val found = properties?.get(key(kind)) as? Map<*, *> ?: continue
                return (found[key(exact)] as? NSNumber ?: found[key(clamped)] as? NSNumber)?.doubleValue ?: 0.0
            }
            return null
        }

        /** A Core Foundation string constant as an ordinary string. */
        private fun key(constant: CFStringRef?): String = CFBridgingRelease(CFRetain(constant)) as String
    }
}
