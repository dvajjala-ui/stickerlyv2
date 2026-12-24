package app.stickerdock.creator

import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.io.encoding.Base64

private val json = Json { ignoreUnknownKeys = true }
private val emailForm = Regex("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
private val codeForm = Regex("[0-9]{6,10}")
private val creditUrl = Regex("https://(?:[a-zA-Z0-9-]+\\.)+[a-zA-Z]{2,63}(?:[/?#][!-~]*)?")
private val reservationId = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

/**
 * The access token only lives in memory. Keep both tokens out of UI state snapshots, diagnostics and navigation
 * arguments. [keepsake] is what the app may store privately to continue as the same creator after a restart.
 */
class CreatorSession internal constructor(
    internal val accessToken: String,
    internal val email: String,
    private val refreshToken: String = "",
) {
    fun keepsake(): String? = if (refreshToken.isBlank()) null else json.encodeToString(Keepsake(refreshToken, email))
}
class CreatorUpload internal constructor(internal val id: String, internal val bytes: ByteArray, internal val email: String)
/** One of this creator's own uploads and what became of it. [caption] only once it is public. */
@Serializable
data class CreatorSubmission(
    val id: String,
    @SerialName("submitted_at") val submittedAt: String,
    val state: String,
    val caption: String? = null,
) {
    val day: String get() = submittedAt.take(10)

    /** Plain words; a state this version does not know reads as still being checked. */
    val status: String get() = when (state) {
        "published" -> "Published"
        "not_accepted" -> "Not accepted"
        "removed" -> "Removed"
        "waiting" -> "Waiting"
        else -> "Being checked"
    }
}

class CreatorFailure(message: String, val signInRequired: Boolean = false) : Exception(message)

@Serializable
private data class SendCode(val email: String, @SerialName("create_user") val createUser: Boolean)

@Serializable
private data class VerifyCode(val email: String, val token: String, val type: String)

@Serializable
private data class Token(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
)

@Serializable
private data class Keepsake(val token: String, val identity: String)

@Serializable
private data class Refresh(@SerialName("refresh_token") val refreshToken: String)

@Serializable
private data class AnonymousToken(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String = "",
    val user: AnonymousUser,
)

@Serializable
private data class AnonymousUser(val id: String)

@Serializable
private data class ReserveSticker(
    @SerialName("p_source_url") val sourceUrl: String?,
    @SerialName("p_ai_generated") val aiGenerated: Boolean,
)

/** Supabase's OTP, write-only private Storage, and the two creator RPCs. */
class CreatorClient internal constructor(private val base: String, private val apiKey: String, private val http: HttpClient) {
    suspend fun sendCode(email: String) {
        val response = post("/auth/v1/otp", json.encodeToString(SendCode(checkEmail(email), true)))
        if (!response.status.isSuccess()) {
            // Supabase answers 429 both for one address asking again too soon and for the project's hourly cap on
            // sign-in emails (over_email_send_rate_limit); the second does not clear in a minute.
            throw CreatorFailure(when {
                response.status.value != 429 -> "Could not send a sign-in code. Try again later."
                errorField(response, "error_code") == "over_email_send_rate_limit" ->
                    "Sign-in emails are paused for now because too many were sent this hour. Try again in an hour."
                else -> "Wait a minute before requesting another code."
            })
        }
    }

    suspend fun verify(email: String, code: String): CreatorSession {
        val token = code.trim()
        if (!codeForm.matches(token)) throw CreatorFailure("Enter the code from your email.")
        val address = checkEmail(email)
        val response = post("/auth/v1/verify", json.encodeToString(VerifyCode(address, token, "email")))
        if (!response.status.isSuccess()) throw CreatorFailure("Could not verify the code. Check it or request a new one.")
        val fresh = json.decodeFromString<Token>(response.bodyAsText())
        if (fresh.accessToken.isBlank()) throw CreatorFailure("Could not start a creator session.")
        return CreatorSession(fresh.accessToken, address, fresh.refreshToken)
    }

    /**
     * An anonymous creator account (owner, 9 Dec: "everyone will be anonymous"): no email, no code, nothing that
     * traces back to a person. Each call makes a new account, so a new creator is one tap away. Needs Supabase's
     * "Allow anonymous sign-ins"; while that is off Supabase refuses and this says so.
     */
    suspend fun signInAnonymously(): CreatorSession {
        val response = post("/auth/v1/signup", "{}")
        if (!response.status.isSuccess()) {
            throw CreatorFailure(when {
                response.status.value == 429 -> "Too many new creators from this network. Try again in an hour."
                errorField(response, "error_code") == "anonymous_provider_disabled" ->
                    "Creator sign-up is switched off for now. Try again later."
                else -> "Could not start a creator account. Try again later."
            })
        }
        val token = runCatching { json.decodeFromString<AnonymousToken>(response.bodyAsText()) }.getOrNull()
        if (token == null || token.accessToken.isBlank() || token.user.id.isBlank()) {
            throw CreatorFailure("Could not start a creator session.")
        }
        // Uploads are tied to the identity that reserved them; for an anonymous creator that is its account id.
        return CreatorSession(token.accessToken, "anonymous:${token.user.id}", token.refreshToken)
    }

    /**
     * Continues as the creator a [CreatorSession.keepsake] belongs to. Null when Supabase no longer knows it, so the
     * caller may forget it; a network or server problem throws instead, because the creator is still good. Each use
     * replaces the refresh token: store the new session's keepsake straight away.
     */
    suspend fun resume(keepsake: String): CreatorSession? {
        val kept = runCatching { json.decodeFromString<Keepsake>(keepsake) }.getOrNull() ?: return null
        val response = post("/auth/v1/token?grant_type=refresh_token", json.encodeToString(Refresh(kept.token)))
        if (response.status.value in listOf(400, 401, 403, 404)) return null
        if (!response.status.isSuccess()) throw CreatorFailure("Could not reach your creator account. Try again later.")
        val fresh = runCatching { json.decodeFromString<Token>(response.bodyAsText()) }.getOrNull()
        if (fresh == null || fresh.accessToken.isBlank() || fresh.refreshToken.isBlank()) {
            throw CreatorFailure("Could not reach your creator account. Try again later.")
        }
        return CreatorSession(fresh.accessToken, kept.identity, fresh.refreshToken)
    }

    suspend fun join(session: CreatorSession): String {
        val response = post("/rest/v1/rpc/join_creators", "{}", session)
        requireSuccess(response, "Could not set up a creator profile. Use a creator account.")
        return json.decodeFromString<String>(response.bodyAsText())
    }

    /** This creator's uploads, newest first (at most 50). */
    suspend fun submissions(session: CreatorSession): List<CreatorSubmission> {
        val response = post("/rest/v1/rpc/my_submissions", "{}", session)
        requireSuccess(response, "Could not load your stickers. Try again later.")
        return json.decodeFromString(response.bodyAsText())
    }

    suspend fun reserve(session: CreatorSession, bytes: ByteArray, sourceUrl: String, aiGenerated: Boolean): CreatorUpload {
        stickerProblem(bytes)?.let { throw CreatorFailure(it) }
        val credit = sourceUrl.trim().ifEmpty { null }
        if (credit != null && (credit.length > 2048 || '\\' in credit || !creditUrl.matches(credit))) {
            throw CreatorFailure("Enter an HTTPS source link with a public domain, or leave it blank for original work.")
        }
        val request = ReserveSticker(credit, aiGenerated)
        val response = post("/rest/v1/rpc/reserve_sticker", json.encodeToString(request), session)
        if (!response.status.isSuccess() && errorField(response, "message") == "daily submission limit") {
            throw CreatorFailure("You’ve reached the daily sticker submission limit. Try again tomorrow.")
        }
        requireSuccess(response, "Could not reserve a sticker submission. Try again later.")
        val returnedId = json.decodeFromString<String>(response.bodyAsText())
        if (!reservationId.matches(returnedId)) throw CreatorFailure("Could not reserve a sticker submission.")
        return CreatorUpload(returnedId, bytes.copyOf(), session.email)
    }

    suspend fun upload(session: CreatorSession, upload: CreatorUpload) {
        if (!session.email.equals(upload.email, ignoreCase = true)) {
            throw CreatorFailure("Use the email that originally reserved this upload.")
        }
        val response = http.post("$base/storage/v1/object/submissions/${upload.id}.webp") {
            header("apikey", apiKey)
            bearerAuth(session.accessToken)
            header("x-upsert", "false")
            contentType(ContentType.parse("image/webp"))
            setBody(upload.bytes)
        }
        // A dropped response can leave the immutable object stored. A retry uses the very same reservation.
        if (response.status.value == 409 || (response.status.value == 400 && errorField(response, "statusCode") == "409")) return
        requireSuccess(response, "Could not upload. Retry to use the same reservation.")
    }

    fun close() = http.close()

    private suspend fun post(path: String, body: String, session: CreatorSession? = null): HttpResponse = http.post("$base$path") {
        header("apikey", apiKey)
        if (session != null) bearerAuth(session.accessToken)
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private fun requireSuccess(response: HttpResponse, fallback: String) {
        if (response.status.value == 401) throw CreatorFailure("Sign in again to continue.", signInRequired = true)
        if (!response.status.isSuccess()) throw CreatorFailure(fallback)
    }

    private suspend fun errorField(response: HttpResponse, name: String): String? {
        val body = response.bodyAsText()
        return runCatching { (json.decodeFromString<JsonObject>(body)[name] as? JsonPrimitive)?.content }.getOrNull()
    }

    companion object {
        fun create(url: String, apiKey: String): CreatorClient? {
            val base = accountEndpoint(url, apiKey) ?: return null
            val http = HttpClient {
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 30_000; connectTimeoutMillis = 10_000 }
            }
            return CreatorClient(base, apiKey, http)
        }

        /** The project's address when accounts may be used with it: plain https, and a key that is public. Sync uses it too. */
        internal fun accountEndpoint(url: String, apiKey: String): String? {
            val base = url.trim().trimEnd('/')
            val endpoint = runCatching { Url(base) }.getOrNull() ?: return null
            if (endpoint.protocol != URLProtocol.HTTPS || endpoint.host.isBlank() ||
                !base.startsWith("https://") || base.removePrefix("https://").any { it in "/?#@\\" } ||
                !isPublicApiKey(apiKey)) return null
            return base
        }

        const val TOO_BIG = "Choose a WebP sticker of 100 KB or less."

        /** [bytes] when they may be sent in. [decodes]: whether the phone can really draw them, not only read their header. */
        fun checkedSticker(bytes: ByteArray, decodes: (ByteArray) -> Boolean): ByteArray {
            stickerProblem(bytes)?.let { throw CreatorFailure(it) }
            if (!decodes(bytes)) throw CreatorFailure("Could not decode this WebP sticker.")
            return bytes
        }

        fun stickerProblem(bytes: ByteArray): String? {
            if (bytes.size > StickerRules.STATIC_MAX_BYTES) return TOO_BIG
            if (!Webp.isWebp(bytes)) return "Choose a static WebP sticker."
            val riffSize = (0..3).sumOf { (bytes[4 + it].toLong() and 255) shl (8 * it) }
            if (riffSize + 8 != bytes.size.toLong()) return "This WebP file is damaged."
            return StickerRules.problem(StickerKind.STATIC, Webp.inspect(bytes), bytes.size)
        }

        private fun isPublicApiKey(key: String): Boolean {
            if (key.startsWith("sb_publishable_")) return true
            // Legacy projects use JWT-formatted anon API keys. Inspect the configuration only to avoid sending a
            // service-role key. This does not authenticate anyone; Supabase verifies every request server-side.
            val payload = key.split('.').takeIf { it.size == 3 }?.get(1) ?: return false
            return runCatching {
                val bytes = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).decode(payload)
                (json.decodeFromString<JsonObject>(bytes.decodeToString())["role"] as? JsonPrimitive)?.content == "anon"
            }.getOrDefault(false)
        }

        private fun checkEmail(email: String): String = email.trim().also {
            if (it.length > 254 || !emailForm.matches(it)) throw CreatorFailure("Enter a valid email address.")
        }
    }
}
