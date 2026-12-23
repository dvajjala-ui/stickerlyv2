package app.stickerdock.ios.imports

/** Same rules as Android's LooseArchiveLayout: a pack file is one pack, a loose ZIP is grouped by pack name or folder. */
internal class LooseArchiveLayout(name: String, packTitle: String?, author: String?) {
    val singlePack = name.endsWith(".wastickers", ignoreCase = true) || !packTitle.isNullOrBlank()
    val title = packTitle.orEmpty().ifBlank { name.substringBeforeLast('.') }.ifBlank { "Imported" }
    val publisher = author.orEmpty().ifBlank { "StickerDock" }

    fun group(path: String, embeddedPack: String?): String {
        if (singlePack) return title
        return embeddedPack ?: path.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { title }
    }
}
