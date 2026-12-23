package app.stickerdock.library

import app.stickerdock.core.LocalDates
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.db.LibraryQueries
import app.stickerdock.db.Pack
import app.stickerdock.db.Pack_history

/** What a pack held at one moment. [stickerShas] are file hashes in pack order; some may have left the library since. */
data class PackVersion(
    val id: String,
    val packId: String,
    val name: String,
    val publisher: String,
    val kind: StickerKind,
    val rating: Rating,
    /** Sent to WhatsApp in this state; otherwise it is a change made after a send. */
    val sent: Boolean,
    val coverSha: String?,
    val stickerShas: List<String>,
    val madeAt: Long,
)

data class PackHistoryMonth(val title: String, val versions: List<PackVersion>)

/** A restored version: the new pack, and how many of its stickers are no longer on this phone. */
data class RestoredVersion(val packId: String, val missing: Int)

object PackHistory {
    /** The newest versions kept, per pack and in all. */
    const val PER_PACK = 24
    const val TOTAL = 400

    /** Changes this close together are one: removing five stickers one by one is one line in the history. */
    const val ONE_EDIT_MS = 10 * 60_000L

    /** Newest month first, in the order given ([versions] come newest first). */
    fun months(versions: List<PackVersion>, day: (Long) -> LocalDates.Day = { LocalDates.day(it) }): List<PackHistoryMonth> =
        versions.groupBy { day(it.madeAt).monthLabel }.map { (title, list) -> PackHistoryMonth(title, list) }
}

/** Writes the history. [Library] calls it after every pack change; it decides which ones count. */
internal class PackHistoryLog(private val q: LibraryQueries, private val now: () -> Long, private val newId: () -> String) {

    /** A pack put on the WhatsApp shelf ([sent]), or changed while on it or after it was sent once. Never the vault. */
    fun record(packId: String, sent: Boolean) {
        val pack = q.packById(packId).executeAsOneOrNull() ?: return
        // The ★ Saved pack rebuilds itself from the newest saves; a history of it would only push real packs out.
        if (pack.vault || pack.origin == Library.STARRED) return
        val last = q.lastPackHistory(packId).executeAsOneOrNull()
        if (!sent && !pack.on_shelf && last == null) return
        val stickers = q.packStickers(packId).executeAsList().filterNot { it.vault }
        if (stickers.isEmpty()) return
        val shas = stickers.joinToString(" ") { it.sha256 }
        val cover = stickers.firstOrNull { it.id == pack.tray_sticker_id }?.sha256
        val same = last != null && last.matches(pack, cover, shas)
        if (last != null) {
            if (same && (last.reason == SENT || !sent)) return
            if (last.reason == CHANGED && (same || now() - last.made_at < PackHistory.ONE_EDIT_MS)) q.deletePackHistory(last.id)
        }
        q.insertPackHistory(newId(), packId, pack.name, pack.publisher, pack.kind, pack.rating, if (sent) SENT else CHANGED,
            cover, shas, now())
        prune(packId)
    }

    /** Versions from a cloud backup. Ones already here stay as they are. */
    fun add(versions: List<PackVersion>) {
        versions.forEach {
            q.insertPackHistory(it.id, it.packId, it.name, it.publisher, it.kind.name, it.rating.name, if (it.sent) SENT else CHANGED,
                it.coverSha, it.stickerShas.joinToString(" "), it.madeAt)
        }
        versions.map { it.packId }.distinct().forEach(::prune)
    }

    private fun prune(packId: String) = q.prunePackHistory(packId, PackHistory.PER_PACK.toLong(), PackHistory.TOTAL.toLong())

    private fun Pack_history.matches(pack: Pack, cover: String?, shas: String) =
        name == pack.name && rating == pack.rating && cover_sha == cover && sticker_shas == shas

    companion object {
        const val SENT = "SENT"
        const val CHANGED = "CHANGED"

        fun version(row: Pack_history) = PackVersion(row.id, row.pack_id, row.name, row.publisher, StickerKind.valueOf(row.kind),
            Rating.valueOf(row.rating), row.reason == SENT, row.cover_sha, row.sticker_shas.split(' ').filter { it.isNotEmpty() },
            row.made_at)
    }
}
