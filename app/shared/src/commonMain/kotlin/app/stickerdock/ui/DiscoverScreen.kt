package app.stickerdock.ui

import app.stickerdock.core.DeepLink
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.DeepLinks
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.FeedPager
import app.stickerdock.discover.MotionFilter
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DISCOVER_PAGE = 60
private const val PACK_PAGE = 20
/** Pack search answers in one go (the search function takes no offset). */
private const val PACK_SEARCH_ROWS = 40
private const val PLACEHOLDER_TILES = 12
private const val LIST_MAX_AGE_MS = 10 * 60_000L
private const val SUGGESTED_STICKERS = 12

private enum class DiscoverTab(val label: String) { PACKS("Packs"), STICKERS("Stickers") }

/**
 * Discover: search, category chips, Packs / Stickers, and the Still / Moving filter. The chips and the filter apply
 * to both tabs and to search. A pack opens its page; a sticker opens its page on a tap and is shared on a long press.
 */
@Composable
fun DiscoverScreen(app: AppModel, modifier: Modifier, scope: CoroutineScope, onOpenPack: (RemotePack) -> Unit,
                   onOpenSticker: (RemoteSticker) -> Unit) {
    val client = app.discover
    val ui = app.discoverUi
    val snackbar = LocalSnackbar.current
    if (!client.configured) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState("Discover is warming up",
                "Fresh AI-made reaction stickers and packs appear here once the StickerDock feed is connected. " +
                    "Everything else works offline.")
        }
        return
    }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var motion by rememberSaveable { mutableStateOf(MotionFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var tabChoice by rememberSaveable { mutableStateOf<DiscoverTab?>(null) }
    var focused by remember { mutableStateOf(false) }
    var askAge by remember { mutableStateOf(false) }
    // What the user was doing when the 18+ gate appeared; it runs once they confirm, so the gate costs no extra tap.
    var afterAge by remember { mutableStateOf<(() -> Unit)?>(null) }
    var sending by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    var pulling by remember { mutableStateOf(false) }
    val adult = app.adultEnabled
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    // 18+ can be switched off in Settings while its chip is selected here: leave the 18+ category with it.
    LaunchedEffect(adult) { if (!adult && category == "adult") category = null }
    // Typing settles for 350 ms before the list switches, so results don't blank out on every keystroke. What is sent
    // is trimmed and capped; a blank field is never a search.
    var search by remember { mutableStateOf(SearchText.clean(query)) }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(350); search = SearchText.clean(query) }
    val searching = search.isNotEmpty()

    /** Runs [text] as a search right away (a recent search, a mood, a tag) and remembers it. */
    fun runSearch(text: String) {
        query = text.take(SearchText.MAX)
        search = SearchText.clean(text)
        keyboard?.hide(); focus.clearFocus()
        if (search.isNotEmpty()) ui.noteSearch(search)
    }
    /** A search that led somewhere (opened, sent, saved) is worth remembering even if Search was never pressed. */
    fun noteUse() { if (searching) ui.noteSearch(search) }

    // A tag or a category another screen asked for (sticker page tags, a pack page's "More in …").
    val request = ui.request
    LaunchedEffect(request) {
        if (request == null) return@LaunchedEffect
        ui.request = null
        category = request.category?.takeIf { it != "adult" || adult }
        motion = MotionFilter.ALL
        query = request.query.take(SearchText.MAX)
        search = SearchText.clean(request.query)
        if (search.isNotEmpty()) { ui.noteSearch(search); tabChoice = DiscoverTab.STICKERS } else tabChoice = null
    }

    // One pager per list and filter set, kept in DiscoverUi so a pack page or another tab doesn't lose your place.
    // A pager outlives this screen, so it holds the filter values it was made for, not this screen's state.
    val filters = listOf(category, motion, search, adult)
    val pager = remember(filters) {
        val (inCategory, inMotion, words) = Triple(category, motion, search)
        ui.stickerPager(filters) {
            FeedPager<RemoteSticker>(DISCOVER_PAGE, { it.id }) { offset, limit ->
                if (words.isNotEmpty()) ui.search.searchStickers(words, adult, inCategory, inMotion, offset, limit)
                else ui.search.feed(adult, inCategory, inMotion, offset, limit)
            }
        }
    }
    val feed by pager.state.collectAsState()
    val packPager = remember(filters) {
        val (inCategory, inMotion, words) = Triple(category, motion, search)
        ui.packPager(filters) {
            FeedPager<RemotePack>(PACK_PAGE, { it.id }) { offset, limit ->
                when {
                    words.isEmpty() -> ui.search.packs(adult, inCategory, inMotion, offset, limit)
                    offset > 0 -> emptyList()
                    else -> ui.search.searchPacks(words, adult, inCategory, inMotion, PACK_SEARCH_ROWS)
                }
            }
        }
    }
    val packFeed by packPager.state.collectAsState()
    LaunchedEffect(packFeed.items, adult) { ui.loadPreviews(packFeed.items, adult) }
    // Packs first (the leading app's home is a pack feed); a catalogue or a search with no packs opens on stickers.
    val tab = tabChoice ?: if (packFeed.loaded && packFeed.items.isEmpty() && packFeed.error == null) DiscoverTab.STICKERS
        else DiscoverTab.PACKS
    val grid = rememberLazyGridState()

    LaunchedEffect(pager, packPager, refreshKey) {
        // A list that is already there stays (coming back from a page); a pull, a first visit, a failed load or a
        // list older than ten minutes fetches.
        val now = app.library.nowMillis()
        val fresh = pulling || now - ui.listsLoadedAt > LIST_MAX_AGE_MS
        fun <T> stale(state: FeedPager.State<T>) = fresh || !state.loaded || (state.error != null && state.items.isEmpty())
        val packsStale = stale(packPager.state.value)
        val stickersStale = stale(pager.state.value)
        if (packsStale || stickersStale) ui.listsLoadedAt = now
        launch { if (packsStale) packPager.refresh() }
        if (stickersStale) pager.refresh()
        pulling = false
    }
    val nearEnd by remember { derivedStateOf {
        val info = grid.layoutInfo
        (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 12
    } }
    LaunchedEffect(pager, packPager, tab, nearEnd, feed.items.size, packFeed.items.size) {
        if (nearEnd) { if (tab == DiscoverTab.PACKS) packPager.loadMore() else pager.loadMore() }
    }

    val packsEmpty = packFeed.loaded && !packFeed.loading && packFeed.error == null && packFeed.items.isEmpty()
    val stickersEmpty = feed.loaded && !feed.loading && feed.error == null && feed.items.isEmpty()
    val narrowed = searching || category != null || motion != MotionFilter.ALL
    val deadEnd = narrowed && (if (tab == DiscoverTab.PACKS) packsEmpty else stickersEmpty)
    // Never a dead end: under "nothing for …" come the moods and the newest stickers.
    var newest by remember { mutableStateOf(emptyList<RemoteSticker>()) }
    LaunchedEffect(deadEnd, adult) {
        if (!deadEnd) return@LaunchedEffect
        newest = try {
            ui.search.feed(adult, limit = SUGGESTED_STICKERS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
    }
    val suggested = if (deadEnd) DiscoverRules.stickers(newest, adult) else emptyList()

    fun gated(sticker: RemoteSticker, action: () -> Unit) {
        if (sticker.adult && !adult) { afterAge = action; askAge = true } else action()
    }
    val tile: @Composable (RemoteSticker) -> Unit = { sticker ->
        // Tap = the sticker's page, long press = share it now, ★ = save (a TalkBack action). 18+ asks for age first.
        StickerTile(client.imageUrl(sticker.filePath), sticker.caption ?: "Sticker", animated = sticker.animated,
            blurred = sticker.adult && !adult,
            onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
            onSave = { gated(sticker) { noteUse(); SendFirst.saveRemote(app, sticker, scope, snackbar) } },
            onClick = { gated(sticker) { noteUse(); ui.keep(sticker); onOpenSticker(sticker) } },
            onLongClick = { gated(sticker) { if (!sending) { noteUse(); SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it } } } })
    }
    fun tabLabel(t: DiscoverTab): String {
        if (!searching) return t.label
        val state: FeedPager.State<*> = if (t == DiscoverTab.PACKS) packFeed else feed
        if (!state.loaded || state.error != null) return t.label
        return "${t.label} · ${state.items.size}${if (state.end) "" else "+"}"
    }

    PullToRefreshBox(pulling, onRefresh = { pulling = true; refreshKey++ }, modifier = modifier.fillMaxSize()) {
    LazyVerticalGrid(GridCells.Adaptive(80.dp), Modifier.fillMaxSize(), state = grid,
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                // The field and what it offers are one focus area. With a mouse or a keyboard a press moves the focus
                // to what was pressed; watching the field alone closed the recent searches under the pointer, before
                // the press on one of them (or on its ×) could count.
                Column(Modifier.onFocusChanged { focused = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    SearchPill(query, { typed ->
                        // A pasted pack link or pack code opens that pack instead of searching for it.
                        val link = DeepLinks.fromSearch(typed)
                        if (link != null) { query = ""; DeepLinkInbox.open(link) } else query = typed.take(SearchText.MAX)
                    }, "Search, or paste a pack code", onSearch = { runSearch(query) })
                    // In the field with nothing typed: what you searched before, or moods to try. Never a blank start.
                    if (focused && query.isBlank()) {
                        if (ui.history.isNotEmpty()) RecentSearches(ui.history, onPick = ::runSearch, onRemove = ui::forgetSearch,
                            onClear = ui::clearHistory, modifier = Modifier.bleed(Spacing.lg))
                        else MoodChips(::runSearch, Modifier.bleed(Spacing.lg))
                    }
                }
                // Chips bleed to the screen edge, under the grid's side padding.
                ChipRow(DISCOVER_CATEGORIES, selected = { category == it.first }, label = { it.second },
                    onClick = { (key, _) -> if (key == "adult" && !adult) askAge = true else category = key },
                    modifier = Modifier.bleed(Spacing.lg))
                // Still or moving is one chip beside the tabs, so the first stickers sit a row higher (screen review 9 Dec).
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    PillTabs(DiscoverTab.entries, tab, ::tabLabel, { tabChoice = it }, Modifier.weight(1f))
                    TypeChip(motion, { motion = it })
                }
                val failed = if (tab == DiscoverTab.PACKS) packFeed.error != null && packFeed.items.isEmpty()
                    else feed.error != null && feed.items.isEmpty()
                when {
                    // One tap retries whatever failed, so the other tab is not still broken afterwards.
                    failed -> LoadFailed({
                        if (packFeed.error != null) scope.launch { packPager.retry() }
                        if (feed.error != null) scope.launch { pager.retry() }
                    })
                    deadEnd -> NothingFound(
                        what = if (tab == DiscoverTab.PACKS) "packs" else "stickers", search = search,
                        filtered = category != null || motion != MotionFilter.ALL,
                        onClearFilters = { category = null; motion = MotionFilter.ALL },
                        // The other tab may have what this one lacks.
                        other = when {
                            tab == DiscoverTab.PACKS && feed.items.isNotEmpty() -> "See stickers" to { tabChoice = DiscoverTab.STICKERS }
                            tab == DiscoverTab.STICKERS && packFeed.items.isNotEmpty() -> "See packs" to { tabChoice = DiscoverTab.PACKS }
                            else -> null
                        },
                        onMood = ::runSearch, hasNewest = suggested.isNotEmpty())
                    tab == DiscoverTab.PACKS && packsEmpty -> Text("No packs here yet. New ones are built from fresh stickers every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    tab == DiscoverTab.STICKERS && stickersEmpty -> Text("Nothing here yet. New stickers arrive every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    tab == DiscoverTab.STICKERS && feed.items.isNotEmpty() && !app.heldToShare -> Text(StickerGestures.HINT,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tab == DiscoverTab.PACKS) {
            // Placeholder rows while the first page is on its way.
            if (packFeed.items.isEmpty() && packFeed.error == null && (packFeed.loading || !packFeed.loaded)) {
                items(3, key = { "pack-wait-$it" }, span = { GridItemSpan(maxLineSpan) }) { PackRowPlaceholder(Modifier.bleed(Spacing.lg)) }
            }
            items(packFeed.items, key = { "pack-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { pack ->
                DiscoverPackRow(app, pack, Modifier.bleed(Spacing.lg), blurred = pack.adult && !adult, divider = true) {
                    noteUse(); ui.keep(pack); onOpenPack(pack)
                }
            }
            if (packFeed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "pack-footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = Spacing.md), contentAlignment = Alignment.Center) {
                    when {
                        packFeed.error != null -> TextButton({ scope.launch { packPager.retry() } }) { Text("Couldn't load more · Try again") }
                        packFeed.loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        packFeed.end -> Text(if (searching) "That's every pack for “$search”." else "That's every pack for now. Pull down for new ones.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            if (feed.items.isEmpty() && feed.error == null && (feed.loading || !feed.loaded)) {
                items(PLACEHOLDER_TILES, key = { "wait-$it" }) { StickerTilePlaceholder() }
            }
            items(feed.items, key = { it.id }) { sticker -> tile(sticker) }
            if (feed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "feed-footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = Spacing.md), contentAlignment = Alignment.Center) {
                    when {
                        feed.error != null -> TextButton({ scope.launch { pager.retry() } }) { Text("Couldn't load more · Try again") }
                        feed.loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        feed.end -> Text(if (searching) "That's everything for “$search”." else "You've seen everything here. Pull down for new ones.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        // Shown under "nothing found" on either tab; these are stickers, so they open and share like the rest.
        items(suggested, key = { "new-${it.id}" }) { sticker -> tile(sticker) }
    }
    }

    if (askAge) AgeGateDialog(
        onConfirm = {
            app.setAdult(true); askAge = false
            val resume = afterAge; afterAge = null
            if (resume != null) resume() else category = "adult"
        },
        onDismiss = { askAge = false; afterAge = null })
}

/** The no-results block: says what was not found, then offers ways on (fewer filters, the other tab, moods, new stickers). */
@Composable
private fun NothingFound(what: String, search: String, filtered: Boolean, onClearFilters: () -> Unit,
                         other: Pair<String, () -> Unit>?, onMood: (String) -> Unit, hasNewest: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(if (search.isNotEmpty()) "No $what for “$search” yet." else "No $what here yet.",
            style = MaterialTheme.typography.titleMedium)
        if (filtered || other != null) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (filtered) OutlinedButton(onClearFilters, Modifier.heightIn(min = 48.dp)) { Text("Clear filters") }
            other?.let { (label, action) -> OutlinedButton(action, Modifier.heightIn(min = 48.dp)) { Text(label) } }
        }
        Text("Try a mood", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        MoodChips(onMood, Modifier.bleed(Spacing.lg))
        if (hasNewest) Text("Newest stickers", Modifier.padding(top = Spacing.sm), style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The quick look at a Discover pack that Home's pack rows open: save it, add it to WhatsApp, share single stickers.
 * The full page (credit, report, more like this) is one tap away. A sticker opens its page through [onOpenSticker];
 * without one, a tap shares it like a long press does.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PackPreviewSheet(app: AppModel, pack: RemotePack, onDismiss: () -> Unit, onSaved: (String) -> Unit, scope: CoroutineScope,
                              onOpenSticker: ((RemoteSticker) -> Unit)? = null) {
    val client = app.discover
    val snackbar = LocalSnackbar.current
    var items by remember { mutableStateOf(emptyList<RemoteSticker>()) }
    var saving by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    val saveScope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(pack.id) { items = runCatching { client.packStickers(pack.id) }.getOrDefault(emptyList()) }
    // An 18+ pack never opens (its stickers would show unblurred) until the viewer has confirmed their age.
    if (pack.adult && !app.adultEnabled) {
        AgeGateDialog(onConfirm = { app.setAdult(true) }, onDismiss = onDismiss)
        return
    }
    fun save(addToWhatsApp: Boolean) {
        if (saving) return
        saving = true
        saveScope.launch {
            val id = try {
                withContext(Dispatchers.Default) { app.saver.savePack(pack) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                scope.notify(snackbar, "Couldn't save this pack. Try again.")
                return@launch
            } finally {
                saving = false
            }
            if (addToWhatsApp) {
                onDismiss()
                app.host.addToAllWhatsApps(id)
            } else onSaved(id)
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(pack.title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        // Root opens the pack's page for a pack link, so the sheet needs no navigation of its own.
                        DropdownMenuItem({ Text("Open the full page") }, {
                            menu = false; onDismiss()
                            app.discoverUi.keep(pack); DeepLinkInbox.open(DeepLink.Pack(pack.id))
                        })
                        DropdownMenuItem({ Text("Copy pack code") }, {
                            menu = false
                            clipboard.setText(AnnotatedString(pack.id))
                            scope.notify(snackbar, "Pack code copied. Anyone can paste it into Discover search.")
                        })
                        DropdownMenuItem({ Text("Report") }, { menu = false; reportOpen = true })
                    }
                }
            }
            Text(buildString {
                append("${pack.stickerCount} ${stickerWord(pack.stickerCount)}")
                if (pack.animated) append(" · moving")
                pack.category?.let { append(" · ").append(it.replaceFirstChar(Char::uppercase)) }
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            pack.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            // One obvious action (research: "Add to WhatsApp" is what people came for); saving alone is secondary.
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(enabled = !saving, onClick = { save(true) }, modifier = Modifier.weight(1.4f).height(48.dp),
                    colors = whatsAppButtonColors()) {
                    Text(if (saving) "Saving…" else "Add to WhatsApp", maxLines = 1)
                }
                OutlinedButton(enabled = !saving, onClick = { save(false) }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Save only", maxLines = 1)
                }
            }
            Text("Saved packs get new stickers as they're added." + when {
                    app.heldToShare -> ""
                    onOpenSticker != null -> " " + StickerGestures.HINT
                    else -> " Tap or hold a sticker to share it."
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (reportOpen) ReportDialog(app, "pack", pack.id, scope, onDone = {}, onDismiss = { reportOpen = false })
            fun share(s: RemoteSticker) { if (!sending) SendFirst.sendRemote(app, s, scope, snackbar) { sending = it } }
            LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(items, key = { it.id }) { s ->
                    StickerTile(client.imageUrl(s.filePath), s.caption ?: "Sticker", animated = s.animated,
                        onClickLabel = if (onOpenSticker != null) StickerGestures.OPEN else StickerGestures.SHARE,
                        onLongClickLabel = StickerGestures.SHARE,
                        onSave = { SendFirst.saveRemote(app, s, scope, snackbar) },
                        onClick = {
                            if (onOpenSticker == null) share(s)
                            else { onDismiss(); app.discoverUi.keep(s); onOpenSticker(s) }
                        },
                        onLongClick = { share(s) })
                }
            }
        }
    }
}

@Composable
fun AgeGateDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss,
        title = { Text("18+ stickers") },
        text = {
            Text("This section has adult humour, with double meanings and savage, dark jokes. No nudity. " +
                "Confirm you are 18 or older to see it. You can turn it off any time in Settings.")
        },
        confirmButton = { TextButton(onConfirm) { Text("I'm 18 or older") } },
        dismissButton = { TextButton(onDismiss) { Text("Not now") } })
}
