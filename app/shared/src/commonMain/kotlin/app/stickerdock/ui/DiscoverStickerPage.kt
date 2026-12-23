package app.stickerdock.ui

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SourceCredit
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException

private const val RELATED_STICKERS = 30
private const val RELATED_PLACEHOLDERS = 9
private const val MAX_TAGS = 12

/** This page's related rows survive covering it with another entry, and are released when the entry is popped. */
private class StickerRelatedState : ViewModel() {
    var matches by mutableStateOf<Pair<Boolean, List<RemoteSticker>>?>(null)
}

/**
 * A Discover sticker's own page: a large preview, what it says, its tags (each one a search), where it came from,
 * Send and Save, Report, and more like it. Tapping a related sticker opens that sticker's page on top, so Back
 * returns to this one; holding one shares it.
 */
@Composable
internal fun DiscoverStickerPage(app: AppModel, stickerId: String, onBack: () -> Unit, onBackToDiscover: () -> Unit,
                                 onOpenSticker: (RemoteSticker) -> Unit, onSearch: (String) -> Unit) {
    // Opened from a row or the wall, a swipe goes on to the sticker beside it; the row is kept with the page, so Back
    // from a related sticker finds the same one.
    val trail = rememberSaveable(stickerId) { ArrayList(app.discoverUi.trailFor(stickerId)) }
    val pager = rememberPagerState(trail.indexOf(stickerId)) { trail.size }
    LaunchedEffect(pager.settledPage) { if (trail[pager.settledPage] != stickerId) app.discoverUi.noteSwiped() }
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { trail[it] }) { page ->
        StickerPage(app, trail[page], canSwipe = trail.size > 1, onBack, onBackToDiscover, onOpenSticker, onSearch)
    }
}

@Composable
private fun StickerPage(app: AppModel, stickerId: String, canSwipe: Boolean, onBack: () -> Unit, onBackToDiscover: () -> Unit,
                        onOpenSticker: (RemoteSticker) -> Unit, onSearch: (String) -> Unit) {
    val client = app.discover
    val ui = app.discoverUi
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val adult = app.adultEnabled
    var sticker by remember(stickerId) { mutableStateOf(ui.sticker(stickerId)) }
    var failed by remember(stickerId) { mutableStateOf(false) }
    var gone by remember(stickerId) { mutableStateOf(false) }
    var attempt by remember(stickerId) { mutableIntStateOf(0) }
    LaunchedEffect(stickerId, attempt) {
        if (sticker != null) return@LaunchedEffect
        failed = false
        try {
            val found = ui.search.sticker(stickerId)
            if (found == null) gone = true else { ui.keep(found); sticker = found }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val current = sticker
    if (current == null) {
        DiscoverPage("Sticker", onBack) {
            when {
                gone -> EmptyState("This sticker isn't available", "It may have been removed. There are plenty more in Discover.",
                    primary = "Back" to onBack)
                failed -> LoadFailed({ attempt++ }, Modifier.padding(Spacing.lg))
                else -> StickerTilePlaceholder(Modifier.padding(Spacing.lg).size(232.dp))
            }
        }
        return
    }
    // An 18+ sticker is not shown, not even blurred at this size, until the viewer has confirmed their age.
    if (current.adult && !adult) {
        DiscoverPage("Sticker", onBack) {}
        AgeGateDialog(onConfirm = { app.setAdult(true) }, onDismiss = onBack)
        return
    }

    val relatedState = viewModel(key = stickerId) { StickerRelatedState() }
    val related = relatedState.matches?.takeIf { it.first == adult }?.second
    var relatedFailed by remember(stickerId, adult) { mutableStateOf(false) }
    var relatedAttempt by remember(stickerId) { mutableIntStateOf(0) }
    LaunchedEffect(stickerId, adult, relatedAttempt) {
        relatedFailed = false
        try {
            relatedState.matches = adult to ui.search.relatedStickers(current, adult, RELATED_STICKERS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            relatedFailed = related == null
        }
    }
    LaunchedEffect(stickerId) { ui.loadLikes(listOf(stickerId)) }
    // Filtered again when drawn: turning 18+ off must clear the row before the new list arrives.
    val more = related?.let { DiscoverRules.stickers(it, adult) }
    var sending by remember { mutableStateOf(false) }
    // A long-pressed related sticker is downloading; kept apart so Send doesn't say "Getting it…" for another sticker.
    var sharingRelated by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf(false) }
    val credit = remember(current.credit) { SourceCredit.from(current.credit) }
    val tags = remember(current.tags) { current.tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_TAGS) }
    val grid = rememberLazyGridState()
    // After process recreation the scroll can be restored before the results arrive. Keep enough rows for that offset.
    val placeholderCount = remember(grid) {
        if (grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0) RELATED_STICKERS else RELATED_PLACEHOLDERS
    }

    DiscoverPage("Sticker", onBack,
        actions = {
            TextButton(onBackToDiscover) { Text("Back to Discover", maxLines = 1) }
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Add to WhatsApp") }, {
                    menu = false
                    SendFirst.addRemoteToTray(app, current, scope, snackbar)
                })
                DropdownMenuItem({ Text("Report") }, { menu = false; report = true })
            }
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Button({ SendFirst.sendRemote(app, current, scope, snackbar) { sending = it } },
                        Modifier.weight(1.4f).height(48.dp), enabled = !sending) { Text(if (sending) "Getting it…" else "Send", maxLines = 1) }
                    OutlinedButton({ SendFirst.saveRemote(app, current, scope, snackbar) },
                        Modifier.weight(1f).height(48.dp)) { Text("Save", maxLines = 1) }
                    RemoteLikeButton(app, current)
                    LikeText.count(ui.likes[stickerId])?.let { count ->
                        Text(count, Modifier.clearAndSetSemantics { contentDescription = LikeText.spoken(count) },
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
        },
    ) {
        LazyVerticalGrid(GridCells.Adaptive(96.dp), Modifier.widthIn(max = ScreenWidth).fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "header") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        // Holding the big sticker shares it, as holding any sticker does; Send below does the same.
                        Box(Modifier.size(232.dp).clip(RoundedCornerShape(Radius.xl))
                            .background(if (isDarkSd()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
                            .holdToShare { if (!sending) SendFirst.sendRemote(app, current, scope, snackbar) { sending = it } },
                            contentAlignment = Alignment.Center) {
                            AsyncImage(client.imageUrl(current.filePath), current.caption ?: "Sticker", Modifier.size(200.dp),
                                contentScale = ContentScale.Fit)
                        }
                    }
                    if (canSwipe && !ui.swiped) Text("Swipe for the next sticker", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    current.caption?.takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(listOfNotNull(if (current.animated) "Moving" else "Still", current.category?.let(::categoryLabel),
                        "AI-generated".takeIf { current.aiGenerated }, "18+".takeIf { current.adult }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilmLine(current.film, onSearch)
                    SourceCreditLine(credit)
                    // Each tag is a search: Discover opens on the stickers that carry it.
                    if (tags.isNotEmpty()) ChipRow(tags, selected = { false }, label = { "#$it" }, onClick = onSearch,
                        modifier = Modifier.bleed(Spacing.lg))
                    SectionRow("More like this", Modifier.padding(top = Spacing.sm))
                    when {
                        relatedFailed -> LoadFailed({ relatedAttempt++ })
                        more != null && more.isEmpty() -> Text("Nothing similar yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (more == null && !relatedFailed) items(placeholderCount, key = { "wait-$it" }) { StickerTilePlaceholder() }
            items(more.orEmpty(), key = { it.id }) { s ->
                StickerTile(client.imageUrl(s.filePath), s.caption ?: "Sticker", animated = s.animated,
                    onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                    onSave = { SendFirst.saveRemote(app, s, scope, snackbar) },
                    onClick = { ui.keep(s, more.orEmpty()); onOpenSticker(s) },
                    onLongClick = { if (!sharingRelated) SendFirst.sendRemote(app, s, scope, snackbar) { sharingRelated = it } })
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = "report") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton({ report = true }, Modifier.heightIn(min = 48.dp)) { Text("Report this sticker") }
                }
            }
        }
    }
    if (report) ReportDialog(app, "sticker", current.id, scope, onDone = {}, onDismiss = { report = false })
}
