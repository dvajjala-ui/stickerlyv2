package app.stickerdock.android.media

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import app.stickerdock.core.WebmInfo
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.ReadySticker
import java.io.File

/** Stickers from Telegram → WhatsApp stickers, with the converters the other imports and the creator use. */
object OutsideStickers {
    fun make(context: Context, bytes: ByteArray, format: OutsideSticker): ReadySticker? {
        val sticker = when (format) {
            OutsideSticker.STILL -> return (StickerNormalizer.normalize(bytes) as? Normalized.Ok)?.let { ReadySticker(it.bytes, it.dhash) }
            OutsideSticker.LOTTIE -> AnimatedReencoder.fromTelegramLottie(bytes)
            OutsideSticker.VIDEO -> video(context, bytes)
        } ?: return null
        return ReadySticker(sticker, StickerNormalizer.dhash(sticker))
    }

    /**
     * Android's video decoders give the colours of a WebM but not its transparency (that is a second picture stored
     * beside each frame). A see-through sticker would come out on a solid box, so it is left out; one without
     * transparency loses nothing.
     */
    private fun video(context: Context, bytes: ByteArray): ByteArray? {
        if (WebmInfo.hasAlpha(bytes) != false) return null
        val file = File.createTempFile("telegram", ".webm", context.cacheDir)
        try {
            file.writeBytes(bytes)
            val retriever = MediaMetadataRetriever()
            val length = try {
                retriever.setDataSource(file.path)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } catch (_: RuntimeException) {
                null
            } finally {
                runCatching { retriever.release() }
            } ?: return null
            val made = AnimatedReencoder.fromVideo(context, Uri.fromFile(file), startMs = 0, lengthMs = length)
            return (made as? AnimatedReencoder.VideoResult.Success)?.bytes
        } finally {
            file.delete()
        }
    }
}
