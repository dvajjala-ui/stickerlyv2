package app.stickerdock.host

import app.stickerdock.core.StickerRules
import kotlinx.coroutines.flow.StateFlow

enum class TargetKind { WHATSAPP, BUSINESS, CLONE }

/** One WhatsApp installation the library can reach (per Android user/profile). */
data class WhatsAppTarget(
    val id: String,            // "<userId>:<package>"
    val label: String,
    val packageName: String,
    val userId: Int,
    val kind: TargetKind,
    /** True when StickerDock can hand a pack to this installation right now. */
    val ready: Boolean,
    /** Shown when not ready, e.g. the one-time Dual Messenger setup. */
    val setupHint: String? = null,
)

data class DualState(
    val cloneUserId: Int? = null,
    val companionInstalled: Boolean = false,
    val crossUserAccess: Boolean = false,
    val cloneWhatsApp: Boolean = false,
)

data class WhatsAppState(
    val targets: List<WhatsAppTarget> = emptyList(),
    /** packId -> target ids where WhatsApp reports the pack as added. */
    val added: Map<String, Set<String>> = emptyMap(),
    val keyboardEnabled: Boolean = false,
    val keyboardSelected: Boolean = false,
    /** This copy runs inside a clone/work profile and serves that profile's WhatsApp. */
    val companionMode: Boolean = false,
    val dual: DualState = DualState(),
    val loading: Boolean = false,
)

data class ImportProgress(
    val label: String,
    val scanned: Int,
    val added: Int,
    val duplicates: Int,
    val rejected: Int,
    val running: Boolean,
    val message: String? = null,
    /** Stopped part-way: [HostActions.resumeImport] continues it, [HostActions.finishImport] packs what arrived. */
    val paused: Boolean = false,
)

/** Simple persisted preferences (age gate, vault, view options). */
interface Prefs {
    fun getBoolean(key: String, default: Boolean = false): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

/** Platform services the shared UI calls; Android implements them in `AndroidHost`. */
sealed interface ReplyScreenshot {
    data class Lines(val values: List<String>) : ReplyScreenshot
    data object Unreadable : ReplyScreenshot
    data object ModelUnavailable : ReplyScreenshot
}

interface HostActions {
    val canReadReplyScreenshot: Boolean get() = false
    /** Returns null when the picker is cancelled. The image is never imported into the library. */
    suspend fun readReplyScreenshot(): ReplyScreenshot? = null
    val whatsApp: StateFlow<WhatsAppState>
    val importProgress: StateFlow<ImportProgress?>
    val prefs: Prefs
    val appVersion: String
    /** Installed application id (debug builds add a suffix). */
    val appId: String
    /**
     * How many packs WhatsApp's guidelines let this app offer at once (Android reads them from our provider),
     * or null where adding copies the pack into WhatsApp (iOS).
     */
    val shelfGuideline: Int? get() = StickerRules.SHELF_GUIDELINE

    fun refreshWhatsApp()
    fun addToWhatsApp(packId: String, targetId: String)
    /** Adds the pack to every ready WhatsApp that doesn't have it yet, one confirmation after another. */
    fun addToAllWhatsApps(packId: String)
    fun importPhoneFolder()
    fun importArchives()
    fun importImages()
    /** Opens the photo → sticker creator (background removal, outline, caption). */
    fun createFromPhoto()
    /** Opens the video/GIF → animated sticker creator. */
    fun createFromVideo()
    fun cancelImport()
    /** Continues a paused import where it stopped. */
    fun resumeImport() {}
    /** Ends a paused import without the rest of the folder; what arrived is packed. */
    fun finishImport() {}
    fun sharePack(packId: String)
    /** Sends sticker files to another app (Telegram, Instagram, a WhatsApp chat…) through the system share sheet. */
    fun shareStickers(stickerIds: List<String>) = showMessage("Sharing single stickers isn't available here yet")
    /** Send-first: shares one sticker's bytes (a fresh Discover download) with the sticker MIME, no pack needed. */
    fun shareStickerBytes(bytes: ByteArray) = showMessage("Sending isn't available here yet")
    fun exportBackup()
    /** Whether [exportBackupWithVault] exists here. */
    val canExportVault: Boolean get() = false
    /** A backup that also holds the private vault; only on the user's explicit choice, never by default. */
    fun exportBackupWithVault() = showMessage("Backing up the private vault isn't available here")
    fun openKeyboardSettings()
    fun pickKeyboard()
    fun openKeyboardTest()
    fun showMessage(text: String)
    fun diagnostics(): String
    /**
     * Gives stickers saved before perceptual hashing existed a hash (decoding needs platform codecs), so the
     * duplicate finder sees them. Blocking; call off the main thread. Returns how many were hashed.
     */
    fun backfillHashes(): Int = 0
    /** True where the phone can read words on stickers itself (Android: ML Kit, on device). */
    val canAutoTag: Boolean get() = false
    /** Starts or resumes that reading in the background. */
    fun startAutoTagging() {}
}
