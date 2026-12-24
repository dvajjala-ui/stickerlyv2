@file:OptIn(ExperimentalForeignApi::class)

package app.stickerdock.ios.reply

import app.stickerdock.core.TelegramLinks
import app.stickerdock.host.ReplyShare
import app.stickerdock.ios.Dirs
import app.stickerdock.ios.keyboard.AppGroup
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import platform.Foundation.NSFileManager
import platform.posix.stat

/**
 * A file the Share extension left: `<uuid>.txt` (UTF-8 text) or `<uuid>.img` (a picture). [arrivedMs] is when it got
 * its name: a copied picture keeps the date the photo was taken, so its modification date says nothing.
 */
internal data class InboxFile(val name: String, val arrivedMs: Long, val bytes: Long) {
    /** The extension writes under a name that starts with a dot and renames when done. */
    val unfinished: Boolean get() = name.startsWith(".")
}

/**
 * The receiving side of "Share to StickerDock" for chats. The extension writes into the App Group container and asks the
 * person to open StickerDock (iOS lets no share extension open its app). The app then takes the newest file and deletes
 * every one, so shared chat content does not stay on disk. Without the App Group (a build signed without it) there is no container and nothing to take.
 */
internal object ReplyInbox {
    const val FOLDER = "reply-inbox"

    /** A share waits this long for the person to open the app. */
    const val FRESH_MS = 24 * 60 * 60 * 1000L

    /** A file still being written after this long never will be finished. */
    const val UNFINISHED_MS = 10 * 60 * 1000L
    const val MAX_TEXT = 100_000L
    const val MAX_IMAGE = 40_000_000L

    /** The newest share worth taking. */
    fun newest(files: List<InboxFile>, now: Long): InboxFile? = files
        .filter { file ->
            !file.unfinished && now - file.arrivedMs <= FRESH_MS && when (file.name.substringAfterLast('.', "").lowercase()) {
                "txt" -> file.bytes in 1..MAX_TEXT
                "img" -> file.bytes in 1..MAX_IMAGE
                else -> false
            }
        }
        .maxWithOrNull(compareBy({ it.arrivedMs }, { it.name }))

    /** What to delete after a look: everything but a share still being written. */
    fun spent(files: List<InboxFile>, now: Long): List<InboxFile> =
        files.filter { !it.unfinished || now - it.arrivedMs > UNFINISHED_MS }

    /** Takes what was shared, if anything, and empties the inbox. A picture moves to a temporary file ([ReplyShare.Screenshot.source]). */
    fun take(now: Long): ReplyShare? {
        val manager = NSFileManager.defaultManager
        val folder = AppGroup.path?.let { "$it/$FOLDER" } ?: return null
        val files = manager.contentsOfDirectoryAtPath(folder, null).orEmpty().filterIsInstance<String>().mapNotNull { name ->
            memScoped {
                val info = alloc<stat>()
                if (stat("$folder/$name", info.ptr) != 0) null
                else InboxFile(name, info.st_ctimespec.tv_sec * 1000L, info.st_size)
            }
        }
        if (files.isEmpty()) return null
        try {
            val chosen = newest(files, now) ?: return null
            val path = "$folder/${chosen.name}"
            if (chosen.name.endsWith(".txt", ignoreCase = true)) return textOf(Dirs.read(path)?.decodeToString())
            val copy = Dirs.freshTemp(TEMP) + "/shared.img"
            return if (manager.moveItemAtPath(path, copy, null)) ReplyShare.Screenshot(copy) else null
        } finally {
            spent(files, now).forEach { Dirs.remove("$folder/${it.name}") }
        }
    }

    /** Cut to a chat message's length, unless it brings a Telegram pack link: that may stand at the end, so it goes alone. */
    fun textOf(raw: String?): ReplyShare.Text? =
        (TelegramLinks.find(raw)?.let(TelegramLinks::url) ?: raw)?.trim()?.take(ReplyShare.MESSAGE_LIMIT)?.takeIf { it.isNotBlank() }?.let { ReplyShare.Text(it) }

    const val TEMP = "reply"
}
