package app.stickerdock.ui

import app.stickerdock.host.Prefs
import app.stickerdock.library.Library
import app.stickerdock.library.StickerWeek

/**
 * Home's weekly recap (owner, 9 Dec, TODO 13): once a week a card says how many stickers you used and saved, with
 * your most used ones. The week runs from the first time Home opens, so the card comes back on the same day each
 * week (the app has no calendar library, and a rolling week needs none). A quiet week, fewer than [MIN_USED]
 * stickers used, shows nothing. The card stays [SHOW_MS] at most, or until its X; then the next week starts.
 * No streaks and no reminders: it only shows what already happened.
 */
internal object WeeklyRecap {
    const val KEY_SINCE = "recap_since"
    const val KEY_SHOWN_AT = "recap_shown_at"
    const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
    const val SHOW_MS = 3L * 24 * 60 * 60 * 1000
    const val MIN_USED = 3L
    const val TOP = 4

    /** What Home does now: [show] the card for the week that started at [since], and the state to keep. */
    data class Step(val since: Long, val shownAt: Long?, val show: Boolean)

    /** The rule, without storage: [used] is how many stickers were used since [since]. */
    fun step(now: Long, since: Long?, shownAt: Long?, used: Long): Step {
        // First visit, or the clock went back: the week starts now.
        if (since == null || now < since) return Step(now, null, false)
        val end = since + WEEK_MS
        if (now < end) return Step(since, null, false)
        if (shownAt != null) {
            return if (now >= shownAt && now < shownAt + SHOW_MS) Step(since, shownAt, true) else Step(next(since, now), null, false)
        }
        // A week that ended days ago (the app was not opened) or a quiet week shows nothing.
        if (now >= end + SHOW_MS || used < MIN_USED) return Step(next(since, now), null, false)
        return Step(since, now, true)
    }

    /** The X: the card goes, and the week after the one it showed starts. */
    fun closed(now: Long, since: Long): Step = Step(next(since, now), null, false)

    /** The latest week start at or before [now], on the same rhythm as [since]. */
    private fun next(since: Long, now: Long): Long = since + maxOf(1L, (now - since) / WEEK_MS) * WEEK_MS

    /** Reads and updates the stored state; the week to show, or null. Reads the database: call it off the main thread. */
    fun load(prefs: Prefs, library: Library, adult: Boolean): StickerWeek? {
        val since = prefs.getString(KEY_SINCE)?.toLongOrNull()
        val week = since?.let { library.week(it, adult, TOP) }
        val step = step(library.nowMillis(), since, prefs.getString(KEY_SHOWN_AT)?.toLongOrNull(), week?.used ?: 0L)
        save(prefs, step)
        // With 18+ turned off since, the week's stickers can all be hidden: then there is nothing to show.
        return week?.takeIf { step.show && it.top.isNotEmpty() }
    }

    fun close(prefs: Prefs, now: Long) {
        val since = prefs.getString(KEY_SINCE)?.toLongOrNull() ?: return
        save(prefs, closed(now, since))
    }

    private fun save(prefs: Prefs, step: Step) {
        prefs.putString(KEY_SINCE, step.since.toString())
        prefs.putString(KEY_SHOWN_AT, step.shownAt?.toString())
    }

    const val TITLE = "Your sticker week"
    const val CLOSE = "Close your sticker week"

    /** "You used 12 stickers and saved 3 new ones": the counts, nothing more. */
    fun line(used: Long, added: Long): String {
        val stickers = if (used == 1L) "1 sticker" else "$used stickers"
        val saved = when (added) {
            0L -> ""
            1L -> " and saved 1 new one"
            else -> " and saved $added new ones"
        }
        return "You used $stickers$saved"
    }
}
