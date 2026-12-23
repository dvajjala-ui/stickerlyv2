package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.stickerdock.core.LocalDates
import app.stickerdock.sync.CloudBackupInfo
import app.stickerdock.sync.SyncCode
import app.stickerdock.sync.SyncFailure
import app.stickerdock.sync.SyncManager
import app.stickerdock.sync.SyncState
import kotlinx.coroutines.launch

private enum class SyncQuestion { RENEW, STOP_CODE, TURN_OFF, DELETE, BACKUP }

/** Settings, "Sync and backup". Nothing is sent and no account exists until something is turned on here. */
@Composable
fun SyncScreen(app: AppModel, onBack: () -> Unit) {
    val snackbar = LocalSnackbar.current
    Scaffold(topBar = { PaperAppBar("Sync and backup", onBack = onBack) }, snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = ScreenWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                val sync = app.sync
                if (sync == null) EmptyState("Not available here", "This version of the app has no server to sync with. You can still save a backup file in Settings.", "Done" to onBack)
                else SyncContent(sync)
            }
        }
    }
}

@Composable
private fun SyncContent(sync: SyncManager) {
    val state by sync.state.collectAsState()
    val snackbar = LocalSnackbar.current
    // Work goes on when the page is left: a backup or a join must not stop half-way.
    val page = rememberCoroutineScope()
    val scope = LocalAppScope.current ?: page
    var problem by remember { mutableStateOf<String?>(null) }
    var question by remember { mutableStateOf<SyncQuestion?>(null) }
    var toRestore by remember { mutableStateOf<CloudBackupInfo?>(null) }
    var toDelete by remember { mutableStateOf<CloudBackupInfo?>(null) }
    val free = state.busy == null

    fun act(done: String? = null, action: suspend () -> Unit) {
        if (sync.state.value.busy != null) return
        problem = null
        scope.launch {
            try {
                action()
                if (done != null) scope.notify(snackbar, done)
            } catch (failure: SyncFailure) {
                problem = failure.message
            }
        }
    }

    LaunchedEffect(state.on, state.backupOn) {
        if (state.on) try { sync.refreshCloud() } catch (_: SyncFailure) { /* the page works without it; a backup says why */ }
    }

    state.busy?.let {
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text(it, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
    problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }

    if (!state.on) {
        state.notice?.let { PaperCard { Text(it) } }
        SyncOff(free, onTurnOn = { act("Sync is on") { sync.turnOn() } }, onJoin = { code -> act("Your phones now share likes") { sync.join(code) } })
        return
    }

    SectionHeader("Likes", subtitle = "Stickers you like in Discover are the same on all your phones.")
    PaperCard {
        Text(if (state.phones == 1) "Only this phone so far" else "${state.phones} phones share these likes", fontWeight = FontWeight.SemiBold)
        Soft(state.syncedAt?.let { "Last synced ${LocalDates.day(it).label}." } ?: "Not synced yet.")
        OutlinedButton({ act("Likes are up to date") { sync.syncNow() } }, enabled = free) { Text("Sync now") }
    }

    SectionHeader("Sync code", subtitle = "Enter it on another phone to share your likes and backups with it. Anyone with the code can do that, so keep it private.")
    PaperCard { CodeCard(state, free, onNew = { if (state.code == null) act("New code made") { sync.renewCode() } else question = SyncQuestion.RENEW },
        onStop = { question = SyncQuestion.STOP_CODE }) }

    SectionHeader("Cloud backup", subtitle = "A copy of your stickers and packs on StickerDock's server.")
    PaperCard {
        BackupCard(state, free,
            onSwitch = { on -> if (on) question = SyncQuestion.BACKUP else act { sync.setBackup(false) } },
            onBackUp = { act("Backup saved") { sync.backUp() } }, onRestore = { toRestore = it }, onDelete = { toDelete = it })
    }

    SectionHeader("Stop syncing")
    PaperCard {
        TextButton({ question = SyncQuestion.TURN_OFF }, enabled = free) { Text("Turn off sync on this phone") }
        TextButton({ question = SyncQuestion.DELETE }, enabled = free) { Text("Delete my synced data", color = MaterialTheme.colorScheme.error) }
    }

    when (question) {
        SyncQuestion.RENEW -> Ask("Make a new code?", "The old code stops working. Phones that already share your likes stay connected.", "Make new code",
            { question = null }) { act("New code made") { sync.renewCode() } }
        SyncQuestion.STOP_CODE -> Ask("Turn off the code?", "No other phone can join until you make a new one. Phones that already share your likes stay connected.",
            "Turn off code", { question = null }) { act("The code is off") { sync.stopCode() } }
        SyncQuestion.TURN_OFF -> Ask("Turn off sync here?",
            if (state.phones <= 1) "This is the only phone, so the likes and backups on the server are deleted. Everything on this phone stays."
            else "Your other phones keep syncing, and backups stay on the server. Everything on this phone stays.",
            "Turn off", { question = null }) { act("Sync is off") { sync.turnOff() } }
        SyncQuestion.DELETE -> Ask("Delete your synced data?", "This deletes the likes and every backup on the server, and turns sync off on all your phones. " +
            "It cannot be undone. The stickers and likes on your phones stay.", "Delete", { question = null }) { act("Your synced data is deleted") { sync.deleteSyncedData() } }
        SyncQuestion.BACKUP -> Ask("Keep a copy on our server?", "Your stickers, their names and your packs are copied to StickerDock's server. " +
            "The copy is private to your phones, but it is not end-to-end encrypted: StickerDock could technically open it. " +
            "Your private vault is never included.", "Turn on", { question = null }) { act { sync.setBackup(true) } }
        null -> Unit
    }
    toRestore?.let { backup ->
        Ask("Restore this backup?", "Stickers and packs missing from this phone are added. Nothing here is deleted or replaced.", "Restore", { toRestore = null }) {
            act {
                val result = sync.restore(backup.id)
                scope.notify(snackbar, restoredLine(result.stickers, result.packs, result.missing))
            }
        }
    }
    toDelete?.let { backup ->
        Ask("Delete this backup?", "The backup from ${day(backup)} is deleted from the server. It cannot be undone.", "Delete", { toDelete = null }) {
            act("Backup deleted") { sync.deleteBackup(backup.id) }
        }
    }
}

@Composable
private fun SyncOff(free: Boolean, onTurnOn: () -> Unit, onJoin: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    SectionHeader("Share likes between your phones", subtitle = "Sync is off. Nothing leaves this phone until you turn it on.")
    PaperCard {
        Text("Turning it on makes an anonymous account: a random number, with no name, email or phone number. " +
            "You get a code to connect your other phones.")
        Button(onTurnOn, enabled = free) { Text("Turn on sync") }
    }
    PaperCard {
        Text("Already syncing on another phone?", fontWeight = FontWeight.SemiBold)
        Soft("On that phone, open Settings, then Sync and backup, and find the sync code.")
        // Not a password field, so the 25 characters can be checked by eye, and no autocorrect that would change them.
        OutlinedTextField(code, { code = it.take(60) }, Modifier.fillMaxWidth(), enabled = free, label = { Text("Sync code") },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false))
        Button({ onJoin(code) }, enabled = free && code.isNotBlank()) { Text("Join") }
    }
}

@Composable
private fun CodeCard(state: SyncState, free: Boolean, onNew: () -> Unit, onStop: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val code = state.code
    if (code == null) {
        Soft("This phone has no code to show. It was turned off, or renewed on another phone.")
        Button(onNew, enabled = free) { Text("Make a code") }
        return
    }
    Text(SyncCode.show(code), style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        OutlinedButton({ clipboard.setText(AnnotatedString(SyncCode.show(code))) }) { Text("Copy code") }
        TextButton(onNew, enabled = free) { Text("New code") }
        TextButton(onStop, enabled = free) { Text("Turn off code") }
    }
}

@Composable
private fun ColumnScope.BackupCard(state: SyncState, free: Boolean, onSwitch: (Boolean) -> Unit, onBackUp: () -> Unit,
                                   onRestore: (CloudBackupInfo) -> Unit, onDelete: (CloudBackupInfo) -> Unit) {
    val cloud = state.cloud
    Row(Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp).toggleable(state.backupOn, enabled = free, role = Role.Switch, onValueChange = onSwitch),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text("Cloud backup", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Switch(state.backupOn, onCheckedChange = null, enabled = free)
    }
    Soft("It is not end-to-end encrypted. Left out: your private vault, always. Stickers from Discover are saved as a link, so one " +
        "that is taken off Discover cannot come back. If you move a sticker to the vault later, delete your older backups to remove it there too.")
    if (state.backupOn) {
        if (cloud?.enabled == false) Text("Cloud backup is switched off for now. Save a backup file in Settings instead.")
        else Button(onBackUp, enabled = free) { Text("Back up now") }
    }
    if (cloud != null && cloud.used > 0) Soft("Using ${SyncManager.megabytes(cloud.used)} of ${SyncManager.megabytes(cloud.limit)}.")
    cloud?.backups?.forEach { backup ->
        Column(Modifier.fillMaxWidth().padding(top = Spacing.sm)) {
            Text(day(backup), fontWeight = FontWeight.SemiBold)
            Soft("${count(backup.stickers, "sticker")}, ${count(backup.packs, "pack")}, from ${if (backup.mine) "this phone" else "another phone"}")
            Row {
                TextButton({ onRestore(backup) }, enabled = free) { Text("Restore") }
                TextButton({ onDelete(backup) }, enabled = free) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun Soft(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Ask(title: String, body: String, action: String, close: () -> Unit, onYes: () -> Unit) =
    AlertDialog(close, title = { Text(title) }, text = { Text(body) },
        confirmButton = { TextButton({ close(); onYes() }) { Text(action) } },
        dismissButton = { TextButton(close) { Text("Cancel") } })

private fun day(backup: CloudBackupInfo) = LocalDates.day(backup.madeAtMillis).label

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

private fun restoredLine(stickers: Int, packs: Int, missing: Int): String {
    val found = if (stickers == 0 && packs == 0) "Everything in this backup was already here."
        else "Added ${count(stickers, "sticker")} and ${count(packs, "pack")}."
    return if (missing == 0) found else "$found ${count(missing, "sticker")} could not be brought back."
}
