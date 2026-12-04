package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stickerdock.core.AutoTags
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.library.StickerSort
import kotlinx.coroutines.CoroutineScope

private enum class LibraryMode { STICKERS, PACKS }
private const val PAGE = 300
private const val KEY_SORT = "library_sort"
private enum class KindFilter(val label: String) { ALL("All"), FAVORITES("★ Saved"), STATIC("Still"), ANIMATED("Moving") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(app: AppModel, modifier: Modifier, onOpenPack: (String) -> Unit, scope: CoroutineScope, packsRequest: Int = 0) {
    val library = app.library
    val host = app.host
    val snackbar = LocalSnackbar.current
    var mode by rememberSaveable { mutableStateOf(LibraryMode.STICKERS) }
    var handledPacksRequest by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var kindFilter by rememberSaveable { mutableStateOf(KindFilter.ALL) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var detail by remember { mutableStateOf<StickerItem?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var addToPack by remember { mutableStateOf<List<String>?>(null) }
    val progress by host.importProgress.collectAsState()
    val whatsApp by host.whatsApp.collectAsState()
    var dismissedImport by remember { mutableStateOf<String?>(null) }

    var sort by remember { mutableStateOf(StickerSort.entries.firstOrNull { it.name == host.prefs.getString(KEY_SORT) } ?: StickerSort.NEWEST) }
    var sortMenu by remember { mutableStateOf(false) }
    LaunchedEffect(packsRequest) {
        if (packsRequest != handledPacksRequest) {
            mode = LibraryMode.PACKS
            query = ""
            app.vaultOpen = false
            handledPacksRequest = packsRequest
        }
    }

    // Infinite scroll: the query limit grows by a page when the grid nears its end.
    var pages by remember(query, kindFilter, sort, app.adultEnabled, app.vaultOpen) { mutableStateOf(1) }
    val filter = StickerFilter(
        query = query,
        kind = when (kindFilter) { KindFilter.STATIC -> StickerKind.STATIC; KindFilter.ANIMATED -> StickerKind.ANIMATED; else -> null },
        favoritesOnly = kindFilter == KindFilter.FAVORITES,
        includeAdult = app.adultEnabled || app.vaultOpen,
        vault = app.vaultOpen,
        limit = PAGE * pages,
        sort = sort,
    )
    val stickers by remember(filter) { library.stickersFlow(filter) }.collectAsState(emptyList())
    val gridState = rememberLazyGridState()
    LaunchedEffect(gridState, stickers.size, pages) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (stickers.size >= PAGE * pages && last >= stickers.size - 40) pages++
        }
    }
    val packs by remember(app.adultEnabled, app.vaultOpen) {
        library.packsFlow(app.adultEnabled || app.vaultOpen, app.vaultOpen)
    }.collectAsState(emptyList())
    val visiblePacks = if (query.isBlank()) packs else packs.filter { it.name.contains(query, ignoreCase = true) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (selection.isNotEmpty()) BottomAppBar {
                IconButton({ selection = emptySet() }) { Icon(Icons.Filled.Clear, "Clear selection") }
                Text("${selection.size} selected", Modifier.weight(1f), fontWeight = FontWeight.SemiBold, maxLines = 1)
                TextButton({ addToPack = selection.toList() }) { Text("Add to pack") }
                IconButton({
                    val ids = selection.toList()
                    library.deleteStickers(ids)
                    selection = emptySet()
                    scope.notify(snackbar, "Deleted ${ids.size} ${stickerWord(ids.size)}") { library.undoDelete(ids) }
                }) { Icon(Icons.Filled.Delete, "Delete") }
                val selected = remember(selection) { selection.mapNotNull(library::sticker) }
                StickerMoreMenu(app, selected, scope, withFavorite = true, menuLabel = "More actions", onDone = { selection = emptySet() })
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SearchPill(query, { query = it }, if (mode == LibraryMode.PACKS) "Search your packs" else "Search stickers, moods, words",
                Modifier.padding(horizontal = Spacing.lg))
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                PillTabs(LibraryMode.entries, mode, { if (it == LibraryMode.STICKERS) "Stickers" else "Packs · ${packs.size}" },
                    { mode = it }, Modifier.weight(1f))
                if (app.vaultOpen) TextButton({ app.vaultOpen = false }) { Text("Close vault") }
                else TextButton({ showImport = true }, contentPadding = PaddingValues(horizontal = Spacing.sm)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Text("Add", Modifier.padding(start = 2.dp))
                }
            }
            if (mode == LibraryMode.STICKERS) Row(verticalAlignment = Alignment.CenterVertically) {
                ChipRow(KindFilter.entries, selected = { kindFilter == it }, label = { it.label }, onClick = { kindFilter = it },
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.sm))
                // Search results keep relevance order, so sorting only shows while browsing.
                if (query.isBlank()) Box {
                    TextButton({ sortMenu = true }, contentPadding = PaddingValues(horizontal = Spacing.sm)) {
                        Text(sort.label, style = MaterialTheme.typography.labelLarge)
                        Icon(Icons.Filled.ArrowDropDown, "Sort stickers")
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        StickerSort.entries.forEach { option ->
                            DropdownMenuItem({ Text(option.label) }, {
                                sort = option; host.prefs.putString(KEY_SORT, option.name); sortMenu = false
                            }, trailingIcon = { if (option == sort) Icon(Icons.Filled.Check, null) })
                        }
                    }
                }
            }
            progress?.takeUnless { app.vaultOpen }?.let { p ->
                val key = "${p.label}-${p.added}-${p.running}"
                if (p.running || p.paused || dismissedImport != key) ImportBanner(p, onCancel = host::cancelImport,
                    onDismiss = { dismissedImport = key }, onResume = host::resumeImport, onFinish = host::finishImport)
            }
            when {
                app.vaultOpen && mode == LibraryMode.STICKERS && stickers.isEmpty() && query.isBlank() && kindFilter == KindFilter.ALL ->
                    EmptyState("Your vault is empty", "To move a sticker here, open its menu in My stickers and choose Move to private vault.")
                mode == LibraryMode.STICKERS && stickers.isEmpty() && query.isBlank() && kindFilter == KindFilter.ALL ->
                    EmptyState(
                        "Your stickers will live here",
                        "Browse Discover to save some, or bring in stickers you already have on this phone.",
                        "Add from this phone" to host::importPhoneFolder,
                        "Open a sticker file" to host::importArchives,
                    )
                mode == LibraryMode.STICKERS -> LazyVerticalGrid(
                    GridCells.Adaptive(80.dp), state = gridState, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(stickers, key = { it.id }) { item ->
                        // Send-first: tap = send, ★ = favourite, long-press or ⋯ = details, selection stays for power use.
                        StickerTile(
                            model = app.model(item), description = item.title, selected = item.id in selection,
                            favorite = item.favorite, animated = item.kind == StickerKind.ANIMATED,
                            sendHint = !item.vault, saveActive = item.favorite,
                            onSave = { SendFirst.toggleFavorite(app, item) },
                            onMore = { detail = item },
                            onClick = {
                                when {
                                    selection.isNotEmpty() -> selection = selection.toggle(item.id)
                                    item.vault -> detail = item
                                    else -> SendFirst.sendLocal(app, item.id)
                                }
                            },
                            onLongClick = { detail = item },
                        )
                    }
                }
                visiblePacks.isEmpty() -> EmptyState("No packs yet", "Press and hold a sticker and choose “Add to a pack”. Your packs show up here.")
                else -> LazyColumn(contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    items(visiblePacks, key = { it.id }) { pack ->
                        val previews = remember(pack.id, pack.dataVersion) { library.packPreview(pack.id) }
                        val addedTo = whatsApp.added[pack.id].orEmpty().mapNotNull { id -> whatsApp.targets.firstOrNull { it.id == id }?.label }
                        PackCard(pack, previews, app::model, addedTo) { onOpenPack(pack.id) }
                    }
                }
            }
        }
    }

    if (showImport) ModalBottomSheet(onDismissRequest = { showImport = false }) {
        Column(Modifier.padding(bottom = Spacing.xxl)) {
            Text("Add stickers", Modifier.padding(horizontal = Spacing.xxl, vertical = Spacing.sm), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            ListItem(headlineContent = { Text("Make a sticker from a photo") },
                supportingContent = { Text("Cut out the subject, add your caption, and save it") },
                modifier = Modifier.clickableRow { showImport = false; host.createFromPhoto() })
            ListItem(headlineContent = { Text("Make a moving sticker from a video") },
                supportingContent = { Text("Pick a short moment from a clip and add a caption") },
                modifier = Modifier.clickableRow { showImport = false; host.createFromVideo() })
            ListItem(headlineContent = { Text("Bring in your WhatsApp stickers") },
                supportingContent = { Text("Pick your WhatsApp stickers folder — packs keep their names") },
                modifier = Modifier.clickableRow { showImport = false; host.importPhoneFolder() })
            ListItem(headlineContent = { Text("Open a sticker file") },
                supportingContent = { Text("A pack someone shared, or stickers you backed up before") },
                modifier = Modifier.clickableRow { showImport = false; host.importArchives() })
            ListItem(headlineContent = { Text("Use photos from this phone") },
                supportingContent = { Text("Turn your pictures into stickers") },
                modifier = Modifier.clickableRow { showImport = false; host.importImages() })
        }
    }

    detail?.let { item ->
        StickerSheet(app, item, onDismiss = { detail = null },
            onAddToPack = { addToPack = listOf(item.id); detail = null },
            onSelect = { selection = setOf(item.id); detail = null }, scope = scope)
    }
    addToPack?.let { ids -> AddToPackDialog(app, ids, onDone = { message -> addToPack = null; selection = emptySet(); message?.let { scope.notify(snackbar, it) } }) }
}

internal fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

/** "1 sticker" / "3 stickers" — keeps the developer-looking "(s)" out of copy the user reads. */
internal fun stickerWord(count: Int) = if (count == 1) "sticker" else "stickers"

internal fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerSheet(app: AppModel, item: StickerItem, onDismiss: () -> Unit, onAddToPack: () -> Unit, onSelect: (() -> Unit)? = null, scope: CoroutineScope) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    // WhatsApp file names ("STK-2024…-WA0008") aren't names; start the field empty instead.
    val shownName = remember(item.id) { AutoTags.displayName(item.label) }
    var label by remember(item.id) { mutableStateOf(shownName) }
    var tags by remember(item.id) { mutableStateOf(item.tags) }
    var emojis by remember(item.id) { mutableStateOf(item.emojis.replace(",", " ")) }
    val inPacks = remember(item.id) { library.packsContaining(item.id) }
    val close = {
        if (label != shownName || tags != item.tags || emojis != item.emojis.replace(",", " ")) {
            library.updateMeta(item.id, if (label.isBlank() && label == shownName) item.label else label, tags, emojis)
        }
        onDismiss()
    }
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                StickerTile(app.model(item), item.title, Modifier.size(220.dp), animated = item.kind == StickerKind.ANIMATED, onClick = {})
            }
            if (!item.vault) {
                Button(onClick = { SendFirst.sendLocal(app, item.id); onDismiss() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Send", style = MaterialTheme.typography.titleMedium)
                }
            }
            // The everyday actions as one row of labelled buttons (research: export and save were buried in menus).
            var fav by remember(item.id) { mutableStateOf(item.favorite) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SheetAction(if (fav) "Saved" else "Save", if (fav) "★" else "☆") { fav = !fav; library.setFavorite(item.id, fav) }
                if (!item.vault) SheetAction("Share", "↗") { app.host.shareStickersAsImages(listOf(item.id)) }
                if (!item.vault) SheetAction("Gallery", "⤓") { app.host.saveStickersToPhone(listOf(item.id)) }
                SheetAction("Pack", "＋", onAddToPack)
                SheetAction("Delete", "✕") {
                    library.deleteStickers(listOf(item.id)); onDismiss()
                    scope.notify(snackbar, "Sticker deleted") { library.undoDelete(listOf(item.id)) }
                }
                StickerMoreMenu(app, listOf(item), scope, onAddToPack = onAddToPack, onSelect = onSelect, onDone = close)
            }
            OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            OutlinedTextField(tags, { tags = it }, Modifier.fillMaxWidth(), label = { Text("Search words (Hinglish ok)") })
            OutlinedTextField(emojis, { emojis = it }, Modifier.fillMaxWidth(), label = { Text("Emojis (up to 3)") }, singleLine = true)
            if (inPacks.isNotEmpty()) Text("In: " + inPacks.joinToString { it.name }, style = MaterialTheme.typography.bodySmall)
            if (item.rating == Rating.ADULT || item.vault) Text(listOfNotNull("18+".takeIf { item.rating == Rating.ADULT },
                "In your private vault".takeIf { item.vault }).joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A round labelled action in the sticker sheet. */
@Composable
private fun SheetAction(label: String, glyph: String, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(Radius.md)).clickableRow(onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.pill)).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center) { Text(glyph, style = MaterialTheme.typography.titleLarge) }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Send, tray, 18+ and vault actions for one or more stickers (sheet and multi-select bar). */
@Composable
internal fun StickerMoreMenu(
    app: AppModel,
    items: List<StickerItem>,
    scope: CoroutineScope,
    withFavorite: Boolean = false,
    onAddToPack: (() -> Unit)? = null,
    onSelect: (() -> Unit)? = null,
    menuLabel: String = "More",
    onDone: () -> Unit,
) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    var open by remember { mutableStateOf(false) }
    var vaultMove by remember { mutableStateOf<Boolean?>(null) }
    val ids = items.map { it.id }
    val allAdult = items.all { it.rating == Rating.ADULT }
    val allVault = items.all { it.vault }
    val canShare = items.isNotEmpty() && items.none { it.vault }
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, menuLabel) }
        DropdownMenu(open, { open = false }) {
            if (canShare) DropdownMenuItem({ Text(if (ids.size == 1) "Send in WhatsApp" else "Share") }, { open = false; app.host.shareStickers(ids) })
            if (canShare) DropdownMenuItem({ Text("Share to other apps") }, { open = false; app.host.shareStickersAsImages(ids) })
            if (canShare) DropdownMenuItem({ Text("Save to phone gallery") }, { open = false; app.host.saveStickersToPhone(ids); onDone() })
            if (canShare && ids.size == 1) DropdownMenuItem({ Text("Add to WhatsApp") }, {
                open = false; onDone()
                SendFirst.addToTray(app, ids.first(), scope, snackbar)
            })
            if (onAddToPack != null) DropdownMenuItem({ Text("Add to a pack") }, { open = false; onAddToPack() })
            if (onSelect != null) DropdownMenuItem({ Text("Select multiple") }, { open = false; onSelect() })
            if (withFavorite) {
                val allFavorite = items.all { it.favorite }
                DropdownMenuItem({ Text(if (allFavorite) "Remove from favourites" else "Add to favourites") }, {
                    open = false
                    ids.forEach { library.setFavorite(it, !allFavorite) }
                    onDone()
                })
            }
            DropdownMenuItem({ Text(if (allAdult) "Mark as general" else "Mark 18+") }, {
                open = false
                val rating = if (allAdult) Rating.GENERAL else Rating.ADULT
                val previous = library.setRating(ids, rating)
                onDone()
                val hidden = rating == Rating.ADULT && !app.adultEnabled
                scope.notify(snackbar, (if (rating == Rating.ADULT) "Marked 18+" else "Marked general") +
                    if (hidden) " — hidden until you turn on 18+ in Settings" else "") { library.restoreRatings(previous) }
            })
            DropdownMenuItem({ Text(if (allVault) "Move out of the vault" else "Move to private vault") }, {
                open = false; vaultMove = !allVault
            })
        }
    }
    vaultMove?.let { toVault ->
        val leaving = remember(ids, toVault) { library.packsLeftByVaultMove(ids, toVault) }
        AlertDialog({ vaultMove = null },
            title = { Text(if (toVault) "Move to private vault?" else "Move out of the vault?") },
            text = {
                Text(buildString {
                    append(if (toVault) "Vault stickers stay on this phone, never sync and only show while the vault is open."
                        else "These stickers return to your normal library.")
                    if (leaving.isNotEmpty()) append(" They leave ${leaving.joinToString { "“${it.name}”" }}" +
                        (if (toVault) ", because vault stickers only go in vault packs" else "") + ". WhatsApp updates those packs.")
                })
            },
            confirmButton = {
                TextButton({
                    val left = library.setVault(ids, toVault)
                    vaultMove = null
                    onDone()
                    scope.notify(snackbar, "${ids.size} ${stickerWord(ids.size)} moved ${if (toVault) "to the vault" else "out of the vault"}")
                }) { Text("Move") }
            },
            dismissButton = { TextButton({ vaultMove = null }) { Text("Cancel") } })
    }
}

@Composable
fun AddToPackDialog(app: AppModel, stickerIds: List<String>, onDone: (String?) -> Unit) {
    val library = app.library
    val stickers = remember(stickerIds) { stickerIds.mapNotNull(library::sticker) }
    val kinds = stickers.map { it.kind }.toSet()
    // 18+ packs only show with the 18+ setting on (the vault has its own gate) (review A16).
    val packs = remember { library.packs(includeAdult = app.adultEnabled || app.vaultOpen, vault = app.vaultOpen).filter { it.kind in kinds } }
    var newName by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Add ${stickers.size} to a pack") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(newName, { newName = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("New pack name") }, placeholder = { Text("e.g. Office pain") })
                if (packs.isNotEmpty()) Text("Or choose a pack", style = MaterialTheme.typography.labelLarge)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(packs, key = { it.id }) { pack ->
                        ListItem(headlineContent = { Text(pack.name) },
                            supportingContent = { Text("${pack.count}/30${if (pack.kind == StickerKind.ANIMATED) " · animated" else ""}") },
                            modifier = Modifier.clickableRow {
                                val r = library.addToPack(pack.id, stickers.filter { it.kind == pack.kind }.map { it.id })
                                onDone("Added ${r.added.size} to ${pack.name}" + if (r.skipped.isNotEmpty()) " · ${r.skipped.size} skipped (${r.skipped.values.first()})" else "")
                            })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = newName.isNotBlank(), onClick = {
                val created = library.autoPack(stickers.map { it.id }, newName.trim(), origin = "USER")
                onDone(if (created.size == 1) "Pack created" else "Created ${created.size} packs")
            }) { Text("Create pack") }
        },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } },
    )
}
