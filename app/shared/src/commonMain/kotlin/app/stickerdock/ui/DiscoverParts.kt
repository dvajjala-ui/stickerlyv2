package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.stickerdock.core.Formats
import app.stickerdock.discover.DiscoverClient
import app.stickerdock.discover.DiscoverRules
import app.stickerdock.discover.DiscoverSearch
import app.stickerdock.discover.FeedPager
import app.stickerdock.discover.ForYou
import app.stickerdock.discover.MotionFilter
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchHistory
import app.stickerdock.discover.SourceCredit
import app.stickerdock.discover.StickerTwins
import app.stickerdock.host.Prefs
import app.stickerdock.library.Origin
import app.stickerdock.library.StickerItem
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What another screen asks Discover to show: words to search for (a tapped tag), or a category to browse. */
data class DiscoverRequest(val query: String = "", val category: String? = null)

/**
 * Discover state that outlives one screen: the search calls (which remember what this backend can't do yet), recent
 * searches, the lists already loaded (so coming back from a pack page keeps your place), pack thumbnails, and the
 * packs and stickers already seen, so a page opens at once from what the list showed.
 */
private const val TRAIL_BEFORE = 15
private const val TRAIL_AFTER = 30
private const val KEY_SWIPED = "discover_swiped"
private const val KEY_PEEKED = "discover_peeked"

class DiscoverUi(private val client: DiscoverClient, private val prefs: Prefs) {
    val search = DiscoverSearch(client)

    var request by mutableStateOf<DiscoverRequest?>(null)

    /** Recent searches, newest first. Stored on this device only. */
    var history by mutableStateOf(SearchHistory.decode(prefs.getString(SearchHistory.KEY)))
        private set

    fun noteSearch(query: String) = store(SearchHistory.add(history, query))
    fun forgetSearch(query: String) = store(SearchHistory.remove(history, query))
    fun clearHistory() = store(emptyList())

    private fun store(next: List<String>) {
        if (next == history) return
        history = next
        prefs.putString(SearchHistory.KEY, SearchHistory.encode(next))
    }

    // The current lists. Kept while the filters stay the same, so a pushed page or another tab doesn't reload them.
    private var stickerList: Pair<Any, FeedPager<RemoteSticker>>? = null
    private var packList: Pair<Any, FeedPager<RemotePack>>? = null
    /** When those lists were last fetched (the library's clock), so a long-kept list is renewed on return. */
    var listsLoadedAt = 0L

    fun stickerPager(key: Any, make: () -> FeedPager<RemoteSticker>): FeedPager<RemoteSticker> =
        stickerList?.takeIf { it.first == key }?.second ?: make().also { stickerList = key to it }

    fun packPager(key: Any, make: () -> FeedPager<RemotePack>): FeedPager<RemotePack> =
        packList?.takeIf { it.first == key }?.second ?: make().also { packList = key to it }

    private val packs = LinkedHashMap<String, RemotePack>()
    private val stickers = LinkedHashMap<String, RemoteSticker>()

    fun keep(pack: RemotePack) { packs.remove(pack.id); packs[pack.id] = pack; trim(packs) }
    /** Opens [sticker] as one of [row]: its page then swipes on to the stickers around it, as they stood in the row. */
    fun keep(sticker: RemoteSticker, row: List<RemoteSticker>) {
        val at = row.indexOfFirst { it.id == sticker.id }
        val around = if (at < 0) listOf(sticker) else row.subList(maxOf(0, at - TRAIL_BEFORE), minOf(row.size, at + TRAIL_AFTER + 1))
        around.forEach(::keep)
        keep(sticker)
        trail = around.map { it.id }
    }
    /** The ids of the row the last sticker was opened from ([keep]). */
    var trail: List<String> = emptyList()
        private set
    fun trailFor(id: String): List<String> = trail.takeIf { id in it } ?: listOf(id)

    /** True once someone swiped from one sticker to the next; from then on the page stops explaining it. */
    var swiped by mutableStateOf(prefs.getBoolean(KEY_SWIPED))
        private set
    fun noteSwiped() { if (!swiped) { prefs.putBoolean(KEY_SWIPED, true); swiped = true } }

    /** True once someone held a sticker in Discover to look at it; from then on Discover stops explaining it. */
    var peeked by mutableStateOf(prefs.getBoolean(KEY_PEEKED))
        private set
    fun notePeeked() { if (!peeked) { prefs.putBoolean(KEY_PEEKED, true); peeked = true } }

    /** Counts taps on the Discover tab while Discover is already open: each one asks for the top of the page. */
    var toTop by mutableIntStateOf(0)

    fun keep(sticker: RemoteSticker) { stickers.remove(sticker.id); stickers[sticker.id] = sticker; trim(stickers) }
    fun pack(id: String): RemotePack? = packs[id]
    fun sticker(id: String): RemoteSticker? = stickers[id]
    private fun <T> trim(map: LinkedHashMap<String, T>) { while (map.size > KEPT) map.remove(map.keys.first()) }

    /** Image paths for a pack row's thumbnails, by [thumbKey]. Absent = not loaded yet. */
    val thumbs = mutableStateMapOf<String, List<String>>()

    /** False after the one-request-per-page preview call was unavailable; rows then fetch their own thumbnails. */
    var batchPreviews by mutableStateOf(true)
        private set

    fun thumbKey(pack: RemotePack) = "${pack.id}:${pack.version}"

    /**
     * Thumbnails for a whole page of packs in one request, when the backend offers it. [includeAdult] is the viewer's
     * 18+ setting: without it an 18+ pack is not asked for, and nothing is remembered for it.
     */
    suspend fun loadPreviews(list: List<RemotePack>, includeAdult: Boolean) {
        val need = list.filter { thumbKey(it) !in thumbs && DiscoverRules.isId(it.id) && (includeAdult || !it.adult) }
        if (need.isEmpty()) return
        val batch = search.packPreviews(need.map { it.id }, includeAdult, THUMBS)
        batchPreviews = batch != null
        if (batch == null) return
        // A pack the call returned nothing for shows its cover, so its placeholders don't wait forever.
        need.forEach { pack -> thumbs[thumbKey(pack)] = batch[pack.id].orEmpty().ifEmpty { listOfNotNull(pack.coverPath) } }
    }

    /** One pack's thumbnails the older way (its sticker list), as the pack rows did before the preview call existed. */
    suspend fun loadThumbs(pack: RemotePack) {
        val key = thumbKey(pack)
        if (key in thumbs) return
        val paths = try {
            client.packStickers(pack.id).filter { it.adult == pack.adult }.take(THUMBS).map { it.filePath }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyList()
        }
        if (key !in thumbs) thumbs[key] = paths.ifEmpty { listOfNotNull(pack.coverPath) }
    }

    /** Packs being saved right now, by id, so every place that shows one says so. */
    internal val adding = mutableStateMapOf<String, Boolean>()

    /** The "For you" row as last built; kept, so coming back to Discover shows it at once. */
    internal var forYou by mutableStateOf<ForYouPick?>(null)
        private set

    // Discover's best stickers, which "For you" and the sticker twins choose from on the phone: with the 18+ setting
    // they were asked for with, and the day.
    private var pool: Triple<Boolean, Long, List<RemoteSticker>>? = null

    /** The same request from every phone, so it says nothing about who asks. Null when Discover can't be reached. */
    internal suspend fun pool(includeAdult: Boolean, day: Long, fresh: Boolean = false): List<RemoteSticker>? {
        pool?.takeIf { !fresh && it.first == includeAdult && it.second == day }?.let { return it.third }
        return try {
            search.feed(includeAdult, limit = ForYou.POOL).also { pool = Triple(includeAdult, day, it) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Builds "For you" from Discover's best stickers, on the phone ([ForYou.pick]). [signals] gets those stickers, to
     * find the liked ones among them. Someone who has chosen nothing yet has no row, and nothing is asked for.
     */
    internal suspend fun loadForYou(chosen: Boolean, includeAdult: Boolean, day: Long, fresh: Boolean,
                                    signals: (List<RemoteSticker>) -> ForYou.Signals, owned: (RemoteSticker) -> Boolean) {
        if (!chosen) { forYou = null; return }
        val offered = pool(includeAdult, day, fresh) ?: return   // offline: a row that is there stays
        val row = withContext(Dispatchers.Default) {
            ForYou.pick(offered, ForYou.taste(signals(offered)), includeAdult, day, owned = owned)
        }
        forYou = ForYouPick(row.terms, includeAdult, row.stickers)
    }

    /** "Top this week", or the month while a week holds too little; null until Discover has answered. */
    internal var top by mutableStateOf<TopPicks?>(null)
        private set

    private var topLoadedAt = 0L

    /** Keeps the ranking there is while it is recent ([maxAge] at [now]), unless 18+ changed or [fresh] is asked for. */
    internal suspend fun loadTop(includeAdult: Boolean, now: Long, maxAge: Long, fresh: Boolean) {
        if (!fresh && top?.adult == includeAdult && now - topLoadedAt < maxAge) return
        val next = coroutineScope {
            val stickers = async { ranked { days -> search.topStickers(days, includeAdult) } }
            val packs = async { ranked { days -> search.topPacks(days, includeAdult) } }
            TopPicks(includeAdult, stickers.await(), packs.await())
        }
        top = next
        topLoadedAt = now
        loadPreviews(next.packs.rows, includeAdult)
    }

    private suspend fun <T> ranked(ask: suspend (days: Int) -> List<T>): Ranked<T> {
        for (days in listOf(7, 30)) ask(days).let { if (it.size >= TOP_MIN) return Ranked(days, it) }
        return Ranked(7, emptyList())
    }

    /** How many people like a sticker, by its id; only what has been asked for ([loadLikes]) is here. */
    internal val likes = mutableStateMapOf<String, Int>()

    /** Where the counts come from; null in a build without them. Set once, by [AppModel]. */
    internal var likeCounts: (suspend (List<String>) -> Map<String, Int>)? = null

    /** The counts for a page of stickers in one request. Offline, or without counts, nothing is shown.
     *  False when asking failed. */
    internal suspend fun loadLikes(ids: List<String>): Boolean {
        val ask = likeCounts ?: return true
        val wanted = ids.filter(DiscoverRules::isId).distinct()
        if (wanted.isEmpty()) return true
        val found = try {
            ask(wanted)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        if (likes.size > KEPT * 5) likes.clear()
        if (found.isEmpty()) return true   // no connection looks the same as no likes, so what is known stays
        // A sticker nobody likes any more has no answer, so its old count goes.
        wanted.forEach { id -> found[id]?.let { likes[id] = it } ?: likes.remove(id) }
        return true
    }

    // Stickers of the wall whose likes were asked for already, so coming back to Discover asks nothing twice.
    private val wallLikes = HashSet<String>()

    /** The counts for what the wall gained since the last call: one request per page of the feed. */
    internal suspend fun loadWallLikes(ids: List<String>) {
        val more = ids.filter { it !in wallLikes }
        if (more.isEmpty()) return
        if (loadLikes(more)) wallLikes += more   // without an answer they are asked for again
    }

    /** The list is being fetched anew, so its counts are too. */
    internal fun forgetWallLikes() {
        wallLikes.clear()
        likesTurn++
    }

    /** Goes up when the wall's counts are to be fetched again, also when the list itself comes back unchanged. */
    internal var likesTurn by mutableStateOf(0)
        private set

    /** The sticker twins as last worked out, for the stickers and 18+ setting in [Twins.key]. */
    internal var twins by mutableStateOf<Twins?>(null)
        private set

    /**
     * Finds the twin of each sticker in [mine] (most used first). One that came from Discover is looked up by its
     * Discover id, the call its page makes for "More like this"; for any other, its words are compared on the phone.
     */
    internal suspend fun loadTwins(mine: List<StickerItem>, includeAdult: Boolean, day: Long, owned: (RemoteSticker) -> Boolean) {
        val key = Triple(mine.map { it.id }, includeAdult, day)
        if (twins?.let { it.key == key && !it.failed } == true) return
        if (mine.isEmpty()) { twins = Twins(key, emptyList(), nothingSent = true); return }
        val offered = pool(includeAdult, day)
        if (offered == null) { twins = Twins(key, emptyList(), failed = true); return }
        val near = mine.filter { it.origin == Origin.DISCOVER.name && it.originRef?.let(DiscoverRules::isId) == true }
            .take(TWIN_LOOKUPS).mapNotNull { own ->
                val id = own.originRef.orEmpty()
                val seed = sticker(id) ?: RemoteSticker(id, sha256 = own.sha256, filePath = "")
                try {
                    search.relatedStickers(seed, includeAdult).takeIf { it.isNotEmpty() }?.let { own.id to it }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null   // the stickers already here are compared instead
                }
            }.toMap()
        val pairs = withContext(Dispatchers.Default) { StickerTwins.pairs(mine, offered, near, includeAdult, owned = owned) }
        twins = Twins(key, pairs)
    }

    private companion object {
        const val KEPT = 200
        const val THUMBS = 5
        /** Requests the twins may cost: one for each of the most used stickers that came from Discover. */
        const val TWIN_LOOKUPS = 4
    }
}

/** A ranking shorter than this is not shown: three is the least that reads as one. */
internal const val TOP_MIN = 3

/** A ranking over the last [days] days, number 1 first. */
internal data class Ranked<T>(val days: Int, val rows: List<T>)

internal data class TopPicks(val adult: Boolean, val stickers: Ranked<RemoteSticker>, val packs: Ranked<RemotePack>)

/** [failed]: Discover could not be reached, so there is no answer yet. [nothingSent]: no sticker to find a twin for. */
internal data class Twins(val key: Any, val pairs: List<StickerTwins.Match>, val failed: Boolean = false, val nothingSent: Boolean = false)

/** Lets a full-width child (chips, pack rows) run under the grid's side padding to the screen edge. */
internal fun Modifier.bleed(side: Dp) = layout { measurable, constraints ->
    val extra = (side * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

// Owner decision 2026-12-03: no animal lane — the worker no longer makes plain animal stickers.
// The first chip is every category: "All", not "Trending" (screen review 9 Dec: the last worker run's uncaptioned
// photos led a tab called Trending). Every chip sorts best first (STICKER_FEED_ORDER): the worker's stored rank,
// freshness, and the last week's saves, WhatsApp adds and shares.
internal val DISCOVER_CATEGORIES = listOf(
    null to "All", "reactions" to "Reactions", "memes" to "Memes", "funny" to "Funny", "hinglish" to "Hinglish",
    "movies" to "Movies", "songs" to "Songs", "office" to "Office", "relationship" to "Relationship",
    "festivals" to "Festivals", "baby" to "Cute", "dark" to "Dark", "adult" to "18+",
)

/** The chip's name for a backend category, or the category itself with a capital. */
internal fun categoryLabel(key: String): String =
    DISCOVER_CATEGORIES.firstOrNull { it.first == key }?.second ?: key.replaceFirstChar(Char::uppercase)

/** The square a sticker will fill, shown while its grid loads: never a blank screen, never a lone spinner. */
@Composable
internal fun StickerTilePlaceholder(modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(Radius.md))
        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)))
}

/** A pack row's outline while the pack list loads. */
@Composable
internal fun PackRowPlaceholder(modifier: Modifier = Modifier) {
    val tone = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.6f)
    Column(modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box(Modifier.fillMaxWidth(0.5f).height(18.dp).clip(RoundedCornerShape(Radius.sm)).background(tone))
        Box(Modifier.fillMaxWidth(0.3f).height(12.dp).clip(RoundedCornerShape(Radius.sm)).background(tone))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { repeat(5) { StickerTilePlaceholder(Modifier.weight(1f)) } }
    }
}

/** A list that did not load: says so and offers the retry. Used for the feed, packs, search and the pages. */
@Composable
internal fun LoadFailed(onRetry: () -> Unit, modifier: Modifier = Modifier, text: String = "Couldn't load. Check your connection.") {
    Column(modifier.fillMaxWidth().padding(vertical = Spacing.lg), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        OutlinedButton(onRetry, Modifier.heightIn(min = 48.dp)) { Text("Try again") }
    }
}

/** What Discover's [TypeChip] says. */
internal object TypeChipText {
    const val TYPE = "Type"
    const val SPOKEN = "Sticker type"
}

/**
 * Still or moving as one chip at the head of the topics (screen review 9 Dec: four rows of controls came before the
 * first sticker). It reads "Type" until a choice narrows the lists, then shows that choice; a tap lists all
 * three, as the Type chip in Sticker.ly's filter band does.
 */
@Composable
internal fun TypeChip(selected: MotionFilter, onSelect: (MotionFilter) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val narrowed = selected != MotionFilter.ALL
    val fg = if (narrowed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(modifier) {
        Row(
            Modifier.minimumInteractiveComponentSize().height(34.dp).clip(RoundedCornerShape(Radius.pill))
                .background(if (narrowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer)
                .clickable(role = Role.DropdownList, onClickLabel = "Choose a sticker type") { open = true }
                .semantics(mergeDescendants = true) { contentDescription = "${TypeChipText.SPOKEN}: ${selected.label}" }
                .padding(start = Spacing.md, end = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (narrowed) selected.label else TypeChipText.TYPE, style = MaterialTheme.typography.labelLarge,
                color = fg, maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(20.dp), tint = fg)
        }
        DropdownMenu(open, { open = false }) {
            MotionFilter.entries.forEach { option ->
                DropdownMenuItem({ Text(option.label) }, { open = false; onSelect(option) },
                    trailingIcon = if (option == selected) { { Icon(Icons.Filled.Check, "Chosen") } } else null)
            }
        }
    }
}

/** Mood words to try, so an empty search field or an empty result always leads somewhere. */
@Composable
internal fun MoodChips(onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    ChipRow(MOODS, selected = { false }, label = { it.second }, leading = { it.first }, onClick = { onPick(it.second) },
        modifier = modifier, big = true)
}

/** Recent searches: tap one to run it again, × to forget it, Clear all to forget everything. */
@Composable
internal fun RecentSearches(history: List<String>, onPick: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit,
                            modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Text("Recent", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClear, Modifier.heightIn(min = 48.dp)) { Text("Clear all") }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            items(history, key = { it }) { term ->
                // A 40 dp pill that takes touches over the full 48 dp: the word searches again, the × forgets it.
                Box(Modifier.height(48.dp)) {
                    Box(Modifier.matchParentSize().padding(vertical = 4.dp).clip(RoundedCornerShape(Radius.pill))
                        .background(MaterialTheme.colorScheme.surfaceContainer))
                    Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                        Text(term, Modifier.fillMaxHeight().clip(RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50))
                            .clickable(role = Role.Button, onClickLabel = "Search again") { onPick(term) }
                            .padding(start = Spacing.md, end = Spacing.xs).widthIn(max = 180.dp).wrapContentHeight(),
                            style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onRemove(term) },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Clear, "Remove $term from recent searches", Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** The words of Discover's "For you" row; tests read them from here. */
internal object ForYouText {
    const val TITLE = "For you"

    /** The line under the title: the words that decided the row, so it is never a mystery why a sticker is there. */
    fun from(terms: List<String>) = "Based on " + terms.joinToString(" · ")
}

/** A "For you" row: the words that decided it, whether 18+ was on, and its stickers. */
internal data class ForYouPick(val terms: List<String>, val adult: Boolean, val stickers: List<RemoteSticker>)

/** The words of the ranking rows; tests read them from here. */
internal object TopText {
    fun stickers(days: Int) = if (days > 7) "Top this month" else "Top this week"
    fun pack(place: Int, days: Int) = "No. $place this " + if (days > 7) "month" else "week"

    /** What a screen reader says for the number on a ranked sticker. */
    fun place(place: Int) = "Number $place"
}

/** How many people like a sticker, as its pages show it. */
internal object LikeText {
    /** Below this a count says more about how few there are, and could point at one person. */
    const val MIN = 3

    /** "12", or "1.2k" from a thousand on; null while it is too low to show or not known. */
    fun count(likes: Int?): String? = when {
        likes == null || likes < MIN -> null
        likes < 1000 -> "$likes"
        likes < 10_000 && likes % 1000 >= 100 -> "${likes / 1000}.${likes % 1000 / 100}k"
        else -> "${likes / 1000}k"
    }

    fun spoken(count: String) = "$count likes"
}

/** A heart and how many people like the sticker; nothing while the count is low, unknown or offline. */
@Composable
internal fun LikeCount(likes: Int?, modifier: Modifier = Modifier) {
    val count = LikeText.count(likes) ?: return
    Row(modifier.clip(RoundedCornerShape(Radius.pill)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
        .clearAndSetSemantics { contentDescription = LikeText.spoken(count) }.padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(DockIcons.HeartFilled, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(count, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/** The film a pack or sticker is from, as a line that searches Discover for more of it. */
@Composable
internal fun FilmLine(film: String?, onSearch: (String) -> Unit, modifier: Modifier = Modifier) {
    val name = film?.trim()?.takeIf { it.isNotEmpty() } ?: return
    Row(modifier.clip(RoundedCornerShape(Radius.sm)).clickable(role = Role.Button, onClickLabel = "Find more from this film") { onSearch(name) }
        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(filmText(name), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(DockIcons.ChevronRight, null, Modifier.padding(start = Spacing.xs).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun filmText(name: String) = "Film: $name"

/** The number on a ranked sticker. */
@Composable
internal fun PlaceBadge(place: Int, modifier: Modifier = Modifier) {
    Text("$place", modifier.clip(CircleShape).background(MaterialTheme.sd.ink)
        .defaultMinSize(minWidth = 26.dp).padding(horizontal = 6.dp, vertical = 3.dp)
        .semantics { contentDescription = TopText.place(place) },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.sd.onInk, textAlign = TextAlign.Center, maxLines = 1)
}

/** What to say once a pack is saved; [missing] stickers did not download. */
internal fun savedMessage(missing: Int): String = when (missing) {
    0 -> "Saved to My stickers"
    1 -> "Saved, but 1 sticker didn't download. It will be tried again."
    else -> "Saved, but $missing stickers didn't download. They will be tried again."
}

/** Where adding one pack stands: [state] is 0 = ready, 1 = working, 2 = in the library already. */
internal class PackAdd(val state: Int, val label: String, val run: () -> Unit)

/**
 * The one add action every pack in Discover has: save it and hand it to every WhatsApp in one go. The work runs in
 * the app's scope ([LocalAppScope]; [scope] only where a screen is drawn alone) and its state lives in [DiscoverUi], so
 * neither scrolling the pack away nor opening another page stops the download or forgets it. [onOpen] is where an 18+ pack goes instead, for its page's age gate.
 */
@Composable
internal fun rememberPackAdd(app: AppModel, pack: RemotePack, scope: CoroutineScope, onOpen: () -> Unit): PackAdd {
    val snackbar = LocalSnackbar.current
    val adding = app.discoverUi.adding
    val work = LocalAppScope.current ?: scope
    val working = pack.id in adding
    val owned = remember(pack.id, working) { app.library.packByRemote(pack.id) != null }
    val whatsApp by app.host.whatsApp.collectAsState()
    val canAdd = whatsApp.targets.any { it.ready }
    return PackAdd(if (working) 1 else if (owned) 2 else 0, if (canAdd) "Add" else "Save") {
        when {
            pack.id in adding -> Unit
            pack.adult && !app.adultEnabled -> onOpen()                 // the pack page runs the age gate first
            else -> {
                adding[pack.id] = true
                work.launch {
                    val saved = try {
                        withContext(Dispatchers.Default) { app.saver.savePack(pack) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        work.notify(snackbar, "Couldn't get this pack. Check your connection and try again.")
                        return@launch
                    } finally {
                        adding.remove(pack.id)
                    }
                    if (canAdd) app.host.addToAllWhatsApps(saved.id)
                    if (!canAdd || saved.missing > 0) work.notify(snackbar, savedMessage(saved.missing))
                }
            }
        }
    }
}

/**
 * A pack's thumbnail paths, or null while they load. Nothing of an 18+ pack is fetched or drawn before the viewer has
 * opted in, even if a list let one through.
 */
@Composable
private fun packThumbs(app: AppModel, pack: RemotePack): List<String>? {
    val ui = app.discoverUi
    val key = ui.thumbKey(pack)
    val locked = pack.adult && !app.adultEnabled
    LaunchedEffect(key, ui.batchPreviews, locked) {
        if (!locked && (!ui.batchPreviews || !DiscoverRules.isId(pack.id))) ui.loadThumbs(pack)
    }
    return if (locked) null else ui.thumbs[key]
}

/** One of a pack's pictures, or its quiet placeholder. [paths] null = still loading; past the end = left blank. */
@Composable
private fun PackThumb(app: AppModel, paths: List<String>?, index: Int, modifier: Modifier, blurred: Boolean = false,
                      wait: Color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.4f)) {
    Box(modifier.aspectRatio(1f)) {
        val path = paths?.getOrNull(index)
        when {
            // Always a still: a page shows dozens of these, and they only say what is in the pack.
            path != null -> AsyncImage(rememberArt(app.discover.imageUrl(path), play = false), null,
                Modifier.fillMaxSize().then(if (blurred) Modifier.blur(14.dp) else Modifier), contentScale = ContentScale.Fit)
            paths == null -> Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Radius.sm)).background(wait))
        }
    }
}

/** What a screen reader says for a pack's add button: which pack, since a page holds many. */
internal fun addSpoken(add: PackAdd, pack: RemotePack) = when (add.state) {
    1 -> "Adding ${pack.title}"
    2 -> "${pack.title} added"
    else -> "${add.label} ${pack.title}"
}

/**
 * A Discover pack as a store-style row, for the full list of packs: title and age, a meta line, a quiet Add pill and
 * five thumbnails. The whole row opens the pack; Add saves it and hands it to every WhatsApp in one go. Between bands of the
 * wall it is a strip, where [note] says why this pack is here ("Fresh pack", its place in the ranking).
 */
@Composable
internal fun DiscoverPackRow(app: AppModel, pack: RemotePack, scope: CoroutineScope, modifier: Modifier = Modifier,
                             blurred: Boolean = false, divider: Boolean = false, note: String? = null, onOpen: () -> Unit) {
    val thumbs = packThumbs(app, pack)
    val add = rememberPackAdd(app, pack, scope, onOpen)
    val age = remember(pack.updatedAt) { Formats.ago(pack.updatedAt, app.library.nowMillis()) }
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = PackGestures.OPEN, onClick = onOpen)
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
                    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
                        Text(packMeta(pack), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                PackAddPill(add, addSpoken(add, pack))
            }
            Row(Modifier.padding(end = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(5) { index -> PackThumb(app, thumbs, index, Modifier.weight(1f), blurred) }
            }
        }
        if (divider) HorizontalDivider(Modifier.padding(horizontal = Spacing.lg), thickness = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** "12 stickers · Still · Office · 18+": count, motion, category and the 18+ mark, in one line. */
internal fun packMeta(pack: RemotePack, count: Int = pack.stickerCount): String = buildString {
    append("$count ${stickerWord(count)}")
    append(if (pack.animated) " · Moving" else " · Still")
    pack.category?.let { append(" · ").append(categoryLabel(it)) }
    if (pack.adult) append(" · 18+")
}

/** The row's one action: a quiet pill (64 × 32 visible, 48 dp to touch) that turns into a spinner, then a tick. */
@Composable
private fun PackAddPill(add: PackAdd, spoken: String) {
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(Radius.pill))
        .clickable(enabled = add.state == 0, role = Role.Button, onClickLabel = spoken, onClick = add.run)) {
        Row(Modifier.height(32.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(Radius.pill))
            .background(if (add.state == 2) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally)) {
            when (add.state) {
                1 -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                2 -> Text("Added ✓", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    Icon(DockIcons.Plus, null, Modifier.size(16.dp))
                    Text(add.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** "Source: name", opening the original page when the credit carries a web link. Nothing when there is no credit. */
@Composable
internal fun SourceCreditLine(credit: SourceCredit?, modifier: Modifier = Modifier) {
    if (credit == null) return
    val uri = LocalUriHandler.current
    val url = credit.url
    Column(modifier) {
        credit.editorialChannel?.let { channel ->
            Text(channel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (credit.name.isNotEmpty()) {
            Row(Modifier.heightIn(min = if (url != null) 48.dp else 0.dp)
                .then(if (url != null) Modifier.clip(RoundedCornerShape(Radius.sm)).clickable(role = Role.Button, onClickLabel = "Open the source") {
                    runCatching { uri.openUri(url) }
                } else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text("Source: ${credit.name}", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (url != null) Text("Open", style = MaterialTheme.typography.labelLarge, textDecoration = TextDecoration.Underline)
            }
        }
    }
}

@Composable
internal fun ReportDialog(app: AppModel, type: String, id: String, scope: CoroutineScope, onDone: () -> Unit, onDismiss: () -> Unit) {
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
                            scope.notify(snackbar, if (ok) "Thanks. We'll review it quickly."
                                else "Couldn't send the report. Check your connection and try again.")
                        }
                    }, Modifier.heightIn(min = 48.dp)) { Text(label) }
                }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
