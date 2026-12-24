@file:OptIn(BetaInteropApi::class)

package app.stickerdock.ios.imports

import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Webp
import app.stickerdock.host.OutsideSticker
import app.stickerdock.imports.ArchivePlan
import app.stickerdock.imports.LooseArchiveLayout
import app.stickerdock.imports.StickerFileTypes
import app.stickerdock.imports.extensionOf
import app.stickerdock.ios.zip.ZipEntry
import app.stickerdock.ios.zip.ZipException
import app.stickerdock.ios.zip.ZipReader
import app.stickerdock.library.AddResult
import app.stickerdock.library.FileLabels
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.autoreleasepool
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * ZIP / .wastickers / StickerDock backup import — the same formats as Android's ArchiveImporter:
 *  - `manifest.json` schema `stickerdock.library.v2` (full backup, stickers/<sha>.webp),
 *  - schema `stickerdock.pack.v2` (StickerDock pack share),
 *  - StickerDock v1 backups (`packs[]`; v1 MATURE packs become vault packs),
 *  - anything else: loose images, grouped by WhatsApp EXIF pack name or folder.
 * Entries are read one at a time from the archive, so large backups don't have to fit in memory.
 */
class ArchiveImport(
    private val library: Library,
    private val check: StickerCheck,
    /** Asked between stickers of a loose archive; backups and pack shares run to their end. */
    private val stopped: () -> Boolean = { false },
    private val tick: (ImportTick) -> Unit = {},
) {
    private val reasons = Reasons()

    fun import(zip: ZipReader, displayName: String): ImportSummary {
        var manifest: JsonObject? = null
        var title: String? = null
        var author: String? = null
        val images = mutableListOf<ZipEntry>()
        val others = mutableListOf<String>()
        var total = 0L
        for (entry in zip.entries) {
            val path = entry.name
            if (entry.isDirectory || path.startsWith("__MACOSX/") || path.substringAfterLast('/').startsWith(".")) continue
            if (path.startsWith("/") || ".." in path.split('/')) { reasons.add("Unsafe path in archive"); continue }
            when {
                path.equals("manifest.json", ignoreCase = true) ->
                    manifest = runCatching { Json.parseToJsonElement(zip.read(entry, MAX_MANIFEST).decodeToString()) as? JsonObject }.getOrNull()
                path.equals("title.txt", ignoreCase = true) ->
                    title = runCatching { zip.read(entry, 4_096).decodeToString().trim().take(60) }.getOrNull()?.ifBlank { null }
                path.equals("author.txt", ignoreCase = true) ->
                    author = runCatching { zip.read(entry, 4_096).decodeToString().trim().take(60) }.getOrNull()?.ifBlank { null }
                readable(path) -> {
                    if (entry.size > MAX_ENTRY) { reasons.add("Larger than 5 MB"); continue }
                    total += entry.size
                    images += entry
                }
                StickerFileTypes.format(path) == OutsideSticker.VIDEO -> others += NO_VIDEO
                StickerFileTypes.missed(path) -> others += NOT_A_STICKER
            }
        }
        val schema = manifest?.str("schema").orEmpty()
        // A whole library may be any size (each file is read on its own); packs from elsewhere are capped, as on Android.
        if (schema != LIBRARY_SCHEMA) {
            if (zip.entries.size > MAX_ENTRIES) throw ZipException("Archive has too many files")
            if (total > MAX_TOTAL) throw ZipException("Archive is larger than 300 MB")
        }
        val v1Packs = manifest?.get("packs") as? JsonArray
        // Counted, never passed over in silence. Our own backups and shares list what they hold.
        if (schema != LIBRARY_SCHEMA && schema != PACK_SCHEMA && v1Packs == null) others.forEach(reasons::add)
        val summary = when {
            schema == LIBRARY_SCHEMA -> importLibraryV2(zip, images, requireNotNull(manifest))
            schema == PACK_SCHEMA -> importPackV2(zip, images, requireNotNull(manifest), author)
            v1Packs != null -> importV1(zip, images, v1Packs)
            else -> importLoose(zip, images, LooseArchiveLayout(displayName, title, author))
        }
        return summary.copy(rejected = reasons.total, reasons = reasons.toMap())
    }

    private fun bytes(zip: ZipReader, entry: ZipEntry): ByteArray? = try {
        zip.read(entry, MAX_ENTRY)
    } catch (e: ZipException) {
        reasons.add(e.message ?: "Damaged file in archive")
        null
    }

    private fun importLibraryV2(zip: ZipReader, images: List<ZipEntry>, manifest: JsonObject): ImportSummary {
        val bySha = images.associateBy { it.name.removePrefix("stickers/").removeSuffix(".webp") }
        val idBySha = mutableMapOf<String, String>()
        var added = 0; var duplicates = 0
        for (s in manifest.objects("stickers")) {
            val sha = s.str("sha256")
            val entry = bySha[sha]
            if (entry == null) { reasons.add("Missing from backup"); continue }
            val bytes = bytes(zip, entry) ?: continue
            // Restores keep the backed-up bytes exactly (no near-duplicate merging), like Android.
            val result = library.addSticker(bytes, Origin.RESTORE, originRef = "Backup", label = s.str("label"), tags = s.str("tags"),
                emojis = s.str("emojis"), rating = s.enumOf("rating", Rating.GENERAL), vault = s.bool("vault"))
            when (result) {
                is AddResult.Added -> { idBySha[sha] = result.id; added++; if (s.bool("favorite")) library.setFavorite(result.id, true) }
                is AddResult.Duplicate -> { idBySha[sha] = result.id; duplicates++ }
                is AddResult.Rejected -> reasons.add(result.reason)
            }
        }
        var created = 0
        for (p in manifest.objects("packs")) {
            val ids = (p["stickers"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { v -> v.isString }?.content }
                .mapNotNull(idBySha::get)
            if (ids.isEmpty()) continue
            // Older backups saved the cover's id, which only means something on the phone that made the backup.
            val tray = p.str("tray_sha").takeIf { it.isNotEmpty() }?.let(idBySha::get) ?: p.str("tray").takeIf { it in ids }
            // A pack that is already here (same id, or same name holding all of these) is reused, not doubled.
            val restored = library.restorePack(p.str("id"), p.str("name", "Restored"), p.enumOf("kind", StickerKind.STATIC),
                p.enumOf("rating", Rating.GENERAL), p.bool("vault"), ids, tray)
            if (restored.created) {
                created++
                if (p.bool("on_shelf")) library.setShelf(restored.packId, true)
            }
        }
        return ImportSummary(created, added, duplicates, 0)
    }

    private fun importPackV2(zip: ZipReader, images: List<ZipEntry>, manifest: JsonObject, author: String?): ImportSummary {
        val byName = images.associateBy { it.name.substringAfterLast('/') }
        val packName = manifest.str("name", "Imported").take(60).ifBlank { "Imported" }
        val packRating = manifest.enumOf("rating", Rating.GENERAL)
        val ids = mutableListOf<String>()
        var duplicates = 0
        for (s in manifest.objects("stickers")) {
            val entry = byName[s.str("file")]
            if (entry == null) { reasons.add("Missing from archive"); continue }
            val bytes = bytes(zip, entry) ?: continue
            // An 18+ pack stays 18+ even if an older sender didn't write per-sticker ratings.
            val rating = if (packRating == Rating.ADULT) Rating.ADULT else s.enumOf("rating", packRating)
            when (val n = check.check(bytes)) {
                is Checked.Fail -> reasons.add(n.reason)
                is Checked.Ok -> when (val r = library.addSticker(n.bytes, Origin.SHARE, originRef = packName, label = s.str("label"),
                    tags = s.str("tags"), emojis = s.str("emojis"), rating = rating, dhash = n.dhash)) {
                    is AddResult.Added -> ids += r.id
                    is AddResult.Duplicate -> { ids += r.id; duplicates++ }
                    is AddResult.Rejected -> reasons.add(r.reason)
                }
            }
        }
        val packs = if (ids.isNotEmpty()) library.autoPack(ids, packName, publisher = author ?: "StickerDock").size else 0
        return ImportSummary(packs, ids.size - duplicates, duplicates, 0)
    }

    /**
     * Sticker files in a ZIP, as on Android: the first pass only looks, the second converts one file at a time and saves
     * it at once, so memory stays flat and stopping keeps what is done. Opening the ZIP again brings in what is missing.
     */
    private fun importLoose(zip: ZipReader, files: List<ZipEntry>, layout: LooseArchiveLayout): ImportSummary {
        val plan = ArchivePlan(layout)
        val stickers = mutableListOf<Pair<ZipEntry, String>>()
        for (entry in files) {
            if (stopped()) return ImportSummary.EMPTY.copy(stopped = true)
            // .wastickers trays travel next to the stickers: 96 × 96 icons, or any PNG named tray*.
            val fileName = entry.name.substringAfterLast('/')
            if (fileName.startsWith("tray", ignoreCase = true) && extensionOf(fileName) == "png") continue
            autoreleasepool {
                val bytes = bytes(zip, entry) ?: return@autoreleasepool
                if (StickerCheck.isTrayIcon(bytes)) return@autoreleasepool
                val sha = Sha256.hex(bytes)
                plan.add(entry.name, sha, Webp.packExif(bytes)?.packName)
                stickers += entry to sha
            }
        }
        val ids = HashMap<String, String>()
        var added = 0; var duplicates = 0; var packs = 0; var cut = false
        try {
            for ((done, sticker) in stickers.withIndex()) {
                if (stopped()) { cut = true; break }
                tick(ImportTick(done, added, duplicates, reasons.total, null, stickers.size))
                val (entry, sha) = sticker
                // Someone opens a pack file to get that pack: stickers already here still belong in it.
                val known = library.liveStickerIdBySha(sha) ?: library.convertedSticker(sha)
                if (known != null) { ids[sha] = known; duplicates++; continue }
                when (val r = autoreleasepool { addFile(zip, entry, sha, layout) }) {
                    is AddResult.Added -> { ids[sha] = r.id; added++ }
                    is AddResult.Duplicate -> { ids[sha] = r.id; duplicates++ }
                    is AddResult.Rejected -> reasons.add(r.reason)
                    null -> Unit // counted where it failed
                }
            }
        } finally {
            // Stopped part-way too: what arrived is in its packs, and the rest joins them when the ZIP is opened again.
            packs = plan.packs().flatMap { p ->
                library.importWholePack(p.key, p.name, layout.publisher, p.files.mapNotNull(ids::get), adopt = true)
            }.distinct().size
        }
        return ImportSummary(packs, added, duplicates, 0, stopped = cut)
    }

    private fun addFile(zip: ZipReader, entry: ZipEntry, sha: String, layout: LooseArchiveLayout): AddResult? {
        val bytes = bytes(zip, entry) ?: return null
        val n = when (val checked = check.check(bytes)) {
            is Checked.Fail -> { reasons.add(checked.reason); return null }
            is Checked.Ok -> checked
        }
        val result = library.addSticker(n.bytes, Origin.IMPORT, originRef = layout.group(entry.name, n.exif?.packName),
            label = FileLabels.fromFileName(entry.name.substringAfterLast('/')), emojis = n.exif?.emojis?.joinToString(",").orEmpty(), dhash = n.dhash)
        val id = when (result) {
            is AddResult.Added -> result.id
            is AddResult.Duplicate -> result.id
            is AddResult.Rejected -> null
        }
        // Files kept byte for byte are found by their own hash.
        if (id != null && library.liveStickerIdBySha(sha) == null) library.rememberConverted(sha, id, bytes.size)
        return result
    }

    private fun importV1(zip: ZipReader, images: List<ZipEntry>, packs: JsonArray): ImportSummary {
        val byPath = images.associateBy { it.name }
        var added = 0; var duplicates = 0; var created = 0
        for (pack in packs.filterIsInstance<JsonObject>()) {
            val id = pack.str("id")
            val packName = pack.str("name", "Imported").take(60).ifBlank { "Imported" }
            val vault = pack.str("rating") == "MATURE"
            val ids = mutableListOf<String>()
            for (s in pack.objects("stickers")) {
                val entry = byPath["packs/$id/${s.str("name")}"]
                if (entry == null) { reasons.add("Missing from backup"); continue }
                val bytes = bytes(zip, entry) ?: continue
                when (val n = check.check(bytes)) {
                    is Checked.Fail -> reasons.add(n.reason)
                    is Checked.Ok -> when (val r = library.addSticker(n.bytes, Origin.RESTORE, originRef = packName, label = s.str("label"),
                        tags = s.str("tags"), rating = Rating.GENERAL, vault = vault, dhash = n.dhash)) {
                        is AddResult.Added -> { ids += r.id; added++ }
                        is AddResult.Duplicate -> { ids += r.id; duplicates++ }
                        is AddResult.Rejected -> reasons.add(r.reason)
                    }
                }
            }
            if (ids.isNotEmpty()) created += library.autoPack(ids, packName, origin = "IMPORT").size
        }
        return ImportSummary(created, added, duplicates, 0)
    }

    companion object {
        const val LIBRARY_SCHEMA = "stickerdock.library.v2"
        const val PACK_SCHEMA = "stickerdock.pack.v2"
        const val NO_VIDEO = "Video stickers (WebM) can't be opened on iPhone"
        const val NOT_A_STICKER = "Not a sticker file"
        const val MAX_ENTRIES = 5_000
        const val MAX_ENTRY = 5_000_000
        const val MAX_TOTAL = 300_000_000L
        private const val MAX_MANIFEST = 50_000_000
    }
}

// org.json-like lenient accessors, so manifests written by Android read the same way here.

private fun JsonObject.str(key: String, default: String = ""): String = when (val v = this[key]) {
    null, JsonNull -> default
    is JsonPrimitive -> v.content
    else -> v.toString()
}

private fun JsonObject.bool(key: String): Boolean {
    val v = this[key] as? JsonPrimitive ?: return false
    return v.booleanOrNull ?: v.content.equals("true", ignoreCase = true)
}

private inline fun <reified E : Enum<E>> JsonObject.enumOf(key: String, default: E): E {
    val name = str(key)
    return enumValues<E>().firstOrNull { it.name == name } ?: default
}

private fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
