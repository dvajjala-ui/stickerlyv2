package app.stickerdock

import app.stickerdock.core.Formats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FormatsTest {
    @Test fun compactCountsReadLikeAStoreApp() {
        assertEquals("0", Formats.compactCount(0))
        assertEquals("792", Formats.compactCount(792))
        assertEquals("1K", Formats.compactCount(1_000))
        assertEquals("1.1K", Formats.compactCount(1_149))
        assertEquals("39.2K", Formats.compactCount(39_250))
        assertEquals("370K", Formats.compactCount(370_400))
        assertEquals("999K", Formats.compactCount(999_999))
        assertEquals("1.2M", Formats.compactCount(1_234_567))
        assertEquals("0", Formats.compactCount(-5))
    }

    @Test fun agesAreShortAndNeverWrong() {
        val now = Formats.epochMillis("2026-12-04T12:00:00Z")!!
        assertEquals("now", Formats.ago("2026-12-04T11:30:00+00:00", now))
        assertEquals("16h", Formats.ago("2026-12-03T20:00:00.123456+00:00", now))
        assertEquals("3d", Formats.ago("2026-12-01T12:00:00Z", now))
        assertEquals("2w", Formats.ago("2026-11-18T12:00:00Z", now))
        assertEquals("6mo", Formats.ago("2026-06-01T12:00:00Z", now))
        assertEquals("1y", Formats.ago("2025-11-01T12:00:00Z", now))
        assertNull(Formats.ago(null, now))
        assertNull(Formats.ago("yesterday", now))
    }

    @Test fun timestampsHonourOffsets() {
        assertEquals(0L, Formats.epochMillis("1970-01-01T00:00:00Z"))
        assertEquals(0L, Formats.epochMillis("1970-01-01T05:30:00+05:30"))
        assertEquals(86_400_000L, Formats.epochMillis("1970-01-02"))
        assertEquals(Formats.epochMillis("2026-12-04T06:30:00Z"), Formats.epochMillis("2026-12-04 12:00:00+0530"))
    }
}
