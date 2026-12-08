package app.stickerdock.android.share

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import app.stickerdock.android.AppGraph
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Opens the system share sheet and learns whether the user actually picked an app in it. Opening the sheet used to
 * count as a use, so backing out still pushed the sticker to the top of "recently used" (8 Dec phone check, defect
 * 14). The sheet reports the chosen app to an [android.content.IntentSender]; only then is the use recorded.
 *
 * Picking an app is as far as Android tells us — a user can still back out inside WhatsApp's own contact list.
 * The receiver is registered in code on the application context and is not exported: it needs no manifest entry
 * or permission, outlives the activity that opened the sheet, and nothing outside this app can call it. It does
 * not outlive the process; a use chosen after the app was killed in the background is simply not counted.
 */
object ShareResults {
    private const val ACTION = "app.stickerdock.action.SHARE_TARGET_CHOSEN"
    private const val EXTRA_STICKER_IDS = "sticker_ids"
    private val registered = AtomicBoolean(false)
    private val requests = AtomicInteger()
    private var pending: PendingIntent? = null

    /**
     * A chooser for [send]. When the user picks an app, each of [stickerIds] is marked used; pass none for shares
     * that are not library stickers (a pack file, a Discover download).
     */
    @Synchronized
    fun chooser(context: Context, send: Intent, title: String, stickerIds: List<String> = emptyList()): Intent {
        val app = context.applicationContext
        val sender = try {
            callback(app, stickerIds)
        } catch (e: RuntimeException) {
            // Sharing matters more than counting: on a phone that refuses the callback the sheet still opens, and
            // the use is counted as the sheet opens, the way it was before.
            val graph = AppGraph.get(app)
            graph.events.record("share", "no share result on this phone: ${e.javaClass.simpleName}")
            stickerIds.forEach { id -> runCatching { graph.library.markUsed(id) } }
            return Intent.createChooser(send, title)
        }
        return Intent.createChooser(send, title, sender.intentSender)
    }

    private fun callback(app: Context, stickerIds: List<String>): PendingIntent {
        if (registered.compareAndSet(false, true)) {
            try {
                ContextCompat.registerReceiver(app, Receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
            } catch (e: RuntimeException) {
                registered.set(false)
                throw e
            }
        }
        // An earlier sheet the user backed out of leaves its callback unused; drop it rather than pile them up.
        pending?.cancel()
        // The system fills in the chosen app, so the PendingIntent must be mutable; naming our own package keeps a
        // mutable one allowed on Android 14+ and keeps the broadcast inside this app.
        val intent = Intent(ACTION).setPackage(app.packageName).putExtra(EXTRA_STICKER_IDS, stickerIds.toTypedArray())
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getBroadcast(app, requests.incrementAndGet(), intent, flags).also { pending = it }
    }

    private object Receiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Absent when the sheet was dismissed; some sheets also send nothing for "Copy" or "Nearby".
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_CHOSEN_COMPONENT, ComponentName::class.java) ?: return
            val ids = intent.getStringArrayExtra(EXTRA_STICKER_IDS).orEmpty()
            val graph = AppGraph.get(context)
            ids.forEach { id -> runCatching { graph.library.markUsed(id) } }
            // Which app was chosen is the user's business; the log only notes that the share went ahead.
            graph.events.record("share", "an app was chosen for ${ids.size} sticker(s)" + if (ids.isEmpty()) "" else "; use recorded")
        }
    }
}
