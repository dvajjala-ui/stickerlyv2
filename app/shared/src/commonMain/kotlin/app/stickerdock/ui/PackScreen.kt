package app.stickerdock.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalFocusManager
import app.stickerdock.library.StickerItem
import kotlinx.coroutines.flow.map
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppTarget
import app.stickerdock.library.PackInfo
import app.stickerdock.library.PackOrder
import app.stickerdock.library.StickerFilter
import coil3.compose.AsyncImage

/** What the pack page says while picking. */
internal object PackPageText {
    const val SELECT = "Select"
    const val PICK = "Tap stickers to pick them. Then move them, make one the cover or remove them."
    const val PICK_SHORT = "Tap stickers"
}

/**
 * A pack: cover, name and where it is in WhatsApp up top; the stickers; and one pinned Add to WhatsApp bar at the
 * bottom (research: a pack screen should have one obvious action, and adding must never hide). A tap opens a sticker,
 * a long press shares it. Select above the stickers, or Select multiple in a sticker's ⋮ menu, starts a selection; then
 * a tap or a long press picks stickers, which can be reordered, made the cover or removed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackScreen(app: AppModel, packId: String, onBack: () -> Unit) {
    val library = app.library
    val host = app.host
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val pack by remember(packId) { library.packFlow(packId) }.collectAsState(library.pack(packId))
    val stickers by remember(packId) { library.packStickersFlow(packId) }.collectAsState(emptyList())
    val whatsApp by host.whatsApp.collectAsState()
    val offered by remember { library.shelfFlow() }.collectAsState(emptyList())
    var menu by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    // The name sits in the header; the bar takes it over once the header has scrolled away, as on Discover's pack page
    // (screen review 9 Dec: the name showed twice).
    val headerGone by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }
    // Saved across rotation and the app being put away: a half-typed name or a selection is the user's work.
    var rename by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    var selection by rememberSaveable { mutableStateOf(emptySet<String>()) }
    // Select (screen review 9 Dec: reordering was hidden behind a sticker's menu) starts picking before anything is picked.
    var selectOn by rememberSaveable { mutableStateOf(false) }
    // The sticker whose sheet is open, and the one being added to another pack from it.
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var addToPack by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(pack?.dataVersion) { host.refreshWhatsApp() }
    val current = pack ?: run { LaunchedEffect(Unit) { onBack() }; return }
    val added = whatsApp.added[current.id].orEmpty()
    val readyTargets = whatsApp.targets.filter { it.ready }
    val missing = readyTargets.filter { it.id !in added }
    val ids = stickers.map { it.id }
    val selectMode = selectOn || selection.isNotEmpty()
    fun stopSelecting() { selection = emptySet(); selectOn = false }
    // A sticker removed elsewhere while selected must not keep the selection bar up for something that is gone.
    LaunchedEffect(ids) {
        if (ids.isNotEmpty() && selection.any { it !in ids }) selection = selection.filterTo(LinkedHashSet()) { it in ids }
    }
    val addToWhatsApp = rememberSingleClick {
        when {
            missing.size == 1 -> host.addToWhatsApp(packId, missing.first().id)
            missing.size > 1 -> host.addToAllWhatsApps(packId)
            else -> details = true
        }
    }
    val sharePack = rememberSingleClick { host.sharePack(packId) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PaperAppBar(if (headerGone) current.name else "", onBack = onBack) {
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("Rename") }, { menu = false; rename = true })
                    if (current.count < StickerRules.MAX_PACK) DropdownMenuItem({ Text("Add stickers") }, { menu = false; picking = true })
                    if (!current.vault) DropdownMenuItem({ Text("Share pack") }, { menu = false; host.sharePack(packId) })
                    if (!current.vault) DropdownMenuItem({ Text("Save pack file (.wastickers)") }, { menu = false; host.savePackFile(packId) })
                    if (!current.vault && stickers.isNotEmpty()) DropdownMenuItem({ Text("Save all to gallery") }, {
                        menu = false; host.saveStickersToPhone(stickers.map { it.id })
                    })
                    if (current.fromDiscover) DropdownMenuItem(
                        { Text(if (current.followUpdates) "Stop getting new stickers" else "Get new stickers automatically") }, {
                            menu = false
                            library.setFollowUpdates(packId, !current.followUpdates)
                            scope.notify(snackbar, if (current.followUpdates) "This pack won't change by itself any more"
                                else "New stickers from Discover will arrive in this pack")
                        })
                    if (!current.vault) DropdownMenuItem({ Text("WhatsApp details") }, { menu = false; details = true })
                    if (!current.vault && added.isNotEmpty()) DropdownMenuItem({ Text("Refresh in WhatsApp") }, { menu = false; library.bump(packId); scope.notify(snackbar, "WhatsApp will reload this pack") })
                    if (current.onShelf && !current.vault && added.isNotEmpty()) DropdownMenuItem({ Text("Remove from WhatsApp") }, {
                        menu = false
                        library.setShelf(packId, false)
                        scope.notify(snackbar, "Removed from WhatsApp. If it still shows in WhatsApp, delete it there.") {
                            library.setShelf(packId, true)
                        }
                    })
                    DropdownMenuItem({ Text("Delete pack") }, { menu = false; confirmDelete = true })
                }
            }
        },
        bottomBar = {
            if (selectMode) SelectionBar(
                count = selection.size,
                onClear = ::stopSelecting,
                onLeft = if (selection.size == 1) ({ library.reorder(packId, PackOrder.move(ids, selection.first(), -1)) }) else null,
                onRight = if (selection.size == 1) ({ library.reorder(packId, PackOrder.move(ids, selection.first(), 1)) }) else null,
                onFront = if (selection.isEmpty()) null
                    else ({ library.reorder(packId, PackOrder.toFront(ids, selection)); scope.notify(snackbar, "Moved to the front") }),
                onCover = if (selection.size == 1) ({ library.setTray(packId, selection.first()); stopSelecting() }) else null,
                onRemove = if (selection.isEmpty()) null else ({
                    val removed = selection.toList(); library.removeFromPack(packId, removed); stopSelecting()
                    scope.notify(snackbar, "Removed ${removed.size} from pack") { library.addToPack(packId, removed) }
                }),
            ) else if (!current.vault) AddBar(current, missing, readyTargets.isNotEmpty(),
                onAdd = addToWhatsApp, onDetails = { details = true }, onPick = { picking = true }, onShare = sharePack)
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { inner ->
        LazyVerticalGrid(GridCells.Adaptive(80.dp), Modifier.padding(inner).fillMaxSize(), state = grid,
            contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                // Where the pack is can't be known when WhatsApp keeps its own copy, so nothing is claimed there.
                PackHeader(app, current, if (host.whatsAppFollowsEdits) readyTargets else emptyList(), added)
            }
            // An empty pack says what to do and offers the button that does it (phone check 8 Dec).
            if (current.count == 0) item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyState("This pack is empty",
                    "Choose stickers from your library. With ${StickerRules.MIN_PACK} or more, the pack can go to WhatsApp.",
                    "Add stickers" to { picking = true })
            } else item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when {
                        !selectMode -> if (app.heldToShare) "" else StickerGestures.HINT
                        selection.isEmpty() -> PackPageText.PICK
                        else -> "${selection.size} selected. Use the bar below."
                    }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!selectMode) TextButton({ selectOn = true }) { Text(PackPageText.SELECT) }
                }
            }
            items(stickers, key = { it.id }) { item ->
                // A tap opens the sticker's sheet, a long press shares it; while selecting, both pick or drop it.
                val picked = item.id in selection
                val selecting = selectMode
                StickerTile(app.model(item), item.spokenName(current.name), selected = picked, cover = item.id == current.trayStickerId,
                    favorite = item.favorite, animated = item.kind == StickerKind.ANIMATED,
                    onLike = if (selecting) null else ({ SendFirst.toggleFavorite(app, item) }),
                    onClickLabel = if (selecting) StickerGestures.select(picked) else StickerGestures.OPEN,
                    onLongClickLabel = if (selecting) StickerGestures.select(picked) else StickerGestures.SHARE,
                    onClick = { if (selecting) selection = selection.toggle(item.id) else openId = item.id },
                    onLongClick = { if (selecting) selection = selection.toggle(item.id) else SendFirst.sendLocal(app, item.id) })
            }
            if (current.count in 1 until StickerRules.MAX_PACK && !selectMode) item {
                AddTile { picking = true }
            }
        }
    }

    if (details) ModalBottomSheet(onDismissRequest = { details = false }, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Spacing.lg).padding(bottom = Spacing.xxl)) {
            val othersOffered = offered.count { it.whatsAppReady && it.id != current.id }
            WhatsAppAddCard(app, current.id, current.count, current.whatsAppReady, whatsApp.targets, added,
                keyboardReady = whatsApp.keyboardEnabled,
                overLimit = host.shelfGuideline?.takeIf { !current.onShelf && othersOffered >= it })
        }
    }
    if (rename) {
        var name by rememberSaveable { mutableStateOf(current.name) }
        AlertDialog({ rename = false }, title = { Text("Rename pack") },
            text = { OutlinedTextField(name, { name = it.take(StickerRules.MAX_NAME) }, singleLine = true, label = { Text("Pack name") }) },
            // A blank name can't be saved: the button is off, instead of closing with nothing changed.
            confirmButton = {
                TextButton({ runCatching { library.renamePack(packId, name) }; rename = false }, enabled = name.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton({ rename = false }) { Text("Cancel") } })
    }
    if (confirmDelete) AlertDialog({ confirmDelete = false }, title = { Text("Delete “${current.name}”?") },
        text = { Text((if (added.isNotEmpty()) "The pack disappears from WhatsApp. " else "") + "Its stickers stay in your library.") },
        confirmButton = { TextButton({ confirmDelete = false; library.deletePack(packId); onBack() }) { Text("Delete pack") } },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
    if (picking) StickerPicker(app, packId, current.kind, current.vault, stickers.mapTo(HashSet()) { it.id }, onDone = { count ->
        picking = false
        if (count > 0) scope.notify(snackbar, "Added $count ${stickerWord(count)}")
    })
    // The same sticker sheet as in My stickers; its Select multiple starts this page's selection.
    val opened = openId?.let { id -> remember(id) { library.sticker(id) } }
    if (openId != null && opened == null) LaunchedEffect(openId) { openId = null }    // deleted meanwhile
    opened?.let { item ->
        StickerSheet(app, item, onDismiss = { openId = null },
            onAddToPack = { openId = null; addToPack = item.id },
            onSelect = { selection = setOf(item.id); openId = null }, scope = scope,
            onRemoveFromPack = {
                openId = null
                library.removeFromPack(packId, listOf(item.id))
                scope.notify(snackbar, "Removed from this pack. It's still in My stickers.") { library.addToPack(packId, listOf(item.id)) }
            })
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message -> addToPack = null; message?.let { scope.notify(snackbar, it) } })
    }
}

@Composable
private fun PackHeader(app: AppModel, pack: PackInfo, targets: List<WhatsAppTarget>, added: Set<String>) {
    val cover = remember(pack.trayStickerId, pack.dataVersion) { pack.trayStickerId?.let(app.library::sticker) }
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        PeelSticker(MaterialTheme.sd.volt, Modifier.size(84.dp), flap = MaterialTheme.colorScheme.background, fold = 18.dp) {
            if (cover != null) AsyncImage(app.model(cover), null, Modifier.fillMaxSize().padding(Spacing.sm), contentScale = ContentScale.Fit)
            else StickerFace(48.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(pack.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(buildString {
                append("${pack.count}/${StickerRules.MAX_PACK} stickers")
                if (pack.kind == StickerKind.ANIMATED) append(" · moving")
                if (pack.rating == Rating.ADULT) append(" · 18+")
                append(when {
                    pack.fromDiscover -> " · from Discover"
                    pack.fromOtherApp -> " · by ${pack.publisher}"
                    pack.origin == "USER" -> " · made by you"
                    else -> ""
                })
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Say where the pack is, not just which apps exist: "In WhatsApp ✓" / "Not in Business yet".
            if (!pack.vault && targets.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                targets.forEach { t ->
                    val short = when (t.kind) { TargetKind.WHATSAPP -> "WhatsApp"; TargetKind.BUSINESS -> "Business"; TargetKind.CLONE -> "Dual" }
                    if (t.id in added) StatusPill("In $short ✓", MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft)
                    else StatusPill("Not in $short yet", MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** The pinned primary action. Green, because it means "goes to WhatsApp". */
@Composable
private fun AddBar(pack: PackInfo, missing: List<WhatsAppTarget>, anyWhatsApp: Boolean, onAdd: () -> Unit, onDetails: () -> Unit,
                   onPick: () -> Unit, onShare: () -> Unit) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            when {
                !anyWhatsApp -> OutlinedButton(onDetails, Modifier.weight(1f).height(48.dp)) {
                    Text("See options: no WhatsApp found", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                pack.count < StickerRules.MIN_PACK -> OutlinedButton(onPick, Modifier.weight(1f).height(48.dp)) {
                    val more = StickerRules.MIN_PACK - pack.count
                    Text(if (pack.count == 0) "Add stickers" else "Add $more more for WhatsApp", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                pack.count > StickerRules.MAX_PACK -> OutlinedButton(onDetails, Modifier.weight(1f).height(48.dp)) {
                    Text("Too many for WhatsApp (max 30)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                missing.isEmpty() -> {
                    OutlinedButton(onDetails, Modifier.weight(1f).height(48.dp)) {
                        Text("In every WhatsApp ✓", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                else -> Button(onAdd, Modifier.weight(1f).height(48.dp),
                    colors = whatsAppButtonColors()) {
                    Text(when {
                        missing.size > 1 -> "Add to ${missing.size} WhatsApps"
                        else -> "Add to ${missing.first().label}"
                    }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (pack.count > 0) {
                OutlinedIconButton(onShare, Modifier.size(48.dp), shape = CircleShape) { Icon(Icons.Filled.Share, "Share pack") }
            }
        }
    }
}

@Composable
private fun SelectionBar(count: Int, onClear: () -> Unit, onLeft: (() -> Unit)?, onRight: (() -> Unit)?, onFront: (() -> Unit)?,
                         onCover: (() -> Unit)?, onRemove: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.inverseSurface)) {
        Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(60.dp).padding(horizontal = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically) {
            val on = MaterialTheme.colorScheme.inverseOnSurface
            IconButton(onClear) { Icon(Icons.Filled.Clear, "Clear selection", tint = on) }
            // Nothing picked yet (Select was tapped): the bar says what to do instead of offering actions on nothing.
            if (count == 0) Text(PackPageText.PICK_SHORT, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall,
                color = on, maxLines = 1, overflow = TextOverflow.Ellipsis)
            else Text("$count", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = on)
            if (onLeft != null) IconButton(onLeft) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Move earlier", tint = on) }
            if (onRight != null) IconButton(onRight) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Move later", tint = on) }
            if (onFront != null) TextButton(onFront) { Text("To front", color = on) }
            if (onCover != null) TextButton(onCover) { Text("Cover", color = on) }
            if (onRemove != null) TextButton(onRemove) { Text("Remove", color = MaterialTheme.sd.volt) }
        }
    }
}

@Composable
private fun AddTile(onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 80.dp).clip(RoundedCornerShape(Radius.md))
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .then(Modifier.clickableRow(onClick)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(DockIcons.Plus, "Add stickers", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Add", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WhatsAppAddCard(app: AppModel, packId: String, count: Int, ready: Boolean, targets: List<WhatsAppTarget>,
                            added: Set<String>, keyboardReady: Boolean, overLimit: Int?) {
    val host = app.host
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text("Use in WhatsApp", style = MaterialTheme.typography.headlineSmall)
        when {
            count == 0 -> Text("Add stickers to this pack first. Then one tap puts it in WhatsApp.")
            count > StickerRules.MAX_PACK -> Text("WhatsApp fits 30 stickers in a pack. Remove ${count - StickerRules.MAX_PACK}, or send them with the StickerDock keyboard.")
            targets.isEmpty() -> Text("No WhatsApp found on this phone. The StickerDock keyboard still sends stickers in other apps.")
            else -> targets.forEach { target ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(target.label, style = MaterialTheme.typography.titleMedium)
                        if (!target.ready) Text(target.setupHint ?: "Setup needed", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else if (target.id in added) Text("Added · updates by itself", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val add = rememberSingleClick { host.addToWhatsApp(packId, target.id) }
                    when {
                        !target.ready -> OutlinedButton({ host.showMessage(target.setupHint ?: "Setup needed") }) { Text("Set up") }
                        target.id in added -> OutlinedButton(add) { Text("Added ✓") }
                        else -> Button(add,
                            colors = whatsAppButtonColors()) { Text("Add") }
                    }
                }
            }
        }
        if (!ready && count in 1 until StickerRules.MIN_PACK) Text(
            "Tap Add and we'll top the pack up with your recent stickers so WhatsApp accepts it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (ready && overLimit != null) Text(
            "WhatsApp already has $overLimit packs from StickerDock, about as many as it will show. This one may not " +
                "appear. Remove one you rarely use from the WhatsApp tab first.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (!host.whatsAppFollowsEdits) Text(
            "WhatsApp keeps its own copy of the pack. After you change the pack here, add it again.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (targets.any { it.kind == TargetKind.WHATSAPP }) Text(
            "Two accounts inside one WhatsApp? Switch account in WhatsApp, then tap Add again." +
                if (!keyboardReady) " Or turn on the StickerDock keyboard to send any sticker in any account." else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StickerPicker(app: AppModel, packId: String, kind: StickerKind, vault: Boolean, inPack: Set<String>, onDone: (Int) -> Unit) {
    val library = app.library
    var query by rememberSaveable { mutableStateOf("") }
    var chosen by rememberSaveable { mutableStateOf(emptySet<String>()) }
    val filter = StickerFilter(query = query, kind = kind, includeAdult = app.adultEnabled, vault = vault, limit = 400)
    // null = still loading, so "nothing to add" isn't flashed before the first rows arrive.
    val loaded by remember(filter) { library.stickersFlow(filter).map<List<StickerItem>, List<StickerItem>?> { it } }.collectAsState(null)
    val choices = loaded?.filterNot { it.id in inPack }
    val focus = LocalFocusManager.current
    val add = rememberSingleClick { onDone(library.addToPack(packId, chosen.toList()).added.size) }
    val word = if (kind == StickerKind.ANIMATED) "moving" else "still"
    AlertDialog(
        onDismissRequest = { onDone(0) },
        title = { Text("Add to pack") },
        text = {
            Column {
                SearchPill(query, { query = it }, "Search", onSearch = { focus.clearFocus() })
                when {
                    choices == null -> Unit
                    choices.isEmpty() && query.isNotBlank() -> {
                        Text("No $word sticker matches “${query.trim()}”.", Modifier.padding(top = Spacing.md),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ query = "" }) { Text("Clear search") }
                    }
                    choices.isEmpty() -> Text(
                        if (loaded.orEmpty().isNotEmpty()) "Every $word sticker you have is already in this pack."
                        else "You have no $word stickers yet. A pack holds only still or only moving stickers, so make or " +
                            "bring in some $word ones first.",
                        Modifier.padding(top = Spacing.md), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> LazyVerticalGrid(GridCells.Adaptive(72.dp), Modifier.fillMaxWidth().padding(top = Spacing.sm).heightIn(max = 420.dp),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        // The pack's own list, not one database query per tile on the UI thread (review A29).
                        items(choices, key = { it.id }) { item ->
                            StickerTile(app.model(item), item.spokenName(), selected = item.id in chosen,
                                animated = item.kind == StickerKind.ANIMATED,
                                onClick = { chosen = chosen.toggle(item.id) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = chosen.isNotEmpty(), onClick = add) {
                Text("Add ${chosen.size}")
            }
        },
        dismissButton = { TextButton({ onDone(0) }) { Text("Cancel") } },
    )
}
