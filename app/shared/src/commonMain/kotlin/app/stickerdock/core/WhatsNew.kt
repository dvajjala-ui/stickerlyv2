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
        UpdateEntry("2026-12-03-settings", "3 Dec 2026", "Clearer Settings, share links and this list",
            "Settings is grouped into Account, Privacy, Notifications, WhatsApp setup and Advanced. Links to a pack " +
                "(stickerdock://pack/...) open that pack. Updates now also appear here."),
        UpdateEntry("2026-12-03-paper", "3 Dec 2026", "Sticker Press look",
            "A warm paper design across every screen, with an ink-and-vermilion palette and larger touch targets."),
        UpdateEntry("2026-12-03-send", "3 Dec 2026", "Send first",
            "Tap a sticker to send it straight away. Tap the star to keep it. Animated stickers keep their motion."),
        UpdateEntry("2026-12-02-reply", "2 Dec 2026", "Find a reply",
            "Pick a message or a tone and get matching stickers from your own library. Matching stays on the phone."),
    )

    /** How many entries are newer than the last one the person saw. */
    fun unreadCount(seenId: String?, list: List<UpdateEntry> = entries): Int {
        if (seenId == null) return list.size
        val index = list.indexOfFirst { it.id == seenId }
        return if (index < 0) list.size else index
    }

    fun latestId(list: List<UpdateEntry> = entries): String? = list.firstOrNull()?.id
}
