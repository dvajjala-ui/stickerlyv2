package app.stickerdock

import app.stickerdock.core.WebmInfo
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The two files are ffmpeg's: a red square with libvpx-vp9, half see-through (yuva420p) and solid (yuv420p). */
internal object TestWebm {
    val seeThrough = Base64.decode("GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwEAAAAAAAJcEU2bdLpNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHWTbuMU6uEElTDZ1OsggE2TbuMU6uEHFO7a1OsggJG7AEAAAAAAABZAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmsCrXsYMPQkBNgIxMYXZmNjMuMS4xMDFXQYxMYXZmNjMuMS4xMDFEiYhAaQAAAAAAABZUrmvbrgEAAAAAAABS14EBc8WIbwBDKJkRAdycgQAitZyDdW5kiIEAhoVWX1ZQOYOBASPjg4QF9eEA4JSwgRC6gRCagQJTwIEBVbCEVbmBAVXugQHsAQAAAAAAAAIAABJUw2f+c3OfY8CAZ8iZRaOHRU5DT0RFUkSHjExhdmY2My4xLjEwMXNz2WPAi2PFiG8AQyiZEQHcZ8ikRaOHRU5DT0RFUkSHl0xhdmM2My4xLjEwMSBsaWJ2cHgtdnA5Z8ihRaOIRFVSQVRJT05Eh5MwMDowMDowMC4yMDAwMDAwMDAAH0O2dUCH54EAoM+hq4EAAACCSYNCAADwAPYAOCQcGEoAADBgAAAQv//3Ha////9f3/////IqwAB1oZ+mne6BAaWYgkmDQgAA8AD2ADgkHBhKAAAwYAAAQnAAoLGhk4EAZACGAECSnABQAAADIAAAQkB1oZamlO6BAaWPhgBAkpwAUAAAAyAAAEJA+4GcHFO7a5G7j7OBALeK94EB8YIBufCBAw==")
    val solid = Base64.decode("GkXfo59ChoEBQveBAULygQRC84EIQoKEd2VibUKHgQJChYECGFOAZwEAAAAAAAIVEU2bdLpNu4tTq4QVSalmU6yBoU27i1OrhBZUrmtTrIHWTbuMU6uEElTDZ1OsggEyTbuMU6uEHFO7a1OsggH/7AEAAAAAAABZAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAVSalmsCrXsYMPQkBNgIxMYXZmNjMuMS4xMDFXQYxMYXZmNjMuMS4xMDFEiYhAaQAAAAAAABZUrmvXrgEAAAAAAABO14EBc8WIr/BCtzT91V6cgQAitZyDdW5kiIEAhoVWX1ZQOYOBASPjg4QF9eEA4JCwgRC6gRCagQJVsIRVuYEBVe6BAOwBAAAAAAAAAgAAElTDZ/5zc59jwIBnyJlFo4dFTkNPREVSRIeMTGF2ZjYzLjEuMTAxc3PZY8CLY8WIr/BCtzT91V5nyKRFo4dFTkNPREVSRIeXTGF2YzYzLjEuMTAxIGxpYnZweC12cDlnyKFFo4hEVVJBVElPTkSHkzAwOjAwOjAwLjIwMDAwMDAwMAAfQ7Z1xeeBAKOrgQAAgIJJg0IAAPAA9gA4JBwYSgAAMGAAABC///cdr////1/f////8irAAKOTgQBkAIYAQJKcAFAAAAMgAABCQBxTu2uRu4+zgQC3iveBAfGCAbXwgQM=")
}

class WebmInfoTest {
    private val seeThrough = TestWebm.seeThrough
    private val solid = TestWebm.solid

    @Test fun saysWhetherAVideoStickerIsSeeThrough() {
        assertEquals(true, WebmInfo.hasAlpha(seeThrough))
        assertEquals(false, WebmInfo.hasAlpha(solid))
    }

    @Test fun damagedFilesAreUnknownAndNeverCrash() {
        assertNull(WebmInfo.hasAlpha(ByteArray(0)))
        // Track entries inside track entries without end used to run out of stack.
        val header = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x80.toByte())
        assertNull(WebmInfo.hasAlpha(header + ByteArray(400_000) { if (it % 2 == 0) 0xAE.toByte() else -1 }))
        assertNull(WebmInfo.hasAlpha(TestWebp.vp8()))
        for (n in seeThrough.indices) WebmInfo.hasAlpha(seeThrough.copyOf(n))
        for (n in solid.indices) WebmInfo.hasAlpha(solid.copyOf().also { it[n] = -1 })
    }
}
