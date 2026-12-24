@file:OptIn(ExperimentalTestApi::class)

package app.stickerdock

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.stickerdock.creator.CreatorClient
import app.stickerdock.creator.CreatorMemory
import app.stickerdock.creator.CreatorPanel
import app.stickerdock.creator.CreatorPhone
import app.stickerdock.creator.CreatorSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** "Submit a sticker", the same on both phones: only the file picker and where the creator is kept differ. */
class CreatorPanelTest {
    private class Memory : CreatorMemory {
        override var keepsake: String? = null
        override var name: String? = null
        override fun save(session: CreatorSession, name: String?) { keepsake = session.keepsake(); this.name = name }
        override fun clear() { keepsake = null; name = null }
    }

    private class Phone(override val memory: Memory, override val hidesForPicker: Boolean) : CreatorPhone {
        var picked: ((suspend () -> ByteArray)?) -> Unit = {}
        var opened = 0
        @Composable override fun rememberPicker(picked: ((suspend () -> ByteArray)?) -> Unit): () -> Unit {
            this.picked = picked
            return { opened++ }
        }
    }

    private val asked = mutableListOf<String>()
    private fun client() = CreatorClient("https://example.test", "sb_publishable_test", HttpClient(MockEngine { request ->
        val path = request.url.encodedPath
        asked += path
        val answer = when (path) {
            "/auth/v1/signup" -> """{"access_token":"a1","refresh_token":"r1","user":{"id":"u1"}}"""
            "/auth/v1/token" -> """{"access_token":"a2","refresh_token":"r2"}"""
            "/rest/v1/rpc/join_creators" -> "\"maker_1\""
            "/rest/v1/rpc/reserve_sticker" -> "\"6ce91015-c02a-4d14-868f-d1999cf60af8\""
            else -> "{}"
        }
        respond(answer, headers = headersOf(HttpHeaders.ContentType, "application/json"))
    }))

    private fun ComposeUiTest.shows(text: String) = onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.see(text: String) = waitUntil("\"$text\" on screen", 20_000) { shows(text) }
    private fun ComposeUiTest.tap(text: String) {
        val button = hasText(text) and hasClickAction() and isEnabled()
        waitUntil("the button \"$text\"", 20_000) { onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(button).onLast().performClick()
    }

    private fun screen(phone: Phone, script: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(700, 1400, testTimeout = 3.minutes) {
        val client = client()
        setContent { MaterialTheme { CreatorPanel(client, phone) } }
        script()
    }

    @Test fun anAnonymousCreatorSendsInAStickerAndIsKnownAfterARestart() {
        val memory = Memory()
        val phone = Phone(memory, hidesForPicker = true)
        screen(phone) {
            tap("Submit a sticker")
            tap("Continue")
            see("Creator name: maker_1")
            assertEquals("maker_1", memory.name)

            tap("Choose WebP")
            waitForIdle()
            assertEquals(1, phone.opened)
            assertTrue(!shows("Creator name"), "the dialog makes room for the picker")
            phone.picked(null)                        // nothing chosen: back where it was
            see("Creator name: maker_1")
            tap("Choose WebP")
            waitForIdle()
            phone.picked { CreatorClient.checkedSticker(ByteArray(40)) { true } }
            see("Choose a static WebP sticker.")
            tap("Choose WebP")
            waitForIdle()
            phone.picked { CreatorClient.checkedSticker(TestWebp.vp8()) { true } }
            see("WebP selected")
            onAllNodes(isToggleable()).onLast().performScrollTo().performClick()   // "I may share this sticker"
            tap("Submit")
            see("Your sticker is in the private queue")
            assertTrue(asked.last().startsWith("/storage/v1/object/submissions/"))
        }
        screen(Phone(memory, hidesForPicker = false)) {
            tap("Submit a sticker")
            see("Continue as maker_1")
            tap("Continue")
            see("Creator name: maker_1")
            assertTrue("r2" in memory.keepsake!!, "the used token is replaced")
            tap("Choose WebP")
            waitForIdle()
            assertTrue(shows("Creator name"), "Android's picker opens in front by itself")
        }
        assertEquals(1, asked.count { it == "/auth/v1/signup" })
    }
}
