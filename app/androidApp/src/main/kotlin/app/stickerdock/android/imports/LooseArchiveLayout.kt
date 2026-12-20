package app.stickerdock.android.imports

internal fun isSharedArchive(path: String?, resolvedType: String?, shareType: String?): Boolean {
    val mime = (resolvedType?.takeUnless { it.isBlank() } ?: shareType).orEmpty().lowercase()
    return path?.endsWith(".wastickers", ignoreCase = true) == true ||
        path?.endsWith(".zip", ignoreCase = true) == true ||
        mime.contains("zip") || mime.contains("wastickers") || mime == "application/octet-stream"
}

/** A portable pack owns its member list even when ZIP entries sit in different folders. */
internal class LooseArchiveLayout(name: String, packTitle: String?, author: String?) {
    val singlePack = name.endsWith(".wastickers", ignoreCase = true) || !packTitle.isNullOrBlank()
    val title = packTitle.orEmpty().ifBlank { name.substringBeforeLast('.') }
    val publisher = author.orEmpty().ifBlank { "StickerDock" }

    fun isTrayPath(path: String): Boolean =
        singlePack && path.equals("tray.png", ignoreCase = true)

    fun group(path: String, embeddedPack: String?): String {
        if (singlePack) return title
        return embeddedPack ?: path.substringBeforeLast('/', "").substringAfterLast('/').ifBlank { title }
    }
}
