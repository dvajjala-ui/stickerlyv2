package app.stickerdock.sync

import app.stickerdock.core.Rating
import app.stickerdock.discover.DiscoverRules

/** A like or unlike waiting to go to the person's other phones; only the last one per sticker is kept. */
data class LikeChange(
    val stickerId: String,
    val liked: Boolean,
    /** Queued when sync was turned on: kept even where the other phones unliked the sticker since. */
    val first: Boolean,
    val changedAt: Long,
)

/** One row of the account's own list. [likedAt] is this phone's time. */
data class AccountLike(val stickerId: String, val sha256: String, val rating: Rating, val likedAt: Long)

/** The next call to the server: what to send, and the queued rows it settles. */
data class LikeBatch(val first: Boolean, val changes: List<LikeChange>)

object LikeSync {
    /** The server takes at most this many in one call. */
    const val BATCH = 200

    /** The next [LikeBatch] of [queue], oldest first, or null when nothing is left. First-merge likes go on their own. */
    fun next(queue: List<LikeChange>): LikeBatch? {
        val first = queue.any { it.first }
        val changes = queue.filter { it.first == first }.sortedBy { it.changedAt }.take(BATCH)
        return if (changes.isEmpty()) null else LikeBatch(first, changes)
    }

    /** Queued rows the server cannot know: a test fixture's id or a mangled one, never a Discover sticker. */
    fun unsendable(queue: List<LikeChange>): List<LikeChange> = queue.filterNot { DiscoverRules.isId(it.stickerId) }

    /** How long ago it happened, which is what the server is told: a wrong clock then cannot win or lose a change. */
    fun ageMillis(change: LikeChange, now: Long): Long = (now - change.changedAt).coerceAtLeast(0)
}

/**
 * The sync code: 25 characters the server made at random (125 bits), shown in groups of five. It is only ever sent in
 * the body of a request, never in a link.
 */
object SyncCode {
    const val LENGTH = 25
    private const val LETTERS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"   // no I, L, O or U

    /** What was typed or pasted, without spaces and dashes, with the look-alikes O, I and L read as 0 and 1. */
    fun clean(typed: String): String = typed.uppercase().map { if (it == 'O') '0' else if (it == 'I' || it == 'L') '1' else it }
        .filter { it in LETTERS }.joinToString("")

    fun valid(code: String): Boolean = code.length == LENGTH && code.all { it in LETTERS }

    fun show(code: String): String = code.chunked(5).joinToString(" ")
}
