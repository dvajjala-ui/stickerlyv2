package app.stickerdock.ios.create

import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.create.CreateText
import app.stickerdock.create.LottieDrawing
import app.stickerdock.create.PhotoCreatorScreen
import app.stickerdock.create.StickerFit
import app.stickerdock.create.StickerMaking
import app.stickerdock.create.StickerWork
import app.stickerdock.create.VideoCreatorScreen
import app.stickerdock.ios.Presenter
import app.stickerdock.ios.imports.StickerCheck
import app.stickerdock.ios.toNSData
import app.stickerdock.ui.StickerDockTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIViewController

/**
 * Making stickers on iPhone. [photo], [video] and [text] open a full-screen creator and call their `onDone` on the main
 * thread with a finished sticker (checked against WhatsApp's limits) and its caption, after the creator has closed;
 * leaving calls nothing. Everything happens on the phone. Call them on the main thread.
 */
internal object StickerCreator {
    fun photo(presenter: Presenter, onDone: (ByteArray, String) -> Unit) = ready(presenter) {
        MediaPick.photo(presenter) { picked ->
            open(presenter, onDone) { tools, done, close -> PhotoCreatorScreen(tools, { MediaPick.loadPhoto(picked) }, done, close) }
        }
    }

    fun video(presenter: Presenter, onDone: (ByteArray, String) -> Unit) = ready(presenter) {
        MediaPick.moving(presenter) { picked ->
            open(presenter, onDone) { tools, done, close -> VideoCreatorScreen(tools, { MediaPick.loadClip(picked) }, done, close) }
        }
    }

    fun text(presenter: Presenter, onDone: (ByteArray, String) -> Unit) = ready(presenter) {
        open(presenter, onDone) { tools, done, close -> PhotoCreatorScreen(tools, load = null, done, close) }
    }

    /**
     * JPEG, PNG, HEIC, GIF or WebP bytes, or a drawn sticker ([LottieFiles]), as a sticker WhatsApp accepts, fitted on a
     * clear 512 × 512 canvas; what moves stays moving. Null when it isn't a picture, can't be made small enough, or there is no encoder.
     * Bytes that already are a valid sticker come back unchanged.
     */
    suspend fun toSticker(bytes: ByteArray): ByteArray? {
        if (bytes.isEmpty() || bytes.size > StickerCheck.MAX_INPUT_BYTES) return null
        Webp.inspect(bytes)?.let { info ->
            val kind = if (info.animated) StickerKind.ANIMATED else StickerKind.STATIC
            if (StickerRules.problem(kind, info, bytes.size) == null) return bytes
        }
        if (WebpEncoders.current == null) return null
        return withContext(StickerWork) {
            try {
                convert(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null // a damaged file or no encoder: the importer says it was skipped
            }
        }
    }

    private fun convert(bytes: ByteArray): ByteArray? {
        val tools = IosTools()
        if (LottieFiles.isOne(bytes)) return LottieFiles.json(bytes)?.let { LottieDrawing.sticker(tools, it) }
        val data = bytes.toNSData()
        val animation = AnimatedPicture.open(data)
        if (animation != null) {
            val made = try {
                StickerMaking.animation(tools, animation.durations) { animation.frame(it, StickerRules.PIXELS) }
            } finally {
                animation.close()
            }
            if (made is StickerFit.Moving.Made) return made.bytes
            // Nothing moves in it, or it can't be shrunk: its first picture as a still, as on Android.
        }
        return Pictures.open(data)?.let { StickerMaking.still(tools, it.image) }
    }

    /** With no encoder nothing could be saved, so that is said before anyone picks a photo. */
    private fun ready(presenter: Presenter, start: () -> Unit) {
        if (WebpEncoders.current != null) start()
        else presenter.alert("Can't make stickers", CreateText.NO_ENCODER, "OK") {}
    }

    private fun open(presenter: Presenter, onDone: (ByteArray, String) -> Unit,
                     screen: @Composable (IosTools, done: (ByteArray, String) -> Unit, close: () -> Unit) -> Unit) {
        val tools = IosTools()
        var shown: UIViewController? = null
        var left = false
        fun leave(then: () -> Unit) {
            if (left) return // two taps, or a save that finishes while the screen is closing
            left = true
            shown?.dismissViewControllerAnimated(true) { shown = null; then() }
        }
        val controller = ComposeUIViewController {
            StickerDockTheme { screen(tools, { sticker, caption -> leave { onDone(sticker, caption) } }, { leave {} }) }
        }
        controller.modalPresentationStyle = UIModalPresentationFullScreen
        shown = controller
        presenter.show(controller)
    }
}
