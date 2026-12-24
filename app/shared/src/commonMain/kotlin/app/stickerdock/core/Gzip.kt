package app.stickerdock.core

/** Opens a gzip file (Telegram's `.tgs`) with the platform's raw inflate, which has to be told the unpacked size. */
object Gzip {
    fun isGzip(b: ByteArray) = b.size > HEADER + TRAILER && u8(b, 0) == 0x1f && u8(b, 1) == 0x8b && u8(b, 2) == 8

    /** Null when it isn't a whole gzip file or unpacks to more than [max] bytes. [inflate] throws on damaged data. */
    fun unpack(b: ByteArray, max: Int, inflate: (packed: ByteArray, size: Int) -> ByteArray): ByteArray? {
        if (!isGzip(b)) return null
        val flags = u8(b, 3)
        val end = b.size - TRAILER
        var at = HEADER
        if (flags and EXTRA != 0) at += 2 + (if (at + 1 < end) u8(b, at) or (u8(b, at + 1) shl 8) else return null)
        repeat((flags and NAME).countOneBits() + (flags and COMMENT).countOneBits()) {
            while (at < end && b[at] != 0.toByte()) at++
            at++
        }
        if (flags and HEADER_CHECK != 0) at += 2
        if (at >= end) return null
        // The unpacked size is the last thing in the file, lowest byte first.
        val size = (0..3).fold(0L) { sum, i -> sum or (u8(b, b.size - 4 + i).toLong() shl (8 * i)) }
        if (size !in 1..max.toLong()) return null
        return inflate(b.copyOfRange(at, end), size.toInt())
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xff

    private const val HEADER = 10
    private const val TRAILER = 8
    private const val HEADER_CHECK = 2
    private const val EXTRA = 4
    private const val NAME = 8
    private const val COMMENT = 16
}
