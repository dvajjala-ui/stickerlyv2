package app.stickerdock.discover

import app.stickerdock.core.AppLog
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.ReadySticker
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackNames
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A Telegram pack as the `telegram-pack` function lists it (backend/supabase/functions/telegram-pack). */
@Serializable
data class TelegramPack(val name: String, val title: String, val stickers: List<TelegramSticker> = emptyList())

@Serializable
data class TelegramSticker(val id: String, val kind: String = "", val emoji: String = "") {
    /** Null for a kind this version doesn't know. */
    val format: OutsideSticker? get() = when (kind) {
        "still" -> OutsideSticker.STILL
        "video" -> OutsideSticker.VIDEO
        "tgs" -> OutsideSticker.LOTTIE
        else -> null
    }
}

enum class TelegramProblem { NOT_SWITCHED_ON, NOT_FOUND, NOT_STICKERS, BUSY, NO_ANSWER }

class TelegramFailure(val problem: TelegramProblem) : Exception(problem.name)

@Serializable
private data class Refused(val error: String? = null)

private val answers = Json { ignoreUnknownKeys = true }

private suspend fun DiscoverClient.telegram(name: String, file: String? = null): HttpResponse {
    if (!configured) throw TelegramFailure(TelegramProblem.NOT_SWITCHED_ON)
    val response = try {
        client().get("$base/functions/v1/telegram-pack") {
            parameter("set", name)
            if (file != null) parameter("file", file)
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        AppLog.warn("telegram", "no answer", e)
        throw TelegramFailure(TelegramProblem.NO_ANSWER)
    }
    if (response.status.isSuccess()) return response
    val error = try {
        answers.decodeFromString<Refused>(response.bodyAsText()).error
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
    throw TelegramFailure(when (error) {
        "not_configured" -> TelegramProblem.NOT_SWITCHED_ON
        "not_found", "bad_request" -> TelegramProblem.NOT_FOUND
        "not_stickers" -> TelegramProblem.NOT_STICKERS
        "busy" -> TelegramProblem.BUSY
        // A 404 that isn't the function's own: the project doesn't have the function yet.
        else -> if (response.status.value == 404) TelegramProblem.NOT_SWITCHED_ON else TelegramProblem.NO_ANSWER
    })
}

suspend fun DiscoverClient.telegramPack(name: String): TelegramPack = try {
    answers.decodeFromString<TelegramPack>(telegram(name).bodyAsText())
} catch (e: IllegalArgumentException) {   // not the JSON it should be
    AppLog.warn("telegram", "unreadable list", e)
    throw TelegramFailure(TelegramProblem.NO_ANSWER)
}

/**
 * What came of an import. [missing] stickers did not download: the same link brings them later, into the same packs.
 * [unusable] ones can't become WhatsApp stickers on this phone.
 */
data class TelegramResult(val packIds: List<String>, val added: Int, val already: Int, val missing: Int, val unusable: Int)

/**
 * Brings a Telegram pack into the person's own library, the way packs from other sticker apps come in: they stay on
 * the phone, are rated like any import, and stickers already here are not copied twice.
 */
class TelegramImporter(
    private val library: Library,
    private val client: DiscoverClient,
    /** The formats this phone can turn into stickers, and the work itself; null when a file can't be used. */
    private val formats: Set<OutsideSticker>,
    private val ready: suspend (ByteArray, OutsideSticker) -> ReadySticker?,
) {
    /**
     * Everything is downloaded and made ready before anything is saved, so stopping halfway leaves nothing behind.
     * Throws [TelegramFailure] when nothing at all could be downloaded.
     */
    suspend fun import(pack: TelegramPack, progress: (done: Int, total: Int) -> Unit = { _, _ -> }): TelegramResult {
        val wanted = pack.stickers.filter { it.format in formats }
        var unusable = pack.stickers.size - wanted.size
        var missing = 0
        var problem: TelegramProblem? = null
        val here = mutableListOf<Pair<TelegramSticker, ReadySticker>>()
        progress(0, wanted.size)
        for ((round, group) in wanted.chunked(AT_ONCE).withIndex()) {
            val files = coroutineScope {
                group.map { s ->
                    async {
                        try {
                            client.telegram(pack.name, s.id).readRawBytes().takeIf { it.size <= DiscoverClient.MAX_DOWNLOAD_BYTES }
                                ?: throw TelegramFailure(TelegramProblem.NO_ANSWER)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            problem = (e as? TelegramFailure)?.problem ?: TelegramProblem.NO_ANSWER
                            null
                        }
                    }
                }.awaitAll()
            }
            // Nothing of a whole group arrived: the connection is gone or the hour is used up. The rest would only
            // wait, one time limit after another.
            if (files.all { it == null }) {
                missing += wanted.size - round * AT_ONCE
                break
            }
            // One at a time: a moving sticker takes a lot of memory while it is made.
            group.zip(files).forEachIndexed { i, (sticker, bytes) ->
                if (bytes == null) missing++
                else when (val made = prepare(bytes, sticker)) {
                    null -> unusable++
                    else -> here += sticker to made
                }
                progress(round * AT_ONCE + i + 1, wanted.size)
            }
        }
        if (missing > 0 && missing == wanted.size) throw TelegramFailure(problem ?: TelegramProblem.NO_ANSWER)
        return withContext(Dispatchers.Default) { save(pack, here, missing, unusable) }
    }

    private suspend fun prepare(bytes: ByteArray, sticker: TelegramSticker): ReadySticker? = try {
        ready(bytes, requireNotNull(sticker.format))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Throwable) {   // out of memory on one sticker must not take the others, or the app, with it
        AppLog.warn("telegram", "a ${sticker.kind} sticker couldn't be used", e)
        null
    }

    private fun save(pack: TelegramPack, here: List<Pair<TelegramSticker, ReadySticker>>, missing: Int, unusable: Int): TelegramResult {
        val title = PackNames.clean(pack.title).ifBlank { pack.name }
        var added = 0; var already = 0; var refused = 0
        val ids = here.mapNotNull { (sticker, made) ->
            when (val r = library.addSticker(made.bytes, Origin.IMPORT, originRef = title, emojis = sticker.emoji, dhash = made.dhash)) {
                is AddResult.Added -> { added++; r.id }
                is AddResult.Duplicate -> { already++; r.id }
                is AddResult.Rejected -> { refused++; null }
            }
        }
        // Telegram's names ignore upper and lower case, so one pack has one key however its link was typed.
        val packs = library.importWholePack("telegram/${pack.name.lowercase()}", title, "Telegram", ids)
        return TelegramResult(packs, added, already, missing, unusable + refused)
    }

    private companion object {
        /** Downloads side by side. */
        const val AT_ONCE = 4
    }
}
