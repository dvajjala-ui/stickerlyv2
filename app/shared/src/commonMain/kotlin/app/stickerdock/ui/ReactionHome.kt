package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.library.StickerWeek
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Reactions: on Home one tap shows your stickers for it (Hinglish and English words both match). */
internal val MOODS = listOf(
    "😂" to "lol", "😤" to "gussa", "🥲" to "sad", "❤️" to "pyaar", "🙄" to "sarcasm", "😮" to "shock",
    "☕" to "chai", "🎉" to "party", "🙏" to "thanks", "😴" to "sleep",
)

/** A library that takes longer than this to answer gets placeholder tiles; a normal start never flashes them. */
private const val SLOW_LIBRARY_MS = 250L

/**
 * Home: send one of your own stickers now. Search and "Reply to a chat", the reactions, then a big grid of what you
 * send most lately, like, or added last. Everything on it is yours; finding new things to add is Discover's job, so
 * Home shows no public packs and points there only when your own stickers have no answer ([homeSections]).
 */
@Composable
internal fun ReactionHome(
    app: AppModel,
    modifier: Modifier,
    onFindReply: () -> Unit,
    onLibrary: (MineView) -> Unit,
    /** Opens Discover, on a search for the given words when there are any. */
    onDiscover: (String?) -> Unit,
    onWhatsApp: () -> Unit,
    onOpenPack: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // A picked reaction is a search of its own, kept out of the search field so the field stays free to type in.
    var mood by rememberSaveable { mutableStateOf<String?>(null) }
    var shelfChoice by rememberSaveable { mutableStateOf<HomeShelf?>(null) }
    val adult = app.adultEnabled
    // The moods picked on the first-run page lead the row; the rest keep their order.
    val moods = remember(app) { Onboarding.ordered(MOODS, Onboarding.picks(app.host.prefs)) { it.second } }
    val typed = query.trim()
    val term = typed.ifEmpty { mood.orEmpty() }
    val focus = LocalFocusManager.current
    // null until the library has answered. The start card is for an empty library, not for one that is still
    // loading: with an empty list as the first value it flashed on every start before the stickers arrived.
    val recent by remember(adult) { app.library.recentFlow(HOME_STICKERS, adult) }.collectAsState(null)
    val liked by remember(adult) {
        app.library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = HOME_STICKERS))
    }.collectAsState(null)
    val newest by remember(adult) {
        app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = HOME_STICKERS))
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
    val prefs = app.host.prefs
    var whatsAppClosed by remember { mutableStateOf(prefs.getBoolean(HomeCards.KEY_WHATSAPP_CLOSED)) }
    fun closeWhatsApp() {
        whatsAppClosed = true
        prefs.putBoolean(HomeCards.KEY_WHATSAPP_CLOSED, true)
        scope.notify(snackbar, "Card closed. You can bring it back in Settings.") {
            whatsAppClosed = false
            prefs.putBoolean(HomeCards.KEY_WHATSAPP_CLOSED, false)
        }
    }
    // Once a week (TODO 13): what you used and saved, and your most used stickers. Closes for the week with its X.
    var week by remember { mutableStateOf<StickerWeek?>(null) }
    LaunchedEffect(adult) {
        week = withContext(Dispatchers.Default) { WeeklyRecap.load(prefs, app.library, adult) }
    }

    // All three have answered: the grid opens on the right shelf at once instead of changing as they arrive.
    val loaded = recent != null && liked != null && newest != null
    val counts = Triple(recent.orEmpty().size, liked.orEmpty().size, newest.orEmpty().size)
    val shelves = homeShelves(counts.first, counts.second, counts.third)
    val shelf = homeShelf(shelfChoice, counts.first, counts.second, counts.third)
    val matches = results.ifEmpty { fuzzy }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SLOW_LIBRARY_MS); slow = true }
    fun showEverything() { query = ""; mood = null; focus.clearFocus() }

    val sections = homeSections(
        stickers = if (loaded) shelf != null else null, searching = term.isNotEmpty(), found = matches.isNotEmpty(),
        shelves = shelves.size, discover = app.discover.configured, week = week != null, packs = myPacks.isNotEmpty(),
        whatsApp = !whatsAppClosed,
    )
    val gutter = PaddingValues(horizontal = Spacing.lg)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        sections.forEach { section ->
            when (section) {
                HomeSection.SEARCH -> item("search") {
                    Column(Modifier.fillMaxWidth().padding(gutter), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        SearchPill(query, { query = it; if (it.isNotBlank()) mood = null },
                            "Search your stickers, try “arre yaar”", onSearch = { focus.clearFocus() })
                        ReplyButton(onFindReply)
                    }
                }
                HomeSection.MOODS -> item("moods") {
                    ReactionRail(moods, selected = term.lowercase()) { word ->
                        mood = if (term.equals(word, ignoreCase = true)) null else word
                        query = ""; focus.clearFocus()
                    }
                }
                HomeSection.SHELVES -> item("shelves") {
                    PillTabs<HomeShelf?>(shelves, if (term.isEmpty()) shelf else null, { it?.label.orEmpty() }, { picked ->
                        shelfChoice = picked; showEverything()
                    }, Modifier.padding(gutter))
                }
                HomeSection.WAITING -> if (slow) item("waiting") { WaitingGrid(Modifier.padding(gutter)) }
                HomeSection.STICKERS -> item("stickers") {
                    val open = shelf ?: return@item
                    val shown = when (open) {
                        HomeShelf.RECENT -> recent
                        HomeShelf.LIKED -> liked
                        HomeShelf.NEW -> newest
                    }.orEmpty().take(HOME_STICKERS)
                    Column(Modifier.padding(gutter), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        // With one shelf there are no tabs to name it.
                        if (shelves.size == 1) SectionRow("Just added")
                        if (!app.heldToShare) Text(HomeText.SEND_HINT, Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        QuickStickerGrid(app, shown, columns = HOME_COLUMNS)
                        TextButton({ onLibrary(open.view) }, Modifier.heightIn(min = 48.dp)) { Text(open.all) }
                    }
                }
                HomeSection.RESULTS -> {
                    if (matches.isNotEmpty()) {
                        if (typed.isNotEmpty() || results.isEmpty()) item("results-title") {
                            SectionRow(if (results.isEmpty()) "Closest matches" else "Your stickers", Modifier.padding(gutter),
                                action = "Open all", onAction = { onLibrary(MineView.STICKERS) })
                        }
                        item("results") { QuickStickerGrid(app, matches, Modifier.padding(gutter), columns = HOME_COLUMNS) }
                    } else if (searched) item("no-results") {
                        NoResults(term, app.discover.configured, onDiscover = { onDiscover(term) },
                            clear = if (typed.isEmpty()) "Show all" else "Clear search", onClear = ::showEverything,
                            Modifier.padding(gutter))
                    }
                }
                HomeSection.START -> item("start") { StartCard(app, Modifier.padding(gutter)) }
                HomeSection.DISCOVER -> item("discover-link") {
                    if (term.isEmpty()) HomeLink("Browse Discover", HomeText.DISCOVER_LINE, { onDiscover(null) }, Modifier.padding(gutter))
                    else HomeLink(HomeText.moreInDiscover(term), null, { onDiscover(term) }, Modifier.padding(gutter))
                }
                HomeSection.WEEK -> week?.let { shown ->
                    item("week") {
                        WeekCard(app, shown, onClose = {
                            week = null
                            WeeklyRecap.close(prefs, app.library.nowMillis())
                        }, Modifier.padding(gutter))
                    }
                }
                HomeSection.PACKS -> {
                    item("mine-title") {
                        SectionRow("Your packs", Modifier.padding(gutter), action = "See all", onAction = { onLibrary(MineView.PACKS) })
                    }
                    item("mine") {
                        LazyRow(contentPadding = gutter, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            items(myPacks.take(12), key = { it.id }) { pack -> PackCover(app, pack) { onOpenPack(pack.id) } }
                        }
                    }
                }
                HomeSection.WHATSAPP -> item("whatsapp") {
                    WhatsAppStrip(app.host, whatsApp, onWhatsApp, onClose = ::closeWhatsApp, Modifier.padding(gutter))
                }
            }
        }
    }
}

/** The reply finder's permanent door (TODO 28): a full-width button in the AI violet, so it does not read as a link. */
@Composable
private fun ReplyButton(onClick: () -> Unit) {
    val sd = MaterialTheme.sd
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.pill)).background(sd.popSoft)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(DockIcons.Chat, null, Modifier.size(20.dp), tint = sd.onPopSoft)
        Text(HomeText.REPLY_TITLE, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = sd.onPopSoft)
        Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = sd.onPopSoft)
    }
}

/**
 * The reactions as big round faces with their word below: Home's own look, and its fastest way to a sticker. A tap
 * fills the grid with your stickers for that word; a second tap goes back.
 */
@Composable
private fun ReactionRail(moods: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    // Sized in dp: the face must stay inside its circle whatever the phone's font size is. The word below does scale.
    val face = with(LocalDensity.current) { 28.dp.toSp() }
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        items(moods, key = { it.second }) { (emoji, word) ->
            val on = word == selected
            Column(
                Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(Radius.lg))
                    .selectable(selected = on, role = Role.Tab) { onPick(word) }.padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Box(Modifier.size(52.dp).clip(CircleShape)
                    .background(if (on) MaterialTheme.sd.volt else MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center) {
                    // The word says it; a screen reader need not name the face too.
                    Text(emoji, Modifier.clearAndSetSemantics {}, fontSize = face)
                }
                Text(word, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** The grid's outline while a large library is still answering. */
@Composable
private fun WaitingGrid(modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        repeat(HOME_STICKERS / HOME_COLUMNS) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                repeat(HOME_COLUMNS) { StickerTilePlaceholder(Modifier.weight(1f)) }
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
                Text(if (app.host.canOpenWhatsAppFolder) HomeText.START_LINE else HomeText.START_LINE_FILES,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sd.onVolt.copy(alpha = 0.8f))
            }
        }
        // 48 dp to touch, and a label that needs two lines at a large font gets them (it was cut off at 44 dp, one
        // line); both buttons stay the same height.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(app.host::importPhoneFolder, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.sd.onVolt, contentColor = MaterialTheme.sd.volt),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                Text(if (app.host.canOpenWhatsAppFolder) "Add from WhatsApp" else HomeText.FOLDER, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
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
    const val REPLY_TITLE = "Reply to a chat"
    const val FIRST_PACK = "Add your first pack to WhatsApp"
    const val KEYBOARD_ON = "Keyboard on: stickers work in every WhatsApp"
    const val KEYBOARD_OFF = "Turn on the keyboard for every WhatsApp"
    /** The iPhone's lines: it can't tell what WhatsApp holds or whether the keyboard is on, so they ask for nothing. */
    const val SEND_PACK = "Send a pack to WhatsApp"
    const val KEYBOARD_COPIES = "Or copy a sticker with the keyboard and paste it in a chat"
    const val START_LINE_FILES = "Add sticker files or pictures, or make one."
    const val FOLDER = "Choose a folder"
    const val FOLDER_LINE = "Pick a folder in Files that holds stickers or pictures"
    const val START_TITLE = "Start your collection"
    const val START_LINE = "Add the stickers on this phone, or make one."
    const val NO_RESULTS = "Try a mood above or another word."
    const val DISCOVER_LINE = "New stickers every day"
    const val SEND_HINT = "Hold a sticker to send it. Tap to open it."

    fun moreInDiscover(term: String) = "Find more “$term” in Discover"
}

/** The WhatsApp status card can be closed and restored in Settings. */
object HomeCards {
    const val KEY_WHATSAPP_CLOSED = "home_whatsapp_closed"
    const val CLOSE_WHATSAPP = "Close the WhatsApp card"
}

/** The X on a Home card: a 48 dp target, so it is easy to hit without opening the card. */
@Composable
private fun CloseCardButton(label: String, tint: Color, onClose: () -> Unit) {
    IconButton(onClose, Modifier.size(48.dp)) { Icon(DockIcons.Close, label, Modifier.size(18.dp), tint = tint) }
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
private fun WhatsAppStrip(host: app.stickerdock.host.HostActions, state: app.stickerdock.host.WhatsAppState,
                          onClick: () -> Unit, onClose: () -> Unit, modifier: Modifier) {
    val ready = state.targets.filter { it.ready }
    val packsIn = state.added.count { it.value.isNotEmpty() }
    // Where the phone can't say what WhatsApp holds (iPhone), finding WhatsApp is all there is to check.
    val good = ready.isNotEmpty() && (packsIn > 0 || state.keyboardEnabled || !host.whatsAppFollowsEdits)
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
                host.whatsAppFollowsEdits -> HomeText.FIRST_PACK
                else -> HomeText.SEND_PACK
            }, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // Wraps instead of ending in "…": on the phone the line was cut at "every acco…" (phone check 8 Dec).
            Text(when {
                !host.knowsKeyboardState -> HomeText.KEYBOARD_COPIES
                state.keyboardEnabled -> HomeText.KEYBOARD_ON
                else -> HomeText.KEYBOARD_OFF
            },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        CloseCardButton(HomeCards.CLOSE_WHATSAPP, MaterialTheme.colorScheme.onSurfaceVariant, onClose)
    }
}

@Composable
private fun NoResults(term: String, discover: Boolean, onDiscover: () -> Unit, clear: String, onClear: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Nothing for “$term” yet", style = MaterialTheme.typography.titleMedium)
        Text(HomeText.NO_RESULTS,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // Side by side where they fit, one under the other on a narrow screen or at a large font (they were squeezed
        // into a fixed 40 dp row and the second label was cut).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (discover) Button(onDiscover, Modifier.heightIn(min = 48.dp)) { Text("Search Discover") }
            OutlinedButton(onClear, Modifier.heightIn(min = 48.dp)) { Text(clear) }
        }
    }
}

@Composable
private fun HomeLink(title: String, description: String?, onClick: () -> Unit, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
