package app.stickerdock.create

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class StickerEditHistoryTest {
    @Test fun typingAndDraggingEachTakeOneUndo() {
        val history = StickerEditHistory<String>()
        history.record("", StickerEditGroup.CAPTION)
        history.record("Hi", StickerEditGroup.CAPTION)
        history.record("Hinglish", StickerEditGroup.PHOTO_POSITION)
        history.record("Moved once", StickerEditGroup.PHOTO_POSITION)

        assertEquals("Hinglish", history.undo("Moved twice"))
        assertEquals("", history.undo("Hinglish"))
        assertEquals("Hinglish", history.redo(""))
        assertEquals("Moved twice", history.redo("Hinglish"))
    }

    @Test fun aNewEditAfterUndoDiscardsRedoAndHistoryIsBounded() {
        val history = StickerEditHistory<Int>()
        repeat(25) { history.record(it) }
        assertEquals(24, history.undo(25))
        history.record(24)
        assertFalse(history.canRedo)
        var current = 100
        repeat(20) { current = requireNotNull(history.undo(current)) }
        assertEquals(5, current)
        assertNull(history.undo(current))
    }
}
