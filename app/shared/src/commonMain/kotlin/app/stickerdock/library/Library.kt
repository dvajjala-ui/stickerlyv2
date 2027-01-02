package app.stickerdock.library

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import app.stickerdock.core.AutoTags
import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Tags
import app.stickerdock.core.Webp
import app.stickerdock.db.Pack
import app.stickerdock.db.PackSummaries
import app.stickerdock.db.ShelfPacks
import app.stickerdock.db.Sticker
import app.stickerdock.db.StickerDatabase
import app.stickerdock.sync.AccountLike
import app.stickerdock.sync.LikeChange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Review A25: every row write (an import adds one sticker at a time) invalidates each live query, and each
 * invalidation re-ran the whole grid query. The first run is immediate; later invalidations arriving within
 * [ms] collapse into one re-run, placed *before* the query executes so the database work is what shrinks.
 */
@OptIn(FlowPreview::class)
internal fun <T : Any> Flow<app.cash.sqldelight.Query<T>>.settled(ms: Long = 150): Flow<app.cash.sqldelight.Query<T>> = flow {
    var first = true
    emitAll(debounce { if (first) { first = false; 0L } else ms })
}

/** Platform storage for sticker bytes, one file per sticker id. */
interface StickerFiles {
    fun write(id: String, bytes: ByteArray)
    fun read(id: String): ByteArray?
    fun delete(id: String)
    /** Absolute path usable by image loaders. */
    fun path(id: String): String
}

/** Fired after packs change so WhatsApp's provider observers refresh. */
fun interface PackChangeListener { fun onPacksChanged(packIds: Collection<String>) }

enum class Origin { IMPORT, CREATE, DISCOVER, SHARE, RESTORE }

data class StickerItem(
    val id: String,
    val sha256: String,
    val kind: StickerKind,
    val rating: Rating,
    val vault: Boolean,
    val bytes: Long,
    val frames: Int,
    val label: String,
    val tags: String,
    val emojis: String,
    val origin: String,
    val originRef: String?,
    val favorite: Boolean,
    val createdAt: Long,
    /** Words the phone read on the sticker (search and WhatsApp emoji hints only). */
    val autoTags: String = "",
    /** Caption the phone read on the sticker; used while the user hasn't named it. */
    val autoCaption: String = "",
) {
    /** The user's name, else the caption read on it, else its tags. WhatsApp file names ("STK-…-WA0008") don't count. */
    val description: String get() = AutoTags.displayName(label).ifBlank { autoCaption }.ifBlank { tags }

    /** What to call the sticker on screen. */
    val title: String get() = AutoTags.displayName(label).ifBlank { autoCaption }.ifBlank { tags.substringBefore(' ').ifBlank { "Sticker" } }

    /**
     * What a screen reader says for the sticker (phone check 8 Dec: uncaptioned ones were all just "Sticker"):
     * its name or the caption read on it; else its first search words and emojis; else the pack it is in.
     */
    fun spokenName(packName: String? = null): String {
        val named = AutoTags.displayName(label).ifBlank { autoCaption }.trim()
        if (named.isNotEmpty()) return named
        val what = if (kind == StickerKind.ANIMATED) "Moving sticker" else "Sticker"
        val hints = spokenHints()
        return when {
            hints.isNotEmpty() -> "$what: ${hints.joinToString(", ")}"
            !packName.isNullOrBlank() -> "$what from ${PackNames.clean(packName)}"
            else -> what
        }
    }

    /** No name, caption, search words or emojis: only the pack it is in can tell it apart ([spokenName]). */
    val wordless: Boolean get() = AutoTags.displayName(label).ifBlank { autoCaption }.isBlank() && spokenHints().isEmpty()

    private fun spokenHints(): List<String> {
        val words = (Tags.split(tags) + Tags.split(autoTags)).distinct().take(3)
        return words + emojis.split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(if (words.isEmpty()) 3 else 1)
    }
    val whatsAppEmojis: List<String> get() = Tags.whatsAppEmojis(emojis, AutoTags.displayName(label).ifBlank { autoCaption }, "$tags $autoTags")
}

data class PackInfo(
    val id: String,
    val name: String,
    val publisher: String,
    val kind: StickerKind,
    val rating: Rating,
    val vault: Boolean,
    val count: Int,
    val onShelf: Boolean,
    val dataVersion: Long,
    val trayStickerId: String?,
    val origin: String,
    val remoteId: String?,
    val followUpdates: Boolean,
    val updatedAt: Long,
) {
    val whatsAppReady: Boolean get() = count in StickerRules.MIN_PACK..StickerRules.MAX_PACK
    /** Saved from Discover (remoteId is a Discover pack id). Packs from other sticker apps carry an "app:" key instead. */
    val fromDiscover: Boolean get() = remoteId != null && !remoteId.startsWith(Library.APP_PACK_PREFIX)
    val fromOtherApp: Boolean get() = remoteId?.startsWith(Library.APP_PACK_PREFIX) == true
}

sealed interface AddResult {
    data class Added(val id: String, val restored: Boolean = false) : AddResult
    data class Duplicate(val id: String) : AddResult
    data class Rejected(val reason: String) : AddResult
}

data class PackAddResult(val added: List<String>, val skipped: Map<String, String>)

/** A week of use for Home's recap: stickers used, stickers saved, and the most used ones. */
data class StickerWeek(val used: Long, val added: Long, val top: List<StickerItem>)

/** Library grid order. Search results keep their own relevance order. */
enum class StickerSort(val label: String) { NEWEST("Newest"), USED("Most used"), OLDEST("Oldest"), NAME("A to Z") }

data class StickerFilter(
    val query: String = "",
    val kind: StickerKind? = null,
    val favoritesOnly: Boolean = false,
    /** Only stickers you have sent, newest send first (Profile's Sent tile, TODO 11); [sort] is not used then. */
    val sentOnly: Boolean = false,
    val includeAdult: Boolean = false,
    val vault: Boolean = false,
    val limit: Int = 600,
    val sort: StickerSort = StickerSort.NEWEST,
    /** Search also forgives one typing slip per word ([Tags.typoRank]); such matches come after the exact ones. */
    val typos: Boolean = true,
)

/** Near-identical stickers; [keeper] is the one to keep (in most packs, then most used, favourite, oldest). */
data class DuplicateGroup(val keeper: StickerItem, val others: List<StickerItem>)

/** What [Library.mergeDuplicates] changed, so [Library.undoMerge] can put it back. */
data class MergeResult(
    val keeperId: String,
    val removed: List<String>,
    /** Packs the keeper joined in place of a removed copy. */
    val addedTo: List<String>,
    /** Packs that now hold fewer than 3 stickers (two copies were in the same pack), so WhatsApp hides them. */
    val thinPacks: List<String>,
    /** Pack id → the copy that was its cover. */
    val trayMoves: Map<String, String>,
    /** The keeper as it was, for undo. */
    val before: KeeperState,
) {
    data class KeeperState(val useCount: Long, val favorite: Boolean, val lastUsed: Long?, val label: String, val tags: String, val emojis: String)
}

class Library(
    private val db: StickerDatabase,
    val files: StickerFiles,
    private val now: () -> Long,
    private val newId: () -> String,
    var listener: PackChangeListener? = null,
) {
    private val q get() = db.libraryQueries
    private val history = PackHistoryLog(db.libraryQueries, now, newId)

    companion object {
        /** [addSticker] reason when `undelete = false` meets a sticker the user deleted. */
        const val DELETED_BY_USER = "You deleted this sticker"
        private const val RESET_RETENTION = 30L * 24 * 60 * 60 * 1000

        /** How many of the newest stickers a search looks through for near-misses (typos). */
        const val TYPO_POOL = 2000

        /** Origin of the packs [syncSavedTray] keeps: the newest ★ Saved stickers, one pack per kind and rating. */
        const val STARRED = "STARRED"

        /** remoteId prefix of packs brought in from another sticker app: "app:<provider authority>/<pack identifier>". */
        const val APP_PACK_PREFIX = "app:"
        const val APP_ORIGIN = "APP"
        /** Packs of 30 looked up beyond what the stickers at hand need ([importWholePack]). */
        private const val MAX_PARTS = 20

        /** Origin of packs an import made (archives, the WhatsApp folder, shared stickers). */
        const val IMPORT_ORIGIN = "IMPORT"

        /** The import session that lists every converted file, whichever import it came with ([convertedSticker]). */
        private const val CONVERTED = "converted-files"
    }

    // ---------------- stickers ----------------

    /**
     * Adds already-normalized WebP bytes (platform codecs normalize before calling). Only byte-identical stickers
     * count as duplicates: [dhash] is stored for the duplicate finder, where the user reviews lookalikes (the same
     * picture with another caption is a different sticker), instead of silently dropping them (review A5).
     * A soft-deleted copy comes back as a library sticker but not into its old packs (review A6); with
     * [undelete] false it stays deleted and the add is rejected.
     */
    fun addSticker(
        bytes: ByteArray,
        origin: Origin,
        originRef: String? = null,
        label: String = "",
        tags: String = "",
        emojis: String = "",
        rating: Rating = Rating.GENERAL,
        vault: Boolean = false,
        dhash: Long? = null,
        undelete: Boolean = true,
    ): AddResult {
        val info = Webp.inspect(bytes) ?: return AddResult.Rejected("Not a WebP sticker")
        val kind = if (info.animated) StickerKind.ANIMATED else StickerKind.STATIC
        StickerRules.problem(kind, info, bytes.size)?.let { return AddResult.Rejected(it) }
        val sha = Sha256.hex(bytes)
        q.stickerBySha(sha).executeAsOneOrNull()?.let { existing ->
            if (existing.deleted_at != null) {
                if (!undelete) return AddResult.Rejected(DELETED_BY_USER)
                val changed = q.transactionWithResult {
                    val stamp = now()
                    val reset = q.resetEntryById(existing.id).executeAsOneOrNull()
                    val fromReset = reset != null && reset.deleted_at == existing.deleted_at && reset.expires_at > stamp
                    if (fromReset) {
                        if (files.read(existing.id)?.let(Sha256::hex) != sha) files.write(existing.id, bytes)
                    } else {
                        // Ordinary trash removes old pack places when a sticker comes back through import.
                        q.removeStickerFromPacks(existing.id)
                    }
                    q.undeleteSticker(stamp, existing.id)
                    if (existing.dhash == null && dhash != null) q.setStickerHash(dhash, existing.id)
                    if (!existing.vault && discoverLikeMatches(existing.origin, existing.origin_ref, sha, existing.rating)) {
                        q.setFavorite(true, stamp, existing.id)
                    }
                    if (fromReset) packsOf(existing.id).also { it.forEach { pack -> q.bumpPack(stamp, pack) } }
                    else emptyList()
                }
                notify(changed)
                return AddResult.Added(existing.id, restored = true)
            }
            return AddResult.Duplicate(existing.id)
        }
        val id = newId()
        files.write(id, bytes)
        try {
            val t = now()
            q.transaction {
                val favorite = !vault && discoverLikeMatches(origin.name, originRef, sha, rating.name)
                q.insertSticker(
                    id, sha, kind.name, rating.name, vault, bytes.size.toLong(), info.frames.toLong(), info.durationMs.toLong(),
                    Tags.cleanLabel(label), Tags.normalize(tags), Tags.emojis(emojis).joinToString(","),
                    origin.name, originRef?.take(200), favorite, t, t, dhash,
                )
            }
        } catch (e: Throwable) {
            files.delete(id)
            throw e
        }
        return AddResult.Added(id)
    }

    /** First-frame hash plus, for animations, frame count and duration (different animations often share a first frame). */
    private data class Fingerprint(val hash: Long, val frames: Int, val durationMs: Int) {
        fun matches(other: Fingerprint, animated: Boolean): Boolean {
            if (app.stickerdock.core.Dhash.distance(hash, other.hash) > app.stickerdock.core.Dhash.NEAR_DUPLICATE) return false
            if (!animated) return true
            val longest = maxOf(durationMs, other.durationMs).coerceAtLeast(1)
            return frames == other.frames && kotlin.math.abs(durationMs - other.durationMs) * 10 <= longest
        }
    }

    /** The library's clock (epoch ms); the UI uses it for "6mo"-style ages so tests can pin time. */
    fun nowMillis(): Long = now()

    fun sticker(id: String): StickerItem? = q.stickerById(id).executeAsOneOrNull()?.toItem()

    /** The live sticker with exactly these bytes (SHA-256 hex), so importers can skip decoding known files (review A32). */
    fun liveStickerIdBySha(sha256: String): String? = q.liveStickerIdBySha(sha256).executeAsOneOrNull()

    fun stickers(filter: StickerFilter): List<StickerItem> {
        val rows = stickerQuery(filter).executeAsList().filter { !filter.sentOnly || it.last_used_at != null }
        return if (filter.sentOnly) rows.map { it.toItem() } else withNearMisses(filter, rows.map { it.toItem() })
    }

    fun stickersFlow(filter: StickerFilter): Flow<List<StickerItem>> {
        val exact = stickerQuery(filter).asFlow().settled().mapToList(Dispatchers.Default)
            .map { rows -> rows.filter { !filter.sentOnly || it.last_used_at != null }.map { it.toItem() } }
        if (filter.sentOnly || !filter.typos || !Tags.typoCandidate(filter.query)) return exact
        return exact.map { found -> withContext(Dispatchers.Default) { withNearMisses(filter, found) } }
    }

    /**
     * Search results with near-misses added after the exact ones: stickers whose words are one typing slip away
     * from the query ("drma" finds "drama"). Same kind, favourite, 18+ and vault limits as the search itself.
     */
    private fun withNearMisses(f: StickerFilter, exact: List<StickerItem>): List<StickerItem> {
        if (!f.typos || exact.size >= f.limit || !Tags.typoCandidate(f.query)) return exact
        val have = exact.mapTo(HashSet()) { it.id }
        val near = q.browseStickers(f.kind?.name, if (f.favoritesOnly) 1L else 0L, if (f.includeAdult) 1L else 0L, f.vault,
            StickerSort.NEWEST.name, TYPO_POOL.toLong(), 0L).executeAsList().asSequence()
            .filter { it.id !in have }
            .mapNotNull { row ->
                Tags.typoRank(f.query, "${row.label} ${row.tags} ${row.auto_tags} ${row.auto_caption} ${row.origin_ref.orEmpty()}")
                    ?.let { rank -> rank to row }
            }
            .sortedBy { it.first }      // stable: newest first within a rank
            .take(f.limit - exact.size).map { it.second.toItem() }.toList()
        return if (near.isEmpty()) exact else exact + near
    }

    fun recent(limit: Int = 24, includeAdult: Boolean = false): List<StickerItem> =
        q.recentStickers(false, if (includeAdult) 1L else 0L, limit.toLong(), ::Sticker).executeAsList().map { it.toItem() }

    /**
     * Home's weekly recap (TODO 13): how many stickers were used and saved since [since], and the [top] most used of
     * the ones used. A sticker counts once however often it was sent; the vault never counts.
     */
    fun week(since: Long, includeAdult: Boolean = false, top: Int = 4): StickerWeek {
        val adult = if (includeAdult) 1L else 0L
        val counts = q.weekCounts(since = since, includeAdult = adult).executeAsOne()
        val most = q.usedSince(since = since, includeAdult = adult, limit = top.toLong(), mapper = ::Sticker).executeAsList()
        return StickerWeek(used = counts.used, added = counts.added, top = most.map { it.toItem() })
    }

    /** Discover ids of the stickers saved from Discover, deleted ones included: Home's "For you" skips them. */
    fun discoverRefs(): Set<String> = q.discoverRefs().executeAsList().filter { it.isNotEmpty() }.toSet()

    fun recentFlow(limit: Int, includeAdult: Boolean = false): Flow<List<StickerItem>> =
        q.recentStickers(false, if (includeAdult) 1L else 0L, limit.toLong(), ::Sticker)
            .asFlow().settled().mapToList(Dispatchers.Default).map { rows -> rows.map { it.toItem() } }

    fun counts(): Map<StickerKind, Long> =
        q.countStickers().executeAsList().associate { StickerKind.valueOf(it.kind) to it.n }

    fun updateMeta(id: String, label: String, tags: String, emojis: String) {
        q.transaction {
            q.updateStickerMeta(Tags.cleanLabel(label), Tags.normalize(tags), Tags.emojis(emojis).joinToString(","), now(), id)
            packsOf(id).forEach { q.bumpPack(now(), it) }
        }
        notify(packsOf(id))
    }

    fun setFavorite(id: String, favorite: Boolean) = q.transaction {
        q.setFavorite(favorite, now(), id)
        q.stickerById(id).executeAsOneOrNull()?.takeUnless { it.vault }?.let {
            val remoteId = discoverId(it.origin, it.origin_ref)
            val changed = linkedSetOf(remoteId)
            if (!favorite) {
                changed += q.discoverLikesMatchingLocal(it.rating, remoteId, it.sha256).executeAsList()
                q.deleteDiscoverLikesMatchingLocal(it.rating, remoteId, it.sha256)
            }
            changed.filter(String::isNotEmpty).forEach { liked -> q.queueLikeChange(liked, favorite, false, now()) }
        }
    }

    private fun discoverId(origin: String, ref: String?) = ref.orEmpty().takeIf { origin == Origin.DISCOVER.name }.orEmpty()

    private fun discoverLikeMatches(origin: String, ref: String?, sha: String, rating: String): Boolean =
        q.discoverLikeMatchingLocal(rating, discoverId(origin, ref), sha).executeAsOneOrNull() != null

    fun likedDiscoverIdsFlow(includeAdult: Boolean): Flow<List<String>> =
        q.likedDiscoverOnly(if (includeAdult) 1L else 0L).asFlow().settled().mapToList(Dispatchers.Default)

    fun discoverLikedFlow(remoteId: String, sha256: String?, rating: Rating): Flow<Boolean> =
        q.isDiscoverLiked(remoteId, rating.name, sha256.orEmpty()).asFlow().mapToOneOrNull(Dispatchers.Default).map { it != null }

    fun toggleDiscoverLike(remoteId: String, sha256: String?, rating: Rating) = q.transaction {
        val linkedSha = q.discoverLike(remoteId).executeAsOneOrNull()
        val sha = linkedSha ?: sha256.orEmpty()
        val liked = q.isDiscoverLiked(remoteId, rating.name, sha).executeAsOneOrNull() != null
        val time = now()
        if (liked) q.deleteDiscoverLike(remoteId) else q.insertDiscoverLike(remoteId, sha, rating.name, time)
        q.setLocalDiscoverFavorite(!liked, time, rating.name, sha, remoteId)
        q.queueLikeChange(remoteId, !liked, false, time)
    }

    // ---------------- likes across phones (sync/SyncManager sends and fetches; this phone's likes stay the truth) ----------------

    /** Sync was turned on: every like on this phone waits to be merged in. Vault stickers never count. */
    fun queueAllLikes() = q.transaction {
        q.clearLikeChanges()
        q.queueAllLikes()
    }

    fun likeChanges(): List<LikeChange> = q.likeChanges().executeAsList().map { LikeChange(it.remote_id, it.liked, it.first_merge, it.changed_at) }

    fun likeChangeCountFlow(): Flow<Long> = q.likeChangeCount().asFlow().mapToOneOrNull(Dispatchers.Default).map { it ?: 0L }

    fun clearLikeChanges() { q.clearLikeChanges() }

    /** [sent] reached the server. A sticker liked or unliked again meanwhile keeps its newer change in the queue. */
    fun likesSent(sent: List<LikeChange>) = q.transaction {
        sent.forEach { q.deleteLikeChange(it.stickerId, it.liked, it.changedAt) }
    }

    /**
     * Brings this phone in line with the account's list. Stickers with a change still waiting here are skipped: that
     * change is newer. A sticker in neither list is left alone, because the server only names what it knows, and one
     * that is in the vault here does not come back into the open likes.
     */
    fun applyAccountLikes(liked: List<AccountLike>, unliked: List<AccountLike>) = q.transaction {
        val waiting = q.likeChanges().executeAsList().mapTo(HashSet()) { it.remote_id }
        liked.filter {
            it.stickerId !in waiting && q.discoverLike(it.stickerId).executeAsOneOrNull() == null &&
                q.vaultHolds(it.sha256, it.stickerId).executeAsOneOrNull() == null
        }.forEach {
            q.insertDiscoverLike(it.stickerId, it.sha256, it.rating.name, it.likedAt)
            q.setLocalDiscoverFavorite(true, now(), it.rating.name, it.sha256, it.stickerId)
        }
        unliked.filter { it.stickerId !in waiting }.forEach {
            // Without a Discover like here, only a copy saved from this very sticker follows: the same picture that the
            // person imported and starred on this phone is theirs.
            val sha = q.discoverLike(it.stickerId).executeAsOneOrNull().orEmpty()
            if (q.isDiscoverLiked(it.stickerId, it.rating.name, sha).executeAsOneOrNull() != null) {
                q.deleteDiscoverLike(it.stickerId)
                q.setLocalDiscoverFavorite(false, now(), it.rating.name, sha, it.stickerId)
            }
        }
    }

    /** A download may have been repaired or deduplicated against an older local import with a different origin. */
    fun connectDiscoverLike(remoteId: String, id: String, rating: Rating) = q.transaction {
        val local = q.stickerById(id).executeAsOneOrNull()?.takeIf { !it.vault && it.rating == rating.name } ?: return@transaction
        if (q.discoverLike(remoteId).executeAsOneOrNull() != null) {
            q.linkDiscoverLike(local.sha256, remoteId)
            q.setFavorite(true, now(), id)
        }
    }

    /**
     * Marks stickers 18+ or general. A pack's rating follows its stickers: 18+ as soon as one is, general once none is.
     * Returns each sticker's previous rating, for undo.
     */
    fun setRating(ids: Collection<String>, rating: Rating): Map<String, Rating> {
        val previous = linkedMapOf<String, Rating>()
        q.transaction {
            val t = now()
            val packs = mutableSetOf<String>()
            ids.distinct().forEach { id ->
                val s = q.stickerById(id).executeAsOneOrNull() ?: return@forEach
                previous[id] = Rating.valueOf(s.rating)
                q.setStickerRating(rating.name, t, id)
                packs += packsOf(id)
            }
            packs.forEach { packId ->
                val adult = q.packAdultCount(packId).executeAsOne() > 0
                q.setPackRating(if (adult) Rating.ADULT.name else Rating.GENERAL.name, t, packId)
            }
        }
        return previous
    }

    /** Puts back what [setRating] returned. */
    fun restoreRatings(previous: Map<String, Rating>) {
        previous.entries.groupBy({ it.value }, { it.key }).forEach { (rating, ids) -> setRating(ids, rating) }
    }

    /**
     * Moves stickers into or out of the private vault. Vault stickers only live in vault packs (and the reverse),
     * so each sticker leaves the packs on the other side; returns those packs (WhatsApp updates them).
     */
    fun setVault(ids: Collection<String>, vault: Boolean): Set<String> {
        val left = linkedSetOf<String>()
        q.transaction {
            val t = now()
            ids.distinct().forEach { id ->
                val s = q.stickerById(id).executeAsOneOrNull() ?: return@forEach
                if (s.vault == vault) return@forEach
                q.setStickerVault(vault, t, id)
                q.packsContaining(id).executeAsList().filter { it.vault != vault }.forEach { pack ->
                    q.removeItem(pack.id, id)
                    left += pack.id
                    if (pack.tray_sticker_id == id) q.setPackTray(q.packStickers(pack.id).executeAsList().firstOrNull()?.id, t, pack.id)
                }
            }
            left.forEach { q.bumpPack(t, it) }
        }
        notify(left)
        return left
    }

    /** Packs [setVault] would take these stickers out of. */
    fun packsLeftByVaultMove(ids: Collection<String>, vault: Boolean): List<PackInfo> =
        ids.distinct().flatMap { id ->
            val s = q.stickerById(id).executeAsOneOrNull()
            if (s == null || s.vault == vault) emptyList() else q.packsContaining(id).executeAsList().filter { it.vault != vault }
        }.distinctBy { it.id }.map { it.toInfo(countOf(it.id)) }

    fun markUsed(id: String) { q.markUsed(now(), id) }

    /** Soft delete; returns affected pack ids. A pack whose cover was deleted gets a new one (review A9). Call [undoDelete] to restore. */
    fun deleteStickers(ids: Collection<String>): Set<String> {
        val affected = mutableSetOf<String>()
        q.transaction {
            ids.forEach { id ->
                q.softDeleteSticker(now(), id)
                affected += packsOf(id)
            }
            affected.forEach { packId ->
                val tray = q.packById(packId).executeAsOneOrNull()?.tray_sticker_id
                if (tray != null && tray in ids) q.setPackTray(q.packPreview(packId).executeAsList().firstOrNull()?.id, now(), packId)
                q.bumpPack(now(), packId)
            }
        }
        notify(affected)
        return affected
    }

    fun undoDelete(ids: Collection<String>) {
        val affected = mutableSetOf<String>()
        q.transaction {
            ids.forEach { id -> q.undeleteSticker(now(), id); affected += packsOf(id) }
            affected.forEach { q.bumpPack(now(), it) }
        }
        notify(affected)
    }

    /** The latest reset is recoverable for 30 days, including pack membership and the original bytes. */
    fun hasLibraryReset(): Boolean {
        val stamp = now()
        return q.resetEntries().executeAsList().any { it.expires_at > stamp }
    }

    /**
     * Copy every live non-vault sticker and verify the stored bytes before changing visibility.
     * Keep rows and pack positions in place so a restore can recover labels, source, likes and pack order.
     */
    fun clearLibraryWithBackup(): Int {
        val copied = mutableListOf<String>()
        val affected = mutableSetOf<String>()
        try {
            q.transaction {
                val started = now()
                clearExpiredReset(started)
                check(q.resetEntries().executeAsList().isEmpty()) { "Restore the last backup before clearing again." }
                val candidates = q.resetCandidates().executeAsList()
                for (sticker in candidates) {
                    val key = resetFile(sticker.id)
                    val bytes = files.read(sticker.id)
                    check(bytes != null && Sha256.hex(bytes) == sticker.sha256) { "Couldn't read every sticker." }
                    copied += key
                    files.write(key, bytes)
                    check(files.read(key)?.let(Sha256::hex) == sticker.sha256) { "Couldn't verify the backup." }
                    q.insertResetEntry(sticker.id, started, started + RESET_RETENTION)
                }
                for (sticker in candidates) {
                    q.softDeleteSticker(started, sticker.id)
                    affected += packsOf(sticker.id)
                }
                affected.forEach { q.bumpPack(started, it) }
            }
        } catch (failure: Throwable) {
            copied.forEach(files::delete)
            throw failure
        }
        notify(affected)
        return copied.size
    }

    fun restoreLibraryReset(): Int {
        val affected = mutableSetOf<String>()
        val consumed = mutableListOf<String>()
        var restored = 0
        q.transaction {
            val stamp = now()
            val entries = q.resetEntries().executeAsList().filter { it.expires_at > stamp }
            for (entry in entries) {
                val id = entry.sticker_id
                val row = q.stickerById(id).executeAsOneOrNull()
                // A sticker the person already restored or changed has its own current state.
                if (row != null && row.deleted_at == entry.deleted_at && !row.vault) {
                    val readable = files.read(id)?.let(Sha256::hex) == row.sha256
                    if (!readable) {
                        val backup = files.read(resetFile(id))
                        check(backup != null && Sha256.hex(backup) == row.sha256) { "Couldn't read the saved backup." }
                        files.write(id, backup)
                        check(files.read(id)?.let(Sha256::hex) == row.sha256) { "Couldn't verify the restored sticker." }
                    }
                    q.undeleteSticker(stamp, id)
                    affected += packsOf(id)
                    restored++
                }
                q.removeResetEntry(id)
                consumed += resetFile(id)
            }
            affected.forEach { q.bumpPack(stamp, it) }
        }
        consumed.forEach(files::delete)
        notify(affected)
        return restored
    }

    private fun clearExpiredReset(stamp: Long) {
        q.resetEntries().executeAsList().filter { it.expires_at <= stamp }.forEach { entry ->
            files.delete(resetFile(entry.sticker_id))
            q.removeResetEntry(entry.sticker_id)
        }
    }

    private fun resetFile(id: String) = "reset-$id"

    /** Permanently removes stickers soft-deleted before [before] (epoch ms) and their files. */
    fun purgeDeleted(before: Long): Int {
        val ids = q.transactionWithResult {
            clearExpiredReset(now())
            q.purgeableStickers(before).executeAsList().also { ids -> ids.forEach { q.purgeSticker(it) } }
        }
        ids.forEach(files::delete)
        return ids.size
    }

    // ---------------- packs ----------------

    fun createPack(
        name: String,
        kind: StickerKind,
        rating: Rating = Rating.GENERAL,
        vault: Boolean = false,
        origin: String = "USER",
        remoteId: String? = null,
        remoteVersion: Long? = null,
        followUpdates: Boolean = false,
        publisher: String = "StickerDock",
    ): String {
        val clean = cleanPackName(name)
        val id = newId()
        require(StickerRules.validIdentifier(id))
        val t = now()
        q.insertPack(id, clean, publisher.take(StickerRules.MAX_NAME), kind.name, rating.name, vault, origin,
            remoteId, remoteVersion, followUpdates, t, t)
        return id
    }

    fun pack(id: String): PackInfo? = q.packById(id).executeAsOneOrNull()?.let { it.toInfo(countOf(it.id)) }

    fun packByRemote(remoteId: String): PackInfo? = q.packByRemoteId(remoteId).executeAsOneOrNull()?.let { it.toInfo(countOf(it.id)) }

    fun packs(includeAdult: Boolean = false, vault: Boolean = false): List<PackInfo> =
        q.packSummaries(vault, if (includeAdult) 1L else 0L).executeAsList().map { it.toInfo() }

    fun packsFlow(includeAdult: Boolean = false, vault: Boolean = false): Flow<List<PackInfo>> =
        q.packSummaries(vault, if (includeAdult) 1L else 0L).asFlow().settled().mapToList(Dispatchers.Default)
            .map { rows -> rows.map { it.toInfo() } }

    fun packFlow(id: String): Flow<PackInfo?> =
        q.packById(id).asFlow().settled().mapToOneOrNull(Dispatchers.Default).map { it?.toInfo(countOf(it.id)) }

    fun packStickers(packId: String): List<StickerItem> = q.packStickers(packId).executeAsList().map { it.toItem() }

    fun packStickersFlow(packId: String): Flow<List<StickerItem>> =
        q.packStickers(packId).asFlow().settled().mapToList(Dispatchers.Default).map { rows -> rows.map { it.toItem() } }

    /** The pack's first five stickers, for its card. */
    fun packPreview(packId: String): List<StickerItem> = q.packPreview(packId).executeAsList().map { it.toItem() }

    /** Sticker id → the name of a pack it is in (the oldest one), for [StickerItem.spokenName]. */
    fun packNamesFlow(includeAdult: Boolean = false, vault: Boolean = false): Flow<Map<String, String>> =
        q.stickerPackNames(vault, if (includeAdult) 1L else 0L).asFlow().settled().mapToList(Dispatchers.Default)
            .map { rows -> buildMap { rows.forEach { if (it.sticker_id !in this) put(it.sticker_id, it.name) } } }

    fun packsContaining(stickerId: String): List<PackInfo> =
        q.packsContaining(stickerId).executeAsList().map { it.toInfo(countOf(it.id)) }

    /** Packs WhatsApp may read: on the shelf and holding 3–30 live stickers. */
    fun shelfPacks(): List<PackInfo> = q.shelfPacks().executeAsList().map { it.toInfo() }.filter { it.whatsAppReady }

    /** Every pack the user put on the shelf, including ones WhatsApp can't see until they hold 3–30 stickers again. */
    fun shelfFlow(): Flow<List<PackInfo>> =
        q.shelfPacks().asFlow().settled().mapToList(Dispatchers.Default).map { rows -> rows.map { it.toInfo() } }

    fun isInPack(packId: String, stickerId: String) = q.isInPack(packId, stickerId).executeAsOne() > 0

    /** The pack's cover: its chosen tray sticker while that is a live member, else its first live sticker (review A9). */
    fun coverId(packId: String): String? {
        val tray = q.packById(packId).executeAsOneOrNull()?.tray_sticker_id
        if (tray != null && q.isLiveInPack(packId, tray).executeAsOne() > 0) return tray
        return q.packPreview(packId).executeAsList().firstOrNull()?.id
    }

    data class RestoredPack(val packId: String, val created: Boolean)

    /**
     * Restores one pack from a backup without duplicating it (review A10): the pack with the backup's [sourceId] (same
     * phone) gets any missing stickers back; a pack with the same name, kind and vault that already holds all of
     * [stickerIds] is reused as is; otherwise a new pack is made, with [trayId] as its cover when it is a member.
     */
    fun restorePack(sourceId: String?, name: String, kind: StickerKind, rating: Rating, vault: Boolean,
                    stickerIds: List<String>, trayId: String?): RestoredPack {
        val ids = stickerIds.distinct()
        sourceId?.takeIf { it.isNotBlank() }?.let { q.packById(it).executeAsOneOrNull() }
            ?.takeIf { it.kind == kind.name && it.vault == vault }
            ?.let { same ->
                addToPack(same.id, ids.filterNot { isInPack(same.id, it) })
                return RestoredPack(same.id, created = false)
            }
        val clean = cleanPackName(name)
        packs(includeAdult = true, vault = vault)
            .filter { it.name == clean && it.kind == kind }
            .firstOrNull { pack -> q.packStickers(pack.id).executeAsList().map { it.id }.toSet().containsAll(ids) }
            ?.let { return RestoredPack(it.id, created = false) }
        val packId = createPack(clean, kind, rating, vault, origin = "IMPORT")
        val added = addToPack(packId, ids).added
        if (trayId != null && trayId in added && trayId != added.firstOrNull()) setTray(packId, trayId)
        return RestoredPack(packId, created = true)
    }

    /**
     * The rolling pack one-tap Save lands in, and the tray we offer to WhatsApp. A new volume starts at 30;
     * 18+ and animated saves get their own so a general pack never turns adult by accident.
     */
    fun savedPack(kind: StickerKind, rating: Rating, vault: Boolean = false): String {
        val base = buildString {
            append(if (kind == StickerKind.ANIMATED) "Saved animated" else "Saved stickers")
            if (rating == Rating.ADULT) append(" 18+")
        }
        val candidates = packs(includeAdult = true, vault = vault)
            .filter { it.origin == "SAVED" && it.kind == kind && it.rating == rating && it.vault == vault }
        candidates.firstOrNull { it.count < StickerRules.MAX_PACK }?.let { return it.id }
        val name = if (candidates.isEmpty()) base else "$base ${candidates.size + 1}"
        return createPack(name, kind, rating, vault, origin = "SAVED")
    }

    /**
     * Builds or refreshes the pack that carries the ★ Saved stickers of one kind and rating to WhatsApp, so that it
     * holds exactly [stickerIds] in that order ([SavedTray.plan] picks them), and puts it on the shelf. Nothing is
     * written when the pack already matches, so WhatsApp only reloads it after a real change. Stickers of another
     * kind, vault stickers and deleted ones are left out by [addToPack]. Returns the pack id.
     */
    fun syncSavedTray(kind: StickerKind, rating: Rating, stickerIds: List<String>): String {
        val wanted = stickerIds.distinct().take(StickerRules.MAX_PACK)
        val packId = packs(includeAdult = true).firstOrNull { it.origin == STARRED && it.kind == kind && it.rating == rating }?.id
            ?: createPack(SavedTray.packName(kind, rating), kind, rating, origin = STARRED)
        val current = q.packStickers(packId).executeAsList().map { it.id }
        if (current != wanted) {
            val gone = current.filterNot { it in wanted }
            if (gone.isNotEmpty()) removeFromPack(packId, gone)
            addToPack(packId, wanted.filterNot { it in current })
            val held = q.packStickers(packId).executeAsList().map { it.id }
            val ordered = wanted.filter { it in held }
            if (ordered != held) reorder(packId, ordered)
        }
        if (q.packById(packId).executeAsOneOrNull()?.on_shelf != true) setShelf(packId, true)
        return packId
    }

    /** What [prepareTray] added on top of the pack's own stickers. */
    data class TrayPrep(val packId: String, val padded: List<String>)

    /**
     * Makes a thin pack (1–2 stickers) WhatsApp-ready by topping it up from favourites, then recents —
     * same kind and vault, and a general pack never receives 18+ stickers. Already-ready packs return an
     * empty [TrayPrep.padded]; empty or over-full packs return null (nothing sensible to pad).
     */
    fun prepareTray(packId: String): TrayPrep? {
        val pack = q.packById(packId).executeAsOneOrNull() ?: return null
        val count = countOf(packId)
        if (count <= 0 || count > StickerRules.MAX_PACK) return null
        if (count >= StickerRules.MIN_PACK) return TrayPrep(packId, emptyList())
        val inPack = q.packStickers(packId).executeAsList().map { it.id }.toSet()
        val general = pack.rating == Rating.GENERAL.name
        val pool = (q.browseStickers(pack.kind, 1L, 1L, pack.vault, StickerSort.NEWEST.name, 100L, 0L).executeAsList() +
            q.browseStickers(pack.kind, 0L, 1L, pack.vault, StickerSort.NEWEST.name, 200L, 0L).executeAsList())
            .distinctBy { it.id }
            .filter { it.id !in inPack && (!general || it.rating == Rating.GENERAL.name) }
            .take(StickerRules.MIN_PACK - count)
        val added = addToPack(packId, pool.map { it.id }).added
        return TrayPrep(packId, added)
    }

    fun addToPack(packId: String, stickerIds: List<String>): PackAddResult {
        val pack = q.packById(packId).executeAsOneOrNull() ?: return PackAddResult(emptyList(), stickerIds.associateWith { "Pack not found" })
        val added = mutableListOf<String>()
        val skipped = linkedMapOf<String, String>()
        q.transaction {
            var count = countOf(packId)
            var position = (q.maxPosition(packId).executeAsOneOrNull()?.maxPos ?: -1L) + 1
            var adult = pack.rating == Rating.ADULT.name
            for (id in stickerIds.distinct()) {
                val s = q.stickerById(id).executeAsOneOrNull()
                when {
                    s == null || s.deleted_at != null -> skipped[id] = "Sticker not found"
                    s.kind != pack.kind -> skipped[id] = if (pack.kind == StickerKind.ANIMATED.name)
                        "Static stickers can't go in an animated pack" else "Animated stickers need an animated pack"
                    s.vault != pack.vault -> skipped[id] = if (pack.vault) "Only vault stickers go in vault packs"
                        else "Vault stickers stay in vault packs"
                    q.isInPack(packId, id).executeAsOne() > 0 -> skipped[id] = "Already in this pack"
                    count >= StickerRules.MAX_PACK -> skipped[id] = "Pack is full (30 stickers)"
                    else -> {
                        q.addItem(packId, id, position++)
                        count++
                        added += id
                        if (s.rating == Rating.ADULT.name) adult = true
                    }
                }
            }
            if (adult && pack.rating != Rating.ADULT.name) q.setPackRating(Rating.ADULT.name, now(), packId)
            if (pack.tray_sticker_id == null && added.isNotEmpty()) q.setPackTray(added.first(), now(), packId)
            if (added.isNotEmpty()) q.bumpPack(now(), packId)
            // Also when this is part of a bigger change (importWholePack): WhatsApp asks for the pack at once.
            if (added.isNotEmpty()) afterCommit { notify(listOf(packId)) }
        }
        return PackAddResult(added, skipped)
    }

    /** Splits stickers into as many packs as needed (same kind, rating and vault; ≤30 each). */
    fun autoPack(
        stickerIds: List<String>, baseName: String, origin: String = "IMPORT", publisher: String = "StickerDock",
    ): List<String> {
        val items = stickerIds.distinct().mapNotNull { q.stickerById(it).executeAsOneOrNull() }.filter { it.deleted_at == null }
        val groups = items.groupBy { Triple(it.kind, it.rating, it.vault) }
        val created = mutableListOf<String>()
        groups.forEach { (key, group) ->
            val (kind, rating, vault) = key
            group.chunked(StickerRules.MAX_PACK).forEachIndexed { index, chunk ->
                val suffix = buildString {
                    if (groups.size > 1 && kind == StickerKind.ANIMATED.name) append(" · Animated")
                    if (rating == Rating.ADULT.name) append(" · 18+")
                    if (index > 0) append(" ${index + 1}")
                }
                val packId = createPack(baseName + suffix, StickerKind.valueOf(kind), Rating.valueOf(rating), vault, origin,
                    publisher = publisher)
                addToPack(packId, chunk.map { it.id })
                created += packId
            }
        }
        return created
    }

    /**
     * Packs for an import. Received WhatsApp stickers come from hundreds of original packs, so an original
     * pack name only becomes its own pack when it has at least [minGroup] stickers; the rest are merged
     * into [fallback] packs of 30 (static and animated apart). Original names stay searchable via originRef.
     */
    fun packImported(raw: Map<String, List<String>>, fallback: String, minGroup: Int = 4): List<String> {
        // "angry [ZBTPUA]" and "My Stickers []" are Sticker.ly spellings of "angry" and "My stickers": one pack each.
        val groups = raw.entries.groupBy { PackNames.key(it.key) }.values.associate { spellings ->
            val name = PackNames.clean(spellings.maxBy { it.value.size }.key)
            name to spellings.flatMap { it.value }
        }
        val own = groups.filter { (name, ids) -> name.isNotBlank() && ids.size >= minGroup }
        val rest = groups.filterKeys { it !in own.keys }.values.flatten()
        val created = mutableListOf<String>()
        own.forEach { (name, ids) -> created += autoPack(ids, name.take(StickerRules.MAX_NAME)) }
        if (rest.isNotEmpty()) created += autoPack(rest, fallback)
        return created
    }

    /**
     * A pack from another sticker app (read the way WhatsApp reads it). The first time it becomes a pack of ours with
     * the original name and publisher; bringing it in again only adds the stickers it doesn't have yet. Stickers that
     * were already in the library (from the WhatsApp folder, say) still join it, so the pack is whole.
     */
    fun importAppPack(key: String, name: String, publisher: String, stickerIds: List<String>): String? {
        val items = stickerIds.distinct().mapNotNull { q.stickerById(it).executeAsOneOrNull() }.filter { it.deleted_at == null }
        if (items.isEmpty()) return null
        val remoteId = APP_PACK_PREFIX + key
        val existing = q.packByRemoteId(remoteId).executeAsOneOrNull()
        val packId = existing?.id ?: run {
            // A pack is one kind; the odd sticker of the other kind waits in the library.
            val kind = items.groupingBy { it.kind }.eachCount().maxBy { it.value }.key
            createPack(PackNames.clean(name).ifBlank { "Sticker pack" }, StickerKind.valueOf(kind), origin = APP_ORIGIN,
                remoteId = remoteId, publisher = publisher.ifBlank { "Sticker app" })
        }
        addToPack(packId, items.map { it.id })
        return packId
    }

    /**
     * A whole pack from outside that may hold any number of stickers, still and moving. It becomes as many packs as
     * WhatsApp needs (one kind and rating each, at most 30), split and named like [autoPack]. [key] names the pack at
     * its source: brought in again, only what its packs don't have yet is added, so an import that was cut short is
     * completed. Private vault stickers stay where they are. Returns the packs that hold it.
     * With [adopt], a pack an older version made from the same source (it kept no key) is completed too, instead of
     * getting a twin.
     */
    fun importWholePack(key: String, name: String, publisher: String, stickerIds: List<String>, adopt: Boolean = false): List<String> = q.transactionWithResult {
        val items = stickerIds.distinct().mapNotNull { q.stickerById(it).executeAsOneOrNull() }.filter { it.deleted_at == null && !it.vault }
        val groups = items.groupBy { it.kind to it.rating }
        val base = PackNames.clean(name).ifBlank { "Sticker pack" }
        groups.flatMap { (group, members) ->
            val (kind, rating) = group
            fun remoteId(part: Int, of: String = rating) = "$APP_PACK_PREFIX$key/${kind.lowercase()}/${of.lowercase()}/$part"
            fun partName(part: Int) = base + buildString {
                if (groups.size > 1 && kind == StickerKind.ANIMATED.name) append(" · Animated")
                if (rating == Rating.ADULT.name) append(" · 18+")
                if (part > 1) append(" $part")
            }
            val parts = 1..MAX_PARTS + members.size / StickerRules.MAX_PACK
            // One of the packs may have been deleted since, so all of them are looked up, not only up to a gap.
            val known = parts.mapNotNull { part -> q.packByRemoteId(remoteId(part)).executeAsOneOrNull()?.let { part to it.id } }.toMap().toMutableMap()
            if (adopt && known.isEmpty()) {
                val ids = members.map { it.id }
                for (part in parts) {
                    // Without the other kind (videos were left out before) the pack's name didn't say "Animated".
                    val names = setOf(partName(part), partName(part).replace(" · Animated", "")).map(::cleanPackName)
                    val earlier = earlierImport(names, kind, rating, ids) ?: break
                    q.adoptPack(remoteId(part), APP_ORIGIN, earlier)
                    known[part] = earlier
                }
            }
            // A sticker whose rating changed since is still in the pack of its old rating; it doesn't get a second one.
            val before = Rating.entries.filter { it.name != rating }
                .flatMap { of -> parts.mapNotNull { part -> q.packByRemoteId(remoteId(part, of.name)).executeAsOneOrNull()?.id } }
                .filter { pack -> members.any { isInPack(pack, it.id) } }
            val packs = (known.values + before).toMutableList()
            var left = members.map { it.id }.filter { id -> packs.none { isInPack(it, id) } }
            for (part in parts) {
                if (left.isEmpty()) break
                // A pack that became 18+ is out of sight with 18+ off, so nothing general goes into it, nor the reverse.
                if (known[part]?.let { q.packById(it).executeAsOne().rating != rating } == true) continue
                val packId = known[part] ?: createPack(partName(part), StickerKind.valueOf(kind), Rating.valueOf(rating),
                    origin = APP_ORIGIN, remoteId = remoteId(part), publisher = publisher).also { packs += it }
                left = left - addToPack(packId, left).added.toSet()
            }
            packs
        }.distinct()
    }

    /** A pack made by an import before imports had keys: one of [names], same kind and rating, and nothing in it but [ids]. */
    private fun earlierImport(names: List<String>, kind: String, rating: String, ids: List<String>): String? =
        q.packSummaries(false, 1L).executeAsList().firstOrNull { p ->
            p.origin == IMPORT_ORIGIN && p.remote_id == null && p.name in names && p.kind == kind && p.rating == rating &&
                q.packStickers(p.id).executeAsList().let { held -> held.isNotEmpty() && held.all { it.id in ids } }
        }?.id

    /** Imported packs [PackTidy] may touch: not in WhatsApp, not followed or from another app, not in the vault. */
    private fun tidyRows(): List<PackTidy.Row> = q.packSummaries(false, 1L).executeAsList()
        .filter { it.origin == IMPORT_ORIGIN && !it.on_shelf && it.remote_id == null }
        .map { PackTidy.Row(it.id, it.name, it.kind, it.rating, it.item_count.toInt(), it.created_at) }

    /** What [tidyImportedPacks] would do now. */
    fun importedPackTidy(): PackTidy.Summary = PackTidy.summary(PackTidy.plan(tidyRows()))

    /**
     * Cleans imported pack names and lays each group of repeated imported packs out again as full packs of 30
     * ([PackTidy]). Stickers only move between packs of their group; packs left empty are the only rows removed.
     */
    fun tidyImportedPacks(): PackTidy.Summary {
        val changed = linkedSetOf<String>()
        var renamed = 0
        var folded = 0
        q.transaction {
            PackTidy.plan(tidyRows()).forEach { group ->
                val chunks = if (group.packs.size == 1) null else group.packs
                    .flatMap { row -> q.packStickers(row.id).executeAsList().map { it.id } }.distinct()
                    .chunked(StickerRules.MAX_PACK).ifEmpty { listOf(emptyList()) }
                group.packs.forEachIndexed { index, row ->
                    if (chunks != null) {
                        val chunk = chunks.getOrNull(index)
                        if (chunk == null) {
                            q.deletePack(row.id)
                            changed += row.id
                            folded++
                            return@forEachIndexed
                        }
                        val current = q.packStickers(row.id).executeAsList().map { it.id }
                        if (current != chunk) {
                            current.filterNot { it in chunk }.forEach { q.removeItem(row.id, it) }
                            chunk.forEachIndexed { position, id ->
                                q.addItem(row.id, id, position.toLong())
                                q.setItemPosition(position.toLong(), row.id, id)
                            }
                            val tray = q.packById(row.id).executeAsOneOrNull()?.tray_sticker_id
                            if (tray != null && tray !in chunk) q.setPackTray(chunk.firstOrNull(), now(), row.id)
                            else q.bumpPack(now(), row.id)
                            changed += row.id
                        }
                    }
                    val name = group.nameAt(index)
                    if (name != row.name) {
                        q.renamePack(name, now(), row.id)
                        changed += row.id
                        renamed++
                    }
                }
            }
        }
        notify(changed)
        return PackTidy.Summary(renamed, folded)
    }

    fun removeFromPack(packId: String, stickerIds: Collection<String>) {
        q.transaction {
            stickerIds.forEach { q.removeItem(packId, it) }
            val pack = q.packById(packId).executeAsOneOrNull()
            if (pack?.tray_sticker_id != null && pack.tray_sticker_id in stickerIds) {
                q.setPackTray(q.packStickers(packId).executeAsList().firstOrNull()?.id, now(), packId)
            }
            q.bumpPack(now(), packId)
        }
        notify(listOf(packId))
    }

    /** Checks hidden members too, so undoing a library deletion cannot restore a removed pack membership. */
    fun packStickerIdsMatching(packId: String, remoteRefs: Set<String>, hashes: Set<String>): List<String> {
        if (remoteRefs.isEmpty() && hashes.isEmpty()) return emptyList()
        return q.packStickerIdentity(packId).executeAsList().filter { sticker ->
            (sticker.origin == Origin.DISCOVER.name && sticker.origin_ref?.let(remoteRefs::contains) == true) ||
                sticker.sha256 in hashes
        }.map { it.id }
    }

    fun reorder(packId: String, orderedIds: List<String>) {
        q.transaction {
            orderedIds.forEachIndexed { index, id -> q.setItemPosition(index.toLong(), packId, id) }
            q.bumpPack(now(), packId)
        }
        notify(listOf(packId))
    }

    fun renamePack(packId: String, name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ").take(StickerRules.MAX_NAME)
        require(clean.isNotBlank()) { "Name the pack" }
        q.renamePack(clean, now(), packId)
        notify(listOf(packId))
    }

    fun setTray(packId: String, stickerId: String) {
        require(isInPack(packId, stickerId)) { "Choose a sticker from this pack" }
        q.setPackTray(stickerId, now(), packId)
        notify(listOf(packId))
    }

    fun setShelf(packId: String, onShelf: Boolean) {
        if (onShelf && q.packById(packId).executeAsOneOrNull()?.vault == true) return
        q.setPackShelf(onShelf, now(), packId)
        if (onShelf) history.record(packId, sent = true)
        notify(listOf(packId))
    }

    fun bump(packId: String) {
        q.bumpPack(now(), packId)
        notify(listOf(packId))
    }

    fun setRemoteVersion(packId: String, version: Long) { q.setPackRemoteVersion(version, now(), packId) }

    /** Discover packs: whether new stickers the publisher adds arrive by themselves. */
    fun setFollowUpdates(packId: String, follow: Boolean) { q.setPackFollow(follow, now(), packId) }

    fun remoteVersion(packId: String): Long? = q.packById(packId).executeAsOneOrNull()?.remote_version

    /**
     * Discover sticker ids a followed pack has already offered. Updates only bring ids not in here, so stickers the
     * user removed from the pack or deleted don't come back with the next version (review A7).
     */
    fun remoteOffered(packId: String): Set<String> = q.remoteOffered(packId).executeAsList().toSet()

    fun recordRemoteOffered(packId: String, remoteStickerIds: Collection<String>) {
        q.transaction { remoteStickerIds.forEach { q.insertRemoteOffer(packId, it) } }
    }

    /** Deletes the pack only; its stickers stay in the library. */
    fun deletePack(packId: String) {
        q.deletePack(packId)
        notify(listOf(packId))
    }

    /** Deletes several packs at once ([deletePack]); every sticker stays in the library. */
    fun deletePacks(packIds: Collection<String>) {
        val ids = packIds.distinct()
        q.transaction { ids.forEach { q.deletePack(it) } }
        notify(ids)
    }

    /** Why [mergePacks] can't join these packs into one, or null when it can. Worded for the person picking them. */
    fun mergeProblem(packIds: List<String>): String? {
        val packs = packIds.distinct().mapNotNull { q.packById(it).executeAsOneOrNull() }
        if (packs.size < 2) return "Pick two or more packs to merge"
        if (packs.map { it.kind }.distinct().size > 1) return "Still and moving stickers can't share a pack"
        if (packs.map { it.vault }.distinct().size > 1) return "Vault packs only merge with other vault packs"
        val total = mergedStickers(packs.map { it.id }).size
        if (total > StickerRules.MAX_PACK) return "Together they hold $total stickers, and a pack takes ${StickerRules.MAX_PACK}"
        return null
    }

    /** The stickers [packIds] hold together, in pack order, each once. */
    private fun mergedStickers(packIds: List<String>): List<String> =
        packIds.flatMap { id -> q.packStickers(id).executeAsList().map { it.id } }.distinct()

    data class PackMerge(val packId: String, val added: Int, val removedPacks: Int)

    /**
     * Joins [packIds] into the first one, which keeps its id (and so its place in WhatsApp) and takes [name]. Its own
     * stickers come first, then each other pack's in order. The other packs are deleted once their stickers are in;
     * no sticker is deleted. The merged pack is the person's own now, so it stops taking Discover updates. Changes
     * nothing and returns null when [mergeProblem] objects.
     */
    fun mergePacks(packIds: List<String>, name: String): PackMerge? {
        val ids = packIds.distinct()
        if (mergeProblem(ids) != null) return null
        val target = ids.first()
        val others = ids.drop(1)
        var added = 0
        q.transaction {
            added = addToPack(target, mergedStickers(others).filterNot { isInPack(target, it) }).added.size
            val clean = cleanPackName(name)
            if (q.packById(target).executeAsOne().name != clean) q.renamePack(clean, now(), target)
            q.setPackFollow(false, now(), target)
            others.forEach { q.deletePack(it) }
        }
        notify(ids)
        return PackMerge(target, added, others.size)
    }

    // ---------------- pack history (what a pack held when it went to WhatsApp, and after later changes) ----------------

    /** Newest first. Never holds a vault pack. */
    fun packHistory(includeAdult: Boolean): List<PackVersion> =
        q.packHistory(if (includeAdult) 1L else 0L).executeAsList().map(PackHistoryLog::version)

    fun packHistoryFlow(includeAdult: Boolean): Flow<List<PackVersion>> =
        q.packHistory(if (includeAdult) 1L else 0L).asFlow().settled().mapToList(Dispatchers.Default)
            .map { rows -> rows.map(PackHistoryLog::version) }

    /** The stickers of [version] that are still in the library, in pack order. One moved to the vault since stays out. */
    fun versionStickers(version: PackVersion): List<StickerItem> = version.stickerShas
        .mapNotNull { q.stickerBySha(it).executeAsOneOrNull() }.filter { it.deleted_at == null && !it.vault }.map { it.toItem() }

    /**
     * Makes a new pack from an old version; the pack it came from is not touched. A sticker deleted in the last days
     * whose file is still here comes back. Null when none of its stickers are left.
     */
    fun restoreVersion(versionId: String): RestoredVersion? {
        val version = q.packHistoryById(versionId).executeAsOneOrNull()?.let(PackHistoryLog::version) ?: return null
        val rows = version.stickerShas.mapNotNull { q.stickerBySha(it).executeAsOneOrNull() }.filter { !it.vault }
        if (rows.isEmpty()) return null
        val packId = q.transactionWithResult {
            rows.filter { it.deleted_at != null }.forEach {
                q.removeStickerFromPacks(it.id)   // as in addSticker: back in the library, not in its old packs
                q.undeleteSticker(now(), it.id)
            }
            val taken = packs(includeAdult = true).any { it.name == version.name }
            val name = if (taken) version.name.take(StickerRules.MAX_NAME - 11) + " (restored)" else version.name
            val id = createPack(name, version.kind, version.rating, publisher = version.publisher)
            addToPack(id, rows.map { it.id })
            rows.firstOrNull { it.sha256 == version.coverSha }?.let { if (isInPack(id, it.id)) setTray(id, it.id) }
            id
        }
        return RestoredVersion(packId, version.stickerShas.size - countOf(packId))
    }

    /** Pack history from a cloud backup; what this phone already has stays as it is. */
    fun addPackHistory(versions: List<PackVersion>) = q.transaction { history.add(versions) }

    // ---------------- auto tags ----------------

    data class AutoTagJob(val id: String, val emojis: String, val label: String)
    data class AutoTagProgress(val done: Int, val total: Int) { val remaining get() = total - done }

    /** Stickers whose words haven't been read with the current rules yet (never-read first, then most used). */
    fun autoTagQueue(limit: Int = 50): List<AutoTagJob> =
        q.autoTagQueue(AutoTags.VERSION.toLong(), limit.toLong()).executeAsList().map { AutoTagJob(it.id, it.emojis, it.label) }

    /**
     * Stores what the phone read on a sticker: search words and the caption, both apart from the user's own name and
     * tags (shown only while the user hasn't named it). Call with empty text and labels when a sticker can't be read,
     * so it isn't retried until the rules change ([AutoTags.VERSION]).
     */
    fun applyAutoTags(id: String, recognizedText: String, imageLabels: List<String>, captionText: String? = null) {
        val row = q.stickerById(id).executeAsOneOrNull() ?: return
        val words = AutoTags.build(recognizedText, imageLabels, row.emojis)
        val caption = AutoTags.captionFrom(captionText ?: recognizedText)?.let(Tags::cleanLabel).orEmpty()
        q.setAutoTags(words, caption, now(), AutoTags.VERSION.toLong(), id)
    }

    fun autoTagProgress(): AutoTagProgress = q.autoTagCounts(AutoTags.VERSION.toLong()).executeAsOne().let { AutoTagProgress(it.done.toInt(), it.total.toInt()) }

    // ---------------- duplicates ----------------

    /** Stickers saved before perceptual hashes existed; the platform hashes them with [setHash]. */
    fun missingHashes(limit: Int = 200): List<String> = q.stickersMissingHash(limit.toLong()).executeAsList()

    fun setHash(id: String, dhash: Long) {
        q.setStickerHash(dhash, id)
    }

    /**
     * Groups of near-identical stickers (same kind and rating; animations must also match in frames and duration).
     * Only stickers with a hash take part. Biggest groups first.
     */
    fun findDuplicates(includeAdult: Boolean = true, vault: Boolean = false): List<DuplicateGroup> {
        val rows = q.stickerFingerprints(vault, if (includeAdult) 1L else 0L).executeAsList()
        val groups = mutableListOf<DuplicateGroup>()
        rows.groupBy { it.kind to it.rating }.forEach { (key, list) ->
            val animated = key.first == StickerKind.ANIMATED.name
            val prints = list.map { Fingerprint(requireNotNull(it.dhash), it.frame_count.toInt(), it.duration_ms.toInt()) }
            val parent = IntArray(list.size) { it }
            fun root(i: Int): Int { var x = i; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
            for (i in list.indices) for (j in i + 1 until list.size) {
                if (prints[i].matches(prints[j], animated)) { val a = root(i); val b = root(j); if (a != b) parent[b] = a }
            }
            list.indices.groupBy(::root).values.filter { it.size > 1 }.forEach { members ->
                val ranked = members.sortedWith(compareByDescending<Int> { list[it].pack_count }.thenByDescending { list[it].use_count }
                    .thenByDescending { list[it].favorite }.thenBy { list[it].created_at })
                val keeper = ranked.first()
                // Chains (A≈B≈C) can link stickers that differ; only offer copies that match the keeper itself.
                val copies = ranked.drop(1).filter { prints[it].matches(prints[keeper], animated) }
                if (copies.isNotEmpty()) {
                    val items = (listOf(keeper) + copies).mapNotNull { sticker(list[it].id) }
                    if (items.size > 1) groups += DuplicateGroup(items.first(), items.drop(1))
                }
            }
        }
        return groups.sortedByDescending { it.others.size }
    }

    /**
     * Keeps [keeperId] and removes [otherIds]: the keeper takes each copy's place in its packs (same position, so
     * WhatsApp order holds), its use count, favourite and words. Copies are soft-deleted, so [undoMerge] restores all.
     */
    fun mergeDuplicates(keeperId: String, otherIds: List<String>): MergeResult {
        val affected = linkedSetOf<String>()
        val result = q.transactionWithResult {
            val keeper = q.stickerById(keeperId).executeAsOne()
            val copies = otherIds.distinct().filter { it != keeperId }.mapNotNull { q.stickerById(it).executeAsOneOrNull() }
                .filter { it.deleted_at == null && it.kind == keeper.kind && it.vault == keeper.vault }
            val keeperPacks = packsOf(keeperId).toMutableSet()
            affected += keeperPacks
            copies.forEach { affected += packsOf(it.id) }
            val countBefore = affected.associateWith { countOf(it) }
            val addedTo = mutableListOf<String>()
            val trayMoves = mutableMapOf<String, String>()
            val t = now()
            copies.forEach { copy ->
                q.packPositionsOf(copy.id).executeAsList().forEach { row ->
                    if (keeperPacks.add(row.pack_id)) { q.addItem(row.pack_id, keeperId, row.position); addedTo += row.pack_id }
                    if (q.packById(row.pack_id).executeAsOneOrNull()?.tray_sticker_id == copy.id) {
                        trayMoves[row.pack_id] = copy.id
                        q.setPackTray(keeperId, t, row.pack_id)
                    }
                }
                q.softDeleteSticker(t, copy.id)
            }
            val all = listOf(keeper) + copies
            q.absorbSticker(
                useCount = all.sumOf { it.use_count },
                favorite = all.any { it.favorite },
                lastUsed = all.mapNotNull { it.last_used_at }.maxOrNull(),
                label = keeper.label.ifBlank { copies.firstOrNull { it.label.isNotBlank() }?.label.orEmpty() },
                tags = Tags.normalize(all.joinToString(" ") { it.tags }),
                emojis = Tags.emojis(all.joinToString(" ") { it.emojis.replace(',', ' ') }, max = 12).distinct()
                    .take(StickerRules.MAX_EMOJIS).joinToString(","),
                now = t, id = keeperId,
            )
            affected.forEach { q.bumpPack(t, it) }
            val thin = affected.filter { (countBefore[it] ?: 0) >= StickerRules.MIN_PACK && countOf(it) < StickerRules.MIN_PACK }
            MergeResult(keeperId, copies.map { it.id }, addedTo, thin, trayMoves,
                MergeResult.KeeperState(keeper.use_count, keeper.favorite, keeper.last_used_at, keeper.label, keeper.tags, keeper.emojis))
        }
        notify(affected)
        return result
    }

    fun undoMerge(result: MergeResult) {
        val affected = mutableSetOf<String>()
        q.transaction {
            val t = now()
            result.addedTo.forEach { q.removeItem(it, result.keeperId); affected += it }
            result.removed.forEach { id -> q.undeleteSticker(t, id); affected += packsOf(id) }
            result.trayMoves.forEach { (packId, stickerId) -> q.setPackTray(stickerId, t, packId) }
            with(result.before) { q.absorbSticker(useCount, favorite, lastUsed, label, tags, emojis, t, result.keeperId) }
            affected += packsOf(result.keeperId)
            affected.forEach { q.bumpPack(t, it) }
        }
        notify(affected)
    }

    // ---------------- import journal (resumable imports) ----------------

    data class ImportSession(val id: String, val source: String, val mode: String, val state: String, val message: String?)
    data class ImportTotals(val added: Int, val duplicates: Int, val rejected: Int) { val scanned get() = added + duplicates + rejected }

    fun startImport(source: String, mode: String): String {
        val id = newId()
        q.insertImportSession(id, source, mode, now(), now())
        return id
    }

    fun importSession(id: String): ImportSession? =
        q.importSessionById(id).executeAsOneOrNull()?.let { ImportSession(it.id, it.source, it.mode, it.state, it.message) }

    fun activeImports(): List<ImportSession> =
        q.activeImportSessions().executeAsList().map { ImportSession(it.id, it.source, it.mode, it.state, it.message) }

    /** The unfinished session for [source] (paused or cut short) if there is one, else a new session. */
    fun startOrResumeImport(source: String, mode: String): String {
        val open = q.activeImportSessions().executeAsList().firstOrNull { it.source == source && it.mode == mode }
            ?: return startImport(source, mode)
        setImportState(open.id, "RUNNING")
        return open.id
    }

    fun importedKeys(sessionId: String): MutableSet<String> = q.importItemKeys(sessionId).executeAsList().toMutableSet()

    /** One indexed lookup instead of loading every key of the session per file (review A31). */
    fun isImported(sessionId: String, key: String): Boolean = q.importItemExists(sessionId, key).executeAsOne() > 0

    fun recordImport(sessionId: String, key: String, result: AddResult, group: String?, bytes: Int) {
        val (outcome, stickerId, reason) = when (result) {
            is AddResult.Added -> Triple("ADDED", result.id, null)
            is AddResult.Duplicate -> Triple("DUPLICATE", result.id, null)
            is AddResult.Rejected -> Triple("REJECTED", null, result.reason)
        }
        q.insertImportItem(sessionId, key, outcome, stickerId, group, reason?.take(200), bytes.toLong())
    }

    fun recordRejected(sessionId: String, key: String, reason: String, bytes: Int) {
        q.insertImportItem(sessionId, key, "REJECTED", null, null, reason.take(200), bytes.toLong())
    }

    fun importTotals(sessionId: String): ImportTotals {
        val rows = q.importTotals(sessionId).executeAsList().associate { it.outcome to it.n.toInt() }
        return ImportTotals(rows["ADDED"] ?: 0, rows["DUPLICATE"] ?: 0, rows["REJECTED"] ?: 0)
    }

    /** Stickers newly added by a session, grouped by their original pack/folder name. */
    fun importedGroups(sessionId: String): Map<String, List<String>> =
        q.importAddedGroups(sessionId).executeAsList()
            .groupBy({ it.group_key ?: "" }, { requireNotNull(it.sticker_id) })

    /**
     * The live sticker an earlier import made from the file with this SHA-256. Making one from a video takes seconds
     * and the result has other bytes, so what came of each file is written down ([rememberConverted]).
     */
    fun convertedSticker(fileSha: String): String? = q.convertedSticker(CONVERTED, fileSha).executeAsOneOrNull()

    fun rememberConverted(fileSha: String, stickerId: String, bytes: Int) = q.transaction {
        if (q.importSessionById(CONVERTED).executeAsOneOrNull() == null) {
            q.insertImportSession(CONVERTED, "", "ARCHIVE", now(), now())
            q.setImportState("DONE", null, now(), CONVERTED)
        }
        q.insertImportItem(CONVERTED, fileSha, "ADDED", stickerId, null, null, bytes.toLong())
    }

    fun setImportState(sessionId: String, state: String, message: String? = null) {
        q.setImportState(state, message, now(), sessionId)
    }

    // ---------------- internals ----------------

    internal val queries get() = q

    fun <T> transaction(block: () -> T): T = q.transactionWithResult { block() }

    private fun stickerQuery(f: StickerFilter) = if (f.sentOnly && Tags.searchPattern(f.query) == null) {
        q.recentStickers(f.vault, if (f.includeAdult) 1L else 0L, f.limit.toLong(), ::Sticker)
    } else Tags.searchPattern(f.query)?.let { pattern ->
        q.searchStickers(f.vault, if (f.includeAdult) 1L else 0L, f.kind?.name, if (f.favoritesOnly) 1L else 0L, pattern, f.limit.toLong())
    } ?: q.browseStickers(f.kind?.name, if (f.favoritesOnly) 1L else 0L, if (f.includeAdult) 1L else 0L, f.vault,
        f.sort.name, f.limit.toLong(), 0L)

    private fun cleanPackName(name: String) = name.trim().replace(Regex("\\s+"), " ").take(StickerRules.MAX_NAME).ifBlank { "My stickers" }

    private fun countOf(packId: String) = q.countItems(packId).executeAsOne().toInt()

    private fun packsOf(stickerId: String) = q.packsContaining(stickerId).executeAsList().map { it.id }

    private fun notify(packIds: Collection<String>) {
        packIds.forEach { history.record(it, sent = false) }
        if (packIds.isNotEmpty()) listener?.onPacksChanged(packIds)
    }

    private fun Sticker.toItem() = StickerItem(
        id, sha256, StickerKind.valueOf(kind), Rating.valueOf(rating), vault, byte_size, frame_count.toInt(),
        label, tags, emojis, origin, origin_ref, favorite, created_at, auto_tags, auto_caption,
    )

    private fun Pack.toInfo(count: Int) = PackInfo(
        id, name, publisher, StickerKind.valueOf(kind), Rating.valueOf(rating), vault, count, on_shelf, data_version,
        tray_sticker_id, origin, remote_id, follow_updates, updated_at,
    )

    private fun PackSummaries.toInfo() = PackInfo(
        id, name, publisher, StickerKind.valueOf(kind), Rating.valueOf(rating), vault, item_count.toInt(), on_shelf,
        data_version, tray_sticker_id, origin, remote_id, follow_updates, updated_at,
    )

    private fun ShelfPacks.toInfo() = PackInfo(
        id, name, publisher, StickerKind.valueOf(kind), Rating.valueOf(rating), vault, item_count.toInt(), on_shelf,
        data_version, tray_sticker_id, origin, remote_id, follow_updates, updated_at,
    )
}
