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
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.host.Prefs
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.library.StickerWeek
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Quick moods on Home: tapping one searches your stickers for it (Hinglish and English words both match). */
internal val MOODS = listOf(
    "😂" to "lol", "😤" to "gussa", "🥲" to "sad", "❤️" to "pyaar", "🙄" to "sarcasm", "😮" to "shock",
    "☕" to "chai", "🎉" to "party", "🙏" to "thanks", "😴" to "sleep",
)

/**
 * Home: search and moods up top, your on-repeat stickers as two rows of four, then the AI reply finder, fresh packs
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
    // Fresh packs open Discover's full pack page when the shell provides it; the quick sheet stays as the fallback.
    onOpenRemotePack: ((RemotePack) -> Unit)? = null,
    // The quick sheet's stickers open their Discover page through this.
    onOpenRemoteSticker: ((RemoteSticker) -> Unit)? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val adult = app.adultEnabled
    // The moods picked on the first-run page lead the row; the rest keep their order.
    val moods = remember(app) { Onboarding.ordered(MOODS, Onboarding.picks(app.host.prefs)) { it.second } }
    val term = query.trim()
    val focus = LocalFocusManager.current
    // null until the library has answered. The start card is for an empty library, not for one that is still
    // loading: with an empty list as the first value it flashed on every start before the stickers arrived.
    val recent by remember(adult) { app.library.recentFlow(12, adult) }.collectAsState(null)
    val favourites by remember(adult) {
        app.library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = 12))
    }.collectAsState(null)
    val newest by remember(adult) {
        app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = 12))
    }.collectAsState(null)
    // Each answer carries the term it is for, so "Nothing for …" waits for that term's own answer.
    val found by remember(term, adult) {
        if (term.isBlank()) flowOf(term to emptyList<StickerItem>())
        else app.library.stickersFlow(StickerFilter(query = term, includeAdult = adult, limit = 24)).map { term to it }
    }.collectAsState(null)
    val results = found?.second.orEmpty()
    val searched = found?.first == term
    // Fallback pool for forgiving search: only subscribed while a search is typed, and only read when the
    // strict search found nothing. Kept small so the in-memory fuzzy pass stays cheap.
    val pool by remember(adult, term.isBlank()) {
        if (term.isBlank()) emptyFlow<List<StickerItem>>() else app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = 120))
    }.collectAsState(emptyList())
    val fuzzy = remember(term, results, pool, searched) {
        if (term.isBlank() || !searched || results.isNotEmpty()) emptyList()
        else pool.asSequence()
            .filter { Tags.looseMatch(term, "${it.label} ${it.tags} ${it.autoTags} ${it.autoCaption}") }
            .take(24).toList()
    }
    val myPacks by remember(adult) { app.library.packsFlow(adult) }.collectAsState(emptyList())
    val whatsApp by app.host.whatsApp.collectAsState()
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    // Owner, 9 Dec: Home's cards close with their X and stay closed; Settings → Appearance → Home cards brings them back.
    val prefs = app.host.prefs
    var replyClosed by remember { mutableStateOf(prefs.getBoolean(HomeCards.KEY_REPLY_CLOSED)) }
    var whatsAppClosed by remember { mutableStateOf(prefs.getBoolean(HomeCards.KEY_WHATSAPP_CLOSED)) }
    fun close(key: String, set: (Boolean) -> Unit) {
        set(true)
        prefs.putBoolean(key, true)
        scope.notify(snackbar, "Card closed. You can bring it back in Settings.") { set(false); prefs.putBoolean(key, false) }
    }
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
    // "For you" (TODO 13): Discover stickers for the moods picked on the first-run page and the words that keep
    // coming back on what you send. Hidden when nothing is known yet: a row "for you" built on nothing would be false.
    var forYou by remember { mutableStateOf(emptyList<RemoteSticker>()) }
    var forYouTerms by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(app.discover, adult) {
        if (!app.discover.configured) return@LaunchedEffect
        val (terms, owned) = withContext(Dispatchers.Default) {
            ForYou.terms(Onboarding.picks(prefs), app.library.recent(30, adult)) to app.library.discoverRefs()
        }
        val answers = terms.map { word ->
            try {
                app.discoverUi.search.searchStickers(word, adult, limit = 10)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
        forYouTerms = terms
        forYou = ForYou.pick(answers, owned, adult)
    }
    // Once a week (TODO 13): what you used and saved, and your most used stickers. Closes for the week with its X.
    var week by remember { mutableStateOf<StickerWeek?>(null) }
    LaunchedEffect(adult) {
        week = withContext(Dispatchers.Default) { WeeklyRecap.load(prefs, app.library, adult) }
    }
    val gutter = PaddingValues(horizontal = Spacing.lg)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item("search") {
            SearchPill(query, { query = it }, "Search your stickers, try “arre yaar”", Modifier.padding(gutter),
                onSearch = { focus.clearFocus() })
        }
        item("moods") {
            // Owner, 9 Dec (TODO 15): bigger mood chips, the quickest way to a sticker.
            ChipRow(moods, selected = { it.second == term.lowercase() }, label = { it.second }, leading = { it.first },
                onClick = { (_, word) -> query = if (term.equals(word, ignoreCase = true)) "" else word }, big = true)
        }
        if (term.isNotBlank()) {
            val shown = results.ifEmpty { fuzzy }
            item("results-title") {
                SectionRow(if (results.isEmpty() && fuzzy.isNotEmpty()) "Closest matches" else "Your stickers",
                    Modifier.padding(gutter), action = "Open all", onAction = onLibrary)
            }
            if (shown.isNotEmpty()) item("results") { QuickStickerGrid(app, shown, Modifier.padding(gutter)) }
            else if (searched) item("no-results") {
                NoResults(term, app.discover.configured, onDiscover, onClear = { query = "" }, Modifier.padding(gutter))
            }
        } else {
            val quick = recent.orEmpty().ifEmpty { favourites.orEmpty() }.ifEmpty { newest.orEmpty() }
            // All three have answered: one row with one title, instead of a title that changes as they arrive.
            val loaded = recent != null && favourites != null && newest != null
            if (loaded && quick.isEmpty()) item("start") { StartCard(app, Modifier.padding(gutter)) }
            else if (loaded) {
                item("quick-title") {
                    SectionRow(when {
                        !recent.isNullOrEmpty() -> "On repeat"
                        !favourites.isNullOrEmpty() -> "Favourites"
                        else -> "Just added"
                    }, Modifier.padding(gutter), action = "See all", onAction = onLibrary)
                }
                // Two rows of four in the first screen (owner, 9 Dec: stickers first), not one row to swipe.
                item("quick") { QuickStickerGrid(app, quick.take(8), Modifier.padding(gutter)) }
                week?.let { shown ->
                    item("week") {
                        WeekCard(app, shown, onClose = {
                            week = null
                            WeeklyRecap.close(prefs, app.library.nowMillis())
                        }, Modifier.padding(gutter))
                    }
                }
            }
            if (forYou.isNotEmpty()) {
                item("for-you-title") {
                    SectionRow(ForYouText.TITLE, Modifier.padding(gutter), action = "See all", onAction = {
                        app.discoverUi.request = DiscoverRequest(query = forYouTerms.first())
                        onDiscover()
                    })
                }
                item("for-you") { ForYouRow(app, forYou, forYouTerms) { sticker -> onOpenRemoteSticker?.invoke(sticker) } }
            }
            if (!replyClosed) item("reply") {
                ReplyBanner(onFindReply, onClose = { close(HomeCards.KEY_REPLY_CLOSED) { replyClosed = it } }, Modifier.padding(gutter))
            }
            if (packsRow.isNotEmpty()) {
                item("fresh-title") { SectionRow("Fresh packs", Modifier.padding(gutter), action = "See all", onAction = onDiscover) }
                val fresh = packsRow.take(3)
                items(fresh, key = { "remote-${it.id}" }) { pack ->
                    RemotePackCard(app, pack, blurred = pack.adult && !app.adultEnabled, divider = pack != fresh.last()) {
                        if (onOpenRemotePack != null) onOpenRemotePack(pack) else preview = pack
                    }
                }
            }
            if (myPacks.isNotEmpty()) {
                item("mine-title") { SectionRow("Your packs", Modifier.padding(gutter), action = "See all", onAction = onLibrary) }
                item("mine") {
                    LazyRow(contentPadding = gutter, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        items(myPacks.take(12), key = { it.id }) { pack -> PackCover(app, pack) { onOpenPack(pack.id) } }
                    }
                }
            } else if (packsRow.isEmpty() && app.discover.configured) item("discover-link") {
                HomeLink("Browse Discover", HomeText.DISCOVER_LINE, onDiscover, Modifier.padding(gutter))
            }
            if (!whatsAppClosed) item("whatsapp") {
                WhatsAppStrip(whatsApp, onWhatsApp, onClose = { close(HomeCards.KEY_WHATSAPP_CLOSED) { whatsAppClosed = it } },
                    Modifier.padding(gutter))
            }
        }
    }
    preview?.let { pack ->
        PackPreviewSheet(app, pack, onDismiss = { preview = null },
            onSaved = { id -> preview = null; onPackSaved(id) }, scope = scope, onOpenSticker = onOpenRemoteSticker)
    }
}

/** The words of Home's "For you" row; tests read them from here. */
internal object ForYouText {
    const val TITLE = "For you"

    /** The line under the title: the words the row was searched with, so it is never a mystery why a sticker is there. */
    fun from(terms: List<String>) = "Based on " + terms.joinToString(" · ")
}

/** Discover stickers for your words in one swipeable row: a tap opens the sticker's page, a hold shares it. */
@Composable
private fun ForYouRow(app: AppModel, stickers: List<RemoteSticker>, terms: List<String>, onOpen: (RemoteSticker) -> Unit) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var sending by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(ForYouText.from(terms), Modifier.padding(horizontal = Spacing.lg), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            items(stickers, key = { it.id }) { sticker ->
                StickerTile(app.discover.imageUrl(sticker.filePath), sticker.caption ?: "Sticker", Modifier.size(84.dp),
                    animated = sticker.animated,
                    onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                    onClick = { onOpen(sticker) },
                    onLongClick = { if (!sending) SendFirst.sendRemote(app, sticker, scope, snackbar) { sending = it } })
            }
        }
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
                Text(HomeText.START_TITLE, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.sd.onVolt)
                Text(HomeText.START_LINE,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sd.onVolt.copy(alpha = 0.8f))
            }
        }
        // 48 dp to touch, and a label that needs two lines at a large font gets them (it was cut off at 44 dp, one
        // line); both buttons stay the same height.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(app.host::importPhoneFolder, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.sd.onVolt, contentColor = MaterialTheme.sd.volt),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                Text("Add from WhatsApp", textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(app.host::createFromPhoto, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.sd.onVolt),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.sd.onVolt),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                Text("Make one", textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Home's fixed words, kept short (owner, 9 Dec: fewer words). The tests read them from here, so a change of wording
 * is one edit.
 */
internal object HomeText {
    const val REPLY_TITLE = "Find a reply"
    const val REPLY_LINE = "Paste a message, get a sticker reply"
    const val FIRST_PACK = "Add your first pack to WhatsApp"
    const val KEYBOARD_ON = "Keyboard on: stickers work in every WhatsApp"
    const val KEYBOARD_OFF = "Turn on the keyboard for every WhatsApp"
    const val START_TITLE = "Start your collection"
    const val START_LINE = "Add the stickers on this phone, or make one."
    const val NO_RESULTS = "Try a mood above or another word."
    const val DISCOVER_LINE = "New stickers every day"
}

/**
 * Home's closable cards (owner, 9 Dec): each closes with its X and stays closed until the Home cards switch in
 * Settings turns them back on.
 */
object HomeCards {
    const val KEY_REPLY_CLOSED = "home_reply_closed"
    const val KEY_WHATSAPP_CLOSED = "home_whatsapp_closed"
    const val CLOSE_REPLY = "Close Find a reply"
    const val CLOSE_WHATSAPP = "Close the WhatsApp card"

    fun anyClosed(prefs: Prefs) = prefs.getBoolean(KEY_REPLY_CLOSED) || prefs.getBoolean(KEY_WHATSAPP_CLOSED)

    fun setClosed(prefs: Prefs, closed: Boolean) {
        prefs.putBoolean(KEY_REPLY_CLOSED, closed)
        prefs.putBoolean(KEY_WHATSAPP_CLOSED, closed)
    }
}

/** The X on a Home card: a 48 dp target, so it is easy to hit without opening the card. */
@Composable
private fun CloseCardButton(label: String, tint: Color, onClose: () -> Unit) {
    IconButton(onClose, Modifier.size(48.dp)) { Icon(DockIcons.Close, label, Modifier.size(18.dp), tint = tint) }
}

/** The AI reply finder, in violet: the one card on Home that uses AI. */
@Composable
private fun ReplyBanner(onClick: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val sd = MaterialTheme.sd
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(sd.popSoft)
            .clickable(role = Role.Button, onClick = onClick).padding(start = Spacing.md, top = Spacing.md, bottom = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(Radius.md)).background(sd.pop), contentAlignment = Alignment.Center) {
            Icon(DockIcons.Sparkle, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.surfaceContainerLowest)
        }
        Column(Modifier.weight(1f)) {
            Text(HomeText.REPLY_TITLE, style = MaterialTheme.typography.titleMedium, color = sd.onPopSoft)
            // No line cap: at a large font this line can need more lines, and a cap cut it mid-word.
            Text(HomeText.REPLY_LINE, style = MaterialTheme.typography.bodySmall,
                color = sd.onPopSoft.copy(alpha = 0.8f))
        }
        CloseCardButton(HomeCards.CLOSE_REPLY, sd.onPopSoft, onClose)
    }
}

/** The weekly recap: the week's counts, then the most used stickers (a tap opens one, a hold shares it). */
@Composable
private fun WeekCard(app: AppModel, week: StickerWeek, onClose: () -> Unit, modifier: Modifier) {
    val sd = MaterialTheme.sd
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(sd.accentSoft)
            .padding(start = Spacing.md, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = Spacing.md)) {
                Text(WeeklyRecap.TITLE, style = MaterialTheme.typography.titleMedium, color = sd.onAccentSoft)
                Text(WeeklyRecap.line(week.used, week.added), style = MaterialTheme.typography.bodySmall,
                    color = sd.onAccentSoft.copy(alpha = 0.8f))
            }
            CloseCardButton(WeeklyRecap.CLOSE, sd.onAccentSoft, onClose)
        }
        QuickStickerGrid(app, week.top, Modifier.padding(end = Spacing.md))
    }
}

/** Where your packs are in WhatsApp, in one line; tap for the WhatsApp tab. */
@Composable
private fun WhatsAppStrip(state: app.stickerdock.host.WhatsAppState, onClick: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val ready = state.targets.filter { it.ready }
    val packsIn = state.added.count { it.value.isNotEmpty() }
    val good = ready.isNotEmpty() && (packsIn > 0 || state.keyboardEnabled)
    val sd = MaterialTheme.sd
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(role = Role.Button, onClick = onClick).padding(start = Spacing.md, top = Spacing.md, bottom = Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (good) sd.success else sd.warning))
        Column(Modifier.weight(1f)) {
            Text(when {
                state.loading -> "Checking WhatsApp…"
                ready.isEmpty() -> "WhatsApp not found"
                packsIn > 0 -> "$packsIn ${if (packsIn == 1) "pack" else "packs"} in ${ready.joinToString(" · ") { it.label.substringBefore(" ·") }}"
                else -> HomeText.FIRST_PACK
            }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Wraps instead of ending in "…": on the phone the line was cut at "every acco…" (phone check 8 Dec).
            Text(if (state.keyboardEnabled) HomeText.KEYBOARD_ON else HomeText.KEYBOARD_OFF,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        CloseCardButton(HomeCards.CLOSE_WHATSAPP, MaterialTheme.colorScheme.onSurfaceVariant, onClose)
    }
}

@Composable
private fun NoResults(term: String, discover: Boolean, onDiscover: () -> Unit, onClear: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Nothing for “$term” yet", style = MaterialTheme.typography.titleMedium)
        Text(HomeText.NO_RESULTS,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Side by side where they fit, one under the other on a narrow screen or at a large font (they were squeezed
        // into a fixed 40 dp row and the second label was cut). "Open all" in the heading still opens My stickers.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (discover) Button(onDiscover, Modifier.heightIn(min = 48.dp)) { Text("Search Discover") }
            OutlinedButton(onClear, Modifier.heightIn(min = 48.dp)) { Text("Clear search") }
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
            // An empty pack drew a blank card (phone check 8 Dec: "Saved stickers · 0 stickers" looked broken).
            else Text(if (pack.count == 0) "Empty" else "…", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        // Two lines: one cut most names short at this width ("Shared with St…", phone check 8 Dec).
        Text(pack.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text("${pack.count} ${stickerWord(pack.count)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        append("${pack.stickerCount} ${stickerWord(pack.stickerCount)}")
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


/**
 * A grid of the user's stickers (a tap opens one, a long press shares it), for Home's search and the reply finder.
 * Lays out in rows, so it can sit in a LazyColumn.
 */
@Composable
internal fun QuickStickerGrid(app: AppModel, stickers: List<StickerItem>, modifier: Modifier = Modifier, columns: Int = 4) {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var previewId by rememberSaveable { mutableStateOf<String?>(null) }
    var addToPack by rememberSaveable { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        stickers.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { sticker ->
                    StickerTile(app.model(sticker), spokenName(app, sticker), Modifier.weight(1f),
                        animated = sticker.kind == StickerKind.ANIMATED, favorite = sticker.favorite,
                        onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE,
                        onClick = { previewId = sticker.id },
                        onLongClick = { SendFirst.sendLocal(app, sticker.id) })
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    previewId?.let { id -> remember(id) { app.library.sticker(id) } }?.let { sticker ->
        StickerSheet(app, sticker, onDismiss = { previewId = null },
            onAddToPack = { previewId = null; addToPack = sticker.id }, scope = scope)
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message ->
            addToPack = null
            message?.let { scope.notify(snackbar, it) }
        })
    }
}
