@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios.keyboard

import app.stickerdock.ios.IosGraph
import app.stickerdock.library.Library
import app.stickerdock.ui.AppModel
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import platform.Foundation.NSFileManager
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid

/** The folder StickerDock shares with its keyboard and share extensions. */
internal object AppGroup {
    const val ID = "group.app.stickerdock"

    /** Null when this copy of the app has no App Group: unsigned, or signed by a sideloading tool that dropped it. */
    val path: String? by lazy { NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(ID)?.path }
}

/**
 * Keeps the iPhone keyboard's copy of the library up to date. Call [refresh] at launch, when the library or the 18+
 * setting changes, and when the app leaves the screen (the keyboard is used in other apps).
 */
object KeyboardExport {
    /** Newest request only: several calls in a row become one refresh. */
    private val requests = Channel<Library>(Channel.CONFLATED)

    private val worker by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            for (library in requests) keepAwake {
                runCatching { autoreleasepool { export(library) } }
                    .onFailure { IosGraph.shared.events.record("keyboard", "refresh failed: ${it.message}") }
            }
        }
    }

    /** False when this copy of the app can't share files with the keyboard; nothing else here does anything then. */
    fun available(): Boolean = AppGroup.path != null

    /** Returns at once; the work runs on a background thread, one refresh at a time. */
    fun refresh(library: Library) {
        if (!available()) return
        worker
        requests.trySend(library)
    }

    private fun export(library: Library) {
        val store = KeyboardStore(AppGroup.path ?: return, library.files::path)
        applyUsed(library, store.takeUsed())
        // Read here, not in refresh(): a refresh that waited must follow the setting as it is now.
        val adult = IosGraph.shared.prefs.getBoolean(AppModel.KEY_ADULT)
        store.apply(KeyboardIndexBuilder.build(library, adult))
    }

    /** Stickers copied from the keyboard count as used, so Recent and "most used" stay right. */
    internal fun applyUsed(library: Library, ids: List<String>) =
        ids.forEach { id -> if (library.sticker(id)?.vault == false) library.markUsed(id) }

    /** Asks iOS to let [work] finish when the app has just left the screen. */
    private fun keepAwake(work: () -> Unit) {
        val app = UIApplication.sharedApplication
        var task = UIBackgroundTaskInvalid
        val end = {
            if (task != UIBackgroundTaskInvalid) app.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
        task = app.beginBackgroundTaskWithName("StickerDock keyboard") { end() }
        try { work() } finally { end() }
    }
}
