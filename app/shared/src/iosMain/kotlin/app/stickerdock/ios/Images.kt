@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios

import app.stickerdock.core.Dhash
import app.stickerdock.core.StickerRules
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFMutableDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSMutableData
import platform.Foundation.NSNumber
import platform.Foundation.numberWithBool
import platform.Foundation.numberWithDouble
import platform.Foundation.numberWithInt
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.ImageIO.CGImageDestinationSetProperties
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateImageAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.CGImageSourceGetCount
import platform.ImageIO.kCGImagePropertyGIFDelayTime
import platform.ImageIO.kCGImagePropertyGIFDictionary
import platform.ImageIO.kCGImagePropertyGIFLoopCount
import platform.ImageIO.kCGImagePropertyWebPDictionary
import platform.ImageIO.kCGImagePropertyWebPUnclampedDelayTime
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation

/** Image work iOS can do natively: UIImage decodes WebP (static and the first frame of animations) on iOS 14+. */
internal object Images {
    /** WhatsApp tray icon: exactly 96 × 96 px PNG (scale 1), ≤ 50 KB, from the pack's cover sticker. */
    fun trayPng(sticker: ByteArray): ByteArray? = autoreleasepool {
        val image = UIImage.imageWithData(sticker.toNSData()) ?: return@autoreleasepool null
        val side = StickerRules.TRAY_PIXELS.toDouble()
        val (width, height) = image.size.useContents { width to height }
        if (width <= 0.0 || height <= 0.0) return@autoreleasepool null
        val scale = minOf(side / width, side / height)
        val w = width * scale
        val h = height * scale
        val format = UIGraphicsImageRendererFormat()
        format.scale = 1.0
        format.opaque = false
        val renderer = UIGraphicsImageRenderer(size = CGSizeMake(side, side), format = format)
        val png = renderer.PNGDataWithActions { _ -> image.drawInRect(CGRectMake((side - w) / 2, (side - h) / 2, w, h)) }
        png.toByteArray().takeIf { it.size <= StickerRules.TRAY_MAX_BYTES }
    }

    /**
     * 64-bit dHash of the first frame for near-duplicate detection (see [Dhash]): drawn into a 64 × 64
     * RGBA bitmap, composited onto white, then box-averaged to 9 × 8. Null when undecodable or flat.
     */
    fun dhash(bytes: ByteArray): Long? = autoreleasepool {
        val cgImage = UIImage.imageWithData(bytes.toNSData())?.CGImage ?: return@autoreleasepool null
        val side = 64
        val rgba = ByteArray(side * side * 4)
        val drawn = rgba.usePinned { pinned ->
            val space = CGColorSpaceCreateDeviceRGB()
            val context = CGBitmapContextCreate(pinned.addressOf(0), side.toULong(), side.toULong(), 8u, (side * 4).toULong(), space,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
            if (context != null) {
                CGContextSetInterpolationQuality(context, kCGInterpolationHigh)
                CGContextDrawImage(context, CGRectMake(0.0, 0.0, side.toDouble(), side.toDouble()), cgImage)
                CGContextRelease(context)
            }
            CGColorSpaceRelease(space)
            context != null
        }
        if (!drawn) return@autoreleasepool null
        val pixels = IntArray(Dhash.WIDTH * Dhash.HEIGHT)
        for (oy in 0 until Dhash.HEIGHT) for (ox in 0 until Dhash.WIDTH) {
            var r = 0; var g = 0; var b = 0; var n = 0
            for (y in oy * side / Dhash.HEIGHT until (oy + 1) * side / Dhash.HEIGHT) {
                for (x in ox * side / Dhash.WIDTH until (ox + 1) * side / Dhash.WIDTH) {
                    val i = (y * side + x) * 4
                    val white = 255 - (rgba[i + 3].toInt() and 0xff) // premultiplied colour over white
                    r += (rgba[i].toInt() and 0xff) + white
                    g += (rgba[i + 1].toInt() and 0xff) + white
                    b += (rgba[i + 2].toInt() and 0xff) + white
                    n++
                }
            }
            pixels[oy * Dhash.WIDTH + ox] = (0xff shl 24) or ((r / n).coerceAtMost(255) shl 16) or
                ((g / n).coerceAtMost(255) shl 8) or (b / n).coerceAtMost(255)
        }
        if (Dhash.informative(pixels)) Dhash.of(pixels) else null
    }

    /**
     * Runs [block] on the sticker's first frame over flat mid-grey: text recognition reads best without transparency,
     * and grey keeps both the usual white caption and its black outline visible (as on Android). Null when undecodable.
     */
    fun <T> withFlatFrame(bytes: ByteArray, block: (CGImageRef) -> T): T? = autoreleasepool {
        val image = UIImage.imageWithData(bytes.toNSData())
        val flat = image?.CGImage?.let { flattened(it, 0.5) } ?: return@autoreleasepool null
        try { block(flat) } finally { CGImageRelease(flat) }
    }

    /** A new image of [image] over a solid grey level (0 black, 1 white). The caller releases it. */
    private fun flattened(image: CGImageRef, grey: Double): CGImageRef? {
        val width = CGImageGetWidth(image)
        val height = CGImageGetHeight(image)
        val space = CGColorSpaceCreateDeviceRGB()
        val context = CGBitmapContextCreate(null, width, height, 8u, 0u, space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
        CGColorSpaceRelease(space)
        if (context == null) return null
        val all = CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble())
        CGContextSetRGBFillColor(context, grey, grey, grey, 1.0)
        CGContextFillRect(context, all)
        CGContextDrawImage(context, all, image)
        val out = CGBitmapContextCreateImage(context)
        CGContextRelease(context)
        return out
    }

    /**
     * The picture upright and at most [maxPixels] on its longest side. ImageIO decodes straight to that size, so a
     * 48-megapixel photo is never held whole. Null when the data isn't a picture.
     */
    fun thumbnail(data: NSData, maxPixels: Int): UIImage? = autoreleasepool {
        val source = source(data) ?: return@autoreleasepool null
        val options = dictionary(
            kCGImageSourceCreateThumbnailFromImageAlways to NSNumber.numberWithBool(true),
            kCGImageSourceCreateThumbnailWithTransform to NSNumber.numberWithBool(true),
            kCGImageSourceThumbnailMaxPixelSize to NSNumber.numberWithInt(maxPixels),
        )
        val small = CGImageSourceCreateThumbnailAtIndex(source, 0u, options)
        options?.let { CFRelease(it) }
        CFRelease(source)
        if (small == null) return@autoreleasepool null
        UIImage.imageWithCGImage(small).also { CGImageRelease(small) }
    }

    /** A photo made small enough for the Profile circle, as JPEG. */
    fun avatarJpeg(data: NSData): ByteArray? = autoreleasepool {
        thumbnail(data, AVATAR_PIXELS)?.let { UIImageJPEGRepresentation(it, 0.9) }?.toByteArray()
    }

    /** A still sticker as PNG, which every app takes (many refuse WebP). */
    fun png(sticker: ByteArray): ByteArray? = autoreleasepool {
        UIImage.imageWithData(sticker.toNSData())?.let { UIImagePNGRepresentation(it) }?.toByteArray()
    }

    /**
     * A moving sticker as a looping GIF on white, for the Photos app, which shows only the first frame of a moving WebP.
     * White, because a GIF can't hold soft transparent edges. Null when it can't be converted.
     */
    fun gif(sticker: ByteArray, fallbackFrameMs: Int): ByteArray? = autoreleasepool {
        val source = source(sticker.toNSData()) ?: return@autoreleasepool null
        try {
            val count = CGImageSourceGetCount(source)
            if (count < 2u) return@autoreleasepool null
            val out = NSMutableData()
            val outRef = CFBridgingRetain(out) as CFMutableDataRef?
            val type = CFBridgingRetain("com.compuserve.gif") as CFStringRef?
            val destination = CGImageDestinationCreateWithData(outRef, type, count, null)
            release(outRef, type)
            if (destination == null) return@autoreleasepool null
            try {
                val gif = key(kCGImagePropertyGIFDictionary)
                val loop = dictionary(kCGImagePropertyGIFDictionary to mapOf<Any?, Any?>(key(kCGImagePropertyGIFLoopCount) to NSNumber.numberWithInt(0)))
                CGImageDestinationSetProperties(destination, loop)
                release(loop)
                for (index in 0uL until count) {
                    val frame = CGImageSourceCreateImageAtIndex(source, index, null) ?: return@autoreleasepool null
                    val flat = flattened(frame, 1.0)
                    CGImageRelease(frame)
                    if (flat == null) return@autoreleasepool null
                    val seconds = frameSeconds(CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(source, index, null)) as? Map<*, *>)
                        ?: (fallbackFrameMs / 1000.0)
                    val timing = CFBridgingRetain(mapOf<Any?, Any?>(gif to
                        mapOf<Any?, Any?>(key(kCGImagePropertyGIFDelayTime) to NSNumber.numberWithDouble(seconds)))) as CFDictionaryRef?
                    CGImageDestinationAddImage(destination, flat, timing)
                    release(timing)
                    CGImageRelease(flat)
                }
                if (CGImageDestinationFinalize(destination)) out.toByteArray() else null
            } finally {
                CFRelease(destination)
            }
        } finally {
            CFRelease(source)
        }
    }

    private fun frameSeconds(properties: Map<*, *>?): Double? {
        val webp = properties?.get(key(kCGImagePropertyWebPDictionary)) as? Map<*, *>
        return (webp?.get(key(kCGImagePropertyWebPUnclampedDelayTime)) as? NSNumber)?.doubleValue?.takeIf { it > 0.0 }
    }

    private fun source(data: NSData) = CFBridgingRetain(data).let { ref ->
        CGImageSourceCreateWithData(ref as CFDataRef?, null).also { release(ref) }
    }

    /** A Core Foundation string constant as an ordinary string. */
    private fun key(constant: CFStringRef?): String = CFBridgingRelease(CFRetain(constant)) as String

    private fun dictionary(vararg entries: Pair<CFStringRef?, Any>): CFDictionaryRef? =
        CFBridgingRetain(entries.associate<Pair<CFStringRef?, Any>, Any?, Any?> { (k, v) -> key(k) to v }) as CFDictionaryRef?

    private fun release(vararg refs: CFTypeRef?) = refs.forEach { if (it != null) CFRelease(it) }

    private const val AVATAR_PIXELS = 640
}
