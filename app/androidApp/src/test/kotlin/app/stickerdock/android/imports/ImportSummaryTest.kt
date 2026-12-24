package app.stickerdock.android.imports

import org.junit.Assert.assertEquals
import org.junit.Test

class ImportSummaryTest {
    @Test fun theSummarySaysHowManyCouldNotComeIn() {
        assertEquals("Done: 116 added · 3 couldn't be brought in · 5 packs", ImportSummary(5, 116, 0, 3).describe())
    }
}
