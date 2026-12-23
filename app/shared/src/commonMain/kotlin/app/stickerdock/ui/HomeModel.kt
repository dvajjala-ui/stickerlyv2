package app.stickerdock.ui

import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.host.WhatsAppState
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerItem

/**
 * What Home shows, as plain decisions the tests can read. Home has one job: send something from your own stickers now.
 * Nothing here lists public packs; those are Discover's job, and the two screens looked alike while Home had them.
 */
internal enum class HomeShelf(val label: String, val all: String, val view: MineView) {
    RECENT("Recent", "All sent stickers", MineView.SENT),
    LIKED("Liked", "All liked stickers", MineView.LIKED),
    NEW("New", "All my stickers", MineView.STICKERS),
}

/** Stickers on Home's grid: three rows of three on a phone, two rows of five where there is room. */
internal const val HOME_COLUMNS = 3
internal const val HOME_STICKERS = 9
private const val WIDE_COLUMNS = 5

/** Packs on Home; "See all" has the rest. */
internal const val HOME_PACKS = 5

/** How many of each shelf Home reads: enough for the big row to find moving ones behind the grid's nine. */
internal const val HOME_POOL = 24

/** A handful of stickers is shown big, two to a row, so a new library does not look like a gap. */
internal fun homeColumns(stickers: Int, wide: Boolean): Int = when {
    wide -> WIDE_COLUMNS
    stickers <= 4 -> 2
    else -> HOME_COLUMNS
}

/** Whole rows only, as near to [HOME_STICKERS] as the columns allow. */
internal fun homeGridSize(columns: Int): Int = (HOME_STICKERS + columns - 1) / columns * columns

/** The big row at the top: at most this many, and only once the library has [HERO_LIBRARY] stickers to pick from. */
internal const val HERO_STICKERS = 8
internal const val HERO_LIBRARY = 6

/**
 * The big stickers Home opens with: a turn each from what you like, your moving ones, the newest and what you sent last,
 * with every moving one before every still one. The ones already [below], in the grid, come after the others of their
 * kind, so the two do not open on the same sticker. Never more than half of what there is, so a small library is not
 * simply shown twice.
 */
internal fun homeHero(recent: List<StickerItem>, liked: List<StickerItem>, moving: List<StickerItem>, newest: List<StickerItem>,
                      below: Set<String> = emptySet()): List<StickerItem> {
    val sources = listOf(liked, moving, newest, recent)
    val pool = LinkedHashMap<String, StickerItem>()
    for (i in 0 until sources.maxOf { it.size }) sources.forEach { from -> from.getOrNull(i)?.let { pool.getOrPut(it.id) { it } } }
    if (pool.size < HERO_LIBRARY) return emptyList()
    return pool.values.sortedBy { (if (it.kind == StickerKind.ANIMATED) 0 else 2) + if (it.id in below) 1 else 0 }.take(minOf(HERO_STICKERS, pool.size / 2))
}

/**
 * The sticker that stands for each mood word, from the person's own [matches] for it. One with the word itself comes
 * before one that only has it inside another word or in its pack's name, then a moving one before a still one. No
 * sticker stands for two moods; a word left without one keeps its emoji.
 */
internal fun moodFaces(words: List<String>, matches: Map<String, List<StickerItem>>): Map<String, StickerItem> {
    val used = HashSet<String>()
    return buildMap {
        words.forEach { word ->
            matches[word].orEmpty().filter { it.id !in used }.minByOrNull { item ->
                val text = "${item.label} ${item.tags} ${item.autoTags} ${item.autoCaption}"
                val fit = when {
                    word.lowercase() in Tags.split(text) -> 0
                    text.contains(word, ignoreCase = true) -> 1
                    else -> 2
                }
                fit * 2 + if (item.kind == StickerKind.ANIMATED) 0 else 1
            }?.let { put(word, it); used += it.id }
        }
    }
}

/** What a pack on Home offers next to its name. */
internal enum class PackStep(val label: String) {
    /** Too few or too many stickers for WhatsApp, or no WhatsApp to add to: opening the pack says what to do. */
    NONE(""),
    ADD("Add"),
    /** The iPhone hands WhatsApp a copy and can't tell what it holds, so there the pack can always be sent again. */
    SEND("Send"),
    ADDED("Added");

    /** What TalkBack says: the row shows a chat mark where this says WhatsApp. */
    fun spoken(pack: String) = "$label $pack to WhatsApp"
}

/** [followsEdits] is [app.stickerdock.host.HostActions.whatsAppFollowsEdits]. A pack in one WhatsApp counts as added; its page has the others. */
internal fun packStep(pack: PackInfo, state: WhatsAppState, followsEdits: Boolean): PackStep = when {
    followsEdits && state.added[pack.id].orEmpty().isNotEmpty() -> PackStep.ADDED
    !pack.whatsAppReady || pack.vault || state.targets.none { it.ready } -> PackStep.NONE
    followsEdits -> PackStep.ADD
    else -> PackStep.SEND
}

/** The shelves worth a tab: never one that would open on nothing. */
internal fun homeShelves(recent: Int, liked: Int, newest: Int): List<HomeShelf> = buildList {
    if (recent > 0) add(HomeShelf.RECENT)
    if (liked > 0) add(HomeShelf.LIKED)
    if (newest > 0) add(HomeShelf.NEW)
}

/**
 * The shelf Home opens on: what you send most lately, then what you like, once either fills a row. Until then the
 * newest stickers, so one sent sticker does not leave the screen almost empty. [choice] is the tab the person picked.
 */
internal fun homeShelf(choice: HomeShelf?, recent: Int, liked: Int, newest: Int): HomeShelf? {
    val shelves = homeShelves(recent, liked, newest)
    return when {
        choice != null && choice in shelves -> choice
        recent >= HOME_COLUMNS -> HomeShelf.RECENT
        liked >= HOME_COLUMNS -> HomeShelf.LIKED
        else -> shelves.lastOrNull()
    }
}

internal enum class HomeSection { SEARCH, MOODS, HERO, REPLY, SHELVES, WAITING, STICKERS, RESULTS, START, DISCOVER, WEEK, PACKS, WHATSAPP }

/**
 * Home's sections, top to bottom. [stickers] is null until the library has answered. [searching] is a typed word or a
 * picked mood; [found] whether it has matches. The moods stay in one place whatever happens below them, so the row never
 * jumps away under the finger that picked one. Discover is offered only where your own stickers fall short: an empty
 * library, or as one line under the matches (with no matches, the "nothing found" card has the button itself).
 */
internal fun homeSections(
    stickers: Boolean?, searching: Boolean, found: Boolean, shelves: Int, discover: Boolean, week: Boolean, packs: Boolean,
    whatsApp: Boolean, hero: Boolean = false,
): List<HomeSection> = buildList {
    add(HomeSection.SEARCH)
    add(HomeSection.MOODS)
    if (searching) {
        if (stickers == true && shelves > 1) add(HomeSection.SHELVES)
        add(HomeSection.RESULTS)
        if (found && discover) add(HomeSection.DISCOVER)
        add(HomeSection.REPLY)
        return@buildList
    }
    when (stickers) {
        null -> { add(HomeSection.WAITING); add(HomeSection.REPLY) }
        true -> {
            if (hero) add(HomeSection.HERO)
            add(HomeSection.REPLY)
            if (shelves > 1) add(HomeSection.SHELVES)
            add(HomeSection.STICKERS)
            if (week) add(HomeSection.WEEK)
        }
        false -> {
            add(HomeSection.START)
            if (discover) add(HomeSection.DISCOVER)
            add(HomeSection.REPLY)
        }
    }
    if (packs) add(HomeSection.PACKS)
    if (whatsApp) add(HomeSection.WHATSAPP)
}
