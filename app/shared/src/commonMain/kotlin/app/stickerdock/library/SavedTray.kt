package app.stickerdock.library

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules

/**
 * "Add to WhatsApp" from ★ Saved (Sticker.ly tour §6.9 item 1): which saved stickers go, and into which packs.
 * A WhatsApp pack holds 3 to 30 stickers and cannot mix still and moving ones; 18+ stickers keep their own pack, so
 * the general one never turns 18+. Pure selection, so it is unit-tested; [Library.syncSavedTray] stores the result.
 */
object SavedTray {
    /** One pack to build: the newest [stickerIds] of this kind and rating, out of [saved] saved ones. */
    data class Lane(val kind: StickerKind, val rating: Rating, val stickerIds: List<String>, val saved: Int) {
        /** WhatsApp takes a pack from 3 stickers up. */
        val ready: Boolean get() = stickerIds.size >= StickerRules.MIN_PACK
        /** Saved stickers that stay behind because the pack is full. */
        val leftOut: Int get() = saved - stickerIds.size
        /** How many more to save before this lane can go. */
        val missing: Int get() = (StickerRules.MIN_PACK - stickerIds.size).coerceAtLeast(0)
    }

    /**
     * Splits the saved stickers into lanes and keeps the newest 30 of each, newest first. Vault stickers never go.
     * Lanes come still before moving, general before 18+; lanes with fewer than 3 are returned too (not [Lane.ready]),
     * so the screen can say what is missing.
     */
    fun plan(saved: List<StickerItem>): List<Lane> =
        saved.asSequence().filter { it.favorite && !it.vault }.distinctBy { it.id }
            .sortedWith(compareByDescending<StickerItem> { it.createdAt }.thenBy { it.id })
            .groupBy { it.kind to it.rating }
            .map { (lane, items) -> Lane(lane.first, lane.second, items.take(StickerRules.MAX_PACK).map { it.id }, items.size) }
            .sortedWith(compareBy<Lane> { it.kind.ordinal }.thenBy { it.rating.ordinal })

    fun packName(kind: StickerKind, rating: Rating): String = buildString {
        append("Newest saved")
        if (rating == Rating.ADULT) append(" 18+")
        if (kind == StickerKind.ANIMATED) append(" · moving")
    }

    /** The line beside the button: which saved stickers go in, and which wait. Empty when nothing is saved. */
    fun summary(lanes: List<Lane>): String {
        fun stickers(lane: Lane, count: Int) = buildString {
            append(count).append(' ')
            if (lane.rating == Rating.ADULT) append("18+ ")
            append(if (lane.kind == StickerKind.ANIMATED) "moving" else "still")
            append(if (count == 1) " sticker" else " stickers")
        }
        val ready = lanes.filter { it.ready }
        val going = ready.map { lane ->
            if (lane.leftOut > 0) "the newest ${lane.stickerIds.size} of ${stickers(lane, lane.saved)}" else stickers(lane, lane.stickerIds.size)
        }
        val waiting = lanes.filterNot { it.ready }.map { lane ->
            "${stickers(lane, lane.stickerIds.size)} ${if (lane.stickerIds.size == 1) "waits" else "wait"}: " +
                "a WhatsApp pack needs ${StickerRules.MIN_PACK}, so like ${lane.missing} more in your library."
        }
        return buildList {
            if (going.isNotEmpty()) add(buildString {
                append("Goes to WhatsApp: ").append(going.joinToString(" and ")).append('.')
                if (ready.map { it.kind }.distinct().size > 1) append(" Still and moving go in separate packs.")
                if (ready.map { it.rating }.distinct().size > 1) append(" 18+ stickers get their own pack.")
            })
            addAll(waiting)
        }.joinToString(" ")
    }
}
