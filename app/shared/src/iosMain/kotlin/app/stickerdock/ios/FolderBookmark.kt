@file:OptIn(ExperimentalForeignApi::class)

package app.stickerdock.ios

import app.stickerdock.host.Prefs
import kotlin.io.encoding.Base64
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSURL

/** Remembers the folder of a running import, so a paused one continues without picking the folder again. */
internal object FolderBookmark {
    private const val KEY = "ios_import_folder"

    fun save(prefs: Prefs, sessionId: String, folder: NSURL) {
        val data = folder.bookmarkDataWithOptions(0u, includingResourceValuesForKeys = null, relativeToURL = null, error = null) ?: return
        prefs.putString(KEY, "$sessionId ${Base64.encode(data.toByteArray())}")
    }

    /** The folder of [sessionId], or null when it is gone or belongs to another import. */
    fun open(prefs: Prefs, sessionId: String): NSURL? {
        val bookmark = parse(prefs.getString(KEY), sessionId) ?: return null
        return NSURL.URLByResolvingBookmarkData(bookmark.toNSData(), options = 0u, relativeToURL = null, bookmarkDataIsStale = null, error = null)
    }

    fun clear(prefs: Prefs) = prefs.putString(KEY, null)

    fun parse(stored: String?, sessionId: String): ByteArray? {
        val (id, data) = stored?.split(' ')?.takeIf { it.size == 2 } ?: return null
        return if (id == sessionId) runCatching { Base64.decode(data) }.getOrNull() else null
    }
}
