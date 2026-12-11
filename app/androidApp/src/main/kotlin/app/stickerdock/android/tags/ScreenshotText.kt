package app.stickerdock.android.tags

import android.content.ContentResolver
import android.graphics.ImageDecoder
import android.net.Uri
import app.stickerdock.host.ReplyScreenshot
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.ceil

internal object ScreenshotText {
    fun read(resolver: ContentResolver, uri: Uri): ReplyScreenshot {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val largest = maxOf(info.size.width, info.size.height)
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(ceil(largest / 4096.0).toInt().coerceAtLeast(1))
            }
        } catch (_: IOException) {
            return ReplyScreenshot.Unreadable
        } catch (_: SecurityException) {
            return ReplyScreenshot.Unreadable
        } catch (_: IllegalArgumentException) {
            return ReplyScreenshot.Unreadable
        }
        val image = InputImage.fromBitmap(bitmap, 0)
        var modelUnavailable = false
        val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val hindi = TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
        val reads = try {
            // Both recognizers can read Latin. Keep a single ordered transcript rather than duplicate lines.
            listOf(latin.process(image), hindi.process(image)).mapNotNull { task ->
                try {
                    Tasks.await(task, 15, TimeUnit.SECONDS)
                } catch (failure: ExecutionException) {
                    val cause = failure.cause
                    if (cause is MlKitException && cause.errorCode == MlKitException.UNAVAILABLE) {
                        modelUnavailable = true
                    }
                    null
                } catch (_: TimeoutException) {
                    null
                }
            }
        } finally {
            latin.close()
            hindi.close()
        }
        val transcript = reads.maxByOrNull { reading ->
            reading.text.count { it.isLetter() } + 3 * reading.text.count { it in '\u0900'..'\u097F' }
        }
        val lines = transcript?.textBlocks.orEmpty().flatMap { it.lines }
            .sortedWith(compareBy<Text.Line> { it.boundingBox?.top ?: 0 }.thenBy { it.boundingBox?.left ?: 0 })
            .map { it.text.trim().take(280) }.filter { line -> line.any { it.isLetter() } }.distinct().takeLast(10)
        return when {
            lines.isNotEmpty() -> ReplyScreenshot.Lines(lines)
            modelUnavailable -> ReplyScreenshot.ModelUnavailable
            else -> ReplyScreenshot.Unreadable
        }
    }
}
