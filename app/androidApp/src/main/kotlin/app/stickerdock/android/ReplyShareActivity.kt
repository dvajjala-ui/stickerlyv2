package app.stickerdock.android

import android.app.Activity
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import app.stickerdock.android.dual.Dual
import app.stickerdock.core.TelegramLinks
import app.stickerdock.host.ReplyShare

/** The Android Sharesheet destination for chat content. MainActivity keeps the standard import target. */
class ReplyShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !Dual.isCompanion(this)) {
            forward(intent)
        }
        finish()
    }

    private fun forward(incoming: Intent) {
        if (incoming.action != Intent.ACTION_SEND) return
        val mime = incoming.type.orEmpty()
        val target = Intent(this, MainActivity::class.java).setAction(ACTION_REPLY_SHARE)
        val clipItem = incoming.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)
        when {
            mime == "text/plain" -> {
                val text = (incoming.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: clipItem?.text)
                    ?.toString()?.trim()
                    // A Telegram pack link may stand after a long text; the app needs only the link.
                    ?.let { all -> TelegramLinks.find(all)?.let { "https://t.me/addstickers/$it" } ?: all }
                    ?.take(ReplyShare.MESSAGE_LIMIT)?.takeIf { it.isNotBlank() } ?: return
                target.setType(mime).putExtra(Intent.EXTRA_TEXT, text)
            }
            mime.startsWith("image/") -> {
                val uri = IntentCompat.getParcelableExtra(incoming, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: clipItem?.uri ?: incoming.data ?: return
                if (uri.scheme != ContentResolver.SCHEME_CONTENT) return
                target.setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            else -> return
        }
        try {
            startActivity(target)
        } catch (_: SecurityException) {
            // Some providers are readable without granting URI permissions. The reply screen handles unreadable URIs.
            if (target.data == null) return
            target.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(target)
        }
    }

    companion object {
        internal const val ACTION_REPLY_SHARE = "app.stickerdock.action.REPLY_SHARE"
    }
}
