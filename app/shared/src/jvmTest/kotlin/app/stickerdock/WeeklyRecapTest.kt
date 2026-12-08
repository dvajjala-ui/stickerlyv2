package app.stickerdock

import app.stickerdock.ui.WeeklyRecap
import app.stickerdock.ui.WeeklyRecap.Step
import kotlin.test.Test
import kotlin.test.assertEquals

/** Home's weekly recap (owner, 9 Dec, TODO 13): when the card shows, when it goes, and what it says. */
class WeeklyRecapTest {
    private val day = 24L * 60 * 60 * 1000
    private val start = 1_700_000_000_000L
    private val end = start + 7 * day

    @Test fun theFirstVisitStartsTheWeekAndNothingShowsDuringIt() {
        assertEquals(Step(start, null, false), WeeklyRecap.step(start, null, null, used = 0))
        assertEquals(Step(start, null, false), WeeklyRecap.step(start + 6 * day, start, null, used = 40))
    }

    @Test fun aBusyWeekShowsForThreeDaysThenTheNextWeekStarts() {
        assertEquals(Step(start, end, true), WeeklyRecap.step(end, start, null, used = 3))
        assertEquals(Step(start, end, true), WeeklyRecap.step(end + 2 * day, start, end, used = 3))
        assertEquals(Step(end, null, false), WeeklyRecap.step(end + 3 * day, start, end, used = 3))
    }

    @Test fun aQuietWeekShowsNothingAndTheNextWeekStarts() {
        assertEquals(Step(end, null, false), WeeklyRecap.step(end + day, start, null, used = 2))
    }

    @Test fun weeksThatEndedWhileTheAppWasClosedAreSkippedOnTheSameDay() {
        // Opened again 23 days in: the weeks that ended unseen pass, and the current one started on day 21.
        assertEquals(Step(start + 21 * day, null, false), WeeklyRecap.step(start + 23 * day, start, null, used = 50))
        // A card that showed long ago does not come back either.
        assertEquals(Step(start + 21 * day, null, false), WeeklyRecap.step(start + 23 * day, start, end, used = 50))
    }

    @Test fun theXClosesTheCardUntilTheNextWeekEnds() {
        val closed = WeeklyRecap.closed(end + day, start)
        assertEquals(Step(end, null, false), closed)
        assertEquals(Step(end, null, false), WeeklyRecap.step(end + 2 * day, closed.since, closed.shownAt, used = 9))
        assertEquals(Step(end, end + 7 * day, true), WeeklyRecap.step(end + 7 * day, closed.since, closed.shownAt, used = 9))
    }

    @Test fun aClockThatWentBackStartsTheWeekAgain() {
        assertEquals(Step(start - day, null, false), WeeklyRecap.step(start - day, start, null, used = 9))
    }

    @Test fun theLineSaysTheCountsInPlainWords() {
        assertEquals("You used 12 stickers and saved 3 new ones", WeeklyRecap.line(12, 3))
        assertEquals("You used 1 sticker and saved 1 new one", WeeklyRecap.line(1, 1))
        assertEquals("You used 5 stickers", WeeklyRecap.line(5, 0))
    }
}
