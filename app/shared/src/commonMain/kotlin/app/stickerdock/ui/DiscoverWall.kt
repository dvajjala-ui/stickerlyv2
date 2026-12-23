package app.stickerdock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import app.stickerdock.core.Rating
import app.stickerdock.discover.RemoteSticker
import coil3.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope

/** The hairline between the wall's tiles, and between its bands. */
internal val WallGap = 3.dp
private val StripLabelWidth = 84.dp

/** The words of the wall; tests read them from here. */
internal object WallText {
    /** What TalkBack says a hold does on the wall. */
    const val PEEK = "Quick look"
    const val HINT = "Tap a sticker to open it. Hold it for a quick look."
    const val FRESH = "Fresh pack"
    const val PACKS = "Packs"
    const val MORE = "More like this"
    const val REPORT = "Report"
}

/** What a tile of the wall lies on: one quiet tone a step off the page, so cut-outs and stills both get a clean edge. */
@Composable
internal fun wallTint(): Color = if (isDarkSd()) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh

/**
 * One band of the wall, edge to edge: square cells with a hairline between them, the big sticker over two by two.
 * [tile] draws a sticker with its gestures; it is told which one is big, and only that one may play.
 */
@Composable
internal fun StickerBand(block: StickerBlock, columns: Int, tile: @Composable (RemoteSticker, Modifier, big: Boolean) -> Unit) =
    WallBand(block.shape, columns) { block.stickers.forEachIndexed { i, sticker -> tile(sticker, Modifier.fillMaxSize(), i == block.bigIndex) } }

/** The wall's outline while it loads, in the shapes that will fill it. */
@Composable
internal fun BandPlaceholder(index: Int, columns: Int, mixed: Boolean) {
    val shape = if (!mixed || index % 2 == 1) BlockShape.ROW else if (index % 4 == 0) BlockShape.BIG_LEFT else BlockShape.BIG_RIGHT
    WallBand(shape, columns) {
        repeat(if (shape == BlockShape.ROW) columns else 1 + 2 * (columns - 2)) { Box(Modifier.background(wallTint().copy(alpha = 0.6f))) }
    }
}

/** Lays its children out as a [StickerBlock] of [shape] is read: row by row, the big one where its corner is. */
@Composable
private fun WallBand(shape: BlockShape, columns: Int, content: @Composable () -> Unit) {
    Layout(content, Modifier.fillMaxWidth()) { measurables, constraints ->
        val gap = WallGap.roundToPx()
        val width = constraints.maxWidth
        // Cell edges are rounded one by one, so the last column always ends exactly at the screen's edge.
        fun x(column: Int) = (width + gap) * column / columns
        val row = (width + gap) / columns
        val big = if (shape == BlockShape.ROW) -1 else if (shape == BlockShape.BIG_LEFT) 0 else (measurables.size - 1) / 2
        val bigColumn = if (shape == BlockShape.BIG_LEFT) 0 else columns - 2
        val free = (0 until if (big < 0) columns else columns * 2)
            .filter { big < 0 || it % columns !in bigColumn..bigColumn + 1 }.iterator()
        val places = measurables.mapIndexed { i, measurable ->
            val span = if (i == big) 2 else 1
            val cell = if (i == big) bigColumn else free.next()
            val left = x(cell % columns)
            val size = Constraints.fixed(x(cell % columns + span) - gap - left, row * span - gap)
            Triple(measurable.measure(size), left, cell / columns * row)
        }
        layout(width, row * (if (big < 0) 1 else 2) - gap) { places.forEach { (tile, left, top) -> tile.place(left, top) } }
    }
}

/** Strips grow with the phone's font size, or their words would be cut off. */
@Composable
private fun stripHeight(): Dp = 104.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.5f)

/** The coloured cell every strip starts with: it names the strip, and leads to all of it when there is more. */
@Composable
private fun StripLabel(title: String, sub: String?, color: Color, onColor: Color, action: String?, onClick: (() -> Unit)?,
                       modifier: Modifier = Modifier) {
    Column(modifier.width(StripLabelWidth).background(color)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
            else Modifier.semantics(mergeDescendants = true) { heading() })
        .padding(Spacing.sm), verticalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = onColor, maxLines = 4, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelSmall, color = onColor,
            overflow = TextOverflow.Ellipsis)
        else if (onClick != null) Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = onColor)
    }
}

/** A strip of stickers as one more band of the wall that slides sideways. [ranked] numbers them. */
@Composable
private fun StickerStrip(stickers: List<RemoteSticker>, ranked: Boolean, label: @Composable (Modifier) -> Unit,
                         tile: @Composable (RemoteSticker, Modifier) -> Unit) {
    val height = stripHeight()
    LazyRow(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(WallGap)) {
        item(key = "label") { label(Modifier.fillMaxHeight()) }
        itemsIndexed(stickers, key = { _, sticker -> sticker.id }) { index, sticker ->
            Box(Modifier.size(height)) {
                tile(sticker, Modifier.fillMaxSize())
                if (ranked) PlaceBadge(index + 1, Modifier.align(Alignment.TopStart).padding(Spacing.xs))
            }
        }
    }
}

/** Discover stickers for your words, in the violet that marks what is made for you. */
@Composable
internal fun ForYouStrip(pick: ForYouPick, stickers: List<RemoteSticker>, onSeeAll: () -> Unit, tile: @Composable (RemoteSticker, Modifier) -> Unit) =
    StickerStrip(stickers, ranked = false, label = {
        StripLabel(ForYouText.TITLE, ForYouText.from(pick.terms), MaterialTheme.sd.popSoft, MaterialTheme.sd.onPopSoft, "See all", onSeeAll, it)
    }, tile)

/** The stickers people used and liked most, each with its number. */
@Composable
internal fun TopStickersStrip(days: Int, stickers: List<RemoteSticker>, tile: @Composable (RemoteSticker, Modifier) -> Unit) =
    StickerStrip(stickers, ranked = true, label = {
        StripLabel(TopText.stickers(days), null, MaterialTheme.sd.volt, MaterialTheme.sd.onVolt, null, null, it)
    }, tile)

/**
 * A held sticker, large and playing: where it is from on top, and under it a plain list of what you may want to do. It stays
 * when the finger lifts, until something is done, Back, or a tap beside it. Send is first: a hold used to send at once.
 */
@Composable
internal fun StickerPeek(app: AppModel, sticker: RemoteSticker, scope: CoroutineScope, onOpen: () -> Unit, onSave: () -> Unit,
                         onReport: () -> Unit, onDismiss: () -> Unit) {
    val reduceMotion = LocalReduceMotion.current
    val grow = remember { Animatable(if (reduceMotion) 1f else 0.88f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 700f)) }
    val low = isLowAndWide()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val whole = Modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value }.padding(vertical = Spacing.lg)
        if (low) Row(whole, horizontalArrangement = Arrangement.spacedBy(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            PeekCard(app, sticker, onOpen, Modifier.width(260.dp))
            PeekActions(app, sticker, scope, onOpen, onSave, onReport, onDismiss)
        } else Column(whole.fillMaxWidth(0.9f).widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            // The picture gives way on a small screen; the list never does.
            PeekCard(app, sticker, onOpen, Modifier.weight(1f, fill = false).fillMaxWidth())
            PeekActions(app, sticker, scope, onOpen, onSave, onReport, onDismiss)
        }
    }
}

@Composable
private fun PeekCard(app: AppModel, sticker: RemoteSticker, onOpen: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val source = listOfNotNull(creditLine(sticker.credit), "AI-generated".takeIf { sticker.aiGenerated }).joinToString(" · ")
    Column(modifier.clip(RoundedCornerShape(Radius.xl)).background(colors.surface)) {
        Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md)) {
            sticker.caption?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (source.isNotEmpty()) Text(source, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(max = 340.dp).aspectRatio(1f, matchHeightConstraintsFirst = true)
            .background(wallTint()).clickable(role = Role.Button, onClickLabel = StickerGestures.OPEN, onClick = onOpen).padding(Spacing.sm),
            contentAlignment = Alignment.Center) {
            AsyncImage(rememberArt(app.discover.imageUrl(sticker.filePath), play = true), sticker.caption ?: "Sticker",
                Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun PeekActions(app: AppModel, sticker: RemoteSticker, scope: CoroutineScope, onOpen: () -> Unit, onSave: () -> Unit,
                        onReport: () -> Unit, onDismiss: () -> Unit) {
    val snackbar = LocalSnackbar.current
    var sending by remember { mutableStateOf(false) }
    val rating = if (sticker.adult) Rating.ADULT else Rating.GENERAL
    val liked by remember(app.library, sticker.id, rating) { app.library.discoverLikedFlow(sticker.id, sticker.sha256, rating) }.collectAsState(null)
    Column(Modifier.width(232.dp).clip(RoundedCornerShape(Radius.xl)).background(MaterialTheme.colorScheme.surface)
        .verticalScroll(rememberScrollState()).padding(vertical = Spacing.sm)) {
        // It stays while the sticker downloads, so "Getting it…" is seen, and goes when the share sheet comes.
        PeekAction(DockIcons.Share, if (sending) "Getting it…" else "Send", enabled = !sending) {
            SendFirst.sendRemote(app, sticker, scope, snackbar) { busy -> sending = busy; if (!busy) onDismiss() }
        }
        PeekAction(DockIcons.BringIn, "Save") { onSave(); onDismiss() }
        PeekAction(if (liked == true) DockIcons.HeartFilled else DockIcons.Heart, if (liked == true) "Unlike" else "Like", enabled = liked != null) {
            toggleRemoteLike(app, sticker)
        }
        PeekAction(DockIcons.Discover, WallText.MORE, onClick = onOpen)   // the sticker's page, which goes on with its like
        PeekAction(FlagIcon, WallText.REPORT, onClick = onReport)
    }
}

@Composable
private fun PeekAction(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.6f)
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
        .padding(horizontal = Spacing.lg), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Icon(icon, null, Modifier.size(22.dp), tint = color)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = color)
    }
}

/** A flag, in the strokes of [DockIcons]. */
private val FlagIcon: ImageVector by lazy {
    ImageVector.Builder("Flag", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(6f, 20.5f); verticalLineTo(4.5f); horizontalLineTo(18.5f); lineTo(15.5f, 9.25f); lineTo(18.5f, 14f); horizontalLineTo(6f)
        }
    }.build()
}
