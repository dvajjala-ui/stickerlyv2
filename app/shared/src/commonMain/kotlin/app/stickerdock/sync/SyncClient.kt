package app.stickerdock.sync

import app.stickerdock.core.Formats
import app.stickerdock.core.Rating
import app.stickerdock.creator.CreatorClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** A signed-in phone. Both tokens stay out of UI state, logs and navigation; the refresh token works once. */
class SyncSession internal constructor(internal val accessToken: String, internal val refreshToken: String)

/** The server's own word for why it refused ("backup quota"); [SyncManager] turns it into a sentence. */
internal class SyncRefused(val reason: String) : Exception(reason)

/** The access token ran out. */
internal class SyncExpired : Exception()

/** Where this phone's sync account stands; [on] is false once its data was deleted from another phone. */
@Serializable
internal data class AccountState(val on: Boolean, val account: String? = null, val phones: Int = 0,
                                 @SerialName("code_made_at") val codeMadeAt: String? = null)

@Serializable
internal data class NewCode(val code: String, @SerialName("code_made_at") val codeMadeAt: String)

/** One backup on the server. [mine]: made by this phone. */
@Serializable
data class CloudBackupInfo(
    val id: String,
    @SerialName("made_at") val madeAt: String,
    val mine: Boolean = false,
    val stickers: Int = 0,
    val packs: Int = 0,
) {
    val madeAtMillis: Long get() = Formats.epochMillis(madeAt) ?: 0L
}

/** Cloud backup for this account. [enabled] is StickerDock's own switch; restoring and deleting work without it. */
@Serializable
data class CloudState(val enabled: Boolean = false, val used: Long = 0, val limit: Long = 0, val backups: List<CloudBackupInfo> = emptyList())

@Serializable
private data class LikeRow(val id: String, val sha256: String, val rating: String = "general", val age: Long = 0)

@Serializable
private data class LikeLists(val liked: List<LikeRow> = emptyList(), val unliked: List<LikeRow> = emptyList())

@Serializable
private data class SyncTokens(@SerialName("access_token") val accessToken: String = "", @SerialName("refresh_token") val refreshToken: String = "")

/** Calls to the sync functions (migrations 20261224000001_likes.sql and 20261224000002_cloud_backup.sql). */
class SyncClient internal constructor(private val base: String, private val apiKey: String, private val http: HttpClient) {

    /** A new anonymous account: no email, no name, no device id. Only ever called after sync was turned on. */
    suspend fun signIn(): SyncSession {
        val response = call(HttpMethod.Post, "/auth/v1/signup") { json("{}") }
        if (!response.status.isSuccess()) throw SyncRefused(when {
            response.status.value == 429 -> "too many accounts"
            field(response, "error_code") == "anonymous_provider_disabled" -> "accounts are off"
            else -> "no account"
        })
        return session(response) ?: throw SyncRefused("no account")
    }

    /** Signs in again with the saved token. Null when the server no longer knows it. */
    suspend fun resume(refreshToken: String): SyncSession? {
        val response = call(HttpMethod.Post, "/auth/v1/token?grant_type=refresh_token") {
            json(buildJsonObject { put("refresh_token", refreshToken) }.toString())
        }
        if (response.status.value in listOf(400, 401, 403, 404)) return null
        if (!response.status.isSuccess()) throw SyncRefused("server trouble")
        return session(response) ?: throw SyncRefused("server trouble")
    }

    private suspend fun session(response: HttpResponse): SyncSession? {
        val tokens = runCatching { JSON.decodeFromString<SyncTokens>(response.bodyAsText()) }.getOrNull()
        return tokens?.takeIf { it.accessToken.isNotBlank() && it.refreshToken.isNotBlank() }?.let { SyncSession(it.accessToken, it.refreshToken) }
    }

    // ---------------- the account and its code ----------------

    suspend fun start(session: SyncSession) { rpc(session, "start_sync") }
    internal suspend fun state(session: SyncSession): AccountState = JSON.decodeFromJsonElement(rpc(session, "sync_state"))
    internal suspend fun renewCode(session: SyncSession): NewCode = JSON.decodeFromJsonElement(rpc(session, "renew_sync_code"))
    suspend fun stopCode(session: SyncSession) { rpc(session, "stop_sync_code") }

    /** "joined", or why not: "wrong", "wait", "full", "already". [code] is [SyncCode.clean]; it travels in the body. */
    suspend fun join(session: SyncSession, code: String): String =
        text(rpc(session, "join_sync", buildJsonObject { put("p_code", code) }))

    suspend fun leave(session: SyncSession) { rpc(session, "leave_sync") }
    suspend fun deleteData(session: SyncSession) { rpc(session, "delete_synced_data") }

    // ---------------- likes ----------------

    suspend fun sendLikes(session: SyncSession, batch: LikeBatch, now: Long) {
        rpc(session, "set_sticker_likes", buildJsonObject {
            putJsonArray("p_changes") {
                batch.changes.forEach { change ->
                    addJsonObject {
                        put("id", change.stickerId); put("liked", change.liked); put("age", LikeSync.ageMillis(change, now))
                    }
                }
            }
            put("p_first", batch.first)
        })
    }

    /** The account's likes and what it unliked. */
    suspend fun likes(session: SyncSession, now: Long): Pair<List<AccountLike>, List<AccountLike>> {
        val lists = JSON.decodeFromJsonElement<LikeLists>(rpc(session, "my_likes"))
        fun List<LikeRow>.read() = map {
            AccountLike(it.id, it.sha256, if (it.rating.equals("adult", ignoreCase = true)) Rating.ADULT else Rating.GENERAL, now - it.age)
        }
        return lists.liked.read() to lists.unliked.read()
    }

    // ---------------- backup ----------------

    suspend fun cloud(session: SyncSession): CloudState = JSON.decodeFromJsonElement(rpc(session, "backup_state"))

    /** Which of these file hashes are not on the server yet. */
    suspend fun missingFiles(session: SyncSession, hashes: List<String>): Set<String> =
        JSON.decodeFromJsonElement<List<String>>(rpc(session, "missing_backup_files", buildJsonObject {
            putJsonArray("p_hashes") { hashes.forEach { add(it) } }
        })).toSet()

    /** Asks for room for at most 50 files; they can be uploaded after this. Sizes by hash. */
    suspend fun reserve(session: SyncSession, sizes: Map<String, Int>) {
        rpc(session, "reserve_backup_files", buildJsonObject {
            putJsonArray("p_files") { sizes.forEach { (sha, bytes) -> addJsonObject { put("sha256", sha); put("bytes", bytes) } } }
        })
    }

    suspend fun upload(session: SyncSession, account: String, sha256: String, bytes: ByteArray) {
        val response = call(HttpMethod.Post, "/storage/v1/object/backups/$account/$sha256.webp", session) {
            header("x-upsert", "false")
            contentType(ContentType.parse("image/webp"))
            setBody(bytes)
        }
        // Already there: an earlier try got through and only its answer was lost.
        if (response.status.value == 409 || (response.status.value == 400 && field(response, "statusCode") == "409")) return
        check(response, "upload failed")
    }

    suspend fun download(session: SyncSession, account: String, sha256: String): ByteArray {
        val response = call(HttpMethod.Get, "/storage/v1/object/authenticated/backups/$account/$sha256.webp", session)
        check(response, "download failed")
        return response.readRawBytes()
    }

    internal suspend fun saveBackup(session: SyncSession, manifest: BackupManifest, files: Collection<String>) {
        rpc(session, "save_backup", buildJsonObject {
            put("p_manifest", JSON.encodeToJsonElement(manifest))
            putJsonArray("p_files") { files.forEach { add(it) } }
        })
    }

    /** Null when that backup is gone, or not this account's. */
    internal suspend fun loadBackup(session: SyncSession, id: String): BackupManifest? {
        val answer = rpc(session, "load_backup", buildJsonObject { put("p_id", id) })
        return if (answer is JsonNull) null else JSON.decodeFromJsonElement(answer)
    }

    suspend fun deleteBackup(session: SyncSession, id: String) { rpc(session, "delete_backup", buildJsonObject { put("p_id", id) }) }

    /** Paths of files no backup needs any more, or of [all] files of the account. */
    suspend fun spareFiles(session: SyncSession, all: Boolean): List<String> =
        JSON.decodeFromJsonElement(rpc(session, "spare_backup_files", buildJsonObject { put("p_all", all) }))

    suspend fun removeFiles(session: SyncSession, paths: List<String>) {
        paths.chunked(200).forEach { batch ->
            val response = call(HttpMethod.Delete, "/storage/v1/object/backups", session) {
                json(buildJsonObject { put("prefixes", buildJsonArray { batch.forEach { add(it) } }) }.toString())
            }
            check(response, "delete failed")
        }
    }

    suspend fun forgetFiles(session: SyncSession) { rpc(session, "forget_backup_files") }

    // ---------------- internals ----------------

    private suspend fun rpc(session: SyncSession, name: String, body: JsonObject = JsonObject(emptyMap())): JsonElement {
        val response = call(HttpMethod.Post, "/rest/v1/rpc/$name", session) { json(body.toString()) }
        check(response, null)
        val text = response.bodyAsText()
        return if (text.isBlank()) JsonNull else JSON.parseToJsonElement(text)   // a function without a result answers 204
    }

    /** [reason] null: the server's own message. */
    private suspend fun check(response: HttpResponse, reason: String?) {
        if (response.status.isSuccess()) return
        if (response.status.value == 401 || field(response, "message") == "jwt expired" || field(response, "error") == "Unauthorized") throw SyncExpired()
        throw SyncRefused(reason ?: field(response, "message") ?: "server trouble")
    }

    private suspend fun call(method: HttpMethod, path: String, session: SyncSession? = null,
                             more: HttpRequestBuilder.() -> Unit = {}): HttpResponse = http.request("$base$path") {
        this.method = method
        header("apikey", apiKey)
        if (session != null) bearerAuth(session.accessToken)
        more()
    }

    private fun HttpRequestBuilder.json(body: String) {
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private fun text(answer: JsonElement): String = (answer as? JsonPrimitive)?.content.orEmpty()

    private suspend fun field(response: HttpResponse, name: String): String? {
        val body = response.bodyAsText()
        return runCatching { (JSON.decodeFromString<JsonObject>(body)[name] as? JsonPrimitive)?.content }.getOrNull()
    }

    companion object {
        internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }

        /** Null when this build has no server, or its address or key cannot be used for accounts. */
        fun create(url: String, apiKey: String): SyncClient? {
            val base = CreatorClient.accountEndpoint(url, apiKey) ?: return null
            return SyncClient(base, apiKey, HttpClient {
                followRedirects = false
                install(HttpTimeout) { requestTimeoutMillis = 60_000; connectTimeoutMillis = 10_000 }
            })
        }
    }
}
