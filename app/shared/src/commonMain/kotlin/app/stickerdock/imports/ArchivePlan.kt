package app.stickerdock.imports

import app.stickerdock.core.Sha256
import app.stickerdock.library.PackNames

/**
 * Which packs the sticker files of an archive become. Decided from the files before any is converted, and the same
 * every time the same files are opened (whatever the ZIP is called by then): that is how an archive opened again, or
 * one whose import was stopped halfway, goes into the packs it already has.
 */
class ArchivePlan(private val layout: LooseArchiveLayout) {
    class PlannedPack(val key: String, val name: String, val files: List<String>)

    private class File(val sha: String, val group: String)
    private val files = mutableListOf<File>()
    val size get() = files.size

    /** [sha] is the file's SHA-256, [embeddedPack] the pack name written inside it. */
    fun add(path: String, sha: String, embeddedPack: String?) { files += File(sha, layout.group(path, embeddedPack)) }

    /** An archive that is one pack stays one; else a folder or named pack of [MIN_GROUP] or more gets its own. */
    fun packs(): List<PlannedPack> {
        if (files.isEmpty()) return emptyList()
        val key = "zip/" + Sha256.hex(files.map { it.sha }.distinct().sorted().joinToString("").encodeToByteArray())
        val groups = if (layout.singlePack) emptyMap() else files.groupBy { PackNames.key(it.group) }
            .filter { (name, members) -> name.isNotBlank() && name != PackNames.key(layout.title) && members.size >= MIN_GROUP }
        val own = groups.map { (name, members) ->
            // Several spellings of one pack: the commonest names it.
            val spelling = members.groupingBy { it.group }.eachCount().maxBy { it.value }.key
            PlannedPack("$key/$name", spelling, members.map { it.sha })
        }
        val rest = files.filter { PackNames.key(it.group) !in groups }
        return own + listOfNotNull(rest.takeIf { it.isNotEmpty() }?.let { PlannedPack(key, layout.title, rest.map { f -> f.sha }) })
    }

    private companion object { const val MIN_GROUP = 3 }
}

/** A portable pack owns its member list even when ZIP entries sit in different folders. */
class LooseArchiveLayout(name: String, packTitle: String?, author: String?) {
    val singlePack = name.endsWith(".wastickers", ignoreCase = true) || !packTitle.isNullOrBlank()
    val title = packTitle.orEmpty().ifBlank { name.substringBeforeLast('.') }.ifBlank { "Imported" }
    val publisher = author.orEmpty().ifBlank { "StickerDock" }

    fun isTrayPath(path: String): Boolean =
        singlePack && path.equals("tray.png", ignoreCase = true)

    fun group(path: String, embeddedPack: String?): String {
        if (singlePack) return title
        return embeddedPack ?: path.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { title }
    }
}
