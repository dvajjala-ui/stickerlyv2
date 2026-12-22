package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Profile tab (owner, 12 Dec, TODO 26): a Sticker.ly-shaped identity page — a tinted cover band with a tappable
 * avatar (opens a photo picker), an editable display name and photo (Edit profile: change or remove the photo), counts of packs / stickers / likes
 * (tap through to that view in Mine), a row of icon tabs into Packs / Liked / the private Vault (Sticker.ly-style),
 * then rows into WhatsApp, Find a reply and Settings. This local profile stays offline. The optional creator
 * submission entry has a separate online identity. The library lives on the Mine tab. The 18+ switch and the
 * Settings gear sit on this tab's top bar (set in HomeScreen), not on the other tabs.
 */
@Composable
internal fun ProfileScreen(
    app: AppModel,
    modifier: Modifier,
    onOpenWhatsApp: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenMineView: (MineView) -> Unit,
    onOpenVault: () -> Unit,
    onFindReply: () -> Unit,
    creatorPanel: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val sd = MaterialTheme.sd
    val includeAdult = app.adultEnabled
    val packs by remember(includeAdult) { app.library.packsFlow(includeAdult) }.collectAsState(emptyList())
    val likedIds by remember(includeAdult) { app.library.likedDiscoverIdsFlow(includeAdult) }.collectAsState(null)
    val stickerCount by produceState(0L, packs.size, likedIds) {
        value = withContext(Dispatchers.Default) { runCatching { app.library.counts().values.sum() }.getOrDefault(0L) }
    }
    val whatsApp by app.host.whatsApp.collectAsState()
    val readyCount = whatsApp.targets.count { it.ready }
    var editingName by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // Cover banner with the avatar overhanging its bottom edge and the name centred below, Sticker.ly-style.
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(104.dp)
                .background(Brush.verticalGradient(listOf(sd.volt.copy(alpha = 0.30f), colors.background))))
            Column(
                Modifier.fillMaxWidth().padding(top = 60.dp)
                    .padding(horizontal = Spacing.lg).padding(bottom = Spacing.md),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                Avatar(app, size = 92.dp)
                Text(app.displayName, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Just you, on this phone", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                OutlinedButton(onClick = { editingName = true }) { Text("Edit profile") }
            }
        }

        // Counts — each taps through to the matching view in Mine.
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Stat(packs.size.toString(), "Packs", Modifier.weight(1f)) { onOpenMineView(MineView.PACKS) }
            Stat(stickerCount.toString(), "Stickers", Modifier.weight(1f)) { onOpenMineView(MineView.STICKERS) }
            Stat((likedIds?.size ?: 0).toString(), "Likes", Modifier.weight(1f)) { onOpenMineView(MineView.LIKED) }
        }

        // Sticker.ly-style quick tabs into the library's three faces: packs, your likes, the private vault.
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            TabTile("Packs", DockIcons.Library, Modifier.weight(1f)) { onOpenMineView(MineView.PACKS) }
            TabTile("Liked", DockIcons.Heart, Modifier.weight(1f)) { onOpenMineView(MineView.LIKED) }
            TabTile("Sent", DockIcons.Clock, Modifier.weight(1f)) { onOpenMineView(MineView.SENT) }
            TabTile("Vault", DockIcons.Lock, Modifier.weight(1f), onClick = onOpenVault)
        }

        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            ProfileRow("WhatsApp", whatsAppStatus(readyCount, whatsApp.targets.size), DockIcons.Chat, onOpenWhatsApp)
            ProfileRow(HomeText.REPLY_TITLE, "Find a sticker from a message or screenshot", DockIcons.Sparkle, onFindReply)
            ProfileRow("Settings", "Theme, backup, 18+", DockIcons.Settings, onOpenSettings)
            creatorPanel?.invoke()
        }
    }

    if (editingName) EditProfileDialog(app, onDismiss = { editingName = false })
}

/** Circular avatar: the chosen photo, or the name's first letter on volt. Tapping it (or the camera badge) picks one. */
@Composable
private fun Avatar(app: AppModel, size: Dp) {
    val sd = MaterialTheme.sd
    val colors = MaterialTheme.colorScheme
    val avatar by app.host.avatar.collectAsState()
    Box(Modifier.size(size).semantics(mergeDescendants = true) { contentDescription = "Change profile photo" }
        .clickable(role = Role.Button) { app.host.pickAvatar() }) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(sd.volt), contentAlignment = Alignment.Center) {
            val path = avatar
            if (path != null) {
                AsyncImage(localModel(path), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(app.displayName.trim().take(1).uppercase().ifBlank { "Y" },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = sd.onVolt)
            }
        }
        Box(Modifier.align(Alignment.BottomEnd).size(24.dp).clip(CircleShape).background(colors.surface)
            .padding(4.dp), contentAlignment = Alignment.Center) {
            Icon(DockIcons.Picture, null, Modifier.fillMaxSize(), tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(Radius.md)).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = "$value $label" }
            .padding(vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

/** A square icon tab (Sticker.ly's profile tabs): an icon over a label, opening one face of the library. */
@Composable
private fun TabTile(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(Radius.md)).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}
            .padding(vertical = Spacing.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = colors.onSurface)
        Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ProfileRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) {}
            .padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(Radius.sm)).background(colors.surfaceContainerLowest),
            contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = colors.onSurface) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(DockIcons.ChevronRight, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
    }
}

/** Edit profile (Sticker.ly's Edit Profile): the display name, and change or remove the photo. */
@Composable
private fun EditProfileDialog(app: AppModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(app.displayName) }
    val avatar by app.host.avatar.collectAsState()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(text, { text = it.take(24) }, singleLine = true, label = { Text("Name") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done))
                TextButton({ app.host.pickAvatar(); onDismiss() }) { Text(if (avatar == null) "Add photo" else "Change photo") }
                if (avatar != null) TextButton({ app.host.removeAvatar() }) { Text("Remove photo") }
            }
        },
        confirmButton = { TextButton({ app.setName(text); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

private fun whatsAppStatus(ready: Int, total: Int): String = when {
    total == 0 -> "No WhatsApp found"
    ready == 0 -> "Tap to set up"
    ready == total -> if (total == 1) "Ready" else "All $total ready"
    else -> "$ready of $total ready"
}
