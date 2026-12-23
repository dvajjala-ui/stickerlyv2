package app.stickerdock.ui

import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SourceCredit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One band of Discover's sticker wall: a big sticker (two by two) beside small ones, or a row of equal ones. */
internal enum class BlockShape { BIG_LEFT, ROW, BIG_RIGHT }

/** [stickers] stand in the order the eye reads them, which is also the order a sticker's page swipes through. */
internal data class StickerBlock(val shape: BlockShape, val stickers: List<RemoteSticker>) {
    val key get() = "block-${stickers.first().id}"

    /** Where the big sticker is in [stickers]: at the head on the left; on the right, after the small ones of the upper row. */
    val bigIndex get() = when (shape) {
        BlockShape.BIG_LEFT -> 0
        BlockShape.BIG_RIGHT -> (stickers.size - 1) / 2
        BlockShape.ROW -> -1
    }
}

/** Columns of the wall on a phone held upright. */
internal const val WALL_COLUMNS = 3
private const val MAX_WALL_COLUMNS = 6
/** What a column is worth on a wider screen, in dp: sideways and on a tablet the wall gets columns, not giant tiles. */
private const val WIDE_COLUMN_DP = 128f
/** A strip shows five of a pack's stickers, so one that can fill them is picked first. */
private const val FEATURED_STICKERS = 5

internal fun wallColumns(widthDp: Float): Int = (widthDp / WIDE_COLUMN_DP).toInt().coerceIn(WALL_COLUMNS, MAX_WALL_COLUMNS)

/**
 * The sticker wall: a band with a big sticker, then a plain row, over and over, the big one changing sides. The list
 * arrives best first; the big place goes to the first moving sticker of its group, because that one plays by itself,
 * and to the group's best when none moves. [mixed] is off for a search, where equal sizes are quicker to compare.
 *
 * Loading another page only adds bands. While there is [more] to load, stickers that do not fill a group yet are kept
 * back, so nothing on screen changes its place or size when the rest arrives.
 */
internal fun stickerBlocks(stickers: List<RemoteSticker>, mixed: Boolean, columns: Int = WALL_COLUMNS, more: Boolean = false): List<StickerBlock> {
    val small = 2 * (columns - 2)                       // beside a big one: two rows of what the big one leaves
    val group = if (mixed) 1 + small + columns else columns
    val groups = stickers.chunked(group)
    return groups.flatMapIndexed { i, part ->
        when {
            more && i > 0 && part.size < group -> emptyList()
            !mixed || part.size <= small -> part.chunked(columns).map { StickerBlock(BlockShape.ROW, it) }
            else -> {
                val big = part.firstOrNull { it.animated } ?: part.first()
                val rest = part.filter { it !== big }
                val beside = rest.take(small)
                val band = if (i % 2 == 0) StickerBlock(BlockShape.BIG_LEFT, listOf(big) + beside)
                    else StickerBlock(BlockShape.BIG_RIGHT, beside.take(small / 2) + big + beside.drop(small / 2))
                listOf(band) + rest.drop(small).chunked(columns).map { StickerBlock(BlockShape.ROW, it) }
            }
        }
    }
}

/**
 * The first pack Discover shows: the newest one the person does not have yet. An 18+ pack leads only its
 * own topic, never the general page (docs/CONTENT_POLICY.md). Null when every loaded pack is already theirs.
 */
internal fun featuredPack(packs: List<RemotePack>, category: String?, owned: (RemotePack) -> Boolean): RemotePack? {
    val fresh = packs.filter { (!it.adult || category == "adult") && !owned(it) }
    return fresh.firstOrNull { it.stickerCount >= FEATURED_STICKERS } ?: fresh.firstOrNull()
}

/** What Discover's Browse page is made of, in order: bands of the wall, and the slim strips between them. */
internal sealed interface DiscoverItem {
    val key: String

    data object Hint : DiscoverItem { override val key get() = "hint" }
    data object ForYou : DiscoverItem { override val key get() = "for-you" }
    data object TopStickers : DiscoverItem { override val key get() = "top-stickers" }
    data class Wall(val block: StickerBlock) : DiscoverItem { override val key get() = block.key }
    /** One pack as a slim strip. One from the ranking alone ([ranked]) has its own key: the list may bring the same pack later. */
    data class Pack(val pack: RemotePack, val ranked: Boolean = false) : DiscoverItem {
        override val key get() = if (ranked) "top-pack-${pack.id}" else "pack-${pack.id}"
    }
}

/** Bands of the wall before each strip: twice "a big one and a plain row", which is twelve stickers on a phone. */
internal const val BANDS_PER_STRIP = 4
private const val BANDS_BEFORE_HINT = 2
/** Which strip of the wall is not a pack of the list: "For you", the ranked stickers, and ranked packs the list lacks. */
private const val FOR_YOU_STRIP = 0
private const val TOP_STICKERS_STRIP = 2
private val TOP_PACK_STRIPS = listOf(5, 9, 13)
private const val FIRST_PACKS = 20
/** Strips under a wall that has ended, or under none. */
private const val STRIPS_AT_THE_END = 10
/** Packs a search shows above its stickers; its Packs tab has them all. */
private const val FOUND_PACKS = 2

/**
 * Browse: the wall starts at once and runs on; after every [BANDS_PER_STRIP] bands comes one strip: "For you", what is
 * ranked, or one pack, [featured] first. Every strip has its own place in the wall, so one that arrives late, or not at
 * all, never moves the others. When the wall has ended the strips left over follow it.
 * A search leads with the best packs it found and then lists the stickers in equal sizes.
 */
internal fun discoverItems(packs: List<RemotePack>, stickers: List<RemoteSticker>, searching: Boolean, featured: RemotePack?,
                           forYou: Boolean, topStickers: Boolean = false, topPacks: List<RemotePack> = emptyList(), hint: Boolean = false,
                           columns: Int = WALL_COLUMNS, more: Boolean = false): List<DiscoverItem> = buildList {
    val wall = stickerBlocks(stickers, mixed = !searching, columns, more).map { DiscoverItem.Wall(it) }
    if (searching) {
        packs.take(FOUND_PACKS).forEach { add(DiscoverItem.Pack(it)) }
        addAll(wall)
        return@buildList
    }
    val queue = ArrayDeque(listOfNotNull(featured) + packs.filter { it.id != featured?.id })
    // Judged by the first page of packs only: more of them arriving must not take a ranked pack out of its place.
    val listed = packs.take(FIRST_PACKS).map { it.id }
    val unlisted = topPacks.filter { it.id !in listed }
    fun strip(i: Int): DiscoverItem? = when (i) {
        FOR_YOU_STRIP -> DiscoverItem.ForYou.takeIf { forYou }
        TOP_STICKERS_STRIP -> DiscoverItem.TopStickers.takeIf { topStickers }
        in TOP_PACK_STRIPS -> unlisted.getOrNull(TOP_PACK_STRIPS.indexOf(i))?.let { DiscoverItem.Pack(it, ranked = true) }
        else -> queue.removeFirstOrNull()?.let { DiscoverItem.Pack(it) }
    }
    val places = wall.size / BANDS_PER_STRIP
    wall.forEachIndexed { i, band ->
        add(band)
        if (hint && i + 1 == minOf(BANDS_BEFORE_HINT, wall.size)) add(DiscoverItem.Hint)
        if ((i + 1) % BANDS_PER_STRIP == 0) strip(i / BANDS_PER_STRIP)?.let(::add)
    }
    if (!more || wall.isEmpty()) {
        val last = maxOf(TOP_PACK_STRIPS.last(), places) + packs.size + 1
        addAll((places..last).mapNotNull(::strip).take(STRIPS_AT_THE_END))
    }
}

/** The credit in a sticker's quick look: "By maker_…" for a person, "From Pinterest" for a site, null without a credit. */
internal fun creditLine(credit: JsonObject?): String? {
    val author = (credit?.get("author") as? JsonPrimitive)?.contentOrNull?.trim()
    if (!author.isNullOrEmpty()) return "By ${author.take(60)}"
    return SourceCredit.from(credit)?.let { "From ${it.name}" }
}
