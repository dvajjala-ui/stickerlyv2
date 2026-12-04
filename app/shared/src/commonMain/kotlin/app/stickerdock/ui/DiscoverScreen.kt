package app.stickerdock.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.stickerdock.discover.FeedPager
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DISCOVER_PAGE = 60
private const val PACK_PAGE = 20

private enum class DiscoverTab(val label: String) { PACKS("Packs"), STICKERS("Stickers") }

/** Lets a full-width child (chips, pack rows) run under the grid's side padding to the screen edge. */
private fun Modifier.bleed(side: androidx.compose.ui.unit.Dp) = layout { measurable, constraints ->
    val extra = (side * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

// Owner decision 2026-12-03: no animal lane — the worker no longer makes plain animal stickers.
private val CATEGORIES = listOf(
    null to "Trending", "reactions" to "Reactions", "memes" to "Memes", "funny" to "Funny", "hinglish" to "Hinglish",
    "movies" to "Movies", "songs" to "Songs", "office" to "Office", "relationship" to "Relationship",
    "festivals" to "Festivals", "baby" to "Cute", "dark" to "Dark", "adult" to "18+",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverScreen(app: AppModel, modifier: Modifier, onPackSaved: (String) -> Unit, scope: CoroutineScope) {
    val client = app.discover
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
    var query by rememberSaveable { mutableStateOf("") }
    var tabChoice by rememberSaveable { mutableStateOf<DiscoverTab?>(null) }
    var openSticker by remember { mutableStateOf<RemoteSticker?>(null) }
    var openPack by remember { mutableStateOf<RemotePack?>(null) }
    var askAge by remember { mutableStateOf(false) }
    // What the user was doing when the 18+ gate appeared; it runs once they confirm, so the gate costs no extra tap.
    var afterAge by remember { mutableStateOf<(() -> Unit)?>(null) }
    var sending by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    var pulling by remember { mutableStateOf(false) }
    val adult = app.adultEnabled
    // Typing settles for 350 ms before the list switches, so results don't blank out on every keystroke.
    var search by remember { mutableStateOf(query.trim()) }
    LaunchedEffect(query) { if (query.isNotBlank()) delay(350); search = query.trim() }
    // One pager per list; search has no offset parameter, so it asks for more rows and drops the ones shown.
    val pager = remember(category, search, adult) {
        FeedPager<RemoteSticker>(DISCOVER_PAGE, { it.id }) { offset, limit ->
            if (search.isNotBlank()) client.search(search, adult, limit = offset + limit).drop(offset)
            else client.feed(adult || category == "adult", category, offset = offset, limit = limit)
        }
    }
    val feed by pager.state.collectAsState()
    // Packs page 20 at a time; search matches pack titles, the category chip filters both tabs.
    val packPager = remember(category, search, adult) {
        FeedPager<RemotePack>(PACK_PAGE, { it.id }) { offset, limit ->
            client.packs(adult || category == "adult", limit, category, offset, search.ifBlank { null })
        }
    }
    val packFeed by packPager.state.collectAsState()
    // Packs first (the leading app's home is a pack feed); a catalogue with no packs yet opens on stickers instead.
    val tab = tabChoice ?: if (packFeed.loaded && packFeed.items.isEmpty() && packFeed.error == null) DiscoverTab.STICKERS
        else DiscoverTab.PACKS
    val grid = rememberLazyGridState()

    LaunchedEffect(pager, packPager, refreshKey) {
        launch { packPager.refresh() }
        pager.refresh()
        pulling = false
    }
    val nearEnd by remember { derivedStateOf {
        val info = grid.layoutInfo
        (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 12
    } }
    LaunchedEffect(pager, packPager, tab, nearEnd, feed.items.size, packFeed.items.size) {
        if (nearEnd) { if (tab == DiscoverTab.PACKS) packPager.loadMore() else pager.loadMore() }
    }

    PullToRefreshBox(pulling, onRefresh = { pulling = true; refreshKey++ }, modifier = modifier.fillMaxSize()) {
    LazyVerticalGrid(GridCells.Adaptive(80.dp), Modifier.fillMaxSize(), state = grid,
        contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                SearchPill(query, { typed ->
                    // A pasted pack link or pack code opens that pack instead of searching for it.
                    val link = DeepLinks.fromSearch(typed)
                    if (link != null) { query = ""; DeepLinkInbox.open(link) } else query = typed
                }, "Search, or paste a pack code")
                // Chips bleed to the screen edge, under the grid's side padding.
                ChipRow(CATEGORIES, selected = { category == it.first }, label = { it.second },
                    onClick = { (key, _) -> if (key == "adult" && !adult) askAge = true else category = key },
                    modifier = Modifier.bleed(Spacing.lg))
                PillTabs(DiscoverTab.entries, tab, { it.label }, { tabChoice = it })
                if (tab == DiscoverTab.PACKS) {
                    if (packFeed.loading && packFeed.items.isEmpty() && !pulling) LoadingState("Loading packs…")
                    if (packFeed.error != null && packFeed.items.isEmpty())
                        InlineError("Couldn't load packs. Check your connection.") { scope.launch { packPager.retry() } }
                    if (packFeed.loaded && packFeed.error == null && packFeed.items.isEmpty() && !packFeed.loading) Text(
                        if (search.isNotBlank()) "No packs called “$search” yet. Try Stickers, or a mood like gussa."
                        else "No packs here yet. New ones are built from fresh stickers every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    if (feed.loading && feed.items.isEmpty() && !pulling) LoadingState("Loading fresh stickers…")
                    if (feed.error != null && feed.items.isEmpty())
                        InlineError("Couldn't load Discover. Check your connection.") { scope.launch { pager.retry() } }
                    if (feed.loaded && feed.error == null && feed.items.isEmpty() && !feed.loading) Text(
                        if (search.isNotBlank()) "No stickers match “$search” yet." else "Nothing here yet — new stickers arrive every day.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (tab == DiscoverTab.PACKS) {
            items(packFeed.items, key = { "pack-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { pack ->
                RemotePackCard(app, pack, Modifier.bleed(Spacing.lg), blurred = pack.adult && !adult, divider = true) { openPack = pack }
            }
            if (packFeed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "pack-footer") {
                Box(Modifier.fillMaxWidth().padding(vertical = Spacing.md), contentAlignment = Alignment.Center) {
                    when {
                        packFeed.error != null -> TextButton({ scope.launch { packPager.retry() } }) { Text("Couldn't load more · Retry") }
                        packFeed.loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                        packFeed.end -> Text("That's every pack for now. Pull down for new ones.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (tab == DiscoverTab.STICKERS) items(feed.items, key = { it.id }) { sticker ->
            // Send-first: tap = send, ★ = save, long-press = preview.
            StickerTile(client.imageUrl(sticker.filePath), sticker.caption ?: "Sticker", animated = sticker.animated,
                blurred = sticker.adult && !adult, sendHint = true,
                onSave = {
                    if (sticker.adult && !adult) { afterAge = { SendFirst.saveRemote(app, sticker, scope, snackbar) }; askAge = true }
                    else SendFirst.saveRemote(app, sticker, scope, snackbar)
                },
                onClick = {
                    if (sticker.adult && !adult) { afterAge = { SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it } }; askAge = true }
                    else if (!sending) SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it }
                },
                onLongClick = { if (sticker.adult && !adult) askAge = true else openSticker = sticker })
        }
        if (tab == DiscoverTab.STICKERS && feed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "feed-footer") {
            Box(Modifier.fillMaxWidth().padding(vertical = Spacing.md), contentAlignment = Alignment.Center) {
                when {
                    feed.error != null -> TextButton({ scope.launch { pager.retry() } }) { Text("Couldn't load more · Retry") }
                    feed.loading -> CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                    feed.end -> Text("You've seen everything here. Pull down for new ones.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    }

    openSticker?.let { sticker ->
        ModalBottomSheet(onDismissRequest = { openSticker = null }) {
            var menu by remember { mutableStateOf(false) }
            var report by remember { mutableStateOf(false) }
            Column(Modifier.padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    StickerTile(client.imageUrl(sticker.filePath), sticker.caption ?: "", Modifier.size(220.dp), animated = sticker.animated, onClick = {})
                }
                sticker.caption?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                Text(buildString {
                    if (sticker.aiGenerated) append("AI-generated · ")
                    sticker.credit?.get("site")?.let { append("Source: ").append(it.toString().trim('"')) }
                }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(enabled = !sending, onClick = {
                    openSticker = null
                    SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it }
                }, modifier = Modifier.fillMaxWidth()) { Text("Send") }
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ SendFirst.saveRemote(app, sticker, scope, snackbar) }) { Text("Save") }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Add to WhatsApp") }, {
                                menu = false; openSticker = null
                                SendFirst.addRemoteToTray(app, sticker, scope, snackbar)
                            })
                            DropdownMenuItem({ Text("Report") }, { menu = false; report = true })
                        }
                    }
                }
            }
            if (report) ReportDialog(app, "sticker", sticker.id, scope, onDone = { openSticker = null }, onDismiss = { report = false })
        }
    }
    openPack?.let { pack ->
        PackPreviewSheet(app, pack, onDismiss = { openPack = null }, onSaved = { localId -> openPack = null; onPackSaved(localId) }, scope = scope)
    }
    if (askAge) AgeGateDialog(
        onConfirm = {
            app.setAdult(true); askAge = false
            val resume = afterAge; afterAge = null
            if (resume != null) resume() else category = "adult"
        },
        onDismiss = { askAge = false; afterAge = null })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PackPreviewSheet(app: AppModel, pack: RemotePack, onDismiss: () -> Unit, onSaved: (String) -> Unit, scope: CoroutineScope) {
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
                append("${pack.stickerCount} stickers")
                if (pack.animated) append(" · moving")
                pack.category?.let { append(" · ").append(it.replaceFirstChar(Char::uppercase)) }
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            pack.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            // One obvious action (research: "Add to WhatsApp" is what people came for); saving alone is secondary.
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Button(enabled = !saving, onClick = { save(true) }, modifier = Modifier.weight(1.4f).height(48.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.sd.success, contentColor = androidx.compose.ui.graphics.Color.White)) {
                    Text(if (saving) "Saving…" else "Add to WhatsApp", maxLines = 1)
                }
                OutlinedButton(enabled = !saving, onClick = { save(false) }, modifier = Modifier.weight(1f).height(48.dp)) {
                    Text("Save only", maxLines = 1)
                }
            }
            Text("Saved packs get new stickers as they're added. Tap a sticker to send just that one.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (reportOpen) ReportDialog(app, "pack", pack.id, scope, onDone = {}, onDismiss = { reportOpen = false })
            LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().heightIn(max = 420.dp),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                items(items, key = { it.id }) { s ->
                    StickerTile(client.imageUrl(s.filePath), s.caption ?: "", animated = s.animated, sendHint = true,
                        onSave = { SendFirst.saveRemote(app, s, scope, snackbar) },
                        onClick = { if (!sending) SendFirst.sendRemote(app, s, scope, snackbar) { sending = it } })
                }
            }
        }
    }
}

@Composable
private fun ReportDialog(app: AppModel, type: String, id: String, scope: CoroutineScope, onDone: () -> Unit, onDismiss: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val reasons = listOf("copyright" to "It's my content / copyright", "person" to "It shows me or someone without consent",
        "hate" to "Hateful or abusive", "sexual" to "Sexual or explicit", "minor" to "Involves a child", "other" to "Something else")
    AlertDialog(onDismiss, title = { Text("Report this $type") },
        text = {
            Column {
                reasons.forEach { (key, label) ->
                    TextButton({
                        onDismiss(); onDone()
                        scope.launch {
                            val ok = runCatching { app.discover.report(type, id, key, "") }.isSuccess
                            scope.notify(snackbar, if (ok) "Thanks — we'll review it quickly" else "Couldn't send the report")
                        }
                    }) { Text(label) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun AgeGateDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismiss,
        title = { Text("18+ stickers") },
        text = {
            Text("This section has adult humor — double meanings, savage and dark jokes. No nudity. " +
                "Confirm you are 18 or older to see it. You can turn it off any time in Settings.")
        },
        confirmButton = { TextButton(onConfirm) { Text("I'm 18 or older") } },
        dismissButton = { TextButton(onDismiss) { Text("Not now") } })
}
