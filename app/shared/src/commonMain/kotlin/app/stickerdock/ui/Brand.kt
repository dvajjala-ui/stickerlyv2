package app.stickerdock.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import coil3.compose.AsyncImage
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.stickerdock.resources.Res
import app.stickerdock.resources.logo_mark
import app.stickerdock.resources.sticker_smile
import org.jetbrains.compose.resources.painterResource

/*
 * The brand kit. Everything that makes StickerDock look like StickerDock rather than a stock Material app lives here:
 * the mark and wordmark, the peeled-corner sticker shape, the compact search pill, chips, section rows, the dock
 * (bottom bar with the raised Create button) and its own icon set.
 */

// ---------------------------------------------------------------------------------------------------------------------
// Mark and wordmark
// ---------------------------------------------------------------------------------------------------------------------

/** The app icon, in the app: volt sticker with a peeled corner on an ink tile. */
@Composable
fun LogoMark(size: Dp = 30.dp, modifier: Modifier = Modifier) {
    Image(painterResource(Res.drawable.logo_mark), null, modifier.size(size), contentScale = ContentScale.Fit)
}

/** The smiling sticker on its own — the friendly face of empty and loading states. */
@Composable
fun StickerFace(size: Dp = 64.dp, modifier: Modifier = Modifier) {
    Image(painterResource(Res.drawable.sticker_smile), null, modifier.size(size), contentScale = ContentScale.Fit)
}

/** Mark + lowercase wordmark. Lowercase and tight tracking read as a sticker label, not a corporate title. */
@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = "StickerDock" },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        LogoMark(28.dp)
        Row(verticalAlignment = Alignment.Bottom) {
            Text("stickerdock", style = MaterialTheme.typography.titleLarge.copy(fontSize = 21.sp, letterSpacing = (-0.9).sp),
                color = MaterialTheme.sd.ink)
            // The volt full stop: the one splash of brand colour in the bar.
            Box(Modifier.padding(start = 2.dp, bottom = 5.dp).size(7.dp).clip(CircleShape).background(MaterialTheme.sd.volt)
                .border(1.2.dp, MaterialTheme.sd.ink, CircleShape))
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The peeled-corner sticker shape — the motif from the icon, used for covers, featured cards and the welcome art.
// ---------------------------------------------------------------------------------------------------------------------

/** A rounded rectangle whose bottom-right corner is peeled back by [fold]. */
fun peelShape(radius: Dp = 14.dp, fold: Dp = 16.dp): Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        val f = minOf(with(density) { fold.toPx() }, size.minDimension * 0.4f)
        return Outline.Generic(peelPath(size, r, f))
    }
}

private fun peelPath(size: Size, r: Float, f: Float) = Path().apply {
    val w = size.width
    val h = size.height
    moveTo(r, 0f)
    lineTo(w - r, 0f)
    arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f, 90f, false)
    lineTo(w, h - f)
    lineTo(w - f, h)
    lineTo(r, h)
    arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f, 90f, false)
    lineTo(0f, r)
    arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f, 90f, false)
    close()
}

/** Draws the turned-up flap over a [peelShape] corner, on top of the content. */
fun Modifier.peelFlap(color: Color, fold: Dp = 16.dp) = this.drawWithContent {
    drawContent()
    val f = minOf(fold.toPx(), size.minDimension * 0.4f)
    val w = size.width
    val h = size.height
    val r = f * 0.35f
    val flap = Path().apply {
        moveTo(w, h - f)
        lineTo(w - f, h)
        lineTo(w - f, h - f + r)
        quadraticTo(w - f, h - f, w - f + r, h - f)
        close()
    }
    drawPath(flap, color)
}

/**
 * A sticker on paper: [content] clipped to the peel shape on [color], with a flap. Used for pack covers and the
 * welcome collage — the one shape people should associate with the app.
 */
@Composable
fun PeelSticker(
    color: Color,
    modifier: Modifier = Modifier,
    flap: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    radius: Dp = 14.dp,
    fold: Dp = 16.dp,
    content: @Composable () -> Unit = {},
) {
    val shape = remember(radius, fold) { peelShape(radius, fold) }
    Box(modifier.clip(shape).background(color).peelFlap(flap, fold), contentAlignment = Alignment.Center) { content() }
}

// ---------------------------------------------------------------------------------------------------------------------
// Inputs and chips
// ---------------------------------------------------------------------------------------------------------------------

/**
 * The compact search field: a 46 dp filled pill. Replaces the 56 dp outlined field with a floating label, which made
 * every screen start with a form.
 */
@Composable
fun SearchPill(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = value, onValueChange = onValueChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(MaterialTheme.sd.ink),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = placeholder },
        decorationBox = { field ->
            Row(
                Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(Radius.pill))
                    .background(colors.surfaceContainer).padding(start = Spacing.md, end = Spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = Spacing.sm)) {
                    if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    field()
                }
                if (value.isNotEmpty()) Box(
                    Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button) { onValueChange("") },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Clear, "Clear search", Modifier.size(18.dp), tint = colors.onSurfaceVariant) }
            }
        },
    )
}

/** A compact chip: ink when selected (volt in dark), quiet container otherwise. 34 dp tall, 48 dp touch via padding. */
@Composable
fun DockChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: String? = null,
    big: Boolean = false,
) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    // The pill is drawn 34 dp tall (44 dp when big), but the layout reserves 48 dp so the touch target meets the
    // 48 dp minimum (Compose widens a small target's touch area into the reserved space), as Material's own chips do.
    Row(
        modifier.minimumInteractiveComponentSize().height(if (big) 44.dp else 34.dp).clip(RoundedCornerShape(Radius.pill))
            .background(bg).clickable(role = Role.Tab, onClick = onClick)
            // Said only of the chosen chip: "not selected" on every tag and mood would be noise.
            .semantics { if (selected) this.selected = true }
            .padding(start = if (big && leading != null) 12.dp else Spacing.md, end = if (big) 16.dp else Spacing.md),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 8.dp else 6.dp),
    ) {
        if (leading != null) Text(leading, fontSize = if (big) 22.sp else 15.sp)
        Text(label, style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            color = fg, maxLines = 1)
    }
}

/** A horizontally scrolling row of [DockChip]s that bleeds to the screen edges. */
@Composable
fun <T> ChipRow(
    items: List<T>,
    selected: (T) -> Boolean,
    label: (T) -> String,
    onClick: (T) -> Unit,
    modifier: Modifier = Modifier,
    leading: (T) -> String? = { null },
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.lg),
    big: Boolean = false,
    /** Something of its own at the head of the row, before the chips (Discover's Type chip). */
    lead: (@Composable () -> Unit)? = null,
) {
    LazyRow(modifier.fillMaxWidth(), contentPadding = contentPadding, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (lead != null) item { lead() }
        items(items) { item -> DockChip(label(item), selected(item), { onClick(item) }, leading = leading(item), big = big) }
    }
}

/** Two or three equal segments in one pill — replaces Material's outlined segmented buttons. */
@Composable
fun <T> PillTabs(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(Radius.pill))
            .background(MaterialTheme.colorScheme.surfaceContainer).padding(3.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(Radius.pill))
                    .background(if (on) MaterialTheme.sd.ink else Color.Transparent)
                    .selectable(selected = on, role = Role.Tab) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.sd.onInk else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A section heading with an optional trailing action ("See all"). */
@Composable
fun SectionRow(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) Text(
            action,
            Modifier.clip(RoundedCornerShape(Radius.pill)).clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The compact top bar used on the tab screens: wordmark (or a title) left, actions right, in line with what is under it. */
@Composable
fun DockTopBar(title: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = ScreenWidth).fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(start = Spacing.lg, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) {
            if (title == null) Wordmark()
            else Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The dock — bottom navigation with a raised Create button in the middle.
// ---------------------------------------------------------------------------------------------------------------------

data class DockItem(val key: String, val label: String, val icon: ImageVector, val avatarPath: String? = null)

/**
 * 60 dp bar (Material's is 80 dp) with a volt pill behind the selected icon, and a raised ink Create button at the
 * centre — the Sticker.ly-style "plus in the middle" pattern from the research, in our own colours.
 */
@Composable
fun DockBar(items: List<DockItem>, selected: String, onSelect: (String) -> Unit, onCreate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().background(colors.surface)) {
        HorizontalDivider(color = colors.outlineVariant, thickness = 1.dp)
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val half = items.size / 2
            items.take(half).forEach { DockTab(it, it.key == selected, Modifier.weight(1f).fillMaxSize()) { onSelect(it.key) } }
            Box(Modifier.weight(1f).fillMaxSize(), contentAlignment = Alignment.Center) { CreateButton(onCreate) }
            items.drop(half).forEach { DockTab(it, it.key == selected, Modifier.weight(1f).fillMaxSize()) { onSelect(it.key) } }
        }
    }
}

/** True on a phone held sideways: too low for a bar at the bottom, wide enough for one at the side. */
@Composable
fun isLowAndWide(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return size.width > size.height && with(LocalDensity.current) { size.height.toDp() } < 480.dp
}

/** [DockBar] standing at the left edge, for [isLowAndWide]: the same tabs in the same order, Create in the middle. */
@Composable
fun DockRail(items: List<DockItem>, selected: String, onSelect: (String) -> Unit, onCreate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxHeight().background(colors.surface)
            .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Vertical)).width(72.dp),
    ) {
        val half = items.size / 2
        items.take(half).forEach { DockTab(it, it.key == selected, Modifier.weight(1f).fillMaxWidth()) { onSelect(it.key) } }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CreateButton(onCreate, raise = 0.dp) }
        items.drop(half).forEach { DockTab(it, it.key == selected, Modifier.weight(1f).fillMaxWidth()) { onSelect(it.key) } }
    }
}

@Composable
private fun DockTab(item: DockItem, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier.clickable(interaction, indication = null, role = Role.Tab, onClick = onClick)
            .pressScale(interaction),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.width(48.dp).height(28.dp).clip(RoundedCornerShape(Radius.pill))
                .background(if (selected) MaterialTheme.sd.volt else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            if (item.avatarPath != null) {
                // Sticker.ly shows the profile photo as its own tab icon; the host only hands back a path that exists.
                AsyncImage(localModel(item.avatarPath), null,
                    Modifier.size(22.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Icon(item.icon, null, Modifier.size(22.dp),
                    tint = if (selected) MaterialTheme.sd.onVolt else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Grows with the phone's font size only as far as the tab is wide: "Discover" lost its last letter at 1.6.
        val label = MaterialTheme.typography.labelSmall
        val size = with(LocalDensity.current) { minOf(label.fontSize.toPx(), 14.dp.toPx()).toSp() }
        Text(item.label, Modifier.padding(top = 2.dp), style = label.copy(fontSize = size, lineHeight = size * 1.2f), maxLines = 1,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun CreateButton(onClick: () -> Unit, raise: Dp = 6.dp) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier.offset(y = -raise).size(50.dp).pressScale(interaction).shadow(6.dp, CircleShape)
            .clip(CircleShape).background(MaterialTheme.sd.ink)
            .clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Make a sticker" },
        contentAlignment = Alignment.Center,
    ) {
        // Volt plus on ink in light mode; in dark mode ink is near-white, so the plus turns ink-black.
        Icon(DockIcons.Plus, null, Modifier.size(26.dp), tint = if (isDarkSd()) MaterialTheme.sd.onInk else MaterialTheme.sd.volt)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// Icons — drawn for StickerDock on a 24 grid with 2 dp round strokes, so the dock doesn't look like every other app.
// ---------------------------------------------------------------------------------------------------------------------
object DockIcons {
    private fun stroked(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
        }.build()

    val Home: ImageVector by lazy {
        stroked("Home") {
            moveTo(4f, 10.5f); lineTo(12f, 4f); lineTo(20f, 10.5f); verticalLineTo(18.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f); horizontalLineTo(15f); verticalLineTo(14.5f)
            horizontalLineTo(9f); verticalLineTo(20f); horizontalLineTo(5.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f); close()
        }
    }

    val Discover: ImageVector by lazy {
        ImageVector.Builder("Discover", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
                moveTo(21f, 12f); arcToRelative(9f, 9f, 0f, true, true, -18f, 0f); arcToRelative(9f, 9f, 0f, true, true, 18f, 0f); close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(15.8f, 8.2f); lineTo(13.6f, 13.6f); lineTo(8.2f, 15.8f); lineTo(10.4f, 10.4f); close()
            }
        }.build()
    }

    /** A sticker with a peeled corner over a second one — "my stickers". */
    val Library: ImageVector by lazy {
        stroked("Library") {
            moveTo(6.5f, 7f); horizontalLineTo(15f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); verticalLineTo(14.5f)
            lineTo(12.5f, 19f); horizontalLineTo(6.5f); arcToRelative(2f, 2f, 0f, false, true, -2f, -2f); verticalLineTo(9f)
            arcToRelative(2f, 2f, 0f, false, true, 2f, -2f); close()
            moveTo(17f, 14.5f); horizontalLineTo(14.5f); arcToRelative(2f, 2f, 0f, false, false, -2f, 2f); verticalLineTo(19f)
            moveTo(8.5f, 4f); horizontalLineTo(18f); arcToRelative(2f, 2f, 0f, false, true, 2f, 2f); verticalLineTo(13f)
        }
    }

    /** A head and shoulders — "you". The Profile tab, and a stand-in before a photo is set. */
    val Profile: ImageVector by lazy {
        stroked("Profile") {
            moveTo(12f, 11.5f); arcToRelative(3.5f, 3.5f, 0f, true, true, 0f, -7f); arcToRelative(3.5f, 3.5f, 0f, true, true, 0f, 7f); close()
            moveTo(5f, 20f); verticalLineTo(19f); arcToRelative(5f, 5f, 0f, false, true, 5f, -5f); horizontalLineTo(14f)
            arcToRelative(5f, 5f, 0f, false, true, 5f, 5f); verticalLineTo(20f)
        }
    }

    /** A chat bubble — where the stickers go. */
    val Chat: ImageVector by lazy {
        stroked("Chat") {
            moveTo(4f, 6.5f); arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, -2.5f); horizontalLineTo(17.5f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, 2.5f); verticalLineTo(14f)
            arcToRelative(2.5f, 2.5f, 0f, false, true, -2.5f, 2.5f); horizontalLineTo(10f); lineTo(5.5f, 20f)
            verticalLineTo(16.4f); arcToRelative(2.5f, 2.5f, 0f, false, true, -1.5f, -2.3f); close()
            moveTo(8.5f, 10.5f); lineTo(10.8f, 12.6f); lineTo(15.5f, 8.2f)
        }
    }

    val Plus: ImageVector by lazy {
        ImageVector.Builder("Plus", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.6f, strokeLineCap = StrokeCap.Round) {
                moveTo(12f, 5f); verticalLineTo(19f); moveTo(5f, 12f); horizontalLineTo(19f)
            }
        }.build()
    }

    /** A right chevron — a row that opens another page. */
    val ChevronRight: ImageVector by lazy {
        stroked("ChevronRight") { moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f) }
    }

    /** Four-point sparkle — AI features (Find a reply). */
    val Sparkle: ImageVector by lazy {
        ImageVector.Builder("Sparkle", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 2.5f); curveTo(12.6f, 7.6f, 14.4f, 9.4f, 19.5f, 10f); curveTo(14.4f, 10.6f, 12.6f, 12.4f, 12f, 17.5f)
                curveTo(11.4f, 12.4f, 9.6f, 10.6f, 4.5f, 10f); curveTo(9.6f, 9.4f, 11.4f, 7.6f, 12f, 2.5f); close()
                moveTo(18.5f, 15f); curveTo(18.8f, 17.2f, 19.6f, 18f, 21.5f, 18.3f); curveTo(19.6f, 18.6f, 18.8f, 19.4f, 18.5f, 21.5f)
                curveTo(18.2f, 19.4f, 17.4f, 18.6f, 15.5f, 18.3f); curveTo(17.4f, 18f, 18.2f, 17.2f, 18.5f, 15f); close()
            }
        }.build()
    }

    // The Create sheet's five ways in (owner, 9 Dec: custom icons, bigger, instead of emoji).

    /** Scissors: cut the subject out of a photo. */
    val Cutout: ImageVector by lazy {
        stroked("Cutout") {
            moveTo(9f, 6.5f); arcToRelative(2.5f, 2.5f, 0f, true, true, -5f, 0f); arcToRelative(2.5f, 2.5f, 0f, true, true, 5f, 0f)
            moveTo(9f, 17.5f); arcToRelative(2.5f, 2.5f, 0f, true, true, -5f, 0f); arcToRelative(2.5f, 2.5f, 0f, true, true, 5f, 0f)
            moveTo(8.6f, 8f); lineTo(20f, 17.5f)
            moveTo(8.6f, 16f); lineTo(20f, 6.5f)
        }
    }

    /** A frame with a play mark: a short video or GIF becomes a moving sticker. */
    val Motion: ImageVector by lazy {
        ImageVector.Builder("Motion", 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round) {
                moveTo(5.5f, 5f); horizontalLineTo(18.5f); arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, 2.5f)
                verticalLineTo(16.5f); arcToRelative(2.5f, 2.5f, 0f, false, true, -2.5f, 2.5f); horizontalLineTo(5.5f)
                arcToRelative(2.5f, 2.5f, 0f, false, true, -2.5f, -2.5f); verticalLineTo(7.5f)
                arcToRelative(2.5f, 2.5f, 0f, false, true, 2.5f, -2.5f); close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(10f, 9f); lineTo(15.5f, 12f); lineTo(10f, 15f); close()
            }
        }.build()
    }

    /**
     * A ball with three speed lines: the corner badge on a moving sticker. A play mark would read as "tap to play",
     * and the sticker already plays in the grid.
     */
    val Moving: ImageVector by lazy {
        ImageVector.Builder("Moving", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(21f, 12f); arcToRelative(5.5f, 5.5f, 0f, true, true, -11f, 0f); arcToRelative(5.5f, 5.5f, 0f, true, true, 11f, 0f)
                close()
            }
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2.4f, strokeLineCap = StrokeCap.Round) {
                moveTo(3.5f, 7.5f); horizontalLineTo(7.5f)
                moveTo(2f, 12f); horizontalLineTo(7f)
                moveTo(3.5f, 16.5f); horizontalLineTo(7.5f)
            }
        }.build()
    }

    /** "Aa": a text sticker. */
    val Lettering: ImageVector by lazy {
        stroked("Lettering") {
            moveTo(3.5f, 19f); lineTo(8.5f, 5f); lineTo(13.5f, 19f)
            moveTo(5.3f, 14f); horizontalLineTo(11.7f)
            moveTo(20f, 12.5f); verticalLineTo(19f)
            moveTo(20f, 15.75f); arcToRelative(3.25f, 3.25f, 0f, true, true, -6.5f, 0f); arcToRelative(3.25f, 3.25f, 0f, true, true, 6.5f, 0f)
        }
    }

    /** A picture with a hill and a sun: use pictures as they are. */
    val Picture: ImageVector by lazy {
        stroked("Picture") {
            moveTo(5.5f, 4f); horizontalLineTo(18.5f); arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f); verticalLineTo(18.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f); horizontalLineTo(5.5f); arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
            verticalLineTo(5.5f); arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f); close()
            moveTo(4.5f, 17f); lineTo(9.5f, 12f); lineTo(13f, 15.5f); lineTo(15f, 13.5f); lineTo(19.5f, 18f)
            moveTo(17f, 8.5f); arcToRelative(1.5f, 1.5f, 0f, true, true, -3f, 0f); arcToRelative(1.5f, 1.5f, 0f, true, true, 3f, 0f)
        }
    }

    /** An arrow dropping into a tray: bring stickers in from WhatsApp. */
    val BringIn: ImageVector by lazy {
        stroked("BringIn") {
            moveTo(12f, 3.5f); verticalLineTo(14f)
            moveTo(7.5f, 9.5f); lineTo(12f, 14f); lineTo(16.5f, 9.5f)
            moveTo(4f, 14.5f); verticalLineTo(18f); arcToRelative(2f, 2f, 0f, false, false, 2f, 2f); horizontalLineTo(18f)
            arcToRelative(2f, 2f, 0f, false, false, 2f, -2f); verticalLineTo(14.5f)
        }
    }

    /** A clock face — the stickers you sent, newest first (Profile's Sent tile, TODO 11). */
    val Clock: ImageVector by lazy {
        stroked("Clock") {
            moveTo(12f, 3.5f); arcTo(8.5f, 8.5f, 0f, true, true, 11.99f, 3.5f)
            moveTo(12f, 7.5f); verticalLineTo(12f); lineTo(15f, 14f)
        }
    }

    /** A padlock — the private vault. */
    val Lock: ImageVector by lazy {
        stroked("Lock") {
            moveTo(8f, 10.5f); verticalLineTo(8f); arcTo(4f, 4f, 0f, false, true, 16f, 8f); verticalLineTo(10.5f)
            moveTo(6.5f, 10.5f); horizontalLineTo(17.5f); arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, 1.5f); verticalLineTo(18f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, 1.5f); horizontalLineTo(6.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f); verticalLineTo(12f)
            arcToRelative(1.5f, 1.5f, 0f, false, true, 1.5f, -1.5f); close()
        }
    }

    // The sticker sheet's action row (9 Dec: custom icons instead of text glyphs).

    val Heart: ImageVector by lazy { stroked("Heart") { addHeart() } }

    val HeartFilled: ImageVector by lazy {
        ImageVector.Builder("HeartFilled", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                strokeLineJoin = StrokeJoin.Round) { addHeart() }
        }.build()
    }

    private fun androidx.compose.ui.graphics.vector.PathBuilder.addHeart() {
        moveTo(12f, 20f)
        curveTo(10f, 18.5f, 3f, 13.6f, 3f, 8.9f)
        curveTo(3f, 4.5f, 8.6f, 2.6f, 12f, 7f)
        curveTo(15.4f, 2.6f, 21f, 4.5f, 21f, 8.9f)
        curveTo(21f, 13.6f, 14f, 18.5f, 12f, 20f)
        close()
    }

    /** An arrow leaving a box: share to other apps. */
    val Share: ImageVector by lazy {
        stroked("Share") {
            moveTo(10f, 5f); horizontalLineTo(6.5f); arcToRelative(1.5f, 1.5f, 0f, false, false, -1.5f, 1.5f); verticalLineTo(17.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, 1.5f); horizontalLineTo(17.5f)
            arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, -1.5f); verticalLineTo(14f)
            moveTo(13.5f, 4f); horizontalLineTo(20f); verticalLineTo(10.5f)
            moveTo(20f, 4f); lineTo(11f, 13f)
        }
    }

    val Minus: ImageVector by lazy { stroked("Minus") { moveTo(5.5f, 12f); horizontalLineTo(18.5f) } }

    val Close: ImageVector by lazy { stroked("Close") { moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f); moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f) } }

    /**
     * A six-tooth cog around a round hole. The two sliders it replaced read as a filter on the phone (UX review,
     * 9 Dec). Teeth are 19 degrees wide at the tip and 30 at the root, so the gaps stay open at a 2 px stroke.
     */
    val Settings: ImageVector by lazy {
        stroked("Settings") {
            fun at(degrees: Double, radius: Float): Pair<Float, Float> {
                val a = degrees * kotlin.math.PI / 180
                return (12 + radius * kotlin.math.cos(a)).toFloat() to (12 + radius * kotlin.math.sin(a)).toFloat()
            }
            val tip = 9.8f
            val root = 7f
            at(-90.0 - 15, root).let { (x, y) -> moveTo(x, y) }
            for (i in 0 until 6) {
                val c = -90.0 + i * 60
                at(c - 9.5, tip).let { (x, y) -> lineTo(x, y) }
                at(c + 9.5, tip).let { (x, y) -> arcTo(tip, tip, 0f, false, true, x, y) }
                at(c + 15, root).let { (x, y) -> lineTo(x, y) }
                at(c + 45, root).let { (x, y) -> arcTo(root, root, 0f, false, true, x, y) }
            }
            close()
            moveTo(15f, 12f); arcToRelative(3f, 3f, 0f, true, true, -6f, 0f); arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The welcome collage: three peeled stickers with Hinglish reactions, tilted like they were just slapped on. Each one
// bobs and sways a little at its own pace (owner, 9 Dec: a moving collage instead of a video, which would hold back
// the first sticker); all three stay still when reduced motion is on.
// ---------------------------------------------------------------------------------------------------------------------

/** The collage's third sticker, and the ink its words take: 6.6:1. They were white, 2.8:1, under the 3:1 even large
 * text needs (9 Dec). */
internal val CollageCoral = Color(0xFFFF6B4A)
internal val OnCollageCoral = Color(0xFF12130F)

@Composable
fun StickerCollage(modifier: Modifier = Modifier) {
    val sd = MaterialTheme.sd
    val still = LocalReduceMotion.current
    val left = sway(still, periodMs = 3_200, offsetMs = 0)
    val middle = sway(still, periodMs = 2_700, offsetMs = 900)
    val right = sway(still, periodMs = 3_600, offsetMs = 1_700)
    BoxWithConstraints(modifier) {
        val unit = minOf(maxWidth, maxHeight * 1.4f)
        val big = unit * 0.42f
        val flap = MaterialTheme.colorScheme.surface
        PeelSticker(sd.pop, Modifier.align(Alignment.CenterStart).offset(x = unit * 0.02f, y = -unit * 0.06f)
            .size(big * 0.86f).graphicsLayer { rotationZ = -10f + 3f * left.value; translationY = 5.dp.toPx() * left.value },
            flap = flap, fold = 18.dp) {
            Text("arre\nyaar!", color = sd.onPop, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        }
        PeelSticker(sd.volt, Modifier.align(Alignment.Center).size(big)
            .graphicsLayer { rotationZ = 4f - 2f * middle.value; translationY = -4.dp.toPx() * middle.value },
            flap = flap, fold = 22.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                StickerFace(big * 0.52f)
                Text("sahi hai", color = sd.onVolt, style = MaterialTheme.typography.titleLarge)
            }
        }
        PeelSticker(CollageCoral, Modifier.align(Alignment.CenterEnd)
            .offset(x = -unit * 0.02f, y = unit * 0.08f).size(big * 0.8f)
            .graphicsLayer { rotationZ = 12f + 3f * right.value; translationY = 6.dp.toPx() * right.value },
            flap = flap, fold = 16.dp) {
            Text("chai\npe\nchalein?", color = OnCollageCoral, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        }
    }
}

/**
 * A slow back-and-forth between -1 and 1 for one collage sticker, read inside its graphics layer so only the layer
 * redraws each frame. Always 0 when [still].
 */
@Composable
private fun sway(still: Boolean, periodMs: Int, offsetMs: Int): State<Float> =
    if (still) remember { mutableFloatStateOf(0f) }
    else rememberInfiniteTransition(label = "collage").animateFloat(-1f, 1f,
        infiniteRepeatable(tween(periodMs, easing = FastOutSlowInEasing), RepeatMode.Reverse, StartOffset(offsetMs)),
        label = "sway")

/** Draws a soft dotted texture behind content — used sparingly on hero surfaces. */
fun Modifier.dotted(color: Color, step: Dp = 10.dp) = drawBehind {
    val s = step.toPx()
    var y = s / 2
    while (y < size.height) {
        var x = s / 2
        while (x < size.width) { drawCircle(color, 1.dp.toPx(), Offset(x, y)); x += s }
        y += s
    }
}

/** Rounded rect helper for one-off canvases. */
internal fun roundRect(size: Size, radius: Float) = RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))
