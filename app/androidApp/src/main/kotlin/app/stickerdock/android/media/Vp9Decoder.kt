package app.stickerdock.android.media

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import app.stickerdock.core.ByteSpan
import app.stickerdock.core.YuvPlane

/**
 * Decodes one run of VP9 pictures in order, a picture at a time. A see-through video needs two of these side by side:
 * one for the colours, one for the transparency ([app.stickerdock.core.WebmVideo]).
 */
internal class Vp9Decoder(codecName: String, private val file: ByteArray, private val packets: List<ByteSpan>,
                          private val width: Int, private val height: Int) : AutoCloseable {
    private val codec = MediaCodec.createByCodecName(codecName)
    private val info = MediaCodec.BufferInfo()
    private var fed = 0
    private var ended = false
    private var next = 0
    private val buffers = arrayOfNulls<ByteArray>(3)

    init {
        try {
            val format = MediaFormat.createVideoFormat(MIME, width, height)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, COLOR_FormatYUV420Flexible)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, packets.maxOf { it.size })
            codec.configure(format, null, null, 0)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    /** Back to the first picture. */
    fun restart() {
        if (fed == 0) return
        codec.flush()
        fed = 0; next = 0; ended = false
    }

    /**
     * Picture [index] as [planes] planes (1 is brightness only). It must lie after the last one asked for; those in
     * between are decoded and dropped. The bytes are valid until the next call. Throws when the decoder can't do it.
     */
    fun picture(index: Int, planes: Int): List<YuvPlane> {
        check(index >= next) { "pictures only go forward" }
        while (true) {
            val out = nextOutput()
            try {
                // Every packet gives exactly one picture. A decoder that says otherwise would pair the wrong ones.
                check(info.presentationTimeUs == next * STEP_US) { "a picture is missing" }
                if (next++ == index) return checkNotNull(codec.getOutputImage(out)) { "no picture" }.use { copy(it, planes) }
            } finally {
                codec.releaseOutputBuffer(out, false)
            }
        }
    }

    private fun nextOutput(): Int {
        val deadline = System.nanoTime() + PATIENCE_NS
        while (System.nanoTime() < deadline) {
            feed()
            val out = codec.dequeueOutputBuffer(info, WAIT_US)
            if (out < 0) continue   // nothing yet, or the format was announced; the picture itself carries its layout
            if (info.size > 0) return out
            codec.releaseOutputBuffer(out, false)
            check(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) { "ended early" }
        }
        error("the decoder doesn't answer")
    }

    private fun feed() {
        while (!ended) {
            val slot = codec.dequeueInputBuffer(0)
            if (slot < 0) return
            if (fed == packets.size) {
                codec.queueInputBuffer(slot, 0, 0, fed * STEP_US, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                ended = true
                return
            }
            val packet = packets[fed]
            checkNotNull(codec.getInputBuffer(slot)).apply { clear(); put(file, packet.start, packet.size) }
            codec.queueInputBuffer(slot, 0, packet.size, fed * STEP_US, 0)
            fed++
        }
    }

    private fun copy(image: Image, planes: Int): List<YuvPlane> {
        val crop = image.cropRect
        check(crop.width() == width && crop.height() == height) { "size changed" }
        return image.planes.take(planes).mapIndexed { i, plane ->
            val half = if (i == 0) 0 else 1
            val data = plane.buffer.duplicate().apply { rewind() }
            val bytes = buffers[i]?.takeIf { it.size >= data.remaining() } ?: ByteArray(data.remaining()).also { buffers[i] = it }
            data.get(bytes, 0, data.remaining())
            YuvPlane(bytes, plane.rowStride, plane.pixelStride,
                (crop.top shr half) * plane.rowStride + (crop.left shr half) * plane.pixelStride)
        }
    }

    override fun close() = codec.release()

    companion object {
        private const val MIME = MediaFormat.MIMETYPE_VIDEO_VP9
        private const val STEP_US = 33_333L
        private const val WAIT_US = 10_000L
        /** For one picture. A decoder that hangs must not hold up an import of a hundred stickers for long. */
        private const val PATIENCE_NS = 3_000_000_000L

        /**
         * This phone's VP9 decoders, Android's own software one first: stickers are small, it takes any size, it can
         * run twice at once, and it hands out plain pictures. The chip's decoder is the second try.
         */
        val names: List<String> by lazy {
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                    .filter { c -> !c.isEncoder && c.supportedTypes.any { it.equals(MIME, ignoreCase = true) } }
                    .sortedBy { c ->
                        val software = if (Build.VERSION.SDK_INT >= 29) c.isSoftwareOnly else c.name.startsWith("OMX.google.")
                        if (software) 0 else 1
                    }.map { it.name }.distinct().take(2)
            }.getOrDefault(emptyList())
        }
    }
}
