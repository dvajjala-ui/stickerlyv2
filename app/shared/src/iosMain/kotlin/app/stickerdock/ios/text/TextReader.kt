@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios.text

import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.ios.Images
import app.stickerdock.ios.toNSData
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import platform.CoreGraphics.CGImageRef
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate

/**
 * Reads printed text with Apple's Vision framework, on the phone. Latin script always works; Hindi (Devanagari) is a
 * second pass only where this iOS version lists it, which is asked at run time ([readsHindi]).
 */
internal object TextReader {
    /** Vision itself failed (for example with the app in the background), as opposed to finding no text. */
    class Failed(message: String) : Exception(message)

    /** Longest side a screenshot is decoded at, as on Android. */
    private const val SCREENSHOT_PIXELS = 4096

    private val hindi: String? by lazy {
        val supported = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            request("en-US").supportedRecognitionLanguagesAndReturnError(error.ptr).orEmpty().filterIsInstance<String>()
        }
        listOf("hi", "mr", "ne").firstNotNullOfOrNull { code ->
            supported.firstOrNull { it.substringBefore('-').equals(code, ignoreCase = true) }
        }
    }

    val readsHindi: Boolean get() = hindi != null

    /** The words on a sticker, or null when its picture can't be decoded. Blocking; throws [Failed]. */
    fun sticker(bytes: ByteArray): StickerReading? = Images.withFlatFrame(bytes) { ReadText.sticker(read(it)) }

    /** The last lines of a chat screenshot. Blocking. */
    fun screenshot(data: NSData): ReplyScreenshot = autoreleasepool {
        val image = Images.thumbnail(data, SCREENSHOT_PIXELS)
        val cgImage = image?.CGImage ?: return@autoreleasepool ReplyScreenshot.Unreadable
        val lines = try {
            ReadText.chatLines(read(cgImage))
        } catch (e: Failed) {
            return@autoreleasepool ReplyScreenshot.ModelUnavailable
        }
        if (lines.isEmpty()) ReplyScreenshot.Unreadable else ReplyScreenshot.Lines(lines)
    }

    private fun read(image: CGImageRef): List<List<ReadLine>> = listOfNotNull("en-US", hindi).map { pass(image, it) }

    private fun request(language: String): VNRecognizeTextRequest {
        val request = VNRecognizeTextRequest(completionHandler = null)
        request.recognitionLevel = VNRequestTextRecognitionLevelAccurate
        request.recognitionLanguages = listOf(language)
        // Hinglish isn't English: "correcting" it turns "kya baat" into other words.
        request.usesLanguageCorrection = false
        return request
    }

    private fun pass(image: CGImageRef, language: String): List<ReadLine> {
        val request = request(language)
        val handler = VNImageRequestHandler(cGImage = image, options = emptyMap<Any?, Any?>())
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            if (!handler.performRequests(listOf(request), error.ptr)) {
                throw Failed(error.value?.localizedDescription ?: "Text recognition failed")
            }
        }
        return request.results.orEmpty().filterIsInstance<VNRecognizedTextObservation>().mapNotNull { seen ->
            val best = seen.topCandidates(1u).firstOrNull() as? VNRecognizedText ?: return@mapNotNull null
            // Vision measures from the bottom left.
            seen.boundingBox.useContents {
                ReadLine(best.string, top = 1.0 - (origin.y + size.height), left = origin.x, height = size.height,
                    confidence = best.confidence.toDouble())
            }
        }
    }
}
