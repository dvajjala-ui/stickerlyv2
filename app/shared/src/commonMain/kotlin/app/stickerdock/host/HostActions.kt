package app.stickerdock.host

import app.stickerdock.core.StickerRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/** A stable "no avatar" flow so the default [HostActions.avatar] does not allocate a new one each read. */
private val NO_AVATAR = MutableStateFlow<String?>(null)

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

/**
 * Where the on-phone Dual Messenger setup is (TODO 14). StickerDock pairs with the phone's own Wireless debugging and
 * runs the one-time setup lines itself, so no computer is needed.
 */
enum class DualSetupStep {
    /** Not started. */
    IDLE,
    /** Listening for the "Pair device with pairing code" screen in Wireless debugging. */
    WAITING_FOR_CODE_SCREEN,
    /** That screen is open; the 6-digit code can be typed. */
    READY_FOR_CODE,
    PAIRING,
    CONNECTING,
    RUNNING,
    DONE,
    FAILED,
}

data class DualSetupState(
    val step: DualSetupStep = DualSetupStep.IDLE,
    /** Plain-language detail for the current step, or why it failed. */
    val message: String? = null,
) {
    val busy: Boolean get() = step == DualSetupStep.PAIRING || step == DualSetupStep.CONNECTING || step == DualSetupStep.RUNNING
}

private val NO_DUAL_SETUP = MutableStateFlow(DualSetupState())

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

/**
 * A pack another sticker app (Sticker.ly, a sticker maker…) offers to WhatsApp on this phone. [have] is how many of
 * its stickers are already in the library; [inLibrary] says a pack of ours was made from it before.
 */
data class OtherAppPack(
    val key: String,
    val appName: String,
    val name: String,
    val publisher: String,
    val count: Int,
    val animated: Boolean,
    val inLibrary: Boolean,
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
    /** False when stopping it can't be undone with [HostActions.resumeImport]: the button says Stop, not Pause. */
    val canPause: Boolean = true,
)

/** The formats a Telegram sticker comes in: a WebP picture, a short WebM video, or a Lottie drawing (`.tgs`). */
enum class OutsideSticker { STILL, VIDEO, LOTTIE }

/** A sticker that meets WhatsApp's rules, with the first frame's hash for the duplicate finder. */
class ReadySticker(val bytes: ByteArray, val dhash: Long?)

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

/** One incoming share, held in memory until the reply screen takes it. */
sealed interface ReplyShare {
    class Text(val value: String) : ReplyShare
    class Screenshot(val source: String) : ReplyShare

    companion object {
        const val MESSAGE_LIMIT = 280
    }
}

interface HostActions {
    val canReadReplyScreenshot: Boolean get() = false
    /** Returns null when the picker is cancelled. The image is never imported into the library. */
    suspend fun readReplyScreenshot(): ReplyScreenshot? = null
    val replyShares: Flow<ReplyShare> get() = emptyFlow()
    suspend fun readSharedReplyScreenshot(source: String): ReplyScreenshot = ReplyScreenshot.Unreadable
    val whatsApp: StateFlow<WhatsAppState>
    val importProgress: StateFlow<ImportProgress?>
    /** The Profile avatar: a local file path, or null for none. Set through [pickAvatar] (TODO 26). */
    val avatar: StateFlow<String?> get() = NO_AVATAR
    /** Opens the photo picker to choose a Profile avatar. The default host has no picker. */
    fun pickAvatar() = showMessage("Setting a photo isn't available here yet")
    /** Clears the Profile avatar back to the name's initial. The default host has none to clear. */
    fun removeAvatar() {}
    val prefs: Prefs
    val appVersion: String
    /** Installed application id (debug builds add a suffix). */
    val appId: String
    /**
     * How many packs WhatsApp's guidelines let this app offer at once (Android reads them from our provider),
     * or null where adding copies the pack into WhatsApp (iOS).
     */
    val shelfGuideline: Int? get() = StickerRules.SHELF_GUIDELINE

    /**
     * True where WhatsApp reads packs from the app (Android): edits arrive by themselves and [WhatsAppState.added] is
     * known. False where WhatsApp keeps its own copy (iPhone), so screens ask for another send and never say "added".
     */
    val whatsAppFollowsEdits: Boolean get() = true
    /**
     * True where the system says whether our keyboard is on, and it puts stickers straight into a chat (Android).
     * False on iPhone: [WhatsAppState.keyboardEnabled] means nothing there, and a tapped sticker is copied to paste.
     */
    val knowsKeyboardState: Boolean get() = true
    /** True where the person can pick WhatsApp's own sticker folder on this phone (Android, not iPhone). */
    val canOpenWhatsAppFolder: Boolean get() = true

    fun refreshWhatsApp()

    /** True where this phone has Wireless debugging (Android 11+) for the on-phone Dual Messenger setup. */
    val canSetUpDualOnPhone: Boolean get() = false
    val dualSetup: StateFlow<DualSetupState> get() = NO_DUAL_SETUP
    /** Starts listening for the pairing screen and opens Developer options at Wireless debugging. */
    fun startDualSetup() {}
    /** Pairs with the code from the pairing screen, then runs the setup lines. */
    fun submitDualPairingCode(code: String) {}
    fun cancelDualSetup() {}

    fun addToWhatsApp(packId: String, targetId: String)
    /** Adds the pack to every ready WhatsApp that doesn't have it yet, one confirmation after another. */
    fun addToAllWhatsApps(packId: String)
    fun importPhoneFolder()
    /** Packs that other sticker apps on this phone offer to WhatsApp; empty where that can't be read (iOS). */
    suspend fun otherAppPacks(): List<OtherAppPack> = emptyList()
    /** Brings in the chosen [OtherAppPack.key]s as packs with their own names, in the background. */
    fun importOtherAppPacks(keys: List<String>) {}
    fun importArchives()
    /** The formats [readySticker] can turn into stickers on this phone; others are not even downloaded. */
    val outsideStickers: Set<OutsideSticker> get() = setOf(OutsideSticker.STILL)
    /** Makes a WhatsApp-ready sticker from a file that came from elsewhere, or null when it can't be used. Off the main thread. */
    suspend fun readySticker(bytes: ByteArray, format: OutsideSticker): ReadySticker? = null
    fun importImages()
    /** Opens the photo → sticker creator (background removal, outline, caption). */
    fun createFromPhoto()
    /** Opens the video/GIF → animated sticker creator. */
    fun createFromVideo()
    /** Opens the creator with no photo: a line of text, in a look, as a sticker. */
    fun createTextSticker() = showMessage("Text stickers aren't available here yet")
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
    /** Saves a pack as a `.wastickers` file where the user chooses (Sticker Maker and StickerDock open it). */
    fun savePackFile(packId: String) = showMessage("Saving pack files isn't available here yet")
    /** Copies stickers into the phone's gallery. */
    fun saveStickersToPhone(stickerIds: List<String>) = showMessage("Saving to the gallery isn't available here yet")
    /** Shares stickers as plain images, so every app shows up (not only WhatsApp). */
    fun shareStickersAsImages(stickerIds: List<String>) = shareStickers(stickerIds)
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
    /**
     * What happened after an "Add to WhatsApp" round trip, for the UI to report with a Try again action. The leading
     * complaint about sticker apps is an add that fails silently or with WhatsApp's raw error text.
     */
    val addOutcomes: Flow<AddOutcome> get() = emptyFlow()
    /** Matches the status and navigation bar icons to the app's own light/dark choice. */
    fun applySystemBars(dark: Boolean) {}
}

/** The result of adding a pack to one WhatsApp. [message] is plain language; [retry] is offered when it failed. */
data class AddOutcome(val packId: String, val targetId: String, val added: Boolean, val message: String, val retry: Boolean)

/**
 * Turns WhatsApp's `validation_error` text (developer English, varies by version) into a sentence a user can act on.
 * Unknown errors get a general line; the raw text stays in the event log for support.
 */
object AddErrors {
    /** [keyboardSends] is [HostActions.knowsKeyboardState]: on iPhone the keyboard copies a sticker for the person to paste. */
    fun plain(error: String?, keyboardSends: Boolean = true): String {
        val e = error?.lowercase().orEmpty()
        return when {
            e.isBlank() -> "WhatsApp didn't add the pack. Try again."
            "already" in e -> "This pack is already in WhatsApp."
            "animated" in e -> "WhatsApp isn't taking animated packs right now. Try again in a little while."
            "tray" in e || "icon" in e -> "WhatsApp didn't accept this pack's cover. Pick another cover sticker and try again."
            "size" in e || "too large" in e || "large" in e || "kb" in e ->
                "One sticker is too big for WhatsApp. Remove it from the pack and try again."
            "at least" in e || "count" in e || "30" in e || ("3" in e && "sticker" in e) ->
                "WhatsApp needs 3 to 30 stickers in a pack."
            "permission" in e || "provider" in e || "authority" in e ->
                "WhatsApp couldn't open StickerDock's stickers. Open StickerDock once more, then try again."
            keyboardSends -> "WhatsApp didn't accept this pack. Try again, or send these stickers with the StickerDock keyboard."
            else -> "WhatsApp didn't accept this pack. Try again, or tap a sticker on the StickerDock keyboard to copy it, then paste it in the chat."
        }
    }
}
