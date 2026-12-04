package app.stickerdock.ui

import androidx.compose.foundation.background
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import app.stickerdock.core.Formats
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.RemotePack
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow

/** Quick moods on Home: tapping one searches your stickers for it (Hinglish and English words both match). */
internal val MOODS = listOf(
    "😂" to "lol", "😤" to "gussa", "🥲" to "sad", "❤️" to "pyaar", "🙄" to "sarcasm", "😮" to "shock",
    "☕" to "chai", "🎉" to "party", "🙏" to "thanks", "😴" to "sleep",
)

/**
 * Home: search and moods up top, your on-repeat stickers as one swipeable row, then the AI reply finder, fresh packs
 * and your WhatsApp status. Content first, one screen of chrome at most — the old Home opened with a 28 sp serif
 * headline, an outlined form field and four full-width link cards before showing a single sticker.
 */
@Composable
internal fun ReactionHome(
    app: AppModel,
    modifier: Modifier,
    onFindReply: () -> Unit,
    onLibrary: () -> Unit,
    onDiscover: () -> Unit,
    onWhatsApp: () -> Unit,
    onOpenPack: (String) -> Unit,
    onPackSaved: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val adult = app.adultEnabled
    val term = query.trim()
    val recent by remember(adult) { app.library.recentFlow(12, adult) }.collectAsState(emptyList())
    val favourites by remember(adult) {
        app.library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = 12))
    }.collectAsState(emptyList())
    val newest by remember(adult) {
        app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = 12))
    }.collectAsState(emptyList())
    val results by remember(term, adult) {
        app.library.stickersFlow(StickerFilter(query = term, includeAdult = adult, limit = 24))
    }.collectAsState(emptyList())
    // Fallback pool for forgiving search: only subscribed while a search is typed, and only read when the
    // strict search found nothing. Kept small so the in-memory fuzzy pass stays cheap.
    val pool by remember(adult, term.isBlank()) {
        if (term.isBlank()) emptyFlow<List<StickerItem>>() else app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = 120))
    }.collectAsState(emptyList())
    val fuzzy = remember(term, results, pool) {
        if (term.isBlank() || results.isNotEmpty()) emptyList()
        else pool.asSequence()
            .filter { Tags.looseMatch(term, "${it.label} ${it.tags} ${it.autoTags} ${it.autoCaption}") }
            .take(24).toList()
    }
    val myPacks by remember(adult) { app.library.packsFlow(adult) }.collectAsState(emptyList())
    val whatsApp by app.host.whatsApp.collectAsState()
    val scope = rememberCoroutineScope()
    var packsRow by remember { mutableStateOf(emptyList<RemotePack>()) }
    var preview by remember { mutableStateOf<RemotePack?>(null) }
    LaunchedEffect(app.discover) {
        if (app.discover.configured) {
            packsRow = try {
                app.discover.packs(includeAdult = false, limit = 6)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    val gutter = PaddingValues(horizontal = Spacing.lg)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item("search") {
            SearchPill(query, { query = it }, "Search your stickers — try “arre yaar”", Modifier.padding(gutter))
        }
        item("moods") {
            ChipRow(MOODS, selected = { it.second == term.lowercase() }, label = { it.second }, leading = { it.first },
                onClick = { (_, word) -> query = if (term.equals(word, ignoreCase = true)) "" else word })
        }
        if (term.isNotBlank()) {
            val shown = results.ifEmpty { fuzzy }
            item("results-title") {
                SectionRow(if (results.isEmpty() && fuzzy.isNotEmpty()) "Closest matches" else "Your stickers",
                    Modifier.padding(gutter), action = "Open all", onAction = onLibrary)
            }
            if (shown.isNotEmpty()) item("results") { QuickStickerGrid(app, shown, Modifier.padding(gutter)) }
            else item("no-results") {
                NoResults(term, app.discover.configured, onDiscover, onLibrary, Modifier.padding(gutter))
            }
        } else {
            val quick = recent.ifEmpty { favourites }.ifEmpty { newest }
            if (quick.isEmpty()) item("start") { StartCard(app, Modifier.padding(gutter)) }
            else {
                item("quick-title") {
                    SectionRow(when {
                        recent.isNotEmpty() -> "On repeat"
                        favourites.isNotEmpty() -> "Favourites"
                        else -> "Just added"
                    }, Modifier.padding(gutter), action = "See all", onAction = onLibrary)
                }
                item("quick") { StickerStrip(app, quick) }
            }
            item("reply") { ReplyBanner(onFindReply, Modifier.padding(gutter)) }
            if (packsRow.isNotEmpty()) {
                item("fresh-title") { SectionRow("Fresh packs", Modifier.padding(gutter), action = "See all", onAction = onDiscover) }
                val fresh = packsRow.take(3)
                items(fresh, key = { "remote-${it.id}" }) { pack ->
                    RemotePackCard(app, pack, blurred = pack.adult && !app.adultEnabled, divider = pack != fresh.last()) { preview = pack }
                }
            }
            if (myPacks.isNotEmpty()) {
                item("mine-title") { SectionRow("Your packs", Modifier.padding(gutter), action = "All packs", onAction = onLibrary) }
                item("mine") {
                    LazyRow(contentPadding = gutter, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(myPacks.take(12), key = { it.id }) { pack -> PackCover(app, pack) { onOpenPack(pack.id) } }
                    }
                }
            } else if (packsRow.isEmpty() && app.discover.configured) item("discover-link") {
                HomeLink("Browse Discover", "Fresh reaction stickers, added every day", onDiscover, Modifier.padding(gutter))
            }
            item("whatsapp") { WhatsAppStrip(whatsApp, onWhatsApp, Modifier.padding(gutter)) }
        }
    }
    preview?.let { pack ->
        PackPreviewSheet(app, pack, onDismiss = { preview = null },
            onSaved = { id -> preview = null; onPackSaved(id) }, scope = scope)
    }
}

/** One swipeable row of big, tappable stickers — tap sends, long-press opens it. */
@Composable
private fun StickerStrip(app: AppModel, stickers: List<StickerItem>) {
    var preview by remember { mutableStateOf<StickerItem?>(null) }
    var addToPack by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items(stickers, key = { it.id }) { sticker ->
            StickerTile(app.model(sticker), sticker.title, Modifier.size(84.dp),
                animated = sticker.kind == StickerKind.ANIMATED,
                onClick = { SendFirst.sendLocal(app, sticker.id) }, onLongClick = { preview = sticker })
        }
    }
    preview?.let { sticker ->
        StickerSheet(app, sticker, onDismiss = { preview = null },
            onAddToPack = { preview = null; addToPack = sticker.id }, scope = scope)
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message -> addToPack = null; message?.let { scope.notify(snackbar, it) } })
    }
}

/** The empty-library start: two big, plain choices instead of a blank screen. */
@Composable
private fun StartCard(app: AppModel, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.sd.volt)
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
            StickerFace(52.dp)
            Column(Modifier.weight(1f)) {
                Text("Start your collection", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.sd.onVolt)
                Text("Bring in the stickers already on this phone, or make one in seconds.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sd.onVolt.copy(alpha = 0.8f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(app.host::importPhoneFolder, Modifier.weight(1f).height(44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.sd.onVolt, contentColor = MaterialTheme.sd.volt),
                contentPadding = PaddingValues(horizontal = Spacing.sm)) { Text("From WhatsApp", maxLines = 1) }
            OutlinedButton(app.host::createFromPhoto, Modifier.weight(1f).height(44.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.sd.onVolt),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.sd.onVolt),
                contentPadding = PaddingValues(horizontal = Spacing.sm)) { Text("Make one", maxLines = 1) }
        }
    }
}

/** The AI reply finder, in violet: the one place on Home that says "magic". */
@Composable
private fun ReplyBanner(onClick: () -> Unit, modifier: Modifier) {
    val sd = MaterialTheme.sd
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(sd.popSoft)
            .clickable(role = Role.Button, onClick = onClick).padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.md)).background(sd.pop), contentAlignment = Alignment.Center) {
            Icon(DockIcons.Sparkle, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.surfaceContainerLowest)
        }
        Column(Modifier.weight(1f)) {
            Text("Find a reply", style = MaterialTheme.typography.titleMedium, color = sd.onPopSoft)
            Text("Paste a message, get the sticker that answers it", style = MaterialTheme.typography.bodySmall,
                color = sd.onPopSoft.copy(alpha = 0.8f), maxLines = 2)
        }
        Text("→", style = MaterialTheme.typography.titleLarge, color = sd.onPopSoft)
    }
}

/** Where your packs are in WhatsApp, in one line; tap for the WhatsApp tab. */
@Composable
private fun WhatsAppStrip(state: app.stickerdock.host.WhatsAppState, onClick: () -> Unit, modifier: Modifier) {
    val ready = state.targets.filter { it.ready }
    val packsIn = state.added.count { it.value.isNotEmpty() }
    val good = ready.isNotEmpty() && (packsIn > 0 || state.keyboardEnabled)
    val sd = MaterialTheme.sd
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.md, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (good) sd.success else sd.warning))
        Column(Modifier.weight(1f)) {
            Text(when {
                state.loading -> "Checking WhatsApp…"
                ready.isEmpty() -> "WhatsApp not found"
                packsIn > 0 -> "$packsIn ${if (packsIn == 1) "pack" else "packs"} in ${ready.joinToString(" · ") { it.label.substringBefore(" ·") }}"
                else -> "Add your first pack to WhatsApp"
            }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (state.keyboardEnabled) "Keyboard on — every sticker works in every account"
                else "Turn on the keyboard to send any sticker anywhere",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Text("→", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun NoResults(term: String, discover: Boolean, onDiscover: () -> Unit, onLibrary: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Nothing for “$term” yet", style = MaterialTheme.typography.titleMedium)
        Text("Try a mood above, or look in Discover — new stickers arrive every day.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (discover) Button(onDiscover, Modifier.height(40.dp)) { Text("Search Discover") }
            OutlinedButton(onLibrary, Modifier.height(40.dp)) { Text("My stickers") }
        }
    }
}

@Composable
private fun HomeLink(title: String, description: String, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(role = Role.Button, onClick = onClick).padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("→", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A local pack as a cover tile with its name — Home's "Your packs" row. */
@Composable
private fun PackCover(app: AppModel, pack: PackInfo, onClick: () -> Unit) {
    val cover = remember(pack.trayStickerId, pack.dataVersion) { pack.trayStickerId?.let(app.library::sticker) }
    Column(Modifier.width(92.dp).clickable(role = Role.Button, onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PeelSticker(MaterialTheme.colorScheme.surfaceContainerLowest, Modifier.size(92.dp),
            flap = MaterialTheme.colorScheme.surfaceContainerHigh, fold = 16.dp) {
            if (cover != null) AsyncImage(app.model(cover), null, Modifier.fillMaxSize().padding(Spacing.sm), contentScale = ContentScale.Fit)
        }
        Text(pack.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${pack.count} stickers", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Thumbnails for Discover pack cards, kept for the session so switching tabs doesn't refetch them. */
private object PackThumbs {
    val cache = mutableStateMapOf<String, List<String>>()
}

/**
 * A Discover pack the way sticker apps show them: title and count, an Add pill, and a row of its stickers — so you
 * can judge a pack without opening it.
 */
/**
 * A Discover pack as a store-style row (structure measured from the leading sticker app, our own look): title and age,
 * a meta line, a quiet Add pill, and five big frameless thumbnails. The whole row opens the pack; Add saves it and hands
 * it to every WhatsApp in one go. No card, so a list of rows reads as one calm feed, split by hairlines.
 */
@Composable
internal fun RemotePackCard(app: AppModel, pack: RemotePack, modifier: Modifier = Modifier, blurred: Boolean = false,
                            divider: Boolean = false, onOpen: () -> Unit) {
    val client: DiscoverClient = app.discover
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val key = "${pack.id}:${pack.version}"
    val thumbs = PackThumbs.cache[key]
    LaunchedEffect(key) {
        if (PackThumbs.cache[key] == null) {
            val list = try {
                client.packStickers(pack.id).take(5).map { client.imageUrl(it.filePath) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                listOfNotNull(pack.coverPath?.let(client::imageUrl))
            }
            PackThumbs.cache[key] = list
        }
    }
    val whatsApp by app.host.whatsApp.collectAsState()
    val canAdd = whatsApp.targets.any { it.ready }
    // 0 = ready, 1 = working, 2 = done. Survives scrolling the row off and back on.
    var addState by rememberSaveable(pack.id) { mutableStateOf(if (app.library.packByRemote(pack.id) != null) 2 else 0) }
    val age = remember(pack.updatedAt) { Formats.ago(pack.updatedAt, app.library.nowMillis()) }
    fun add() {
        if (addState == 1) return
        if (pack.adult && !app.adultEnabled) return onOpen()           // the sheet runs the age gate first
        addState = 1
        scope.launch {
            val id = try {
                withContext(Dispatchers.Default) { app.saver.savePack(pack) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                addState = 0
                scope.notify(snackbar, "Couldn't get this pack. Check your connection and try again.")
                return@launch
            }
            addState = 2
            if (canAdd) app.host.addToAllWhatsApps(id) else scope.notify(snackbar, "Saved to My stickers")
        }
    }
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Open pack", onClick = onOpen)
                .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.md, bottom = Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(pack.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (age != null) Text(age, Modifier.padding(start = Spacing.sm, bottom = 1.dp),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(buildString {
                        append("${pack.stickerCount} stickers")
                        pack.category?.let { append(" · ").append(it.replaceFirstChar(Char::uppercase)) }
                        if (pack.animated) append(" · moving")
                        if (pack.adult) append(" · 18+")
                    }, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                AddPill(addState, if (canAdd) "Add" else "Save", ::add)
            }
            Row(Modifier.padding(end = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(5) { index ->
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        val url = thumbs?.getOrNull(index)
                        if (url == null) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Radius.sm))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (thumbs == null) 0.4f else 0f)))
                        else AsyncImage(url, null, Modifier.fillMaxSize().then(if (blurred) Modifier.blur(14.dp) else Modifier),
                            contentScale = ContentScale.Fit)
                    }
                }
            }
        }
        if (divider) HorizontalDivider(Modifier.padding(horizontal = Spacing.lg), thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** The row's one action: a quiet pill (64 × 32 visible, 48 dp to touch) that turns into a spinner, then a tick. */
@Composable
private fun AddPill(state: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(Radius.pill))
        .clickable(enabled = state == 0, role = Role.Button, onClickLabel = label, onClick = onClick)) {
        Row(Modifier.height(32.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(Radius.pill))
            .background(if (state == 2) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally)) {
            when (state) {
                1 -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                2 -> Text("Added ✓", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    Icon(DockIcons.Plus, null, Modifier.size(16.dp))
                    Text(label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}


/** A grid of the user's stickers (tap sends, long-press opens). Lays out in rows, so it can sit in a LazyColumn. */
@Composable
internal fun QuickStickerGrid(app: AppModel, stickers: List<StickerItem>, modifier: Modifier = Modifier,
                              previewOnTap: Boolean = false, columns: Int = 4) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var preview by remember { mutableStateOf<StickerItem?>(null) }
    var addToPack by remember { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        stickers.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { sticker ->
                    StickerTile(app.model(sticker), sticker.title, Modifier.weight(1f),
                        animated = sticker.kind == StickerKind.ANIMATED, favorite = sticker.favorite,
                        onClick = { if (previewOnTap) preview = sticker else SendFirst.sendLocal(app, sticker.id) },
                        onLongClick = { preview = sticker })
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    preview?.let { sticker ->
        StickerSheet(app, sticker, onDismiss = { preview = null },
            onAddToPack = { preview = null; addToPack = sticker.id }, scope = scope)
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message ->
            addToPack = null
            message?.let { scope.notify(snackbar, it) }
        })
    }
}
