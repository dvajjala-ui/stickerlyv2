package app.stickerdock.android.dual

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.stickerdock.android.MainActivity
import app.stickerdock.host.DualSetupState
import app.stickerdock.host.DualSetupStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps StickerDock running while the person is in Settings during the Dual Messenger setup, and shows the
 * notification they type the pairing code into. Settings closes its pairing-code dialog when you leave it, so the
 * code is typed straight into the notification while Settings stays open.
 *
 * A short foreground service (Android 14+: type shortService, about 3 minutes at most) is enough for a one-time setup and
 * needs no special permission. Not exported; its code-entry intent names this service explicitly.
 */
class DualSetupService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(DualSetupRunner.state.value), type)
        scope.launch {
            DualSetupRunner.state.collect { state ->
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(state))
                if (state.step == DualSetupStep.DONE || state.step == DualSetupStep.FAILED || state.step == DualSetupStep.IDLE) {
                    // The last word stays in the shade (DONE / FAILED); a cancel takes it away.
                    ServiceCompat.stopForeground(this@DualSetupService,
                        if (state.step == DualSetupStep.IDLE) ServiceCompat.STOP_FOREGROUND_REMOVE else ServiceCompat.STOP_FOREGROUND_DETACH)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CODE -> DualSetupRunner.submit(this, RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_CODE)?.toString())
            ACTION_CANCEL -> DualSetupRunner.cancel()
        }
        return START_NOT_STICKY
    }

    // Android 14 calls the one-argument form, 15 and later the two-argument one.
    @Deprecated("Android 14 only")
    override fun onTimeout(startId: Int) = timeUp()
    override fun onTimeout(startId: Int, fgsType: Int) = timeUp()

    private fun timeUp() {
        DualSetupRunner.timeUp()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        // Left without an ending (killed, timed out): stop listening so nothing waits for a code no one will type.
        if (!DualSetupRunner.state.value.let { it.step == DualSetupStep.DONE || it.step == DualSetupStep.FAILED || it.busy }) {
            DualSetupRunner.cancel()
        }
        super.onDestroy()
    }

    private fun notification(state: DualSetupState) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_popup_sync)
        .setContentTitle(title(state.step))
        .setContentText(state.message ?: text(state.step))
        .setStyle(NotificationCompat.BigTextStyle().bigText(state.message ?: text(state.step)))
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        .setOnlyAlertOnce(state.step != DualSetupStep.READY_FOR_CODE)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setOngoing(state.step != DualSetupStep.DONE && state.step != DualSetupStep.FAILED)
        .apply {
            if (state.step == DualSetupStep.READY_FOR_CODE || state.step == DualSetupStep.WAITING_FOR_CODE_SCREEN) {
                if (state.step == DualSetupStep.READY_FOR_CODE) addAction(codeAction())
                addAction(0, "Cancel", service(ACTION_CANCEL, 2, mutable = false))
            }
        }
        .build()

    private fun codeAction(): NotificationCompat.Action {
        val input = RemoteInput.Builder(KEY_CODE).setLabel("6-digit pairing code").build()
        // RemoteInput fills the typed code into this intent, so it must be mutable; it names this service explicitly.
        return NotificationCompat.Action.Builder(0, "Enter code", service(ACTION_CODE, 1, mutable = true))
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
    }

    private fun service(action: String, request: Int, mutable: Boolean): PendingIntent {
        val mutability = when {
            !mutable -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= 31 -> PendingIntent.FLAG_MUTABLE
            else -> 0
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or mutability
        return PendingIntent.getService(this, request, Intent(this, DualSetupService::class.java).setAction(action), flags)
    }

    private fun title(step: DualSetupStep) = when (step) {
        DualSetupStep.DONE -> "Second WhatsApp is set up"
        DualSetupStep.FAILED -> "Second WhatsApp setup stopped"
        else -> "Setting up your second WhatsApp"
    }

    private fun text(step: DualSetupStep) = when (step) {
        DualSetupStep.WAITING_FOR_CODE_SCREEN -> "In Wireless debugging, tap “Pair device with pairing code”."
        DualSetupStep.READY_FOR_CODE -> "Tap Enter code and type the 6 digits from the pairing screen. Keep that screen open."
        DualSetupStep.PAIRING -> "Pairing…"
        DualSetupStep.CONNECTING -> "Connecting…"
        DualSetupStep.RUNNING -> "Setting up…"
        DualSetupStep.DONE -> "You can turn Wireless debugging off now."
        DualSetupStep.FAILED -> "Open StickerDock to try again."
        DualSetupStep.IDLE -> ""
    }

    companion object {
        private const val CHANNEL = "dual_setup"
        private const val NOTIFICATION_ID = 4107
        private const val KEY_CODE = "pairing_code"
        private const val ACTION_CODE = "app.stickerdock.dual.SETUP_CODE"
        private const val ACTION_CANCEL = "app.stickerdock.dual.SETUP_CANCEL"

        /**
         * Starts the setup from the app while it is in the foreground (so the service may start). The runner starts
         * listening first, so the service never sees an idle state and stops before it began.
         */
        fun start(context: Context, cloneUser: Int) {
            DualSetupRunner.listen(context, cloneUser)
            ContextCompat.startForegroundService(context, Intent(context, DualSetupService::class.java))
        }

        private fun channel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Second WhatsApp setup", NotificationManager.IMPORTANCE_HIGH))
        }
    }
}
