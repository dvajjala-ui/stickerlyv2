package app.stickerdock.android.create

import org.junit.Assert.assertEquals
import org.junit.Test

/** When the creators close at once, ask first, or wait (back button and system back share this rule). */
class LeaveRuleTest {
    @Test fun nothingChangedLeavesAtOnce() {
        assertEquals(Leave.NOW, leaveRule(edited = false, making = false, saving = false))
    }

    @Test fun editsAskBeforeDiscarding() {
        assertEquals(Leave.ASK, leaveRule(edited = true, making = false, saving = false))
    }

    @Test fun aStickerBeingMadeAsksWhetherToStopEvenWithoutEdits() {
        assertEquals(Leave.ASK_STOP, leaveRule(edited = false, making = true, saving = false))
        assertEquals(Leave.ASK_STOP, leaveRule(edited = true, making = true, saving = false))
    }

    @Test fun aStickerBeingWrittenIsNeverInterrupted() {
        // No silent exit that could leave a half-written sticker: back waits for the write, whatever else is true.
        for (edited in listOf(true, false)) for (making in listOf(true, false))
            assertEquals(Leave.WAIT, leaveRule(edited, making, saving = true))
    }
}
