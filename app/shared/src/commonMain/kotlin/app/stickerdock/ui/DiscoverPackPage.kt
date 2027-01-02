package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.Formats
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SourceCredit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RELATED_PACKS = 6
private const val MAX_PLACEHOLDERS = 30

/** The bare page (bar with Back, optional actions and bottom bar) every state of a Discover page is drawn in. */
@Composable
internal fun DiscoverPage(title: String, onBack: () -> Unit, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
                          bottomBar: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(LocalSnackbar.current) },
        topBar = { PaperAppBar(title, onBack = onBack, actions = actions) },
        bottomBar = bottomBar,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize(), contentAlignment = Alignment.TopCenter) { content() }
    }
}

/**
 * A Discover pack's own page: what it is, every sticker, one clear action, where it came from, and more like it.
 * It opens at once from the row that was tapped ([DiscoverUi.pack]); a link or a restored screen fetches the pack first.
 */
@Composable
internal fun DiscoverPackPage(app: AppModel, packId: String, onBack: () -> Unit, onOpenPack: (RemotePack) -> Unit,
                              onOpenSticker: (RemoteSticker) -> Unit, onOpenLocal: (String) -> Unit, onSaved: (String) -> Unit,
                              onCategory: (String) -> Unit, onSearch: (String) -> Unit) {
    val client = app.discover
    val ui = app.discoverUi
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val adult = app.adultEnabled
    var pack by remember(packId) { mutableStateOf(ui.pack(packId)) }
    var packFailed by remember(packId) { mutableStateOf(false) }
    var gone by remember(packId) { mutableStateOf(false) }
    var attempt by remember(packId) { mutableIntStateOf(0) }
    LaunchedEffect(packId, attempt) {
        if (pack != null) return@LaunchedEffect
        packFailed = false
        try {
            val found = client.pack(packId)
            if (found == null) gone = true else { ui.keep(found); pack = found }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            packFailed = true
        }
    }
    val current = pack
    if (current == null) {
        DiscoverPage("Pack", onBack) {
            when {
                gone -> EmptyState("This pack isn't available", "It may have been removed. There are plenty more in Discover.",
                    primary = "Back" to onBack)
                packFailed -> LoadFailed({ attempt++ }, Modifier.padding(Spacing.lg))
                else -> Column(Modifier.widthIn(max = ScreenWidth)) { repeat(2) { PackRowPlaceholder() } }
            }
        }
        return
    }
    // An 18+ pack shows nothing (not its title, not its stickers) until the viewer has confirmed their age.
    if (current.adult && !adult) {
        DiscoverPage("Pack", onBack) {}
        AgeGateDialog(onConfirm = { app.setAdult(true) }, onDismiss = onBack)
        return
    }

    var stickers by remember(packId) { mutableStateOf<List<RemoteSticker>?>(null) }
    var stickersFailed by remember(packId) { mutableStateOf(false) }
    var relatedRows by remember(packId) { mutableStateOf(emptyList<RemotePack>()) }
    LaunchedEffect(packId, attempt) {
        if (stickers != null) return@LaunchedEffect
        stickersFailed = false
        try {
            // The same rule as saving: a pack is one rating and one kind, so what is shown is what Save keeps.
            stickers = client.packStickers(packId).filter { it.adult == current.adult && it.animated == current.animated }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            stickersFailed = true
        }
    }
    LaunchedEffect(stickers) { stickers?.let { list -> ui.loadLikes(list.map { it.id }) } }
    LaunchedEffect(packId, adult) {
        val found = try {
            ui.search.relatedPacks(current, adult, RELATED_PACKS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()   // "More like this" is an extra: without it the page is still whole
        }
        relatedRows = found
        ui.loadPreviews(found, adult)
    }
    // Filtered again when drawn: turning 18+ off must clear an 18+ row before the new list arrives.
    val related = DiscoverRules.packs(relatedRows, adult)

    val whatsApp by app.host.whatsApp.collectAsState()
    val ready = whatsApp.targets.filter { it.ready }
    // The download outlives this page: leaving, or opening another pack, must not stop it halfway.
    val work = LocalAppScope.current ?: scope
    val adding = ui.adding
    val saving = packId in adding
    val localId = remember(packId, saving) { app.library.packByRemote(packId)?.id }
    // A long-pressed sticker is downloading for the share sheet; a second press waits for it.
    var sharing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    fun save(addToWhatsApp: Boolean) {
        if (packId in adding) return
        adding[packId] = true
        work.launch {
            val saved = try {
                withContext(Dispatchers.Default) { app.saver.savePack(current) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                work.notify(snackbar, "Couldn't save this pack. Check your connection and try again.")
                return@launch
            } finally {
                adding.remove(packId)
            }
            val here = scope.isActive   // false once the page is left: then nothing may navigate
            if (addToWhatsApp) app.host.addToAllWhatsApps(saved.id) else if (here) onSaved(saved.id)
            if (saved.missing > 0 || (!addToWhatsApp && !here)) work.notify(snackbar, savedMessage(saved.missing))
        }
    }

    val grid = rememberLazyGridState()
    val headerGone by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
    val shown = stickers
    val credits = remember(shown) { shown.orEmpty().mapNotNull { SourceCredit.from(it.credit) }.distinctBy { it.name.lowercase() } }
    DiscoverPage(
        // The title sits in the header; the bar takes it over once the header has scrolled away.
        title = if (headerGone) current.title else "",
        onBack = onBack,
        actions = {
            val liked = packId in app.likedPackIds
            IconToggleButton(checked = liked, onCheckedChange = { app.toggleLikedPack(packId) }) {
                Icon(if (liked) DockIcons.HeartFilled else DockIcons.Heart, if (liked) "Unlike pack" else "Like pack")
            }
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Copy pack code") }, {
                    menu = false
                    clipboard.setText(AnnotatedString(current.id))
                    scope.notify(snackbar, "Pack code copied. Anyone can paste it into Discover search.")
                })
                DropdownMenuItem({ Text("Report") }, { menu = false; report = true })
            }
        },
        bottomBar = {
            val saved = localId
            val missing = if (saved == null) ready else ready.filter { it.id !in whatsApp.added[saved].orEmpty() }
            PackActionBar(saving = saving, saved = saved != null, canAdd = missing.isNotEmpty(),
                onAdd = { if (saved == null) save(true) else app.host.addToAllWhatsApps(saved) },
                onSave = { save(false) }, onOpen = { saved?.let(onOpenLocal) })
        },
    ) {
        LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.widthIn(max = ScreenWidth).fillMaxSize(), state = grid,
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Text(current.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(buildString {
                        append(packMeta(current, shown?.size ?: current.stickerCount))
                        Formats.ago(current.updatedAt, app.library.nowMillis())?.let { append(" · updated ").append(if (it == "new") "just now" else "$it ago") }
                    }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilmLine(current.film, onSearch)
                    current.description?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    if (credits.isNotEmpty()) {
                        SourceCreditLine(credits.first())
                        if (credits.size > 1) Text("and ${credits.size - 1} more ${if (credits.size == 2) "source" else "sources"}: " +
                            credits.drop(1).take(4).joinToString(", ") { it.name },
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    when {
                        stickersFailed && shown == null -> LoadFailed({ attempt++ })
                        shown != null && shown.isEmpty() -> Text("This pack has no stickers right now.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        shown != null && !app.heldToShare -> Text(StickerGestures.HINT,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            // Placeholders in the expected number while the stickers load, so the page never jumps or sits blank.
            if (shown == null && !stickersFailed) {
                items(current.stickerCount.coerceIn(3, MAX_PLACEHOLDERS), key = { "wait-$it" }) { StickerTilePlaceholder() }
            }
            items(shown.orEmpty(), key = { it.id }) { s ->
                Box {
                    StickerTile(client.imageUrl(s.filePath), s.caption ?: "Sticker", animated = s.animated,
                        onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                        onSave = { SendFirst.saveRemote(app, s, scope, snackbar) },
                        onClick = { ui.keep(s, shown.orEmpty()); onOpenSticker(s) },
                        onLongClick = { if (!sharing) SendFirst.sendRemote(app, s, scope, snackbar) { sharing = it } })
                    LikeCount(ui.likes[s.id], Modifier.align(Alignment.BottomStart).padding(Spacing.xs))
                }
            }
            if (related.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "related-title") {
                    SectionRow("More like this", Modifier.padding(top = Spacing.md))
                }
                items(related, key = { "pack-${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { other ->
                    DiscoverPackRow(app, other, scope, Modifier.bleed(Spacing.lg), blurred = other.adult && !adult,
                        divider = other != related.last()) { ui.keep(other); onOpenPack(other) }
                }
            }
            current.category?.let { category ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "more-in") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton({ onCategory(category) }, Modifier.heightIn(min = 48.dp)) { Text("More in ${categoryLabel(category)}") }
                    }
                }
            }
        }
    }
    if (report) ReportDialog(app, "pack", current.id, scope, onDone = {}, onDismiss = { report = false })
}

/**
 * The pack page's pinned action. Green means "goes to WhatsApp"; without a WhatsApp to add to, saving is the action.
 * Once the pack is in the library the bar offers the way to it instead of a second save.
 */
@Composable
private fun PackActionBar(saving: Boolean, saved: Boolean, canAdd: Boolean, onAdd: () -> Unit, onSave: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            val green = whatsAppButtonColors()   // the shared green, with a label that reads in both themes
            when {
                saved && canAdd -> {
                    Button(onAdd, Modifier.weight(1.4f).height(48.dp), colors = green) { Text("Add to WhatsApp", maxLines = 1) }
                    OutlinedButton(onOpen, Modifier.weight(1f).height(48.dp)) { Text("Open", maxLines = 1) }
                }
                saved -> OutlinedButton(onOpen, Modifier.weight(1f).height(48.dp)) { Text("In My stickers ✓ · Open", maxLines = 1) }
                canAdd -> {
                    Button(onAdd, Modifier.weight(1.4f).height(48.dp), enabled = !saving, colors = green) {
                        Text(if (saving) "Saving…" else "Add to WhatsApp", maxLines = 1)
                    }
                    OutlinedButton(onSave, Modifier.weight(1f).height(48.dp), enabled = !saving) { Text("Save only", maxLines = 1) }
                }
                else -> Button(onSave, Modifier.weight(1f).height(48.dp), enabled = !saving) {
                    Text(if (saving) "Saving…" else "Save to My stickers", maxLines = 1)
                }
            }
        }
    }
}
