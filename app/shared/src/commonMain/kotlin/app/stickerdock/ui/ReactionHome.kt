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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerKind
import app.stickerdock.core.Tags
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.library.StickerWeek
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Reactions: on Home one tap shows your stickers for it (Hinglish and English words both match). */
internal val MOODS = listOf(
    "😂" to "lol", "😤" to "gussa", "🥲" to "sad", "❤️" to "pyaar", "🙄" to "sarcasm", "😮" to "shock",
    "☕" to "chai", "🎉" to "party", "🙏" to "thanks", "😴" to "sleep",
)

/** A library that takes longer than this to answer gets placeholder tiles; a normal start never flashes them. */
private const val SLOW_LIBRARY_MS = 250L

/** By then the last tile of the first screen has sprung up. */
private const val GREETING_MS = 900L

/** From here on the grid has five to a row. */
private val WIDE_SCREEN = 600.dp

/** Search answers looked at for a mood's picture. */
private const val MOOD_POOL = 12

/**
 * Home: send one of your own stickers now. Search, the moods shown by your own stickers, a row of big ones ready to go,
 * "Reply to a chat", then the grid of what you send most lately, like, or added last, and your packs. Everything on it is
 * yours; finding new things to add is Discover's job, so Home shows no public packs and points there only when your own
 * stickers have no answer ([homeSections]).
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
    val recent by remember(adult) { app.library.recentFlow(HOME_POOL, adult) }.collectAsState(null)
    val liked by remember(adult) {
        app.library.stickersFlow(StickerFilter(favoritesOnly = true, includeAdult = adult, limit = HOME_POOL))
    }.collectAsState(null)
    val newest by remember(adult) {
        app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = HOME_POOL))
    }.collectAsState(null)
    val moving by remember(adult) {
        app.library.stickersFlow(StickerFilter(kind = StickerKind.ANIMATED, includeAdult = adult, limit = HERO_STICKERS))
    }.collectAsState(null)
    // Your own sticker for each mood: the same search a tap on the mood runs, so the picture is one of its answers. The
    // newest sticker is only watched as a signal that something in the library changed.
    val faces by remember(adult) {
        val words = MOODS.map { it.second }
        app.library.stickersFlow(StickerFilter(includeAdult = adult, limit = 1)).conflate().map {
            moodFaces(words, words.associateWith { word ->
                app.library.stickers(StickerFilter(query = word, includeAdult = adult, limit = MOOD_POOL, typos = false))
            })
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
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

    // All of them have answered: the grid opens on the right shelf at once instead of changing as they arrive.
    val loaded = recent != null && liked != null && newest != null && moving != null
    val counts = Triple(recent.orEmpty().size, liked.orEmpty().size, newest.orEmpty().size)
    val shelves = homeShelves(counts.first, counts.second, counts.third)
    val shelf = homeShelf(shelfChoice, counts.first, counts.second, counts.third)
    val matches = results.ifEmpty { fuzzy }
    fun onShelf(which: HomeShelf) = when (which) {
        HomeShelf.RECENT -> recent
        HomeShelf.LIKED -> liked
        HomeShelf.NEW -> newest
    }.orEmpty()
    val hero = remember(recent, liked, moving, newest) {
        if (!loaded) return@remember emptyList()
        // The shelf Home opens on by itself, not the picked one: changing tabs must not shuffle the big row.
        val below = homeShelf(null, counts.first, counts.second, counts.third)?.let(::onShelf).orEmpty().take(HOME_STICKERS)
        homeHero(recent.orEmpty(), liked.orEmpty(), moving.orEmpty(), newest.orEmpty(), below.mapTo(HashSet()) { it.id })
    }
    val open = rememberStickerOpener(app)
    // The tiles spring up once, when Home first has its stickers; coming back to Home finds them in place.
    var greeted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(loaded) { if (loaded) { delay(GREETING_MS); greeted = true } }
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(SLOW_LIBRARY_MS); slow = true }
    fun showEverything() { query = ""; mood = null; focus.clearFocus() }

    val sections = homeSections(
        stickers = if (loaded) shelf != null else null, searching = term.isNotEmpty(), found = matches.isNotEmpty(),
        shelves = shelves.size, discover = app.discover.configured, week = week != null, packs = myPacks.isNotEmpty(),
        whatsApp = !whatsAppClosed, hero = hero.isNotEmpty(),
    )
    // A tablet, or a phone held sideways.
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= WIDE_SCREEN
    val gutter = PaddingValues(horizontal = Spacing.lg)
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item("brand") { Box(Modifier.height(56.dp).padding(gutter), contentAlignment = Alignment.CenterStart) { Wordmark() } }
        sections.forEach { section ->
            when (section) {
                HomeSection.SEARCH -> stickyHeader("search") {
                    // Stays while the name above it scrolls away: searching is one tap from anywhere on Home.
                    Box(Modifier.background(MaterialTheme.colorScheme.background).padding(vertical = Spacing.xs)) {
                        SearchPill(query, { query = it; if (it.isNotBlank()) mood = null },
                            "Search your stickers, try “arre yaar”", Modifier.padding(gutter), onSearch = { focus.clearFocus() })
                    }
                }
                HomeSection.MOODS -> item("moods") {
                    MoodRail(app, moods, faces, selected = term.lowercase(), fresh = !greeted) { word ->
                        mood = if (term.equals(word, ignoreCase = true)) null else word
                        query = ""; focus.clearFocus()
                    }
                }
                HomeSection.HERO -> item("hero") {
                    Column {
                        HomeTitle(HomeIcons.Send, HomeText.HERO_TITLE, Modifier.padding(gutter))
                        HeroRow(app, hero, fresh = !greeted, onOpen = open)
                    }
                }
                HomeSection.REPLY -> item("reply") { ReplyButton(onFindReply, Modifier.padding(gutter)) }
                HomeSection.SHELVES -> item("shelves") {
                    ShelfTabs(shelves, if (term.isEmpty()) shelf else null, Modifier.padding(gutter)) { picked ->
                        shelfChoice = picked; showEverything()
                    }
                }
                HomeSection.WAITING -> if (slow) item("waiting") {
                    WaitingGrid(homeColumns(HOME_STICKERS, wide), Modifier.padding(gutter))
                }
                HomeSection.STICKERS -> item("stickers") {
                    val opened = shelf ?: return@item
                    val all = onShelf(opened)
                    val columns = homeColumns(all.size, wide)
                    val shown = all.take(homeGridSize(columns))
                    Column(Modifier.padding(gutter), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        // With one shelf there are no tabs to name it.
                        if (shelves.size == 1) HomeTitle(DockIcons.Library, "Just added")
                        if (!app.heldToShare) Text(HomeText.SEND_HINT, Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        QuickStickerGrid(app, shown, columns = columns)
                        TextButton({ onLibrary(opened.view) }, Modifier.heightIn(min = 48.dp)) { Text(opened.all) }
                    }
                }
                HomeSection.RESULTS -> {
                    if (matches.isNotEmpty()) {
                        if (typed.isNotEmpty() || results.isEmpty()) item("results-title") {
                            SectionRow(if (results.isEmpty()) "Closest matches" else "Your stickers", Modifier.padding(gutter),
                                action = "Open all", onAction = { onLibrary(MineView.STICKERS) })
                        }
                        item("results") {
                            QuickStickerGrid(app, matches, Modifier.padding(gutter), columns = homeColumns(HOME_STICKERS, wide))
                        }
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
                        HomeTitle(DockIcons.Library, "Your packs", Modifier.padding(gutter), action = "See all", onAction = { onLibrary(MineView.PACKS) })
                    }
                    items(myPacks.take(HOME_PACKS), key = { "pack-${it.id}" }) { pack ->
                        HomePackRow(app, pack, packStep(pack, whatsApp, app.host.whatsAppFollowsEdits), Modifier.padding(gutter),
                            onAdd = { app.host.addToAllWhatsApps(pack.id) }, onOpen = { onOpenPack(pack.id) })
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
private fun ReplyButton(onClick: () -> Unit, modifier: Modifier) {
    val sd = MaterialTheme.sd
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(Radius.pill)).background(sd.popSoft)
            .clickable(role = Role.Button, onClick = onClick).padding(start = Spacing.sm, end = Spacing.lg, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(sd.pop), contentAlignment = Alignment.Center) {
            Icon(DockIcons.Chat, null, Modifier.size(20.dp), tint = sd.onPop)
        }
        Text(HomeText.REPLY_TITLE, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = sd.onPopSoft)
        Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = sd.onPopSoft)
    }
}

/** The grid's outline while a large library is still answering. */
@Composable
private fun WaitingGrid(columns: Int, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        repeat(homeGridSize(columns) / columns) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                repeat(columns) { StickerTilePlaceholder(Modifier.weight(1f)) }
            }
        }
    }
}

/** The empty-library start: two big, plain choices instead of a blank screen. */
@Composable
private fun StartCard(app: AppModel, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.sd.accentSoft)
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        // Sideways there is no height to spare for it.
        if (!isLowAndWide()) StickerCollage(Modifier.fillMaxWidth().height(196.dp))
        Text(HomeText.START_TITLE, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.sd.onAccentSoft)
        Text(if (app.host.canOpenWhatsAppFolder) HomeText.START_LINE else HomeText.START_LINE_FILES,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.sd.onAccentSoft)
        // 48 dp to touch, and a label that needs two lines at a large font gets them (it was cut off at 44 dp, one
        // line); both buttons stay the same height.
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Button(app.host::importPhoneFolder, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.sd.ink, contentColor = MaterialTheme.sd.onInk),
                contentPadding = PaddingValues(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                Text(if (app.host.canOpenWhatsAppFolder) "Add from WhatsApp" else HomeText.FOLDER, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(app.host::createFromPhoto, Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.sd.onAccentSoft),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.sd.onAccentSoft),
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
    const val HERO_TITLE = "Ready to send"
    const val SEND_HINT = "Hold a sticker to send it. Tap to open it."

    /** What TalkBack says for a big sticker's own Send button. */
    fun send(sticker: String) = "Send $sticker"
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
        QuickStickerGrid(app, week.top, Modifier.padding(end = Spacing.md), playing = 0)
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
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(Radius.sm)).background(if (good) sd.successSoft else sd.warningSoft),
            contentAlignment = Alignment.Center) {
            Icon(DockIcons.Chat, null, Modifier.size(22.dp), tint = if (good) sd.onSuccessSoft else sd.onWarningSoft)
        }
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
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(Radius.sm)).background(MaterialTheme.sd.volt), contentAlignment = Alignment.Center) {
            Icon(DockIcons.Discover, null, Modifier.size(22.dp), tint = MaterialTheme.sd.onVolt)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * A grid of the user's stickers (a tap opens one, a long press shares it), for Home's search and the reply finder.
 * Lays out in rows, so it can sit in a LazyColumn.
 */
@Composable
internal fun QuickStickerGrid(app: AppModel, stickers: List<StickerItem>, modifier: Modifier = Modifier, columns: Int = 4,
                              /** How many moving ones play at once; the rest show their first frame. */
                              playing: Int = HomeMotion.GRID) {
    val open = rememberStickerOpener(app)
    val live = remember(stickers, playing) { playingIds(stickers, playing) }
    // On ink a sticker's own dark outline or black lettering would vanish, so there the tiles keep a quiet fill.
    val fill = if (isDarkSd()) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        stickers.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { sticker ->
                    HomeSticker(app, sticker, Modifier.weight(1f).aspectRatio(1f), sticker.id in live, fill) { open(sticker.id) }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
