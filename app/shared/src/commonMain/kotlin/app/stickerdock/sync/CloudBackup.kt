package app.stickerdock.sync

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackInfo
import app.stickerdock.library.PackVersion
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import kotlinx.serialization.Serializable

/** What a cloud backup says. [discover] is set on a sticker that lives on Discover: it is named, not copied. */
@Serializable
internal data class BackupManifest(
    val schema: String,
    val stickers: List<BackupSticker>,
    val packs: List<BackupPack>,
    val history: List<BackupVersion> = emptyList(),
) {
    companion object { const val SCHEMA = "stickerdock.cloud.v1" }
}

@Serializable
internal data class BackupSticker(
    val sha256: String,
    val discover: String? = null,
    val label: String = "",
    val tags: String = "",
    val emojis: String = "",
    val adult: Boolean = false,
    val favorite: Boolean = false,
)

@Serializable
internal data class BackupPack(
    val id: String,
    val name: String,
    val animated: Boolean = false,
    val adult: Boolean = false,
    val shelf: Boolean = false,
    val cover: String? = null,
    val stickers: List<String>,
)

@Serializable
internal data class BackupVersion(
    val id: String,
    val pack: String,
    val name: String,
    val publisher: String = "",
    val animated: Boolean = false,
    val adult: Boolean = false,
    val sent: Boolean = false,
    val cover: String? = null,
    val stickers: List<String>,
    val at: Long,
)

/** What to put on the server: the [manifest], and the [files] it needs there (hash to the sticker's id on this phone). */
internal data class BackupPlan(val manifest: BackupManifest, val files: Map<String, String>, val bytes: Long)

internal object CloudBackup {
    fun plan(library: Library, unreadable: Set<String> = emptySet()): BackupPlan = plan(
        library.stickers(StickerFilter(includeAdult = true, vault = false, limit = Int.MAX_VALUE)),
        library.packs(includeAdult = true).map { it to library.packStickers(it.id) },
        library.packHistory(includeAdult = true),
        unreadable,
    )

    /**
     * The one place that decides what leaves the phone. The private vault never does: not a vault sticker, not a vault
     * pack, and not the hash of a sticker that was moved to the vault after its pack was recorded in the history.
     * [unreadable] stickers (their file is missing) are left out as well, so a backup never promises what it lacks.
     */
    fun plan(stickers: List<StickerItem>, packs: List<Pair<PackInfo, List<StickerItem>>>, history: List<PackVersion>,
             unreadable: Set<String> = emptySet()): BackupPlan {
        val kept = stickers.filter { !it.vault && it.sha256 !in unreadable }.distinctBy { it.sha256 }
        val hashes = kept.mapTo(HashSet()) { it.sha256 }
        val (named, copied) = kept.partition { it.discoverId() != null }
        val manifest = BackupManifest(
            schema = BackupManifest.SCHEMA,
            stickers = (named + copied).map {
                BackupSticker(it.sha256, it.discoverId(), it.label, it.tags, it.emojis, it.rating == Rating.ADULT, it.favorite)
            },
            // The ★ Saved pack is rebuilt from the favourites on the other phone.
            packs = packs.filter { (pack, _) -> !pack.vault && pack.origin != Library.STARRED }.mapNotNull { (pack, items) ->
                val members = items.filter { it.sha256 in hashes }
                if (members.isEmpty()) null else BackupPack(pack.id, pack.name, pack.kind == StickerKind.ANIMATED,
                    pack.rating == Rating.ADULT, pack.onShelf, members.firstOrNull { it.id == pack.trayStickerId }?.sha256, members.map { it.sha256 })
            },
            history = history.mapNotNull { version ->
                val members = version.stickerShas.filter { it in hashes }
                if (members.isEmpty()) null else BackupVersion(version.id, version.packId, version.name, version.publisher,
                    version.kind == StickerKind.ANIMATED, version.rating == Rating.ADULT, version.sent,
                    version.coverSha?.takeIf { it in hashes }, members, version.madeAt)
            },
        )
        return BackupPlan(manifest, copied.associate { it.sha256 to it.id }, copied.sumOf { it.bytes })
    }

    private fun StickerItem.discoverId(): String? = originRef?.takeIf { origin == Origin.DISCOVER.name && DiscoverRules.isId(it) }

    fun versions(manifest: BackupManifest): List<PackVersion> = manifest.history.map {
        PackVersion(it.id, it.pack, it.name, it.publisher, if (it.animated) StickerKind.ANIMATED else StickerKind.STATIC,
            if (it.adult) Rating.ADULT else Rating.GENERAL, it.sent, it.cover, it.stickers, it.at)
    }
}
