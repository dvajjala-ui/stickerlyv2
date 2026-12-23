@file:OptIn(ExperimentalForeignApi::class)

package app.stickerdock.ios.keyboard

import app.stickerdock.ios.Dirs
import app.stickerdock.ios.toByteArray
import app.stickerdock.ios.toNSData
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.writeToFile

/**
 * The keyboard's folder in the App Group container: `keyboard/index.json`, `keyboard/stickers/<id>.webp` and
 * `keyboard/used.txt` (ids the keyboard copied, one per line, oldest first).
 */
internal class KeyboardStore(root: String, private val sourcePath: (String) -> String) {
    private val manager = NSFileManager.defaultManager
    private val dir = "$root/keyboard"
    private val stickers = "$dir/stickers"
    private val index = "$dir/index.json"

    /**
     * Makes the folder match [plan] and returns how many stickers it holds. Files that may no longer be there (deleted,
     * moved to the vault, 18+ turned off) go first, and their words leave the index before anything is copied. Sticker
     * files never change once written, so only missing ones are copied.
     */
    fun apply(plan: KeyboardIndex): Int {
        Dirs.ensure(stickers)
        // Only copies: a phone backup already has the library itself.
        NSURL.fileURLWithPath(dir).setResourceValue(true, forKey = NSURLIsExcludedFromBackupKey, error = null)

        val wanted = plan.stickers.mapTo(LinkedHashSet()) { it.id }
        val present = HashSet<String>()
        var removed = false
        for (name in names()) {
            val id = name.removeSuffix(".webp")
            if (name.endsWith(".webp") && id in wanted) present += id
            else { manager.removeItemAtPath("$stickers/$name", null); removed = true }
        }
        if (removed) writeIndex(plan.only(present))
        for (id in wanted) if (id !in present && copy(id)) present += id
        writeIndex(plan.only(present))
        return present.size
    }

    /** Ids the keyboard copied since the last call; the list is emptied. */
    fun takeUsed(): List<String> {
        val work = "$dir/used.work"
        // Moved aside first, so a use the keyboard adds meanwhile starts a new list instead of being lost.
        if (!manager.fileExistsAtPath(work)) manager.moveItemAtPath("$dir/used.txt", work, null)
        val text = manager.contentsAtPath(work)?.toByteArray()?.decodeToString() ?: return emptyList()
        Dirs.remove(work)
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeLast(MAX_USED)
    }

    fun names(): List<String> = manager.contentsOfDirectoryAtPath(stickers, null).orEmpty().map { it.toString() }

    fun indexText(): String? = manager.contentsAtPath(index)?.toByteArray()?.decodeToString()

    private fun copy(id: String): Boolean {
        val temp = "$stickers/.$id.tmp"
        Dirs.remove(temp)
        val done = manager.copyItemAtPath(sourcePath(id), temp, null) && manager.moveItemAtPath(temp, "$stickers/$id.webp", null)
        if (!done) Dirs.remove(temp)
        return done
    }

    private fun writeIndex(value: KeyboardIndex) {
        val text = value.toJson()
        if (text == indexText()) return
        val ok = text.encodeToByteArray().toNSData()
            .writeToFile(index, NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication, null)
        if (!ok) {
            // An old index could still name a sticker that has gone to the vault: no index is better.
            Dirs.remove(index)
            error("Could not write the keyboard's sticker list")
        }
    }

    private companion object {
        const val MAX_USED = 200
    }
}
