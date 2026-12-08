package app.stickerdock

import app.stickerdock.core.Tags
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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

    // ---- one typing slip, for the library's own search (phone check 8 Dec: "drma" did not find "drama") ----

    @Test fun oneSlipForgivesAMissingExtraWrongOrSwappedLetter() {
        assertTrue(Tags.oneSlip("drma", "drama"))     // missing letter
        assertTrue(Tags.oneSlip("dram", "drama"))     // ... at the end
        assertTrue(Tags.oneSlip("rama", "drama"))     // ... at the start
        assertTrue(Tags.oneSlip("draama", "drama"))   // extra letter
        assertTrue(Tags.oneSlip("dramas", "drama"))   // ... at the end
        assertTrue(Tags.oneSlip("drana", "drama"))    // wrong letter
        assertTrue(Tags.oneSlip("dramo", "drama"))    // ... at the end
        assertTrue(Tags.oneSlip("darma", "drama"))    // two neighbours swapped
        assertTrue(Tags.oneSlip("drama", "drama"))
    }

    @Test fun oneSlipStopsAtOneMistake() {
        assertFalse(Tags.oneSlip("drm", "drama"))     // two letters missing
        assertFalse(Tags.oneSlip("dmra", "drama"))    // a swap and a missing letter
        assertFalse(Tags.oneSlip("darna", "drama"))   // a swap and a wrong letter
        assertFalse(Tags.oneSlip("draaama", "drama")) // two extra letters
        assertFalse(Tags.oneSlip("comedy", "drama"))
    }

    @Test fun typoRankPutsWordsAsTypedBeforeForgivenOnes() {
        assertEquals(0, Tags.typoRank("drama", "Full drama queen"))
        assertEquals(0, Tags.typoRank("dram", "Full drama queen"))        // the start of a word is the word as typed
        assertEquals(1, Tags.typoRank("drma", "Full drama queen"))
        assertEquals(1, Tags.typoRank("DRMA queen", "full drama, queen")) // one word forgiven, the other exact; case and commas ignored
        assertEquals(1, Tags.typoRank("pyaar", "pyar wala love"))         // another Hinglish spelling counts as a slip
        assertNull(Tags.typoRank("drma king", "Full drama queen"))        // every word must be found
        assertNull(Tags.typoRank("comedy", "Full drama queen"))
        assertNull(Tags.typoRank("", "Full drama queen"))
        assertNull(Tags.typoRank("drma", ""))
    }

    @Test fun typoRankLeavesShortWordsAlone() {
        assertNull(Tags.typoRank("lal", "lol"))        // three letters: one slip is another word
        assertNull(Tags.typoRank("sed", "so sad"))
        assertEquals(0, Tags.typoRank("lol", "lol yaar"))
        assertEquals(4, Tags.TYPO_MIN_LENGTH)
        assertFalse(Tags.typoCandidate("lol ok"))
        assertTrue(Tags.typoCandidate("lol drama"))
    }
}
