package app.stickerdock.library

import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules

/**
 * Tidying the packs earlier imports made. Before 8 Dec an import kept other apps' codes in pack names
 * ("angry [ZBTPUA]", "likedPack_0 [c_likedSticker_0]"), and two imports could each make a "From WhatsApp 2"
 * (the owner's phone had 60 packs, a dozen of them repeats). [plan] groups the imported packs that are one pack
 * under different spellings, numbers or imports (same kind and rating) and names them the way an import names
 * them now; [Library.tidyImportedPacks] lays each group's stickers out again as full packs of 30.
 *
 * Only imported packs that aren't in WhatsApp, followed or in the vault are touched, and no sticker is removed:
 * the only rows that go are packs left empty once their stickers moved to the others in their group.
 */
object PackTidy {
    data class Row(val id: String, val name: String, val kind: String, val rating: String, val count: Int, val createdAt: Long = 0)

    /** One group, oldest pack first. [nameAt] is the name its index-th pack gets. */
    data class Group(val packs: List<Row>, val base: String, val suffix: String, private val ownNumber: Int?) {
        val total: Int get() = packs.sumOf { it.count }

        /** Packs left once the stickers sit 30 to a pack (counted from [Row.count]; the tidy itself also drops repeats). */
        val kept: Int get() = if (packs.size == 1) 1 else maxOf(1, (total + StickerRules.MAX_PACK - 1) / StickerRules.MAX_PACK)

        /** A pack alone in its group keeps its own number ("Pack 1" stays "Pack 1"); a series is numbered afresh. */
        fun nameAt(index: Int): String = when {
            packs.size == 1 -> base + suffix + (ownNumber?.let { " $it" } ?: "")
            index == 0 -> base + suffix
            else -> "$base$suffix ${index + 1}"
        }.take(StickerRules.MAX_NAME)
    }

    data class Summary(val renamed: Int, val folded: Int) {
        val isEmpty: Boolean get() = renamed == 0 && folded == 0

        /** Stable while nothing changes, so a dismissed offer stays dismissed until a new import adds to the mess. */
        val key: String get() = "$renamed/$folded"
    }

    // What an import adds to a base name: " · Animated" when the pack has a still sibling, " · 18+", and " 2", " 3"…
    private val SERIES = Regex("""^(.*?)( · Animated)?( · 18\+)?(?: (\d{1,2}))?$""")

    /** Groups [rows] (imported packs that may be touched) by clean base name, kind and rating. */
    fun plan(rows: List<Row>): List<Group> {
        data class Parsed(val row: Row, val base: String, val number: Int?)
        val parsed = rows.map { row ->
            val match = SERIES.matchEntire(row.name.trim())
            val base = PackNames.clean(match?.groupValues?.get(1) ?: row.name).ifBlank { PackNames.clean(row.name) }
            Parsed(row, base.ifBlank { row.name }, match?.groupValues?.get(4)?.toIntOrNull())
        }
        val stillBases = parsed.filter { it.row.kind == StickerKind.STATIC.name }.map { PackNames.key(it.base) }.toSet()
        return parsed.groupBy { Triple(PackNames.key(it.base), it.row.kind, it.row.rating) }.values.map { members ->
            val ordered = members.sortedWith(compareBy({ it.row.createdAt }, { it.number ?: 1 }))
            val first = ordered.first().row
            // The spelling the most stickers came under names the group ("My stickers" over "My Stickers []").
            val base = ordered.maxBy { it.row.count }.base
            val suffix = buildString {
                if (first.kind == StickerKind.ANIMATED.name && PackNames.key(base) in stillBases) append(" · Animated")
                if (first.rating == Rating.ADULT.name) append(" · 18+")
            }
            Group(ordered.map { it.row }, base, suffix, ordered.singleOrNull()?.number)
        }
    }

    fun summary(groups: List<Group>): Summary {
        var renamed = 0
        var folded = 0
        groups.forEach { group ->
            folded += group.packs.size - group.kept
            group.packs.take(group.kept).forEachIndexed { index, row -> if (row.name != group.nameAt(index)) renamed++ }
        }
        return Summary(renamed, folded)
    }

    /** What the offer says: "Clean 14 pack names and fold 9 repeated packs into full ones." */
    fun describe(summary: Summary): String {
        val names = if (summary.renamed == 1) "1 pack name" else "${summary.renamed} pack names"
        val packs = if (summary.folded == 1) "1 repeated pack" else "${summary.folded} repeated packs"
        return when {
            summary.renamed > 0 && summary.folded > 0 -> "Clean $names and fold $packs into full ones."
            summary.renamed > 0 -> "Clean $names: codes like [ZBTPUA] come off."
            else -> "Fold $packs into full ones."
        }
    }

    /** The note after tidying: "Packs tidied: 14 renamed, 9 folded into others." */
    fun done(summary: Summary): String = when {
        summary.isEmpty -> "Your packs were already tidy"
        else -> "Packs tidied: ${summary.renamed} renamed, ${summary.folded} folded into others"
    }
}
