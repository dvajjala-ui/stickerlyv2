package app.stickerdock.ui

/**
 * What Home shows, as plain decisions the tests can read. Home has one job: send something from your own stickers now.
 * Nothing here lists public packs; those are Discover's job, and the two screens looked alike while Home had them.
 */
internal enum class HomeShelf(val label: String, val all: String, val view: MineView) {
    RECENT("Recent", "All sent stickers", MineView.SENT),
    LIKED("Liked", "All liked stickers", MineView.LIKED),
    NEW("New", "All my stickers", MineView.STICKERS),
}

/** Stickers on Home's grid: three rows of three big ones, which fit a phone's first screen. */
internal const val HOME_COLUMNS = 3
internal const val HOME_STICKERS = 9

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

internal enum class HomeSection { SEARCH, MOODS, SHELVES, WAITING, STICKERS, RESULTS, START, DISCOVER, WEEK, PACKS, WHATSAPP }

/**
 * Home's sections, top to bottom. [stickers] is null until the library has answered. [searching] is a typed word or a
 * picked mood; [found] whether it has matches. Discover is offered only where your own stickers fall short: an empty
 * library, or as one line under the matches (with no matches, the "nothing found" card has the button itself).
 */
internal fun homeSections(
    stickers: Boolean?, searching: Boolean, found: Boolean, shelves: Int, discover: Boolean, week: Boolean, packs: Boolean,
    whatsApp: Boolean,
): List<HomeSection> = buildList {
    add(HomeSection.SEARCH)
    add(HomeSection.MOODS)
    if (stickers == true && shelves > 1) add(HomeSection.SHELVES)
    when {
        searching -> {
            add(HomeSection.RESULTS)
            if (found && discover) add(HomeSection.DISCOVER)
            return@buildList
        }
        stickers == null -> add(HomeSection.WAITING)
        stickers -> {
            add(HomeSection.STICKERS)
            if (week) add(HomeSection.WEEK)
        }
        else -> {
            add(HomeSection.START)
            if (discover) add(HomeSection.DISCOVER)
        }
    }
    if (packs) add(HomeSection.PACKS)
    if (whatsApp) add(HomeSection.WHATSAPP)
}
