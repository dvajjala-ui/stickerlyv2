package app.stickerdock.android

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.stickerdock.android.dual.Dual
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverSaver
import java.util.concurrent.TimeUnit

/** Twice a day: pull new stickers into followed Discover packs and purge week-old deleted stickers. */
class MaintenanceWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = AppGraph.get(applicationContext)
        val purged = graph.library.purgeDeleted(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(7))
        // Tray icons of deleted packs ("<packId>-<version>.png") are otherwise left behind for good (review nit).
        val packIds = (graph.library.packs(includeAdult = true) + graph.library.packs(includeAdult = true, vault = true)).map { it.id }.toSet()
        java.io.File(applicationContext.filesDir, "trays").listFiles()
            ?.filter { it.name.endsWith(".png") && it.name.substringBeforeLast('-') !in packIds }
            ?.forEach { it.delete() }
        // A sticker file is written as "<id>.tmp" and renamed into place, so a process killed mid-write leaves a
        // .tmp and never a half-written sticker. No sticker is ever a .tmp; day-old ones are debris.
        val dayAgo = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)
        graph.files.dir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") && f.lastModified() < dayAgo }?.forEach { it.delete() }
        val client = DiscoverClient.create(BuildConfig.DISCOVER_URL, BuildConfig.DISCOVER_ANON_KEY)
        val updated = if (client.configured) runCatching { DiscoverSaver(graph.library, client).refreshFollowed() }.getOrDefault(0) else 0
        if (purged > 0 || updated > 0) graph.events.record("maintenance", "purged $purged deleted stickers, updated $updated followed packs")
        return Result.success()
    }

    companion object {
        fun schedule(context: Context) {
            if (Dual.isCompanion(context)) return
            val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("maintenance", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
