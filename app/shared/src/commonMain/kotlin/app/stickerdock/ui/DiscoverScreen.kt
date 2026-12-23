package app.stickerdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import app.stickerdock.core.DeepLink
import app.stickerdock.core.DeepLinkInbox
import app.stickerdock.core.DeepLinks
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.FeedPager
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.MotionFilter
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DISCOVER_PAGE = 60
private const val PACK_PAGE = 20
/** Pack search answers in one go (the search function takes no offset). */
private const val PACK_SEARCH_ROWS = 40
private const val PLACEHOLDER_BANDS = 4
/** Rows left below the screen when the next page is asked for. */
private const val LOAD_AHEAD = 6
private const val LIST_MAX_AGE_MS = 10 * 60_000L
private const val SUGGESTED_STICKERS = 12
/** Room in the search field for a link; a search itself is cut to [SearchText.MAX]. */
private const val LINK_MAX = 120

private enum class DiscoverTab { BROWSE, PACKS }

/**
 * Discover: find something new to add. It opens on Browse ([discoverItems]): one featured pack, then a wall of big and
 * small stickers with a row of packs in it. Topics and the Still / Moving filter narrow all of it, and search too. The
 * full pack list is behind "All packs". A pack opens its page; a sticker opens its page on a tap and is shared on a
 * long press.
 */
@Composable
@OptIn(ExperimentalComposeUiApi::class)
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
        if (search.isNotEmpty()) { ui.noteSearch(search); tabChoice = DiscoverTab.BROWSE } else tabChoice = null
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
    val tab = tabChoice ?: DiscoverTab.BROWSE
    // The phone's Back undoes the search, then leaves the full pack list, before it leaves Discover.
    BackHandler(enabled = query.isNotBlank() || tab == DiscoverTab.PACKS) {
        if (query.isNotBlank()) { query = ""; search = "" }
        tabChoice = null
    }
    // Each list keeps its own place: "All packs" opens at the top, and Browse is where it was on the way back.
    val browseList = rememberLazyListState()
    val packList = rememberLazyListState()
    val list = if (tab == DiscoverTab.PACKS) packList else browseList

    // "For you" (TODO 13): stickers like the ones this person sends, likes and saves, and the moods picked on the
    // first-run page, chosen on the phone. "Top this week" is the same for everyone. Both only on the unfiltered page.
    LaunchedEffect(adult, refreshKey) {
        val fresh = pulling
        launch { ui.loadTop(adult, app.library.nowMillis(), LIST_MAX_AGE_MS, fresh) }
        val taste = withContext(Dispatchers.Default) { TasteSource.read(app, adult) }
        ui.loadForYou(taste.chosen, adult, ForYou.day(app.library.nowMillis()), fresh, taste::signals, taste::owns)
    }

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
    val nearEnd by remember(list) { derivedStateOf {
        val info = list.layoutInfo
        (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - LOAD_AHEAD
    } }
    LaunchedEffect(pager, packPager, tab, nearEnd, feed.items.size, packFeed.items.size) {
        if (nearEnd) { if (tab == DiscoverTab.PACKS) packPager.loadMore() else pager.loadMore() }
    }

    val packsEmpty = packFeed.loaded && !packFeed.loading && packFeed.error == null && packFeed.items.isEmpty()
    val stickersEmpty = feed.loaded && !feed.loading && feed.error == null && feed.items.isEmpty()
    val narrowed = searching || category != null || motion != MotionFilter.ALL
    val deadEnd = narrowed && packsEmpty && (tab == DiscoverTab.PACKS || stickersEmpty)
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
    fun save(sticker: RemoteSticker) = gated(sticker) { noteUse(); SendFirst.saveRemote(app, sticker, scope, snackbar) }
    /** The row or wall [sticker] stands in, so its page can swipe on through it. The wall wins: it is the longest. */
    fun rowOf(sticker: RemoteSticker): List<RemoteSticker> =
        listOf(feed.items, ui.forYou?.stickers.orEmpty(), ui.top?.stickers?.rows.orEmpty(), newest)
            .firstOrNull { row -> row.any { it.id == sticker.id } }?.let { DiscoverRules.stickers(it, app.adultEnabled) }.orEmpty()
    fun openPack(pack: RemotePack) { noteUse(); ui.keep(pack); onOpenPack(pack) }
    val tile: @Composable (RemoteSticker, Modifier, Boolean) -> Unit = { sticker, size, square ->
        // Tap = the sticker's page, long press = share it now, Save (a TalkBack action too). 18+ asks for age first.
        StickerTile(client.imageUrl(sticker.filePath), sticker.caption ?: "Sticker", size, animated = sticker.animated,
            blurred = sticker.adult && !adult, square = square,
            onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
            onSave = { save(sticker) },
            onClick = { gated(sticker) { noteUse(); ui.keep(sticker, rowOf(sticker)); onOpenSticker(sticker) } },
            onLongClick = { gated(sticker) { if (!sending) { noteUse(); SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it } } } })
    }
    fun tabLabel(t: DiscoverTab): String {
        val label = if (t == DiscoverTab.PACKS) "Packs" else if (searching) "Stickers" else "Browse"
        if (!searching) return label
        val state: FeedPager.State<*> = if (t == DiscoverTab.PACKS) packFeed else feed
        if (!state.loaded || state.error != null) return label
        return "$label · ${state.items.size}${if (state.end) "" else "+"}"
    }

    // Chosen once per list, so a pack does not leave its place at the top while it is being added.
    val featured = remember(packPager, packFeed.items.firstOrNull()?.id, category) {
        featuredPack(packFeed.items, category) { app.library.packByRemote(it.id) != null }
    }
    val forYou = ui.forYou
    // Filtered again when drawn: turning 18+ off must clear the row before the new one arrives.
    val mine = if (category == null && motion == MotionFilter.ALL) DiscoverRules.stickers(forYou?.stickers.orEmpty(), adult) else emptyList()
    val top = ui.top?.takeIf { category == null && motion == MotionFilter.ALL }
    val topStickers = DiscoverRules.stickers(top?.stickers?.rows.orEmpty(), adult).takeIf { it.size >= TOP_MIN }.orEmpty()
    val topPacks = DiscoverRules.packs(top?.packs?.rows.orEmpty(), adult).takeIf { it.size >= TOP_MIN }.orEmpty()
    val browse = remember(packFeed.items, feed.items, searching, featured, mine.isEmpty(), topStickers.isEmpty(), topPacks.isEmpty()) {
        discoverItems(packFeed.items, feed.items, searching, featured, forYou = mine.isNotEmpty(),
            topStickers = topStickers.isNotEmpty(), topPacks = topPacks.isNotEmpty())
    }
    val packsWaiting = packFeed.items.isEmpty() && packFeed.error == null && (packFeed.loading || !packFeed.loaded)
    val stickersWaiting = feed.items.isEmpty() && feed.error == null && (feed.loading || !feed.loaded)

    PullToRefreshBox(pulling, onRefresh = { pulling = true; refreshKey++ }, modifier = modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                // The field and what it offers are one focus area. With a mouse or a keyboard a press moves the focus
                // to what was pressed; watching the field alone closed the recent searches under the pointer, before
                // the press on one of them (or on its ×) could count.
                Column(Modifier.onFocusChanged { focused = it.hasFocus }, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    SearchPill(query, { typed ->
                        // A pasted pack link or pack code opens that pack instead of searching for it.
                        val link = DeepLinks.fromSearch(typed)
                        // A Telegram link typed by hand is whole only when Search is pressed: any part of a name is a name.
                        val pasted = link !is DeepLink.Telegram || typed.length > query.length + 1
                        if (link != null && pasted) { query = ""; DeepLinkInbox.open(link) } else query = typed.take(LINK_MAX)
                    }, "Search, or paste a pack code", onSearch = {
                        val link = DeepLinks.fromSearch(query)
                        if (link != null) { query = ""; DeepLinkInbox.open(link) } else runSearch(query)
                    })
                    // In the field with nothing typed: what you searched before, or moods to try. Never a blank start.
                    if (focused && query.isBlank()) {
                        if (ui.history.isNotEmpty()) RecentSearches(ui.history, onPick = ::runSearch, onRemove = ui::forgetSearch,
                            onClear = ui::clearHistory, modifier = Modifier.bleed(Spacing.lg))
                        else MoodChips(::runSearch, Modifier.bleed(Spacing.lg))
                    }
                }
                // One row of filters: still or moving, then the topics. It bleeds to the screen edge, under the side
                // padding. Both apply to packs, stickers and search alike.
                ChipRow(DISCOVER_CATEGORIES, selected = { category == it.first }, label = { it.second },
                    onClick = { (key, _) -> if (key == "adult" && !adult) askAge = true else category = key },
                    modifier = Modifier.bleed(Spacing.lg), lead = { TypeChip(motion, { motion = it }) })
                // Browse already mixes packs and stickers, so it needs no tabs; a search and the full pack list do.
                if (searching || tab == DiscoverTab.PACKS) PillTabs(DiscoverTab.entries, tab, ::tabLabel, { tabChoice = it })
                val packsFailed = packFeed.error != null && packFeed.items.isEmpty()
                val stickersFailed = feed.error != null && feed.items.isEmpty()
                // One tap retries whatever failed, so the other half is not still broken afterwards.
                val retry = {
                    if (packFeed.error != null) scope.launch { packPager.retry() }
                    if (feed.error != null) scope.launch { pager.retry() }
                    Unit
                }
                when {
                    packsFailed && (stickersFailed || tab == DiscoverTab.PACKS) -> LoadFailed(retry)
                    tab == DiscoverTab.BROWSE && stickersFailed -> LoadFailed(retry, text = "Couldn't load stickers. Check your connection.")
                    tab == DiscoverTab.BROWSE && packsFailed -> LoadFailed(retry, text = "Couldn't load packs. Check your connection.")
                    deadEnd -> NothingFound(
                        what = if (tab == DiscoverTab.PACKS) "packs" else "stickers", search = search,
                        filtered = category != null || motion != MotionFilter.ALL,
                        onClearFilters = { category = null; motion = MotionFilter.ALL },
                        // The other tab may have what this one lacks.
                        other = if (tab == DiscoverTab.PACKS && feed.items.isNotEmpty())
                            "See stickers" to { tabChoice = DiscoverTab.BROWSE } else null,
                        onMood = ::runSearch, hasNewest = suggested.isNotEmpty())
                    tab == DiscoverTab.PACKS && packsEmpty -> Text("No packs here yet. New ones are built from fresh stickers every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    tab == DiscoverTab.BROWSE && stickersEmpty && !packsWaiting -> Text(when {
                        searching -> "No stickers for “$search” yet, only packs."
                        packsEmpty -> "Nothing here yet. New stickers arrive every day."
                        else -> "Only packs here so far. New stickers arrive every day."
                    }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tab == DiscoverTab.PACKS) {
            // Placeholder rows while the first page is on its way.
            if (packsWaiting) items(3, key = { "pack-wait-$it" }) { PackRowPlaceholder(Modifier.bleed(Spacing.lg)) }
            items(packFeed.items, key = { "pack-${it.id}" }) { pack ->
                DiscoverPackRow(app, pack, scope, Modifier.bleed(Spacing.lg), blurred = pack.adult && !adult, divider = true) { openPack(pack) }
            }
            if (packFeed.items.isNotEmpty()) item(key = "pack-footer") {
                ListFooter(packFeed, onRetry = { scope.launch { packPager.retry() } },
                    end = if (searching) "That's every pack for “$search”." else "That's every pack for now. Pull down for new ones.")
            }
        } else {
            if (packsWaiting && !searching) item(key = "featured-wait") { FeaturedPlaceholder() }
            items(browse, key = { it.key }, contentType = { it::class }) { item ->
                when (item) {
                    is DiscoverItem.Featured -> Column {
                        SectionRow("Fresh pack", action = "All packs", onAction = { tabChoice = DiscoverTab.PACKS })
                        FeaturedPackCard(app, item.pack, scope) { openPack(item.pack) }
                    }
                    DiscoverItem.ForYou -> forYou?.let { pick ->
                        ForYouRow(pick, mine, onSeeAll = { pick.terms.firstOrNull()?.let(::runSearch) }) { sticker, size -> tile(sticker, size, true) }
                    }
                    DiscoverItem.TopStickers -> TopStickersRow(top?.stickers?.days ?: 7, topStickers) { sticker, size -> tile(sticker, size, true) }
                    DiscoverItem.TopPacks -> PackShelf(app, TopText.packs(top?.packs?.days ?: 7), topPacks, scope, onSeeAll = null,
                        ranked = true, onOpen = ::openPack)
                    DiscoverItem.StickersTitle -> Column(Modifier.padding(top = Spacing.xs)) {
                        SectionRow(if (searching) "Stickers" else "Top stickers")
                        if (!app.heldToShare) Text(StickerGestures.HINT, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    is DiscoverItem.Wall -> StickerBand(item.block, onSave = ::save, tile = tile)
                    is DiscoverItem.Packs -> PackShelf(app, if (searching) "Packs" else "More packs", item.packs, scope,
                        onSeeAll = { tabChoice = DiscoverTab.PACKS }, onOpen = ::openPack)
                }
            }
            if (stickersWaiting) items(PLACEHOLDER_BANDS, key = { "wait-$it" }) { BandPlaceholder() }
            if (feed.items.isNotEmpty()) item(key = "feed-footer") {
                ListFooter(feed, onRetry = { scope.launch { pager.retry() } },
                    end = if (searching) "That's everything for “$search”." else "You've seen everything here. Pull down for new ones.")
            }
        }
        // Shown under "nothing found" on either tab; these are stickers, so they open and share like the rest.
        items(stickerBlocks(suggested, mixed = false), key = { "new-${it.key}" }) { block -> StickerBand(block, onSave = ::save, tile = tile) }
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

/** The end of a loaded list: loading more, a retry, or that this was all. */
@Composable
private fun ListFooter(state: FeedPager.State<*>, onRetry: () -> Unit, end: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = Spacing.md), contentAlignment = Alignment.Center) {
        when {
            state.error != null -> TextButton(onRetry, Modifier.heightIn(min = 48.dp)) { Text("Couldn't load more · Try again") }
            state.loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            state.end -> Text(end, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
