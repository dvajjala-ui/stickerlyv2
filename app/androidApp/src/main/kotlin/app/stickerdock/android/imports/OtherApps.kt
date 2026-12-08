package app.stickerdock.android.imports

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Build
import app.stickerdock.android.AppGraph
import app.stickerdock.android.media.Normalized
import app.stickerdock.android.media.StickerNormalizer
import app.stickerdock.android.media.addNormalized
import app.stickerdock.core.AppLog
import app.stickerdock.core.Sha256
import app.stickerdock.host.OtherAppPack
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin

/**
 * Packs other sticker apps on this phone (Sticker.ly, sticker makers…) offer to WhatsApp, read through the same
 * public provider contract WhatsApp uses: `metadata`, `stickers/<pack>` and `stickers_asset/<pack>/<file>`, guarded
 * by WhatsApp's `com.whatsapp.sticker.READ` permission (protection level normal, so we hold it too).
 *
 * Received stickers in WhatsApp's folder lose their pack once they are split across chats; this way the user's
 * packs come over whole, with their names and publishers (owner report 8 Dec: 4 packs in Sticker.ly, 1 here).
 */
object OtherApps {
    const val READ_PERMISSION = "com.whatsapp.sticker.READ"

    data class Source(val authority: String, val packageName: String, val appName: String)
    data class Pack(val source: Source, val identifier: String, val name: String, val publisher: String, val animated: Boolean) {
        val key: String get() = "${source.authority}/$identifier"
    }
    data class Item(val fileName: String, val emojis: String)

    fun sources(context: Context): List<Source> {
        val pm = context.packageManager
        val infos: List<ProviderInfo> = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.queryContentProviders(null, 0, PackageManager.ComponentInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.queryContentProviders(null, 0, 0)
        }.getOrElse { AppLog.warn("apps", "couldn't list sticker apps", it); emptyList() }
        val sticker = infos.filter { it.readPermission == READ_PERMISSION || it.writePermission == READ_PERMISSION }
        if (sticker.none { !it.packageName.startsWith("app.stickerdock") }) {
            AppLog.warn("apps", "no sticker app found: ${infos.size} providers visible, " +
                sticker.joinToString { "${it.packageName}/${it.authority} exported=${it.exported}" }.ifEmpty { "none with $READ_PERMISSION" })
        }
        return infos.asSequence()
            .filter { it.exported && it.readPermission == READ_PERMISSION }
            // Our own builds offer the very library we'd be importing into.
            .filterNot { it.packageName == context.packageName || it.packageName.startsWith("app.stickerdock") }
            .flatMap { info ->
                val label = runCatching { info.applicationInfo.loadLabel(pm).toString() }.getOrDefault(info.packageName)
                info.authority.orEmpty().split(';').filter { it.isNotBlank() }.map { Source(it, info.packageName, label) }
            }
            .distinctBy { it.authority }
            .toList()
    }

    private fun uri(authority: String, vararg path: String): Uri =
        Uri.Builder().scheme("content").authority(authority).apply { path.forEach { appendPath(it) } }.build()

    fun packs(context: Context, source: Source): List<Pack> = runCatching {
        val cursor = context.contentResolver.query(uri(source.authority, "metadata"), null, null, null, null)
        if (cursor == null || cursor.count == 0) AppLog.warn("apps", "${source.appName} lists no packs " +
            "(${if (cursor == null) "no answer" else "columns ${cursor.columnNames.joinToString()}"})")
        cursor?.use { c ->
            val id = c.getColumnIndex("sticker_pack_identifier")
            val name = c.getColumnIndex("sticker_pack_name")
            val publisher = c.getColumnIndex("sticker_pack_publisher")
            val animated = c.getColumnIndex("animated_sticker_pack")
            if (id < 0) return@use emptyList()
            buildList {
                while (c.moveToNext()) {
                    val identifier = c.getString(id)?.takeIf { it.isNotBlank() } ?: continue
                    add(Pack(source, identifier,
                        name = (if (name >= 0) c.getString(name) else null).orEmpty().ifBlank { source.appName },
                        publisher = (if (publisher >= 0) c.getString(publisher) else null).orEmpty().ifBlank { source.appName },
                        animated = animated >= 0 && c.getInt(animated) == 1))
                }
            }
        }.orEmpty()
    }.getOrElse { AppLog.warn("apps", "${source.appName} didn't list its packs", it); emptyList() }

    fun items(context: Context, pack: Pack): List<Item> = runCatching {
        context.contentResolver.query(uri(pack.source.authority, "stickers", pack.identifier), null, null, null, null)?.use { c ->
            val file = c.getColumnIndex("sticker_file_name")
            val emoji = c.getColumnIndex("sticker_emoji")
            if (file < 0) return@use emptyList()
            buildList {
                while (c.moveToNext()) {
                    val f = c.getString(file)?.takeIf { it.isNotBlank() } ?: continue
                    add(Item(f, (if (emoji >= 0) c.getString(emoji) else null).orEmpty()))
                }
            }
        }.orEmpty()
    }.getOrElse { AppLog.warn("apps", "${pack.name} didn't list its stickers", it); emptyList() }

    /** Everything the import sheet shows: one row per pack, newest app first as the providers list them. */
    fun offered(context: Context, library: Library): List<OtherAppPack> = sources(context).flatMap { source ->
        packs(context, source).map { pack ->
            OtherAppPack(pack.key, source.appName, app.stickerdock.library.PackNames.clean(pack.name), pack.publisher,
                count = items(context, pack).size, animated = pack.animated,
                inLibrary = library.packByRemote(Library.APP_PACK_PREFIX + pack.key) != null)
        }
    }

    /** Brings in [keys] ("authority/identifier"). Each pack's stickers, new or already here, end up in one pack of ours. */
    suspend fun import(context: Context, keys: List<String>, stopped: () -> Boolean, tick: suspend (ImportTick) -> Unit): ImportSummary {
        val library = AppGraph.get(context).library
        val wanted = keys.toSet()
        val bySource = sources(context).associateWith { packs(context, it).filter { p -> p.key in wanted } }
        var added = 0; var dup = 0; var rejected = 0; var packs = 0
        for ((_, list) in bySource) for (pack in list) {
            if (stopped()) return ImportSummary(packs, added, dup, rejected, paused = true)
            val ids = mutableListOf<String>()
            for (item in items(context, pack)) {
                val bytes = runCatching {
                    context.contentResolver.openInputStream(uri(pack.source.authority, "stickers_asset", pack.identifier, item.fileName))
                        ?.use { readBounded(it, FolderImporter.MAX_FILE) }
                }.getOrNull()
                if (bytes == null || bytes.isEmpty()) { rejected++; continue }
                val known = library.liveStickerIdBySha(Sha256.hex(bytes))
                if (known != null) { ids += known; dup++; continue }
                when (val n = StickerNormalizer.normalize(bytes)) {
                    is Normalized.Fail -> rejected++
                    is Normalized.Ok -> when (val r = library.addNormalized(n, Origin.IMPORT, originRef = pack.name,
                        label = app.stickerdock.library.FileLabels.fromFileName(item.fileName), emojis = item.emojis.ifBlank { n.exif?.emojis?.joinToString(",").orEmpty() })) {
                        is AddResult.Added -> { ids += r.id; added++ }
                        is AddResult.Duplicate -> { ids += r.id; dup++ }
                        is AddResult.Rejected -> rejected++
                    }
                }
                tick(ImportTick(added + dup + rejected, added, dup, rejected, pack.name))
            }
            if (library.importAppPack(pack.key, pack.name, pack.publisher, ids) != null) packs++
        }
        return ImportSummary(packs, added, dup, rejected)
    }
}
