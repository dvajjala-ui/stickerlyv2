package app.stickerdock.android.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import app.stickerdock.core.AnimationEncoder
import app.stickerdock.core.AnimationLimits
import app.stickerdock.core.AnimationResult
import app.stickerdock.core.FrameRect
import app.stickerdock.core.StickerFrames
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.core.WebmVideo
import app.stickerdock.core.YuvToArgb
import com.airbnb.lottie.LottieComposition
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.facebook.animated.gif.GifImage
import com.facebook.animated.webp.WebPImage
import com.facebook.imagepipeline.animated.base.AnimatedDrawableFrameInfo
import com.facebook.imagepipeline.animated.base.AnimatedImage
import com.facebook.imagepipeline.common.ImageDecodeOptions
import com.facebook.soloader.nativeloader.NativeLoader
import com.facebook.soloader.nativeloader.SystemDelegate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Re-encodes animations into WhatsApp animated stickers: frames come from a [FrameSource] (Fresco for animated
 * WebP/GIF with blend + disposal compositing; Lottie for WhatsApp's own `.was` stickers), are scaled onto a
 * transparent 512² canvas and encoded with Android's WebP encoder. [AnimationEncoder] does the rest: it stores only
 * what changed after the first frame and picks frame rate and quality so the result fits 500 KB.
 */
object AnimatedReencoder {
    private val nativeReady by lazy {
        if (!NativeLoader.isInitialized()) NativeLoader.init(SystemDelegate())
        true
    }

    /** Animated WebP or GIF bytes → sticker, or null. */
    fun reencode(input: ByteArray, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray? = runCatching {
        check(nativeReady)
        val image: AnimatedImage = when {
            Webp.isWebp(input) -> WebPImage.createFromByteArray(input, ImageDecodeOptions.defaults())
            StickerNormalizer.isGif(input) -> GifImage.createFromByteArray(input)
            else -> return null
        }
        // Compositing keeps up to three full-size buffers; a canvas beyond 2048² (16 MB each) is no sticker and
        // could exhaust memory, so it is refused here and the importer falls back or reports it.
        if (image.width.toLong() * image.height > MAX_SOURCE_PIXELS) { image.dispose(); return null }
        FrescoSource(image).use { encode(it, maxBytes, FRESCO_TOLERANCE) }
    }.getOrNull()

    private const val MAX_SOURCE_PIXELS = 2048L * 2048L

    /** Colour steps of 255 that count as "not changed". Lossy sources and video flicker a little in areas that stand still. */
    private const val FRESCO_TOLERANCE = 6
    private const val VIDEO_TOLERANCE = 8
    private const val LOTTIE_TOLERANCE = 2

    /** WhatsApp `.was` (ZIP with animation/animation.json, Lottie) → sticker, or null. */
    fun fromWhatsAppLottie(input: ByteArray, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray? = runCatching {
        val json = lottieJson(input) ?: return null
        val result = LottieCompositionFactory.fromJsonStringSync(json, null)
        val composition = result.value ?: return null
        LottieSource(composition).use { encode(it, maxBytes, LOTTIE_TOLERANCE) }
    }.getOrNull()

    /** Telegram's `.tgs` (gzipped Lottie JSON) → sticker, or null. Drawn like WhatsApp's own Lottie stickers. */
    fun fromTelegramLottie(input: ByteArray, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray? = runCatching {
        val json = java.util.zip.GZIPInputStream(ByteArrayInputStream(input))
            .use { app.stickerdock.android.imports.readBounded(it, 6_000_000) }?.decodeToString() ?: return null
        val composition = LottieCompositionFactory.fromJsonStringSync(json, null).value ?: return null
        LottieSource(composition).use { encode(it, maxBytes, LOTTIE_TOLERANCE) }
    }.getOrNull()

    /**
     * A WebM video read picture by picture ([app.stickerdock.core.WebmVideo]) → sticker, with its transparency, or
     * null when this phone can't. One whose pictures are all the same becomes a still sticker. Decodes again for every
     * pass of the size search, so only one picture is in memory at a time.
     */
    fun fromWebm(video: WebmVideo, file: ByteArray, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES,
                 cancelled: () -> Boolean = { false }): ByteArray? {
        for (decoder in Vp9Decoder.names) {
            try {
                WebmSource(video, file, decoder, cancelled).use { source ->
                    val limits = AnimationEncoder.limitsFor(video.durations, VIDEO_TOLERANCE)
                    val result = if (source.count < 2) AnimationResult.Still
                        else CanvasFrames(source).use { AnimationEncoder.encode(it, limits, maxBytes) }
                    return when (result) {
                        is AnimationResult.Made -> result.bytes
                        AnimationResult.Still -> { source.reset(); StickerNormalizer.encodeStatic(source.render(0)) }
                        AnimationResult.TooHeavy -> null
                    }
                }
            } catch (_: StoppedException) {
                return null
            } catch (e: Exception) {
                app.stickerdock.core.AppLog.warn("import", "$decoder couldn't play a video sticker", e)
            } catch (_: OutOfMemoryError) {
                return null
            }
        }
        return null
    }

    /** Outcome of making an animated sticker from a video, so the creator can give a plain next step. */
    sealed interface VideoResult {
        /**
         * [fps] and [lengthMs] are what the size ladder ended on; [shortened] is true when it had to drop the end
         * of the chosen section. The creator turns these into a sentence ([VideoStickerMath.fitNote]).
         */
        class Success(val bytes: ByteArray, val fps: Int, val lengthMs: Long, val shortened: Boolean) : VideoResult
        /** The video couldn't be opened or decoded (unsupported format, missing codec, revoked access). */
        data object CantRead : VideoResult
        /** The chosen section doesn't move, so it would be a still, not an animation. */
        data object NoMotion : VideoResult
        /** Even at the lowest settings the clip stays over WhatsApp's 500 KB limit. */
        data object TooHeavy : VideoResult
        /** The creator was closed (or the work was stopped) before the sticker was finished. */
        data object Cancelled : VideoResult
    }

    /**
     * A section of a video → animated sticker, with an optional outlined caption on every frame. [startMs]/[lengthMs]
     * pick the section (up to 5 s). A section up to 3 s starts at 15 frames a second and a longer one at 10; the size
     * loop lowers quality to a floor that still looks good, then frame rate (to 5 fps), then quality further,
     * then length until the result fits [maxBytes], and [VideoResult.Success] says what it settled on. Returns a
     * typed [VideoResult] so the creator never shows a raw exception. [cancelled] is polled before every frame so
     * leaving the creator stops the work; [progress] reports frames read (done, of) during the first pass.
     */
    fun fromVideo(context: android.content.Context, uri: android.net.Uri, startMs: Long, lengthMs: Long,
                  caption: String = "", maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES,
                  cancelled: () -> Boolean = { false }, progress: (done: Int, of: Int) -> Unit = { _, _ -> }): VideoResult {
        val length = VideoStickerMath.clampLength(lengthMs, Long.MAX_VALUE)
        return try {
            val lowRam = context.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true
            val source = runCatching { VideoSource(context, uri, startMs, length, keepFrames = !lowRam, cancelled, progress) }
                .getOrNull() ?: return VideoResult.CantRead
            source.use {
                val captionLayer = if (caption.isBlank()) null else app.stickerdock.android.create.CaptionLayer(caption)
                encodeVideo(source, maxBytes, captionLayer?.let { layer -> { canvas: Canvas -> layer.draw(canvas) } })
            }
        } catch (_: StoppedException) {
            VideoResult.Cancelled
        } catch (_: OutOfMemoryError) {
            // Out of memory is a "this section is too much for this phone" problem; a shorter section is the fix.
            VideoResult.TooHeavy
        }
    }

    /** Thrown from inside a frame loop when the caller's `cancelled` turns true. */
    private class StoppedException : RuntimeException()

    fun isZip(data: ByteArray) = data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte() &&
        data[2].toInt() == 3 && data[3].toInt() == 4

    private fun lottieJson(zipBytes: ByteArray): String? {
        if (!isZip(zipBytes)) return null
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                if (!entry.isDirectory && entry.name.endsWith("animation.json")) {
                    val bytes = app.stickerdock.android.imports.readBounded(zip, 6_000_000) ?: return null
                    return bytes.decodeToString()
                }
            }
        }
    }

    private fun encode(source: FrameSource, maxBytes: Int, tolerance: Int): ByteArray? {
        val usable = AnimationEncoder.usableFrames(source.count, source::duration)
        if (usable < 2) return null
        val limits = AnimationEncoder.limitsFor(List(usable, source::duration), tolerance)
        return CanvasFrames(source).use { (AnimationEncoder.encode(it, limits, maxBytes) as? AnimationResult.Made)?.bytes }
    }

    /** Video → animated sticker; says why it failed so the creator can give a plain next step. */
    private fun encodeVideo(source: VideoSource, maxBytes: Int, overlay: ((Canvas) -> Unit)?): VideoResult {
        val limits = AnimationLimits(source.firstStep, VideoStickerMath.SLOWEST_STEP, mayShorten = true,
            tolerance = VIDEO_TOLERANCE, passes = VideoStickerMath.VIDEO_PASSES)
        val result = try {
            CanvasFrames(source, VideoStickerMath.VIDEO_MARGIN, overlay).use { AnimationEncoder.encode(it, limits, maxBytes) }
        } catch (e: StoppedException) {
            throw e
        } catch (_: Exception) {
            return VideoResult.CantRead
        }
        return when (result) {
            is AnimationResult.Made -> VideoResult.Success(result.bytes, VideoStickerMath.fpsFor(result.step),
                result.durationMs.toLong(), result.shortened)
            AnimationResult.Still -> VideoResult.NoMotion
            AnimationResult.TooHeavy -> VideoResult.TooHeavy
        }
    }

    /** Draws a [FrameSource] on the sticker canvas and encodes parts of it. Holds one canvas, not the frames. */
    private class CanvasFrames(private val source: FrameSource, margin: Int = 0,
                               private val overlay: ((Canvas) -> Unit)? = null) : StickerFrames, AutoCloseable {
        private val bitmap = Bitmap.createBitmap(StickerRules.PIXELS, StickerRules.PIXELS, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)
        private val dst = VideoStickerMath.placement(source.width, source.height, margin).let { RectF(it.left, it.top, it.right, it.bottom) }
        private val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

        override val count get() = source.count
        override fun durationMs(index: Int) = source.duration(index)
        override fun restart() = source.reset()
        override fun skip(index: Int) = source.skip(index)

        override fun draw(index: Int, pixels: IntArray) {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            canvas.drawBitmap(source.render(index), null, dst, filter)
            overlay?.invoke(canvas)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

        override fun encode(rect: FrameRect, quality: Int): ByteArray {
            val whole = rect.width == bitmap.width && rect.height == bitmap.height
            val part = if (whole) bitmap else Bitmap.createBitmap(bitmap, rect.x, rect.y, rect.width, rect.height)
            try {
                val out = ByteArrayOutputStream()
                check(part.compress(LOSSY_WEBP, quality, out))
                return out.toByteArray()
            } finally {
                if (!whole) part.recycle()
            }
        }

        override fun close() = bitmap.recycle()
    }

    private interface FrameSource : AutoCloseable {
        val width: Int
        val height: Int
        val count: Int
        fun duration(index: Int): Int
        fun reset()
        /** Full composited frame at native size; the bitmap is reused between calls. */
        fun render(index: Int): Bitmap
        /** Frame [index] is not needed. Sources that can draw any frame on its own do nothing. */
        fun skip(index: Int) {}
    }

    private class FrescoSource(private val image: AnimatedImage) : FrameSource {
        override val width = image.width
        override val height = image.height
        override val count = image.frameCount
        private val durations = image.frameDurations
        private val canvasBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(canvasBitmap)
        private val clear = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        private var previous: Bitmap? = null
        private var pendingDispose: (() -> Unit)? = null

        override fun duration(index: Int) = max(StickerRules.MIN_FRAME_MS, durations.getOrElse(index) { 100 }.let { if (it <= 10) 100 else it })

        override fun reset() {
            canvas.drawColor(0, PorterDuff.Mode.CLEAR)
            pendingDispose = null
        }

        /** Each frame is drawn over the one before, so a skipped one is drawn too. */
        override fun skip(index: Int) { render(index) }

        override fun render(index: Int): Bitmap {
            pendingDispose?.invoke(); pendingDispose = null
            val info = image.getFrameInfo(index)
            val rect = Rect(info.xOffset, info.yOffset, info.xOffset + info.width, info.yOffset + info.height)
            if (info.disposalMethod == AnimatedDrawableFrameInfo.DisposalMethod.DISPOSE_TO_PREVIOUS) {
                previous?.recycle(); previous = canvasBitmap.copy(Bitmap.Config.ARGB_8888, false)
            }
            if (info.blendOperation == AnimatedDrawableFrameInfo.BlendOperation.NO_BLEND) canvas.drawRect(rect, clear)
            val frame = image.getFrame(index)
            val frameBitmap = Bitmap.createBitmap(max(1, info.width), max(1, info.height), Bitmap.Config.ARGB_8888)
            try {
                frame.renderFrame(info.width, info.height, frameBitmap)
                canvas.drawBitmap(frameBitmap, info.xOffset.toFloat(), info.yOffset.toFloat(), null)
            } finally {
                frameBitmap.recycle(); frame.dispose()
            }
            // Disposal applies before the next frame is drawn, after this one has been shown.
            pendingDispose = when (info.disposalMethod) {
                AnimatedDrawableFrameInfo.DisposalMethod.DISPOSE_TO_BACKGROUND -> { { canvas.drawRect(rect, clear) } }
                AnimatedDrawableFrameInfo.DisposalMethod.DISPOSE_TO_PREVIOUS -> { { previous?.let { canvas.drawColor(0, PorterDuff.Mode.CLEAR); canvas.drawBitmap(it, 0f, 0f, null) } } }
                else -> null
            }
            return canvasBitmap
        }

        override fun close() {
            canvasBitmap.recycle(); previous?.recycle(); image.dispose()
        }
    }

    /**
     * A video section on a grid of 30 frames a second, of which only the frames asked for are decoded. They come
     * pre-scaled (fitted inside 512 px) from the platform decoder, which also applies the clip's rotation metadata.
     * The size comes from the first decoded frame, not from the width/height metadata, so a phone clip recorded
     * upright (stored sideways, rotation 90) or a file with wrong metadata is never stretched. A clip whose first
     * frame can't be decoded fails here, in the constructor, which the caller reports as "can't read".
     *
     * With [keepFrames] the first [MAX_KEPT] decoded frames stay in memory (≤1 MB each) so later passes mostly
     * re-compress instead of seeking through the video again; on low-RAM phones, or if memory runs out, it falls back
     * to decoding each frame every pass.
     */
    private class VideoSource(context: android.content.Context, uri: android.net.Uri, private val startMs: Long,
                              lengthMs: Long, keepFrames: Boolean, private val cancelled: () -> Boolean,
                              private val progress: (Int, Int) -> Unit) : FrameSource {
        private val retriever = android.media.MediaMetadataRetriever()
        override val count = VideoStickerMath.frameCount(lengthMs, VideoStickerMath.GRID_FPS)
        val firstStep = VideoStickerMath.firstStep(lengthMs)
        private val firstPass = (count + firstStep - 1) / firstStep
        private var read = 1 // the first frame is read below
        private var keptCount = 0
        override val width: Int
        override val height: Int
        private var kept: Array<Bitmap?>? = if (keepFrames) arrayOfNulls(count) else null
        private var last: Bitmap? = null
        private var lastIsKept = false

        init {
            try {
                retriever.setDataSource(context, uri)
                val first = checkNotNull(fetch(0)) { "no decodable frame" }
                width = first.width; height = first.height
                remember(0, first)
            } catch (t: Throwable) {
                runCatching { retriever.release() }
                throw t
            }
        }

        private fun fetch(index: Int): Bitmap? = retriever.getScaledFrameAtTime(
            (startMs + offset(index)) * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST,
            StickerRules.PIXELS, StickerRules.PIXELS)

        private fun offset(index: Int) = VideoStickerMath.frameOffsetMs(index, VideoStickerMath.GRID_FPS)
        override fun duration(index: Int) = (offset(index + 1) - offset(index)).toInt()
        override fun reset() {}
        override fun render(index: Int): Bitmap {
            if (cancelled()) throw StoppedException()
            kept?.get(index)?.let { return it }
            val frame = try {
                fetch(index)
            } catch (_: OutOfMemoryError) {
                dropKept()
                fetch(index)
            } catch (_: RuntimeException) {
                null // a damaged stretch of the file: repeat the frame before it rather than fail the whole clip
            } ?: last ?: Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            if (frame !== last && !lastIsKept) last?.recycle()
            remember(index, frame)
            read = min(read + 1, firstPass)
            progress(read, firstPass)
            return frame
        }

        private fun remember(index: Int, frame: Bitmap) {
            val again = frame === last && lastIsKept // a damaged stretch repeats a frame that is already held
            val keep = kept?.takeIf { again || keptCount < MAX_KEPT }
            if (keep != null) {
                keep[index] = frame
                if (!again) keptCount++
            }
            last = frame
            lastIsKept = keep != null
        }

        /** Memory ran short: stop holding frames (all but the newest) and decode per pass from here on. */
        private fun dropKept() {
            kept?.forEach { if (it !== last) it?.recycle() }
            kept = null
            lastIsKept = false
        }

        override fun close() {
            kept?.forEach { it?.recycle() } // recycling the same bitmap twice is harmless
            last?.recycle()
            runCatching { retriever.release() }
        }

        companion object { const val MAX_KEPT = 50 }
    }

    /** The pictures of a WebM, colours and transparency put together. They can only be decoded in order. */
    private class WebmSource(private val video: WebmVideo, file: ByteArray, decoder: String,
                             private val cancelled: () -> Boolean) : FrameSource {
        override val width = video.width
        override val height = video.height
        override val count = video.frames.size
        private val pixels = IntArray(width * height)
        private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private val paint = YuvToArgb(video.matrix, video.fullRange)
        private val colors = Vp9Decoder(decoder, file, video.frames.map { it.color }, width, height)
        private val alphas = if (!video.seeThrough) null else try {
            Vp9Decoder(decoder, file, video.frames.map { checkNotNull(it.alpha) }, width, height)
        } catch (e: Exception) {
            colors.close()
            throw e
        }

        override fun duration(index: Int) = video.durations[index]

        override fun reset() {
            colors.restart()
            alphas?.restart()
        }

        override fun render(index: Int): Bitmap {
            if (cancelled()) throw StoppedException()
            val (y, u, v) = colors.picture(index, 3)
            paint.convert(width, height, y, u, v, alphas?.picture(index, 1)?.single(), pixels)
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
            return bitmap
        }

        override fun close() {
            colors.close()
            alphas?.close()
            bitmap.recycle()
        }
    }

    /** Lottie rendered straight at 512 px. The fine grid lets the search pick 15, 12, 10… even frames a second. */
    private class LottieSource(composition: LottieComposition) : FrameSource {
        override val width = StickerRules.PIXELS
        override val height = StickerRules.PIXELS
        private val durationMs = composition.duration.toInt().coerceIn(200, StickerRules.MAX_ANIMATION_MS)
        override val count = max(2, ceil(durationMs / 1000.0 * FPS).toInt())
        private val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(bitmap)
        private val drawable = LottieDrawable().apply {
            setComposition(composition)
            val bounds = composition.bounds
            val s = min(width / bounds.width().toFloat(), height / bounds.height().toFloat())
            val w = (bounds.width() * s).toInt(); val h = (bounds.height() * s).toInt()
            setBounds((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        }

        private fun startMs(index: Int) = index * durationMs / count
        override fun duration(index: Int) = startMs(index + 1) - startMs(index)
        override fun reset() {}
        override fun render(index: Int): Bitmap {
            bitmap.eraseColor(0)
            drawable.progress = index / count.toFloat()
            drawable.draw(canvas)
            return bitmap
        }
        override fun close() { bitmap.recycle() }

        companion object { const val FPS = 60 }
    }
}
