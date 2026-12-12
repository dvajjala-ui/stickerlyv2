package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.discover.RemoteSticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The last tab (owner, 11 Dec, TODO 26): the WhatsApp tab became a Profile that *is* the library. A compact header
 * with the anonymous identity, the counts of packs, stickers and likes, and a WhatsApp and a Settings pill sits over
 * the whole of [LibraryScreen] (My stickers, My packs and Liked all already live there). The header is deliberately
 * short so the library keeps its height. Mine folded in (owner decision): no separate Mine tab, so the nav is
 * Home · Discover · (+) · Profile, and the WhatsApp tab's jobs moved to the WhatsApp pill (a pushed WhatsAppRoute).
 */
@Composable
internal fun ProfileScreen(
    app: AppModel,
    modifier: Modifier,
    onOpenPack: (String) -> Unit,
    scope: CoroutineScope,
    packsRequest: Int,
    onOpenRemoteSticker: (RemoteSticker) -> Unit,
    onOpenWhatsApp: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        ProfileHeader(app, onOpenWhatsApp, onOpenSettings)
        LibraryScreen(
            app, Modifier.weight(1f), onOpenPack, scope, packsRequest,
            onOpenRemoteSticker = onOpenRemoteSticker,
        )
    }
}

@Composable
private fun ProfileHeader(app: AppModel, onOpenWhatsApp: () -> Unit, onOpenSettings: () -> Unit) {
    val sd = MaterialTheme.sd
    val colors = MaterialTheme.colorScheme
    val includeAdult = app.adultEnabled
    val packs by remember(includeAdult) { app.library.packsFlow(includeAdult) }.collectAsState(emptyList())
    val likedIds by remember(includeAdult) { app.library.likedDiscoverIdsFlow(includeAdult) }.collectAsState(null)
    // counts() is a cheap COUNT query, not a flow; recompute when packs or likes change so the number keeps up.
    val stickerCount by produceState(0L, packs.size, likedIds) {
        value = withContext(Dispatchers.Default) { runCatching { app.library.counts().values.sum() }.getOrDefault(0L) }
    }
    val whatsApp by app.host.whatsApp.collectAsState()
    val readyCount = whatsApp.targets.count { it.ready }

    Column(
        Modifier.fillMaxWidth().background(colors.surface)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(sd.volt), contentAlignment = Alignment.Center) {
                Text("🙂", style = MaterialTheme.typography.titleLarge)
            }
            Column(Modifier.weight(1f)) {
                Text("You", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    countsLine(packs.size, stickerCount, likedIds?.size ?: 0),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            HeaderPill("WhatsApp", whatsAppStatus(readyCount, whatsApp.targets.size), DockIcons.Chat,
                Modifier.weight(1f), onOpenWhatsApp)
            HeaderPill("Settings", "Theme, backup, 18+", DockIcons.Settings, Modifier.weight(1f), onOpenSettings)
        }
    }
}

private fun countsLine(packs: Int, stickers: Long, likes: Int): String =
    listOf(plural(packs.toLong(), "pack"), plural(stickers, "sticker"), plural(likes.toLong(), "like"))
        .joinToString(" · ")

private fun plural(n: Long, word: String): String = "$n $word" + if (n == 1L) "" else "s"

private fun whatsAppStatus(ready: Int, total: Int): String = when {
    total == 0 -> "No WhatsApp found"
    ready == 0 -> "Tap to set up"
    ready == total -> if (total == 1) "Ready" else "All $total ready"
    else -> "$ready of $total ready"
}

@Composable
private fun HeaderPill(title: String, subtitle: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clip(RoundedCornerShape(Radius.md)).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.onSurface)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
