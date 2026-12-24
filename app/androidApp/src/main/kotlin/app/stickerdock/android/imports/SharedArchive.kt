package app.stickerdock.android.imports

internal fun isSharedArchive(path: String?, resolvedType: String?, shareType: String?): Boolean {
    val mime = (resolvedType?.takeUnless { it.isBlank() } ?: shareType).orEmpty().lowercase()
    return path?.endsWith(".wastickers", ignoreCase = true) == true ||
        path?.endsWith(".zip", ignoreCase = true) == true ||
        mime.contains("zip") || mime.contains("wastickers") || mime == "application/octet-stream"
}
