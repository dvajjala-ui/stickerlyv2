@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package app.stickerdock.ios

import app.cash.sqldelight.coroutines.asFlow
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Webp
import app.stickerdock.discover.DiscoverSaver
import app.stickerdock.host.DualState
import app.stickerdock.host.HostActions
import app.stickerdock.host.ImportProgress
import app.stickerdock.host.Prefs
import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.host.ReplyShare
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.ios.create.StickerCreator
import app.stickerdock.ios.export.Archives
import app.stickerdock.ios.imports.ArchiveImport
import app.stickerdock.ios.imports.Checked
import app.stickerdock.ios.imports.FolderImport
import app.stickerdock.ios.imports.FolderSource
import app.stickerdock.ios.imports.IPHONE_FORMATS
import app.stickerdock.ios.imports.ImportSummary
import app.stickerdock.ios.imports.ImportTick
import app.stickerdock.ios.imports.StickerCheck
import app.stickerdock.host.OutsideSticker
import app.stickerdock.host.ReadySticker
import app.stickerdock.ios.imports.readable
import app.stickerdock.ios.keyboard.KeyboardExport
import app.stickerdock.ios.reply.ReplyInbox
import app.stickerdock.ios.text.AutoTagRunner
import app.stickerdock.ios.text.TextReader
import app.stickerdock.ios.whatsapp.PackSnapshot
import app.stickerdock.ios.whatsapp.WhatsAppPayload
import app.stickerdock.ios.whatsapp.WhatsAppSender
import app.stickerdock.ios.zip.ZipReader
import app.stickerdock.ios.zip.ZlibInflater
import app.stickerdock.library.AddResult
import app.stickerdock.library.Origin
import app.stickerdock.library.PackInfo
import app.stickerdock.ui.AppModel
import app.stickerdock.ui.SendFirst
import kotlin.concurrent.Volatile
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSFileManager
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSURL
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.lowPowerModeEnabled
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIDevice
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeImage
import platform.UniformTypeIdentifiers.UTTypeZIP
import platform.posix.uname
import platform.posix.utsname

/** A short message shown over the app (the iPhone stand-in for Android's Toast). */
internal data class HostMessage(val id: Long, val text: String)

/**
 * iPhone implementation of everything the shared UI asks the platform to do.
 *
 * WhatsApp on iOS has no ContentProvider: one pack at a time is copied to the pasteboard and WhatsApp
 * (or WhatsApp Business — iOS picks) is opened. WhatsApp keeps that copy; later edits are not synced,
 * the pack has to be sent again. The app can't see which packs WhatsApp holds, so nothing is shown as added.
 */
internal class IosHost(private val graph: IosGraph, private val presenter: Presenter) : HostActions {
    private val library get() = graph.library
    private val scope = MainScope()
    // Imports run on a background thread, so waiting there for the encoder blocks nothing on screen.
    private val check = StickerCheck(convert = { bytes -> runBlocking { StickerCreator.toSticker(bytes) } }, hasher = Images::dhash)

    private val _whatsApp = MutableStateFlow(WhatsAppState(loading = true))
    private val _import = MutableStateFlow<ImportProgress?>(null)
    private val _message = MutableStateFlow<HostMessage?>(null)
    override val whatsApp: StateFlow<WhatsAppState> = _whatsApp
    override val importProgress: StateFlow<ImportProgress?> = _import
    val message: StateFlow<HostMessage?> = _message
    override val prefs: Prefs get() = graph.prefs
    override val appVersion: String = graph.appVersion
    override val appId: String = graph.appId
    // iOS copies each pack into WhatsApp through the pasteboard; there is no provider shelf to cap.
    override val shelfGuideline: Int? = null
    override val whatsAppFollowsEdits: Boolean = false
    override val knowsKeyboardState: Boolean = false
    override val canOpenWhatsAppFolder: Boolean = false

    private val queue = ArrayDeque<ImportJob>()
    @Volatile private var importing = false
    private var sending = false
    private var backgroundTask = UIBackgroundTaskInvalid

    @Volatile private var stopRequested = false
    /** Stop was pressed. Unlike [stopRequested], not set when iOS ends our time in the background: only a folder can go on later. */
    @Volatile private var cancelled = false
    @Volatile private var current: ImportJob? = null

    /** [canPause]: a stopped folder import can go on later; the others are done again. */
    private class ImportJob(val label: String, val canPause: Boolean = false, val work: () -> ImportSummary)

    /** The app is open: reading words on stickers waits for this. */
    @Volatile private var active = true
    /** Words are read by themselves only while Low Power Mode is off; "Read now" in Settings reads anyway. */
    @Volatile private var readNow = false

    private fun becameActive() {
        active = true
        refreshWhatsApp()
        takeSharedReply()
        tagger.start(scope)
    }

    // ---------------- WhatsApp ----------------

    override fun refreshWhatsApp() {
        val installed = WhatsAppSender.installed()
        _whatsApp.value = WhatsAppState(
            targets = listOf(
                WhatsAppTarget(
                    id = TARGET_ID, label = "WhatsApp", packageName = "net.whatsapp.WhatsApp", userId = 0, kind = TargetKind.WHATSAPP,
                    ready = installed, setupHint = if (installed) null else "Install WhatsApp or WhatsApp Business from the App Store",
                ),
            ),
            added = emptyMap(),
            keyboardEnabled = false,
            keyboardSelected = false,
            companionMode = false,
            dual = DualState(),
            loading = false,
        )
    }

    override fun addToWhatsApp(packId: String, targetId: String) {
        val pack = library.pack(packId) ?: return showMessage("Pack not found")
        if (pack.vault) return showMessage("Private vault packs stay on this phone")
        if (!WhatsAppSender.installed()) return showMessage("WhatsApp isn't installed on this iPhone")
        if (sending) return
        sending = true
        scope.launch {
            var padded = false
            val prepared = withContext(Dispatchers.Default) {
                runCatching {
                    padded = topUp(pack)
                    autoreleasepool {
                        val snapshot = PackSnapshot.read(library, packId, Images::trayPng)
                        WhatsAppPayload.problems(snapshot).firstOrNull()?.let { throw IllegalStateException(it) }
                        WhatsAppPayload.json(snapshot, graph.appStoreLink, graph.playStoreLink).encodeToByteArray()
                    }
                }
            }
            prepared.fold(
                onSuccess = { json ->
                    library.setShelf(packId, true)
                    graph.events.record("whatsapp", "pasteboard ${json.size / 1000} KB for $packId (${pack.count} stickers)")
                    WhatsAppSender.send(json) { opened ->
                        sending = false
                        graph.events.record("whatsapp", "open whatsapp://stickerPack → $opened")
                        showMessage(
                            if (opened) (if (padded) SendFirst.PADDED_NOTICE + " " else "") +
                                "Opening WhatsApp. Confirm “${pack.name}” there. WhatsApp keeps this copy: after you edit the pack, add it again."
                            else "Couldn't open WhatsApp",
                        )
                    }
                },
                onFailure = {
                    sending = false
                    graph.events.record("whatsapp", "pre-flight failed for $packId: ${it.message}")
                    showMessage(if (it is NotSendable) it.message.orEmpty() else "This pack needs a fix first: ${it.message}")
                },
            )
        }
    }

    private class NotSendable(message: String) : Exception(message)

    /** Tops a pack of 1 or 2 stickers up from favourites and recents, as on Android; true when it added some. */
    private fun topUp(pack: PackInfo): Boolean {
        if (pack.whatsAppReady) return false
        if (pack.count > StickerRules.MAX_PACK) throw NotSendable("WhatsApp fits 30 stickers in a pack. Remove a few first.")
        val prep = library.prepareTray(pack.id)
        if (library.pack(pack.id)?.whatsAppReady != true) throw NotSendable(SendFirst.THIN_NOTICE)
        return prep != null && prep.padded.isNotEmpty()
    }

    // ---------------- imports ----------------

    override fun importPhoneFolder() {
        val pick = {
            presenter.pickDocuments(listOf(UTTypeFolder), multiple = false, asCopy = false) { urls ->
                urls.firstOrNull()?.let { importFolder(it) }
            }
        }
        if (prefs.getBoolean(KEY_FOLDER_NOTE)) return pick()
        presenter.alert(
            title = "Import a folder",
            message = "iPhone apps can't open WhatsApp's own sticker folder. Pick a folder in Files that holds stickers or pictures, " +
                "for example one copied from your Android phone or a computer. An import you pause can be continued later.",
            action = "Choose folder",
        ) {
            prefs.putBoolean(KEY_FOLDER_NOTE, true)
            pick()
        }
    }

    override val outsideStickers: Set<OutsideSticker> = IPHONE_FORMATS

    override suspend fun readySticker(bytes: ByteArray, format: OutsideSticker): ReadySticker? =
        if (format !in IPHONE_FORMATS) null
        else withContext(Dispatchers.Default) { (check.check(bytes) as? Checked.Ok)?.let { ReadySticker(it.bytes, it.dhash) } }

    override fun importArchives() {
        presenter.pickDocuments(archiveTypes(), multiple = true, asCopy = true) { urls ->
            urls.forEachIndexed { index, url ->
                enqueue(ImportJob("Archive ${index + 1} of ${urls.size}") { importArchive(url) })
            }
        }
    }

    override fun importImages() {
        val add = { urls: List<NSURL> ->
            if (urls.isNotEmpty()) enqueue(ImportJob("Importing ${urls.size} image(s)") { importImages(urls) })
        }
        // Photos and Files are two places on an iPhone, and saved stickers can be in either.
        presenter.choose("Add pictures as stickers", listOf(
            "Choose from Photos" to { presenter.pickPhotos(limit = 0, onPicked = add) },
            "Choose from Files" to { presenter.pickDocuments(listOf(UTTypeImage), multiple = true, asCopy = true, onPicked = add) },
        ))
    }

    // ---------------- making stickers ----------------

    override fun createFromPhoto() = StickerCreator.photo(presenter, ::saveCreated)
    override fun createFromVideo() = StickerCreator.video(presenter, ::saveCreated)
    override fun createTextSticker() = StickerCreator.text(presenter, ::saveCreated)

    /** Adds a finished sticker to the library and to the user's pack of creations, exactly as Android's creators do. */
    private fun saveCreated(bytes: ByteArray, caption: String) {
        scope.launch {
            val message = withContext(Dispatchers.Default) { runCatching { storeCreated(bytes, caption) } }.getOrElse {
                graph.events.record("create", "couldn't save: ${it.message}")
                "Couldn't save the sticker. Check your phone has free space and try again."
            }
            showMessage(message)
        }
    }

    private fun storeCreated(bytes: ByteArray, caption: String): String {
        val tags = caption.lowercase().split(Regex("\\W+")).filter { it.length > 1 }.joinToString(" ")
        val id = when (val r = library.addSticker(bytes, Origin.CREATE, originRef = "Created", label = caption, tags = tags,
            dhash = Images.dhash(bytes))) {
            is AddResult.Added -> r.id
            is AddResult.Duplicate -> return "You already have this sticker"
            is AddResult.Rejected -> return r.reason
        }
        val kind = library.sticker(id)?.kind ?: StickerKind.STATIC
        val pack = library.packs(includeAdult = prefs.getBoolean(AppModel.KEY_ADULT))
            .firstOrNull { it.origin == "CREATED" && it.kind == kind && it.count < StickerRules.MAX_PACK }?.id
            ?: library.createPack(if (kind == StickerKind.ANIMATED) "My moving creations" else "My creations", kind, origin = "CREATED")
        library.addToPack(pack, listOf(id))
        return "Saved to ${library.pack(pack)?.name}"
    }

    // ---------------- running imports ----------------

    // iOS has one WhatsApp handoff target (the OS picks WhatsApp or Business), so "all" is that one.
    override fun addToAllWhatsApps(packId: String) {
        whatsApp.value.targets.firstOrNull()?.let { addToWhatsApp(packId, it.id) } ?: showMessage("WhatsApp isn't installed")
    }

    override fun cancelImport() {
        stopRequested = true
        cancelled = true
        queue.clear()
    }

    /** Files opened with StickerDock from Files, Mail or a WhatsApp chat ("Open in StickerDock"). */
    fun openDocument(url: NSURL) {
        enqueue(ImportJob("Opening ${url.lastPathComponent ?: "file"}") { importArchive(url) })
    }

    private fun archiveTypes(): List<UTType> = listOfNotNull(UTTypeZIP, UTType.typeWithFilenameExtension("wastickers"))

    /** [session] continues that paused import; without it, the same folder's unfinished one or a new one is used. */
    private fun importFolder(url: NSURL, session: String? = null) {
        enqueue(ImportJob("Importing ${url.lastPathComponent ?: "folder"}", canPause = true) {
            withSecurityScope(url) {
                val root = url.path ?: error("Can't open this folder")
                val source = FilesFolder(root, url.lastPathComponent ?: "Folder")
                val id = session?.also { library.setImportState(it, "RUNNING") } ?: library.startOrResumeImport(root, FolderImport.MODE)
                FolderBookmark.save(prefs, id, url)
                val summary = FolderImport(library, check).run(source, id, stopped = { stopRequested }) { tick -> progress(tick) }
                if (!summary.paused) FolderBookmark.clear(prefs)
                if (summary.scanned == 0 && !summary.paused) {
                    error("No stickers or pictures found in “${source.name}”. iPhone apps can't open WhatsApp's own sticker folder. Pick a folder copied from your Android phone or computer.")
                }
                summary
            }
        })
    }

    private fun importArchive(url: NSURL): ImportSummary = try {
        withSecurityScope(url) {
            val path = url.path ?: error("Can't open this file")
            val zip = ZipReader(MappedFile(path), ZlibInflater)
            ArchiveImport(library, check, stopped = { cancelled }, tick = ::progress).import(zip, url.lastPathComponent ?: "Imported")
        }
    } finally {
        if (Dirs.isOurInboxCopy(url)) Dirs.remove(url.path ?: "")
    }

    private fun importImages(urls: List<NSURL>): ImportSummary {
        val ids = mutableListOf<String>()
        var summary = ImportSummary.EMPTY
        for (url in urls) {
            if (cancelled) { summary = summary.copy(stopped = true); break }
            val one = try {
                withSecurityScope(url) { importImage(url, ids) }
            } catch (e: Exception) {
                ImportSummary(0, 0, 0, 1, reasons = mapOf((e.message ?: "Unreadable") to 1))
            } finally {
                if (Dirs.isOurInboxCopy(url)) Dirs.remove(url.path ?: "")
            }
            summary += one
        }
        val packs = if (ids.isNotEmpty()) library.autoPack(ids, "My pictures · ${today()}", origin = "IMPORT").size else 0
        return summary.copy(packs = packs)
    }

    private fun importImage(url: NSURL, ids: MutableList<String>): ImportSummary = autoreleasepool {
        val bytes = MappedFile(url.path ?: error("Unreadable")).let { file ->
            if (file.size > StickerCheck.MAX_INPUT_BYTES) error("File is larger than 20 MB")
            file.read(0, file.size.toInt())
        }
        when (val n = check.check(bytes)) {
            is Checked.Fail -> ImportSummary(0, 0, 0, 1, reasons = mapOf(n.reason to 1))
            is Checked.Ok -> when (val r = library.addSticker(n.bytes, Origin.SHARE, originRef = "Shared",
                emojis = n.exif?.emojis?.joinToString(",").orEmpty(), dhash = n.dhash)) {
                is AddResult.Added -> { ids += r.id; ImportSummary(0, 1, 0, 0) }
                is AddResult.Duplicate -> ImportSummary(0, 0, 1, 0)
                is AddResult.Rejected -> ImportSummary(0, 0, 0, 1, reasons = mapOf(r.reason to 1))
            }
        }
    }

    private fun today(): String = NSDateFormatter().apply { dateFormat = "d MMM" }.stringFromDate(NSDate())

    /** A folder import that was paused or cut short and isn't running: its stickers wait to be packed. */
    private fun pausedImport(): ImportProgress? {
        val session = library.activeImports().firstOrNull { it.mode == FolderImport.MODE } ?: return null
        val totals = library.importTotals(session.id)
        return ImportProgress("Import paused · ${totals.added} added so far", totals.scanned, totals.added, totals.duplicates,
            totals.rejected, running = false, paused = true)
    }

    override fun resumeImport() {
        val session = library.activeImports().firstOrNull { it.mode == FolderImport.MODE } ?: return
        val folder = FolderBookmark.open(prefs, session.id)
        if (folder != null) return importFolder(folder, session.id)
        // The folder was moved, or iOS no longer lets us in without asking again.
        presenter.pickDocuments(listOf(UTTypeFolder), multiple = false, asCopy = false) { urls ->
            urls.firstOrNull()?.let { importFolder(it, session.id) }
        }
    }

    override fun finishImport() {
        scope.launch {
            val packs = withContext(Dispatchers.Default) {
                library.activeImports().filter { it.mode == FolderImport.MODE }.sumOf { session ->
                    FolderImport(library, check).finish(session.id, session.source.substringAfterLast('/').ifBlank { "Phone stickers" })
                }
            }
            FolderBookmark.clear(prefs)
            _import.value = null
            showMessage(if (packs > 0) "Import finished · $packs pack(s) made" else "Import finished")
        }
    }

    private fun enqueue(job: ImportJob) {
        queue.addLast(job)
        if (importing) return showMessage("Queued: ${job.label}")
        importing = true
        beginBackgroundTask()
        scope.launch {
            try {
                while (queue.isNotEmpty()) {
                    execute(queue.removeFirst())
                }
            } finally {
                importing = false
                endBackgroundTask()
                tagger.start(scope)
            }
        }
    }

    private suspend fun execute(job: ImportJob) {
        // Stop also empties the queue, so a job still in it was asked for afterwards.
        stopRequested = false
        cancelled = false
        current = job
        _import.value = ImportProgress(job.label, 0, 0, 0, 0, running = true, canPause = job.canPause)
        val result = withContext(Dispatchers.Default) { runCatching { job.work() } }
        result.fold(
            onSuccess = { s ->
                graph.events.record("import", "${job.label}: ${s.describe()}${s.topReason?.let { " ($it)" } ?: ""}")
                _import.value = ImportProgress(if (s.paused) "Import paused · ${s.added} added so far" else s.describe(),
                    s.scanned, s.added, s.duplicates, s.rejected, running = false,
                    message = s.topReason ?: if (s.stopped) "Do it again to bring in the rest." else null, paused = s.paused)
            },
            onFailure = { e ->
                graph.events.record("import", "${job.label} failed: ${e.message}")
                _import.value = ImportProgress(e.message ?: "Import failed", 0, 0, 0, 0, running = false)
            },
        )
    }

    private fun progress(t: ImportTick) {
        val job = current ?: return
        val label = t.total?.let { "${job.label} · ${t.scanned} of $it" } ?: job.label
        _import.value = ImportProgress(label, t.scanned, t.added, t.duplicates, t.rejected, running = true, message = t.current,
            canPause = job.canPause)
    }

    /** Keeps an import alive for a while when the user leaves the app; on expiry the import pauses cleanly. */
    private fun beginBackgroundTask() {
        if (backgroundTask != UIBackgroundTaskInvalid) return
        backgroundTask = UIApplication.sharedApplication.beginBackgroundTaskWithName("StickerDock import") {
            stopRequested = true
            endBackgroundTask()
        }
    }

    private fun endBackgroundTask() {
        val task = backgroundTask
        if (task == UIBackgroundTaskInvalid) return
        backgroundTask = UIBackgroundTaskInvalid
        UIApplication.sharedApplication.endBackgroundTask(task)
    }

    // ---------------- sharing and backup ----------------

    override fun sharePack(packId: String) = withPackFile(packId, "share", "Couldn't prepare the pack. Try again.") { path ->
        presenter.share(NSURL.fileURLWithPath(path))
    }

    override fun savePackFile(packId: String) = withPackFile(packId, "pack-file", "Couldn't save the pack file. Try again.") { path ->
        presenter.exportFile(NSURL.fileURLWithPath(path)) { saved ->
            Dirs.remove(path)
            if (saved) showMessage("Pack file saved")
        }
    }

    /** Writes the pack as a `.wastickers` file in a temporary folder and hands its path to [use]. */
    private fun withPackFile(packId: String, folder: String, failed: String, use: (String) -> Unit) {
        val pack = library.pack(packId) ?: return showMessage("Pack not found")
        if (pack.vault) return showMessage("Private vault packs stay on this phone")
        scope.launch {
            val file = withContext(Dispatchers.Default) {
                runCatching {
                    autoreleasepool {
                        val tray = PackSnapshot.tray(library, packId, Images::trayPng)
                        val path = Dirs.freshTemp(folder) + "/" + Archives.fileName(pack.name) + ".wastickers"
                        writeFile(path) { sink -> Archives.writePack(library, packId, tray, sink, epochMillis()) }
                        path
                    }
                }
            }
            file.fold(onSuccess = use, onFailure = {
                graph.events.record("export", "pack file failed: ${it.message}")
                showMessage(failed)
            })
        }
    }

    private fun anyVault(stickerIds: List<String>) = stickerIds.any { library.sticker(it)?.vault == true }

    override fun shareStickers(stickerIds: List<String>) = shareFiles(stickerIds, asImages = false)

    override fun shareStickersAsImages(stickerIds: List<String>) = shareFiles(stickerIds, asImages = true)

    /**
     * Copies the stickers to a temporary folder under readable names and opens the share sheet. They count as used only
     * when the person sent them, not when the sheet opened.
     */
    private fun shareFiles(stickerIds: List<String>, asImages: Boolean) {
        if (anyVault(stickerIds)) return showMessage("Private vault stickers stay on this phone")
        scope.launch {
            val files = withContext(Dispatchers.Default) {
                runCatching {
                    val folder = Dirs.freshTemp("stickers")
                    stickerIds.distinct().mapNotNull { id -> copyForSharing(id, folder, asImages)?.let { id to it } }
                }.getOrDefault(emptyList())
            }
            if (files.isEmpty()) return@launch showMessage("Nothing to share")
            graph.events.record("share", "share sheet opened for ${files.size} sticker(s)")
            presenter.share(files.map { NSURL.fileURLWithPath(it.second) }) { sent ->
                if (sent) files.forEach { (id, _) -> runCatching { library.markUsed(id) } }
            }
        }
    }

    /** Still stickers become PNG when [asImages] (many apps refuse WebP); moving ones stay WebP so they keep moving. */
    private fun copyForSharing(id: String, folder: String, asImages: Boolean): String? = autoreleasepool {
        val sticker = library.sticker(id) ?: return@autoreleasepool null
        val bytes = library.files.read(id) ?: return@autoreleasepool null
        val png = if (asImages && sticker.kind == StickerKind.STATIC) Images.png(bytes) else null
        val name = sticker.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().take(30).ifBlank { "sticker" }
        val path = "$folder/${name}_${id.take(6)}.${if (png != null) "png" else "webp"}"
        Dirs.writeAtomically(path, png ?: bytes)
        path
    }

    override fun shareStickerBytes(bytes: ByteArray) {
        val path = Dirs.freshTemp("send") + "/sticker.webp"
        runCatching { Dirs.writeAtomically(path, bytes) }.onFailure { return showMessage("Couldn't prepare the sticker. Try again.") }
        graph.events.record("share", "share sheet opened for a Discover sticker")
        presenter.share(NSURL.fileURLWithPath(path))
    }

    override fun saveStickersToPhone(stickerIds: List<String>) {
        if (anyVault(stickerIds)) return showMessage("Private vault stickers stay on this phone")
        scope.launch {
            // Add-only access: StickerDock can put pictures in Photos but never look at what is there.
            if (!PhotoLibrary.askToAdd()) {
                return@launch presenter.alert("Photos is off for StickerDock",
                    "Open Settings, tap Photos and choose Add Photos Only. Then save again.", "Open Settings") { presenter.openAppSettings() }
            }
            val ids = stickerIds.distinct()
            var saved = 0
            withContext(Dispatchers.Default) {
                for (id in ids) {
                    val picture = autoreleasepool { pictureForPhotos(id) } ?: continue
                    if (PhotoLibrary.add(picture)) saved++
                }
            }
            graph.events.record("share", "saved $saved of ${ids.size} sticker(s) to Photos")
            showMessage(if (saved == 0) "Couldn't save to Photos. Check your phone has free space and try again." else "Saved $saved to Photos")
        }
    }

    private fun pictureForPhotos(id: String): ByteArray? {
        val sticker = library.sticker(id) ?: return null
        val bytes = library.files.read(id) ?: return null
        val converted = if (sticker.kind == StickerKind.STATIC) Images.png(bytes) else {
            val info = Webp.inspect(bytes)
            Images.gif(bytes, fallbackFrameMs = if (info == null || info.frames < 1) 100 else info.durationMs / info.frames)
        }
        return converted ?: bytes
    }

    override fun exportBackup() = writeBackup(includeVault = false)

    override val canExportVault: Boolean = true

    override fun exportBackupWithVault() = writeBackup(includeVault = true)

    private fun writeBackup(includeVault: Boolean) {
        showMessage("Preparing backup…")
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    autoreleasepool {
                        val path = Dirs.freshTemp("backup") + (if (includeVault) "/StickerDock-backup-with-vault.zip" else "/StickerDock-backup.zip")
                        var count = 0
                        writeFile(path) { sink -> count = Archives.writeBackup(library, sink, epochMillis(), includeVault) }
                        path to count
                    }
                }
            }
            result.fold(
                onSuccess = { (path, count) ->
                    presenter.exportFile(NSURL.fileURLWithPath(path)) { saved ->
                        Dirs.remove(path)
                        graph.events.record("backup", if (saved) "saved $count stickers" else "not saved")
                        showMessage(if (saved) "Backup saved ($count stickers${if (includeVault) ", private vault included" else ""})" else "Backup not saved")
                    }
                },
                onFailure = {
                    graph.events.record("backup", "failed: ${it.message}")
                    showMessage("Couldn't save the backup. Check your phone has free space and try again.")
                },
            )
        }
    }

    private fun writeFile(path: String, write: (FileSink) -> Unit) {
        val sink = FileSink(path)
        try {
            write(sink)
        } catch (e: Throwable) {
            runCatching { sink.close() }
            Dirs.remove(path)
            throw e
        }
        sink.close()
    }

    // ---------------- profile photo ----------------

    // Only the file name is remembered: iOS moves the app's folder on every update, so a full path would go stale.
    private val _avatar = MutableStateFlow(prefs.getString(KEY_AVATAR)?.let(::avatarPath)
        ?.takeIf { NSFileManager.defaultManager.fileExistsAtPath(it) })
    override val avatar: StateFlow<String?> = _avatar

    private fun avatarPath(name: String) = "${Dirs.support}/$name"

    override fun pickAvatar() = presenter.pickPhotos(limit = 1) { urls ->
        urls.firstOrNull()?.let(::setAvatar)
    }

    private fun setAvatar(url: NSURL) {
        scope.launch {
            val name = withContext(Dispatchers.Default) {
                runCatching {
                    val photo = photoData(url)?.let(Images::avatarJpeg) ?: error("not a photo")
                    // A new name each time, so the picture on screen reloads.
                    "profile_avatar_${epochMillis()}.jpg".also { Dirs.writeAtomically(avatarPath(it), photo) }
                }.getOrNull()
            } ?: return@launch showMessage("Couldn't set that photo")
            val old = _avatar.value
            prefs.putString(KEY_AVATAR, name)
            _avatar.value = avatarPath(name)
            old?.let(Dirs::remove)
        }
    }

    override fun removeAvatar() {
        _avatar.value?.let(Dirs::remove)
        prefs.putString(KEY_AVATAR, null)
        _avatar.value = null
    }

    /** A picked photo's data; the copy made for the app is deleted once read. */
    private fun photoData(url: NSURL): NSData? {
        val path = url.path ?: return null
        return NSData.dataWithContentsOfFile(path).also { Dirs.remove(path) }
    }

    // ---------------- find a reply ----------------

    override val canReadReplyScreenshot: Boolean = true
    private var pendingScreenshot: CompletableDeferred<NSURL?>? = null
    private val pendingReplyShares = Channel<ReplyShare>(Channel.CONFLATED)
    override val replyShares: Flow<ReplyShare> = pendingReplyShares.receiveAsFlow()
    private var replyTakenAt = 0L

    override suspend fun readReplyScreenshot(): ReplyScreenshot? {
        // A picker that went away without a word must not block the next one.
        pendingScreenshot?.complete(null)
        val selection = CompletableDeferred<NSURL?>()
        pendingScreenshot = selection
        presenter.pickPhotos(limit = 1) { selection.complete(it.firstOrNull()) }
        val url = selection.await() ?: return null
        return readScreenshot { photoData(url) }
    }

    override suspend fun readSharedReplyScreenshot(source: String): ReplyScreenshot =
        readScreenshot { NSData.dataWithContentsOfFile(source).also { Dirs.remove(source) } }

    private suspend fun readScreenshot(data: () -> NSData?): ReplyScreenshot = withContext(Dispatchers.Default) {
        data()?.let(TextReader::screenshot) ?: ReplyScreenshot.Unreadable
    }

    /** Text or a picture shared to StickerDock from another app; true when there was something new. */
    private fun takeSharedReply(): Boolean {
        val share = runCatching { ReplyInbox.take(epochMillis()) }.getOrNull() ?: return false
        replyTakenAt = epochMillis()
        pendingReplyShares.trySend(share)
        return true
    }

    /** `stickerdock://reply`: look for something shared to the app. Opening the app any other way looks too. */
    fun openSharedReply() {
        // Coming to the front may have picked the same share up a moment earlier.
        if (takeSharedReply() || epochMillis() - replyTakenAt < 5_000) return
        showMessage("Couldn't get what you shared. Copy the message and paste it in Find a reply.")
    }

    // ---------------- words on stickers ----------------

    private val tagger = AutoTagRunner(library, read = TextReader::sticker, log = { graph.events.record("tags", it) },
        mayRun = { active && !importing && (readNow || !NSProcessInfo.processInfo.lowPowerModeEnabled) })

    override val canAutoTag: Boolean = true

    override fun startAutoTagging() {
        readNow = true
        tagger.start(scope)
    }

    // ---------------- keyboard ----------------

    /** Copies library changes to the keyboard, at most once every few seconds: an import adds stickers one at a time. */
    private suspend fun keepKeyboardFresh() {
        if (!KeyboardExport.available()) return
        merge(
            library.queries.countStickers().asFlow().map { },
            library.queries.packSummaries(false, 1L).asFlow().map { },
            graph.prefs.changes.map { },
        ).conflate().collect {
            delay(1_000)
            KeyboardExport.refresh(library)
            delay(3_000)
        }
    }

    override fun openKeyboardSettings() {
        if (!KeyboardExport.available()) return showMessage(KEYBOARD_MISSING)
        presenter.alert("Turn on the keyboard",
            "In Settings, tap Keyboards, then turn on StickerDock and Allow Full Access, which it needs to copy a sticker. " +
                "iPhone doesn't tell StickerDock whether this is done.", "Open Settings") { presenter.openAppSettings() }
    }

    override fun pickKeyboard() = openKeyboardTest()

    override fun openKeyboardTest() = showMessage(
        if (KeyboardExport.available()) "In any chat, hold the globe key and choose StickerDock. Tap a sticker to copy it, then paste it in the chat."
        else KEYBOARD_MISSING)

    // ---------------- misc ----------------

    override fun showMessage(text: String) {
        _message.update { HostMessage((it?.id ?: 0L) + 1, text) }
    }

    fun dismissMessage(id: Long) {
        _message.update { if (it?.id == id) null else it }
    }

    override fun diagnostics(): String = buildString {
        val device = UIDevice.currentDevice
        appendLine("StickerDock $appVersion ($appId) · iPhone")
        appendLine("Device ${device.model} (${machine()}), ${device.systemName} ${device.systemVersion}")
        appendLine("WhatsApp URL scheme: ${if (WhatsAppSender.installed()) "available" else "not available"}")
        appendLine("WhatsApp on iPhone: one pack per send via the pasteboard; WhatsApp keeps a snapshot (no live updates, no account choice)")
        appendLine("Keyboard: ${if (KeyboardExport.available()) "shared folder ready" else "no shared folder in this install"} (iPhone doesn't say whether it is on)")
        appendLine("Reads words on stickers: Latin${if (TextReader.readsHindi) " and Hindi" else " only"}, ${library.autoTagProgress().let { "${it.done}/${it.total}" }} done")
        val counts = library.counts()
        appendLine("Library: ${counts.values.sum()} stickers (static ${counts[StickerKind.STATIC] ?: 0}, animated ${counts[StickerKind.ANIMATED] ?: 0})")
        val packs = library.packs(includeAdult = true)
        appendLine("Packs: ${packs.size}, ready for WhatsApp ${packs.count { it.whatsAppReady }}")
        appendLine("Discover: ${if (graph.discover.configured) "configured" else "offline"}")
        appendLine("Storage: ${Dirs.support}")
        appendLine()
        appendLine("Recent events:")
        graph.events.lines().takeLast(80).forEach { appendLine(it) }
    }

    private fun machine(): String = memScoped {
        val info = alloc<utsname>()
        if (uname(info.ptr) == 0) info.machine.toKString() else "unknown"
    }

    override fun backfillHashes(): Int {
        var hashed = 0
        library.missingHashes(limit = 20_000).forEach { id ->
            library.files.read(id)?.let(Images::dhash)?.let { library.setHash(id, it); hashed++ }
        }
        if (hashed > 0) graph.events.record("library", "hashed $hashed older stickers for the duplicate finder")
        return hashed
    }

    /** Purges week-old deleted stickers; refreshes followed Discover packs at most twice a day (Android: MaintenanceWorker). */
    private suspend fun maintenance() {
        withContext(Dispatchers.Default) {
            val now = epochMillis()
            runCatching { library.purgeDeleted(now - 7L * 24 * 3600 * 1000) }
                .onSuccess { if (it > 0) graph.events.record("maintenance", "purged $it deleted stickers") }
            val last = prefs.getString(KEY_DISCOVER_REFRESH)?.toLongOrNull() ?: 0L
            if (graph.discover.configured && now - last > 12L * 3600 * 1000) {
                runCatching { DiscoverSaver(library, graph.discover).refreshFollowed() }
                    .onSuccess { updated ->
                        prefs.putString(KEY_DISCOVER_REFRESH, now.toString())
                        if (updated > 0) graph.events.record("maintenance", "updated $updated followed packs")
                    }
            }
        }
    }

    // Last, so everything above is ready when it runs.
    init {
        refreshWhatsApp()
        val center = NSNotificationCenter.defaultCenter
        center.addObserverForName(UIApplicationDidBecomeActiveNotification, null, NSOperationQueue.mainQueue) { _ -> becameActive() }
        center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ ->
            active = false
            KeyboardExport.refresh(library) // the keyboard is about to be used in another app
        }
        scope.launch { maintenance() }
        scope.launch {
            val paused = withContext(Dispatchers.Default) { pausedImport() }
            if (_import.value == null) _import.value = paused
        }
        scope.launch { keepKeyboardFresh() }
        takeSharedReply()
        tagger.start(scope)
    }

    companion object {
        const val TARGET_ID = "ios:whatsapp"
        private const val KEY_FOLDER_NOTE = "ios_folder_note_seen"
        private const val KEY_DISCOVER_REFRESH = "ios_discover_refreshed_at"
        private const val KEY_AVATAR = "profile_avatar_file"
        private const val KEYBOARD_MISSING =
            "The keyboard isn't part of this install of StickerDock. Use Add to WhatsApp on a pack, or hold a sticker to send it."
    }
}

/** Runs [block] with access to a security-scoped URL from the document picker or "Open in". */
internal fun <T> withSecurityScope(url: NSURL, block: () -> T): T {
    val scoped = url.startAccessingSecurityScopedResource()
    try {
        return block()
    } finally {
        if (scoped) url.stopAccessingSecurityScopedResource()
    }
}

/** A folder in Files: enumerated with NSFileManager; hidden items (and iCloud placeholders) are skipped. */
internal class FilesFolder(private val root: String, override val name: String) : FolderSource {
    override fun images(maxDepth: Int, maxEntries: Int): List<String> {
        val all = NSFileManager.defaultManager.subpathsOfDirectoryAtPath(root, null).orEmpty().filterIsInstance<String>()
        return all.asSequence()
            .filter { path -> path.split('/').let { parts -> parts.size <= maxDepth + 1 && parts.none { it.startsWith(".") } } }
            .filter(::readable)
            .sorted()
            .take(maxEntries)
            .toList()
    }

    override fun read(path: String, maxBytes: Int): ByteArray = autoreleasepool {
        val file = try {
            MappedFile("$root/$path")
        } catch (e: Exception) {
            throw IllegalStateException("Unreadable")
        }
        if (file.size > maxBytes) throw IllegalStateException("Larger than ${maxBytes / 1_000_000} MB")
        file.read(0, file.size.toInt())
    }
}
