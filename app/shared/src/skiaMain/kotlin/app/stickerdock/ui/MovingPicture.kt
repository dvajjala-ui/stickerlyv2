package app.stickerdock.ui

import androidx.compose.runtime.mutableIntStateOf
import coil3.Image
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.SkiaImageDecoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okio.BufferedSource
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Image as SkiaImage

/** Plays animated WebP and GIF where Skia draws the app (iPhone). Coil has a decoder for that on Android only. */
internal class MovingPictures : Decoder.Factory {
    private val still = SkiaImageDecoder.Factory()

    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
        if (!mayMove(result.source.source())) return null
        return Decoder {
            val moving = MovingImage.open(result.source.source().peek().readByteArray())
            if (moving != null) {
                result.source.close()
                DecodeResult(moving, isSampled = false)
            } else checkNotNull(still.create(result, options, imageLoader)).decode()
        }
    }

    internal companion object {
        /** From the first bytes: a WebP that says it is animated, or any GIF. */
        fun mayMove(source: BufferedSource): Boolean {
            val ahead = source.peek()
            if (!ahead.request(HEADER)) return false
            val head = ahead.readByteArray(HEADER)
            fun word(at: Int) = head.decodeToString(at, at + 4)
            return word(0) == "GIF8" || (word(0) == "RIFF" && word(8) == "WEBP" && word(12) == "VP8X" && head[20].toInt() and 0x02 != 0)
        }

        private const val HEADER = 21L
    }
}

/**
 * A playing picture. Each draw asks for the next frame, which is decoded away from the screen's thread and shown when
 * its time comes; a picture nobody draws any more therefore stops by itself, with nothing to cancel. It is not shared
 * between places on the screen, and so not kept in the memory cache.
 */
internal class MovingImage private constructor(private val codec: Codec) : Image {
    override val width = codec.width
    override val height = codec.height
    /** The canvas frames are put together on, the picture shown, and the next one. */
    override val size = 3L * width * height * 4
    override val shareable = false

    private val frames = codec.framesInfo
    private val canvas = Bitmap().also { check(it.allocN32Pixels(width, height)) { "No memory for the picture" } }
    private var onCanvas = NONE

    /** Only the drawing thread touches [shown] and [since], so a frame is never freed while it is drawn. */
    private var shown = render(0)
    private var since: TimeSource.Monotonic.ValueTimeMark? = null
    private var index = 0
    @Volatile private var ready: SkiaImage? = null
    @Volatile private var working = false
    @Volatile private var broken = false
    /** Read while drawing, so a change draws the picture again. */
    private val turn = mutableIntStateOf(0)

    override fun draw(canvas: Canvas) {
        turn.intValue
        val next = ready
        if (next != null) {
            ready = null
            shown.close()
            shown = next
            since = TimeSource.Monotonic.markNow()
        }
        val area = Rect.makeWH(width.toFloat(), height.toFloat())
        canvas.drawImageRect(shown, area, area, SamplingMode.LINEAR, null, true)
        if (working || broken) return
        val start = since ?: TimeSource.Monotonic.markNow().also { since = it }
        working = true
        player.launch { prepare(start) }
    }

    private suspend fun prepare(start: TimeSource.Monotonic.ValueTimeMark) {
        try {
            val stays = frameMs(frames[index].duration).milliseconds
            val next = (index + 1) % frames.size
            val picture = render(next)
            delay(stays - start.elapsedNow())
            index = next
            ready = picture
        } catch (_: Exception) {
            broken = true // a damaged file: it stays on the last good frame
        }
        working = false
        turn.intValue++
    }

    /** Most frames hold only what changed, so they go on top of the frame they build on, which usually is the last one. */
    private fun render(frame: Int): SkiaImage {
        val needs = frames[frame].requiredFrame
        when {
            needs == NONE -> { canvas.erase(0); codec.readPixels(canvas, frame) }
            onCanvas in needs until frame && frames[onCanvas].disposalMethod != AnimationDisposalMode.RESTORE_PREVIOUS ->
                codec.readPixels(canvas, frame, onCanvas)
            else -> { canvas.erase(0); codec.readPixels(canvas, frame) } // decodes what it needs first
        }
        onCanvas = frame
        return SkiaImage.makeFromBitmap(canvas)
    }

    companion object {
        private const val NONE = -1
        /** Bigger pictures are no sticker, and their frames could use up the phone's memory. */
        private const val MAX_PIXELS = 2048L * 2048L
        private val player = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Null when it holds a single picture, or one too big to play. */
        fun open(bytes: ByteArray): MovingImage? {
            val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
            if (codec.frameCount < 2 || codec.width.toLong() * codec.height > MAX_PIXELS) {
                codec.close()
                return null
            }
            return MovingImage(codec)
        }

        /** Times of 10 ms and less mean "not set", as every browser reads them. */
        fun frameMs(written: Int) = if (written <= 10) 100 else written
    }
}
