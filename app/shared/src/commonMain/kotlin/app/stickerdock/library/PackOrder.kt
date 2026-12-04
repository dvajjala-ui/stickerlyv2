package app.stickerdock.library

/**
 * Reordering stickers inside a pack (the leading sticker app's reviews complain there is no way to). Pure list maths so
 * it is unit-tested; [Library.reorder] stores the result and bumps the pack, so WhatsApp picks up the new order.
 */
object PackOrder {
    /** Puts [selected] first, keeping their current relative order, then everything else in its current order. */
    fun toFront(current: List<String>, selected: Set<String>): List<String> {
        val (picked, rest) = current.partition { it in selected }
        return picked + rest
    }

    /** Moves [id] by [delta] places (negative = towards the front), clamped to the list. */
    fun move(current: List<String>, id: String, delta: Int): List<String> {
        val from = current.indexOf(id)
        if (from < 0 || delta == 0) return current
        val to = (from + delta).coerceIn(0, current.lastIndex)
        if (to == from) return current
        return current.toMutableList().apply { add(to, removeAt(from)) }
    }
}
