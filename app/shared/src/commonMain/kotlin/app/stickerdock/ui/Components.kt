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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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

/** Set from the user's Reduce-motion preference; components honour it instead of threading a flag. */
val LocalReduceMotion = staticCompositionLocalOf { false }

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
    sendHint: Boolean = false,
    onSave: (() -> Unit)? = null,
    saveActive: Boolean = false,
    onMore: (() -> Unit)? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.md)
    Box(
        modifier
            .aspectRatio(1f)
            .pressScale(interaction)
            .clip(shape)
            .background(if (isDarkSd()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.sd.ink, shape) else Modifier)
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onLongClick),
    ) {
        AsyncImage(
            model = model, contentDescription = description, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().padding(6.dp).then(if (blurred) Modifier.blur(18.dp) else Modifier),
        )
        if (blurred) Text("18+", Modifier.align(Alignment.Center).clip(CircleShape).background(MaterialTheme.sd.adult)
            .padding(horizontal = Spacing.sm, vertical = 3.dp), color = MaterialTheme.sd.onAdult, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.align(Alignment.TopEnd).padding(Spacing.xs), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (cover) Badge("Cover", MaterialTheme.sd.volt, MaterialTheme.sd.onVolt)
            if (animated) Badge("GIF")
            if (favorite && onSave == null) Badge("★", MaterialTheme.sd.volt, MaterialTheme.sd.onVolt)
        }
        if (sendHint || onSave != null || onMore != null) Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (sendHint) TileAction("Send", Icons.AutoMirrored.Filled.Send, accent = true, onClick = onClick)
                if (onMore != null) TileAction("More", Icons.Filled.MoreVert, onClick = onMore)
            }
            if (onSave != null) TileAction(if (saveActive) "Saved" else "Save",
                if (saveActive) Icons.Filled.Star else Icons.Outlined.Star, active = saveActive, onClick = onSave)
        }
        if (selected) Box(Modifier.align(Alignment.TopStart).padding(Spacing.xs).size(20.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
            Text("✓", color = MaterialTheme.colorScheme.onPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Small round overlay button on a sticker tile (Send / ★ / ⋯). */
@Composable
private fun TileAction(label: String, icon: ImageVector, accent: Boolean = false, active: Boolean = false, onClick: () -> Unit) {
    val bg = when {
        accent -> MaterialTheme.colorScheme.primary
        active -> MaterialTheme.sd.volt
        else -> MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f)
    }
    val tint = when {
        accent -> MaterialTheme.colorScheme.onPrimary
        active -> MaterialTheme.sd.onVolt
        else -> MaterialTheme.colorScheme.onSurface
    }
    // 24 dp visual, 36 dp touch: the extra is transparent padding so the tile stays uncluttered.
    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(24.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(14.dp), tint = tint)
        }
    }
}

@Composable
fun Badge(text: String, color: Color = MaterialTheme.sd.ink.copy(alpha = 0.82f), textColor: Color = MaterialTheme.sd.onInk) {
    Text(text, Modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 5.dp, vertical = 1.dp),
        color = textColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

/** A local pack in My stickers: name, count and WhatsApp status above a strip of its first five stickers. */
@Composable
fun PackCard(
    pack: PackInfo,
    previews: List<StickerItem>,
    modelFor: (StickerItem) -> Any,
    addedTo: List<String>,
    onClick: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onClick).padding(Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(buildString {
                    append("${pack.count} stickers")
                    if (pack.kind == StickerKind.ANIMATED) append(" · moving")
                    if (pack.rating == Rating.ADULT) append(" · 18+")
                    if (pack.vault) append(" · vault")
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (addedTo.isNotEmpty()) StatusPill("In ${addedTo.joinToString(" · ") { it.substringBefore(" ·") }}", MaterialTheme.sd.successSoft, MaterialTheme.sd.onSuccessSoft)
            else if (pack.count > StickerRules.MAX_PACK) StatusPill("Too big", MaterialTheme.sd.warningSoft, MaterialTheme.sd.onWarningSoft)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0 until 5).forEach { index ->
                val item = previews.getOrNull(index)
                Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(Radius.sm))
                    .background(MaterialTheme.colorScheme.surfaceContainer)) {
                    if (item != null) AsyncImage(modelFor(item), item.title, Modifier.fillMaxSize().padding(3.dp), contentScale = ContentScale.Fit)
                }
            }
        }
    }
}

/** A small rounded status label ("In WhatsApp", "Ready", "Setup"). */
@Composable
fun StatusPill(text: String, color: Color, textColor: Color) {
    Text(text, Modifier.clip(RoundedCornerShape(Radius.pill)).background(color).padding(horizontal = Spacing.sm, vertical = 3.dp),
        color = textColor, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun ImportBanner(progress: ImportProgress, onCancel: () -> Unit, onDismiss: () -> Unit,
                 onResume: () -> Unit = {}, onFinish: () -> Unit = onDismiss) {
    Card(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
        Column(Modifier.padding(Spacing.lg - 2.dp), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (progress.running) "Importing stickers…" else progress.label, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, maxLines = 2)
                when {
                    progress.running -> TextButton(onCancel) { Text("Pause") }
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
                Text("${progress.added} added · ${progress.duplicates} already saved · ${progress.rejected} skipped",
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
