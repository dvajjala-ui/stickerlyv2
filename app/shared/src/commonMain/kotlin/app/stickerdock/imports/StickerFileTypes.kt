package app.stickerdock.imports

import app.stickerdock.host.OutsideSticker

fun extensionOf(name: String) = name.substringAfterLast('/').substringAfterLast('.', "").lowercase()

/** What the files in a picked ZIP are, by name. */
object StickerFileTypes {
    /** Pictures, and WhatsApp's own `.was`: everything both phones' picture converters read. */
    val images = setOf("webp", "png", "jpg", "jpeg", "heic", "heif", "gif", "was")
    /** Files that come along with stickers and aren't any. */
    private val notes = setOf("txt", "json", "html", "htm", "md", "nfo", "url", "ini", "db", "xml", "csv", "")

    /** How a sticker file is converted; null for files that aren't stickers this app reads. */
    fun format(path: String): OutsideSticker? = when (extensionOf(path)) {
        in images -> OutsideSticker.STILL   // moving pictures too: the normalizer looks inside
        "webm" -> OutsideSticker.VIDEO
        "tgs" -> OutsideSticker.LOTTIE
        else -> null
    }

    /** A file someone may take for a sticker (an MP4, say): it is counted as not brought in, never passed over in silence. */
    fun missed(path: String): Boolean = format(path) == null && extensionOf(path) !in notes
}
