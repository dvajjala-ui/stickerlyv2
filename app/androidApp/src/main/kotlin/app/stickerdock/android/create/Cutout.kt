package app.stickerdock.android.create

import android.graphics.Bitmap
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.subject.SubjectSegmentation
import com.google.mlkit.vision.segmentation.subject.SubjectSegmenterOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device subject cutout (ML Kit; the model downloads once through Google Play services). */
object Cutout {
    /** What a cutout attempt produced, so the creator can tell the user what to do next. */
    sealed interface Result {
        /** [bitmap] is the subject at the source's own size (non-subject pixels transparent), so the touch-up
         *  brush can line it up with the original photo to paint parts back in. Trim it with [trim] for framing. */
        data class Found(val bitmap: Bitmap) : Result
        /** The photo has no clear subject to lift out. */
        data object NoSubject : Result
        /** The on-device model is still downloading; trying again shortly works. */
        data object ModelDownloading : Result
    }

    private val segmenter by lazy {
        SubjectSegmentation.getClient(SubjectSegmenterOptions.Builder().enableForegroundBitmap().build())
    }

    suspend fun subject(source: Bitmap): Result {
        val foreground = try {
            suspendCancellableCoroutine<Bitmap?> { cont ->
                segmenter.process(InputImage.fromBitmap(source, 0))
                    .addOnSuccessListener { cont.resume(it.foregroundBitmap) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
        } catch (e: MlKitException) {
            // The segmentation model ships through Play services and downloads on first use.
            return if (e.errorCode == MlKitException.UNAVAILABLE) Result.ModelDownloading else Result.NoSubject
        } catch (e: Exception) {
            return Result.NoSubject
        }
        return foreground?.let { Result.Found(it) } ?: Result.NoSubject
    }

    /** Crops fully transparent borders so the subject fills the sticker. */
    fun trim(bitmap: Bitmap): Bitmap {
        val w = bitmap.width; val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var left = w; var top = h; var right = -1; var bottom = -1
        for (y in 0 until h) for (x in 0 until w) {
            if ((pixels[y * w + x] ushr 24) > 16) {
                if (x < left) left = x; if (x > right) right = x
                if (y < top) top = y; if (y > bottom) bottom = y
            }
        }
        if (right < left || bottom < top) return bitmap
        return Bitmap.createBitmap(bitmap, left, top, right - left + 1, bottom - top + 1)
    }
}
