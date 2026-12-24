package app.stickerdock.core

/** The one thing asked of a WebM file here: does it say its picture is see-through? */
object WebmInfo {
    private const val ALPHA_MODE = 0x53C0L
    /** Segment, Tracks, TrackEntry and Video: the elements AlphaMode lies in, outermost first. */
    private val path = longArrayOf(0x18538067L, 0x1654AE6BL, 0xAEL, 0xE0L)

    /**
     * True when a track carries transparency (`AlphaMode` 1: the see-through part is a second picture beside each
     * frame, see [WebmVideo]), false when none does, null when this is no readable WebM.
     */
    fun hasAlpha(bytes: ByteArray): Boolean? {
        val header = Ebml.element(bytes, 0) ?: return null
        if (header.id != Ebml.HEADER || header.end == null) return null
        return scan(bytes, header.end, bytes.size)
    }

    /** Goes only down [path], [depth] steps so far: a file made to nest the same element without end leads nowhere. */
    private fun scan(bytes: ByteArray, from: Int, to: Int, depth: Int = 0): Boolean? {
        var at = from
        var found: Boolean? = null
        while (at < to) {
            val e = Ebml.element(bytes, at) ?: return found
            val end = minOf(e.end ?: to, to)   // no size given: it runs to the end of what it is in
            if (depth == path.size) {
                if (e.id == ALPHA_MODE && (e.start until end).any { bytes[it].toInt() != 0 }) return true
            } else if (e.id == path[depth]) {
                val inner = scan(bytes, e.start, end, depth + 1)
                if (inner == true) return true
                if (inner == false || depth == path.size - 1) found = false
            }
            at = end
        }
        return found
    }
}

/** EBML, the element format WebM files are made of. Never reads outside the array it is given. */
internal object Ebml {
    const val HEADER = 0x1A45DFA3L

    /** [end] is null when the element gives no size. It can lie past the end of the file or of what the element is in. */
    class Element(val id: Long, val start: Int, val end: Int?)

    fun element(b: ByteArray, at: Int): Element? {
        val (id, afterId) = number(b, at, max = 4, keepMarker = true) ?: return null
        val (size, start) = number(b, afterId, max = 8, keepMarker = false) ?: return null
        val length = start - afterId
        val unknown = size == (1L shl (7 * length)) - 1
        if (!unknown && size > Int.MAX_VALUE - start) return Element(id, start, Int.MAX_VALUE)
        return Element(id, start, if (unknown) null else start + size.toInt())
    }

    /** An EBML number at [at] and the place after it; the first byte's leading zeros say how long it is. */
    fun number(b: ByteArray, at: Int, max: Int, keepMarker: Boolean): Pair<Long, Int>? {
        if (at !in b.indices) return null
        val first = b[at].toInt() and 0xff
        val length = first.countLeadingZeroBits() - 24 + 1
        if (length > max || at + length > b.size) return null
        var value = (if (keepMarker) first else first and (0xff shr length)).toLong()
        for (i in 1 until length) value = (value shl 8) or (b[at + i].toLong() and 0xff)
        return value to at + length
    }

    /** An unsigned value of up to 7 bytes; null when it is longer, so a sum or product can't surprise anyone. */
    fun unsigned(b: ByteArray, from: Int, to: Int): Long? {
        if (from < 0 || to > b.size || to - from !in 0..7) return null
        var value = 0L
        for (i in from until to) value = (value shl 8) or (b[i].toLong() and 0xff)
        return value
    }
}
