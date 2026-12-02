package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    app: AppModel,
    onBack: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenWhatsApp: () -> Unit,
    onOpenVault: () -> Unit,
) {
    val host = app.host
    var askAge by remember { mutableStateOf(false) }
    var askVault by remember { mutableStateOf(false) }
    var askVaultBackup by remember { mutableStateOf(false) }
    var diagnostics by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    Scaffold(topBar = { PaperAppBar("Settings", onBack = onBack) }) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = ScreenWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
            ) {
                SettingsPanel("Your library", featured = true) {
                    Text("Keep a ZIP copy of your stickers and packs. The private vault stays on this phone.",
                        color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(host::exportBackup) { Text("Export backup", color = MaterialTheme.colorScheme.onPrimaryContainer) }
                        TextButton(host::importArchives) { Text("Restore backup", color = MaterialTheme.colorScheme.onPrimaryContainer) }
                        // Opt-in only, and only offered while the vault is open (review A4).
                        if (host.canExportVault && app.vaultOpen) TextButton({ askVaultBackup = true }) {
                            Text("Export with private vault", color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
                SettingsPanel("Privacy") {
                    SettingRow("18+ stickers", "Show adult humour in Discover and your library.", app.adultEnabled) { on ->
                        if (on) askAge = true else app.setAdult(false)
                    }
                    HorizontalDivider()
                    SettingRow("Private vault", "Keep sensitive stickers in a separate library on this phone.", app.vaultOpen) { on ->
                        if (on) askVault = true else app.vaultOpen = false
                    }
                }
                SettingsPanel("WhatsApp and keyboard") {
                    Text("Choose where your packs go, or set up the keyboard to use stickers from a chat.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onOpenWhatsApp) { Text("WhatsApp setup") }
                        TextButton(host::openKeyboardSettings) { Text("Keyboard settings") }
                        TextButton(host::openKeyboardTest) { Text("Test field") }
                    }
                }
                SettingsPanel("Motion") {
                    SettingRow("Reduce motion", "Show a still image when a pack is saved.", app.reduceMotion, app::setReducedMotion)
                }
                SettingsPanel("Library tools") {
                    Text("Merge copies of the same sticker and keep their pack places.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onOpenDuplicates) { Text("Find duplicates") }
                    if (host.canAutoTag) {
                        HorizontalDivider()
                        AutoTagRow(app)
                    }
                }
                SettingsPanel("Advanced") {
                    Text("Technical details for troubleshooting — detected WhatsApp installs, profiles, keyboard and recent events.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton({ diagnostics = host.diagnostics() }) { Text("Show diagnostics") }
                }
                Text("StickerDock ${host.appVersion}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (askAge) AgeGateDialog(onConfirm = { app.setAdult(true); askAge = false }, onDismiss = { askAge = false })
    if (askVault) AlertDialog({ askVault = false }, title = { Text("Open private vault?") },
        text = { Text("Vault stickers can be explicit — they're yours, stay on this phone, and are never shared or synced.") },
        confirmButton = { TextButton({ app.vaultOpen = true; askVault = false; onOpenVault() }) { Text("Open vault") } },
        dismissButton = { TextButton({ askVault = false }) { Text("Cancel") } })
    if (askVaultBackup) AlertDialog({ askVaultBackup = false }, title = { Text("Include the private vault?") },
        text = {
            Text("This backup will also hold your vault stickers, so you can move them to a new phone. Anyone who " +
                "gets the file can open them. Keep it somewhere private.")
        },
        confirmButton = { TextButton({ askVaultBackup = false; host.exportBackupWithVault() }) { Text("Export with vault") } },
        dismissButton = { TextButton({ askVaultBackup = false }) { Text("Cancel") } })
    diagnostics?.let { text ->
        AlertDialog({ diagnostics = null }, title = { Text("Diagnostics") },
            text = { Text(text, Modifier.verticalScroll(rememberScrollState()), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) },
            confirmButton = { TextButton({ clipboard.setText(AnnotatedString(text)); diagnostics = null }) { Text("Copy") } },
            dismissButton = { TextButton({ diagnostics = null }) { Text("Close") } })
    }
}

@Composable
private fun SettingsPanel(title: String, featured: Boolean = false, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = if (featured) colors.primaryContainer else colors.surfaceContainerLow),
    ) {
        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge,
                color = if (featured) colors.onPrimaryContainer else colors.onSurface)
            content()
        }
    }
}

/** Progress of on-device reading of words on stickers (search for stickers that arrived without any). */
@Composable
private fun AutoTagRow(app: AppModel) {
    var progress by remember { mutableStateOf(app.library.autoTagProgress()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(3_000)
            progress = withContext(Dispatchers.Default) { app.library.autoTagProgress() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Words on stickers", fontWeight = FontWeight.SemiBold)
        Text(
            if (progress.remaining == 0) "Read on all ${progress.total} stickers, so search finds them by their text."
            else "Read on ${progress.done} of ${progress.total}. The phone reads the rest in the background (on device, " +
                "nothing is uploaded), so search can find stickers by the words printed on them.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (progress.remaining > 0) TextButton(app.host::startAutoTagging) { Text("Read now") }
    }
}

@Composable
private fun SettingRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onCheckedChange = null)
    }
}
