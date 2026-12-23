package app.stickerdock.sync

import app.stickerdock.core.Rating
import app.stickerdock.core.Sha256
import app.stickerdock.core.StickerKind
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.discover.DiscoverSearch
import app.stickerdock.host.Prefs
import app.stickerdock.library.AddResult
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A sentence for the person that says what to do about it. */
class SyncFailure(message: String) : Exception(message)

/** What Settings shows. [code] is null on a phone that joined before the code was renewed or turned off elsewhere. */
data class SyncState(
    val on: Boolean = false,
    /** What runs now, in words; null when nothing does. */
    val busy: String? = null,
    val code: String? = null,
    val phones: Int = 1,
    /** When likes last went both ways (this phone's time). */
    val syncedAt: Long? = null,
    /** The person's own choice; off until they turn it on. */
    val backupOn: Boolean = false,
    val cloud: CloudState? = null,
    /** Sync ended without the person asking for it on this phone. */
    val notice: String? = null,
)

data class RestoreResult(val stickers: Int, val packs: Int, val missing: Int)

/**
 * Sync and cloud backup, on Android and iPhone. Everything is off, and no account exists, until [turnOn] or [join].
 * Make one per process: the refresh token works once, so two managers would sign each other out.
 */
class SyncManager internal constructor(
    private val library: Library,
    private val prefs: Prefs,
    private val client: SyncClient,
    private val discover: DiscoverClient,
) {
    private val gate = Mutex()
    private var session: SyncSession? = null
    private val _state = MutableStateFlow(SyncState(
        on = prefs.getBoolean(KEY_ON), code = prefs.getString(KEY_CODE),
        syncedAt = prefs.getString(KEY_SYNCED)?.toLongOrNull(), backupOn = prefs.getBoolean(KEY_BACKUP),
    ))
    val state: StateFlow<SyncState> = _state

    // ---------------- turning it on and off ----------------

    /** Makes the anonymous account and its code, then merges this phone's likes in. */
    suspend fun turnOn() = run("Turning on sync") {
        if (_state.value.on) return@run
        enter()
        authed { client.start(it) }
        newCode()
        begin()
    }

    /** This phone joins the phones that share [typed]. Both sides keep every like. */
    suspend fun join(typed: String) = run("Joining your other phone") {
        val code = SyncCode.clean(typed)
        if (!SyncCode.valid(code)) throw SyncFailure("A sync code has 25 letters and numbers. Check it on your other phone.")
        enter()
        var answer = authed { client.join(it, code) }
        if (answer == "already" && !_state.value.on) {
            // Left over from a turn-on that was cut off here: nothing is in that account yet.
            authed { client.leave(it) }
            answer = authed { client.join(it, code) }
        }
        when (answer) {
            "joined" -> Unit
            "wait" -> throw SyncFailure("Too many tries. Wait an hour, then enter the code again.")
            "full" -> throw SyncFailure("Ten phones already share this code. Turn sync off on one of them first.")
            "already" -> throw SyncFailure("This phone already syncs with other phones. Turn sync off here, then enter the code.")
            else -> throw SyncFailure("That code did not work. Check it on your other phone, in case it was renewed or turned off.")
        }
        saveCode(code, null)
        begin()
    }

    private suspend fun begin() {
        library.queueAllLikes()
        prefs.putBoolean(KEY_ON, true)
        _state.update { it.copy(on = true, notice = null) }
        exchange()
    }

    /** This phone stops. The account, with its likes and backups, goes when this was its last phone. */
    suspend fun turnOff() = run("Turning off sync") {
        val account = authed { client.state(it) }
        if (account.on) {
            if (account.phones <= 1) removeAllFiles()
            authed { client.leave(it) }
        }
        forget(null)
    }

    /** Deletes the likes and backups on the server, for every phone of the account. Nothing on the phones is touched. */
    suspend fun deleteSyncedData() = run("Deleting your synced data") {
        if (authed { client.state(it) }.on) {
            removeAllFiles()
            authed { client.deleteData(it) }
        }
        forget(null)
    }

    suspend fun renewCode() = run("Making a new code") { newCode() }

    suspend fun stopCode() = run("Turning off the code") {
        authed { client.stopCode(it) }
        saveCode(null, null)
    }

    private suspend fun newCode() {
        val made = authed { client.renewCode(it) }
        saveCode(made.code, made.codeMadeAt)
    }

    // ---------------- likes ----------------

    suspend fun syncNow() = run("Syncing likes") { exchange() }

    /** While the app is open: syncs at the start and a few seconds after likes change. Quiet when it cannot. */
    @OptIn(FlowPreview::class)
    suspend fun watch() {
        quietly()
        library.likeChangeCountFlow().distinctUntilChanged().debounce(4_000).collect { if (it > 0) quietly() }
    }

    private suspend fun quietly() {
        if (!_state.value.on) return
        try { syncNow() } catch (_: SyncFailure) { /* offline, or a limit: what is queued goes next time */ }
    }

    private suspend fun exchange() {
        val account = authed { client.state(it) }
        if (!account.on) return forget("Your synced data was deleted from another phone, so sync is off. The likes on this phone are still here.")
        checkCode(account)
        library.likesSent(LikeSync.unsendable(library.likeChanges()))
        var refused: SyncRefused? = null
        while (refused == null) {
            val batch = LikeSync.next(library.likeChanges()) ?: break
            try {
                authed { client.sendLikes(it, batch, library.nowMillis()) }
                library.likesSent(batch.changes)
            } catch (e: SyncRefused) {
                refused = e
            }
        }
        val (liked, unliked) = authed { client.likes(it, library.nowMillis()) }
        library.applyAccountLikes(liked, unliked)
        if (refused != null) throw refused
        val now = library.nowMillis()
        prefs.putString(KEY_SYNCED, now.toString())
        _state.update { it.copy(phones = account.phones, syncedAt = now) }
    }

    /** Stops showing a code that was renewed or turned off on another phone. */
    private fun checkCode(account: AccountState) {
        val code = prefs.getString(KEY_CODE) ?: return
        val known = prefs.getString(KEY_CODE_MADE)
        if (account.codeMadeAt == null || (known != null && known != account.codeMadeAt)) saveCode(null, null)
        else if (known == null) saveCode(code, account.codeMadeAt)   // just joined with it
    }

    // ---------------- cloud backup ----------------

    suspend fun setBackup(on: Boolean) {
        prefs.putBoolean(KEY_BACKUP, on)
        _state.update { it.copy(backupOn = on) }
        if (on) refreshCloud()
    }

    suspend fun refreshCloud() = run("Checking your backups") { readCloud() }

    private suspend fun readCloud(): CloudState {
        val cloud = authed { client.cloud(it) }
        _state.update { it.copy(cloud = cloud) }
        return cloud
    }

    /**
     * Uploads what the server lacks, then saves the backup. Cut off half-way, the next one carries on with the files
     * still missing. The plan is made again after the uploads, so a sticker moved to the vault meanwhile is not in it.
     */
    suspend fun backUp() = run("Backing up") {
        if (!_state.value.backupOn) throw SyncFailure("Turn on cloud backup first.")
        val cloud = readCloud()
        if (!cloud.enabled) throw SyncRefused("backup is off")
        val account = authed { client.state(it) }.account ?: throw SyncRefused("sync is off")
        val unreadable = mutableSetOf<String>()
        repeat(4) {
            val plan = CloudBackup.plan(library, unreadable)
            if (plan.manifest.stickers.isEmpty()) throw SyncFailure("There are no stickers to back up yet. Vault stickers are never included.")
            if (plan.bytes > cloud.limit) throw tooBig(plan.bytes, cloud.limit)
            val missing = if (plan.files.isEmpty()) emptySet() else authed { client.missingFiles(it, plan.files.keys.toList()) }
            if (missing.isEmpty()) {
                authed { client.saveBackup(it, plan.manifest, plan.files.keys) }
                tidyFiles()
                readCloud()
                return@run
            }
            var done = 0
            plan.files.filterKeys { it in missing }.entries.chunked(UPLOAD_BATCH).forEach { batch ->
                val bytes = batch.mapNotNull { (sha, id) -> outgoing(id, sha)?.let { sha to it } }.toMap()
                unreadable += batch.map { it.key }.filterNot { it in bytes }
                if (bytes.isNotEmpty()) authed { client.reserve(it, bytes.mapValues { file -> file.value.size }) }
                bytes.forEach { (sha, file) ->
                    if (outgoing(plan.files.getValue(sha), sha) != null) authed { client.upload(it, account, sha, file) }
                    done++
                    _state.update { it.copy(busy = "Backing up $done of ${missing.size} stickers") }
                }
            }
        }
        throw SyncFailure("Your stickers changed during the backup. Try again.")
    }

    /** The file of a sticker that may leave the phone right now; null once it is in the vault, deleted or unreadable. */
    private fun outgoing(id: String, sha256: String): ByteArray? {
        val sticker = library.sticker(id)?.takeIf { !it.vault && it.sha256 == sha256 } ?: return null
        return library.files.read(sticker.id)
    }

    /**
     * Brings back what a backup holds and this phone lacks. It only adds: nothing here is deleted or replaced, and a
     * restore that was cut off can simply be started again.
     */
    suspend fun restore(backupId: String): RestoreResult = run("Restoring") {
        val manifest = authed { client.loadBackup(it, backupId) } ?: throw SyncFailure("That backup is gone. Choose another one.")
        val account = authed { client.state(it) }.account ?: throw SyncRefused("sync is off")
        val ids = HashMap<String, String>()
        manifest.stickers.forEach { s -> library.liveStickerIdBySha(s.sha256)?.let { ids[s.sha256] = it } }
        val wanted = manifest.stickers.filter { it.sha256 !in ids }
        val published = DiscoverSearch(discover).let { search ->
            val refs = wanted.mapNotNull { it.discover }
            if (refs.isEmpty()) emptyMap() else search.likedStickers(refs, includeAdult = true).associateBy { it.id }
        }
        var added = 0
        var failedInARow = 0
        wanted.forEachIndexed { index, s ->
            _state.update { it.copy(busy = "Restoring ${index + 1} of ${wanted.size} stickers") }
            if (s.discover != null && s.discover !in published) return@forEachIndexed   // no longer on Discover
            val bytes = try {
                val remote = s.discover?.let(published::get)
                val file = if (remote != null) DiscoverSaver.repairAnimated(discover.download(remote.filePath))
                    else authed { client.download(it, account, s.sha256) }.takeIf { Sha256.hex(it) == s.sha256 }
                failedInARow = 0
                file
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (++failedInARow >= 5) throw SyncFailure("The connection dropped. What arrived is kept. Restore again to carry on.")
                null
            } ?: return@forEachIndexed
            val result = library.addSticker(bytes, if (s.discover != null) Origin.DISCOVER else Origin.RESTORE,
                originRef = s.discover ?: "Backup", label = s.label, tags = s.tags, emojis = s.emojis, rating = rating(s.adult))
            when (result) {
                is AddResult.Added -> {
                    ids[s.sha256] = result.id
                    added++
                    if (s.favorite) library.setFavorite(result.id, true)
                }
                is AddResult.Duplicate -> ids[s.sha256] = result.id
                is AddResult.Rejected -> Unit
            }
        }
        // Before the packs, so that putting one back on the WhatsApp shelf does not read as a send today.
        library.addPackHistory(CloudBackup.versions(manifest))
        var packs = 0
        manifest.packs.forEach { p ->
            val members = p.stickers.mapNotNull(ids::get)
            if (members.isEmpty()) return@forEach
            val restored = library.restorePack(p.id, p.name, if (p.animated) StickerKind.ANIMATED else StickerKind.STATIC,
                rating(p.adult), vault = false, stickerIds = members, trayId = p.cover?.let(ids::get))
            if (restored.created) {
                packs++
                if (p.shelf) library.setShelf(restored.packId, true)
            }
        }
        RestoreResult(added, packs, manifest.stickers.count { it.sha256 !in ids })
    }

    suspend fun deleteBackup(backupId: String) = run("Deleting the backup") {
        authed { client.deleteBackup(it, backupId) }
        tidyFiles()
        readCloud()
        Unit
    }

    /** Removes files no backup needs. Best effort: what stays is offered again after the next backup. */
    private suspend fun tidyFiles() {
        try {
            val spare = authed { client.spareFiles(it, all = false) }
            if (spare.isEmpty()) return
            authed { client.removeFiles(it, spare) }
            authed { client.forgetFiles(it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The backup itself is safe.
        }
    }

    private suspend fun removeAllFiles() {
        val paths = authed { client.spareFiles(it, all = true) }
        if (paths.isEmpty()) return
        authed { client.removeFiles(it, paths) }
        authed { client.forgetFiles(it) }
        if (authed { client.spareFiles(it, all = true) }.isNotEmpty()) {
            throw SyncFailure("Some backup files could not be deleted. Try again.")
        }
    }

    // ---------------- the anonymous sign-in ----------------

    /** Signs in: as before when this phone already has an account from an earlier try, else as a new anonymous one. */
    private suspend fun enter() {
        if (session != null) return
        val kept = prefs.getString(KEY_TOKEN)
        // Whatever happens to the page, a token that was used is replaced by the one that came back for it.
        withContext(NonCancellable) { keep(kept?.let { client.resume(it) } ?: client.signIn()) }
    }

    private suspend fun <T> authed(block: suspend (SyncSession) -> T): T {
        val current = session ?: refresh()
        return try {
            block(current)
        } catch (_: SyncExpired) {
            val fresh = refresh()
            try { block(fresh) } catch (_: SyncExpired) { throw SyncRefused("server trouble") }
        }
    }

    private suspend fun refresh(): SyncSession = withContext(NonCancellable) {
        val kept = prefs.getString(KEY_TOKEN)
        val fresh = kept?.let { client.resume(it) }
        if (fresh != null) return@withContext keep(fresh)
        // The server no longer knows this sign-in (a restored phone, or an answer that got lost). With the code the
        // phone can join its account again by itself; without it only another phone can let it back in.
        val code = prefs.getString(KEY_CODE)
        if (_state.value.on && code != null) {
            val again = keep(client.signIn())
            if (client.join(again, code) == "joined") return@withContext again
        }
        forget("This phone was signed out of sync. Turn it on again with the code from another phone. The likes on this phone are still here.")
        throw SyncFailure("This phone was signed out of sync. Turn it on again with the code from another phone.")
    }

    private fun keep(fresh: SyncSession): SyncSession {
        prefs.putString(KEY_TOKEN, fresh.refreshToken)
        session = fresh
        return fresh
    }

    private fun saveCode(code: String?, madeAt: String?) {
        prefs.putString(KEY_CODE, code)
        prefs.putString(KEY_CODE_MADE, madeAt)
        _state.update { it.copy(code = code) }
    }

    private fun forget(notice: String?) {
        session = null
        listOf(KEY_TOKEN, KEY_CODE, KEY_CODE_MADE, KEY_SYNCED).forEach { prefs.putString(it, null) }
        prefs.putBoolean(KEY_ON, false)
        prefs.putBoolean(KEY_BACKUP, false)
        library.clearLikeChanges()
        _state.update { SyncState(busy = it.busy, notice = notice) }
    }

    // ---------------- one thing at a time, and errors in words ----------------

    private suspend fun <T> run(label: String, block: suspend () -> T): T = gate.withLock {
        _state.update { it.copy(busy = label) }
        try {
            withContext(Dispatchers.Default) { block() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: SyncFailure) {
            throw failure
        } catch (refused: SyncRefused) {
            throw SyncFailure(words(refused.reason))
        } catch (_: Exception) {
            throw SyncFailure("Couldn't reach StickerDock's server. Check your connection and try again.")
        } finally {
            _state.update { it.copy(busy = null) }
        }
    }

    private fun tooBig(bytes: Long, limit: Long) = SyncFailure("Your own stickers take ${megabytes(bytes)} and a backup can hold " +
        "${megabytes(limit)}. Delete some, or save a backup file in Settings. Stickers from Discover don't count.")

    private fun words(reason: String): String = when (reason) {
        "too many accounts" -> "Too many phones on this network turned on sync. Try again in an hour."
        "accounts are off" -> "Sync is switched off for now. Try again later."
        "daily like limit" -> "You reached today's limit for syncing likes. The rest go tomorrow."
        "backup is off" -> "Cloud backup is switched off for now. Save a backup file in Settings instead."
        "backup quota" -> "This backup is over your ${_state.value.cloud?.let { megabytes(it.limit) } ?: "50 MB"} limit. " +
            "Delete an older backup, or save a backup file in Settings."
        "backup space full" -> "StickerDock's backup space is full for now. Save a backup file in Settings instead."
        "backup too soon" -> "You backed up less than a minute ago. Wait a moment, then try again."
        "missing files" -> "Some stickers did not arrive. Back up again to send the rest."
        "sync is off" -> "Sync is off for this phone. Turn it on again."
        "upload failed" -> "A sticker did not upload. Back up again to carry on."
        "delete failed" -> "The backup files could not be deleted. Try again."
        else -> "StickerDock's server had a problem. Try again later."
    }

    companion object {
        private const val UPLOAD_BATCH = 40
        private const val KEY_ON = "sync_on"
        private const val KEY_TOKEN = "sync_token"
        private const val KEY_CODE = "sync_code"
        private const val KEY_CODE_MADE = "sync_code_made_at"
        private const val KEY_SYNCED = "sync_last"
        private const val KEY_BACKUP = "cloud_backup"

        fun megabytes(bytes: Long): String = if (bytes < 1_000_000) "under 1 MB" else "${(bytes + 999_999) / 1_000_000} MB"

        private fun rating(adult: Boolean) = if (adult) Rating.ADULT else Rating.GENERAL

        /** Null when this build has no server to sync with. */
        fun create(url: String, apiKey: String, library: Library, prefs: Prefs): SyncManager? =
            SyncClient.create(url, apiKey)?.let { SyncManager(library, prefs, it, DiscoverClient.create(url, apiKey)) }
    }
}
