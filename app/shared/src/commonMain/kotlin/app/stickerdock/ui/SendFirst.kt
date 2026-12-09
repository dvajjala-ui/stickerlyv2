package app.stickerdock.ui

import androidx.compose.material3.SnackbarHostState
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.UseKind
import app.stickerdock.library.AddResult
import app.stickerdock.library.StickerItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/**
 * Send-first glue (docs/flows/send-first-spec.md). Since 9 Dec 2026 a tap opens a sticker and a long press shares
 * it ([StickerGestures]); Send on the sticker's page does the same. ★ = Save, ⋯ = power actions.
 * The rules that matter (rolling Saved pack, tray auto-pad) live in [app.stickerdock.library.Library]
 * so they are JVM-tested; these helpers only wire them to the share sheet and the snackbars.
 */
object SendFirst {
    const val PADDED_NOTICE = "WhatsApp needs 3+ in a tray, so we added your recent ones."
    const val THIN_NOTICE = "Save a couple more stickers and we'll fill your tray for WhatsApp."
    private const val DOUBLE_TAP_MS = 600

    private var lastSend: TimeSource.Monotonic.ValueTimeMark? = null
    private var lastSentId: String? = null

    /**
     * Long press on a library or pack sticker, or Send on its sheet: straight to the share sheet with the sticker MIME.
     *
     * The use is not counted here. Opening the sheet is not sending: counted here, a share the user backed out of
     * still moved the sticker to the front of "On repeat" (phone check 8 Dec, defect 14). The host counts it
     * ([app.stickerdock.library.Library.markUsed]) once an app was actually picked in the sheet.
     */
    fun sendLocal(app: AppModel, id: String) {
        // A second press on the same sticker right after must not open the share sheet twice.
        if (id == lastSentId && lastSend?.let { it.elapsedNow().inWholeMilliseconds < DOUBLE_TAP_MS } == true) return
        val item = app.library.sticker(id) ?: return
        if (item.vault) return app.host.showMessage("Move this sticker out of the private vault before sending it.")
        lastSend = TimeSource.Monotonic.markNow()
        lastSentId = id
        app.host.shareStickers(listOf(id))
    }

    /** Long press on a Discover sticker, or Send on its page: download, then share. [busy] guards double presses while loading. */
    fun sendRemote(app: AppModel, sticker: RemoteSticker, scope: CoroutineScope, snackbar: SnackbarHostState, busy: (Boolean) -> Unit) {
        busy(true)
        scope.launch {
            val result = runCatching { app.discover.download(sticker.filePath) }
            busy(false)
            result.fold(
                {
                    app.host.shareStickerBytes(DiscoverSaver.repairAnimated(it))
                    scope.launch { app.discover.countUse(sticker.id, UseKind.SHARE) }   // Discover's rank, best effort
                },
                { scope.notify(snackbar, "Couldn't load the sticker. Check your connection and try again.") },
            )
        }
    }

    /** ★ on a Discover sticker: one tap into the rolling Saved pack, with Undo. */
    fun saveRemote(app: AppModel, sticker: RemoteSticker, scope: CoroutineScope, snackbar: SnackbarHostState) {
        scope.launch {
            val result = runCatching { app.saver.saveSticker(sticker) }
            if (result.getOrNull() is AddResult.Added) scope.launch { app.discover.countUse(sticker.id, UseKind.SAVE) }
            scope.notify(snackbar, result.fold({
                when (it) {
                    is AddResult.Rejected -> it.reason
                    is AddResult.Duplicate -> "Already in your library"
                    is AddResult.Added -> "Saved"
                }
            }, { "Couldn't save the sticker. Check your connection and try again." }), undo = (result.getOrNull() as? AddResult.Added)?.let { added ->
                { app.library.deleteStickers(listOf(added.id)) }
            })
        }
    }

    /** ⋯ "Add to WhatsApp tray": Saved pack + auto-pad + offer to every ready WhatsApp. */
    fun addToTray(app: AppModel, id: String, scope: CoroutineScope, snackbar: SnackbarHostState) {
        val item = app.library.sticker(id) ?: return
        if (item.vault) return app.host.showMessage("Move this sticker out of the private vault before adding it to WhatsApp.")
        val packId = app.library.savedPack(item.kind, item.rating, item.vault)
        app.library.addToPack(packId, listOf(id))
        offerTray(app, packId, scope, snackbar)
    }

    /** Same, for a Discover sticker: save it first, then offer the tray. */
    fun addRemoteToTray(app: AppModel, sticker: RemoteSticker, scope: CoroutineScope, snackbar: SnackbarHostState) {
        scope.launch {
            val result = runCatching { app.saver.saveSticker(sticker) }
            val id = (result.getOrNull() as? AddResult.Added)?.id ?: (result.getOrNull() as? AddResult.Duplicate)?.id
            if (id == null) {
                val why = (result.getOrNull() as? AddResult.Rejected)?.reason
                scope.notify(snackbar, if (why != null) "Couldn't save the sticker: $why"
                    else "Couldn't save the sticker. Check your connection and try again.")
                return@launch
            }
            scope.launch { app.discover.countUse(sticker.id, UseKind.WHATSAPP) }
            addToTray(app, id, scope, snackbar)
        }
    }

    private fun offerTray(app: AppModel, packId: String, scope: CoroutineScope, snackbar: SnackbarHostState) {
        val prep = app.library.prepareTray(packId)
        app.library.setShelf(packId, true)
        // Padding can run dry (a brand-new library): never hand WhatsApp a tray it will refuse.
        val ready = prep != null && app.library.pack(packId)?.whatsAppReady == true
        when {
            !ready -> scope.notify(snackbar, THIN_NOTICE)
            prep.padded.isNotEmpty() -> {
                scope.notify(snackbar, PADDED_NOTICE)
                app.host.addToAllWhatsApps(packId)
            }
            else -> app.host.addToAllWhatsApps(packId)
        }
    }

    /** ★ on a library sticker: favourite toggle (the library's save). */
    fun toggleFavorite(app: AppModel, item: StickerItem) = app.library.setFavorite(item.id, !item.favorite)
}
