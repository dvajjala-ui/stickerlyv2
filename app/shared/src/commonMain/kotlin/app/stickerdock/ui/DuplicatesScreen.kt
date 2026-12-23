package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.library.DuplicateGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Near-identical stickers already in the library (imports skip new ones), merged without losing pack places. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuplicatesScreen(app: AppModel, onBack: () -> Unit) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var groups by remember { mutableStateOf<List<DuplicateGroup>?>(null) }
    // Group's suggested keeper id → chosen id. Saved, so the choices made so far survive rotation; the sets
    // themselves are found again.
    var keepers by rememberSaveable { mutableStateOf(emptyMap<String, String>()) }
    var scan by remember { mutableStateOf(0) }
    var working by remember { mutableStateOf(false) }

    LaunchedEffect(scan, app.adultEnabled, app.vaultOpen) {
        groups = withContext(Dispatchers.Default) {
            app.host.backfillHashes() // stickers saved before hashing existed
            library.findDuplicates(includeAdult = app.adultEnabled, vault = app.vaultOpen)
        }
    }

    /** The copy to keep: the user's choice while it is still one of the set, else the suggested one. */
    fun keeperOf(group: DuplicateGroup): String {
        val chosen = keepers[group.keeper.id]
        return if (chosen != null && group.others.any { it.id == chosen }) chosen else group.keeper.id
    }

    fun merge(targets: List<DuplicateGroup>) {
        if (working) return
        working = true
        val plan = targets.map { group ->
            val keep = keeperOf(group)
            keep to (listOf(group.keeper) + group.others).map { it.id }.filter { it != keep }
        }
        scope.launch {
            val results = withContext(Dispatchers.Default) { plan.map { (keep, copies) -> library.mergeDuplicates(keep, copies) } }
            working = false
            keepers = emptyMap()
            scan++
            val removed = results.sumOf { it.removed.size }
            val thin = results.flatMap { it.thinPacks }.toSet().size
            scope.notify(snackbar, "Merged $removed cop${if (removed == 1) "y" else "ies"}" +
                if (thin > 0) " · $thin ${if (thin == 1) "pack" else "packs"} now have under 3 stickers, so WhatsApp ${if (app.host.whatsAppFollowsEdits) "hides them" else "won't take them"}" else "") {
                scope.launch { withContext(Dispatchers.Default) { results.asReversed().forEach(library::undoMerge) }; scan++ }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("Duplicates") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }) },
    ) { inner ->
        val list = groups
        when {
            list == null -> Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingState("Comparing your stickers…")
            }
            list.isEmpty() -> Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState("No duplicates", "Every sticker here is unique. Imports skip near-identical copies automatically.",
                    "Done" to onBack, "Check again" to { groups = null; scan += 1 })
            }
            else -> LazyColumn(Modifier.padding(inner).fillMaxSize(), contentPadding = PaddingValues(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text("${list.size} ${if (list.size == 1) "set" else "sets"} to review · ${list.sumOf { it.others.size }} extra copies",
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Merging keeps the highlighted sticker. Tap another to keep that one instead. It takes the " +
                            "copies' places in your packs${if (app.host.whatsAppFollowsEdits) " (WhatsApp updates by itself)" else ""}, their favourite and their words." +
                            if (app.host.whatsAppFollowsEdits) "" else " Add a changed pack to WhatsApp again to update its copy.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button({ merge(list) }, enabled = !working) { Text("Merge all") }
                    }
                }
                itemsIndexed(list, key = { _, g -> g.keeper.id }) { _, group ->
                    val members = listOf(group.keeper) + group.others
                    val keep = keeperOf(group)
                    PaperCard(spacing = Spacing.sm) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(members, key = { it.id }) { item ->
                                StickerTile(app.model(item), spokenName(app, item), Modifier.size(84.dp), selected = item.id == keep,
                                    favorite = item.favorite, animated = item.kind == StickerKind.ANIMATED,
                                    onClick = { keepers = keepers + (group.keeper.id to item.id) })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${members.size} copies of “${members.first { it.id == keep }.title}”",
                                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton({ merge(listOf(group)) }, enabled = !working) { Text("Merge") }
                        }
                    }
                }
            }
        }
    }
}
