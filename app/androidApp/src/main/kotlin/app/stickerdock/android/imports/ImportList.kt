package app.stickerdock.android.imports

import java.io.File
import java.util.UUID

/**
 * The list of picked files handed to [ImportWorker]. WorkManager refuses input larger than 10 KB — it throws, which
 * crashed the app when about a hundred pictures were picked at once — so a short list travels inside the work
 * request as before and a long one is written to a small file whose path travels instead. Only this app's own
 * list files are ever written or deleted here, never anything the user picked. Plain java.io, so it is
 * unit-tested in [ImportListTest].
 */
object ImportList {
    /** Kept well under WorkManager's 10,240-byte limit, which also has to hold the keys and the mode. */
    const val INLINE_BUDGET_BYTES = 8_000

    /** Each string costs its UTF-8 bytes plus a few bytes of framing when WorkManager serialises it. */
    private const val PER_ITEM_BYTES = 8

    /** A list file nobody collected (the import was cancelled, or the app was removed mid-way) goes after a week. */
    const val STALE_MS = 7L * 24 * 60 * 60 * 1000

    fun fitsInline(uris: List<String>): Boolean {
        var total = 0L
        for (uri in uris) {
            total += uri.toByteArray().size + PER_ITEM_BYTES
            if (total > INLINE_BUDGET_BYTES) return false
        }
        return true
    }

    /** Writes [uris] one per line to a new file in [dir] (via a temp file, so a reader never sees half a list). */
    fun write(dir: File, uris: List<String>): File {
        dir.mkdirs()
        val name = UUID.randomUUID().toString()
        val tmp = File(dir, "$name.tmp")
        val target = File(dir, "$name.uris")
        tmp.writeText(uris.joinToString("\n"))
        check(tmp.renameTo(target)) { "Couldn't prepare the import" }
        return target
    }

    /** The list back, or null when the file is gone (cleared storage): the caller asks the user to pick again. */
    fun read(file: File): List<String>? =
        if (!file.isFile) null else runCatching { file.readLines().filter { it.isNotBlank() } }.getOrNull()

    /** Removes list files older than [STALE_MS]; returns how many went. */
    fun sweep(dir: File, now: Long): Int =
        dir.listFiles { f -> f.isFile && (f.name.endsWith(".uris") || f.name.endsWith(".tmp")) && now - f.lastModified() > STALE_MS }
            ?.count { it.delete() } ?: 0
}
