package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalFocusManager
import app.stickerdock.core.AutoTags
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.core.Tags
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.host.WhatsAppState
import app.stickerdock.library.Library
import app.stickerdock.library.Origin
import app.stickerdock.library.PackInfo
import app.stickerdock.library.PackTidy
import app.stickerdock.library.SavedTray
import app.stickerdock.library.StickerFilter
import kotlinx.coroutines.flow.map
import app.stickerdock.library.StickerItem
import app.stickerdock.library.StickerSort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Provenance is recorded at import time. A restored sticker can predate source tracking. */
internal fun stickerSourceText(origin: String): String? = when (origin) {
    Origin.DISCOVER.name -> "From Discover"
    Origin.CREATE.name -> "Made by you"
    Origin.IMPORT.name -> "Imported"
    Origin.SHARE.name -> "Shared from app"
    Origin.RESTORE.name -> "From backup"
    else -> null
}

@Composable
private fun SourceLabel(origin: String) {
    stickerSourceText(origin)?.let {
        Text(it, Modifier.fillMaxWidth().padding(top = 2.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private enum class LibraryMode { STICKERS, PACKS }
private const val PAGE = 300
private const val KEY_SORT = "library_sort"
private const val KEY_IMPORT_DISMISSED = "import_banner_dismissed"
private const val KEY_TIDY_DISMISSED = "pack_tidy_dismissed"
private enum class KindFilter(val label: String) { ALL("All"), FAVORITES("Liked"), SENT("Sent"), STATIC("Still"), ANIMATED("Moving") }

/** Which view Mine should open into when reached from Profile or another tab (its tiles and counts). */
enum class MineView { STICKERS, PACKS, LIKED, SENT }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(app: AppModel, modifier: Modifier, onOpenPack: (String) -> Unit, scope: CoroutineScope, packsRequest: Int = 0,
                  mineRequestView: MineView = MineView.PACKS, onOpenRemoteSticker: (RemoteSticker) -> Unit,
                  onOpenWhatsApp: (() -> Unit)? = null, onOpenRemotePack: ((RemotePack) -> Unit)? = null) {
    val library = app.library
    val host = app.host
    val snackbar = LocalSnackbar.current
    var mode by rememberSaveable { mutableStateOf(LibraryMode.STICKERS) }
    var likedPacksOpen by rememberSaveable { mutableStateOf(false) }
    var handledPacksRequest by rememberSaveable { mutableStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var kindFilter by rememberSaveable { mutableStateOf(KindFilter.ALL) }
    // A selection, an open sticker and a half-made choice survive rotation and the app being put away.
    var selection by rememberSaveable { mutableStateOf(emptySet<String>()) }
    // Select mode stays on with nothing picked (the Select button), until the bar's X ends it.
    var selectMode by rememberSaveable { mutableStateOf(false) }
    val selecting = selectMode || selection.isNotEmpty()
    val endSelection = { selection = emptySet(); selectMode = false }
    // Packs picked to delete or merge together. A list, because the first pack picked is the one the others merge into.
    var packPick by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var packSelectMode by rememberSaveable { mutableStateOf(false) }
    val pickingPacks = mode == LibraryMode.PACKS && (packSelectMode || packPick.isNotEmpty())
    val endPackPick = { packPick = emptyList(); packSelectMode = false }
    var confirmPackDelete by rememberSaveable { mutableStateOf(false) }
    var mergeName by rememberSaveable { mutableStateOf<String?>(null) }     // the merge dialog's name field, while it is open
    // A selection bar takes the bottom of the screen, where an older message ("Merged into …") would cover its buttons.
    LaunchedEffect(selecting, pickingPacks) { if (selecting || pickingPacks) snackbar.currentSnackbarData?.dismiss() }
    var detailId by rememberSaveable { mutableStateOf<String?>(null) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    // Packs Sticker.ly and other sticker apps offer to WhatsApp; looked up each time the add sheet opens.
    var otherPacks by remember { mutableStateOf<List<app.stickerdock.host.OtherAppPack>>(emptyList()) }
    var showOtherPacks by remember { mutableStateOf(false) }
    LaunchedEffect(showImport) { if (showImport) otherPacks = runCatching { host.otherAppPacks() }.getOrDefault(emptyList()) }
    var newPack by rememberSaveable { mutableStateOf(false) }
    var addToPack by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val focus = LocalFocusManager.current
    val progress by host.importProgress.collectAsState()
    val whatsApp by host.whatsApp.collectAsState()
    // Kept in prefs: a finished import's "OK" must stick after leaving the screen, not only until the next visit.
    var dismissedImport by remember { mutableStateOf(host.prefs.getString(KEY_IMPORT_DISMISSED)) }
    // A new import starts with a clean slate, so its result shows even if it reads like an older one.
    LaunchedEffect(progress?.running) {
        if (progress?.running == true && dismissedImport != null) { dismissedImport = null; host.prefs.putString(KEY_IMPORT_DISMISSED, null) }
    }

    var sort by remember { mutableStateOf(StickerSort.entries.firstOrNull { it.name == host.prefs.getString(KEY_SORT) } ?: StickerSort.NEWEST) }
    var sortMenu by remember { mutableStateOf(false) }
    // Opened from Profile (or Home): drop into the asked-for view — all stickers, packs, or the Liked filter.
    LaunchedEffect(packsRequest) {
        if (packsRequest != handledPacksRequest) {
            when (mineRequestView) {
                MineView.STICKERS -> { mode = LibraryMode.STICKERS; kindFilter = KindFilter.ALL }
                MineView.PACKS -> { mode = LibraryMode.PACKS; kindFilter = KindFilter.ALL }
                MineView.LIKED -> { mode = LibraryMode.STICKERS; kindFilter = KindFilter.FAVORITES }
                MineView.SENT -> { mode = LibraryMode.STICKERS; kindFilter = KindFilter.SENT }
            }
            query = ""
            likedPacksOpen = false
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
        sentOnly = kindFilter == KindFilter.SENT,
        includeAdult = app.adultEnabled || app.vaultOpen,
        vault = app.vaultOpen,
        limit = PAGE * pages,
        sort = sort,
    )
    // Each result remembers the filter it answers, so "nothing here" only shows once that filter's rows have arrived.
    val result by remember(filter) { library.stickersFlow(filter).map { filter to it } }.collectAsState(null)
    val stickers = result?.second.orEmpty()
    val settled = result?.first == filter
    val showRemoteLikes = mode == LibraryMode.STICKERS && kindFilter == KindFilter.FAVORITES && !app.vaultOpen && !selecting
    var sharingLikedSticker by remember { mutableStateOf(false) }
    var likesRetry by remember { mutableStateOf(0) }
    val remoteLikes = if (showRemoteLikes && app.discover.configured) {
        likedDiscover(app, likesRetry)
    } else LikedDiscover()
    val term = query.trim()
    val likedFromDiscover = remoteLikes.stickers.filter { sticker ->
        term.isEmpty() || sticker.caption.orEmpty().contains(term, ignoreCase = true) ||
            sticker.tags.any { it.contains(term, ignoreCase = true) }
    }
    val hasRemoteResults = likedFromDiscover.isNotEmpty() || remoteLikes.failed || remoteLikes.loading
    // Pack names for describing stickers that have no words of their own (screen readers).
    val packNames by remember(app.adultEnabled, app.vaultOpen) {
        library.packNamesFlow(app.adultEnabled || app.vaultOpen, app.vaultOpen)
    }.collectAsState(emptyMap())
    val gridState = rememberLazyGridState()
    // Scrolling the results puts the keyboard away (phone check 8 Dec: it stayed over half the grid).
    LaunchedEffect(gridState) { snapshotFlow { gridState.isScrollInProgress }.collect { if (it) focus.clearFocus() } }
    LaunchedEffect(gridState, stickers.size, pages) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (stickers.size >= PAGE * pages && last >= stickers.size - 40) pages++
        }
    }
    val packs by remember(app.adultEnabled, app.vaultOpen) {
        library.packsFlow(app.adultEnabled || app.vaultOpen, app.vaultOpen)
    }.collectAsState(emptyList())
    val visiblePacks = if (query.isBlank()) packs
        else packs.filter { it.name.contains(query.trim(), ignoreCase = true) || Tags.typoRank(query, it.name) != null }
    // Imports before 8 Dec left other apps' codes in pack names and repeated packs ("From WhatsApp 2" twice): offer
    // to tidy them, once per state of the mess (a new import that adds to it brings the offer back).
    val tidy by produceState<PackTidy.Summary?>(null, packs) {
        value = withContext(Dispatchers.Default) { runCatching { library.importedPackTidy() }.getOrNull() }
    }
    var dismissedTidy by remember { mutableStateOf(host.prefs.getString(KEY_TIDY_DISMISSED)) }
    var tidying by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (selecting && mode == LibraryMode.STICKERS) BottomAppBar {
                IconButton(endSelection) { Icon(Icons.Filled.Clear, "Stop selecting") }
                PickedCount(selection.size, "Tap or hold and drag", Modifier.weight(1f))
                // Gallery's "All": picks every sticker on screen and below, or drops them all when all are picked.
                val allIds = stickers.map { it.id }
                val allPicked = allIds.isNotEmpty() && selection.containsAll(allIds)
                TextButton({ selection = if (allPicked) emptySet() else selection + allIds }) { Text(if (allPicked) "None" else "All") }
                if (selection.isNotEmpty()) {
                    TextButton({ addToPack = selection.toList() }) { Text("Add to pack") }
                    IconButton({
                        val ids = selection.toList()
                        library.deleteStickers(ids)
                        endSelection()
                        scope.notify(snackbar, "Deleted ${ids.size} ${stickerWord(ids.size)}") { library.undoDelete(ids) }
                    }) { Icon(Icons.Filled.Delete, "Delete") }
                    val selected = remember(selection) { selection.mapNotNull(library::sticker) }
                    StickerMoreMenu(app, selected, scope, withFavorite = true, menuLabel = "More actions", onDone = endSelection)
                }
            } else if (pickingPacks) BottomAppBar {
                IconButton(endPackPick) { Icon(Icons.Filled.Clear, "Stop selecting") }
                PickedCount(packPick.size, "Tap packs to pick them", Modifier.weight(1f))
                val allIds = visiblePacks.map { it.id }
                val allPicked = allIds.isNotEmpty() && packPick.containsAll(allIds)
                TextButton({ packPick = if (allPicked) emptyList() else (packPick + allIds).distinct() }) { Text(if (allPicked) "None" else "All") }
                // Merging needs two packs of one kind that fit in 30 together; a tap that can't merge says why.
                if (packPick.size >= 2) TextButton({
                    val problem = library.mergeProblem(packPick)
                    if (problem != null) scope.notify(snackbar, problem)
                    else mergeName = packs.firstOrNull { it.id == packPick.first() }?.name.orEmpty()
                }) { Text("Merge") }
                if (packPick.isNotEmpty()) IconButton({ confirmPackDelete = true }) { Icon(Icons.Filled.Delete, "Delete packs") }
            }
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SearchPill(query, { query = it }, if (mode == LibraryMode.PACKS) "Search your packs" else "Search stickers, moods, words",
                Modifier.padding(horizontal = Spacing.lg), onSearch = { focus.clearFocus() })
            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                PillTabs(LibraryMode.entries, mode, { if (it == LibraryMode.STICKERS) "Stickers" else "Packs · ${packs.size}" },
                    { mode = it; likedPacksOpen = false; endPackPick() }, Modifier.weight(1f))
                if (mode == LibraryMode.PACKS && !likedPacksOpen && !pickingPacks && visiblePacks.isNotEmpty()) TextButton({ packSelectMode = true },
                    contentPadding = PaddingValues(horizontal = Spacing.sm)) { Text("Select") }
                if (app.vaultOpen) TextButton({ app.vaultOpen = false }) { Text("Close vault") }
                else TextButton({ showImport = true }, contentPadding = PaddingValues(horizontal = Spacing.sm)) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Text("Add", Modifier.padding(start = 2.dp))
                }
            }
            if (mode == LibraryMode.PACKS && !app.vaultOpen && !pickingPacks) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    TextButton({
                        mode = LibraryMode.STICKERS
                        likedPacksOpen = false
                        query = ""
                        kindFilter = KindFilter.FAVORITES
                    }) {
                        Icon(DockIcons.Heart, null, Modifier.size(18.dp))
                        Text("Liked pack", Modifier.padding(start = Spacing.xs))
                    }
                    if (app.discover.configured && onOpenRemotePack != null) {
                        TextButton({ likedPacksOpen = !likedPacksOpen; query = "" }) {
                            Text(if (likedPacksOpen) "My packs" else "Liked packs")
                        }
                    }
                    onOpenWhatsApp?.let { TextButton(it) { Text("WhatsApp packs") } }
                }
            }
            if (mode == LibraryMode.STICKERS) Row(verticalAlignment = Alignment.CenterVertically) {
                ChipRow(KindFilter.entries, selected = { kindFilter == it }, label = { it.label }, onClick = { kindFilter = it },
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.sm))
                // No "Select" button: a long press on a sticker starts multi-select (owner, 12 Dec).
                // Search results keep relevance order and Sent keeps send order, so sorting only shows while browsing.
                if (query.isBlank() && kindFilter != KindFilter.SENT) Box {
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
                    onDismiss = { dismissedImport = key; host.prefs.putString(KEY_IMPORT_DISMISSED, key) }, onResume = host::resumeImport, onFinish = host::finishImport)
            }
            if (mode == LibraryMode.STICKERS && kindFilter == KindFilter.FAVORITES && !app.vaultOpen && query.isBlank()) {
                SavedTrayBar(app, packs, whatsApp, scope)
            }
            when {
                // Still loading this filter's rows: an empty state now would flash and go.
                mode == LibraryMode.STICKERS && stickers.isEmpty() && !hasRemoteResults && !settled -> Unit
                app.vaultOpen && mode == LibraryMode.STICKERS && stickers.isEmpty() && query.isBlank() && kindFilter == KindFilter.ALL ->
                    EmptyState("Your vault is empty",
                        "To move a sticker here, close the vault, tap the sticker in My stickers and choose Move to private vault from its ⋮ menu.",
                        "Close vault" to { app.vaultOpen = false })
                mode == LibraryMode.STICKERS && stickers.isEmpty() && query.isBlank() && kindFilter == KindFilter.ALL ->
                    EmptyState(
                        "Your stickers will live here",
                        if (host.canOpenWhatsAppFolder) "Browse Discover to save some, or bring in stickers you already have on this phone."
                        else "Browse Discover to save some, or bring in sticker files and pictures.",
                        (if (host.canOpenWhatsAppFolder) "Add from this phone" else HomeText.FOLDER) to host::importPhoneFolder,
                        "Open a sticker file" to host::importArchives,
                    )
                mode == LibraryMode.STICKERS && stickers.isEmpty() && !hasRemoteResults -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    StickersEmpty(query, kindFilter, app.vaultOpen, host,
                        onClearSearch = { query = "" }, onShowAll = { kindFilter = KindFilter.ALL })
                }
                mode == LibraryMode.STICKERS -> LazyVerticalGrid(
                    GridCells.Adaptive(80.dp),
                    // While selecting, hold and drag across the grid to pick a run of stickers, like Gallery.
                    modifier = if (selecting) Modifier.dragToSelect(gridState, stickers.map { it.id }, selection) { selection = it }
                        else Modifier,
                    state = gridState, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xl),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    items(stickers, key = { it.id }) { item ->
                        // A tap opens the sticker's sheet; a long press starts multi-select with this one picked
                        // (owner, 12 Dec — Sticker.ly style, replacing the chip-row Select button). While selecting, a
                        // tap picks or drops it, and a hold-and-drag picks a run. TalkBack can also reach Like.
                        val picked = item.id in selection
                        Column {
                            StickerTile(
                                model = app.model(item), description = item.spokenName(packNames[item.id]), selected = picked,
                                favorite = item.favorite, animated = item.kind == StickerKind.ANIMATED,
                                onLike = if (selecting) null else ({ SendFirst.toggleFavorite(app, item) }),
                                onClickLabel = if (selecting) StickerGestures.select(picked) else StickerGestures.OPEN,
                                onLongClickLabel = if (selecting) null else StickerGestures.select(false),
                                onClick = { if (selecting) selection = selection.toggle(item.id) else detailId = item.id },
                                onLongClick = if (selecting) null else ({ selectMode = true; selection = setOf(item.id) }),
                            )
                            if (!app.vaultOpen && !selecting) SourceLabel(item.origin)
                        }
                    }
                    if (likedFromDiscover.isNotEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "liked-discover-heading") { SectionRow("From Discover") }
                        items(likedFromDiscover, key = { "liked-discover-${it.id}" }) { sticker ->
                            StickerTile(app.discover.imageUrl(sticker.filePath), sticker.caption ?: "Sticker", favorite = true,
                                animated = sticker.animated, onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                                onLike = { toggleRemoteLike(app, sticker) }, onClick = { onOpenRemoteSticker(sticker) },
                                onLongClick = {
                                    if (!sharingLikedSticker) SendFirst.sendRemote(app, sticker, scope, snackbar) { sharingLikedSticker = it }
                                })
                        }
                    }
                    if (remoteLikes.failed || remoteLikes.loading) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "liked-discover-state") {
                            if (remoteLikes.failed) Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Couldn't load liked stickers from Discover", Modifier.weight(1f))
                                TextButton({ likesRetry++ }) { Text("Retry") }
                            } else if (likedFromDiscover.isEmpty()) Text("Loading likes from Discover…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                likedPacksOpen && onOpenRemotePack != null && !app.vaultOpen ->
                    LikedPacks(app, query, onOpenRemotePack)
                visiblePacks.isEmpty() && query.isNotBlank() -> EmptyState("No pack called “${query.trim()}”",
                    if (packs.isEmpty()) "You have no packs yet. Clear the search to start one."
                    else "Check the spelling, or clear the search to see all ${packs.size} of your packs.",
                    "Clear search" to { query = "" })
                visiblePacks.isEmpty() -> EmptyState("No packs yet",
                    "A pack is a set of 3 to 30 stickers that goes to WhatsApp in one tap. Start one and pick its stickers.",
                    "Start a pack" to { newPack = true },
                    if (app.vaultOpen) null
                    else (if (host.canOpenWhatsAppFolder) "Bring in my WhatsApp stickers" else HomeText.FOLDER) to host::importPhoneFolder)
                else -> LazyColumn(contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    tidy?.takeIf { !it.isEmpty && it.key != dismissedTidy && query.isBlank() && !app.vaultOpen && !pickingPacks }?.let { summary ->
                        item(key = "tidy") {
                            TidyPacksCard(summary, busy = tidying, onDismiss = {
                                dismissedTidy = summary.key
                                host.prefs.putString(KEY_TIDY_DISMISSED, summary.key)
                            }) {
                                tidying = true
                                scope.launch {
                                    val done = withContext(Dispatchers.Default) { runCatching { library.tidyImportedPacks() } }
                                    tidying = false
                                    done.onSuccess { scope.notify(snackbar, PackTidy.done(it)) }
                                        .onFailure { scope.notify(snackbar, "Couldn't tidy the packs. Nothing was changed.") }
                                }
                            }
                        }
                    }
                    items(visiblePacks, key = { it.id }) { pack ->
                        val previews = remember(pack.id, pack.dataVersion) { library.packPreview(pack.id) }
                        val addedTo = whatsApp.added[pack.id].orEmpty().mapNotNull { id -> whatsApp.targets.firstOrNull { it.id == id }?.label }
                        // A tap opens the pack and a long press starts picking packs; while picking, a tap picks or drops one.
                        PackCard(pack, previews, app::model, addedTo,
                            selected = if (pickingPacks) pack.id in packPick else null,
                            onLongClick = if (pickingPacks) null else ({ packPick = listOf(pack.id); packSelectMode = true }),
                        ) {
                            if (!pickingPacks) onOpenPack(pack.id)
                            else packPick = if (pack.id in packPick) packPick - pack.id else packPick + pack.id
                        }
                    }
                }
            }
        }
    }

    // The rows' own colour, so the sheet is one piece. It scrolls: sideways, half of the rows are below the edge.
    if (showImport) ModalBottomSheet(onDismissRequest = { showImport = false }, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
            Text("Add stickers", Modifier.padding(horizontal = Spacing.xxl, vertical = Spacing.sm), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (mode == LibraryMode.PACKS) ListItem(headlineContent = { Text("Start a new pack") },
                supportingContent = { Text("Name it, then pick its stickers") },
                modifier = Modifier.clickableRow { showImport = false; newPack = true })
            ListItem(headlineContent = { Text("Make a sticker from a photo") },
                supportingContent = { Text("Cut out the subject, add your caption, and save it") },
                modifier = Modifier.clickableRow { showImport = false; host.createFromPhoto() })
            ListItem(headlineContent = { Text("Make a moving sticker from a video") },
                supportingContent = { Text("Pick a short moment from a clip and add a caption") },
                modifier = Modifier.clickableRow { showImport = false; host.createFromVideo() })
            ListItem(headlineContent = { Text("Make a text sticker") },
                supportingContent = { Text("Type a line and pick a look. No photo needed") },
                modifier = Modifier.clickableRow { showImport = false; host.createTextSticker() })
            if (otherPacks.isNotEmpty()) ListItem(headlineContent = { Text("Packs in your other sticker apps") },
                supportingContent = { Text(otherAppsSummary(otherPacks) + ". Bring them in whole, names and all") },
                modifier = Modifier.clickableRow { showImport = false; showOtherPacks = true })
            ListItem(headlineContent = { Text(if (host.canOpenWhatsAppFolder) "Bring in your WhatsApp stickers" else HomeText.FOLDER) },
                supportingContent = { Text(if (host.canOpenWhatsAppFolder) "Pick your WhatsApp stickers folder to import stickers saved from chats" else HomeText.FOLDER_LINE) },
                modifier = Modifier.clickableRow { showImport = false; host.importPhoneFolder() })
            ListItem(headlineContent = { Text("Open a sticker file") },
                supportingContent = { Text("Pick a complete .wastickers pack or a ZIP you have on this phone") },
                modifier = Modifier.clickableRow { showImport = false; host.importArchives() })
            ListItem(headlineContent = { Text("Use photos from this phone") },
                supportingContent = { Text("Turn your pictures into stickers") },
                modifier = Modifier.clickableRow { showImport = false; host.importImages() })
        }
    }

    if (showOtherPacks) OtherAppPacksSheet(otherPacks, onImport = { keys -> showOtherPacks = false; host.importOtherAppPacks(keys) },
        onDismiss = { showOtherPacks = false })

    if (newPack) NewPackDialog(app, onDone = { id -> newPack = false; id?.let(onOpenPack) })

    val detail = detailId?.let { id -> remember(id) { library.sticker(id) } }
    if (detailId != null && detail == null) LaunchedEffect(detailId) { detailId = null }    // deleted meanwhile
    detail?.let { item ->
        StickerSheet(app, item, onDismiss = { detailId = null },
            onAddToPack = { addToPack = listOf(item.id); detailId = null },
            onSelect = { selection = setOf(item.id); selectMode = true; detailId = null }, scope = scope)
    }
    addToPack?.let { ids -> AddToPackDialog(app, ids, onDone = { message -> addToPack = null; endSelection(); message?.let { scope.notify(snackbar, it) } }) }

    if (confirmPackDelete) {
        val picked = packs.filter { it.id in packPick }
        val one = picked.size == 1
        val inWhatsApp = picked.count { whatsApp.added[it.id].orEmpty().isNotEmpty() }
        AlertDialog({ confirmPackDelete = false },
            title = { Text(if (one) "Delete “${picked.first().name}”?" else "Delete ${picked.size} packs?") },
            text = {
                Text(buildString {
                    when {
                        inWhatsApp == 0 -> Unit
                        one -> append("The pack disappears from WhatsApp. ")
                        inWhatsApp == picked.size -> append("They disappear from WhatsApp. ")
                        else -> append("$inWhatsApp of them disappear from WhatsApp. ")
                    }
                    append(if (one) "Its stickers stay in My stickers." else "Their stickers stay in My stickers.")
                })
            },
            confirmButton = {
                TextButton({
                    confirmPackDelete = false
                    library.deletePacks(picked.map { it.id })
                    endPackPick()
                    scope.notify(snackbar, if (one) "Pack deleted. Its stickers are still in My stickers."
                        else "${picked.size} packs deleted. Their stickers are still in My stickers.")
                }, enabled = picked.isNotEmpty()) { Text(if (one) "Delete pack" else "Delete packs") }
            },
            dismissButton = { TextButton({ confirmPackDelete = false }) { Text("Cancel") } })
    }

    mergeName?.let { name ->
        val picked = packPick.mapNotNull { id -> packs.firstOrNull { it.id == id } }
        AlertDialog({ mergeName = null },
            title = { Text("Merge ${picked.size} packs") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    Text("Their stickers go into one pack and the other packs are removed. No sticker is deleted." +
                        (picked.firstOrNull()?.takeIf { whatsApp.added[it.id].orEmpty().isNotEmpty() }
                            ?.let { " “${it.name}” keeps its place in WhatsApp." } ?: ""))
                    OutlinedTextField(name, { mergeName = it.take(StickerRules.MAX_NAME) }, singleLine = true,
                        label = { Text("Name of the merged pack") })
                }
            },
            confirmButton = {
                TextButton({
                    val result = library.mergePacks(packPick, name)
                    mergeName = null
                    if (result == null) scope.notify(snackbar, library.mergeProblem(packPick) ?: "Couldn't merge these packs. Nothing was changed.")
                    else {
                        endPackPick()
                        scope.notify(snackbar, "Merged into “${library.pack(result.packId)?.name ?: name.trim()}”")
                    }
                }, enabled = name.isNotBlank() && picked.size >= 2) { Text("Merge") }
            },
            dismissButton = { TextButton({ mergeName = null }) { Text("Cancel") } })
    }
}

private data class LikedDiscover(
    val stickers: List<RemoteSticker> = emptyList(),
    val loadedIds: List<String> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
)

@Composable
private fun likedDiscover(app: AppModel, retry: Int): LikedDiscover = key(app.adultEnabled) {
    val adult = app.adultEnabled
    val ids by remember(app.library, adult) { app.library.likedDiscoverIdsFlow(adult) }.collectAsState(null)
    val wanted = ids.orEmpty()
    val result by produceState(LikedDiscover(), wanted, retry) {
        if (wanted.isEmpty()) {
            value = LikedDiscover()
        } else {
            value = try {
                LikedDiscover(app.discoverUi.search.likedStickers(wanted, adult), loadedIds = wanted)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                LikedDiscover(loadedIds = wanted, failed = true)
            }
        }
    }
    result.copy(stickers = result.stickers.filter { it.id in wanted },
        loading = ids == null || result.loadedIds != wanted,
        failed = result.failed && result.loadedIds == wanted)
}

/**
 * How many are picked, as the tiles' check mark and the number. The words "2 selected" were cut to "2 selec…" next to
 * the bar's actions on the S24 (384 dp wide; phone check, 9 Dec). TalkBack still hears "2 selected", and hears it
 * change. With nothing picked, [hint] says how to pick.
 */
@Composable
private fun PickedCount(count: Int, hint: String, modifier: Modifier) {
    if (count == 0) {
        Text(hint, modifier, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    Row(
        modifier.clearAndSetSemantics {
            contentDescription = pickedWords(count)
            liveRegion = LiveRegionMode.Polite
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Text("$count", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** What a screen reader says for the selection bar's count. */
internal fun pickedWords(count: Int) = "$count selected"

/** The offer to tidy imported packs ([PackTidy]); it says what changes and that every sticker stays. */
@Composable
private fun TidyPacksCard(summary: PackTidy.Summary, busy: Boolean, onDismiss: () -> Unit, onTidy: () -> Unit) {
    // A plain card: the theme's secondary is the AI violet, and tidying names uses no AI (screen review 9 Dec).
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface)) {
        Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Text("Tidy your imported packs", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(PackTidy.describe(summary) + " Every sticker stays, and packs already in WhatsApp aren't touched.",
                style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onDismiss, enabled = !busy) { Text("Not now") }
                Button(onTidy, enabled = !busy) { Text(if (busy) "Tidying…" else "Tidy packs") }
            }
        }
    }
}

/** No stickers for this search or chip: say why, and offer the way out (phone check 8 Dec: these were blank screens). */
@Composable
private fun LikedPacks(app: AppModel, query: String, onOpen: (RemotePack) -> Unit) {
    val ids = app.likedPackIds
    val adult = app.adultEnabled
    var retry by remember { mutableStateOf(0) }
    val result by produceState<Result<List<RemotePack>>?>(null, ids, adult, retry) {
        value = null
        value = try {
            val rows = app.discover.packsByIds(ids, adult).associateBy { it.id }
            Result.success(ids.mapNotNull(rows::get))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val packs = result?.getOrNull()?.filter { (adult || !it.adult) && it.title.contains(query.trim(), ignoreCase = true) }
    when {
        ids.isEmpty() -> EmptyState("No liked packs yet", "Open a pack in Discover and tap the heart to keep it here.")
        result?.isFailure == true -> LoadFailed({ retry++ }, Modifier.padding(Spacing.lg))
        packs == null -> Text("Loading liked packs…", Modifier.padding(Spacing.lg))
        packs.isEmpty() -> EmptyState("No liked packs to show", "Available packs that match your settings and search show up here.")
        else -> LazyColumn(contentPadding = PaddingValues(horizontal = Spacing.lg, vertical = Spacing.sm)) {
            items(packs, key = { it.id }) { pack ->
                ListItem(
                    headlineContent = { Text(pack.title) },
                    supportingContent = { Text("${pack.stickerCount} stickers") },
                    trailingContent = {
                        IconButton({ app.toggleLikedPack(pack.id) }) { Icon(DockIcons.HeartFilled, "Unlike pack") }
                    },
                    modifier = Modifier.clickableRow { onOpen(pack) },
                )
            }
        }
    }
}

@Composable
private fun StickersEmpty(query: String, kindFilter: KindFilter, vault: Boolean, host: app.stickerdock.host.HostActions,
                          onClearSearch: () -> Unit, onShowAll: () -> Unit) {
    val term = query.trim()
    when {
        term.isNotEmpty() -> EmptyState("Nothing for “$term”",
            if (kindFilter == KindFilter.ALL) "Check the spelling or try another word. A mood such as lol or sad works too."
            else "Nothing under ${kindFilter.label} matches. Search all your stickers, or try another word.",
            "Clear search" to onClearSearch,
            if (kindFilter == KindFilter.ALL) null else "Search all stickers" to onShowAll)
        kindFilter == KindFilter.SENT -> EmptyState("Nothing sent yet",
            "Stickers you send from StickerDock show up here, the newest first.",
            "Show all stickers" to onShowAll)
        kindFilter == KindFilter.FAVORITES -> EmptyState("Nothing liked yet",
            "Open a sticker and tap the heart to find it here again.",
            "Show all stickers" to onShowAll)
        kindFilter == KindFilter.ANIMATED -> EmptyState("No moving stickers yet",
            "Make one from a short video or GIF. It takes a few seconds.",
            if (vault) null else "Make a moving sticker" to host::createFromVideo, "Show all stickers" to onShowAll)
        else -> EmptyState("No still stickers yet",
            "Make one from a photo: we cut out the subject and you add the caption.",
            if (vault) null else "Make a sticker from a photo" to host::createFromPhoto, "Show all stickers" to onShowAll)
    }
}

/** How many saved stickers [SavedTrayBar] looks at; the newest 30 of each kind go, the count is for "of N". */
private const val SAVED_SCAN = 2000

/**
 * Liked → WhatsApp: one button that builds or refreshes the "Newest saved" packs from
 * the 30 newest liked stickers available on the phone, still and moving apart, and a line saying which ones go in. Adding goes through the
 * same host path as a pack's own Add to WhatsApp bar; one pack per tap, because WhatsApp confirms each itself.
 */
@Composable
private fun SavedTrayBar(app: AppModel, packs: List<PackInfo>, whatsApp: WhatsAppState, scope: CoroutineScope) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    val adult = app.adultEnabled
    val saved by remember(adult) {
        library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = SAVED_SCAN))
    }.collectAsState(emptyList())
    val lanes = remember(saved) { SavedTray.plan(saved) }
    if (lanes.isEmpty()) return
    val ready = lanes.filter { it.ready }
    val targets = whatsApp.targets.filter { it.ready }
    fun packOf(lane: SavedTray.Lane) = packs.firstOrNull { it.origin == Library.STARRED && it.kind == lane.kind && it.rating == lane.rating }
    // The next pack WhatsApp doesn't have everywhere yet; null once every lane is in every WhatsApp.
    val next = ready.firstOrNull { lane ->
        val inWhatsApp = packOf(lane)?.let { whatsApp.added[it.id] }.orEmpty()
        targets.any { it.id !in inWhatsApp }
    }
    // Whether the packs already hold exactly what the line above promises (packs changes whenever one of them does).
    val upToDate = remember(lanes, packs) {
        ready.all { lane -> packOf(lane)?.let { pack -> library.packStickers(pack.id).map { it.id } } == lane.stickerIds }
    }
    val send = rememberSingleClick {
        // Every lane's pack is brought up to date; WhatsApp then picks up packs it already has by itself.
        val packIds = ready.associateWith { library.syncSavedTray(it.kind, it.rating, it.stickerIds) }
        val lane = ready.firstOrNull { l -> targets.any { it.id !in whatsApp.added[packIds.getValue(l)].orEmpty() } }
        when {
            targets.isEmpty() -> scope.notify(snackbar, "Pack made from your liked stickers. No WhatsApp was found on this phone, see the WhatsApp tab.")
            lane == null -> scope.notify(snackbar, if (app.host.whatsAppFollowsEdits) "Updated. WhatsApp reloads the pack by itself." else "Updated. Add the pack again to update WhatsApp.")
            else -> {
                val packId = packIds.getValue(lane)
                val missing = targets.filter { it.id !in whatsApp.added[packId].orEmpty() }
                if (missing.size == 1) app.host.addToWhatsApp(packId, missing.first().id) else app.host.addToAllWhatsApps(packId)
            }
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.lg).clip(RoundedCornerShape(Radius.lg))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Text(SavedTray.summary(lanes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            ready.isEmpty() -> Unit
            // Nothing left to do: say so instead of offering a button that would change nothing.
            next == null && targets.isNotEmpty() && upToDate -> StatusPill("In WhatsApp ✓ · up to date",
                MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft)
            // Green like a pack's own bar: it means "goes to WhatsApp".
            else -> Button(send, Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = whatsAppButtonColors()) {
                // Two lines when it has to: "Add 18+ moving stickers to WhatsApp" is wider than a small phone at a large font.
                Text(savedTrayAction(next, ready.size, anyWhatsApp = targets.isNotEmpty()), style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** [next] is the lane WhatsApp still lacks somewhere, null when it has them all. */
private fun savedTrayAction(next: SavedTray.Lane?, readyLanes: Int, anyWhatsApp: Boolean): String = when {
    next == null && anyWhatsApp -> "Update in WhatsApp"
    next == null || readyLanes == 1 -> "Add to WhatsApp"
    else -> "Add ${if (next.rating == Rating.ADULT) "18+ " else ""}${if (next.kind == StickerKind.ANIMATED) "moving" else "still"} stickers to WhatsApp"
}

/** A new, empty pack: a name and whether it holds still or moving stickers (WhatsApp can't mix them). */
@Composable
private fun NewPackDialog(app: AppModel, onDone: (String?) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var moving by rememberSaveable { mutableStateOf(false) }
    val create = rememberSingleClick {
        onDone(app.library.createPack(name, if (moving) StickerKind.ANIMATED else StickerKind.STATIC, vault = app.vaultOpen))
    }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("New pack") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(name, { name = it.take(StickerRules.MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("Pack name") }, placeholder = { Text("e.g. Office pain") })
                Text("A WhatsApp pack holds only still or only moving stickers.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                PillTabs(listOf(false, true), moving, { if (it) "Moving" else "Still" }, { moving = it })
            }
        },
        confirmButton = { TextButton(create, enabled = name.isNotBlank()) { Text("Create pack") } },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } },
    )
}

internal fun Set<String>.toggle(id: String) = if (id in this) this - id else this + id

/** "1 sticker" / "3 stickers" — keeps the developer-looking "(s)" out of copy the user reads. */
internal fun stickerWord(count: Int) = if (count == 1) "sticker" else "stickers"

internal fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerSheet(app: AppModel, item: StickerItem, onDismiss: () -> Unit, onAddToPack: () -> Unit, onSelect: (() -> Unit)? = null, scope: CoroutineScope,
                 onRemoveFromPack: (() -> Unit)? = null) {
    val library = app.library
    val snackbar = LocalSnackbar.current
    // WhatsApp file names ("STK-2024…-WA0008") aren't names; start the field empty instead.
    val shownName = remember(item.id) { AutoTags.displayName(item.label) }
    // Typed-but-unsaved words survive rotation; they are stored when the sheet closes.
    var label by rememberSaveable(item.id) { mutableStateOf(shownName) }
    var tags by rememberSaveable(item.id) { mutableStateOf(item.tags) }
    var emojis by rememberSaveable(item.id) { mutableStateOf(item.emojis.replace(",", " ")) }
    val inPacks = remember(item.id) { library.packsContaining(item.id) }
    val close = {
        if (label != shownName || tags != item.tags || emojis != item.emojis.replace(",", " ")) {
            library.updateMeta(item.id, if (label.isBlank() && label == shownName) item.label else label, tags, emojis)
        }
        onDismiss()
    }
    // Open fully: half-open, the action row sat at the screen's bottom edge, under the navigation bar.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var editing by rememberSaveable(item.id) { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = close, sheetState = sheetState) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            // Hoisted above the preview so the big heart on the sticker and the Like action below share one state.
            var fav by remember(item.id) { mutableStateOf(item.favorite) }
            val toggleFav = {
                fav = !fav
                library.setFavorite(item.id, fav)
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(200.dp)) {
                    // Already open, so a tap does nothing more; a long press shares it, as on every other screen.
                    StickerTile(app.model(item), item.spokenName(inPacks.firstOrNull()?.name), Modifier.fillMaxSize(),
                        animated = item.kind == StickerKind.ANIMATED, onClick = {},
                        onLongClickLabel = StickerGestures.SHARE,
                        onLongClick = if (item.vault) null else ({ SendFirst.sendLocal(app, item.id); close() }))
                    // A big, obvious like toggle on the sticker itself (Sticker.ly-style), mirrored by the Like action below.
                    Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(40.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                        .clickable(onClickLabel = if (fav) "Unlike" else "Like", onClick = toggleFav),
                        contentAlignment = Alignment.Center) {
                        Icon(if (fav) DockIcons.HeartFilled else DockIcons.Heart, null, Modifier.size(22.dp),
                            tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (shownName.isNotBlank()) Text(shownName, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!item.vault) {
                Button(onClick = { SendFirst.sendLocal(app, item.id); close() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Send", style = MaterialTheme.typography.titleMedium)
                }
            }
            // The everyday actions as one row of labelled buttons (research: export and save were buried in menus).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SheetAction(if (fav) "Liked" else "Like", if (fav) DockIcons.HeartFilled else DockIcons.Heart, onClick = toggleFav)
                if (!item.vault) SheetAction("Share", DockIcons.Share) { app.host.shareStickersAsImages(listOf(item.id)) }
                if (!item.vault) SheetAction("Gallery", DockIcons.BringIn) { app.host.saveStickersToPhone(listOf(item.id)) }
                SheetAction("Pack", DockIcons.Plus, onAddToPack)
                // Opened from a pack page, the destructive action is about that pack: the sticker stays in My stickers.
                if (onRemoveFromPack != null) SheetAction("Remove", DockIcons.Minus, onRemoveFromPack)
                else SheetAction("Delete", DockIcons.Close) {
                    library.deleteStickers(listOf(item.id)); onDismiss()
                    scope.notify(snackbar, "Sticker deleted") { library.undoDelete(listOf(item.id)) }
                }
                StickerMoreMenu(app, listOf(item), scope, onAddToPack = onAddToPack, onSelect = onSelect, onDone = close)
            }
            // Naming is occasional work: keep the fields folded so the sticker and its actions fit on one screen.
            if (editing) {
                OutlinedTextField(label, { label = it.take(Tags.MAX_LABEL) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
                OutlinedTextField(tags, { tags = it.take(600) }, Modifier.fillMaxWidth(), label = { Text("Search words (Hinglish ok)") }, maxLines = 4)
                OutlinedTextField(emojis, { emojis = it }, Modifier.fillMaxWidth(), label = { Text("Emojis (up to 3)") }, singleLine = true)
            } else TextButton({ editing = true }, Modifier.fillMaxWidth()) { Text("Edit name, search words and emojis") }
            if (inPacks.isNotEmpty()) Text("In: " + inPacks.joinToString { it.name }, style = MaterialTheme.typography.bodySmall,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (item.rating == Rating.ADULT || item.vault) Text(listOfNotNull("18+".takeIf { item.rating == Rating.ADULT },
                "In your private vault".takeIf { item.vault }).joinToString(" · "), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** A round labelled action in the sticker sheet. */
@Composable
private fun SheetAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(Radius.md)).clickableRow(onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.pill)).background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface) }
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
                DropdownMenuItem({ Text(if (allFavorite) "Unlike stickers" else "Like stickers") }, {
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
                    if (hidden) ". Hidden until you turn on 18+ in Settings." else "") { library.restoreRatings(previous) }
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
                        (if (toVault) ", because vault stickers only go in vault packs" else "") + if (app.host.whatsAppFollowsEdits) ". WhatsApp updates those packs."
                        else ". If WhatsApp has those packs, add them again to update its copy.")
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
    var newName by rememberSaveable { mutableStateOf("") }
    // One result per dialog: a double tap on a pack or on Create must not add twice or make two packs.
    var finished by remember { mutableStateOf(false) }
    fun finish(message: () -> String?) { if (!finished) { finished = true; onDone(message()) } }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        title = { Text("Add ${stickers.size} to a pack") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                OutlinedTextField(newName, { newName = it.take(StickerRules.MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("New pack name") }, placeholder = { Text("e.g. Office pain") })
                if (packs.isNotEmpty()) Text("Or choose a pack", style = MaterialTheme.typography.labelLarge)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                    items(packs, key = { it.id }) { pack ->
                        ListItem(headlineContent = { Text(pack.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text("${pack.count}/30${if (pack.kind == StickerKind.ANIMATED) " · moving" else ""}") },
                            modifier = Modifier.clickableRow {
                                finish {
                                    val r = library.addToPack(pack.id, stickers.filter { it.kind == pack.kind }.map { it.id })
                                    "Added ${r.added.size} to ${pack.name}" + if (r.skipped.isNotEmpty()) " · ${r.skipped.size} skipped (${r.skipped.values.first()})" else ""
                                }
                            })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = newName.isNotBlank() && stickers.isNotEmpty(), onClick = {
                finish {
                    val created = library.autoPack(stickers.map { it.id }, newName.trim(), origin = "USER")
                    if (created.size == 1) "Pack created" else "Created ${created.size} packs"
                }
            }) { Text("Create pack") }
        },
        dismissButton = { TextButton({ onDone(null) }) { Text("Cancel") } },
    )
}
