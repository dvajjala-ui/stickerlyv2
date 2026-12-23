@file:OptIn(ExperimentalForeignApi::class)

package app.stickerdock.ios.create

import app.stickerdock.create.ClipLoad
import app.stickerdock.create.CreateText
import app.stickerdock.create.PhotoLoad
import app.stickerdock.create.StickerWork
import app.stickerdock.ios.Dirs
import app.stickerdock.ios.Presenter
import kotlin.coroutines.resume
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSItemProvider
import platform.Foundation.NSURL
import platform.Photos.PHAssetPlaybackStyleImageAnimated
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.darwin.NSObject

/** The system photo picker for the creators. It needs no permission: the app only gets what was chosen. Main thread only. */
internal object MediaPick {
    /** PHPickerViewController.delegate is weak, so the active one is kept here. */
    private var active: Delegate? = null

    /** One photo, any format. [onPicked] isn't called when the picker is closed without a choice. */
    fun photo(presenter: Presenter, onPicked: (NSItemProvider) -> Unit) = pick(presenter, PHPickerFilter.imagesFilter, onPicked)

    /** One video or moving picture. */
    fun moving(presenter: Presenter, onPicked: (NSItemProvider) -> Unit) = pick(presenter,
        PHPickerFilter.anyFilterMatchingSubfilters(listOf(PHPickerFilter.videosFilter, PHPickerFilter.playbackStyleFilter(PHAssetPlaybackStyleImageAnimated))),
        onPicked)

    private fun pick(presenter: Presenter, filter: PHPickerFilter, onPicked: (NSItemProvider) -> Unit) {
        val configuration = PHPickerConfiguration()
        configuration.selectionLimit = 1
        configuration.filter = filter
        // The file as it is in Photos: iOS would otherwise re-encode HEIC and HEVC first, which takes a while.
        configuration.preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        val picker = PHPickerViewController(configuration = configuration)
        val delegate = Delegate { provider ->
            active = null
            if (provider != null) onPicked(provider)
        }
        active = delegate
        picker.delegate = delegate
        presenter.show(picker)
    }

    private class Delegate(private val onPicked: (NSItemProvider?) -> Unit) : NSObject(), PHPickerViewControllerDelegateProtocol {
        private var done = false

        override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
            if (done) return // a second tap while the picker is closing
            done = true
            val provider = (didFinishPicking.firstOrNull() as? PHPickerResult)?.itemProvider
            // The creator opens once the picker is gone; iOS drops a screen shown while another is still leaving.
            picker.dismissViewControllerAnimated(true) { onPicked(provider) }
        }
    }

    suspend fun loadPhoto(provider: NSItemProvider): PhotoLoad {
        // A photo kept only in iCloud is downloaded here, so this can take a while or fail without a connection.
        val data = data(provider, "public.image") ?: return PhotoLoad.Failed(CANT_GET)
        return withContext(StickerWork) { Pictures.photo(data) }
    }

    suspend fun loadClip(provider: NSItemProvider): ClipLoad {
        val animated = ANIMATED_TYPES.firstOrNull { provider.hasItemConformingToTypeIdentifier(it) }
        if (animated != null) {
            val data = data(provider, animated) ?: return ClipLoad.Failed(CANT_GET)
            return withContext(StickerWork) { GifClip.open(data) }
        }
        if (!provider.hasItemConformingToTypeIdentifier(MOVIE)) return ClipLoad.Failed(CreateText.CANT_OPEN_CLIP)
        val folder = Dirs.freshTemp("sticker-video")
        val copy = file(provider, MOVIE, folder) ?: return ClipLoad.Failed(CANT_GET)
        return withContext(StickerWork) { VideoClip.open(copy, folder) }
    }

    private suspend fun data(provider: NSItemProvider, type: String): NSData? = suspendCancellableCoroutine { done ->
        val progress = provider.loadDataRepresentationForTypeIdentifier(type) { data, _ -> done.resume(data) }
        done.invokeOnCancellation { progress.cancel() }
    }

    private suspend fun file(provider: NSItemProvider, type: String, folder: String): NSURL? = suspendCancellableCoroutine { done ->
        val progress = provider.loadFileRepresentationForTypeIdentifier(type) { url, _ ->
            // The system deletes its file when this block returns, so it is copied (on this disk: instantly) before that.
            val ending = url?.pathExtension?.takeIf { it.isNotEmpty() } ?: "mov"
            val target = NSURL.fileURLWithPath("$folder/clip.$ending")
            done.resume(target.takeIf { url != null && NSFileManager.defaultManager.copyItemAtURL(url, it, null) })
        }
        done.invokeOnCancellation { progress.cancel() }
    }

    private const val MOVIE = "public.movie"
    private val ANIMATED_TYPES = listOf("com.compuserve.gif", "org.webmproject.webp")
    private const val CANT_GET = "Couldn't get that from Photos. If it's in iCloud, check your connection and try again."
}
