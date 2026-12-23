package app.stickerdock.ui

import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import kotlinx.coroutines.flow.first

/**
 * What the library knows about a person's taste, for "For you" and the sticker twins. It is read on the phone and stays
 * on it. Every query here leaves the private vault out, and 18+ stickers too while 18+ is off.
 */
internal class TasteSource private constructor(
    private val app: AppModel,
    private val picks: List<String>,
    private val sent: List<StickerItem>,
    private val liked: List<StickerItem>,
    private val saved: List<StickerItem>,
    private val likedInDiscover: Set<String>,
    private val had: Set<String>,
) {
    /** False for someone who has not picked, sent, liked or saved anything yet. */
    val chosen get() = picks.isNotEmpty() || sent.isNotEmpty() || liked.isNotEmpty() || saved.isNotEmpty() || likedInDiscover.isNotEmpty()

    fun signals(pool: List<RemoteSticker>) = ForYou.Signals(picks, sent, liked, saved, pool.filter { it.id in likedInDiscover })

    /** In the library, once in it and deleted, or liked: nothing to suggest again. */
    fun owns(sticker: RemoteSticker): Boolean = owns(app, sticker, had) || sticker.id in likedInDiscover

    companion object {
        private const val LATEST = 40
        /** Newest stickers looked through for the ones saved from Discover; an import can put many others between them. */
        private const val SAVED_AMONG = 300

        /** Reads the database: call it off the main thread. */
        suspend fun read(app: AppModel, adult: Boolean) = TasteSource(app,
            picks = Onboarding.picks(app.host.prefs),
            sent = app.library.recent(LATEST, adult),
            liked = app.library.stickers(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = LATEST)),
            saved = app.library.stickers(StickerFilter(includeAdult = adult, limit = SAVED_AMONG))
                .filter { it.origin == Origin.DISCOVER.name }.take(LATEST),
            likedInDiscover = app.library.likedDiscoverIdsFlow(adult).first().toSet(),
            had = OnceSaved.read(app))

        fun owns(app: AppModel, sticker: RemoteSticker, had: Set<String>): Boolean =
            sticker.id in had || sticker.sha256?.let(app.library::liveStickerIdBySha) != null
    }
}

/**
 * Discover ids of every sticker that was ever saved here, so one the person deleted is not suggested again. The library
 * forgets a deleted sticker after a week, so the ids are also kept in the settings store: the latest [MAX], on this
 * phone only.
 */
internal object OnceSaved {
    const val KEY = "discover_once_saved"
    const val MAX = 1000

    /** The remembered ids with [current] added, newest last and the oldest dropped first. */
    fun merge(stored: String?, current: Set<String>): List<String> =
        (stored.orEmpty().split(',').filter { it.isNotEmpty() && it !in current } + current.filter(DiscoverRules::isId)).takeLast(MAX)

    /** Reads the database: call it off the main thread. */
    fun read(app: AppModel): Set<String> {
        val stored = app.host.prefs.getString(KEY)
        val current = app.library.discoverRefs()
        val merged = merge(stored, current).joinToString(",")
        // Only written when something was added, not on every visit.
        if (merged != stored.orEmpty() && current.any { it !in stored.orEmpty() && DiscoverRules.isId(it) }) app.host.prefs.putString(KEY, merged)
        return merged.split(',').filterTo(HashSet(current)) { it.isNotEmpty() }
    }
}
