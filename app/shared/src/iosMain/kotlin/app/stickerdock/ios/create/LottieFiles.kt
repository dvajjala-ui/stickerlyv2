package app.stickerdock.ios.create

import app.stickerdock.core.Gzip
import app.stickerdock.core.LottieJson
import app.stickerdock.ios.zip.ArraySource
import app.stickerdock.ios.zip.ZipReader
import app.stickerdock.ios.zip.ZlibInflater

/** The two files a drawn sticker comes in: Telegram's `.tgs` (gzip) and WhatsApp's `.was` (a ZIP). */
internal object LottieFiles {
    fun isOne(bytes: ByteArray) = Gzip.isGzip(bytes) || isZip(bytes)

    /** The drawing inside, or null when there is none. Throws when the file is damaged. */
    fun json(bytes: ByteArray): String? {
        if (Gzip.isGzip(bytes)) return Gzip.unpack(bytes, LottieJson.MAX_BYTES, ZlibInflater::inflate)?.decodeToString()
        if (!isZip(bytes)) return null
        val zip = ZipReader(ArraySource(bytes), ZlibInflater)
        return zip.entries.firstOrNull { !it.isDirectory && it.name.endsWith("animation.json") }
            ?.let { zip.read(it, LottieJson.MAX_BYTES).decodeToString() }
    }

    private fun isZip(b: ByteArray) = b.size > 4 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() && b[2] == 3.toByte() && b[3] == 4.toByte()
}
