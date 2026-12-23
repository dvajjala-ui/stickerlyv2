package app.stickerdock.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.luminance
import kotlin.time.TimeSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.host.ImportProgress
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerItem
import app.stickerdock.resources.Res
import app.stickerdock.resources.paper_reactions
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.delay

/** Set from the user's Reduce-motion preference; components honour it instead of threading a flag. */
val LocalReduceMotion = staticCompositionLocalOf { false }

/** Told whenever a hold shares a sticker ([StickerGestures.SHARE]); Root passes [AppModel.noteHeldToShare]. */
val LocalHeldToShare = staticCompositionLocalOf<() -> Unit> { {} }

/** Image model for a local sticker file (Coil understands file:// URIs on every platform). */
fun localModel(path: String) = "file://$path"

/** Immediate shrink-on-press feedback for custom tappables (Material controls already ripple). */
@Composable
internal fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val reduceMotion = LocalReduceMotion.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduceMotion) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 900f),
        label = "press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * What touching a sticker does everywhere outside the keyboard (owner decision 9 Dec 2026): a tap opens the sticker's
 * page or sheet (Send, Save, Add to pack and the rest), a long press shares it at once. The keyboard keeps tap to send.
 * The labels are what TalkBack reads for the two gestures; [HINT] is the line a screen shows to explain them.
 */
object StickerGestures {
    const val OPEN = "Open sticker"
    const val SHARE = "Share sticker"
    const val HINT = "Tap a sticker to open it, hold to share it."

    /** While stickers are being selected, a tap or a hold picks or drops one instead. */
    fun select(selected: Boolean) = if (selected) "Deselect sticker" else "Select sticker"
}

/**
 * One sticker, the whole tile touchable. Callers say what a tap and a long press do and name them for TalkBack
 * ([onClickLabel], [onLongClickLabel]; usually [StickerGestures.OPEN] and [StickerGestures.SHARE]). A long press buzzes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StickerTile(
    model: Any,
    description: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    favorite: Boolean = false,
    animated: Boolean = false,
    blurred: Boolean = false,
    cover: Boolean = false,
    /** Off when the caller gives the tile its size, for a big tile with a line under it. */
    square: Boolean = true,
    /** Discover's wall sets these three: square corners, its own tint, and art that fills the tile. */
    shape: Shape = RoundedCornerShape(Radius.md),
    tint: Color? = null,
    artPadding: Dp = 6.dp,
    onSave: (() -> Unit)? = null,
    onLike: (() -> Unit)? = null,
    onClickLabel: String? = null,
    onLongClickLabel: String? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val heldToShare = LocalHeldToShare.current
    val longClick = onLongClick?.let { hold -> if (onLongClickLabel == StickerGestures.SHARE) ({ heldToShare(); hold() }) else hold }
    Box(
        modifier
            .then(if (square) Modifier.aspectRatio(1f) else Modifier)
            .pressScale(interaction)
            .clip(shape)
            .background(tint ?: if (isDarkSd()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.sd.ink, shape) else Modifier)
            .combinedClickable(interactionSource = interaction, indication = null,
                onClickLabel = onClickLabel, onLongClickLabel = onLongClickLabel.takeIf { onLongClick != null },
                hapticFeedbackEnabled = true, onClick = onClick, onLongClick = longClick)
            // Keep the whole tile for opening and sharing. TalkBack can also reach the actions on its sticker page.
            .semantics {
                customActions = listOfNotNull(
                    onSave?.let { save -> CustomAccessibilityAction("Save") { save(); true } },
                    onLike?.let { like -> CustomAccessibilityAction(if (favorite) "Unlike sticker" else "Like sticker") { like(); true } },
                )
            },
    ) {
        // A picture that fails to load (a weak mobile connection, 8 Dec phone check) is tried once more by itself, then
        // offers a retry, instead of leaving a blank tile until the whole list reloads. Coil never caches a failure,
        // so a fresh AsyncImage (a new `attempt` key) asks again.
        var failed by remember(model) { mutableStateOf(false) }
        var attempt by remember(model) { mutableIntStateOf(0) }
        LaunchedEffect(failed, attempt) {
            if (failed && attempt == 0) { delay(AUTO_RETRY_MS); failed = false; attempt++ }
        }
        key(attempt) {
            AsyncImage(
                model = model, contentDescription = description, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(artPadding).then(if (blurred) Modifier.blur(18.dp) else Modifier),
                onSuccess = { failed = false }, onError = { failed = true },
            )
        }
        if (failed && attempt > 0) Box(
            Modifier.matchParentSize().clickable(onClickLabel = "Try loading again") { failed = false; attempt++ },
            contentAlignment = Alignment.Center,
        ) {
            Text("↻", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp,
                modifier = Modifier.semantics { contentDescription = "Couldn't load. Tap to try again." })
        }
        if (blurred) Text("18+", Modifier.align(Alignment.Center).clip(CircleShape).background(MaterialTheme.sd.adult)
            .padding(horizontal = Spacing.sm, vertical = 3.dp), color = MaterialTheme.sd.onAdult, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        // Round badges leave room for the sticker art.
        Row(Modifier.align(Alignment.TopEnd).padding(Spacing.xs), horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (cover) Badge("Cover", MaterialTheme.sd.volt, MaterialTheme.sd.onVolt)
            if (animated) IconBadge(DockIcons.Moving, TileBadges.MOVING)
            if (favorite) IconBadge(DockIcons.HeartFilled, TileBadges.LIKED, MaterialTheme.sd.volt, MaterialTheme.sd.onVolt)
        }
        if (selected) Box(Modifier.align(Alignment.TopStart).padding(Spacing.xs).size(20.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * For a sticker shown large on its own page, where a tap has nothing more to open: a long press shares it, with the
 * same buzz as a tile, and TalkBack offers it as [StickerGestures.SHARE].
 */
@Composable
internal fun Modifier.holdToShare(onShare: () -> Unit): Modifier {
    val haptics = LocalHapticFeedback.current
    val heldToShare = LocalHeldToShare.current
    val share by rememberUpdatedState({ heldToShare(); onShare() })
    return pointerInput(haptics) {
        detectTapGestures(onLongPress = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); share() })
    }.semantics(mergeDescendants = true) { onLongClick(StickerGestures.SHARE) { share(); true } }
}

@Composable
fun Badge(text: String, color: Color = MaterialTheme.sd.ink.copy(alpha = 0.82f), textColor: Color = MaterialTheme.sd.onInk) {
    Text(text, Modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp),
        color = textColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** What TalkBack says for the round badges on a [StickerTile]. */
object TileBadges {
    const val MOVING = "Moving"
    const val LIKED = "Liked"
}

/** An 18 dp round badge with a 12 dp icon for a tile's corner, where a word would cover the art. */
@Composable
fun IconBadge(icon: ImageVector, description: String, color: Color = MaterialTheme.sd.ink.copy(alpha = 0.82f),
              tint: Color = MaterialTheme.sd.onInk) {
    Box(Modifier.size(18.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, description, Modifier.size(12.dp), tint = tint)
    }
}

/** What a tap and a long press on a [PackCard] do, as TalkBack says them. */
object PackGestures {
    const val OPEN = "Open pack"
    const val PICK_SEVERAL = "Pick several packs"

    /** While packs are being picked, a tap picks or drops one instead. */
    fun select(selected: Boolean) = if (selected) "Deselect pack" else "Select pack"
}

/**
 * A local pack in My stickers: name, count and WhatsApp status above a strip of its first five stickers. A pack with
 * fewer than five leaves the rest of the strip blank, and an empty pack has no strip. [selected] is null unless packs
 * are being picked; then a round check box shows before the name.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PackCard(
    pack: PackInfo,
    previews: List<StickerItem>,
    modelFor: (StickerItem) -> Any,
    addedTo: List<String>,
    selected: Boolean? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(if (selected == true) Modifier.border(2.5.dp, MaterialTheme.sd.ink, shape) else Modifier)
            .combinedClickable(
                onClickLabel = selected?.let(PackGestures::select) ?: PackGestures.OPEN,
                onLongClickLabel = PackGestures.PICK_SEVERAL.takeIf { onLongClick != null },
                hapticFeedbackEnabled = true, onClick = onClick, onLongClick = onLongClick)
            .semantics { if (selected != null) this.selected = selected }
            .padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (selected != null) Box(
                Modifier.size(24.dp).clip(CircleShape)
                    .then(if (selected) Modifier.background(MaterialTheme.colorScheme.primary)
                        else Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(buildString {
                    append("${pack.count} ${stickerWord(pack.count)}")
                    if (pack.kind == StickerKind.ANIMATED) append(" · moving")
                    if (pack.rating == Rating.ADULT) append(" · 18+")
                    if (pack.vault) append(" · vault")
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Capped, so three WhatsApps in the pill can't squeeze the pack's name to nothing.
            if (addedTo.isNotEmpty()) StatusPill("In ${addedTo.joinToString(" · ") { it.substringBefore(" ·") }}",
                MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft, Modifier.widthIn(max = 170.dp))
            else if (pack.count > StickerRules.MAX_PACK) StatusPill("Too big", MaterialTheme.sd.warningSoft, MaterialTheme.sd.onWarningSoft)
        }
        // Grey boxes after the last sticker read as pictures still loading (screen review, 9 Dec): the slots keep their
        // width so every card's thumbnails line up, but only real stickers get a box.
        if (previews.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0 until PACK_CARD_THUMBS).forEach { index ->
                val item = previews.getOrNull(index)
                if (item == null) Spacer(Modifier.weight(1f))
                else Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(Radius.sm))
                    .background(MaterialTheme.colorScheme.surfaceContainer)) {
                    // Decoration: the card already says the pack's name and size, five sticker names would be noise.
                    AsyncImage(modelFor(item), null, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

/** Thumbnails on a [PackCard]; [app.stickerdock.library.Library.packPreview] returns as many. */
const val PACK_CARD_THUMBS = 5

/** A tile whose picture failed waits this long, then asks once more by itself before offering a retry. */
private const val AUTO_RETRY_MS = 1_500L

/**
 * What a screen reader says for [item] ([StickerItem.spokenName]). A sticker with no words of its own is told apart
 * by a pack it is in, and only those cost a lookup. An 18+ pack's name stays out while 18+ is off.
 */
@Composable
internal fun spokenName(app: AppModel, item: StickerItem): String {
    if (!item.wordless) return item.spokenName()
    val adult = app.adultEnabled || app.vaultOpen
    return remember(item.id, adult) {
        item.spokenName(app.library.packsContaining(item.id).firstOrNull { adult || it.rating == Rating.GENERAL }?.name)
    }
}

/** A small rounded status label ("In WhatsApp", "Ready", "Setup"). */
@Composable
fun StatusPill(text: String, color: Color, textColor: Color, modifier: Modifier = Modifier) {
    Text(text, modifier.clip(RoundedCornerShape(Radius.pill)).background(color).padding(horizontal = Spacing.sm, vertical = 3.dp),
        color = textColor, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/**
 * An outlined button for coloured cards (the volt keyboard card, the start card). Material's outline colour is a
 * hairline grey that vanishes on a fill (phone check 8 Dec, "Switch to it"); this one draws the outline and the
 * label in the card's own content colour, which the theme keeps at 4.5:1 or better against the card.
 */
@Composable
fun CardOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = LocalContentColor.current,
                       enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = BorderStroke(1.5.dp, if (enabled) color else color.copy(alpha = 0.38f)), content = content)
}

/** WCAG 2 contrast ratio between two opaque colours (1 to 21). */
fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
}

/**
 * The green "goes to WhatsApp" button. The label stays white where white reads on the green (light theme, 4.7:1);
 * the dark theme's green is light, white on it is 1.7:1, so the label turns to ink there. 4.5:1 is WCAG AA for
 * text of a button label's size.
 */
@Composable
fun whatsAppButtonColors(): ButtonColors {
    val fill = MaterialTheme.sd.success
    val label = if (contrastRatio(Color.White, fill) >= 4.5f) Color.White else MaterialTheme.sd.onVolt
    return ButtonDefaults.buttonColors(containerColor = fill, contentColor = label)
}

/**
 * Wraps [onClick] so a double tap runs it once: taps within [windowMs] of the last accepted one are dropped.
 * For actions that leave the app or write (add to WhatsApp, create a pack), where a second run is a second result.
 */
@Composable
fun rememberSingleClick(windowMs: Long = 700, onClick: () -> Unit): () -> Unit {
    val latest by rememberUpdatedState(onClick)
    return remember(windowMs) {
        var last: TimeSource.Monotonic.ValueTimeMark? = null
        val guarded: () -> Unit = {
            val previous = last
            if (previous == null || previous.elapsedNow().inWholeMilliseconds >= windowMs) {
                last = TimeSource.Monotonic.markNow()
                latest()
            }
        }
        guarded
    }
}

@Composable
fun ImportBanner(progress: ImportProgress, onCancel: () -> Unit, onDismiss: () -> Unit,
                 onResume: () -> Unit = {}, onFinish: () -> Unit = onDismiss) {
    Card(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
        Column(Modifier.padding(Spacing.lg - 2.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (progress.running && progress.label == "Importing") "Importing stickers…" else progress.label, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                when {
                    progress.running -> TextButton(onCancel) { Text(if (progress.canPause) "Pause" else "Stop") }
                    // A paused import keeps its stickers unpacked until it is resumed or finished (review A19).
                    progress.paused -> {
                        TextButton(onFinish) { Text("Finish") }
                        TextButton(onResume) { Text("Resume") }
                    }
                    else -> TextButton(onDismiss) { Text("OK") }
                }
            }
            if (progress.running) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("${progress.added} added · ${progress.duplicates} already saved · ${progress.rejected} couldn't be brought in",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * The shared empty state: a small paper-reactions mark, a warm headline and a sentence, with up to two actions.
 * Used for every "nothing here yet" surface so they all feel on-brand instead of blank.
 */
@Composable
fun EmptyState(title: String, body: String, primary: Pair<String, () -> Unit>? = null, secondary: Pair<String, () -> Unit>? = null) {
    Column(Modifier.fillMaxWidth().padding(Spacing.xxl), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        StickerFace(64.dp, Modifier.graphicsLayer { rotationZ = -6f })
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        primary?.let { (label, action) -> Button(onClick = action, modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text(label) } }
        secondary?.let { (label, action) -> OutlinedButton(onClick = action, modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp)) { Text(label) } }
    }
}

/** Friendly, on-brand loading placeholder — never a bare spinner on a blank screen. */
@Composable
fun LoadingState(text: String = "One moment…") {
    Column(Modifier.fillMaxWidth().padding(Spacing.xxl), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        StickerFace(48.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        LinearProgressIndicator(Modifier.fillMaxWidth(0.5f).clip(RoundedCornerShape(Radius.pill)))
    }
}

/** Inline, retryable error line — warm copy, accent retry, never a red wall of text. */
@Composable
fun InlineError(text: String, onRetry: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = Spacing.xs), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onRetry != null) TextButton(onRetry) { Text("Try again") }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * The shared paper card: a rounded, padded container on the warm paper surface. [featured] uses the soft-coral
 * container for the one card that leads a screen. Pass [onClick] to make the whole card tappable. Content is laid out
 * in a Column spaced by [spacing], so screens stop hand-rolling `Card { Column(Modifier.padding(…)) }`.
 */
@Composable
fun PaperCard(
    modifier: Modifier = Modifier,
    featured: Boolean = false,
    onClick: (() -> Unit)? = null,
    spacing: androidx.compose.ui.unit.Dp = Spacing.sm,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val colors = CardDefaults.cardColors(
        containerColor = if (featured) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = if (featured) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    )
    val shape = RoundedCornerShape(Radius.lg)
    val body: @Composable () -> Unit = { Column(Modifier.padding(Spacing.lg), verticalArrangement = Arrangement.spacedBy(spacing), content = content) }
    if (onClick != null) Card(onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, colors = colors) { body() }
    else Card(modifier = modifier.fillMaxWidth(), shape = shape, colors = colors) { body() }
}

/** A section header: serif title with an optional plain sentence beneath. Used above cards and groups. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, subtitle: String? = null) {
    Column(modifier.fillMaxWidth().padding(top = Spacing.sm), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
