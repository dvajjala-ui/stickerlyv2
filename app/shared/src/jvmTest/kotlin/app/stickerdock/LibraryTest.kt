package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.db.StickerDatabase
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackTidy
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerSort
import java.util.Properties
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryTest {
    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private lateinit var files: MemoryFiles
    private val changed = mutableListOf<String>()
    private var clock = 1_000L
    private var seq = 0

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        files = MemoryFiles()
        lib = Library(StickerDatabase(driver), files, now = { clock++ }, newId = { "id-${++seq}" })
        lib.listener = app.stickerdock.library.PackChangeListener { changed += it }
    }

    @Test fun resettingRestoresTheSameFilesAndPackMembershipAfterNormalTrashExpiry() {
        val ids = listOf(addStatic(1), addStatic(2), addStatic(3))
        val pack = lib.autoPack(ids, "After reset").single()
        val expected = lib.packStickers(pack).map { it.id }
        val originals = ids.associateWith { files.read(it)!!.copyOf() }

        assertEquals(3, lib.clearLibraryWithBackup())
        assertTrue(lib.stickers(StickerFilter()).isEmpty())
        assertTrue(lib.packStickers(pack).isEmpty())
        clock += 8L * 24 * 60 * 60 * 1000
        assertEquals(0, lib.purgeDeleted(clock - 7L * 24 * 60 * 60 * 1000))
        assertTrue(lib.hasLibraryReset())
        files.delete(ids.first()) // the independent copy must be able to repair a missing original

        assertEquals(3, lib.restoreLibraryReset())
        assertEquals(expected, lib.packStickers(pack).map { it.id })
        for (id in ids) assertContentEquals(originals[id], files.read(id))
        assertFalse(lib.hasLibraryReset())
    }

    @Test fun reimportingAfterResetKeepsPackPlacesAndLeavesTheVaultUntouched() {
        val ids = listOf(addStatic(6), addStatic(7), addStatic(8))
        val vault = (lib.addSticker(TestWebp.vp8(salt = 9), Origin.IMPORT, vault = true) as AddResult.Added).id
        val pack = lib.autoPack(ids, "Still ours").single()
        val bytes = files.read(ids.first())!!.copyOf()
        assertEquals(3, lib.clearLibraryWithBackup())
        assertEquals(listOf(vault), lib.stickers(StickerFilter(vault = true)).map { it.id })

        val imported = assertIs<AddResult.Added>(lib.addSticker(bytes, Origin.IMPORT))
        assertEquals(ids.first(), imported.id)
        assertEquals(listOf(ids.first()), lib.packStickers(pack).map { it.id })
        assertEquals(2, lib.restoreLibraryReset())
        assertEquals(ids, lib.packStickers(pack).map { it.id })
    }

    @Test fun missingStickerAbortsResetAndLeavesTheOtherStickersVisible() {
        val first = addStatic(4)
        val missing = addStatic(5)
        files.delete(missing)
        assertFailsWith<IllegalStateException> { lib.clearLibraryWithBackup() }
        assertEquals(setOf(first, missing), lib.stickers(StickerFilter()).map { it.id }.toSet())
        assertFalse(lib.hasLibraryReset())
        assertEquals(setOf(first), files.data.keys)
    }

    @Test fun anArchiveOpenedAgainCompletesItsPacksAndThePackOfAnOlderVersion() {
        val stills = (1..10).map { addStatic(it) }
        val older = lib.autoPack(stills, "Cats").single()
        val moving = (2..36).map { (lib.addSticker(TestWebp.animated(frames = it), Origin.IMPORT) as AddResult.Added).id }

        val packs = lib.importWholePack("zip/k", "Cats", "StickerDock", stills + moving.take(4), adopt = true)
        assertEquals(older, packs.first(), "the stills are already a pack")
        assertEquals(2, lib.packs().size)

        val again = lib.importWholePack("zip/k", "Cats", "StickerDock", stills + moving, adopt = true)
        assertEquals(packs, again.take(2))
        assertEquals(listOf(10, 30, 5), again.map { lib.packStickers(it).size })
        assertEquals("Cats · Animated 2", lib.pack(again.last())?.name)
        assertEquals(again, lib.importWholePack("zip/k", "Cats", "StickerDock", stills + moving, adopt = true))
        assertEquals(3, lib.packs().size)
    }

    @Test fun aPackBroughtInAgainAfterARatingChangeGetsNoTwin() {
        val ids = (1..4).map { addStatic(it) }
        val packs = lib.importWholePack("zip/r", "Cats", "StickerDock", ids)
        lib.setRating(ids.take(2), Rating.ADULT)
        val more = addStatic(5)
        val again = lib.importWholePack("zip/r", "Cats", "StickerDock", ids + more)
        assertTrue(packs.single() in again)
        val held = lib.packs(includeAdult = true).flatMap { p -> lib.packStickers(p.id).map { it.id } }
        assertEquals((ids + more).sorted(), held.sorted(), "each sticker is in one pack")
        assertEquals(listOf(more), lib.packs().flatMap { p -> lib.packStickers(p.id).map { it.id } }, "the new one is in sight with 18+ off")
    }

    @Test fun whatsAppHearsOfAPackOnceItIsSaved() {
        val ids = (1..3).map { addStatic(it) }
        var seen = -1
        lib.listener = app.stickerdock.library.PackChangeListener { packIds ->
            seen = packIds.sumOf { lib.packStickers(it).size }
            lib.listener = null
            error("asked too early would undo the pack")
        }
        runCatching { lib.importWholePack("zip/s", "Cats", "StickerDock", ids) }
        assertEquals(3, seen)
        assertEquals(3, lib.packs().single().count, "the pack was saved before anyone was told")
    }

    @Test fun aConvertedFileIsKnownAgainUntilItsStickerIsDeleted() {
        val id = addStatic(1)
        assertNull(lib.convertedSticker("file"))
        lib.rememberConverted("file", id, 9)
        assertEquals(id, lib.convertedSticker("file"))
        assertTrue(lib.activeImports().isEmpty())
        lib.deleteStickers(listOf(id))
        assertNull(lib.convertedSticker("file"))
    }

    @Test fun privatePacksStayOffTheWhatsAppShelf() {
        val pack = lib.createPack("Private", StickerKind.STATIC, vault = true)
        val stickers = (1..3).map { addStatic(it, vault = true) }
        lib.addToPack(pack, stickers)
        lib.setShelf(pack, true)

        assertEquals(stickers, lib.packStickers(pack).map { it.id })
        assertTrue(lib.shelfPacks().isEmpty())
        assertTrue(runBlocking { lib.shelfFlow().first() }.isEmpty())
    }

    /** Home's weekly recap (TODO 13): stickers used and saved since a time, most used first; no vault, deleted or hidden 18+. */
    @Test fun aWeekCountsUsedAndSavedStickersAndListsTheMostUsed() {
        val old = addStatic(1)
        clock = 10_000L
        val since = clock
        val a = addStatic(2)
        val b = addStatic(3)
        addStatic(4)
        val adult = addStatic(5, rating = Rating.ADULT)
        val vaulted = addStatic(6, vault = true)
        val gone = addStatic(7)
        repeat(3) { lib.markUsed(b) }
        listOf(a, old, adult, vaulted, gone).forEach(lib::markUsed)
        lib.deleteStickers(listOf(gone))

        val week = lib.week(since)
        assertEquals(3L, week.used, "b, a and the older one; a sticker counts once however often it was sent")
        assertEquals(3L, week.added, "the three saved since, without the 18+, vault and deleted ones")
        assertEquals(listOf(b, old, a), week.top.map { it.id }, "most used first, then the latest used")
        val all = lib.week(since, includeAdult = true, top = 2)
        assertEquals(4L to 4L, all.used to all.added)
        assertEquals(listOf(b, adult), all.top.map { it.id })
        assertEquals(0L, lib.week(clock + 1).used, "nothing used since now")
    }

    private fun addStatic(salt: Int, label: String = "", rating: Rating = Rating.GENERAL, vault: Boolean = false): String =
        (lib.addSticker(TestWebp.vp8(salt = salt), Origin.IMPORT, label = label, rating = rating, vault = vault) as AddResult.Added).id

    @Test fun dedupesByContentAndRestoresSoftDeleted() {
        val id = addStatic(1)
        assertIs<AddResult.Duplicate>(lib.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT))
        lib.deleteStickers(listOf(id))
        assertTrue(lib.stickers(StickerFilter()).isEmpty())
        val again = lib.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT)
        assertEquals(AddResult.Added(id, restored = true), again)
        assertEquals(1, lib.stickers(StickerFilter()).size)
        assertEquals(1, files.data.size)
    }

    @Test fun rejectsInvalidStickersWithoutWritingFiles() {
        val result = lib.addSticker(TestWebp.vp8(300, 300), Origin.IMPORT)
        assertIs<AddResult.Rejected>(result)
        assertTrue(files.data.isEmpty())
    }

    @Test fun packsEnforceKindVaultAndThirtyCap() {
        val pack = lib.createPack("Office", StickerKind.STATIC)
        val ids = (1..32).map { addStatic(it) }
        val animated = (lib.addSticker(TestWebp.animated(), Origin.IMPORT) as AddResult.Added).id
        val vaulted = addStatic(99, vault = true)
        val result = lib.addToPack(pack, ids + animated + vaulted)
        assertEquals(30, result.added.size)
        assertEquals("Pack is full (30 stickers)", result.skipped[ids[30]])
        assertEquals("Animated stickers need an animated pack", result.skipped[animated])
        assertEquals("Vault stickers stay in vault packs", result.skipped[vaulted])
        assertEquals(30, lib.pack(pack)!!.count)
        assertEquals(ids.first(), lib.pack(pack)!!.trayStickerId)
    }

    @Test fun adultStickerMakesPackAdultAndHiddenByDefault() {
        val pack = lib.createPack("Spicy", StickerKind.STATIC)
        lib.addToPack(pack, listOf(addStatic(1), addStatic(2, rating = Rating.ADULT), addStatic(3)))
        assertEquals(Rating.ADULT, lib.pack(pack)!!.rating)
        assertTrue(lib.packs(includeAdult = false).none { it.id == pack })
        assertTrue(lib.packs(includeAdult = true).any { it.id == pack })
        assertEquals(2, lib.stickers(StickerFilter(includeAdult = false)).size)
    }

    @Test fun shelfOnlyExposesReadyPacksAndVersionBumpsOnEdits() {
        val pack = lib.createPack("Shelf", StickerKind.STATIC)
        val ids = (1..3).map { addStatic(it) }
        lib.addToPack(pack, ids.take(2))
        lib.setShelf(pack, true)
        assertTrue(lib.shelfPacks().isEmpty(), "2 stickers is below WhatsApp's minimum")
        lib.addToPack(pack, listOf(ids[2]))
        assertEquals(listOf(pack), lib.shelfPacks().map { it.id })
        val v1 = lib.pack(pack)!!.dataVersion
        lib.updateMeta(ids[0], "Monday mood", "office monday", "😩")
        val v2 = lib.pack(pack)!!.dataVersion
        assertTrue(v2 > v1)
        lib.deleteStickers(listOf(ids[1]))
        assertTrue(lib.shelfPacks().isEmpty(), "deleting below 3 removes it from WhatsApp")
        val managed = runBlocking { lib.shelfFlow().first() }
        assertEquals(listOf(pack to 2), managed.map { it.id to it.count }, "the shelf screen still lists it so the user can fix it")
        assertTrue(lib.pack(pack)!!.dataVersion > v2)
        assertTrue(pack in changed)
        lib.undoDelete(listOf(ids[1]))
        assertEquals(1, lib.shelfPacks().size)
        lib.setShelf(pack, false)
        assertTrue(lib.shelfPacks().isEmpty())
        assertTrue(runBlocking { lib.shelfFlow().first() }.isEmpty())
    }

    @Test fun stickerLySpellingsOfOnePackBecomeOnePack() {
        val ids = (1..8).map { addStatic(it) }
        val packs = lib.packImported(mapOf(
            "angry [ZBTPUA]" to ids.take(3), "angry" to ids.subList(3, 5),
            "My stickers []" to ids.subList(5, 7), "" to ids.subList(7, 8)), fallback = "From WhatsApp")
        val names = packs.map { lib.pack(it)!!.name to lib.pack(it)!!.count }
        assertEquals(listOf("angry" to 5, "From WhatsApp" to 3), names, "2 of \"My stickers\" is under the 4 a pack of its own needs")
    }

    @Test fun aPackFromAnotherAppComesInOnceAndThenOnlyGrows() {
        val have = addStatic(1)                     // already here from the WhatsApp folder
        val fresh = (2..4).map { addStatic(it) }
        val key = "com.example.stickers.provider/42"
        val pack = lib.importAppPack(key, "Couples 🔥 [YQKXWZ]", "felipestickers", listOf(have) + fresh)!!
        val info = lib.pack(pack)!!
        assertEquals("Couples 🔥", info.name)
        assertEquals("felipestickers", info.publisher)
        assertEquals(4, info.count)
        assertTrue(info.fromOtherApp)
        assertFalse(info.fromDiscover)
        assertFalse(info.followUpdates)

        val later = addStatic(5)
        assertEquals(pack, lib.importAppPack(key, "Couples 🔥 [YQKXWZ]", "felipestickers", listOf(have) + fresh + later))
        assertEquals(5, lib.pack(pack)!!.count, "bringing it in again adds what's new, no second pack")
        assertEquals(1, lib.packs().count { it.fromOtherApp })
        assertNull(lib.importAppPack("other/1", "Empty", "x", emptyList()))
    }

    @Test fun tidyFoldsRepeatedImportsAndLeavesWhatsAppAndOwnPacksAlone() {
        val ids = (1..40).map { addStatic(it) }
        fun imported(name: String, items: List<String>) =
            lib.createPack(name, StickerKind.STATIC, origin = Library.IMPORT_ORIGIN).also { lib.addToPack(it, items) }
        val first = imported("From WhatsApp", ids.take(30))
        val second = imported("From WhatsApp", ids.subList(30, 35))   // the folder imported a second time
        val third = imported("From WhatsApp 2", ids.subList(35, 40))
        val coded = imported("angry [ZBTPUA]", ids.take(3))
        val inWhatsApp = imported("Couples 🔥 [YQKXWZ]", ids.take(4)).also { lib.setShelf(it, true) }
        val mine = lib.createPack("Office [x]", StickerKind.STATIC).also { lib.addToPack(it, ids.take(3)) }

        assertEquals(PackTidy.Summary(renamed = 2, folded = 1), lib.importedPackTidy())
        assertEquals(PackTidy.Summary(renamed = 2, folded = 1), lib.tidyImportedPacks())

        assertEquals("From WhatsApp" to 30, lib.pack(first)!!.let { it.name to it.count })
        assertEquals("From WhatsApp 2", lib.pack(second)!!.name)
        assertEquals(ids.subList(30, 40), lib.packStickers(second).map { it.id }, "the third pack's stickers moved in, in order")
        assertNull(lib.pack(third), "the emptied pack is the only row that goes")
        assertEquals("angry", lib.pack(coded)!!.name)
        assertEquals("Couples 🔥 [YQKXWZ]", lib.pack(inWhatsApp)!!.name, "a pack in WhatsApp keeps its identity and name")
        assertEquals("Office [x]", lib.pack(mine)!!.name, "the user's own packs are theirs")
        assertEquals(40, lib.stickers(StickerFilter()).size, "no sticker is removed")
        assertTrue(lib.importedPackTidy().isEmpty)
    }

    @Test fun autoPackSplitsByKindAndSize() {
        val statics = (1..45).map { addStatic(it) }
        val anim = (lib.addSticker(TestWebp.animated(frames = 2), Origin.IMPORT) as AddResult.Added).id
        val packs = lib.autoPack(statics + anim + statics.first(), "WhatsApp Stickers", publisher = "Original Author")
        val infos = packs.map { lib.pack(it)!! }
        assertEquals(listOf(30, 15, 1), infos.map { it.count })
        assertEquals(StickerKind.ANIMATED, infos.last().kind)
        assertEquals("WhatsApp Stickers 2", infos[1].name)
        assertTrue(infos.all { it.publisher == "Original Author" })
    }

    @Test fun lookalikesAreKeptForReviewNotDropped() {
        // Review A5: the same picture with another caption hashes almost the same; it must not be silently rejected.
        val gradient = IntArray(72) { i -> val v = (i % 9) * 28; (0xff shl 24) or (v shl 16) or (v shl 8) or v }
        val hash = app.stickerdock.core.Dhash.of(gradient)
        val first = (lib.addSticker(TestWebp.vp8(salt = 1), Origin.CREATE, label = "Monday", dhash = hash) as AddResult.Added).id
        val second = lib.addSticker(TestWebp.vp8(salt = 2), Origin.CREATE, label = "Friday", dhash = hash xor 1L)
        assertIs<AddResult.Added>(second)
        // Byte-identical copies are still duplicates.
        assertEquals(AddResult.Duplicate(first), lib.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, dhash = hash))
        // The duplicate finder offers the lookalikes, and the user decides.
        val group = lib.findDuplicates().single()
        assertEquals(setOf(first, second.id), (listOf(group.keeper) + group.others).map { it.id }.toSet())
        // A lookalike of a vault sticker lands in the library instead of being hidden as a "duplicate".
        val vaulted = (lib.addSticker(TestWebp.vp8(salt = 5), Origin.IMPORT, vault = true, dhash = 77L) as AddResult.Added).id
        val visible = lib.addSticker(TestWebp.vp8(salt = 6), Origin.IMPORT, dhash = 77L)
        assertIs<AddResult.Added>(visible)
        assertTrue(lib.stickers(StickerFilter()).any { it.id == visible.id })
        assertTrue(lib.stickers(StickerFilter()).none { it.id == vaulted })
    }

    @Test fun animationsSharingAFirstFrameAreNotOfferedAsDuplicates() {
        val hash = 0x0f0f_0f0f_0f0f_0f0fL
        val a = (lib.addSticker(TestWebp.animated(frames = 3, frameMs = 100), Origin.IMPORT, dhash = hash) as AddResult.Added).id
        // Same first frame, different animation (frame count) → a different sticker.
        val b = (lib.addSticker(TestWebp.animated(frames = 6, frameMs = 100), Origin.IMPORT, dhash = hash) as AddResult.Added).id
        // Same first frame, same frames and timing, different bytes → kept, and offered as a near-duplicate.
        val c = (lib.addSticker(TestWebp.animated(frames = 3, frameMs = 100, extraBytes = 80), Origin.IMPORT, dhash = hash) as AddResult.Added).id
        val group = lib.findDuplicates().single()
        assertEquals(setOf(a, c), (listOf(group.keeper) + group.others).map { it.id }.toSet())
        assertTrue(b !in (listOf(group.keeper) + group.others).map { it.id })
    }

    @Test fun reimportingADeletedStickerDoesNotReviveItsPackPlaces() {
        // Review A6: a full pack must not grow past 30 (and drop out of WhatsApp) because a deleted sticker came back.
        val pack = lib.createPack("Full", StickerKind.STATIC)
        val ids = (1..30).map { addStatic(it) }
        lib.addToPack(pack, ids)
        lib.deleteStickers(listOf(ids[0]))
        lib.addToPack(pack, listOf(addStatic(31)))
        assertEquals(30, lib.pack(pack)!!.count)
        val again = lib.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT)
        assertEquals(AddResult.Added(ids[0], restored = true), again)
        assertEquals(30, lib.pack(pack)!!.count, "the restored sticker is back in the library, not in its old pack")
        assertFalse(lib.isInPack(pack, ids[0]))
        assertTrue(lib.stickers(StickerFilter(limit = 100)).any { it.id == ids[0] })
    }

    @Test fun deletedCoverIsReplacedAndNeverServed() {
        // Review A9.
        val pack = lib.createPack("Cover", StickerKind.STATIC)
        val ids = (1..4).map { addStatic(it) }
        lib.addToPack(pack, ids)
        lib.setTray(pack, ids[2])
        lib.deleteStickers(listOf(ids[2]))
        assertEquals(ids[0], lib.pack(pack)!!.trayStickerId)
        assertEquals(ids[0], lib.coverId(pack))
        lib.deleteStickers(listOf(ids[0], ids[1]))
        assertEquals(ids[3], lib.coverId(pack))
        lib.deleteStickers(listOf(ids[3]))
        assertNull(lib.coverId(pack))
    }

    @Test fun restoringABackupReusesPacksInsteadOfDuplicating() {
        // Review A10.
        val ids = (1..4).map { addStatic(it) }
        val first = lib.restorePack("gone-on-this-phone", "Office", StickerKind.STATIC, Rating.GENERAL, false, ids.take(3), ids[1])
        assertTrue(first.created)
        assertEquals(ids[1], lib.pack(first.packId)!!.trayStickerId, "the saved cover comes back")
        // Restoring the same backup again (other phone: different pack id) finds the pack by name and stickers.
        val again = lib.restorePack("another-id", "Office", StickerKind.STATIC, Rating.GENERAL, false, ids.take(3), null)
        assertEquals(Library.RestoredPack(first.packId, created = false), again)
        // Same phone: the pack id matches, and a sticker removed since comes back.
        lib.removeFromPack(first.packId, listOf(ids[0]))
        val samePhone = lib.restorePack(first.packId, "Renamed meanwhile", StickerKind.STATIC, Rating.GENERAL, false, ids.take(3), null)
        assertEquals(first.packId, samePhone.packId)
        assertFalse(samePhone.created)
        assertEquals(3, lib.pack(first.packId)!!.count)
        // Another selection under the same name is a different pack.
        assertTrue(lib.restorePack(null, "Office", StickerKind.STATIC, Rating.GENERAL, false, listOf(ids[3]), null).created)
        assertEquals(2, lib.packs().size)
    }

    @Test fun searchHonoursTheFavouritesFilter() {
        // Review A14.
        val fav = addStatic(1, label = "chai break"); val plain = addStatic(2, label = "chai time")
        lib.setFavorite(fav, true)
        assertEquals(setOf(fav, plain), lib.stickers(StickerFilter(query = "chai")).map { it.id }.toSet())
        assertEquals(listOf(fav), lib.stickers(StickerFilter(query = "chai", favoritesOnly = true)).map { it.id })
    }

    @Test fun followedPacksRememberOfferedStickersAndDeletedStayDeleted() {
        // Review A7: the bookkeeping DiscoverSaver.refreshFollowed relies on.
        val pack = lib.createPack("Followed", StickerKind.STATIC, origin = "DISCOVER", remoteId = "remote-pack", followUpdates = true)
        assertTrue(lib.remoteOffered(pack).isEmpty())
        lib.recordRemoteOffered(pack, listOf("r1", "r2"))
        lib.recordRemoteOffered(pack, listOf("r2", "r3"))
        assertEquals(setOf("r1", "r2", "r3"), lib.remoteOffered(pack))
        val id = (lib.addSticker(TestWebp.vp8(salt = 1), Origin.DISCOVER, originRef = "r1") as AddResult.Added).id
        lib.deleteStickers(listOf(id))
        assertEquals(AddResult.Rejected(Library.DELETED_BY_USER),
            lib.addSticker(TestWebp.vp8(salt = 1), Origin.DISCOVER, originRef = "r1", undelete = false))
        assertTrue(lib.stickers(StickerFilter()).isEmpty())
        lib.deletePack(pack)
        assertTrue(lib.remoteOffered(pack).isEmpty(), "offers go with their pack")
    }

    @Test fun importJournalLooksUpKeysAndResumesOpenSessions() {
        // Review A22/A31/A32.
        val session = lib.startOrResumeImport("dual:tree", "COMPANION")
        val id = addStatic(1)
        lib.recordImport(session, "doc-1", AddResult.Added(id), "Pack", 100)
        assertTrue(lib.isImported(session, "doc-1"))
        assertFalse(lib.isImported(session, "doc-2"))
        assertEquals(session, lib.startOrResumeImport("dual:tree", "COMPANION"), "an unfinished session resumes")
        lib.setImportState(session, "DONE")
        assertTrue(lib.startOrResumeImport("dual:tree", "COMPANION") != session, "a finished one doesn't")
        val sha = app.stickerdock.core.Sha256.hex(TestWebp.vp8(salt = 1))
        assertEquals(id, lib.liveStickerIdBySha(sha))
        lib.deleteStickers(listOf(id))
        assertNull(lib.liveStickerIdBySha(sha))
    }

    @Test fun importPackingMergesTinyOriginalPacks() {
        // 5 stickers from "Office Pain", then 7 singles from 7 different original packs (typical WhatsApp cache).
        val office = (1..5).map { addStatic(it) }
        val singles = (10..16).map { addStatic(it) }
        val groups = mapOf("Office Pain" to office) + singles.mapIndexed { i, id -> "Pack $i" to listOf(id) }
        val created = lib.packImported(groups, "From WhatsApp")
        val infos = created.map { lib.pack(it)!! }
        assertEquals(listOf("Office Pain", "From WhatsApp"), infos.map { it.name })
        assertEquals(listOf(5, 7), infos.map { it.count })
    }

    @Test fun searchMatchesLabelsTagsAndPackNames() {
        val pack = lib.createPack("Desi Mom Reactions", StickerKind.STATIC)
        val a = addStatic(1, label = "Beta khana kha lo")
        val b = addStatic(2)
        lib.updateMeta(b, "", "exam result tension", "")
        lib.addToPack(pack, listOf(a))
        assertEquals(listOf(a), lib.stickers(StickerFilter(query = "khana")).map { it.id })
        assertEquals(listOf(b), lib.stickers(StickerFilter(query = "result")).map { it.id })
        assertEquals(listOf(a), lib.stickers(StickerFilter(query = "desi mom")).map { it.id })
        assertTrue(lib.stickers(StickerFilter(query = "100%")).isEmpty())
    }

    @Test fun sortsByUseNameAndAge() {
        val a = addStatic(1, label = "zebra"); val b = addStatic(2, label = "Apple"); val c = addStatic(3, label = "")
        repeat(3) { lib.markUsed(b) }; lib.markUsed(c)
        fun order(sort: StickerSort) = lib.stickers(StickerFilter(sort = sort)).map { it.id }
        assertEquals(listOf(c, b, a), order(StickerSort.NEWEST))
        assertEquals(listOf(a, b, c), order(StickerSort.OLDEST))
        assertEquals(listOf(b, a, c), order(StickerSort.NAME), "A–Z ignores case; unnamed stickers last")
        assertEquals(b, order(StickerSort.USED).first())
    }

    @Test fun findsAndMergesNearDuplicatesWithUndo() {
        // Stickers imported before hashes existed: same picture saved three times, plus one different picture.
        val keep = addStatic(1, label = "Chai time"); val copy1 = addStatic(2); val copy2 = addStatic(3, label = "chai")
        val other = addStatic(4)
        lib.setHash(keep, 0b1011L); lib.setHash(copy1, 0b1111L); lib.setHash(copy2, 0b1010L); lib.setHash(other, -1L)
        lib.updateMeta(copy1, "", "morning tea", "☕")
        lib.setFavorite(copy2, true)
        repeat(2) { lib.markUsed(copy1) }
        val packA = lib.createPack("A", StickerKind.STATIC)
        lib.addToPack(packA, listOf(other, copy1, keep))       // copy1 and keep are both here
        val packB = lib.createPack("B", StickerKind.STATIC)
        val fillers = (10..12).map { addStatic(it) }
        lib.addToPack(packB, listOf(copy2) + fillers)          // copy2 is the cover of B

        val groups = lib.findDuplicates()
        assertEquals(1, groups.size)
        val group = groups.single()
        assertEquals(setOf(keep, copy1, copy2), (listOf(group.keeper) + group.others).map { it.id }.toSet())
        assertTrue(other !in group.others.map { it.id })

        // copy1 is the suggested keeper (most used); the user picks "keep" instead.
        assertEquals(copy1, group.keeper.id)
        val result = lib.mergeDuplicates(keep, listOf(copy1, copy2))
        assertEquals(setOf(copy1, copy2), result.removed.toSet())
        assertEquals(listOf(packB), result.addedTo, "keep was already in A; it takes copy2's place in B")
        assertEquals(listOf(fillers[0], fillers[1], fillers[2], keep).toSet(), lib.packStickers(packB).map { it.id }.toSet())
        assertEquals(keep, lib.packStickers(packB).first().id, "same position as the copy it replaced")
        assertEquals(keep, lib.pack(packB)!!.trayStickerId)
        assertEquals(listOf(packA), result.thinPacks, "A had other+copy1+keep; now 2 stickers")
        val merged = lib.sticker(keep)!!
        assertTrue(merged.favorite)
        assertEquals("Chai time", merged.label)
        assertTrue("morning" in merged.tags && "tea" in merged.tags)
        assertEquals("☕", merged.emojis)
        assertTrue(lib.findDuplicates().isEmpty())

        lib.undoMerge(result)
        assertEquals(setOf(copy2) + fillers, lib.packStickers(packB).map { it.id }.toSet())
        assertEquals(copy2, lib.pack(packB)!!.trayStickerId)
        assertEquals(3, lib.packStickers(packA).size)
        assertFalse(lib.sticker(keep)!!.favorite)
        assertEquals(1, lib.findDuplicates().size)
    }

    @Test fun duplicatesNeedSameRatingAndAnimationShape() {
        val g = addStatic(1); val adult = addStatic(2, rating = Rating.ADULT)
        lib.setHash(g, 7L); lib.setHash(adult, 7L)
        assertTrue(lib.findDuplicates().isEmpty(), "never merge a general sticker with an 18+ one")
        val a1 = (lib.addSticker(TestWebp.animated(frames = 3), Origin.IMPORT) as AddResult.Added).id
        val a2 = (lib.addSticker(TestWebp.animated(frames = 5), Origin.IMPORT) as AddResult.Added).id
        lib.setHash(a1, 9L); lib.setHash(a2, 9L)
        assertTrue(lib.findDuplicates().isEmpty(), "same first frame, different animation")
        assertTrue(lib.missingHashes().isEmpty())
    }

    @Test fun ratingFollowsStickersAndVaultMovesLeavePacks() {
        val a = addStatic(1); val b = addStatic(2); val c = addStatic(3)
        val pack = lib.createPack("Mixed", StickerKind.STATIC)
        lib.addToPack(pack, listOf(a, b, c))
        val before = lib.setRating(listOf(a), Rating.ADULT)
        assertEquals(Rating.ADULT, lib.pack(pack)!!.rating, "one 18+ sticker makes the pack 18+")
        assertEquals(mapOf(a to Rating.GENERAL), before)
        lib.restoreRatings(before)
        assertEquals(Rating.GENERAL, lib.pack(pack)!!.rating, "no 18+ sticker left")
        lib.setTray(pack, b)
        assertEquals(listOf("Mixed"), lib.packsLeftByVaultMove(listOf(b), true).map { it.name })
        val v0 = lib.pack(pack)!!.dataVersion
        assertEquals(setOf(pack), lib.setVault(listOf(b), true))
        assertEquals(listOf(a, c), lib.packStickers(pack).map { it.id })
        assertTrue(lib.pack(pack)!!.dataVersion > v0, "WhatsApp reloads the pack")
        assertEquals(a, lib.pack(pack)!!.trayStickerId, "cover moves to the first remaining sticker")
        assertTrue(lib.stickers(StickerFilter()).none { it.id == b })
        assertEquals(listOf(b), lib.stickers(StickerFilter(vault = true)).map { it.id })
        assertTrue(lib.setVault(listOf(b), true).isEmpty(), "already in the vault")
        assertTrue(lib.packsLeftByVaultMove(listOf(b), false).isEmpty())
    }

    @Test fun autoTagsMakeImportedStickersSearchableWithoutTouchingUserWords() {
        val imported = addStatic(1, label = "STK-20241027-WA0008")
        val named = addStatic(2)
        lib.updateMeta(named, "Mera naam", "office", "")
        assertEquals("Sticker", lib.sticker(imported)!!.title, "file names don't show as names")
        assertEquals(2, lib.autoTagQueue().size)
        lib.applyAutoTags(imported, "Kya baat hai\nboss", listOf("Smile"))
        lib.applyAutoTags(named, "Different words", emptyList())
        assertEquals("Kya baat hai boss", lib.sticker(imported)!!.title, "the caption shows while there is no name")
        assertEquals("STK-20241027-WA0008", lib.sticker(imported)!!.label, "the stored name itself is never rewritten")
        assertEquals("Mera naam", lib.sticker(named)!!.title, "the user's name wins over a caption")
        assertEquals("Different words", lib.sticker(named)!!.autoCaption)
        assertEquals("office", lib.sticker(named)!!.tags, "the user's tags stay")
        assertEquals(listOf(imported), lib.stickers(StickerFilter(query = "khush")).map { it.id })
        assertEquals(listOf(named), lib.stickers(StickerFilter(query = "different")).map { it.id })
        assertTrue(lib.autoTagQueue().isEmpty())
        assertEquals(Library.AutoTagProgress(2, 2), lib.autoTagProgress())
        assertEquals(listOf(imported), lib.stickers(StickerFilter(query = "kya baat")).map { it.id }, "captions are searchable")
    }

    @Test fun deletingPackKeepsStickersAndPurgeRemovesFiles() {
        val pack = lib.createPack("Temp", StickerKind.STATIC)
        val ids = (1..3).map { addStatic(it) }
        lib.addToPack(pack, ids)
        lib.deletePack(pack)
        assertEquals(3, lib.stickers(StickerFilter()).size)
        lib.deleteStickers(ids)
        assertEquals(3, lib.purgeDeleted(before = Long.MAX_VALUE))
        assertTrue(files.data.isEmpty())
        assertFalse(lib.isInPack(pack, ids[0]))
    }

    @Test fun savedPackRollsAtThirtyAndSeparatesLanes() {
        val ids = (1..31).map { addStatic(it) }
        val first = lib.savedPack(StickerKind.STATIC, Rating.GENERAL)
        assertEquals("Saved stickers", lib.pack(first)!!.name)
        lib.addToPack(first, ids)
        assertEquals(30, lib.pack(first)!!.count)
        val second = lib.savedPack(StickerKind.STATIC, Rating.GENERAL)
        assertTrue(second != first)
        assertEquals("Saved stickers 2", lib.pack(second)!!.name)
        lib.addToPack(second, listOf(ids[30]))
        assertEquals(second, lib.savedPack(StickerKind.STATIC, Rating.GENERAL), "reuse the volume with room left")
        val adult = lib.savedPack(StickerKind.STATIC, Rating.ADULT)
        assertEquals(Rating.ADULT, lib.pack(adult)!!.rating)
        assertTrue(adult != first && adult != second)
        val animated = lib.savedPack(StickerKind.ANIMATED, Rating.GENERAL)
        assertEquals(StickerKind.ANIMATED, lib.pack(animated)!!.kind)
    }

    @Test fun prepareTrayPadsThinPacksFromFavouritesThenRecents() {
        val fav = addStatic(1)
        val recent = addStatic(2)
        val mine = addStatic(3)
        lib.setFavorite(fav, true)
        lib.markUsed(recent)
        val pack = lib.createPack("Tray", StickerKind.STATIC)
        lib.addToPack(pack, listOf(mine))
        val prep = lib.prepareTray(pack)!!
        assertEquals(listOf(fav, recent), prep.padded, "favourites first, then recents")
        assertEquals(3, lib.pack(pack)!!.count)
        assertTrue(lib.pack(pack)!!.whatsAppReady)
        assertEquals(emptyList(), lib.prepareTray(pack)!!.padded, "ready packs are left alone")
    }

    @Test fun prepareTrayNeverPromotesGeneralOrMixesLanes() {
        val adult = addStatic(1, rating = Rating.ADULT)
        val vaulted = addStatic(2, vault = true)
        val animated = (lib.addSticker(TestWebp.animated(), Origin.IMPORT) as AddResult.Added).id
        val mine = addStatic(3)
        val pack = lib.createPack("Tray", StickerKind.STATIC)
        lib.addToPack(pack, listOf(mine))
        val prep = lib.prepareTray(pack)!!
        assertTrue(prep.padded.isEmpty(), "adult, vault and animated stickers are not eligible")
        assertEquals(1, lib.pack(pack)!!.count)
        assertEquals(Rating.GENERAL, lib.pack(pack)!!.rating)
        val adultPack = lib.createPack("Spicy", StickerKind.STATIC, Rating.ADULT)
        lib.addToPack(adultPack, listOf(adult))
        assertEquals(listOf(mine), lib.prepareTray(adultPack)!!.padded, "an 18+ pack may take general stickers")
        val vaultPack = lib.createPack("Private", StickerKind.STATIC, vault = true)
        lib.addToPack(vaultPack, listOf(vaulted))
        assertTrue(lib.prepareTray(vaultPack)!!.padded.isEmpty(), "vault packs only pad from the vault")
        assertNull(lib.prepareTray(lib.createPack("Empty", StickerKind.STATIC)))
        assertNull(lib.prepareTray("missing"))
        assertTrue(animated !in prep.padded)
    }

    @Test fun mergingPacksKeepsTheFirstPackAndEverySticker() {
        val ids = (1..6).map { addStatic(it) }
        val adult = addStatic(7, rating = Rating.ADULT)
        val office = lib.createPack("Office", StickerKind.STATIC)
        val friends = lib.createPack("Friends", StickerKind.STATIC)
        val spicy = lib.createPack("Spicy", StickerKind.STATIC, Rating.ADULT)
        lib.addToPack(office, ids.take(3))
        lib.addToPack(friends, listOf(ids[2], ids[3], ids[4]))     // ids[2] is in both
        lib.addToPack(spicy, listOf(ids[5], adult))
        lib.setFollowUpdates(office, true)
        assertNull(lib.mergeProblem(listOf(office, friends, spicy)))
        changed.clear()

        val result = lib.mergePacks(listOf(office, friends, spicy), "  Office   and friends ")!!

        assertEquals(Library.PackMerge(office, added = 4, removedPacks = 2), result)
        assertEquals(ids + adult, lib.packStickers(office).map { it.id }, "own stickers first, then each pack's, each once")
        val merged = lib.pack(office)!!
        assertEquals("Office and friends", merged.name)
        assertEquals(Rating.ADULT, merged.rating, "an 18+ sticker makes the merged pack 18+")
        assertFalse(merged.followUpdates)
        assertNull(lib.pack(friends))
        assertNull(lib.pack(spicy))
        assertEquals(7, lib.stickers(StickerFilter(includeAdult = true)).size, "no sticker is deleted")
        assertEquals(setOf(office, friends, spicy), changed.toSet())
    }

    @Test fun mergeRefusesMixedKindsAndPacksOverThirty() {
        val still = lib.createPack("Still", StickerKind.STATIC)
        val moving = lib.createPack("Moving", StickerKind.ANIMATED)
        assertEquals("Still and moving stickers can't share a pack", lib.mergeProblem(listOf(still, moving)))
        assertEquals("Pick two or more packs to merge", lib.mergeProblem(listOf(still)))
        assertEquals("Pick two or more packs to merge", lib.mergeProblem(listOf(still, still)))
        val vault = lib.createPack("Private", StickerKind.STATIC, vault = true)
        assertEquals("Vault packs only merge with other vault packs", lib.mergeProblem(listOf(still, vault)))

        val big = lib.createPack("Big", StickerKind.STATIC)
        val ids = (1..31).map { addStatic(it) }
        lib.addToPack(big, ids.take(30))
        lib.addToPack(still, listOf(ids[29], ids[30]))     // ids[29] is already in Big
        assertEquals("Together they hold 31 stickers, and a pack takes 30", lib.mergeProblem(listOf(big, still)))
        assertNull(lib.mergePacks(listOf(big, still), "Big"))
        assertEquals(30, lib.pack(big)!!.count)
        assertEquals(2, lib.pack(still)!!.count, "a refused merge changes nothing")
    }

    @Test fun deletingSeveralPacksKeepsTheirStickers() {
        val ids = (1..4).map { addStatic(it) }
        val a = lib.createPack("A", StickerKind.STATIC)
        val b = lib.createPack("B", StickerKind.STATIC)
        val keep = lib.createPack("Keep", StickerKind.STATIC)
        lib.addToPack(a, ids.take(2))
        lib.addToPack(b, ids.drop(2))
        lib.addToPack(keep, ids.take(1))
        changed.clear()
        lib.deletePacks(listOf(a, b))
        assertEquals(listOf(keep), lib.packs().map { it.id })
        assertEquals(4, lib.stickers(StickerFilter()).size)
        assertEquals(setOf(a, b), changed.toSet())
    }
}
