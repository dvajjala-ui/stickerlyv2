package app.stickerdock.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.DualSetup
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.host.TargetKind
import app.stickerdock.host.WhatsAppState
import app.stickerdock.library.PackInfo
import coil3.compose.AsyncImage

/**
 * One place to see every WhatsApp on the phone, what is added where, and the two ways to reach
 * accounts the pack API can't target directly (keyboard, Dual Messenger companion).
 */
@Composable
fun WhatsAppScreen(app: AppModel, modifier: Modifier, onOpenPack: (String) -> Unit, onOpenSettings: () -> Unit,
                   onOpenLibrary: (() -> Unit)? = null) {
    val host = app.host
    val state by host.whatsApp.collectAsState()
    val packs by remember(app.adultEnabled) { app.library.packsFlow(app.adultEnabled) }.collectAsState(emptyList())
    val shelf by remember { app.library.shelfFlow() }.collectAsState(emptyList())
    val clipboard = LocalClipboardManager.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    LazyColumn(modifier, contentPadding = PaddingValues(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (host.whatsAppFollowsEdits) "Add a pack once per WhatsApp. After that, edits here update WhatsApp by themselves."
                    else "WhatsApp keeps its own copy of each pack. After you change a pack here, add it again.",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(host::refreshWhatsApp) { Text("Refresh") }
            }
        }
        item {
            // The keyboard is the hero: one enable, then every sticker sends from inside any chat.
            PaperCard(featured = true, spacing = Spacing.sm) {
                Text("StickerDock keyboard", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(if (host.knowsKeyboardState) "Send any sticker from your whole library in every WhatsApp account, Business, " +
                        "Dual Messenger and other apps. No packs to add, and it always shows your latest edits."
                    else "Use your stickers in any chat, in every app. Tap one on the keyboard to copy it, then paste it in the chat.",
                    style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (!host.knowsKeyboardState || !state.keyboardEnabled) {
                        Button(host::openKeyboardSettings, Modifier.heightIn(min = 48.dp)) { Text("Turn on") }
                    }
                    // Outline and label in the card's own ink: the default grey outline was near-invisible on volt.
                    else CardOutlinedButton(host::pickKeyboard) { Text(if (state.keyboardSelected) "In use ✓" else "Switch to it") }
                    TextButton(host::openKeyboardTest, Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)) {
                        Text(if (host.knowsKeyboardState) "Try it" else "How to use it")
                    }
                }
            }
        }
        item {
            PaperCard(spacing = Spacing.md) {
                Text("On this phone", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (state.targets.isEmpty() && !state.loading) {
                    Text("No WhatsApp or WhatsApp Business found. Install WhatsApp, open it once, then check again. " +
                        "The StickerDock keyboard above works in other apps meanwhile.")
                    OutlinedButton(host::refreshWhatsApp, Modifier.heightIn(min = 48.dp)) { Text("Check again") }
                }
                state.targets.filter { target ->
                    AppFeatureVisibility.DUAL_WHATSAPP_SETUP || target.kind != TargetKind.CLONE || target.ready
                }.forEach { target ->
                    val count = state.added.values.count { target.id in it }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(target.label, fontWeight = FontWeight.SemiBold)
                            Text(when {
                                !target.ready -> target.setupHint ?: "Setup needed"
                                host.whatsAppFollowsEdits -> "$count ${if (count == 1) "pack" else "packs"} added"
                                else -> "Takes one pack at a time"
                            },
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (target.ready) StatusPill("Ready", MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft)
                        else StatusPill("Set up", MaterialTheme.sd.warningSoft, MaterialTheme.sd.onWarningSoft)
                    }
                }
            }
        }
        val dual = state.dual
        if (AppFeatureVisibility.DUAL_WHATSAPP_SETUP && !state.companionMode && dual.cloneUserId != null) item {
            PaperCard(spacing = Spacing.sm) {
                Text("Your second WhatsApp", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                if (dual.companionInstalled && dual.crossUserAccess) {
                    Text("Ready. On any pack, tap Add next to “WhatsApp · Dual Messenger” to put it in your second WhatsApp.")
                } else {
                    Text("Your second WhatsApp sits in a separate space on your phone that other apps can't open on their own. " +
                        "The easiest way to send stickers there is the StickerDock keyboard. Turn it on above and it works in " +
                        "your second WhatsApp straight away, with nothing to set up.")
                    if (host.canSetUpDualOnPhone) DualPhoneSetup(host)
                    else Text("To add whole packs there as well, someone can run a quick one-time setup from a computer.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    var showSteps by remember { mutableStateOf(false) }
                    TextButton({ showSteps = !showSteps }) { Text(if (showSteps) "Hide computer setup" else "Show computer setup") }
                    if (showSteps) {
                        val commands = remember(dual.cloneUserId) {
                            runCatching { DualSetup.computerLines(host.appId, dual.cloneUserId) }.getOrDefault("")
                        }
                        Text("On a computer with this phone connected by cable, run these three lines once:",
                            style = MaterialTheme.typography.bodySmall)
                        Text(commands, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton({ clipboard.setText(AnnotatedString(commands)); host.showMessage("Setup steps copied") }) { Text("Copy setup") }
                    }
                }
            }
        }
        // The shelf: packs StickerDock offers to WhatsApp. Private ones (vault, or 18+ while hidden) are only counted.
        val shown = { p: PackInfo -> (!p.vault || app.vaultOpen) && (p.rating == Rating.GENERAL || app.adultEnabled) }
        val confirmed = if (host.whatsAppFollowsEdits) packs.filter { pack ->
            shown(pack) && state.targets.any { it.ready && it.id in state.added[pack.id].orEmpty() }
        } else emptyList()
        if (host.whatsAppFollowsEdits) item("in-whatsapp-title") {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                SectionTitle("In WhatsApp")
                Text(if (confirmed.isEmpty()) "No StickerDock packs confirmed here yet. Tap Refresh after adding a pack."
                    else "StickerDock packs confirmed in WhatsApp on this phone. Tap one to edit it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(confirmed, key = { "confirmed-${it.id}" }) { pack ->
            PackTargetsRow(app, pack, state, onOpenPack, onRemove = null)
        }
        val confirmedIds = confirmed.mapTo(mutableSetOf()) { it.id }
        val offered = shelf.count { it.whatsAppReady }
        val limit = host.shelfGuideline
        val otherShelf = shelf.filter { shown(it) && it.id !in confirmedIds }
        if (otherShelf.isNotEmpty()) item {
            Row(Modifier.padding(top = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                SectionTitle(if (host.whatsAppFollowsEdits) "Offered to WhatsApp" else "Sent to WhatsApp", Modifier.weight(1f))
                if (limit != null) Text("$offered of $limit", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = if (offered > limit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (limit != null && offered > limit) Card(Modifier.fillMaxWidth().padding(top = Spacing.sm),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Text("WhatsApp shows up to $limit packs from one app, so packs past that may not appear there. " +
                    "Remove ones you rarely use, or send those with the StickerDock keyboard. It has no limit.",
                    Modifier.padding(Spacing.md), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
        items(otherShelf, key = { "shelf-${it.id}" }) { pack ->
            PackTargetsRow(app, pack, state, onOpenPack, onRemove = {
                app.library.setShelf(pack.id, false)
                scope.notify(snackbar, if (host.whatsAppFollowsEdits) "“${pack.name}” is off this list. To remove it from WhatsApp, use the steps below."
                    else "“${pack.name}” is off this list. To take it out of WhatsApp, delete it there.") {
                    app.library.setShelf(pack.id, true)
                }
            })
        }
        val private = shelf.count { !shown(it) }
        if (private > 0) item {
            Text("+ $private private ${if (private == 1) "pack" else "packs"}. Open the vault or turn on 18+ to see them.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val ready = packs.filter { it.whatsAppReady && !it.onShelf && it.id !in confirmedIds }
        if (ready.isNotEmpty()) item { SectionTitle("Ready to add", Modifier.padding(top = Spacing.xs)) }
        items(ready, key = { it.id }) { pack -> PackTargetsRow(app, pack, state, onOpenPack, onRemove = null) }
        // Nothing offered and nothing ready: say how a pack gets here instead of ending on a blank list.
        if (shelf.isEmpty() && ready.isEmpty()) item("no-packs") {
            PaperCard(spacing = Spacing.sm) {
                Text("No packs for WhatsApp yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(if (packs.isEmpty()) "A pack needs 3 to 30 stickers. Make one in Mine: tap a sticker and choose Add to a pack, " +
                        (if (host.canOpenWhatsAppFolder) "or bring in the stickers already on this phone." else "or bring in sticker files and pictures.")
                    else "Your packs need 3 to 30 stickers before WhatsApp takes them. Open one in Mine and add a few more.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (onOpenLibrary != null) Button(onOpenLibrary, Modifier.heightIn(min = 48.dp)) { Text("Open my packs") }
                    if (packs.isEmpty()) OutlinedButton(host::importPhoneFolder, Modifier.heightIn(min = 48.dp)) { Text(if (host.canOpenWhatsAppFolder) "Bring in stickers" else "Choose a folder") }
                }
            }
        }
        item("remove-help") { RemoveInWhatsAppHelp(if (host.whatsAppFollowsEdits) RemoveInWhatsApp.STEPS else RemoveInWhatsApp.IPHONE_STEPS) }
        item {
            TextButton(onOpenSettings) { Text("Open settings") }
        }
    }
}

/** What [RemoveInWhatsAppHelp] says, kept together so a test can check the steps. */
object RemoveInWhatsApp {
    const val TITLE = "Remove a pack from WhatsApp"
    const val WHY = "WhatsApp doesn't let any app remove its packs, so this is done in WhatsApp. It works for every " +
        "pack there, whichever app it came from."
    val STEPS = listOf(
        "1. In any chat, tap the emoji button, then the sticker tab.",
        "2. Tap + at the end of your packs, then My stickers.",
        "3. Tap the bin next to the pack, then Remove.",
    )
    /** WhatsApp on iPhone names its buttons differently from version to version, so these say what to look for. */
    val IPHONE_STEPS = listOf(
        "1. In any chat, tap the sticker button, then the button that adds packs.",
        "2. Open My stickers.",
        "3. Tap Edit, or open the pack, and remove it.",
    )
    const val AFTER = "Stickers you already sent stay in your chats."
}

/**
 * Owner, 9 Dec (TODO point 6): WhatsApp gives apps no way to remove a pack, ours or anyone's, so the WhatsApp tab
 * says how to do it in WhatsApp. The steps follow WhatsApp's own help page for Android ("How to use stickers").
 */
@Composable
private fun RemoveInWhatsAppHelp(steps: List<String>) {
    var open by rememberSaveable { mutableStateOf(false) }
    PaperCard(spacing = Spacing.sm) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide the steps" else "Show the steps") { open = !open },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(RemoveInWhatsApp.TITLE, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null)
        }
        if (open) {
            Text(RemoveInWhatsApp.WHY, style = MaterialTheme.typography.bodyMedium)
            steps.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            Text(RemoveInWhatsApp.AFTER, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A pack with one add button or ✓ per WhatsApp; [onRemove] takes it off the shelf. */
@Composable
private fun PackTargetsRow(app: AppModel, pack: PackInfo, state: WhatsAppState, onOpenPack: (String) -> Unit, onRemove: (() -> Unit)?) {
    val addedTo = state.added[pack.id].orEmpty()
    val cover = remember(pack.trayStickerId, pack.dataVersion) { pack.trayStickerId?.let(app.library::sticker) }
    Card(onClick = { onOpenPack(pack.id) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.lg),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Row(Modifier.padding(start = Spacing.md, top = Spacing.md, bottom = Spacing.sm, end = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                if (cover != null) AsyncImage(app.model(cover), null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
            }
            Column(Modifier.weight(1f).padding(start = Spacing.md)) {
                Text(pack.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    pack.count == 0 -> "Empty. Add stickers first"
                    pack.count > StickerRules.MAX_PACK -> "Too big for WhatsApp (max 30)"
                    !pack.whatsAppReady -> "We'll fill it with your recent ones when you add it"
                    else -> "${pack.count} ${stickerWord(pack.count)}" + (if (pack.kind == StickerKind.ANIMATED) " · moving" else "") +
                        (if (pack.rating == Rating.ADULT) " · 18+" else "") + (if (pack.vault) " · vault" else "")
                }, style = MaterialTheme.typography.bodySmall,
                    color = if (pack.count > StickerRules.MAX_PACK) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                if (pack.count in 1..StickerRules.MAX_PACK) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    state.targets.filter { it.ready }.forEach { t ->
                        val shortName = when (t.kind) { TargetKind.WHATSAPP -> "WhatsApp"; TargetKind.BUSINESS -> "Business"; TargetKind.CLONE -> "Dual" }
                        if (t.id in addedTo) StatusPill("$shortName ✓", MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft)
                        else TextButton(rememberSingleClick { app.host.addToWhatsApp(pack.id, t.id) }, contentPadding = PaddingValues(horizontal = Spacing.sm)) {
                            Text("+ $shortName", maxLines = 1)
                        }
                    }
                }
            }
            if (onRemove != null) IconButton(onRemove) {
                Icon(Icons.Filled.Close, "Take off this list")
            }
        }
    }
}
