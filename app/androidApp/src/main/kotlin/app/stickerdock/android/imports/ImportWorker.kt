package app.stickerdock.android.imports

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.stickerdock.android.AppGraph
import java.io.File

/** Runs folder and archive imports in a foreground job that survives leaving the app. */
class ImportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = AppGraph.get(applicationContext)
        runCatching { setForeground(foreground("Importing stickers…")) }
        val mode = inputData.getString(KEY_MODE)
        // The files the user picked (archives or pictures); empty for a folder import.
        var picked: List<Uri> = emptyList()
        val result = try {
            val summary = when (mode) {
                MODE_FOLDER -> {
                    val tree = Uri.parse(requireNotNull(inputData.getString(KEY_URI)))
                    val session = inputData.getString(KEY_SESSION)
                        ?: graph.library.activeImports().firstOrNull { it.source == tree.toString() }?.id
                        ?: graph.library.startImport(tree.toString(), MODE_FOLDER)
                    graph.library.setImportState(session, "RUNNING")
                    FolderImporter(applicationContext).run(tree, session, stopped = { isStopped }) { t ->
                        setProgress(progressData(t))
                        runCatching { setForeground(foreground("Importing · ${t.added} added · ${t.scanned} checked")) }
                    }
                }
                MODE_ARCHIVES -> {
                    val uris = pickedUris().also { picked = it }
                    var total = ImportSummary(0, 0, 0, 0)
                    uris.forEachIndexed { index, uri ->
                        val file = if (uris.size > 1) " · file ${index + 1} of ${uris.size}" else ""
                        val before = total
                        setProgress(workDataOf(P_LABEL to "Importing$file", P_ADDED to before.added, P_DUP to before.duplicates,
                            P_REJECTED to before.rejected))
                        val s = try {
                            ArchiveImporter(applicationContext).import(uri, stopped = { isStopped }) { t ->
                                val sofar = "Importing ${t.scanned} of ${t.total}$file"
                                setProgress(workDataOf(P_LABEL to sofar, P_SCANNED to t.scanned, P_ADDED to before.added + t.added,
                                    P_DUP to before.duplicates + t.duplicates, P_REJECTED to before.rejected + t.rejected))
                                runCatching { setForeground(foreground(sofar)) }
                            }
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            graph.events.record("import", "archive failed: ${e.message}")
                            ImportSummary(0, 0, 0, 1)
                        }
                        total = ImportSummary(total.packs + s.packs, total.added + s.added, total.duplicates + s.duplicates, total.rejected + s.rejected)
                    }
                    total
                }
                MODE_SHARED -> SharedImageImporter(applicationContext).import(pickedUris().also { picked = it }, stopped = { isStopped }) { t ->
                    setProgress(progressData(t))
                }
                MODE_APPS -> OtherApps.import(applicationContext, inputData.getStringArray(KEY_URIS)?.toList().orEmpty(),
                    stopped = { isStopped }) { t ->
                    setProgress(progressData(t))
                    runCatching { setForeground(foreground("Bringing in ${t.current ?: "packs"} · ${t.added} added")) }
                }
                else -> error("Unknown import mode")
            }
            graph.events.record("import", summary.describe())
            if (summary.added > 0) app.stickerdock.android.tags.AutoTagWorker.enqueue(applicationContext)
            Result.success(workDataOf(P_LABEL to summary.describe(), P_ADDED to summary.added, P_DUP to summary.duplicates,
                P_REJECTED to summary.rejected, P_PAUSED to summary.paused))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // stopped or cancelled: WorkManager may run this again, so the list and the grants stay
        } catch (e: Exception) {
            graph.events.record("import", "failed: ${e.message}")
            Result.failure(workDataOf(P_LABEL to (e.message ?: "Import failed").take(500)))
        }
        // Finished for good (done or failed, not stopped half-way — WorkManager runs a stopped job again): hand back
        // what was only needed for this import. The user's own files are never touched; this drops our read grants
        // and our list of them.
        if (!isStopped) {
            picked.forEach { uri ->
                runCatching { applicationContext.contentResolver.releasePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
            inputData.getString(KEY_URI_FILE)?.let { File(it).delete() }
        }
        return result
    }

    /** The picked files: inside the request when the list is short, in a list file when it is long ([ImportList]). */
    private fun pickedUris(): List<Uri> {
        val inline = inputData.getStringArray(KEY_URIS)?.toList()
        val listed = inline ?: inputData.getString(KEY_URI_FILE)?.let { ImportList.read(File(it)) }
            ?: error("The list of files to import was lost. Choose them again.")
        return listed.map(Uri::parse)
    }

    private fun progressData(t: ImportTick) = workDataOf(P_LABEL to "Importing", P_SCANNED to t.scanned, P_ADDED to t.added,
        P_DUP to t.duplicates, P_REJECTED to t.rejected, P_CURRENT to t.current)

    private fun foreground(text: String): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Imports", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("StickerDock")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val UNIQUE = "stickerdock-import"
        const val KEY_MODE = "mode"; const val KEY_URI = "uri"; const val KEY_URIS = "uris"; const val KEY_SESSION = "session"
        const val KEY_URI_FILE = "uri_file"
        const val MODE_FOLDER = "FOLDER"; const val MODE_ARCHIVES = "ARCHIVES"; const val MODE_SHARED = "SHARED"
        const val MODE_APPS = "APPS"
        const val P_LABEL = "label"; const val P_SCANNED = "scanned"; const val P_ADDED = "added"; const val P_DUP = "dup"
        const val P_REJECTED = "rejected"; const val P_CURRENT = "current"; const val P_PAUSED = "paused"
        /** Before the mode in a request's tags, so the screen knows what kind of import it shows. */
        const val MODE_TAG = "import-mode:"
        private const val CHANNEL = "imports"
        private const val NOTIFICATION_ID = 41

        fun enqueue(context: Context, data: Data) {
            val request = OneTimeWorkRequestBuilder<ImportWorker>().setInputData(data).addTag(UNIQUE)
                .addTag(MODE_TAG + data.getString(KEY_MODE)).build()
            WorkManager.getInstance(context).enqueueUniqueWork(UNIQUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }

        fun folder(context: Context, tree: Uri) = enqueue(context, workDataOf(KEY_MODE to MODE_FOLDER, KEY_URI to tree.toString()))
        fun archives(context: Context, uris: List<Uri>) = enqueue(context, pickedData(context, MODE_ARCHIVES, uris))
        fun shared(context: Context, uris: List<Uri>) = enqueue(context, pickedData(context, MODE_SHARED, uris))
        /** Pack keys are short ("authority/identifier") and few, so they always fit in the request. */
        fun otherApps(context: Context, keys: List<String>) =
            enqueue(context, workDataOf(KEY_MODE to MODE_APPS, KEY_URIS to keys.take(100).toTypedArray()))

        /** However many files were picked, the request stays under WorkManager's 10 KB input limit. */
        private fun pickedData(context: Context, mode: String, uris: List<Uri>): Data {
            val strings = uris.map(Uri::toString)
            if (ImportList.fitsInline(strings)) return workDataOf(KEY_MODE to mode, KEY_URIS to strings.toTypedArray())
            val dir = File(context.filesDir, "import-lists")
            ImportList.sweep(dir, System.currentTimeMillis())
            return workDataOf(KEY_MODE to mode, KEY_URI_FILE to ImportList.write(dir, strings).absolutePath)
        }
        fun cancel(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(UNIQUE)
    }
}
