package app.stickerdock.android.create

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import app.stickerdock.android.imports.readBounded
import app.stickerdock.android.media.StickerNormalizer

/**
 * The photo or video a creator was opened with. The picker's read grant normally ends when the app's process
 * does, so a creator restored after process death could no longer open its own picture (review A2). [keep] asks
 * for a grant that lasts, [release] gives it back when the creator closes so grants don't pile up (Android keeps
 * only a few hundred per app and silently drops the oldest — which could be the WhatsApp folder's).
 */
object PickedMedia {
    fun keep(context: Context, uri: Uri) {
        // Not every source offers a lasting grant (a share from another app doesn't); the ordinary one still works.
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun release(context: Context, uri: Uri) {
        runCatching { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    /** A picked picture, decoded — or the plain reason it can't be used ([log] is the short form for the event log). */
    sealed interface Image {
        class Ok(val bitmap: Bitmap) : Image
        class Failed(val message: String, val log: String) : Image
    }

    /**
     * Opens a picked picture for the photo creator without trusting it: the read is capped at 20 MB, the decode is
     * sampled down to [maxSide] (so a 100-megapixel photo costs a few MB, not hundreds), and a file that is empty,
     * not a picture, no longer readable or too much for this phone comes back as a sentence instead of a crash.
     * Nothing is ever written or deleted here.
     */
    fun readImage(context: Context, uri: Uri, maxSide: Int = 1024): Image = try {
        val resolver = context.contentResolver
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val stream = if (mime != null && !mime.startsWith("image/")) null else resolver.openInputStream(uri)
        when {
            mime != null && !mime.startsWith("image/") -> Image.Failed("That file isn't a picture. Choose a photo or an image.", "not an image ($mime)")
            stream == null -> Image.Failed(CANT_OPEN, "no stream")
            else -> {
                val bytes = stream.use { readBounded(it, StickerNormalizer.MAX_INPUT_BYTES) }
                when {
                    bytes == null -> Image.Failed("That picture is larger than 20 MB. Choose a smaller one.", "over 20 MB")
                    bytes.isEmpty() -> Image.Failed("That picture is empty. Choose another one.", "zero bytes")
                    else -> StickerNormalizer.decode(bytes, maxSide)?.let { Image.Ok(it) }
                        ?: Image.Failed("That picture couldn't be read. It may be damaged or in a format StickerDock doesn't know.", "undecodable")
                }
            }
        }
    } catch (_: SecurityException) {
        Image.Failed("StickerDock can't open that picture any more. Choose it again.", "access revoked")
    } catch (_: OutOfMemoryError) {
        Image.Failed("That picture is too big for this phone to open. Choose a smaller one.", "out of memory")
    } catch (e: Exception) {
        Image.Failed(CANT_OPEN, e.javaClass.simpleName)
    }

    private const val CANT_OPEN = "Couldn't open that picture. Choose another one."
}
