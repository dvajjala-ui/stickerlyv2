package app.stickerdock.ios

import app.stickerdock.host.ReplyShare
import app.stickerdock.ios.reply.InboxFile
import app.stickerdock.ios.reply.ReplyInbox
import app.stickerdock.ios.text.AutoTagRunner
import app.stickerdock.ios.text.ReadLine
import app.stickerdock.ios.text.ReadText
import app.stickerdock.ios.text.StickerReading
import app.stickerdock.ios.text.TextReader
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ReplyAndTextTest {
    private val now = 10_000_000L

    @Test fun theNewestCompleteShareIsTaken() {
        val files = listOf(
            InboxFile("old.txt", now - 5_000, 20),
            InboxFile("new.img", now - 1_000, 500_000),
            InboxFile(".half.tmp", now, 10),
            InboxFile("other.bin", now, 10),
            InboxFile("empty.txt", now, 0),
            InboxFile("huge.img", now, ReplyInbox.MAX_IMAGE + 1),
        )
        assertEquals("new.img", ReplyInbox.newest(files, now)?.name)
        // Everything goes except the one still being written.
        assertEquals(files.map { it.name } - ".half.tmp", ReplyInbox.spent(files, now).map { it.name })
        assertTrue(ReplyInbox.spent(files, now + ReplyInbox.UNFINISHED_MS + 1).any { it.unfinished })
    }

    @Test fun aForgottenShareIsNotOpenedLater() {
        assertNull(ReplyInbox.newest(listOf(InboxFile("a.txt", now - ReplyInbox.FRESH_MS - 1, 20)), now))
        assertNull(ReplyInbox.newest(emptyList(), now))
    }

    @Test fun sharedTextIsTrimmedAndCapped() {
        assertEquals("kal milte hai?", ReplyInbox.textOf("  kal milte hai?\n")?.value)
        assertEquals(ReplyShare.MESSAGE_LIMIT, ReplyInbox.textOf("a".repeat(1_000))?.value?.length)
        assertNull(ReplyInbox.textOf(" \n "))
        assertEquals("https://t.me/addstickers/Cats_1", ReplyInbox.textOf("look ".repeat(100) + "t.me/addstickers/Cats_1")?.value)
        assertNull(ReplyInbox.textOf(null))
    }

    @Test fun onlyTheReplyLinkOpensTheReplyFinder() {
        assertTrue(AppUrls.isReply("stickerdock://reply"))
        assertTrue(AppUrls.isReply("StickerDock://reply/?x=1"))
        assertFalse(AppUrls.isReply("stickerdock://pack/reply"))
        assertFalse(AppUrls.isReply("https://reply"))
    }

    @Test fun aFolderBookmarkBelongsToOneImport() {
        val stored = "session-1 ${Base64.encode(byteArrayOf(1, 2, 3))}"
        assertContentEquals(byteArrayOf(1, 2, 3), FolderBookmark.parse(stored, "session-1"))
        assertNull(FolderBookmark.parse(stored, "session-2"))
        assertNull(FolderBookmark.parse(null, "session-1"))
        assertNull(FolderBookmark.parse("session-1", "session-1"))
    }

    @Test fun smallPrintAndGuessesAreNotTheCaption() {
        val latin = listOf(
            ReadLine("baat hai", top = 0.8, left = 0.1, height = 0.1),
            ReadLine("Kya", top = 0.6, left = 0.1, height = 0.1),
            ReadLine("@somebody", top = 0.95, left = 0.1, height = 0.02),
            ReadLine("xq", top = 0.2, left = 0.1, height = 0.1, confidence = 0.3),
        )
        val hindi = listOf(ReadLine("क्या", top = 0.6, left = 0.1, height = 0.1))
        assertEquals(StickerReading("Kya\nbaat hai", "Kya\nbaat hai\nक्या"), ReadText.sticker(listOf(latin, hindi)))
        assertEquals(StickerReading("", ""), ReadText.sticker(listOf(emptyList())))
    }

    @Test fun chatLinesReadTopToBottomFromTheBestPass() {
        val latin = listOf(ReadLine("10:42", 0.1, 0.0, 0.02), ReadLine("See you", 0.5, 0.0, 0.02), ReadLine("Hello", 0.2, 0.0, 0.02))
        assertEquals(listOf("Hello", "See you"), ReadText.chatLines(listOf(latin, emptyList())))
        val hindi = listOf(ReadLine("कल मिलते हैं", 0.5, 0.0, 0.02))
        assertEquals(listOf("कल मिलते हैं"), ReadText.chatLines(listOf(latin, hindi)))
        val long = (1..30).map { ReadLine("line number $it", it / 100.0, 0.0, 0.02) }
        assertEquals((21..30).map { "line number $it" }, ReadText.chatLines(listOf(long)))
        assertEquals(emptyList(), ReadText.chatLines(emptyList()))
    }

    @Test fun readingWordsStopsAndCarriesOn() = runTest {
        val (library, _) = newTestLibrary()
        repeat(5) { library.addTestSticker(TestWebp.vp8(salt = it)) }
        var budget = 2
        val runner = AutoTagRunner(library, read = { budget--; StickerReading("Good morning", "Good morning") },
            mayRun = { budget > 0 }, log = {}, pauseMs = 0)
        assertEquals(2, runner.run())
        assertEquals(3, library.autoTagProgress().remaining)
        budget = 100
        assertEquals(3, runner.run())
        assertEquals(0, library.autoTagProgress().remaining)
        assertEquals("Good morning", library.stickers(app.stickerdock.library.StickerFilter(query = "morning")).first().autoCaption)
    }

    @Test fun oneBadStickerDoesNotStallTheQueue() = runTest {
        val (library, _) = newTestLibrary()
        repeat(4) { library.addTestSticker(TestWebp.vp8(salt = it)) }
        var calls = 0
        val runner = AutoTagRunner(library, read = { if (calls++ == 1) throw TextReader.Failed("no") else StickerReading("", "") },
            mayRun = { true }, log = {}, pauseMs = 0)
        assertEquals(4, runner.run())
        assertEquals(0, library.autoTagProgress().remaining)
    }

    @Test fun whenReadingFailsEveryTimeNothingIsMarkedRead() = runTest {
        val (library, _) = newTestLibrary()
        repeat(6) { library.addTestSticker(TestWebp.vp8(salt = it)) }
        val runner = AutoTagRunner(library, read = { throw TextReader.Failed("not now") }, mayRun = { true }, log = {}, pauseMs = 0)
        assertEquals(0, runner.run())
        assertEquals(6, library.autoTagProgress().remaining)
    }
}
