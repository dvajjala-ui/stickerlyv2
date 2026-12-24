package app.stickerdock

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import app.stickerdock.core.DeepLink
import app.stickerdock.core.DeepLinks
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.TelegramLinks
import app.stickerdock.core.WebmInfo
import app.stickerdock.db.StickerDatabase
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.TelegramFailure
import app.stickerdock.discover.TelegramImporter
import app.stickerdock.discover.TelegramProblem
import app.stickerdock.discover.TelegramResult
import app.stickerdock.discover.telegramPack
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.ReadySticker
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerFiles
import app.stickerdock.library.StickerFilter
import app.stickerdock.ui.TelegramText
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.Properties
import kotlin.io.encoding.Base64
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TelegramLinksTest {
    @Test fun everyFormOfAPackLinkGivesItsName() {
        listOf("https://t.me/addstickers/Cats_1", "http://t.me/addstickers/Cats_1/", "t.me/addstickers/Cats_1?x=1", "HTTPS://T.ME/AddStickers/Cats_1",
            "https://telegram.me/addstickers/Cats_1", "https://www.telegram.me/addstickers/Cats_1#a",
            "tg://addstickers?set=Cats_1", "tg:addstickers?a=b&set=Cats_1").forEach { link ->
            assertEquals("Cats_1", TelegramLinks.parse(link), link)
            assertEquals(DeepLink.Telegram("Cats_1"), DeepLinks.fromSearch(" $link "), link)
        }
    }

    @Test fun otherLinksAreNotTelegramPacks() {
        listOf("https://t.me/Cats_1", "https://t.me/addemoji/Cats", "https://t.me/addstickers/", "https://not.t.me/addstickers/Cats",
            "https://evil.com/t.me/addstickers/Cats", "https://t.me.evil.com/addstickers/Cats", "xt.me/addstickers/Cats", "tg://resolve?domain=set",
            "https://t.me/addstickers/" + "a".repeat(65), "cats", "").forEach { assertNull(TelegramLinks.find(it), it) }
        assertNull(DeepLinks.fromSearch("cats t.me/addstickers/Cats"), "words with a link stay a search")
    }

    @Test fun aLinkInsideASharedMessageIsFound() {
        assertEquals("Cats", TelegramLinks.find("Look at these! (https://t.me/addstickers/Cats) so funny"))
        assertEquals("One", TelegramLinks.find("tg://addstickers?set=One\nhttps://t.me/addstickers/Two"))
    }
}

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

class TelegramImportTest {
    private class MemoryFiles : StickerFiles {
        val data = mutableMapOf<String, ByteArray>()
        override fun write(id: String, bytes: ByteArray) { data[id] = bytes }
        override fun read(id: String) = data[id]
        override fun delete(id: String) { data.remove(id) }
        override fun path(id: String) = "/mem/$id.webp"
    }

    private lateinit var lib: Library
    private val broken = mutableSetOf<String>()
    private val asked = java.util.concurrent.CopyOnWriteArrayList<String>()   // requests arrive on several threads
    private var gate: CompletableDeferred<Unit>? = null
    private var refusal: Pair<Int, String>? = null
    /** id to kind; the bytes of a sticker follow from its number. */
    private var pack = (1..3).map { "s$it" to "still" }

    @BeforeTest fun setUp() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY, Properties().apply { put("foreign_keys", "true") })
        StickerDatabase.Schema.create(driver)
        var clock = 1_000L; var seq = 0
        lib = Library(StickerDatabase(driver), MemoryFiles(), now = { clock++ }, newId = { "id-${++seq}" })
    }

    private fun number(id: String) = id.drop(1).toInt()
    private fun bytes(id: String) = if (pack.first { it.first == id }.second == "still") TestWebp.vp8(salt = number(id))
        else TestWebp.animated(frames = 2 + number(id))

    private val client = DiscoverClient.withHttp("https://feed.test", HttpClient(MockEngine { request ->
        assertEquals("/functions/v1/telegram-pack", request.url.encodedPath)
        assertEquals("Cats", request.url.parameters["set"])
        val file = request.url.parameters["file"]
        asked += file ?: "list"
        refusal?.let { (code, body) -> return@MockEngine respond(body, HttpStatusCode.fromValue(code)) }
        when {
            file == null -> respond(pack.joinToString(",", """{"name":"Cats","title":"Cats at work","stickers":[""", "]}") { (id, kind) ->
                """{"id":"$id","kind":"$kind","emoji":"😂","size":9}""" })
            file in broken -> throw IOException("connection lost")
            else -> { if (file == "s3") gate?.await(); respond(bytes(file)) }
        }
    }))

    private fun bringIn(formats: Set<OutsideSticker> = OutsideSticker.entries.toSet(),
                        ready: suspend (ByteArray, OutsideSticker) -> ReadySticker? = { b, _ -> ReadySticker(b, null) },
                        progress: (Int, Int) -> Unit = { _, _ -> }): TelegramResult = runBlocking {
        TelegramImporter(lib, client, formats, ready).import(client.telegramPack("Cats"), progress)
    }

    @Test fun aPackComesInAsAnyOtherImportAndNothingOfItIsPublic() {
        val steps = mutableListOf<Pair<Int, Int>>()
        val result = bringIn { done, total -> steps += done to total }
        assertEquals(TelegramResult(result.packIds, added = 3, already = 0, missing = 0, unusable = 0), result)
        assertEquals((0..3).map { it to 3 }, steps)
        val saved = lib.pack(result.packIds.single())!!
        assertEquals("Cats at work", saved.name)
        assertEquals("Telegram", saved.publisher)
        assertEquals(Rating.GENERAL, saved.rating)
        assertTrue(!saved.fromDiscover && !saved.followUpdates && !saved.onShelf)
        val stickers = lib.packStickers(saved.id)
        assertEquals(listOf(1, 2, 3).map { TestWebp.vp8(salt = it).size.toLong() }, stickers.map { it.bytes })
        assertTrue(stickers.all { it.emojis.isNotEmpty() })
        assertTrue(lib.discoverRefs().isEmpty())
    }

    @Test fun theSameLinkAgainCopiesNothing() {
        val first = bringIn()
        val again = bringIn()
        assertEquals(first.packIds, again.packIds)
        assertEquals(0 to 3, again.added to again.already)
        assertEquals(3, lib.stickers(StickerFilter()).size)
        assertEquals("You already have these 3 stickers.", TelegramText.result(again))
    }

    @Test fun moreThanThirtyAreSplitAndStillAndMovingStayApart() {
        pack = (1..65).map { "s$it" to "still" } + (66..70).map { "s$it" to "tgs" }
        val result = bringIn()
        val packs = result.packIds.map { lib.pack(it)!! }
        assertEquals(listOf("Cats at work" to 30, "Cats at work 2" to 30, "Cats at work 3" to 5, "Cats at work · Animated" to 5), packs.map { it.name to it.count })
        assertEquals(listOf(StickerKind.STATIC, StickerKind.ANIMATED), packs.map { it.kind }.distinct())
        assertTrue("They are in 4 packs" in TelegramText.result(result))
    }

    @Test fun whatDidNotDownloadIsCountedAndTheSameLinkBringsItIntoTheSamePacks() {
        pack = (1..40).map { "s$it" to "still" }
        broken += listOf("s2", "s39")
        val first = bringIn()
        assertEquals(38 to 2, first.added to first.missing)
        assertTrue("2 stickers didn't download. Open the link again to get them." in TelegramText.result(first))
        broken.clear()
        val second = bringIn()
        assertEquals(2 to 38, second.added to second.already)
        assertEquals(first.packIds, second.packIds)
        val members = second.packIds.flatMap { lib.packStickers(it) }.map { it.id }
        assertEquals(40, members.size)
        assertEquals(40, members.toSet().size, "no sticker is in two of the packs")
    }

    @Test fun aLostConnectionStopsAskingAndSaysHowManyAreMissing() {
        pack = (1..40).map { "s$it" to "still" }
        broken += (9..40).map { "s$it" }
        val result = bringIn()
        assertEquals(8 to 32, result.added to result.missing)
        assertEquals(1 + 12, asked.size, "after one whole group failed the rest is not tried")
    }

    @Test fun nothingDownloadedIsAFailureAndLeavesNothing() {
        broken += listOf("s1", "s2", "s3")
        assertEquals(TelegramProblem.NO_ANSWER, assertFailsWith<TelegramFailure> { bringIn() }.problem)
        assertTrue(lib.packs().isEmpty() && lib.stickers(StickerFilter()).isEmpty())
    }

    @Test fun stoppingHalfwayLeavesNothing() = runBlocking {
        pack = (1..8).map { "s$it" to "still" }
        gate = CompletableDeferred()
        val job = async { TelegramImporter(lib, client, OutsideSticker.entries.toSet()) { b, _ -> ReadySticker(b, null) }.import(client.telegramPack("Cats")) }
        while ("s4" !in asked) kotlinx.coroutines.delay(20)
        job.cancelAndJoin()
        assertTrue(lib.packs().isEmpty() && lib.stickers(StickerFilter()).isEmpty())
    }

    @Test fun formatsThisPhoneCannotUseAreCountedAndNotEvenDownloaded() {
        pack = listOf("s1" to "still", "s2" to "video", "s3" to "tgs", "s4" to "hologram")
        val result = bringIn(formats = setOf(OutsideSticker.STILL))
        assertEquals(1 to 3, result.added to result.unusable)
        assertEquals(listOf("list", "s1"), asked)
        assertTrue("3 stickers can't be brought over" in TelegramText.result(result))
    }

    @Test fun aStickerThatCannotBeMadeIsCountedAndTheRestComeIn() {
        val result = bringIn(ready = { b, _ -> when {
            b.contentEquals(bytes("s1")) -> null
            b.contentEquals(bytes("s2")) -> error("decoder")
            else -> ReadySticker(b, null)
        } })
        assertEquals(1 to 2, result.added to result.unusable)
    }

    @Test fun aPrivateVaultStickerStaysThere() {
        lib.addSticker(TestWebp.vp8(salt = 1), Origin.IMPORT, vault = true)
        val result = bringIn()
        assertEquals(2 to 1, result.added to result.already)
        assertEquals(2, lib.packStickers(result.packIds.single()).size)
    }

    @Test fun everyRefusalHasItsOwnPlainWords() = runBlocking {
        for ((answer, problem) in listOf(
            (503 to """{"error":"not_configured"}""") to TelegramProblem.NOT_SWITCHED_ON,
            // The function is not deployed yet: this 404 is the platform's.
            (404 to """{"code":"NOT_FOUND","message":"Requested function was not found"}""") to TelegramProblem.NOT_SWITCHED_ON,
            (404 to """{"error":"not_found"}""") to TelegramProblem.NOT_FOUND,
            (422 to """{"error":"not_stickers"}""") to TelegramProblem.NOT_STICKERS,
            (429 to """{"error":"busy"}""") to TelegramProblem.BUSY,
            (502 to "<html>") to TelegramProblem.NO_ANSWER,
            (200 to "<html>") to TelegramProblem.NO_ANSWER,
        )) {
            refusal = answer
            assertEquals(problem, assertFailsWith<TelegramFailure> { client.telegramPack("Cats") }.problem, "$answer")
        }
        assertEquals("Telegram import isn't switched on yet.", TelegramText.problem(TelegramProblem.NOT_SWITCHED_ON))
        assertEquals(TelegramProblem.NOT_SWITCHED_ON, assertFailsWith<TelegramFailure> { DiscoverClient.create("", "").telegramPack("Cats") }.problem)
    }
}
