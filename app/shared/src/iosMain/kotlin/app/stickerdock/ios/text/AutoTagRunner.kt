package app.stickerdock.ios.text

import app.stickerdock.library.Library
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android's AutoTagWorker for iPhone: reads the words on stickers that haven't been read with the current rules and
 * stores them through the same [Library.applyAutoTags]. iOS gives no background worker for this, so it runs a sticker
 * at a time while [mayRun] allows (the app is open). Each result is stored at once, so the next start carries on.
 */
internal class AutoTagRunner(
    private val library: Library,
    private val read: (ByteArray) -> StickerReading?,
    private val mayRun: () -> Boolean,
    private val log: (String) -> Unit,
    private val pauseMs: Long = 60,
) {
    private var job: Job? = null

    /** Main thread. A pass that is already running keeps going. */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch { withContext(Dispatchers.Default) { run() } }
    }

    /** Reads until nothing is left or [mayRun] says stop; returns how many stickers were stored. */
    suspend fun run(): Int {
        var done = 0
        // Stickers text recognition failed on. One bad sticker is stored as read so it can't stall the queue; if it
        // fails several times in a row the phone is the problem, and those stickers are left for the next start.
        val failed = LinkedHashSet<String>()
        while (mayRun()) {
            val batch = library.autoTagQueue(BATCH + failed.size).filter { it.id !in failed }
            if (batch.isEmpty()) break
            for (sticker in batch) {
                if (!mayRun()) return finish(done)
                val reading = try {
                    library.files.read(sticker.id)?.let(read)
                } catch (e: TextReader.Failed) {
                    failed += sticker.id
                    if (failed.size >= GIVE_UP) {
                        log("text recognition isn't working right now: ${e.message}")
                        return finish(done)
                    }
                    continue
                }
                (failed + sticker.id).forEach { id ->
                    if (id == sticker.id) library.applyAutoTags(id, reading?.allText.orEmpty(), emptyList(), reading?.caption)
                    else library.applyAutoTags(id, "", emptyList(), null)
                    done++
                }
                failed.clear()
                delay(pauseMs)
            }
        }
        return finish(done)
    }

    private fun finish(done: Int): Int {
        if (done > 0) log("read words on $done sticker(s): ${library.autoTagProgress().let { "${it.done}/${it.total}" }}")
        return done
    }

    companion object {
        const val BATCH = 20
        const val GIVE_UP = 3
    }
}
