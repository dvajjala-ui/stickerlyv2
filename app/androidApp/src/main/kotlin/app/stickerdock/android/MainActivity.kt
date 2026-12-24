package app.stickerdock.android

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.core.content.IntentCompat
import app.stickerdock.android.creator.AndroidCreatorPhone
import app.stickerdock.android.dual.CompanionScreen
import app.stickerdock.android.dual.Dual
import app.stickerdock.android.imports.ImportWorker
import app.stickerdock.android.imports.isSharedArchive
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.creator.CreatorClient
import app.stickerdock.creator.CreatorPanel
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.host.ReplyShare
import app.stickerdock.ui.StickerDockRoot

class MainActivity : ComponentActivity() {
    private lateinit var host: AndroidHost
    private var creatorClient: CreatorClient? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = AppGraph.get(this)
        host = AndroidHost(this, graph)
        if (savedInstanceState == null) {
            handleIncoming(intent)
            // Pick up stickers whose words haven't been read yet (older imports, or a pass that was cut short).
            app.stickerdock.android.tags.AutoTagWorker.enqueue(this)
        }
        val discover = DiscoverClient.create(BuildConfig.DISCOVER_URL, BuildConfig.DISCOVER_ANON_KEY)
        val companion = Dual.isCompanion(this)
        val creator = if (companion) null else CreatorClient.create(BuildConfig.DISCOVER_URL, BuildConfig.DISCOVER_ANON_KEY)
        creatorClient = creator
        val creatorPhone = AndroidCreatorPhone(this)
        val creatorPanel: (@Composable () -> Unit)? = if (creator == null) null else { { CreatorPanel(creator, creatorPhone) } }
        setContent {
            if (companion) CompanionScreen(host)
            else StickerDockRoot(host, graph.library, discover, creatorPanel = creatorPanel, sync = graph.sync)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        creatorClient?.close()
    }

    override fun onResume() {
        super.onResume()
        host.refreshWhatsApp()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    private fun handleIncoming(intent: Intent?) {
        if (intent?.action == ReplyShareActivity.ACTION_REPLY_SHARE) {
            // The activity's current intent should not retain the shared chat text or screenshot.
            setIntent(Intent(this, MainActivity::class.java))
            if (Dual.isCompanion(this)) return
            val type = intent.type.orEmpty()
            val input = when {
                type == "text/plain" -> intent.getStringExtra(Intent.EXTRA_TEXT)?.take(ReplyShare.MESSAGE_LIMIT)
                    ?.takeIf { it.isNotBlank() }?.let { ReplyShare.Text(it) }
                type.startsWith("image/") -> intent.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
                    ?.let { ReplyShare.Screenshot(it.toString()) }
                else -> null
            }
            input?.let(host::openReply)
            return
        }
        DeepLinkInbox.post(intent?.dataString)
        handleShare(intent)
    }

    /** Images, ZIPs and .wastickers shared or opened from other apps. */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            Intent.ACTION_VIEW -> listOfNotNull(intent.data?.takeIf { it.scheme == "content" || it.scheme == "file" })
            else -> emptyList()
        }
        if (uris.isEmpty()) return
        val (archives, images) = uris.partition { uri ->
            isSharedArchive(uri.lastPathSegment, contentResolver.getType(uri), intent.type)
        }
        if (archives.isNotEmpty()) ImportWorker.archives(this, archives)
        if (images.isNotEmpty()) ImportWorker.shared(this, images)
        host.showMessage("Adding ${uris.size} item(s) to your library")
    }
}
