package app.stickerdock

import app.stickerdock.host.Prefs
import app.stickerdock.ui.Onboarding
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OnboardingTest {
    private class MapPrefs : Prefs {
        val values = mutableMapOf<String, Any?>()
        override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun getString(key: String) = values[key] as? String
        override fun putString(key: String, value: String?) { values[key] = value }
    }

    @Test fun picksComeFirstInPickOrderAndTheRestKeepTheirPlace() {
        val moods = listOf("lol", "gussa", "sad", "pyaar", "chai")
        assertEquals(listOf("chai", "sad", "lol", "gussa", "pyaar"), Onboarding.ordered(moods, listOf("chai", "sad")) { it })
        assertEquals(moods, Onboarding.ordered(moods, emptyList()) { it }, "no picks, no change")
        assertEquals(moods, Onboarding.ordered(moods, listOf("unknown")) { it }, "a pick that isn't a mood changes nothing")
    }

    @Test fun firstRunShowsOnceAndKeepsThePicks() {
        val prefs = MapPrefs()
        assertTrue(Onboarding.needed(prefs))
        Onboarding.finish(prefs, listOf("pyaar", "chai"))
        assertFalse(Onboarding.needed(prefs))
        assertEquals(listOf("pyaar", "chai"), Onboarding.picks(prefs))
        Onboarding.finish(prefs, emptyList())
        assertEquals(emptyList(), Onboarding.picks(prefs), "Skip with nothing picked stores nothing")
    }

    @Test fun storedPicksAreReadForgivingly() {
        assertEquals(listOf("lol", "sad"), Onboarding.parse(" lol, ,sad,lol ,"))
        assertEquals(emptyList(), Onboarding.parse(null))
    }
}
