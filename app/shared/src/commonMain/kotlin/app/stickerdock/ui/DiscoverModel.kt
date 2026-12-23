package app.stickerdock.ui

import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SourceCredit
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One band of Discover's sticker wall: three stickers, one of them big, or three equal ones. */
internal enum class BlockShape { BIG_LEFT, ROW, BIG_RIGHT }

/** [stickers] holds one to three; in the BIG shapes the first is the big one. */
internal data class StickerBlock(val shape: BlockShape, val stickers: List<RemoteSticker>) {
    val key get() = "block-${stickers.first().id}"
}

internal const val BLOCK = 3
/** Sticker bands before the row of packs, so both kinds of thing to add are met early. */
private const val BLOCKS_BEFORE_PACKS = 2
internal const val SHELF_PACKS = 10
/** A featured pack has room for five pictures, so one that can fill them is picked first. */
private const val FEATURED_STICKERS = 5
private val WALL = listOf(BlockShape.BIG_LEFT, BlockShape.ROW, BlockShape.BIG_RIGHT, BlockShape.ROW)

/**
 * The sticker wall. The list arrives best first, so the big places go to the better stickers of the page. [mixed] is
 * off for a search, where equal sizes are quicker to compare. A last band that is not full is a plain row. Loading
 * another page only adds bands: the ones already on screen keep their shape and place.
 */
internal fun stickerBlocks(stickers: List<RemoteSticker>, mixed: Boolean): List<StickerBlock> =
    stickers.chunked(BLOCK).mapIndexed { i, three ->
        StickerBlock(if (mixed && three.size == BLOCK) WALL[i % WALL.size] else BlockShape.ROW, three)
    }

/**
 * The pack at the top of Discover: the newest one the person does not have yet. An 18+ pack leads only its own topic,
 * never the general page (docs/CONTENT_POLICY.md). Null when every loaded pack is already theirs.
 */
internal fun featuredPack(packs: List<RemotePack>, category: String?, owned: (RemotePack) -> Boolean): RemotePack? {
    val fresh = packs.filter { (!it.adult || category == "adult") && !owned(it) }
    return fresh.firstOrNull { it.stickerCount >= FEATURED_STICKERS } ?: fresh.firstOrNull()
}

/** What Discover's Browse page is made of, in order. */
internal sealed interface DiscoverItem {
    val key: String

    data class Featured(val pack: RemotePack) : DiscoverItem { override val key get() = "featured" }
    data object ForYou : DiscoverItem { override val key get() = "for-you" }
    data object TopStickers : DiscoverItem { override val key get() = "top-stickers" }
    data object TopPacks : DiscoverItem { override val key get() = "top-packs" }
    data object StickersTitle : DiscoverItem { override val key get() = "stickers-title" }
    data class Wall(val block: StickerBlock) : DiscoverItem { override val key get() = block.key }
    data class Packs(val packs: List<RemotePack>) : DiscoverItem { override val key get() = "packs" }
}

/**
 * Browse: one featured pack, "For you" when something is known, what is ranked this week when enough happened to rank,
 * the sticker wall, and rows of packs inside it (ranked ones after the newest).
 * A search leads with the packs it found and then lists the stickers in equal sizes.
 */
internal fun discoverItems(packs: List<RemotePack>, stickers: List<RemoteSticker>, searching: Boolean, featured: RemotePack?,
                           forYou: Boolean, topStickers: Boolean = false, topPacks: Boolean = false): List<DiscoverItem> = buildList {
    val shelf = packs.filter { searching || it.id != featured?.id }.take(SHELF_PACKS)
    val blocks = stickerBlocks(stickers, mixed = !searching).map { DiscoverItem.Wall(it) }
    if (searching) {
        if (shelf.isNotEmpty()) add(DiscoverItem.Packs(shelf))
        if (shelf.isNotEmpty() && blocks.isNotEmpty()) add(DiscoverItem.StickersTitle)
        addAll(blocks)
        return@buildList
    }
    if (featured != null) add(DiscoverItem.Featured(featured))
    if (forYou) add(DiscoverItem.ForYou)
    if (topStickers) add(DiscoverItem.TopStickers)
    if (blocks.isNotEmpty()) add(DiscoverItem.StickersTitle)
    addAll(blocks.take(BLOCKS_BEFORE_PACKS))
    if (shelf.isNotEmpty()) add(DiscoverItem.Packs(shelf))
    if (topPacks) add(DiscoverItem.TopPacks)
    addAll(blocks.drop(BLOCKS_BEFORE_PACKS))
}

/** The credit under a big sticker: "By maker_…" for a person, "From Pinterest" for a site, null without a credit. */
internal fun creditLine(credit: JsonObject?): String? {
    val author = (credit?.get("author") as? JsonPrimitive)?.contentOrNull?.trim()
    if (!author.isNullOrEmpty()) return "By ${author.take(60)}"
    return SourceCredit.from(credit)?.let { "From ${it.name}" }
}
