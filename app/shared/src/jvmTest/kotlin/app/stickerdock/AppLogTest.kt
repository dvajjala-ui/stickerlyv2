package app.stickerdock

import app.stickerdock.core.AppLog
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Caught errors reach the host's log with their cause chain, and a broken or missing sink never throws. */
class AppLogTest {
    @AfterTest fun reset() { AppLog.sink = null }

    @Test fun anErrorIsWrittenWithItsCauses() {
        val lines = mutableListOf<Pair<String, String>>()
        AppLog.sink = { tag, message -> lines += tag to message }
        val cause = IllegalStateException("socket closed")
        AppLog.warn("discover", "page at 0 didn't load", RuntimeException("request failed", cause))
        assertEquals(1, lines.size)
        assertEquals("discover", lines[0].first)
        assertEquals("page at 0 didn't load: RuntimeException: request failed <- IllegalStateException: socket closed", lines[0].second)
    }

    @Test fun aMessageWithoutAnErrorIsWrittenAsIs() {
        val lines = mutableListOf<String>()
        AppLog.sink = { _, message -> lines += message }
        AppLog.warn("discover", "search_stickers_v2 answered 500, using the fallback")
        assertEquals(listOf("search_stickers_v2 answered 500, using the fallback"), lines)
    }

    @Test fun noSinkOrAFailingSinkIsHarmless() {
        AppLog.warn("discover", "nobody listens", IllegalStateException("x"))
        AppLog.sink = { _, _ -> error("the log itself broke") }
        AppLog.warn("discover", "still fine")
        // A cause chain that loops back on itself stops instead of running forever.
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        val lines = mutableListOf<String>()
        AppLog.sink = { _, message -> lines += message }
        AppLog.warn("discover", "loop", a)
        assertTrue(lines.single().count { it == '<' } <= 3)
    }
}
