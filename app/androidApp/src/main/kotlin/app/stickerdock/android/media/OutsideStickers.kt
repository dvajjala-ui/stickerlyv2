package app.stickerdock.android.media

import android.content.Context
import android.net.Uri
import app.stickerdock.core.WebmInfo
import app.stickerdock.core.WebmVideo
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.ReadySticker
import java.io.File

/** Sticker files from elsewhere (as in a saved Telegram pack) → WhatsApp stickers, with the converters the other imports and the creator use. */
object OutsideStickers {
    /** Null when this file can't become a sticker on this phone, or when [cancelled] turned true on the way. */
    fun make(context: Context, bytes: ByteArray, format: OutsideSticker, cancelled: () -> Boolean = { false }): ReadySticker? {
        val sticker = when (format) {
            OutsideSticker.STILL -> return (StickerNormalizer.normalize(bytes) as? Normalized.Ok)?.let { ReadySticker(it.bytes, it.dhash) }
            OutsideSticker.LOTTIE -> AnimatedReencoder.fromTelegramLottie(bytes)
            OutsideSticker.VIDEO -> video(context, bytes, cancelled)
        } ?: return null
        return ReadySticker(sticker, StickerNormalizer.dhash(sticker))
    }

    /**
     * Android's own video reader gives the colours of a WebM but not its transparency (a second picture stored beside
     * each frame), so a see-through video goes through [WebmVideo] and two decoders. If that fails the sticker is left
     * out: without its transparency it would sit on a solid box.
     */
    private fun video(context: Context, bytes: ByteArray, cancelled: () -> Boolean): ByteArray? {
        val video = WebmVideo.read(bytes)
        if (video?.seeThrough != true) {
            // Transparency that is announced but can't be read is not the same as none.
            if (video == null && WebmInfo.hasAlpha(bytes) != false) return null
            solid(context, bytes, video?.durationMs?.toLong(), cancelled)?.let { return it }
        }
        return if (video == null || cancelled()) null else AnimatedReencoder.fromWebm(video, bytes, cancelled = cancelled)
    }

    /** [length] comes from the pictures: the one written in the file is sometimes false (0 s, to get past Telegram's 3 s). */
    private fun solid(context: Context, bytes: ByteArray, length: Long?, cancelled: () -> Boolean): ByteArray? {
        // The video converter stops at 5 s; a longer one keeps its length through the other way.
        if (length != null && length > VideoStickerMath.MAX_CLIP_MS) return null
        val file = File.createTempFile("telegram", ".webm", context.cacheDir)
        try {
            file.writeBytes(bytes)
            val made = AnimatedReencoder.fromVideo(context, Uri.fromFile(file), startMs = 0,
                lengthMs = length ?: writtenLength(file) ?: return null, cancelled = cancelled)
            return (made as? AnimatedReencoder.VideoResult.Success)?.bytes
        } finally {
            file.delete()
        }
    }

    private fun writtenLength(file: File): Long? {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
