package app.stickerdock.android.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import app.stickerdock.core.AnimatedWebpMuxer
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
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
 * transparent 512² canvas, encoded with Android's WebP encoder and muxed with their real durations. A budgeted
 * search (≤4 passes) picks quality / frame step so the result fits 500 KB.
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
        FrescoSource(image).use { encode(it, maxBytes) }
    }.getOrNull()

    private const val MAX_SOURCE_PIXELS = 2048L * 2048L

    /** WhatsApp `.was` (ZIP with animation/animation.json, Lottie) → sticker, or null. */
    fun fromWhatsAppLottie(input: ByteArray, maxBytes: Int = StickerRules.ANIMATED_MAX_BYTES): ByteArray? = runCatching {
        val json = lottieJson(input) ?: return null
        val result = LottieCompositionFactory.fromJsonStringSync(json, null)
        val composition = result.value ?: return null
        LottieSource(composition).use { encode(it, maxBytes) }
    }.getOrNull()

    /** Outcome of making an animated sticker from a video, so the creator can give a plain next step. */
    sealed interface VideoResult {
        /**
         * [fps] and [lengthMs] are what the size ladder ended on; [shortened] is true when it had to drop the end
         * of the chosen section. The creator turns these into a sentence ([VideoStickerMath.fitNote]).
         */
        class Success(val bytes: ByteArray, val fps: Int = VideoStickerMath.FPS, val lengthMs: Long = 0L,
                      val shortened: Boolean = false) : VideoResult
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
     * A section of a video → animated sticker at 10 fps, with an optional outlined caption on every frame.
     * [startMs]/[lengthMs] pick the section (up to 5 s); the size loop lowers quality, then frame rate (to 5 fps),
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

    private fun encode(source: FrameSource, maxBytes: Int, overlay: ((Canvas) -> Unit)? = null): ByteArray? {
        if (source.count < 2) return null
        var state = VideoStickerMath.firstEncode(source.count)
        repeat(6) {
            val pass = attempt(source, state.step, state.quality, state.frameCap, overlay) ?: return null
            val out = pass.bytes
            if (out.size <= maxBytes && StickerRules.problem(StickerKind.ANIMATED, Webp.inspect(out), out.size) == null) return out
            state = VideoStickerMath.nextEncode(state, out.size, maxBytes, pass.keptFrames) ?: return null
        }
        return null
    }

    /**
     * Video → animated sticker. Same size ladder as [encode], but it reports why it failed (unreadable,
     * no motion, or still too heavy at the lowest settings) so the creator can give a plain next step.
     */
    private fun encodeVideo(source: FrameSource, maxBytes: Int, overlay: ((Canvas) -> Unit)?): VideoResult {
        if (source.count < 2) return VideoResult.CantRead
        var state = VideoStickerMath.firstEncode(source.count, VideoStickerMath.VIDEO_MAX_FRAMES)
        var sawFrames = false
        repeat(VideoStickerMath.VIDEO_PASSES) {
            val pass = try {
                attempt(source, state.step, state.quality, state.frameCap, overlay, margin = VideoStickerMath.VIDEO_MARGIN)
            } catch (e: StoppedException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return if (sawFrames) VideoResult.NoMotion else VideoResult.CantRead
            sawFrames = true
            if (!pass.hasMotion) return VideoResult.NoMotion
            val out = pass.bytes
            if (out.size <= maxBytes && StickerRules.problem(StickerKind.ANIMATED, Webp.inspect(out), out.size) == null)
                return VideoResult.Success(out, VideoStickerMath.fpsFor(state.step), pass.durationMs.toLong(),
                    shortened = pass.keptFrames < VideoStickerMath.fullFrames(source.count, state.step))
            state = VideoStickerMath.nextEncode(state, out.size, maxBytes, pass.keptFrames, VideoStickerMath.VIDEO_MAX_STEP)
                ?: return VideoResult.TooHeavy
        }
        return VideoResult.TooHeavy
    }

    /** What one encode pass produced, plus what the size ladder needs to decide its next move. */
    private class Pass(val bytes: ByteArray, val keptFrames: Int, val hasMotion: Boolean, val durationMs: Int)

    /**
     * One pass: render every frame in order (compositing needs it), keep every [step]-th up to [frameCap]
     * kept frames, merge the time of skipped frames into the one before. Null only when fewer than two frames
     * survive or the muxer rejects the result.
     */
    private fun attempt(source: FrameSource, step: Int, quality: Int, frameCap: Int = Int.MAX_VALUE,
                        overlay: ((Canvas) -> Unit)? = null, margin: Int = 0): Pass? {
        val out512 = Bitmap.createBitmap(StickerRules.PIXELS, StickerRules.PIXELS, Bitmap.Config.ARGB_8888)
        val outCanvas = Canvas(out512)
        val place = VideoStickerMath.placement(source.width, source.height, margin)
        val dst = RectF(place.left, place.top, place.right, place.bottom)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val frames = mutableListOf<ByteArray>()
        val times = mutableListOf<Int>()
        var elapsed = 0
        try {
            source.reset()
            for (i in 0 until source.count) {
                val frame = source.render(i)
                val duration = source.duration(i)
                if (elapsed + duration > StickerRules.MAX_ANIMATION_MS) break
                if (i % step == 0) {
                    // Frame cap reached: this is a real clip-shortening trim, so drop this frame and every one
                    // after it rather than freezing the last frame by piling their durations onto it.
                    if (frames.size >= frameCap) break
                    outCanvas.drawColor(0, PorterDuff.Mode.CLEAR)
                    outCanvas.drawBitmap(frame, null, dst, filter)
                    overlay?.invoke(outCanvas)
                    val bytes = ByteArrayOutputStream()
                    check(out512.compress(LOSSY_WEBP, quality, bytes))
                    frames += bytes.toByteArray()
                    times += duration
                } else if (times.isNotEmpty()) {
                    // A frame skipped by decimation: fold its time into the last kept frame so timing is preserved.
                    times[times.lastIndex] += duration
                }
                elapsed += duration
            }
            if (frames.size < 2) return null
            // Identical encoded frames mean the section never moved: a still, not an animation.
            val hasMotion = frames.drop(1).any { !it.contentEquals(frames.first()) }
            val muxed = runCatching { AnimatedWebpMuxer.mux(frames, times) }.getOrNull() ?: return null
            return Pass(muxed, frames.size, hasMotion, times.sum())
        } finally {
            out512.recycle()
        }
    }

    private interface FrameSource : AutoCloseable {
        val width: Int
        val height: Int
        val count: Int
        fun duration(index: Int): Int
        fun reset()
        /** Full composited frame at native size; the bitmap is reused between calls. */
        fun render(index: Int): Bitmap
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
     * A video section sampled at 10 fps; frames are fetched pre-scaled (fitted inside 512 px) by the platform
     * decoder, which also applies the clip's rotation metadata. The size comes from the first decoded frame, not
     * from the width/height metadata, so a phone clip recorded upright (stored sideways, rotation 90) or a file
     * with wrong metadata is never stretched. A clip whose first frame can't be decoded fails here, in the
     * constructor, which the caller reports as "can't read".
     *
     * With [keepFrames] the decoded frames stay in memory (≤50 frames of ≤1 MB) so the size ladder's later passes
     * only re-compress instead of seeking through the video again; on low-RAM phones, or if memory runs out, it
     * falls back to decoding each frame every pass.
     */
    private class VideoSource(context: android.content.Context, uri: android.net.Uri, private val startMs: Long,
                              lengthMs: Long, keepFrames: Boolean, private val cancelled: () -> Boolean,
                              private val progress: (Int, Int) -> Unit) : FrameSource {
        private val retriever = android.media.MediaMetadataRetriever()
        override val count = VideoStickerMath.frameCount(lengthMs)
        override val width: Int
        override val height: Int
        private var kept: Array<Bitmap?>? = if (keepFrames) arrayOfNulls(count) else null
        private var last: Bitmap? = null

        init {
            try {
                retriever.setDataSource(context, uri)
                val first = checkNotNull(fetch(0)) { "no decodable frame" }
                width = first.width; height = first.height
                kept?.set(0, first)
                last = first
            } catch (t: Throwable) {
                runCatching { retriever.release() }
                throw t
            }
        }

        private fun fetch(index: Int): Bitmap? = retriever.getScaledFrameAtTime(
            (startMs + VideoStickerMath.frameOffsetMs(index)) * 1000L, android.media.MediaMetadataRetriever.OPTION_CLOSEST,
            StickerRules.PIXELS, StickerRules.PIXELS)

        override fun duration(index: Int) = VideoStickerMath.frameDurationMs()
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
            val keep = kept
            if (keep != null) keep[index] = frame
            else if (frame !== last) last?.recycle()
            last = frame
            progress(index + 1, count)
            return frame
        }

        /** Memory ran short: stop holding frames (all but the newest) and decode per pass from here on. */
        private fun dropKept() {
            kept?.forEach { if (it !== last) it?.recycle() }
            kept = null
        }

        override fun close() {
            kept?.forEach { it?.recycle() } // recycling the same bitmap twice is harmless
            last?.recycle()
            runCatching { retriever.release() }
        }
    }

    /** Lottie rendered straight at 512 px, sampled at 15 fps. */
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

        override fun duration(index: Int) = 1000 / FPS
        override fun reset() {}
        override fun render(index: Int): Bitmap {
            bitmap.eraseColor(0)
            drawable.progress = index / (count - 1).toFloat()
            drawable.draw(canvas)
            return bitmap
        }
        override fun close() { bitmap.recycle() }

        companion object { const val FPS = 15 }
    }
}
