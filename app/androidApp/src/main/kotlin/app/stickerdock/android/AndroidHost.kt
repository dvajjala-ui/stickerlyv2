package app.stickerdock.android

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import app.stickerdock.android.dual.Dual
import app.stickerdock.android.dual.DualSetupRunner
import app.stickerdock.android.dual.DualSetupService
import app.stickerdock.android.export.Exporters
import app.stickerdock.android.imports.FolderImporter
import app.stickerdock.android.imports.ImportWorker
import app.stickerdock.android.keyboard.StickerMime
import app.stickerdock.android.share.ShareResults
import app.stickerdock.android.tags.ScreenshotText
import app.stickerdock.android.whatsapp.WhatsAppDirectory
import app.stickerdock.android.whatsapp.WhatsAppValidator
import app.stickerdock.core.StickerRules
import app.stickerdock.host.AddErrors
import app.stickerdock.host.AddOutcome
import app.stickerdock.host.DualSetupState
import app.stickerdock.host.DualSetupStep
import app.stickerdock.host.DualState
import app.stickerdock.host.HostActions
import app.stickerdock.host.ImportProgress
import app.stickerdock.host.Prefs
import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.host.ReplyShare
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.PackInfo
import app.stickerdock.ui.SendFirst
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class AndroidPrefs(context: Context) : Prefs {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    override fun getBoolean(key: String, default: Boolean) = sp.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) = sp.edit().putBoolean(key, value).apply()
    override fun getString(key: String): String? = sp.getString(key, null)
    override fun putString(key: String, value: String?) = sp.edit().putString(key, value).apply()
}

/** Lasting read grants taken per pick; see [AndroidHost.keepReadable]. */
private const val MAX_LASTING_GRANTS = 100
private const val GALLERY_OFF =
    "Storage is off for StickerDock. Allow it in Settings › Apps › StickerDock › Permissions, or use Share instead."

/** Android implementation of everything the shared UI asks the platform to do. */
class AndroidHost(private val activity: ComponentActivity, private val graph: AppGraph) : HostActions {
    private val directory = WhatsAppDirectory(activity)
    private val _whatsApp = MutableStateFlow(WhatsAppState(loading = true))
    private val _import = MutableStateFlow<ImportProgress?>(null)
    override val whatsApp: StateFlow<WhatsAppState> = _whatsApp
    override val importProgress: StateFlow<ImportProgress?> = _import
    override val prefs: Prefs = AndroidPrefs(activity)
    override val appVersion: String = BuildConfig.VERSION_NAME
    override val appId: String = activity.packageName

    private var pendingAdd: Pair<String, String>? = null
    private val _addOutcomes = MutableSharedFlow<AddOutcome>(extraBufferCapacity = 4)
    override val addOutcomes: Flow<AddOutcome> = _addOutcomes
    private val pendingReplyShares = Channel<ReplyShare>(Channel.CONFLATED)
    override val replyShares: Flow<ReplyShare> = pendingReplyShares.receiveAsFlow()

    internal fun openReply(input: ReplyShare) {
        pendingReplyShares.trySend(input)
    }

    override fun applySystemBars(dark: Boolean) {
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    private val enableLauncher = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val (packId, targetId) = pendingAdd ?: return@registerForActivityResult
        pendingAdd = null
        val error = result.data?.getStringExtra("validation_error")
        val ok = error == null && result.resultCode == Activity.RESULT_OK
        val label = _whatsApp.value.targets.firstOrNull { it.id == targetId }?.label ?: "WhatsApp"
        graph.events.record("whatsapp", "add $packId to $targetId → result=${result.resultCode} ${error ?: if (ok) "added" else "not added"}")
        // A plain back-out is the user's choice and gets no message; a WhatsApp refusal gets a plain sentence + retry.
        when {
            ok -> _addOutcomes.tryEmit(AddOutcome(packId, targetId, true, "Added to $label", retry = false))
            error != null -> _addOutcomes.tryEmit(AddOutcome(packId, targetId, false, AddErrors.plain(error), retry = true))
        }
        refreshWhatsApp()
        // "Add to all": continue with the next WhatsApp unless the user cancelled this one.
        val next = addQueue.removeFirstOrNull()
        if (next != null && result.resultCode == Activity.RESULT_OK) addToWhatsApp(packId, next) else addQueue.clear()
    }

    private val addQueue = ArrayDeque<String>()

    override fun addToAllWhatsApps(packId: String) {
        val state = _whatsApp.value
        // Main and Business first (their results chain the queue); the clone opens the companion, so it goes last.
        val missing = state.targets.filter { it.ready && it.id !in state.added[packId].orEmpty() }
            .sortedBy { it.kind.ordinal }.map { it.id }
        if (missing.isEmpty()) return showMessage("Already in every WhatsApp on this phone")
        addQueue.clear()
        addQueue.addAll(missing.drop(1))
        addToWhatsApp(packId, missing.first())
    }

    // Android 13+ hides the import progress notification until the user allows notifications (review nit).
    private val notificationLauncher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runCatching { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }

    private val folderLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { activity.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            ImportWorker.folder(activity, uri)
            askForNotifications()
            showMessage("Importing in the background. You can keep using the app.")
        }
    }

    /**
     * Keeps read access to picked files after this screen is gone, so the background import can finish. Android
     * keeps only so many lasting grants per app (128 before Android 11) and silently drops the oldest — which could
     * be the WhatsApp folder's — so at most 100 ([MAX_LASTING_GRANTS]) are taken per pick; files past that are read with
     * the ordinary grant, which holds while the app stays open. The import worker gives them all back when done.
     */
    private fun keepReadable(uris: List<Uri>) = uris.take(MAX_LASTING_GRANTS).forEach {
        runCatching { activity.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    private val archiveLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            keepReadable(uris)
            ImportWorker.archives(activity, uris)
            askForNotifications()
        }
    }

    // Pickers match what each flow does with the result (8 Dec check, defect 17): this one and the archive picker
    // are multi-select because every picked file is imported (no cut-off; see SharedImageImporter); the two
    // creators and the reply screenshot below take exactly one item, so they use the single-select photo picker.
    private val imageLauncher = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            keepReadable(uris)
            ImportWorker.shared(activity, uris)
            askForNotifications()
        }
    }

    private val photoLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) app.stickerdock.android.create.CreateStickerActivity.start(activity, uri)
    }

    override fun createFromPhoto() = launchPicker(photoLauncher, ActivityResultContracts.PickVisualMedia.ImageOnly)

    // Profile avatar (TODO 26): the chosen photo is copied into app storage under a fresh name each time, so the file
    // path changes and Coil reloads it. The path is remembered in prefs; a missing file falls back to no avatar.
    private val _avatar = MutableStateFlow(prefs.getString("profile_avatar_path")?.takeIf { File(it).exists() })
    override val avatar: StateFlow<String?> = _avatar
    private val avatarLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            val dest = File(activity.filesDir, "profile_avatar_${System.currentTimeMillis()}.png")
            activity.contentResolver.openInputStream(uri)!!.use { input -> dest.outputStream().use { input.copyTo(it) } }
            dest
        }.onSuccess { dest ->
            _avatar.value?.let { old -> runCatching { File(old).delete() } }
            prefs.putString("profile_avatar_path", dest.absolutePath)
            _avatar.value = dest.absolutePath
        }.onFailure { showMessage("Couldn't set that photo") }
    }

    override fun pickAvatar() {
        runCatching { avatarLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { showMessage("This phone has no app to choose a photo with") }
    }

    override fun removeAvatar() {
        _avatar.value?.let { old -> runCatching { File(old).delete() } }
        prefs.putString("profile_avatar_path", null)
        _avatar.value = null
    }

    /** One photo or one video for a creator; a phone with no picker at all gets a sentence, not a crash. */
    private fun launchPicker(launcher: androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest>,
                             type: ActivityResultContracts.PickVisualMedia.VisualMediaType) {
        runCatching { launcher.launch(PickVisualMediaRequest(type)) }
            .onFailure { showMessage("This phone has no app to choose a photo or video with") }
    }

    override val canReadReplyScreenshot: Boolean = true
    private var pendingScreenshot: CompletableDeferred<Uri?>? = null
    private val screenshotLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val selection = pendingScreenshot
        pendingScreenshot = null
        selection?.complete(uri)
    }

    override suspend fun readReplyScreenshot(): ReplyScreenshot? {
        if (pendingScreenshot != null) return null
        val selection = CompletableDeferred<Uri?>()
        pendingScreenshot = selection
        try {
            screenshotLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: IllegalStateException) {
            pendingScreenshot = null
            return ReplyScreenshot.Unreadable
        } catch (_: android.content.ActivityNotFoundException) {
            pendingScreenshot = null
            return ReplyScreenshot.Unreadable
        }
        val uri = try {
            selection.await()
        } finally {
            selection.cancel()
        } ?: return null
        return readReplyImage(uri)
    }

    override suspend fun readSharedReplyScreenshot(source: String): ReplyScreenshot = readReplyImage(Uri.parse(source))

    private suspend fun readReplyImage(uri: Uri): ReplyScreenshot =
        withContext(Dispatchers.IO) { ScreenshotText.read(activity.contentResolver, uri) }

    private val videoLauncher = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) app.stickerdock.android.create.CreateVideoStickerActivity.start(activity, uri)
    }

    override fun createFromVideo() = launchPicker(videoLauncher, ActivityResultContracts.PickVisualMedia.VideoOnly)

    override fun createTextSticker() = app.stickerdock.android.create.CreateStickerActivity.startText(activity)

    /** Set only by [exportBackupWithVault] for the next backup; lost (so the vault stays out) if the process dies. */
    private var backupWithVault = false

    private val backupLauncher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val includeVault = backupWithVault
        backupWithVault = false
        if (uri != null) activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Exporters.libraryBackup(activity, uri, includeVault) } }
            showMessage(result.fold({ "Backup saved ($it stickers${if (includeVault) ", private vault included" else ""})" },
                {
                    graph.events.record("backup", "failed: ${it.message}")
                    "Couldn't save the backup. Try again, or pick another folder."
                }))
        }
    }

    // Save a pack as a .wastickers file wherever the user picks (Downloads, Drive…) — Sticker Maker can open it, and
    // so can StickerDock on another phone.
    private var packToSave: String? = null
    private val packFileLauncher = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/x-wastickers")) { uri ->
        val packId = packToSave
        packToSave = null
        if (uri == null || packId == null) return@registerForActivityResult
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = Exporters.packArchive(activity, packId)
                    activity.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                }
            }
            showMessage(result.fold({ "Pack file saved" }, {
                graph.events.record("export", "pack file failed: ${it.message}")
                "Couldn't save the pack file. Try again, or pick another folder."
            }))
        }
    }

    override fun savePackFile(packId: String) {
        val pack = graph.library.pack(packId) ?: return
        if (pack.vault) return showMessage("Private vault packs stay on this phone")
        packToSave = packId
        val safe = pack.name.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "stickers" }.take(40)
        runCatching { packFileLauncher.launch("$safe.wastickers") }.onFailure { packToSave = null }
    }

    /** Copies stickers into Pictures/StickerDock so they show in the gallery (Android 10+ needs no permission). */
    /**
     * A sticker as an ordinary picture for apps outside WhatsApp: still stickers become PNG (Instagram Stories, Snapchat,
     * X and most galleries reject WebP), moving ones stay animated WebP so they keep moving.
     */
    private fun portableImage(id: String): Pair<File, String>? {
        val source = graph.files.file(id).takeIf { it.isFile } ?: return null
        val sticker = graph.library.sticker(id)
        if (sticker?.kind == app.stickerdock.core.StickerKind.ANIMATED) return source to "image/webp"
        val name = (sticker?.title?.replace(Regex("[^A-Za-z0-9 _-]"), "")?.trim()?.take(30)?.ifBlank { null } ?: "sticker") +
            "_${id.take(6)}.png"
        val out = File(File(activity.cacheDir, "shared").apply { mkdirs() }, name)
        val bitmap = android.graphics.BitmapFactory.decodeFile(source.path) ?: return source to "image/webp"
        return runCatching {
            out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            out to "image/png"
        }.getOrElse { source to "image/webp" }.also { bitmap.recycle() }
    }

    // Android 9 asks before an app may add to the gallery; what the person wanted to save waits for the answer.
    private var galleryQueue: List<String> = emptyList()
    private val galleryLauncher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val waiting = galleryQueue
        galleryQueue = emptyList()
        if (!allowed) showMessage(GALLERY_OFF) else if (waiting.isNotEmpty()) saveStickersToPhone(waiting)
    }

    /** Android 9: a plain file in Pictures/StickerDock, then the gallery is told about it. Never replaces a file. */
    @Suppress("DEPRECATION")
    private fun saveToOldGallery(file: File, mime: String): Boolean = runCatching {
        val pictures = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
        val folder = File(pictures, "StickerDock").apply { mkdirs() }
        val name = file.name.substringBeforeLast('.')
        val type = if (mime == "image/png") "png" else "webp"
        val out = generateSequence(0) { it + 1 }.map { File(folder, if (it == 0) "$name.$type" else "$name ($it).$type") }.first { !it.exists() }
        try {
            file.copyTo(out)
        } catch (failed: java.io.IOException) {
            out.delete()
            throw failed
        }
        android.media.MediaScannerConnection.scanFile(activity, arrayOf(out.path), arrayOf(mime), null)
    }.isSuccess

    override fun saveStickersToPhone(stickerIds: List<String>) {
        if (stickerIds.any { graph.library.sticker(it)?.vault == true }) return showMessage("Private vault stickers stay on this phone")
        if (Build.VERSION.SDK_INT < 29 &&
            activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            galleryQueue = stickerIds
            runCatching { galleryLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) }
                .onFailure { galleryQueue = emptyList(); showMessage(GALLERY_OFF) }
            return
        }
        activity.lifecycleScope.launch {
            val saved = withContext(Dispatchers.IO) {
                stickerIds.count { id ->
                    val (file, mime) = portableImage(id) ?: return@count false
                    if (Build.VERSION.SDK_INT < 29) return@count saveToOldGallery(file, mime)
                    val values = android.content.ContentValues().apply {
                        put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, file.name.substringBeforeLast('.') +
                            if (mime == "image/png") ".png" else ".webp")
                        put(android.provider.MediaStore.Images.Media.MIME_TYPE, mime)
                        put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/StickerDock")
                        put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                    }
                    val resolver = activity.contentResolver
                    val uri = resolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@count false
                    runCatching {
                        resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                        values.clear(); values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    }.onFailure { resolver.delete(uri, null, null) }.isSuccess
                }
            }
            graph.events.record("share", "saved $saved of ${stickerIds.size} sticker(s) to Pictures/StickerDock")
            showMessage(if (saved == 0) "Couldn't save to the gallery. Check your phone has free space and try again."
                else "Saved $saved to Pictures › StickerDock")
        }
    }

    /** Shares as plain images so every app (Telegram, Instagram, Signal…) appears, not only WhatsApp. */
    override fun shareStickersAsImages(stickerIds: List<String>) {
        if (stickerIds.any { graph.library.sticker(it)?.vault == true }) return showMessage("Private vault stickers stay on this phone")
        activity.lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { stickerIds.mapNotNull(::portableImage) }
            if (files.isEmpty()) return@launch showMessage("Nothing to share")
            val uris = files.map { FileProvider.getUriForFile(activity, "${activity.packageName}.files", it.first) }
            val mime = files.map { it.second }.distinct().singleOrNull() ?: "image/*"
            val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
                else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = android.content.ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
            graph.events.record("share", "share sheet opened for ${uris.size} sticker(s) as $mime")
            openChooser(send, "Share to…")
        }
    }

    init {
        activity.lifecycleScope.launch {
            // The import this screen saw running. Finished ones come in no order, so without it an older one's result shows.
            var watched: java.util.UUID? = null
            WorkManager.getInstance(activity).getWorkInfosForUniqueWorkFlow(ImportWorker.UNIQUE).collect { infos ->
                val info = infos.lastOrNull { !it.state.isFinished }?.also { watched = it.id }
                    ?: infos.firstOrNull { it.id == watched } ?: infos.lastOrNull()
                // "Stopped" from an earlier start of the app is old news; a folder import that waits is not.
                val old = info?.state == WorkInfo.State.CANCELLED && info.id != watched
                val paused = if (info == null || old) withContext(Dispatchers.IO) { pausedImport() } else null
                _import.value = paused ?: info?.let(::toProgress) ?: withContext(Dispatchers.IO) { pausedImport() }
            }
        }
    }

    /** A folder import that was paused (or cut short) and isn't running: its stickers wait to be packed (review A19). */
    private fun pausedImport(): ImportProgress? {
        val session = graph.library.activeImports().firstOrNull { it.mode == ImportWorker.MODE_FOLDER } ?: return null
        val totals = graph.library.importTotals(session.id)
        return ImportProgress("Import paused · ${totals.added} added so far", totals.scanned, totals.added, totals.duplicates,
            totals.rejected, running = false, paused = true)
    }

    override fun resumeImport() {
        val session = graph.library.activeImports().firstOrNull { it.mode == ImportWorker.MODE_FOLDER } ?: return
        ImportWorker.folder(activity, Uri.parse(session.source))
    }

    override fun finishImport() {
        activity.lifecycleScope.launch {
            val packs = withContext(Dispatchers.IO) {
                graph.library.activeImports().filter { it.mode == ImportWorker.MODE_FOLDER }.sumOf { session ->
                    FolderImporter(activity).finish(Uri.parse(session.source), session.id)
                }
            }
            _import.value = null
            showMessage(if (packs > 0) "Import finished · $packs pack(s) made" else "Import finished")
        }
    }

    private fun toProgress(info: WorkInfo): ImportProgress? {
        val running = !info.state.isFinished
        val data = if (running) info.progress else info.outputData
        val mode = info.tags.firstOrNull { it.startsWith(ImportWorker.MODE_TAG) }?.removePrefix(ImportWorker.MODE_TAG)
        if (info.state == WorkInfo.State.CANCELLED) return when (mode) {
            ImportWorker.MODE_ARCHIVES -> "Stopped. What came in is saved. Open the file again for the rest."
            ImportWorker.MODE_SHARED, ImportWorker.MODE_APPS -> "Stopped. What came in is saved."
            else -> null   // a folder import waits as paused
        }?.let { ImportProgress(it, 0, 0, 0, 0, running = false) }
        return ImportProgress(
            label = data.getString(ImportWorker.P_LABEL) ?: if (running) "Importing" else "Import finished",
            scanned = data.getInt(ImportWorker.P_SCANNED, 0),
            added = data.getInt(ImportWorker.P_ADDED, 0),
            duplicates = data.getInt(ImportWorker.P_DUP, 0),
            rejected = data.getInt(ImportWorker.P_REJECTED, 0),
            running = running,
            message = data.getString(ImportWorker.P_CURRENT),
            canPause = mode == ImportWorker.MODE_FOLDER,
        )
    }

    override fun refreshWhatsApp() {
        activity.lifecycleScope.launch {
            _whatsApp.value = withContext(Dispatchers.IO) { computeState() }
        }
    }

    // ---- On-phone Dual Messenger setup (TODO 14): see DualSetupRunner ----

    override val canSetUpDualOnPhone: Boolean get() = Build.VERSION.SDK_INT >= 30
    override val dualSetup: StateFlow<DualSetupState> = DualSetupRunner.state

    init {
        // Once the setup lines ran, the second WhatsApp turns ready without the person having to tap Refresh.
        activity.lifecycleScope.launch {
            DualSetupRunner.state.collect { if (it.step == DualSetupStep.DONE) refreshWhatsApp() }
        }
    }

    // The code is typed into a notification, so ask for notifications first and go on whatever the answer.
    private val setupNotificationLauncher =
        activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { beginDualSetup() }

    override fun startDualSetup() {
        val step = DualSetupRunner.state.value.step
        if (step == DualSetupStep.WAITING_FOR_CODE_SCREEN || step == DualSetupStep.READY_FOR_CODE) return openWirelessDebugging()
        if (_whatsApp.value.dual.cloneUserId == null) return showMessage("No second WhatsApp found on this phone")
        if (Build.VERSION.SDK_INT >= 33 &&
            activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runCatching { setupNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }.onFailure { beginDualSetup() }
        } else beginDualSetup()
    }

    private fun beginDualSetup() {
        val clone = _whatsApp.value.dual.cloneUserId ?: return
        runCatching { DualSetupService.start(activity, clone) }.onFailure {
            graph.events.record("dual-setup", "could not start: ${it.javaClass.simpleName}")
            return showMessage("Couldn't start the setup. Try again.")
        }
        if (!androidx.core.app.NotificationManagerCompat.from(activity).areNotificationsEnabled()) {
            showMessage("Notifications are off for StickerDock, so put Settings and StickerDock in split screen and type the code here.")
        }
        openWirelessDebugging()
    }

    /** Developer options, scrolled to Wireless debugging; About phone first when Developer options are still hidden. */
    private fun openWirelessDebugging() {
        val developerOptions = Settings.Global.getInt(activity.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val intent = if (developerOptions) {
            val key = "toggle_adb_wireless"
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                .putExtra(":settings:fragment_args_key", key)
                .putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", key) })
        } else Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)
        runCatching { activity.startActivity(intent) }.onFailure { runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } }
        if (!developerOptions) {
            showMessage("Turn on Developer options first: tap Build number 7 times (on Samsung it's under Software information).")
        }
    }

    override fun submitDualPairingCode(code: String) = DualSetupRunner.submit(activity, code)
    override fun cancelDualSetup() = DualSetupRunner.cancel()

    private fun computeState(): WhatsAppState {
        val targets = directory.targets()
        // Only offered packs (on the shelf, 3–30 stickers, never vault) can be in WhatsApp. Asking about every ready
        // pack cost a cross-app query per pack and WhatsApp on each resume (review A27).
        val added = graph.library.shelfPacks().associate { pack ->
            pack.id to targets.filter { it.ready && directory.isAdded(it, pack.id) == true }.map { it.id }.toSet()
        }
        val imm = activity.getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == activity.packageName }
        val selected = Settings.Secure.getString(activity.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(activity.packageName + "/") == true
        val cloneProfile = Dual.otherProfiles(activity).firstOrNull()
        val dual = DualState(
            cloneUserId = cloneProfile?.let(Dual::userId),
            companionInstalled = Dual.companionProfiles(activity).isNotEmpty(),
            crossUserAccess = Dual.crossUserGranted(activity),
            cloneWhatsApp = targets.any { it.kind == TargetKind.CLONE },
        )
        return WhatsAppState(targets, added, enabled, selected, Dual.isCompanion(activity), dual, loading = false)
    }

    override fun addToWhatsApp(packId: String, targetId: String) {
        val target = _whatsApp.value.targets.firstOrNull { it.id == targetId } ?: return showMessage("WhatsApp not found")
        activity.lifecycleScope.launch {
            // Tray top-up, shelf and the pre-flight (which reads every sticker file through our provider) run off the
            // main thread; on a slow phone they caused ANRs (review A26).
            val prep = withContext(Dispatchers.IO) { prepareAdd(packId) }
            if (prep.padded) showMessage(SendFirst.PADDED_NOTICE)
            prep.message?.let(::showMessage)
            val pack = prep.pack ?: return@launch
            launchAdd(pack, target)
        }
    }

    private class AddPrep(val pack: PackInfo?, val message: String? = null, val padded: Boolean = false)

    private fun prepareAdd(packId: String): AddPrep {
        var pack = graph.library.pack(packId) ?: return AddPrep(null)
        if (pack.vault) return AddPrep(null, "Private vault packs stay on this phone")
        var padded = false
        if (!pack.whatsAppReady) {
            // Send-first: the 3+ rule is handled invisibly — top the tray up from favourites/recents.
            val prep = graph.library.prepareTray(packId)
            pack = graph.library.pack(packId) ?: return AddPrep(null)
            if (!pack.whatsAppReady) return AddPrep(null,
                if (pack.count > StickerRules.MAX_PACK) "WhatsApp fits 30 stickers in a pack. Remove a few, or send them with the keyboard."
                else SendFirst.THIN_NOTICE)
            padded = prep != null && prep.padded.isNotEmpty()
        }
        graph.library.setShelf(packId, true)
        val offered = graph.library.shelfPacks().size
        if (offered > StickerRules.SHELF_GUIDELINE) graph.events.record("whatsapp", "offering $offered packs (guideline ${StickerRules.SHELF_GUIDELINE})")
        val report = WhatsAppValidator(activity).validate(packId)
        if (!report.ok) {
            graph.events.record("whatsapp", "pre-flight failed for $packId: ${report.problems.take(3)}")
            return AddPrep(null, "This pack needs a fix first: ${report.problems.first()}", padded)
        }
        return AddPrep(pack, padded = padded)
    }

    private suspend fun launchAdd(pack: PackInfo, target: WhatsAppTarget) {
        val packId = pack.id
        val targetId = target.id
        if (target.kind == TargetKind.CLONE) {
            val profile = withContext(Dispatchers.IO) { Dual.companionProfiles(activity).firstOrNull { Dual.userId(it) == target.userId } }
                ?: return showMessage(target.setupHint ?: "Set up Dual Messenger first")
            val pending = Dual.enqueue(activity, packId, pack.name, target.packageName)
            graph.events.record("dual", "queued $packId for user ${target.userId}; opening companion")
            runCatching { Dual.launchCompanion(activity, profile, pending.id) }
                .onFailure {
                    graph.events.record("dual", "companion launch failed: ${it.message}")
                    showMessage("Open StickerDock in Dual Messenger to finish adding “${pack.name}”")
                }
            return
        }
        pendingAdd = packId to targetId
        runCatching { enableLauncher.launch(directory.enableIntent(packId, pack.name, target.packageName)) }
            .onFailure {
                pendingAdd = null
                _addOutcomes.tryEmit(AddOutcome(packId, targetId, false,
                    "${target.label} couldn't open its add screen. Update WhatsApp and try again.", retry = true))
                graph.events.record("whatsapp", "launch failed: ${it.message}")
            }
    }

    override fun importPhoneFolder() {
        // Start the system picker inside WhatsApp's sticker folder when it exists.
        val initial = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
            "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers")
        runCatching { folderLauncher.launch(initial) }.onFailure { folderLauncher.launch(null) }
    }

    override suspend fun otherAppPacks(): List<app.stickerdock.host.OtherAppPack> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.stickerdock.android.imports.OtherApps.offered(activity, graph.library)
        }

    override fun importOtherAppPacks(keys: List<String>) {
        if (keys.isEmpty()) return
        ImportWorker.otherApps(activity, keys)
        showMessage(if (keys.size == 1) "Bringing in 1 pack…" else "Bringing in ${keys.size} packs…")
    }

    override val outsideStickers = app.stickerdock.host.OutsideSticker.entries.toSet()

    override suspend fun readySticker(bytes: ByteArray, format: app.stickerdock.host.OutsideSticker): app.stickerdock.host.ReadySticker? =
        withContext(Dispatchers.IO) { app.stickerdock.android.media.OutsideStickers.make(activity.applicationContext, bytes, format) }

    override fun importArchives() = archiveLauncher.launch(arrayOf("application/zip", "application/x-wastickers",
        "application/x-zip-compressed", "application/octet-stream"))

    override fun importImages() = imageLauncher.launch(arrayOf("image/*"))

    override fun cancelImport() { ImportWorker.cancel(activity) }

    override fun sharePack(packId: String) {
        if (graph.library.pack(packId)?.vault == true) return showMessage("Private vault packs stay on this phone")
        activity.lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { runCatching { Exporters.packArchive(activity, packId) } }.getOrElse {
                graph.events.record("export", "share pack failed: ${it.message}")
                return@launch showMessage("Couldn't prepare the pack. Try again.")
            }
            val uri: Uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND).setType("application/x-wastickers").putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            openChooser(send, "Share pack")
        }
    }

    override fun shareStickers(stickerIds: List<String>) {
        if (stickerIds.any { graph.library.sticker(it)?.vault == true }) return showMessage("Private vault stickers stay on this phone")
        val files = stickerIds.mapNotNull { id ->
            graph.files.file(id).takeIf { it.isFile }?.let { id to FileProvider.getUriForFile(activity, "${activity.packageName}.files", it) }
        }
        if (files.isEmpty()) return showMessage("Nothing to share")
        // The stickers count as used only once an app is picked in the sheet, not when the sheet opens (defect 14).
        shareUris(files.map { it.second }, usedIds = files.map { it.first })
    }

    override fun shareStickerBytes(bytes: ByteArray) {
        val file = File(File(activity.cacheDir, "shared").apply { mkdirs() }, "send.webp")
        runCatching { file.writeBytes(bytes) }.onFailure { return showMessage("Couldn't prepare the sticker. Try again.") }
        shareUris(listOf(FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)))
    }

    /**
     * Opens the share sheet through [ShareResults], which hears whether an app was picked; [usedIds] are the library
     * stickers to mark as used when one was. The app itself never opens a chat or sends anything.
     */
    private fun openChooser(send: Intent, title: String, usedIds: List<String> = emptyList()) {
        runCatching { activity.startActivity(ShareResults.chooser(activity, send, title, usedIds)) }
            .onFailure { showMessage("Couldn't open the share sheet. Try again.") }
    }

    /** One sticker goes out with the sticker MIME so WhatsApp receives it as a sticker, not a photo. */
    private fun shareUris(uris: List<Uri>, usedIds: List<String> = emptyList()) {
        val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        send.setType(if (uris.size == 1) StickerMime.WHATSAPP_STICKER else "image/webp").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // ClipData carries the read grant for every file through the chooser.
        send.clipData = android.content.ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        graph.events.record("share", "share sheet opened for ${uris.size} sticker(s)")
        openChooser(send, if (uris.size == 1) "Send sticker" else "Share ${uris.size} stickers", usedIds)
    }

    override fun exportBackup() = backupLauncher.launch("StickerDock-backup.zip")

    override val canExportVault: Boolean = true

    override fun exportBackupWithVault() {
        backupWithVault = true
        runCatching { backupLauncher.launch("StickerDock-backup-with-vault.zip") }.onFailure { backupWithVault = false }
    }

    override fun openKeyboardSettings() = activity.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))

    override fun pickKeyboard() = activity.getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    /**
     * The sticker-test field is a developer tool and ships only in debug/QA builds. In a normal release it is
     * absent, so fall back to the system keyboard switcher — the real way a user tries the keyboard in a chat.
     */
    override fun openKeyboardTest() {
        val debugField = Intent().setClassName(activity, "app.stickerdock.android.keyboard.KeyboardTestActivity")
        runCatching { activity.startActivity(debugField) }.onFailure { pickKeyboard() }
    }

    override fun showMessage(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    override val canAutoTag: Boolean get() = !Dual.isCompanion(activity)

    override fun startAutoTagging() = app.stickerdock.android.tags.AutoTagWorker.enqueue(activity)

    override fun backfillHashes(): Int {
        val library = graph.library
        var hashed = 0
        library.missingHashes(limit = 20_000).forEach { id ->
            val bytes = library.files.read(id) ?: return@forEach
            app.stickerdock.android.media.StickerNormalizer.dhash(bytes)?.let { library.setHash(id, it); hashed++ }
        }
        if (hashed > 0) graph.events.record("library", "hashed $hashed older stickers for the duplicate finder")
        return hashed
    }

    override fun diagnostics(): String = buildString {
        val state = _whatsApp.value
        appendLine("StickerDock ${BuildConfig.VERSION_NAME} (${activity.packageName})")
        appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Android user ${Dual.myUserId()}${if (state.companionMode) " · companion copy" else " · main library"}")
        appendLine("Cross-user permission: ${state.dual.crossUserAccess}")
        appendLine("Other profiles: ${Dual.otherProfiles(activity).map(Dual::userId)}")
        appendLine("StickerDock copies in profiles: ${Dual.companionProfiles(activity).map(Dual::userId)}")
        appendLine("Keyboard enabled=${state.keyboardEnabled} selected=${state.keyboardSelected}")
        appendLine("Targets:")
        state.targets.forEach { appendLine("  ${it.label} [${it.id}] ready=${it.ready}${it.setupHint?.let { h -> ": $h" } ?: ""}") }
        appendLine("Shelf: ${graph.library.shelfPacks().joinToString { "${it.name}(${it.count}, v${it.dataVersion})" }}")
        appendLine()
        appendLine("Recent events:")
        graph.events.lines().takeLast(80).forEach { appendLine(it) }
    }
}
