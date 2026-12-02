package app.stickerdock

import app.stickerdock.core.ReplyIntent
import app.stickerdock.core.ReplyTone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ReplyMatchTest {
    @Test
    fun matchesSupportedEnglishHinglishAndHindiMessages() {
        assertEquals(ReplyIntent.PLANS, ReplyIntent.detect("Can we move the call to tomorrow?"))
        assertEquals(ReplyIntent.CELEBRATE, ReplyIntent.detect("Finally pass ho gaya!"))
        assertEquals(ReplyIntent.THANKS, ReplyIntent.detect("आपका बहुत धन्यवाद!"))
        assertEquals(ReplyIntent.DISBELIEF, ReplyIntent.detect("You won’t believe this!"))
    }

    @Test
    fun matchingUsesWordBoundariesAndLeavesUnknownMessagesWithoutADraft() {
        assertNull(ReplyIntent.detect("Kabir sent a file."))
        assertNull(ReplyIntent.detect("I’m downstairs."))
        assertNotEquals(ReplyIntent.PLANS.draft(ReplyTone.WARM), ReplyIntent.PLANS.draft(ReplyTone.PLAYFUL))
    }
}
