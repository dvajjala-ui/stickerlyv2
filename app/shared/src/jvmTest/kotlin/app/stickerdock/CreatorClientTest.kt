package app.stickerdock

import app.stickerdock.creator.CreatorClient
import app.stickerdock.creator.CreatorFailure
import app.stickerdock.creator.CreatorSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.encodedPath
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CreatorClientTest {
    private val sticker = TestWebp.vp8()
    private val reservationId = "6ce91015-c02a-4d14-868f-d1999cf60af8"
    private val responseHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    @Test fun completesOtpJoinAndPrivateUploadWithBearerAndImmutableObject() = runBlocking {
        val requests = mutableListOf<String>()
        val client = CreatorClient("https://example.test", "sb_publishable_test", HttpClient(MockEngine { request ->
            val path = request.url.encodedPath
            requests += path
            assertEquals("sb_publishable_test", request.headers["apikey"])
            assertEquals(if (path.startsWith("/auth/")) null else "Bearer creator-token", request.headers["Authorization"])
            val body = (request.body as OutgoingContent.ByteArrayContent).bytes()
            when (path) {
                "/auth/v1/otp" -> {
                    assertJson("""{"email":"creator@example.test","create_user":true}""", body)
                    respond("{}", headers = responseHeaders)
                }
                "/auth/v1/verify" -> {
                    assertJson("""{"email":"creator@example.test","token":"123456","type":"email"}""", body)
                    respond("""{"access_token":"creator-token","refresh_token":"discard-me"}""", headers = responseHeaders)
                }
                "/rest/v1/rpc/join_creators" -> {
                    assertJson("{}", body)
                    respond("\"maker_0123456789ab\"", headers = responseHeaders)
                }
                "/rest/v1/rpc/reserve_sticker" -> {
                    assertJson("""{"p_source_url":null,"p_ai_generated":true}""", body)
                    respond("\"$reservationId\"", headers = responseHeaders)
                }
                "/storage/v1/object/submissions/$reservationId.webp" -> {
                    assertEquals("false", request.headers["x-upsert"])
                    assertEquals("image/webp", request.body.contentType.toString())
                    assertContentEquals(sticker, body)
                    respond("""{"Key":"submissions/$reservationId.webp"}""", headers = responseHeaders)
                }
                else -> error("Unexpected path $path")
            }
        }))
        try {
            client.sendCode(" creator@example.test ")
            val session = client.verify("creator@example.test", "123456")
            assertEquals("maker_0123456789ab", client.join(session))
            val pending = client.reserve(session, sticker, "", aiGenerated = true)
            client.upload(session, pending)
            assertEquals(5, requests.size)
        } finally {
            client.close()
        }
    }

    @Test fun theSameCreatorContinuesAfterARestart() = runBlocking {
        var refreshes = 0
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/auth/v1/signup" -> respond("""{"access_token":"a1","refresh_token":"r1","user":{"id":"u1"}}""", headers = responseHeaders)
                "/auth/v1/token" -> {
                    assertEquals("refresh_token", request.url.parameters["grant_type"])
                    val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                    when (++refreshes) {
                        1 -> {
                            assertEquals("""{"refresh_token":"r1"}""", body)
                            respond("""{"access_token":"a2","refresh_token":"r2"}""", headers = responseHeaders)
                        }
                        2 -> respond("{}", HttpStatusCode.ServiceUnavailable, responseHeaders)
                        else -> respond("""{"error_code":"refresh_token_not_found"}""", HttpStatusCode.BadRequest, responseHeaders)
                    }
                }
                "/rest/v1/rpc/join_creators" -> {
                    assertEquals("Bearer a2", request.headers["Authorization"])
                    respond("\"maker_0123456789ab\"", headers = responseHeaders)
                }
                else -> error("Unexpected request")
            }
        }))
        try {
            val kept = assertNotNull(client.signInAnonymously().keepsake())
            val again = assertNotNull(client.resume(kept))
            assertEquals("maker_0123456789ab", client.join(again))
            assertTrue("r2" in assertNotNull(again.keepsake()), "the replaced token is the one to store")
            // A server problem must not look like a lost creator; an unknown token must.
            assertFailsWith<CreatorFailure> { client.resume(kept) }
            assertNull(client.resume(kept))
            assertNull(client.resume("not a keepsake"))
        } finally {
            client.close()
        }
    }

    @Test fun aCreatorReadsWhatBecameOfTheirUploads() = runBlocking {
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine { request ->
            assertEquals("/rest/v1/rpc/my_submissions", request.url.encodedPath)
            assertEquals("Bearer t", request.headers["Authorization"])
            respond("""[{"id":"1","submitted_at":"2026-12-23T04:40:00+00:00","state":"published","sticker_id":"9","caption":"Chai first"},
                {"id":"2","submitted_at":"2026-12-22T04:40:00+00:00","state":"something_new","sticker_id":null,"caption":null}]""",
                headers = responseHeaders)
        }))
        try {
            val (first, second) = client.submissions(CreatorSession("t", "anonymous:u"))
            assertEquals(listOf("Chai first", "2026-12-23", "Published"), listOf(first.caption, first.day, first.status))
            assertEquals("Being checked", second.status)
        } finally {
            client.close()
        }
    }

    @Test fun retryKeepsReservationAndToleratesAlreadyStoredObject() = runBlocking {
        var reserves = 0
        var uploads = 0
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/rest/v1/rpc/reserve_sticker" -> {
                    reserves++
                    respond("\"$reservationId\"", headers = responseHeaders)
                }
                "/storage/v1/object/submissions/$reservationId.webp" -> {
                    if (++uploads == 1) respond("{}", HttpStatusCode.ServiceUnavailable, responseHeaders)
                    else respond("""{"statusCode":"409","error":"Duplicate"}""", HttpStatusCode.BadRequest, responseHeaders)
                }
                else -> error("Unexpected request")
            }
        }))
        try {
            val session = CreatorSession("creator-token", "creator@example.test")
            val pending = client.reserve(session, sticker, "https://maker.example/art?id=42", aiGenerated = false)
            assertFailsWith<CreatorFailure> { client.upload(CreatorSession("other", "other@example.test"), pending) }
            assertFailsWith<CreatorFailure> { client.upload(session, pending) }
            client.upload(session, pending)
            assertEquals(1, reserves)
            assertEquals(2, uploads)
        } finally {
            client.close()
        }
    }

    @Test fun validatesArtworkAndCreditBeforeReservingAndRejectsUnsafeConfiguration() = runBlocking {
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine { error("No request expected") }))
        try {
            val session = CreatorSession("creator-token", "creator@example.test")
            assertNull(CreatorClient.stickerProblem(sticker))
            assertNotNull(CreatorClient.stickerProblem(sticker + byteArrayOf(0)))
            for (bytes in listOf(TestWebp.animated(), TestWebp.vp8(width = 511), TestWebp.vp8(extraBytes = 100_000))) {
                assertFailsWith<CreatorFailure> { client.reserve(session, bytes, "", aiGenerated = false) }
            }
            for (url in listOf("https://localhost/a", "http://public.example", "https://example.org@other.org", "https://example.org/path\\x")) {
                assertFailsWith<CreatorFailure> { client.reserve(session, sticker, url, aiGenerated = false) }
            }
            assertFailsWith<CreatorFailure> { client.sendCode("not-an-email") }
            assertFailsWith<CreatorFailure> { client.verify("creator@example.test", "123abc") }
            assertNull(CreatorClient.create("http://example.test", "sb_publishable_test"))
            assertNull(CreatorClient.create("https://example.test", "sb_secret_test"))
            assertNull(CreatorClient.create("https://example.test", "config.eyJyb2xlIjoic2VydmljZV9yb2xlIn0.fake"))
        } finally {
            client.close()
        }
    }

    /** TODO 16: an anonymous creator signs up with no email and uploads under its own account id. */
    @Test fun anonymousCreatorSignsUpJoinsAndUploadsWithoutEmail() = runBlocking {
        val paths = mutableListOf<String>()
        val client = CreatorClient("https://example.test", "sb_publishable_test", HttpClient(MockEngine { request ->
            paths += request.url.encodedPath
            when (request.url.encodedPath) {
                "/auth/v1/signup" -> {
                    assertEquals("{}", (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString())
                    respond("""{"access_token":"anon-token","user":{"id":"7d1c","is_anonymous":true}}""", headers = responseHeaders)
                }
                "/rest/v1/rpc/join_creators" -> {
                    assertEquals("Bearer anon-token", request.headers[HttpHeaders.Authorization])
                    respond("\"maker_0123456789ab\"", headers = responseHeaders)
                }
                "/rest/v1/rpc/reserve_sticker" -> respond("\"$reservationId\"", headers = responseHeaders)
                else -> respond("""{"Key":"submissions/$reservationId.webp"}""", headers = responseHeaders)
            }
        }))
        try {
            val session = client.signInAnonymously()
            assertEquals("maker_0123456789ab", client.join(session))
            client.upload(session, client.reserve(session, sticker, "", aiGenerated = false))
            assertEquals(listOf("/auth/v1/signup", "/rest/v1/rpc/join_creators", "/rest/v1/rpc/reserve_sticker",
                "/storage/v1/object/submissions/$reservationId.webp"), paths)
        } finally {
            client.close()
        }
    }

    @Test fun anonymousSignUpSwitchedOffOrThrottledSaysSo() = runBlocking {
        var status = HttpStatusCode.UnprocessableEntity
        var body = """{"code":422,"error_code":"anonymous_provider_disabled","msg":"Anonymous sign-ins are disabled"}"""
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine { respond(body, status, responseHeaders) }))
        try {
            assertEquals("Creator sign-up is switched off for now. Try again later.",
                assertFailsWith<CreatorFailure> { client.signInAnonymously() }.message)
            status = HttpStatusCode.TooManyRequests; body = """{"code":429,"error_code":"over_request_rate_limit"}"""
            assertEquals("Too many new creators from this network. Try again in an hour.",
                assertFailsWith<CreatorFailure> { client.signInAnonymously() }.message)
        } finally {
            client.close()
        }
    }

    /** Supabase's project-wide cap on sign-in emails also answers 429; "wait a minute" would mislead (23 Dec). */
    @Test fun emailCapSaysAnHourAndAQuickRepeatSaysAMinute() = runBlocking {
        var body = """{"code":429,"error_code":"over_email_send_rate_limit","msg":"email rate limit exceeded"}"""
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine {
            respond(body, HttpStatusCode.TooManyRequests, responseHeaders)
        }))
        try {
            val capped = assertFailsWith<CreatorFailure> { client.sendCode("creator@example.test") }
            assertTrue(capped.message!!.contains("Try again in an hour"))
            body = """{"code":429,"error_code":"over_request_rate_limit"}"""
            val quick = assertFailsWith<CreatorFailure> { client.sendCode("creator@example.test") }
            assertEquals("Wait a minute before requesting another code.", quick.message)
        } finally {
            client.close()
        }
    }

    @Test fun expiredSessionRequiresSignInWithoutEchoingServerBody() = runBlocking {
        val client = CreatorClient("https://example.test", "test", HttpClient(MockEngine {
            respond("sensitive body", HttpStatusCode.Unauthorized)
        }))
        try {
            val error = assertFailsWith<CreatorFailure> { client.join(CreatorSession("expired", "creator@example.test")) }
            assertTrue(error.signInRequired)
            assertEquals("Sign in again to continue.", error.message)
        } finally {
            client.close()
        }
    }

    private fun assertJson(expected: String, actual: ByteArray) {
        assertEquals(Json.parseToJsonElement(expected), Json.parseToJsonElement(actual.decodeToString()))
    }
}
