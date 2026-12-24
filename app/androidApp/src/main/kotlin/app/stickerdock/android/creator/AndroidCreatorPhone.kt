package app.stickerdock.android.creator

import android.content.ContentResolver
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import app.stickerdock.core.StickerRules
import app.stickerdock.creator.CreatorClient
import app.stickerdock.creator.CreatorFailure
import app.stickerdock.creator.CreatorMemory
import app.stickerdock.creator.CreatorPhone
import app.stickerdock.creator.CreatorSession
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AndroidCreatorPhone(private val context: Context) : CreatorPhone {
    override val memory: CreatorMemory = AndroidCreatorMemory(context)

    @Composable
    override fun rememberPicker(picked: ((suspend () -> ByteArray)?) -> Unit): () -> Unit {
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            picked(uri?.let { { withContext(Dispatchers.IO) { readCreatorSticker(context.contentResolver, it) } } })
        }
        return { picker.launch("image/webp") }
    }
}

/** Never backed up: data_extraction_rules.xml. */
private class AndroidCreatorMemory(context: Context) : CreatorMemory {
    private val prefs = context.getSharedPreferences("creator", Context.MODE_PRIVATE)
    override val keepsake: String? get() = prefs.getString("keepsake", null)
    override val name: String? get() = prefs.getString("name", null)?.takeIf { keepsake != null }

    override fun save(session: CreatorSession, name: String?) {
        val kept = session.keepsake() ?: return
        prefs.edit().putString("keepsake", kept).putString("name", name).commit()
    }

    override fun clear() { prefs.edit().clear().commit() }
}

private fun readCreatorSticker(resolver: ContentResolver, uri: Uri): ByteArray {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw CreatorFailure("Choose a WebP sticker from your files.")
    val input = resolver.openInputStream(uri) ?: throw CreatorFailure("Could not open the selected sticker.")
    val out = ByteArrayOutputStream()
    input.use {
        val buffer = ByteArray(8192)
        while (true) {
            val count = it.read(buffer)
            if (count == -1) break
            if (out.size() + count > StickerRules.STATIC_MAX_BYTES) throw CreatorFailure(CreatorClient.TOO_BIG)
            out.write(buffer, 0, count)
        }
    }
    return CreatorClient.checkedSticker(out.toByteArray()) { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { it.recycle(); true } ?: false
    }
}
