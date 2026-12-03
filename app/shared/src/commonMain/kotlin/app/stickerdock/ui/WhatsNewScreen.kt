package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.stickerdock.core.UpdateEntry
import app.stickerdock.core.WhatsNew

/**
 * A local list of recent updates. It needs no network and no notification permission, so it works when alerts are
 * declined. Opening it marks everything as seen.
 */
@Composable
fun WhatsNewScreen(app: AppModel, onBack: () -> Unit, entries: List<UpdateEntry> = WhatsNew.entries) {
    val prefs = app.host.prefs
    val unread = remember { WhatsNew.unreadCount(prefs.getString(WhatsNew.KEY_SEEN), entries) }
    LaunchedEffect(Unit) { WhatsNew.latestId(entries)?.let { prefs.putString(WhatsNew.KEY_SEEN, it) } }
    Scaffold(topBar = { PaperAppBar("What's new", onBack = onBack) }) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = ScreenWidth).fillMaxSize(),
                contentPadding = PaddingValues(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                item { SectionHeader("Recent updates", subtitle = "Shown here whether or not notifications are on.") }
                if (entries.isEmpty()) item { Text("Nothing new yet.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(entries.withIndex().toList(), key = { it.value.id }) { (index, entry) ->
                    PaperCard(featured = index < unread, spacing = Spacing.xs) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.date, style = MaterialTheme.typography.labelMedium)
                            if (index < unread) Badge("New", MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                        }
                        Text(entry.title, style = MaterialTheme.typography.titleMedium)
                        Text(entry.body, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
