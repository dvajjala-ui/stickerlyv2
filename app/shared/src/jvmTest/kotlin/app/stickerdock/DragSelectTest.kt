package app.stickerdock

import app.stickerdock.ui.DragSelect
import kotlin.test.Test
import kotlin.test.assertEquals

/** Drag-to-select in My stickers (owner, 9 Dec): which stickers a drag picks, and how fast the grid scrolls at an edge. */
class DragSelectTest {
    private val ids = listOf("a", "b", "c", "d", "e", "f")

    @Test fun aDragPicksEveryStickerBetweenItsStartAndTheFinger() {
        assertEquals(setOf("b", "c", "d"), DragSelect.run(ids, emptySet(), anchor = 1, current = 3))
        assertEquals(setOf("b", "c", "d"), DragSelect.run(ids, emptySet(), anchor = 3, current = 1), "dragging up works too")
        assertEquals(setOf("c"), DragSelect.run(ids, emptySet(), anchor = 2, current = 2), "the held sticker alone")
        assertEquals(setOf("f", "a", "b"), DragSelect.run(ids, setOf("f"), anchor = 0, current = 1), "what was picked before stays")
        assertEquals(setOf("e", "f"), DragSelect.run(ids, emptySet(), anchor = 4, current = 99), "past the end stops at the last")
        assertEquals(setOf("x"), DragSelect.run(emptyList(), setOf("x"), anchor = 0, current = 3))
    }

    @Test fun draggingBackGivesStickersUpAgain() {
        val before = setOf("a")
        val far = DragSelect.run(ids, before, anchor = 2, current = 5)
        val back = DragSelect.run(ids, before, anchor = 2, current = 3)
        assertEquals(setOf("a", "c", "d", "e", "f"), far)
        assertEquals(setOf("a", "c", "d"), back, "each move is worked out from the start, so e and f drop out")
    }

    @Test fun theGridScrollsFasterTheDeeperTheFingerIsInAnEdge() {
        fun speed(y: Float) = DragSelect.edgeSpeed(y, height = 1000f, edge = 100f, max = 20f)
        assertEquals(0f, speed(500f))
        assertEquals(0f, speed(100f))
        assertEquals(10f, speed(950f))
        assertEquals(20f, speed(1000f))
        assertEquals(20f, speed(1300f), "a finger below the grid is capped at full speed")
        assertEquals(-10f, speed(50f))
        assertEquals(-20f, speed(-40f))
        assertEquals(0f, DragSelect.edgeSpeed(0f, height = 1000f, edge = 0f, max = 20f), "no edge, no scrolling")
    }
}
