package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.db.StickerDatabase
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.ui.PACK_CARD_THUMBS
import java.util.Properties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The library's own search forgives one typing slip (phone check 8 Dec: "drma" found nothing although "drama"
 * stickers were there), and the other fixes from that check that live in [Library]: a pack card's five thumbnails
 * and what a screen reader calls a sticker without a name.
 */
class LibraryTypoSearchTest {
    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private var clock = 1_000L
    private var seq = 0

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        lib = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
    }

    private fun add(salt: Int, label: String, rating: Rating = Rating.GENERAL, vault: Boolean = false): String =
        (lib.addSticker(TestWebp.vp8(salt = salt), Origin.IMPORT, label = label, rating = rating, vault = vault) as AddResult.Added).id

    private fun find(filter: StickerFilter) = lib.stickers(filter).map { it.id }

    @Test fun aMissingLetterStillFindsTheSticker() {
        val drama = add(1, "Full drama")
        add(2, "Chai time")
        assertEquals(listOf(drama), find(StickerFilter(query = "drma")))
        // The screens read the flow; it must answer the same.
        assertEquals(listOf(drama), runBlocking { lib.stickersFlow(StickerFilter(query = "drma")).first() }.map { it.id })
        assertEquals(listOf(drama), find(StickerFilter(query = "draama")))   // extra letter
        assertEquals(listOf(drama), find(StickerFilter(query = "drana")))    // wrong letter
        assertEquals(listOf(drama), find(StickerFilter(query = "darma")))    // neighbours swapped
        assertTrue(find(StickerFilter(query = "drm")).isEmpty())             // two letters short is another word
    }

    @Test fun exactAndPrefixMatchesStayAheadOfNearMisses() {
        val exact = add(1, "Drama queen")
        val near = add(2, "Drum roll")          // newer, and one wrong letter away from "dram"
        add(3, "Chai time")
        assertEquals(listOf(exact, near), find(StickerFilter(query = "dram")))
        // A full page of exact matches leaves no room for guesses.
        assertEquals(listOf(exact), find(StickerFilter(query = "dram", limit = 1)))
        // Callers that need the words as typed (reply suggestions) can turn it off.
        assertEquals(listOf(exact), find(StickerFilter(query = "dram", typos = false)))
    }

    @Test fun shortWordsMustBeTypedRight() {
        add(1, "lol")
        add(2, "so sad")
        assertTrue(find(StickerFilter(query = "lal")).isEmpty())
        assertTrue(find(StickerFilter(query = "sed")).isEmpty())
        assertEquals(1, find(StickerFilter(query = "lol")).size)
    }

    @Test fun nearMissesKeepTheSearchFilters() {
        val general = add(1, "Drama")
        val adult = add(2, "Drama night", rating = Rating.ADULT)
        val vaulted = add(3, "Drama private", vault = true)
        val deleted = add(4, "Drama gone")
        val moving = (lib.addSticker(TestWebp.animated(), Origin.IMPORT, label = "Drama moving") as AddResult.Added).id
        lib.deleteStickers(listOf(deleted))
        lib.setFavorite(general, true)

        // 18+ stays behind its switch, the vault behind its door, and deleted stickers stay gone.
        assertEquals(setOf(general, moving), find(StickerFilter(query = "drma")).toSet())
        assertEquals(setOf(general, moving, adult), find(StickerFilter(query = "drma", includeAdult = true)).toSet())
        assertEquals(listOf(vaulted), find(StickerFilter(query = "drma", vault = true, includeAdult = true)))
        // The Still / Moving / ★ Saved chips narrow a typo search as they narrow an exact one.
        assertEquals(listOf(moving), find(StickerFilter(query = "drma", kind = StickerKind.ANIMATED)))
        assertEquals(listOf(general), find(StickerFilter(query = "drma", kind = StickerKind.STATIC)))
        assertEquals(listOf(general), find(StickerFilter(query = "drma", favoritesOnly = true)))
    }

    @Test fun aPackCardGetsItsFifthThumbnail() {
        val pack = lib.createPack("Office", StickerKind.STATIC)
        val ids = (1..6).map { add(it, "s$it") }
        lib.addToPack(pack, ids)
        assertEquals(5, PACK_CARD_THUMBS)
        // The query stopped at four while the card drew five boxes, so the fifth stayed blank.
        assertEquals(ids.take(PACK_CARD_THUMBS), lib.packPreview(pack).map { it.id })
    }

    @Test fun packNamesForStickersRespectTheAgeGateAndTheVault() {
        val office = lib.createPack("Office", StickerKind.STATIC)
        val spicy = lib.createPack("Spicy", StickerKind.STATIC, rating = Rating.ADULT)
        val secret = lib.createPack("Secret", StickerKind.STATIC, vault = true)
        val a = add(1, "")
        val b = add(2, "", rating = Rating.ADULT)
        val c = add(3, "", vault = true)
        lib.addToPack(office, listOf(a))
        lib.addToPack(spicy, listOf(a, b))
        lib.addToPack(secret, listOf(c))

        assertEquals(mapOf(a to "Office"), runBlocking { lib.packNamesFlow().first() })
        assertEquals(mapOf(a to "Office", b to "Spicy"), runBlocking { lib.packNamesFlow(includeAdult = true).first() })
        assertEquals(mapOf(c to "Secret"), runBlocking { lib.packNamesFlow(includeAdult = true, vault = true).first() })
    }

    private fun item(label: String = "", tags: String = "", emojis: String = "", autoTags: String = "", autoCaption: String = "",
                     kind: StickerKind = StickerKind.STATIC) =
        StickerItem(id = "s", sha256 = "", kind = kind, rating = Rating.GENERAL, vault = false, bytes = 1, frames = 1, label = label,
            tags = tags, emojis = emojis, origin = "IMPORT", originRef = null, favorite = false, createdAt = 0, autoTags = autoTags,
            autoCaption = autoCaption)

    @Test fun spokenNameSaysMoreThanSticker() {
        // A name, else the caption read on the sticker.
        assertEquals("Calendar nod", item(label = "Calendar nod", tags = "office").spokenName("Office"))
        assertEquals("Kal milte hain", item(autoCaption = "Kal milte hain").spokenName())
        // No name: its first search words, with one emoji.
        assertEquals("Sticker: office, monday, tired, 😴", item(tags = "office monday tired boss", emojis = "😴,😂").spokenName("Office"))
        assertEquals("Sticker: chai", item(autoTags = "chai").spokenName())
        assertEquals("Sticker: 😂, 🔥", item(emojis = "😂,🔥").spokenName())
        assertEquals("Moving sticker: dance", item(tags = "dance", kind = StickerKind.ANIMATED).spokenName())
        // Nothing of its own: the pack it is in, and only then plain "Sticker".
        assertEquals("Sticker from Office", item().spokenName("Office"))
        assertEquals("Moving sticker from Party", item(kind = StickerKind.ANIMATED).spokenName("Party"))
        assertEquals("Sticker", item().spokenName())
        assertEquals("Sticker", item().spokenName(" "))
    }

    @Test fun wordlessMeansOnlyThePackCanDescribeIt() {
        assertTrue(item().wordless)
        assertFalse(item(label = "Calendar nod").wordless)
        assertFalse(item(autoCaption = "Kal milte hain").wordless)
        assertFalse(item(tags = "office").wordless)
        assertFalse(item(autoTags = "chai").wordless)
        assertFalse(item(emojis = "😂").wordless)
    }
}
