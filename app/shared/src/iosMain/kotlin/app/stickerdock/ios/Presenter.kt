@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package app.stickerdock.ios

import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSItemProvider
import platform.Foundation.NSURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleActionSheet
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPresentationController
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.UIKit.presentationController
import platform.UniformTypeIdentifiers.UTType
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/** Presents system UI (document pickers, share sheet, alerts) above the Compose screen. Main thread only. */
internal class Presenter {
    private var root: WeakReference<UIViewController>? = null

    /** UIDocumentPickerViewController.delegate is weak, so the active delegate is kept here. */
    private var activeDelegate: PickerDelegate? = null
    private var photoDelegate: PhotoPickerDelegate? = null

    fun attach(controller: UIViewController) {
        root = WeakReference(controller)
    }

    private fun top(): UIViewController? {
        var controller = root?.get() ?: return null
        while (true) {
            val next = controller.presentedViewController ?: break
            if (next.isBeingDismissed()) break
            controller = next
        }
        return controller
    }

    /** One of our own screens or a system picker, over whatever is showing. False when there is nothing to show it on. */
    fun show(controller: UIViewController): Boolean {
        val presenter = top() ?: return false
        presenter.presentViewController(controller, animated = true, completion = null)
        return true
    }

    /** Files picker. [asCopy] gives the app private copies (iCloud files are downloaded first). */
    fun pickDocuments(types: List<UTType>, multiple: Boolean, asCopy: Boolean, onPicked: (List<NSURL>) -> Unit) {
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = types, asCopy = asCopy)
        picker.allowsMultipleSelection = multiple
        picker.shouldShowFileExtensions = true
        present(picker, onPicked)
    }

    /** "Save to Files" for a finished file; [onDone] gets true when the user saved it somewhere. */
    fun exportFile(url: NSURL, onDone: (Boolean) -> Unit) {
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
        present(picker) { onDone(it.isNotEmpty()) }
    }

    /**
     * The system photo picker, which needs no permission: the app only gets the pictures chosen. [limit] 0 means any
     * number. [onPicked] gets copies the app owns, or an empty list when nothing was picked.
     */
    fun pickPhotos(limit: Int, onPicked: (List<NSURL>) -> Unit) {
        val presenter = top() ?: return onPicked(emptyList())
        val configuration = PHPickerConfiguration()
        configuration.selectionLimit = limit.toLong()
        configuration.filter = PHPickerFilter.imagesFilter
        configuration.preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
        val picker = PHPickerViewController(configuration = configuration)
        val delegate = PhotoPickerDelegate { providers ->
            photoDelegate = null
            copyPhotos(providers, onPicked)
        }
        photoDelegate = delegate
        picker.delegate = delegate
        // Swiping the sheet away also counts as picking nothing.
        picker.presentationController?.delegate = delegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }

    private fun copyPhotos(providers: List<NSItemProvider>, onPicked: (List<NSURL>) -> Unit) {
        if (providers.isEmpty()) return onPicked(emptyList())
        val folder = Dirs.photoInbox()
        val copies = arrayOfNulls<NSURL>(providers.size)
        var waiting = providers.size
        providers.forEachIndexed { index, provider ->
            provider.loadFileRepresentationForTypeIdentifier(IMAGE_TYPE) { url, _ ->
                // The system's file is gone when this block returns, so it is copied here, off the main thread.
                val name = url?.lastPathComponent?.takeLast(60)
                val copy = if (url == null) null else NSURL.fileURLWithPath("$folder/$index-$name")
                    .takeIf { NSFileManager.defaultManager.copyItemAtURL(url, it, null) }
                dispatch_async(dispatch_get_main_queue()) {
                    copies[index] = copy
                    if (--waiting == 0) onPicked(copies.filterNotNull())
                }
            }
        }
    }

    /** StickerDock's own page in the iPhone's Settings (Photos access, Keyboards). */
    fun openAppSettings() {
        val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
        UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any?>(), null)
    }

    /** A short menu from the bottom of the screen. */
    fun choose(title: String, options: List<Pair<String, () -> Unit>>) {
        val presenter = top() ?: return
        val sheet = UIAlertController.alertControllerWithTitle(title, null, UIAlertControllerStyleActionSheet)
        options.forEach { (label, action) ->
            sheet.addAction(UIAlertAction.actionWithTitle(label, UIAlertActionStyleDefault) { _ -> action() })
        }
        sheet.addAction(UIAlertAction.actionWithTitle("Cancel", UIAlertActionStyleCancel, null))
        sheet.popoverPresentationController?.sourceView = presenter.view
        presenter.presentViewController(sheet, animated = true, completion = null)
    }

    fun share(url: NSURL) = share(listOf(url)) {}

    /** The share sheet; [onDone] gets true once the person actually sent or saved through one of its apps. */
    fun share(urls: List<NSURL>, onDone: (Boolean) -> Unit) {
        val presenter = top() ?: return
        val sheet = UIActivityViewController(activityItems = urls, applicationActivities = null)
        sheet.completionWithItemsHandler = { _, completed, _, _ -> onDone(completed) }
        sheet.popoverPresentationController?.sourceView = presenter.view // iPad / iPhone-app-on-iPad anchor
        presenter.presentViewController(sheet, animated = true, completion = null)
    }

    fun alert(title: String, message: String, action: String, onAction: () -> Unit) {
        val presenter = top() ?: return onAction()
        val alert = UIAlertController.alertControllerWithTitle(title, message, UIAlertControllerStyleAlert)
        alert.addAction(UIAlertAction.actionWithTitle("Cancel", UIAlertActionStyleCancel, null))
        alert.addAction(UIAlertAction.actionWithTitle(action, UIAlertActionStyleDefault) { _ -> onAction() })
        presenter.presentViewController(alert, animated = true, completion = null)
    }

    private fun present(picker: UIDocumentPickerViewController, onPicked: (List<NSURL>) -> Unit) {
        val presenter = top() ?: return onPicked(emptyList())
        val delegate = PickerDelegate { urls ->
            activeDelegate = null
            onPicked(urls)
        }
        activeDelegate = delegate
        picker.delegate = delegate
        presenter.presentViewController(picker, animated = true, completion = null)
    }
}

internal class PickerDelegate(private val onPicked: (List<NSURL>) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    private var done = false

    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        finish(didPickDocumentsAtURLs.filterIsInstance<NSURL>())
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        finish(emptyList())
    }

    private fun finish(urls: List<NSURL>) {
        if (done) return
        done = true
        onPicked(urls)
    }
}

private const val IMAGE_TYPE = "public.image"

internal class PhotoPickerDelegate(private val onPicked: (List<NSItemProvider>) -> Unit) :
    NSObject(), PHPickerViewControllerDelegateProtocol, UIAdaptivePresentationControllerDelegateProtocol {
    private var done = false

    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, null)
        finish(didFinishPicking.filterIsInstance<PHPickerResult>().map { it.itemProvider })
    }

    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) = finish(emptyList())

    private fun finish(providers: List<NSItemProvider>) {
        if (done) return
        done = true
        onPicked(providers)
    }
}
