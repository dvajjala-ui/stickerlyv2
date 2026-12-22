package app.stickerdock.core

/** One entry in the in-app updates list. */
data class UpdateEntry(val id: String, val date: String, val title: String, val body: String)

/**
 * The in-app "What's new" list. It is local and works with notifications declined: nothing here is fetched or pushed.
 * Entries describe things that shipped in the app; add new ones at the top. The newest id is stored once the list is
 * opened, so the unread dot is honest (it counts real releases, never a fabricated number).
 */
object WhatsNew {
    const val KEY_SEEN = "whats_new_seen"

    val entries: List<UpdateEntry> = listOf(
        UpdateEntry("2026-12-23-home-discover", "23 Dec 2026", "Home to send, Discover to find",
            "Home is now just your stickers: tap a reaction, or switch between Recent, Liked and New. " +
                "Discover has a new look for finding new ones, with a fresh pack on top. Packs from others moved there."),
        UpdateEntry("2026-12-09-discover-order", "9 Dec 2026", "The best of Discover first",
            "Discover now shows stickers with words, and the ones people save and share most, ahead of the newest. " +
                "It counts saves, WhatsApp adds and shares without knowing who made them, and keeps the counts 30 days."),
        UpdateEntry("2026-12-09-tap-opens", "9 Dec 2026", "Tap to open, hold to share",
            "Tap a sticker to open it, with Send, Save and Add to a pack. Hold a sticker to share it straight away. " +
                "In the StickerDock keyboard a tap still sends."),
        UpdateEntry("2026-12-03-settings", "3 Dec 2026", "Tidier settings",
            "Settings are now sorted into clear groups, so everything is easier to find. Open a pack someone shared " +
                "with you by tapping their link. Recent changes show up here too."),
        UpdateEntry("2026-12-03-paper", "3 Dec 2026", "A fresh new look",
            "A warm, friendly design across the whole app, with bigger buttons that are easier to tap."),
        UpdateEntry("2026-12-03-send", "3 Dec 2026", "Tap to send",
            "Tap any sticker to send it right away. Tap the star to keep it. Moving stickers stay animated."),
        UpdateEntry("2026-12-02-reply", "2 Dec 2026", "Find the right reply",
            "Paste a message or pick a mood and get matching stickers from your own collection. It all stays on your phone."),
    )

    /** How many entries are newer than the last one the person saw. */
    fun unreadCount(seenId: String?, list: List<UpdateEntry> = entries): Int {
        if (seenId == null) return list.size
        val index = list.indexOfFirst { it.id == seenId }
        return if (index < 0) list.size else index
    }

    fun latestId(list: List<UpdateEntry> = entries): String? = list.firstOrNull()?.id
}
