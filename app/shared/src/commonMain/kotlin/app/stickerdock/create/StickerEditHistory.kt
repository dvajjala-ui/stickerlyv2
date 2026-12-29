package app.stickerdock.create

import androidx.compose.runtime.mutableStateListOf

enum class StickerEditGroup { CAPTION, TEXT_SIZE, PHOTO_POSITION }

/** Undo the recipe of the current sticker. Consecutive typing or drag updates take one history entry. */
class StickerEditHistory<T : Any> {
    private val undo = mutableStateListOf<T>()
    private val redo = mutableStateListOf<T>()
    private var previousGroup: StickerEditGroup? = null

    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()

    fun record(previous: T, group: StickerEditGroup? = null) {
        if (group == null || group != previousGroup) {
            if (undo.size == 20) undo.removeAt(0)
            undo.add(previous)
        }
        previousGroup = group
        redo.clear()
    }

    fun undo(current: T): T? {
        val prior = undo.removeLastOrNull() ?: return null
        previousGroup = null
        redo.add(current)
        return prior
    }

    fun redo(current: T): T? {
        val next = redo.removeLastOrNull() ?: return null
        previousGroup = null
        undo.add(current)
        return next
    }
}
