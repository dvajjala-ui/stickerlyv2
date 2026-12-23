package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.stickerdock.core.LocalDates
import app.stickerdock.library.PackHistory
import app.stickerdock.library.PackVersion
import app.stickerdock.library.StickerItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What each pack held when it went to WhatsApp and after later changes, by month. Kept on this phone. */
@Composable
fun PackHistoryScreen(app: AppModel, onBack: () -> Unit, onOpenPack: (String) -> Unit) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val versions by remember(library, app.adultEnabled) { library.packHistoryFlow(app.adultEnabled) }.collectAsState(null)
    Scaffold(topBar = { PaperAppBar("Pack history", onBack = onBack) }, snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            val list = versions
            when {
                list == null -> LoadingState()
                list.isEmpty() -> EmptyState("No pack history yet",
                    "When you add a pack to WhatsApp, or change it after that, how it looked is kept here so you can bring it back.", "Done" to onBack)
                else -> LazyColumn(Modifier.widthIn(max = ScreenWidth).fillMaxSize(), contentPadding = PaddingValues(Spacing.lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    PackHistory.months(list).forEach { month ->
                        item(key = month.title) { SectionHeader(month.title) }
                        items(month.versions, key = { it.id }) { version ->
                            VersionCard(app, version, onRestore = {
                                scope.launch {
                                    val restored = withContext(Dispatchers.Default) { library.restoreVersion(version.id) }
                                    if (restored == null) scope.notify(snackbar, "None of these stickers are on this phone any more")
                                    else scope.notifyAction(snackbar, "Restored as a new pack" +
                                        if (restored.missing > 0) ". ${stickers(restored.missing)} could not be brought back" else "", "Open") { onOpenPack(restored.packId) }
                                }
                            })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VersionCard(app: AppModel, version: PackVersion, onRestore: () -> Unit) {
    val items by produceState(emptyList<StickerItem>(), version.id) {
        value = withContext(Dispatchers.Default) { app.library.versionStickers(version) }
    }
    PaperCard(spacing = Spacing.sm) {
        Text(version.name, style = MaterialTheme.typography.titleMedium)
        Text("${if (version.sent) "Sent to WhatsApp" else "Changed"} on ${LocalDates.day(version.madeAt).label}, ${stickers(version.stickerShas.size)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            items.take(5).forEach { item ->
                AsyncImage(app.model(item), spokenName(app, item), Modifier.size(56.dp))
            }
        }
        Row {
            TextButton(onRestore) { Text("Restore as a new pack") }
            if (items.isNotEmpty()) TextButton({ app.host.shareStickers(items.map { it.id }) }) { Text("Share") }
        }
    }
}

private fun stickers(n: Int) = if (n == 1) "1 sticker" else "$n stickers"
