package app.stickerdock.android.create

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Back arrow (48 dp) and the screen's title; the creators had no on-screen way out before (tour §6.9 item 4). */
@Composable
fun CreatorTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** "Leave without saving?" — or, while a sticker is being made, whether to stop making it. */
@Composable
fun LeaveDialog(stopping: Boolean, onStay: () -> Unit, onLeave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(if (stopping) "Stop making this sticker?" else "Leave without saving?") },
        text = { Text(if (stopping) "It isn't saved yet. If you leave now it won't be kept." else "Your sticker won't be kept.") },
        confirmButton = { TextButton(onLeave) { Text(if (stopping) "Stop and leave" else "Discard") } },
        dismissButton = { TextButton(onStay) { Text(if (stopping) "Keep going" else "Keep editing") } },
    )
}
