package app.stickerdock

import app.stickerdock.core.Tags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The forgiving-search fallback: Hinglish spellings and small typos still find a sticker. */
class TagsSearchTest {
    @Test fun foldCollapsesRepeatsAndTransliterations() {
        assertEquals("pyar", Tags.fold("pyaar"))
        assertEquals("sahi", Tags.fold("sahiii"))
        assertEquals("yar", Tags.fold("yaar"))
        assertEquals("are", Tags.fold("arre"))
        assertEquals("foto", Tags.fold("photo"))
    }

    @Test fun looseMatchHandlesHinglishSpellings() {
        assertTrue(Tags.looseMatch("pyaar", "pyar love forever"))
        assertTrue(Tags.looseMatch("yaar", "arre yaar bro"))
        assertTrue(Tags.looseMatch("arre yaar", "yaar arre funny"))
    }

    @Test fun looseMatchToleratesSingleTypos() {
        assertTrue(Tags.looseMatch("hello", "hallo there"))   // one substitution after folding
        assertTrue(Tags.looseMatch("chaii", "morning chai"))  // doubled vowel folds away
    }

    @Test fun looseMatchRejectsUnrelatedAndShortMismatches() {
        assertFalse(Tags.looseMatch("cat", "dog bird"))
        assertFalse(Tags.looseMatch("ok", "om namah"))        // short words must match closely
        assertFalse(Tags.looseMatch("arre xyz", "yaar arre")) // every query word must match something
    }
}
