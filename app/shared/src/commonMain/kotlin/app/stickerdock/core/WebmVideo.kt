package app.stickerdock.core

/** Bytes [start] until [end] of the file; the pictures are not copied. */
class ByteSpan(val start: Int, val end: Int) { val size get() = end - start }

/** One picture: its colours, and for a see-through video the VP9 picture whose brightness says how solid each pixel is. */
class WebmFrame(val timeMs: Int, val color: ByteSpan, val alpha: ByteSpan?)

/**
 * The VP9 pictures of a short WebM. Android's own reader gives the colours but not the transparency, which lies beside
 * each picture as a second, separately decoded one (`BlockAdditional`, number 1).
 *
 * The file comes from a stranger: sizes, picture count and length are limited, and nothing in it is believed that the
 * pictures themselves don't show (video stickers often carry a false duration, so the length comes from the frames).
 */
class WebmVideo private constructor(val width: Int, val height: Int, val matrix: YuvMatrix, val fullRange: Boolean,
                                    val frames: List<WebmFrame>) {
    /** Every picture has its see-through part. */
    val seeThrough = frames.all { it.alpha != null }
    val durations: List<Int> = durations(frames.map { it.timeMs })
    val durationMs = durations.sum()

    companion object {
        const val MAX_SIDE = 1920
        /** 10 s (WhatsApp's limit) at 60 pictures a second. */
        const val MAX_FRAMES = 600
        private const val MAX_FRAME_MS = 1_000

        private const val SEGMENT = 0x18538067L
        private const val INFO = 0x1549A966L
        private const val TIMESTAMP_SCALE = 0x2AD7B1L
        private const val TRACKS = 0x1654AE6BL
        private const val TRACK = 0xAEL
        private const val TRACK_NUMBER = 0xD7L
        private const val CODEC = 0x86L
        private const val ENCODINGS = 0x6D80L
        private const val VIDEO = 0xE0L
        private const val ALPHA_MODE = 0x53C0L
        private const val CLUSTER = 0x1F43B675L
        private const val CLUSTER_TIME = 0xE7L
        private const val SIMPLE_BLOCK = 0xA3L
        private const val BLOCK_GROUP = 0xA0L
        private const val BLOCK = 0xA1L
        private const val ADDITIONS = 0x75A1L
        private const val ADDITION = 0xA6L
        private const val ADDITION_ID = 0xEEL
        private const val ADDITIONAL = 0xA5L

        /**
         * The video in [bytes], or null when it isn't a VP9 WebM this app can use: damaged from the start, too big, or
         * transparent with the transparency missing for some pictures. A file cut short gives the pictures it has.
         */
        fun read(bytes: ByteArray): WebmVideo? = Reader(bytes).read()

        /** How long each picture stays; the last one as long as the one before it. */
        internal fun durations(times: List<Int>): List<Int> {
            val gaps = times.zipWithNext { a, b -> (b - a).coerceIn(StickerRules.MIN_FRAME_MS, MAX_FRAME_MS) }
            return gaps + (gaps.lastOrNull() ?: 100)
        }

        private class Track(val number: Long, val alpha: Boolean)

        private class Reader(private val b: ByteArray) {
            private var track: Track? = null
            private var scale = 1_000_000L
            private var clusterTime = 0L
            private var firstTime: Double? = null
            private var full = false
            private val frames = mutableListOf<WebmFrame>()

            fun read(): WebmVideo? {
                val header = Ebml.element(b, 0) ?: return null
                if (header.id != Ebml.HEADER || header.end == null) return null
                walk(header.end)
                // An edited part can claim a byte of the next one, which then goes unseen: start at the tracks themselves.
                if (track == null) searchTracks()
                if (frames.isEmpty()) return null
                val first = Vp9Header.read(b, frames[0].color) ?: return null
                if (frames.any { !goodSize(it.color, first) }) return null
                val alpha = track?.alpha == true && frames.any { it.alpha != null }
                if (alpha) {
                    if (Vp9Header.read(b, frames[0].alpha ?: return null) == null) return null
                    if (frames.any { it.alpha == null || !goodSize(it.alpha, first) }) return null
                }
                return WebmVideo(first.width, first.height, first.matrix, first.fullRange,
                    if (alpha) frames else frames.map { WebmFrame(it.timeMs, it.color, null) })
            }

            /** Every key picture must be as big as the first one: the decoder takes the size from there, not from the file. */
            private fun goodSize(span: ByteSpan, first: Vp9Header): Boolean {
                if (!Vp9Header.isKey(b, span)) return true
                val h = Vp9Header.read(b, span) ?: return false
                return h.width == first.width && h.height == first.height
            }

            /** Segment and clusters are stepped into, not over, so a wrong or missing size on them does no harm. */
            private fun walk(from: Int) {
                var at = from
                while (at < b.size && !full) {
                    val e = Ebml.element(b, at)
                    if (e == null) { at = nextPart(at + 1); continue }
                    if (e.id == SEGMENT || e.id == CLUSTER) { at = e.start; continue }
                    val end = e.end
                    // Cut short, or a false size: what came before still counts, and perhaps what comes after.
                    if (end == null || end > b.size) { at = nextPart(e.start); continue }
                    when (e.id) {
                        INFO -> children(e.start, end) { id, s, t -> if (id == TIMESTAMP_SCALE) Ebml.unsigned(b, s, t)?.let { scale = it } }
                        TRACKS -> children(e.start, end) { id, s, t -> if (id == TRACK && track == null) track = track(s, t) }
                        CLUSTER_TIME -> clusterTime = Ebml.unsigned(b, e.start, end) ?: return
                        SIMPLE_BLOCK -> block(e.start, end, null)
                        BLOCK_GROUP -> group(e.start, end)
                    }
                    at = end
                }
            }

            /** The same four bytes also stand in the index at the top, so the first few places are tried. */
            private fun searchTracks() {
                var at = nextPart(0, TRACKS)
                repeat(8) {
                    val end = Ebml.element(b, at)?.end ?: return
                    if (end <= b.size) children(at, end) { _, s, t -> children(s, t) { id, from, to -> if (id == TRACK && track == null) track = track(from, to) } }
                    if (track != null) { full = false; walk(end); return }
                    at = nextPart(at + 1, TRACKS)
                }
            }

            /** Edited files have stray bytes between their parts: the next place that starts a part worth reading. */
            private fun nextPart(from: Int, vararg wanted: Long = longArrayOf(TRACKS, CLUSTER, INFO)): Int {
                for (at in from..b.size - 4) {
                    if (b[at] != 0x16.toByte() && b[at] != 0x1F.toByte() && b[at] != 0x15.toByte()) continue
                    val id = Ebml.unsigned(b, at, at + 4)
                    if (id != null && id in wanted) return at
                }
                return b.size
            }

            private inline fun children(from: Int, to: Int, each: (id: Long, start: Int, end: Int) -> Unit) {
                var at = from
                while (at < to) {
                    val e = Ebml.element(b, at) ?: return
                    val end = e.end ?: return
                    if (end > to) return
                    each(e.id, e.start, end)
                    at = end
                }
            }

            private fun track(from: Int, to: Int): Track? {
                var number: Long? = null; var vp9 = false; var packed = false; var alpha = false
                children(from, to) { id, s, e ->
                    when (id) {
                        TRACK_NUMBER -> number = Ebml.unsigned(b, s, e)
                        CODEC -> vp9 = e - s < 32 && b.decodeToString(s, e).trimEnd('\u0000') == "V_VP9"
                        ENCODINGS -> packed = true
                        VIDEO -> children(s, e) { v, vs, ve -> if (v == ALPHA_MODE) alpha = Ebml.unsigned(b, vs, ve) == 1L }
                    }
                }
                return number?.takeIf { vp9 && !packed }?.let { Track(it, alpha) }
            }

            private fun group(from: Int, to: Int) {
                var start = -1; var end = -1
                var alpha: ByteSpan? = null
                children(from, to) { id, s, e ->
                    when (id) {
                        BLOCK -> { start = s; end = e }
                        ADDITIONS -> children(s, e) { more, ms, me -> if (more == ADDITION) addition(ms, me)?.let { alpha = it } }
                    }
                }
                if (start >= 0) block(start, end, alpha)
            }

            private fun addition(from: Int, to: Int): ByteSpan? {
                var number = 1L
                var data: ByteSpan? = null
                children(from, to) { id, s, e ->
                    when (id) {
                        ADDITION_ID -> number = Ebml.unsigned(b, s, e) ?: 0
                        ADDITIONAL -> if (e > s) data = ByteSpan(s, e)
                    }
                }
                return data.takeIf { number == 1L }
            }

            private fun block(from: Int, to: Int, alpha: ByteSpan?) {
                val (number, at) = Ebml.number(b, from, max = 8, keepMarker = false) ?: return
                if (number != track?.number || at + 3 >= to) return
                val relative = (b[at].toInt() shl 8) or (b[at + 1].toInt() and 0xff)
                if (b[at + 2].toInt() and 0x06 != 0) return   // several pictures in one block: not done for video
                val time = (clusterTime + relative) * (scale / 1e6)
                val zero = firstTime ?: time.also { firstTime = it }
                val ms = time - zero
                if (ms >= StickerRules.MAX_ANIMATION_MS || frames.size >= MAX_FRAMES) { full = true; return }
                frames += WebmFrame(ms.toInt().coerceAtLeast(0), ByteSpan(at + 3, to), alpha)
            }
        }
    }
}

/** What a VP9 key picture says about itself, read from its first bytes. */
internal class Vp9Header private constructor(val width: Int, val height: Int, val matrix: YuvMatrix, val fullRange: Boolean) {
    companion object {
        /** Profile 0 (8 bit, 4:2:0) is all that stickers use and all that every Android decoder plays. */
        private fun start(b: ByteArray, s: ByteSpan): Int? = b.getOrNull(s.start)?.toInt()?.and(0xff)?.takeIf { s.size > 0 && it shr 4 == 0b1000 }

        /** Not "show an earlier picture again" (bit 3) and not built on another picture (bit 2). */
        fun isKey(b: ByteArray, s: ByteSpan): Boolean = start(b, s)?.let { it and 0b1100 == 0 } == true

        /** Null when [s] doesn't start with a key picture of profile 0 and a size this app accepts. */
        fun read(b: ByteArray, s: ByteSpan): Vp9Header? {
            if (!isKey(b, s) || s.size < 10) return null
            var bit = s.start * 8L + 8
            fun bits(n: Int): Int {
                var v = 0
                repeat(n) { v = (v shl 1) or ((b[(bit shr 3).toInt()].toInt() shr (7 - (bit and 7).toInt())) and 1); bit++ }
                return v
            }
            if (bits(24) != 0x498342) return null
            val space = bits(3)
            if (space == 7) return null   // RGB, not possible in profile 0
            val fullRange = bits(1) == 1
            val width = bits(16) + 1; val height = bits(16) + 1
            if (width > WebmVideo.MAX_SIDE || height > WebmVideo.MAX_SIDE) return null
            return Vp9Header(width, height, if (space == 2) YuvMatrix.BT709 else YuvMatrix.BT601, fullRange)
        }
    }
}

/** How a video's brightness and two colour differences become red, green and blue. */
enum class YuvMatrix(internal val rv: Double, internal val gu: Double, internal val gv: Double, internal val bu: Double) {
    BT601(1.402, 0.344136, 0.714136, 1.772),
    BT709(1.5748, 0.187324, 0.468124, 1.8556),
}

/** One plane of a decoded picture as a decoder hands it out: rows [rowStride] bytes apart, values [pixelStride] apart. */
class YuvPlane(val bytes: ByteArray, val rowStride: Int, val pixelStride: Int, val offset: Int = 0) {
    internal fun at(x: Int, y: Int) = bytes[offset + y * rowStride + x * pixelStride].toInt() and 0xff
}

/** Turns decoded pictures into ARGB pixels (not premultiplied); integer sums, because it runs for every picture. */
class YuvToArgb(matrix: YuvMatrix, fullRange: Boolean) {
    private val chroma = if (fullRange) 1.0 else 255.0 / 224
    private val bright = IntArray(256) { if (fullRange) it shl 16 else ((it - 16) * 255.0 / 219 * 65536).toInt() }
    private val rv = table(matrix.rv); private val gu = table(matrix.gu)
    private val gv = table(matrix.gv); private val bu = table(matrix.bu)

    private fun table(k: Double) = IntArray(256) { ((it - 128) * k * chroma * 65536).toInt() }
    private fun channel(v: Int) = ((v + 32768) shr 16).coerceIn(0, 255)

    /** Fills [out] (width × height). [alpha] is the see-through picture's brightness, 0 to 255; without it all is solid. */
    fun convert(width: Int, height: Int, y: YuvPlane, u: YuvPlane, v: YuvPlane, alpha: YuvPlane?, out: IntArray) {
        var i = 0
        for (row in 0 until height) for (col in 0 until width) {
            val a = alpha?.at(col, row)?.let(::solidity) ?: 255
            out[i++] = if (a == 0) 0 else {
                val l = bright[y.at(col, row)]
                val cu = u.at(col shr 1, row shr 1); val cv = v.at(col shr 1, row shr 1)
                (a shl 24) or (channel(l + rv[cv]) shl 16) or (channel(l - gu[cu] - gv[cv]) shl 8) or channel(l + bu[cu])
            }
        }
    }

    /** Compression leaves nearly clear and nearly solid specks; they would be seen, and stored again in every picture. */
    private fun solidity(a: Int) = if (a <= NOISE) 0 else if (a >= 255 - NOISE) 255 else a

    private companion object { const val NOISE = 3 }
}
