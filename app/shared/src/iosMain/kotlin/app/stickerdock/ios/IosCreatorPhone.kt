@file:OptIn(ExperimentalForeignApi::class)

package app.stickerdock.ios

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.stickerdock.core.AppLog
import app.stickerdock.core.StickerRules
import app.stickerdock.creator.CreatorClient
import app.stickerdock.creator.CreatorFailure
import app.stickerdock.creator.CreatorMemory
import app.stickerdock.creator.CreatorPhone
import app.stickerdock.creator.CreatorSession
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.UniformTypeIdentifiers.UTTypeWebP

internal class IosCreatorPhone(private val presenter: Presenter) : CreatorPhone {
    override val memory: CreatorMemory = IosCreatorMemory(Dirs.support + "/creator")

    /** Whether iOS puts its picker over an open Compose dialog is not known, so the dialog makes room. */
    override val hidesForPicker = true

    @Composable
    override fun rememberPicker(picked: ((suspend () -> ByteArray)?) -> Unit): () -> Unit {
        val latest by rememberUpdatedState(picked)
        return remember {
            {
                presenter.pickDocuments(listOf(UTTypeWebP), multiple = false, asCopy = true) { urls ->
                    latest(urls.firstOrNull()?.let { url -> { withContext(Dispatchers.IO) { read(url) } } })
                }
            }
        }
    }

    private fun read(url: NSURL): ByteArray {
        val path = url.path ?: throw CreatorFailure("Could not open the selected sticker.")
        try {
            val file = runCatching { MappedFile(path) }.getOrNull() ?: throw CreatorFailure("Could not open the selected sticker.")
            if (file.size > StickerRules.STATIC_MAX_BYTES) throw CreatorFailure(CreatorClient.TOO_BIG)
            return CreatorClient.checkedSticker(file.read(0, file.size.toInt())) { bytes -> Images.withFlatFrame(bytes) { true } == true }
        } finally {
            if (Dirs.isOurInboxCopy(url)) Dirs.remove(path)
        }
    }
}

/**
 * One small file in the app's own folder, unreadable until the phone's first unlock. Its folder is left out of iCloud
 * and computer backups, as on Android: what is in it signs in as the creator.
 */
internal class IosCreatorMemory(private val folder: String) : CreatorMemory {
    @Serializable
    private class Kept(val keepsake: String, val name: String? = null)

    private val path = "$folder/account.json"
    private var kept: Kept? = Dirs.read(path)?.let { bytes -> runCatching { Json.decodeFromString<Kept>(bytes.decodeToString()) }.getOrNull() }

    override val keepsake: String? get() = kept?.keepsake
    override val name: String? get() = kept?.name

    override fun save(session: CreatorSession, name: String?) {
        val fresh = Kept(session.keepsake() ?: return, name)
        kept = fresh
        runCatching {
            Dirs.ensure(folder)
            NSURL.fileURLWithPath(folder, isDirectory = true).setResourceValue(true, NSURLIsExcludedFromBackupKey, null)
            Dirs.writeAtomically(path, Json.encodeToString(fresh).encodeToByteArray())
        }.onFailure { AppLog.warn("creator", "the creator couldn't be kept for next time: ${it.message}") }
    }

    override fun clear() {
        kept = null
        Dirs.remove(path)
    }
}
