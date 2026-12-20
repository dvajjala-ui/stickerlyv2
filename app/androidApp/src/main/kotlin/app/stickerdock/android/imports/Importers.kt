package app.stickerdock.android.imports

import app.stickerdock.android.media.addNormalized
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import app.stickerdock.android.AppGraph
import app.stickerdock.android.media.Normalized
import app.stickerdock.android.media.StickerNormalizer
import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.library.AddResult
import app.stickerdock.library.Origin
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class ImportSummary(val packs: Int, val added: Int, val duplicates: Int, val rejected: Int, val paused: Boolean = false) {
    fun describe() = buildString {
        append(if (paused) "Paused: " else "Done: ")
        append("$added added")
        if (duplicates > 0) append(" · $duplicates already in library")
        if (rejected > 0) append(" · $rejected skipped")
        if (packs > 0) append(" · $packs ${if (packs == 1) "pack" else "packs"}")
    }
}

data class ImportTick(val scanned: Int, val added: Int, val duplicates: Int, val rejected: Int, val current: String?)

private val IMAGE_EXTENSIONS = setOf("webp", "png", "jpg", "jpeg", "heic", "heif", "gif")

internal fun readBounded(input: InputStream, max: Int): ByteArray? {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        total += n
        if (total > max) return null
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

private fun extensionOf(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

/**
 * Imports a user-chosen folder (e.g. Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers)
 * through the Storage Access Framework. One DocumentsContract query per directory (v1 issued
 * several IPC calls per file), byte-exact keeping of valid stickers, a SQLite journal so a
 * killed import resumes where it stopped, and packs built per original pack name at the end.
 */
class FolderImporter(private val context: Context) {
    private val graph = AppGraph.get(context)

    suspend fun run(tree: Uri, sessionId: String, stopped: () -> Boolean, tick: suspend (ImportTick) -> Unit): ImportSummary {
        val library = graph.library
        val resolver = context.contentResolver
        val done = library.importedKeys(sessionId)
        val totals = library.importTotals(sessionId)
        var added = totals.added; var dup = totals.duplicates; var rejected = totals.rejected
        val rootName = DocumentTree.rootName(tree)
        tick(ImportTick(added + dup + rejected, added, dup, rejected, null))
        for (entry in DocumentTree.images(context, tree, MAX_DEPTH, MAX_ENTRIES)) {
            if (entry.docId in done) continue
            if (stopped()) {
                library.setImportState(sessionId, "PAUSED")
                return ImportSummary(0, added, dup, rejected, paused = true)
            }
            if (entry.size > MAX_FILE) {
                library.recordRejected(sessionId, entry.docId, "Larger than 5 MB", 0); rejected++; continue
            }
            val bytes = runCatching { resolver.openInputStream(entry.uri)?.use { readBounded(it, MAX_FILE) } }.getOrNull()
            if (bytes == null) {
                library.recordRejected(sessionId, entry.docId, "Unreadable", 0); rejected++; continue
            }
            // Byte-identical copies (most of a re-import) are found by hash before any decoding (review A32).
            val known = library.liveStickerIdBySha(Sha256.hex(bytes))
            if (known != null) {
                library.recordImport(sessionId, entry.docId, AddResult.Duplicate(known), null, bytes.size); dup++
            } else when (val n = StickerNormalizer.normalize(bytes)) {
                is Normalized.Fail -> { library.recordRejected(sessionId, entry.docId, n.reason, bytes.size); rejected++ }
                is Normalized.Ok -> {
                    val group = n.exif?.packName.orEmpty()
                    val result = library.addNormalized(n, Origin.IMPORT, originRef = group.ifBlank { entry.folder },
                        label = app.stickerdock.library.FileLabels.fromFileName(entry.name), emojis = n.exif?.emojis?.joinToString(",").orEmpty())
                    library.recordImport(sessionId, entry.docId, result, group, bytes.size)
                    when (result) {
                        is AddResult.Added -> added++
                        is AddResult.Duplicate -> dup++
                        is AddResult.Rejected -> rejected++
                    }
                }
            }
            done += entry.docId
            if ((added + dup + rejected) % 20 == 0) tick(ImportTick(added + dup + rejected, added, dup, rejected, entry.name))
        }
        val packs = buildPacks(sessionId, rootName)
        library.setImportState(sessionId, "DONE", "$added added")
        tick(ImportTick(added + dup + rejected, added, dup, rejected, null))
        return ImportSummary(packs, added, dup, rejected)
    }

    /** Ends a paused import without scanning the rest: packs what arrived so far (review A19). */
    fun finish(tree: Uri, sessionId: String): Int {
        val packs = buildPacks(sessionId, runCatching { DocumentTree.rootName(tree) }.getOrDefault("Phone stickers"))
        graph.library.setImportState(sessionId, "DONE", "stopped early")
        return packs
    }

    private fun buildPacks(sessionId: String, rootName: String): Int {
        val fallback = if (rootName.contains("WhatsApp", ignoreCase = true)) "From WhatsApp" else rootName.take(60)
        return graph.library.packImported(graph.library.importedGroups(sessionId), fallback).size
    }

    companion object {
        const val MAX_DEPTH = 6
        const val MAX_ENTRIES = 60_000
        const val MAX_FILE = 5_000_000
    }
}

/**
 * ZIP / .wastickers / StickerDock v1 backup import. v1 MATURE packs become vault packs
 * (they were private and offline in v1).
 */
class ArchiveImporter(private val context: Context) {
    private val graph = AppGraph.get(context)

    private class Item(val path: String, val bytes: ByteArray)

    fun import(uri: Uri): ImportSummary {
        val name = displayName(uri) ?: "Imported"
        // Pass 1 reads only the small text files, so a library backup of any size never has to fit in memory (review A3).
        var manifest: JSONObject? = null
        var title: String? = null
        var author: String? = null
        eachEntry(uri, name) { path, zip ->
            when {
                path.equals("manifest.json", true) ->
                    manifest = runCatching { JSONObject(requireNotNull(readBounded(zip, MAX_MANIFEST)).decodeToString()) }.getOrNull()
                path.equals("title.txt", true) -> title = readBounded(zip, 4_096)?.decodeToString()?.trim()?.take(60)
                path.equals("author.txt", true) -> author = readBounded(zip, 4_096)?.decodeToString()?.trim()?.take(60)
            }
        }
        val schema = manifest?.optString("schema").orEmpty()
        if (schema == "stickerdock.library.v2") return importLibraryV2(uri, name, requireNotNull(manifest))
        // Pack shares and loose archives are small: read their images into memory, within the caps.
        val items = mutableListOf<Item>()
        var total = 0L
        var count = 0
        eachEntry(uri, name) { path, zip ->
            require(++count <= MAX_ENTRIES) { "Archive has too many files" }
            if (extensionOf(path) !in IMAGE_EXTENSIONS) return@eachEntry
            val bytes = readBounded(zip, MAX_ENTRY) ?: error("$path is larger than 5 MB")
            total += bytes.size
            require(total <= MAX_TOTAL) { "Archive is larger than 300 MB" }
            items += Item(path, bytes)
        }
        val packsMeta = manifest?.optJSONArray("packs")
        return when {
            schema == "stickerdock.pack.v2" -> importPackV2(items, requireNotNull(manifest), author)
            packsMeta != null -> importV1(items, packsMeta)
            else -> importLoose(items, LooseArchiveLayout(name, title, author))
        }
    }

    /** Streams the archive's entries (safe paths only); [block] may read the current entry from the stream. */
    private fun eachEntry(uri: Uri, name: String, block: (path: String, zip: ZipInputStream) -> Unit) {
        context.contentResolver.openInputStream(uri).use { raw ->
            requireNotNull(raw) { "Can't open $name" }
            ZipInputStream(raw.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.replace('\\', '/')
                    if (entry.isDirectory || path.startsWith("__MACOSX/") || path.substringAfterLast('/').startsWith(".")) continue
                    require(!path.startsWith("/") && ".." !in path.split('/')) { "Unsafe path in archive" }
                    block(path, zip)
                }
            }
        }
    }

    /**
     * Restores a full backup one sticker at a time (no entry or size cap; each file ≤5 MB). Packs that already exist
     * (same id, or same name with all the backup's stickers) are reused instead of duplicated and re-offered to
     * WhatsApp; new packs get their saved cover back (review A3, A10).
     */
    private fun importLibraryV2(uri: Uri, name: String, manifest: JSONObject): ImportSummary {
        val library = graph.library
        val meta = HashMap<String, JSONObject>()
        val stickers = manifest.optJSONArray("stickers") ?: org.json.JSONArray()
        for (i in 0 until stickers.length()) {
            val s = stickers.optJSONObject(i) ?: continue
            s.optString("sha256").takeIf { it.isNotEmpty() }?.let { meta[it] = s }
        }
        val idBySha = HashMap<String, String>()
        var added = 0; var dup = 0
        eachEntry(uri, name) { path, zip ->
            if (!path.startsWith("stickers/") || !path.endsWith(".webp")) return@eachEntry
            val sha = path.removePrefix("stickers/").removeSuffix(".webp")
            val s = meta[sha] ?: return@eachEntry
            if (sha in idBySha) return@eachEntry
            val bytes = readBounded(zip, MAX_ENTRY) ?: return@eachEntry
            val rating = runCatching { Rating.valueOf(s.optString("rating", "GENERAL")) }.getOrDefault(Rating.GENERAL)
            when (val r = library.addSticker(bytes, Origin.RESTORE, originRef = "Backup", label = s.optString("label"),
                tags = s.optString("tags"), emojis = s.optString("emojis"), rating = rating, vault = s.optBoolean("vault"))) {
                is AddResult.Added -> { idBySha[sha] = r.id; added++; if (s.optBoolean("favorite")) library.setFavorite(r.id, true) }
                is AddResult.Duplicate -> { idBySha[sha] = r.id; dup++ }
                is AddResult.Rejected -> Unit
            }
        }
        val rejected = meta.size - idBySha.size // missing from the archive or not a valid sticker
        var created = 0
        val packs = manifest.optJSONArray("packs") ?: org.json.JSONArray()
        for (i in 0 until packs.length()) {
            val p = packs.optJSONObject(i) ?: continue
            val members = p.optJSONArray("stickers") ?: continue
            val ids = List(members.length()) { members.optString(it) }.mapNotNull(idBySha::get)
            if (ids.isEmpty()) continue
            val kind = runCatching { StickerKind.valueOf(p.optString("kind")) }.getOrDefault(StickerKind.STATIC)
            val rating = runCatching { Rating.valueOf(p.optString("rating", "GENERAL")) }.getOrDefault(Rating.GENERAL)
            // Older backups saved the cover's id, which only means something on the phone that made the backup.
            val tray = p.optString("tray_sha").takeIf { it.isNotEmpty() }?.let(idBySha::get) ?: p.optString("tray").takeIf { it in ids }
            val restored = library.restorePack(p.optString("id"), p.optString("name", "Restored"), kind, rating,
                p.optBoolean("vault"), ids, tray)
            if (restored.created) {
                created++
                if (p.optBoolean("on_shelf")) library.setShelf(restored.packId, true)
            }
        }
        return ImportSummary(created, added, dup, rejected)
    }

    private fun importPackV2(items: List<Item>, manifest: JSONObject, author: String?): ImportSummary {
        val library = graph.library
        val byName = items.associateBy { it.path.substringAfterLast('/') }
        val packName = manifest.optString("name", "Imported").take(60)
        val packRating = runCatching { Rating.valueOf(manifest.optString("rating", "GENERAL")) }.getOrDefault(Rating.GENERAL)
        val ids = mutableListOf<String>()
        var dup = 0; var rejected = 0
        val stickers = manifest.optJSONArray("stickers") ?: org.json.JSONArray()
        for (i in 0 until stickers.length()) {
            val s = stickers.getJSONObject(i)
            val n = byName[s.optString("file")]?.bytes?.let(StickerNormalizer::normalize)
            if (n !is Normalized.Ok) { rejected++; continue }
            // An 18+ pack stays 18+ even if an older sender didn't write per-sticker ratings.
            val rating = runCatching { Rating.valueOf(s.optString("rating", packRating.name)) }.getOrDefault(packRating)
                .let { if (packRating == Rating.ADULT) Rating.ADULT else it }
            when (val r = library.addNormalized(n, Origin.SHARE, originRef = packName, label = s.optString("label"),
                tags = s.optString("tags"), emojis = s.optString("emojis"), rating = rating)) {
                is AddResult.Added -> ids += r.id
                is AddResult.Duplicate -> { ids += r.id; dup++ }
                is AddResult.Rejected -> rejected++
            }
        }
        val packs = library.autoPack(ids, packName, publisher = author.orEmpty().ifBlank { "StickerDock" }).size
        return ImportSummary(packs, ids.size - dup, dup, rejected)
    }

    private fun importLoose(items: List<Item>, layout: LooseArchiveLayout): ImportSummary {
        val library = graph.library
        val groups = linkedMapOf<String, MutableList<String>>()
        var dup = 0; var rejected = 0
        for (item in items) {
            if (layout.isTrayPath(item.path) && isTray(item.bytes)) continue
            val n = StickerNormalizer.normalize(item.bytes)
            if (n !is Normalized.Ok) { rejected++; continue }
            val group = layout.group(item.path, n.exif?.packName)
            when (val r = library.addNormalized(n, Origin.IMPORT, originRef = group, label = app.stickerdock.library.FileLabels.fromFileName(item.path.substringAfterLast('/')),
                emojis = n.exif?.emojis?.joinToString(",").orEmpty())) {
                is AddResult.Added -> groups.getOrPut(group) { mutableListOf() } += r.id
                // A pack file someone shared is opened to get that pack: stickers already here still belong in it
                // (before 9 Dec a pack of known stickers came in as no pack at all).
                is AddResult.Duplicate -> { groups.getOrPut(group) { mutableListOf() } += r.id; dup++ }
                is AddResult.Rejected -> rejected++
            }
        }
        val packs = if (layout.singlePack) {
            library.autoPack(groups.values.flatten(), layout.title, publisher = layout.publisher).size
        } else {
            library.packImported(groups, layout.title, minGroup = 3).size
        }
        return ImportSummary(packs, groups.values.sumOf { it.size } - dup, dup, rejected)
    }

    private fun importV1(items: List<Item>, packs: org.json.JSONArray): ImportSummary {
        val library = graph.library
        val byPath = items.associateBy { it.path }
        var added = 0; var dup = 0; var rejected = 0; var created = 0
        for (i in 0 until packs.length()) {
            val pack = packs.getJSONObject(i)
            val id = pack.optString("id"); val packName = pack.optString("name", "Imported").take(60)
            val vault = pack.optString("rating") == "MATURE"
            val stickers = pack.optJSONArray("stickers") ?: continue
            val ids = mutableListOf<String>()
            for (j in 0 until stickers.length()) {
                val s = stickers.getJSONObject(j)
                val bytes = byPath["packs/$id/${s.optString("name")}"]?.bytes
                if (bytes == null) { rejected++; continue }
                val n = StickerNormalizer.normalize(bytes)
                if (n !is Normalized.Ok) { rejected++; continue }
                when (val r = library.addNormalized(n, Origin.RESTORE, originRef = packName, label = s.optString("label"),
                    tags = s.optString("tags"), rating = Rating.GENERAL, vault = vault)) {
                    is AddResult.Added -> { ids += r.id; added++ }
                    is AddResult.Duplicate -> { ids += r.id; dup++ }
                    is AddResult.Rejected -> rejected++
                }
            }
            if (ids.isNotEmpty()) created += library.autoPack(ids, packName, origin = "IMPORT").size
        }
        return ImportSummary(created, added, dup, rejected)
    }

    private fun isTray(bytes: ByteArray): Boolean {
        val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        return options.outMimeType == "image/png" && options.outWidth == 96 && options.outHeight == 96
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    companion object {
        const val MAX_ENTRIES = 5_000
        const val MAX_ENTRY = 5_000_000
        const val MAX_TOTAL = 300_000_000L
        const val MAX_MANIFEST = 50_000_000
    }
}

/**
 * Pictures picked with "Use pictures as they are", or shared into the app from another app's share sheet. Every
 * picked picture is tried — there used to be a silent cut-off at 100, so ticking more imported only some of them
 * (defect 17's rule: multi-select only where every picked item is imported). A picture that can't be used (the
 * read grant is gone, an empty or oversized file, not an image, damaged) is counted as skipped and the rest carry
 * on; nothing the user owns is changed or deleted.
 */
class SharedImageImporter(private val context: Context) {
    suspend fun import(uris: List<Uri>, stopped: () -> Boolean = { false }, tick: suspend (ImportTick) -> Unit = {}): ImportSummary {
        val library = AppGraph.get(context).library
        val ids = mutableListOf<String>()
        var dup = 0; var rejected = 0; var packs = 0
        try {
            for (uri in uris.distinct()) {
                if (stopped()) break
                // runCatching also covers SecurityException (grant revoked) and running out of memory on one file.
                val n = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { readBounded(it, StickerNormalizer.MAX_INPUT_BYTES) }
                        ?.takeIf { it.isNotEmpty() }?.let(StickerNormalizer::normalize)
                }.getOrNull()
                if (n !is Normalized.Ok) rejected++
                else when (val r = library.addNormalized(n, Origin.SHARE, originRef = "Shared")) {
                    is AddResult.Added -> ids += r.id
                    is AddResult.Duplicate -> dup++
                    is AddResult.Rejected -> rejected++
                }
                val scanned = ids.size + dup + rejected
                if (scanned % 10 == 0) tick(ImportTick(scanned, ids.size, dup, rejected, null))
            }
        } finally {
            // Stopped or cancelled part-way: what arrived is still packed, so no sticker is left loose.
            if (ids.isNotEmpty()) packs = library.autoPack(ids, "My pictures · " + java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.getDefault())), origin = "IMPORT").size
        }
        return ImportSummary(packs, ids.size, dup, rejected)
    }
}
