package app.stickerdock.android.imports

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import app.stickerdock.android.AppGraph
import app.stickerdock.android.media.Normalized
import app.stickerdock.android.media.OutsideStickers
import app.stickerdock.android.media.StickerNormalizer
import app.stickerdock.android.media.addNormalized
import app.stickerdock.core.AppLog
import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Webp
import app.stickerdock.host.OutsideSticker
import app.stickerdock.imports.ArchivePlan
import app.stickerdock.imports.LooseArchiveLayout
import app.stickerdock.imports.StickerFileTypes
import app.stickerdock.imports.extensionOf
import app.stickerdock.library.AddResult
import app.stickerdock.library.Origin
import kotlinx.coroutines.CancellationException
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
        if (rejected > 0) append(" · $rejected couldn't be brought in")
        if (packs > 0) append(" · $packs ${if (packs == 1) "pack" else "packs"}")
    }
}

data class ImportTick(val scanned: Int, val added: Int, val duplicates: Int, val rejected: Int, val current: String?,
                      /** How many there are, when that is known. */ val total: Int? = null)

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

    suspend fun import(uri: Uri, stopped: () -> Boolean = { false }, tick: suspend (ImportTick) -> Unit = {}): ImportSummary {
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
        val packsMeta = manifest?.optJSONArray("packs")
        if (schema != "stickerdock.pack.v2" && packsMeta == null) {
            return importLoose(uri, name, LooseArchiveLayout(name, title, author), stopped, tick)
        }
        // Pack shares are small: read their images into memory, within the caps.
        val items = mutableListOf<Item>()
        var total = 0L
        var count = 0
        eachEntry(uri, name) { path, zip ->
            require(++count <= MAX_ENTRIES) { "Archive has too many files" }
            if (extensionOf(path) !in StickerFileTypes.images) return@eachEntry
            val bytes = readBounded(zip, MAX_ENTRY) ?: error("$path is larger than 5 MB")
            total += bytes.size
            require(total <= MAX_TOTAL) { "Archive is larger than 300 MB" }
            items += Item(path, bytes)
        }
        return if (schema == "stickerdock.pack.v2") importPackV2(items, requireNotNull(manifest), author)
            else importV1(items, requireNotNull(packsMeta))
    }

    /** Streams the archive's entries (safe paths only); [block] may read the current entry from the stream. */
    private inline fun eachEntry(uri: Uri, name: String, block: (path: String, zip: ZipInputStream) -> Unit) {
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

    /**
     * Sticker files in a ZIP, in any format this phone can convert (Telegram packs saved in their original format hold
     * WebM and TGS files). Two passes: the first only looks, the second converts one file at a time and saves it at
     * once, so memory stays flat and stopping keeps what is done. Opening the ZIP again brings in what is missing.
     */
    private suspend fun importLoose(uri: Uri, name: String, layout: LooseArchiveLayout, stopped: () -> Boolean,
                                    tick: suspend (ImportTick) -> Unit): ImportSummary {
        val library = graph.library
        val plan = ArchivePlan(layout)
        var rejected = 0; var total = 0L; var count = 0
        eachEntry(uri, name) { path, zip ->
            require(++count <= MAX_ENTRIES) { "Archive has too many files" }
            if (stopped()) throw CancellationException("stopped")
            if (StickerFileTypes.missed(path)) rejected++
            if (StickerFileTypes.format(path) == null) return@eachEntry
            val bytes = readBounded(zip, MAX_ENTRY)
            if (bytes == null) { rejected++; return@eachEntry }
            total += bytes.size
            require(total <= MAX_TOTAL) { "Archive is larger than 300 MB" }
            if (!(layout.isTrayPath(path) && isTray(bytes))) plan.add(path, Sha256.hex(bytes), Webp.packExif(bytes)?.packName)
        }
        var added = 0; var dup = 0; var packs = 0
        val ids = HashMap<String, String>()
        var done = 0; var lastTick = 0L
        try {
            eachEntry(uri, name) { path, zip ->
                val format = StickerFileTypes.format(path) ?: return@eachEntry
                val bytes = readBounded(zip, MAX_ENTRY) ?: return@eachEntry   // counted above
                if (layout.isTrayPath(path) && isTray(bytes)) return@eachEntry
                if (stopped()) throw CancellationException("stopped")
                val sha = Sha256.hex(bytes)
                val known = library.liveStickerIdBySha(sha) ?: library.convertedSticker(sha)
                if (known != null) {
                    ids[sha] = known; dup++
                } else {
                    val result = try {
                        addFile(path, bytes, format, layout, stopped)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLog.warn("import", "a .${extensionOf(path)} file couldn't be used", e); null
                    } catch (_: VirtualMachineError) {   // out of memory, or a drawing nested without end
                        null
                    }
                    when (result) {
                        is AddResult.Added -> { ids[sha] = result.id; added++ }
                        is AddResult.Duplicate -> { ids[sha] = result.id; dup++ }
                        else -> { if (stopped()) throw CancellationException("stopped"); rejected++ }
                    }
                    // Files kept byte for byte are found by their own hash.
                    if (library.liveStickerIdBySha(sha) == null) ids[sha]?.let { library.rememberConverted(sha, it, bytes.size) }
                }
                done++
                val now = System.currentTimeMillis()
                if (now - lastTick >= TICK_MS) {
                    lastTick = now
                    tick(ImportTick(done, added, dup, rejected, null, plan.size))
                }
            }
        } finally {
            // Stopped part-way too: what arrived is in its packs, and the rest joins them when the ZIP is opened again.
            packs = plan.packs().flatMap { p ->
                library.importWholePack(p.key, p.name, layout.publisher, p.files.mapNotNull(ids::get), adopt = true)
            }.distinct().size
        }
        return ImportSummary(packs, added, dup, rejected)
    }

    private fun addFile(path: String, bytes: ByteArray, format: OutsideSticker, layout: LooseArchiveLayout, stopped: () -> Boolean): AddResult? {
        val library = graph.library
        val label = app.stickerdock.library.FileLabels.fromFileName(path.substringAfterLast('/'))
        if (format == OutsideSticker.STILL) {
            val n = StickerNormalizer.normalize(bytes) as? Normalized.Ok ?: return null
            return library.addNormalized(n, Origin.IMPORT, originRef = layout.group(path, n.exif?.packName), label = label,
                emojis = n.exif?.emojis?.joinToString(",").orEmpty())
        }
        val made = OutsideStickers.make(context, bytes, format, stopped) ?: return null
        return library.addSticker(made.bytes, Origin.IMPORT, originRef = layout.group(path, null), label = label, dhash = made.dhash)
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
        private const val TICK_MS = 500L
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
