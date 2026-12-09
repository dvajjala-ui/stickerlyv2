package app.stickerdock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import app.stickerdock.discover.MotionFilter
import app.stickerdock.discover.RemotePack
import app.stickerdock.discover.RemoteSticker
import app.stickerdock.discover.SearchHistory
import app.stickerdock.discover.SourceCredit
import app.stickerdock.host.Prefs
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What another screen asks Discover to show: words to search for (a tapped tag), or a category to browse. */
data class DiscoverRequest(val query: String = "", val category: String? = null)

/**
 * Discover state that outlives one screen: the search calls (which remember what this backend can't do yet), recent
 * searches, the lists already loaded (so coming back from a pack page keeps your place), pack thumbnails, and the
 * packs and stickers already seen, so a page opens at once from what the list showed.
 */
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

    private companion object {
        const val KEPT = 200
        const val THUMBS = 5
    }
}

/** Lets a full-width child (chips, pack rows) run under the grid's side padding to the screen edge. */
internal fun Modifier.bleed(side: Dp) = layout { measurable, constraints ->
    val extra = (side * 2).roundToPx()
    val width = constraints.maxWidth + extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

// Owner decision 2026-12-03: no animal lane — the worker no longer makes plain animal stickers.
// The first chip is every category: "All", not "Trending", since the app counts no adds or shares to rank by (screen
// review 9 Dec: the last worker run's uncaptioned photos led a tab called Trending). Every chip sorts best first: the
// worker's stored rank plus freshness (STICKER_FEED_ORDER), not popularity.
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
 * Still or moving as one chip at the end of the Packs and Stickers row (screen review 9 Dec: four rows of controls came
 * before the first sticker). It reads "Type" until a choice narrows the lists, then shows that choice; a tap lists all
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

/**
 * A Discover pack as a store-style row: title and age, a meta line, a quiet Add pill and five thumbnails. The same
 * look as Home's pack rows, but its thumbnails come from [DiscoverUi] (one request per page when the backend can).
 * The whole row opens the pack; Add saves it and hands it to every WhatsApp in one go.
 */
@Composable
internal fun DiscoverPackRow(app: AppModel, pack: RemotePack, modifier: Modifier = Modifier, blurred: Boolean = false,
                             divider: Boolean = false, onOpen: () -> Unit) {
    val ui = app.discoverUi
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val key = ui.thumbKey(pack)
    // Nothing of an 18+ pack is fetched or drawn before the viewer has opted in, even if a list let one through.
    val locked = pack.adult && !app.adultEnabled
    val thumbs = if (locked) null else ui.thumbs[key]
    LaunchedEffect(key, ui.batchPreviews, locked) {
        if (!locked && (!ui.batchPreviews || !DiscoverRules.isId(pack.id))) ui.loadThumbs(pack)
    }
    val whatsApp by app.host.whatsApp.collectAsState()
    val canAdd = whatsApp.targets.any { it.ready }
    // 0 = ready, 1 = working, 2 = done. Survives scrolling the row off and back on.
    var addState by rememberSaveable(pack.id) { mutableStateOf(if (app.library.packByRemote(pack.id) != null) 2 else 0) }
    val age = remember(pack.updatedAt) { Formats.ago(pack.updatedAt, app.library.nowMillis()) }
    fun add() {
        if (addState == 1) return
        if (pack.adult && !app.adultEnabled) return onOpen()           // the pack page runs the age gate first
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
                    Text(packMeta(pack), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PackAddPill(addState, if (canAdd) "Add" else "Save", ::add)
            }
            Row(Modifier.padding(end = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(5) { index ->
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        val path = thumbs?.getOrNull(index)
                        if (path == null) Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Radius.sm))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = if (thumbs == null) 0.4f else 0f)))
                        else AsyncImage(app.discover.imageUrl(path), null,
                            Modifier.fillMaxSize().then(if (blurred) Modifier.blur(14.dp) else Modifier), contentScale = ContentScale.Fit)
                    }
                }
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
private fun PackAddPill(state: Int, label: String, onClick: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(Radius.pill))
        .clickable(enabled = state == 0, role = Role.Button, onClickLabel = label, onClick = onClick)) {
        Row(Modifier.height(32.dp).widthIn(min = 64.dp).clip(RoundedCornerShape(Radius.pill))
            .background(if (state == 2) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.CenterHorizontally)) {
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

/** "Source: name", opening the original page when the credit carries a web link. Nothing when there is no credit. */
@Composable
internal fun SourceCreditLine(credit: SourceCredit?, modifier: Modifier = Modifier) {
    if (credit == null) return
    val uri = LocalUriHandler.current
    val url = credit.url
    Row(modifier.heightIn(min = if (url != null) 48.dp else 0.dp)
        .then(if (url != null) Modifier.clip(RoundedCornerShape(Radius.sm)).clickable(role = Role.Button, onClickLabel = "Open the source") {
            runCatching { uri.openUri(url) }
        } else Modifier),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text("Source: ${credit.name}", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (url != null) Text("Open", style = MaterialTheme.typography.labelLarge, textDecoration = TextDecoration.Underline)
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
