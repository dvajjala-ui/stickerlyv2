@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios.create

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.LayoutDirection
import app.stickerdock.core.FrameRect
import app.stickerdock.create.CreatorTools
import app.stickerdock.create.StickerPainter
import app.stickerdock.ios.toByteArray
import app.stickerdock.ios.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import platform.CoreGraphics.CGImageRelease
import platform.CoreImage.CIContext
import platform.CoreImage.CIImage
import platform.CoreImage.createCGImage
import platform.CoreVideo.CVPixelBufferRelease
import platform.Vision.VNGenerateForegroundInstanceMaskRequest
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNInstanceMaskObservation

/** What the creator screens need from an iPhone: words, the Vision cut-out and the WebP encoder. */
internal class IosTools : CreatorTools {
    /** Its own font cache, so measuring here never meets the screen's text on another thread. */
    override val measurer by lazy { TextMeasurer(createFontFamilyResolver(), StickerPainter.DENSITY, LayoutDirection.Ltr) }

    /** Vision's subject mask (iOS 17), on the phone. It isn't available in the simulator, which then finds no subject. */
    override fun cutOut(photo: ImageBitmap): ImageBitmap? = autoreleasepool {
        Pictures.withCgImage(photo) { image ->
            val handler = VNImageRequestHandler(cGImage = image, options = emptyMap<Any?, Any?>())
            val request = VNGenerateForegroundInstanceMaskRequest()
            if (!handler.performRequests(listOf(request), null)) return@withCgImage null
            val mask = request.results?.firstOrNull() as? VNInstanceMaskObservation ?: return@withCgImage null
            if (mask.allInstances.count.toInt() == 0) return@withCgImage null
            // Not cropped, so the touch-up brush can line it up with the photo. The buffer comes back owned by us.
            val buffer = mask.generateMaskedImageOfInstances(mask.allInstances, fromRequestHandler = handler,
                croppedToInstancesExtent = false, error = null) ?: return@withCgImage null
            val picture = CIImage(cVPixelBuffer = buffer)
            val cut = CIContext().createCGImage(picture, fromRect = picture.extent)
            CVPixelBufferRelease(buffer)
            if (cut == null) return@withCgImage null
            try {
                Pictures.picture(cut, Pictures.PHOTO_SIDE)?.takeIf { it.width == photo.width && it.height == photo.height }
            } finally {
                CGImageRelease(cut)
            }
        }
    }

    override fun encode(image: ImageBitmap, rect: FrameRect, quality: Int): ByteArray? = autoreleasepool {
        val encoder = WebpEncoders.current ?: return@autoreleasepool null
        val rgba = image.asSkiaBitmap().readPixels(SkiaWebpEncoder.straightRgba(rect.width, rect.height), rect.width * 4, rect.x, rect.y)
            ?: return@autoreleasepool null
        encoder.encode(rgba.toNSData(), rect.width, rect.height, quality)?.toByteArray()
    }

    override fun seal(image: ImageBitmap): ImageBitmap = image.also { it.asSkiaBitmap().setImmutable() }
}
