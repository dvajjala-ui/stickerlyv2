package app.stickerdock

import app.stickerdock.host.AddErrors
import app.stickerdock.library.PackOrder
import app.stickerdock.ui.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PackOrderTest {
    private val ids = listOf("a", "b", "c", "d", "e")

    @Test fun toFrontKeepsRelativeOrder() {
        assertEquals(listOf("b", "d", "a", "c", "e"), PackOrder.toFront(ids, setOf("d", "b")))
        assertEquals(ids, PackOrder.toFront(ids, emptySet()))
        assertEquals(ids, PackOrder.toFront(ids, setOf("zz")))
    }

    @Test fun moveNudgesAndClamps() {
        assertEquals(listOf("a", "c", "b", "d", "e"), PackOrder.move(ids, "c", -1))
        assertEquals(listOf("a", "b", "d", "c", "e"), PackOrder.move(ids, "c", 1))
        assertEquals(ids, PackOrder.move(ids, "a", -1))             // already first
        assertEquals(ids, PackOrder.move(ids, "e", 3))              // already last
        assertEquals(listOf("b", "c", "d", "e", "a"), PackOrder.move(ids, "a", 99))
        assertEquals(ids, PackOrder.move(ids, "missing", 1))
    }
}

class AddErrorsTest {
    @Test fun knownWhatsAppErrorsBecomePlainSentences() {
        assertTrue("already" in AddErrors.plain("sticker pack already added"))
        assertTrue("animated" in AddErrors.plain("animated sticker pack is not supported"))
        assertTrue("too big" in AddErrors.plain("sticker size should be less than 100KB"))
        assertTrue("3 to 30" in AddErrors.plain("sticker pack must have at least 3 stickers"))
        assertTrue("cover" in AddErrors.plain("tray image is invalid"))
    }

    @Test fun neverShowsRawDeveloperText() {
        val raw = "java.lang.IllegalStateException: provider returned null cursor for authority x"
        val plain = AddErrors.plain(raw)
        assertFalse("java" in plain || "cursor" in plain, plain)
        assertTrue(AddErrors.plain(null).isNotBlank())
        assertTrue(AddErrors.plain("something new").contains("Try again"))
    }
}

class ThemeModeTest {
    @Test fun parsesAndResolves() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.parse("bogus"))
        assertEquals(ThemeMode.DARK, ThemeMode.parse("DARK"))
        assertTrue(ThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ThemeMode.LIGHT.isDark(systemDark = true))
        assertTrue(ThemeMode.DARK.isDark(systemDark = false))
    }
}
