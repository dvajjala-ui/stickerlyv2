package app.stickerdock.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.stickerdock.core.Rating
import app.stickerdock.core.StickerKind
import app.stickerdock.library.PackInfo
import app.stickerdock.library.StickerItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Icons only Home uses, on the same 24 grid and 2 dp round stroke as [DockIcons]. */
internal object HomeIcons {
    private fun stroked(name: String, block: PathBuilder.() -> Unit) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round, pathBuilder = block)
    }.build()

    /** A paper plane: this sticker goes to a chat. */
    val Send: ImageVector by lazy {
        stroked("Send") {
            moveTo(20.5f, 3.5f); lineTo(14.5f, 20.5f); lineTo(10.8f, 13.2f); lineTo(3.5f, 9.5f); close()
            moveTo(20.5f, 3.5f); lineTo(10.8f, 13.2f)
        }
    }

    val Check: ImageVector by lazy { stroked("Check") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) } }
}

/** The four soft fills Home's tiles take turns with, all from the theme, so both light and dark have their own. */
@Composable
private fun softFill(index: Int): Color = with(MaterialTheme.sd) {
    when (index % 4) { 0 -> accentSoft; 1 -> popSoft; 2 -> warningSoft; else -> successSoft }
}

/** A section's heading: an icon on a volt tile, the title, and where the rest is. */
@Composable
internal fun HomeTitle(icon: ImageVector, title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Box(Modifier.size(28.dp).clip(RoundedCornerShape(Radius.sm)).background(MaterialTheme.sd.volt), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.sd.onVolt)
        }
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (action != null) Row(
            Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(Radius.pill)).clickable(role = Role.Button, onClick = onAction)
                .padding(start = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(DockIcons.ChevronRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Opens a sticker's sheet from anywhere on Home: the grid, the big row. Call the answer with the sticker's id. */
@Composable
internal fun rememberStickerOpener(app: AppModel): (String) -> Unit {
    val scope = rememberCoroutineScope()
    val snackbar = LocalSnackbar.current
    var openId by rememberSaveable { mutableStateOf<String?>(null) }
    var addToPack by rememberSaveable { mutableStateOf<String?>(null) }
    openId?.let { id -> remember(id) { app.library.sticker(id) } }?.let { sticker ->
        StickerSheet(app, sticker, onDismiss = { openId = null },
            onAddToPack = { openId = null; addToPack = sticker.id }, scope = scope)
    }
    addToPack?.let { id ->
        AddToPackDialog(app, listOf(id), onDone = { message ->
            addToPack = null
            message?.let { scope.notify(snackbar, it) }
        })
    }
    return remember { { id -> openId = id } }
}

/**
 * One of your stickers on Home: the picture itself, with no white card around it. A tap opens it, a hold shares it, as
 * everywhere ([StickerGestures]). The moving mark shows only while the sticker stands still; playing says it better.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeSticker(
    app: AppModel, item: StickerItem, modifier: Modifier, playing: Boolean, fill: Color = Color.Transparent, inset: Dp = 2.dp, onOpen: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val heldToShare = LocalHeldToShare.current
    val name = spokenName(app, item)
    val moving = item.kind == StickerKind.ANIMATED
    Box(
        modifier.pressScale(interaction).clip(RoundedCornerShape(Radius.md)).background(fill)
            .combinedClickable(interactionSource = interaction, indication = null,
                onClickLabel = StickerGestures.OPEN, onLongClickLabel = StickerGestures.SHARE, hapticFeedbackEnabled = true,
                onClick = onOpen, onLongClick = { heldToShare(); SendFirst.sendLocal(app, item.id) })
            .semantics { contentDescription = name; if (moving) stateDescription = TileBadges.MOVING },
    ) {
        LiveSticker(app, item, Modifier.fillMaxSize().padding(inset), playing)
        Row(Modifier.align(Alignment.TopEnd).padding(Spacing.xs), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            // The state above already says it to a screen reader.
            if (moving && (!playing || LocalReduceMotion.current)) Box(Modifier.clearAndSetSemantics {}) { IconBadge(DockIcons.Moving, TileBadges.MOVING) }
            if (item.favorite) IconBadge(DockIcons.HeartFilled, TileBadges.LIKED, MaterialTheme.sd.volt, MaterialTheme.sd.onVolt)
        }
    }
}

/** The big row Home opens with ([homeHero]). Each card has its own Send, so the first sticker is one tap from a chat. */
@Composable
internal fun HeroRow(app: AppModel, stickers: List<StickerItem>, fresh: Boolean, onOpen: (String) -> Unit) {
    val row = rememberLazyListState()
    val moving = remember(stickers) { playingIds(stickers, stickers.size) }
    val playing by rememberPlaying(row, moving, HomeMotion.HERO)
    LazyRow(state = row, contentPadding = PaddingValues(horizontal = Spacing.lg), horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
        itemsIndexed(stickers, key = { _, it -> it.id }) { index, sticker ->
            Box(Modifier.animateItem().popIn(index, fresh).size(HERO_SIZE)) {
                HomeSticker(app, sticker, Modifier.fillMaxSize(), sticker.id in playing, softFill(index), inset = 10.dp) { onOpen(sticker.id) }
                SendButton(spokenName(app, sticker), Modifier.align(Alignment.BottomEnd)) { SendFirst.sendLocal(app, sticker.id) }
            }
        }
    }
}

internal val HERO_SIZE = 152.dp

/** Drawn 34 dp, 48 dp to touch. */
@Composable
private fun SendButton(sticker: String, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(modifier.size(48.dp).clickable(interaction, indication = null, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = HomeText.send(sticker) }, contentAlignment = Alignment.Center) {
        Box(Modifier.pressScale(interaction).size(34.dp).clip(CircleShape).background(MaterialTheme.sd.ink), contentAlignment = Alignment.Center) {
            Icon(HomeIcons.Send, null, Modifier.size(18.dp), tint = if (isDarkSd()) MaterialTheme.sd.onInk else MaterialTheme.sd.volt)
        }
    }
}

/**
 * The moods, each shown by a sticker of your own that says it ([moodFaces]); the emoji stands in where you have none.
 * [faces] is null until the library has answered, and the tiles stay empty until then instead of showing an emoji that
 * turns into a sticker. A tap fills Home with your stickers for that word; a second tap goes back.
 */
@Composable
internal fun MoodRail(app: AppModel, moods: List<Pair<String, String>>, faces: Map<String, StickerItem>?, selected: String, fresh: Boolean,
                      onPick: (String) -> Unit) {
    val row = rememberLazyListState()
    val moving = remember(faces) { faces.orEmpty().filterValues { it.kind == StickerKind.ANIMATED }.keys }
    val playing by rememberPlaying(row, moving, HomeMotion.MOODS)
    // Sized in dp: the emoji must stay inside its tile whatever the phone's font size is. The word below does scale.
    val emojiSize = with(LocalDensity.current) { 34.dp.toSp() }
    LazyRow(Modifier.fillMaxWidth(), row, contentPadding = PaddingValues(horizontal = Spacing.md)) {
        itemsIndexed(moods, key = { _, it -> it.second }) { index, (emoji, word) ->
            val on = word == selected
            val interaction = remember { MutableInteractionSource() }
            val shape = CircleShape
            Column(
                Modifier.popIn(index, fresh).widthIn(min = 76.dp)
                    .selectable(selected = on, interactionSource = interaction, indication = null, role = Role.Tab) { onPick(word) }
                    .padding(horizontal = Spacing.xs, vertical = Spacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Box(Modifier.pressScale(interaction).size(64.dp)
                    .background(if (on) MaterialTheme.sd.volt else softFill(index + 2), shape)
                    .then(if (on) Modifier.border(2.5.dp, MaterialTheme.sd.ink, shape) else Modifier),
                    contentAlignment = Alignment.Center) {
                    val face = faces?.get(word)
                    // The word says it; a screen reader need not name the picture too.
                    // The disc does not cut the sticker: a caption in its corner would lose its ends.
                    if (face != null) LiveSticker(app, face, Modifier.fillMaxSize().padding(1.dp), word in playing)
                    else if (faces != null) Text(emoji, Modifier.clearAndSetSemantics {}, fontSize = emojiSize)
                }
                Text(word, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Recent, Liked and New, each with its icon. 48 dp to touch, in a pill drawn 42 dp tall. */
@Composable
internal fun ShelfTabs(shelves: List<HomeShelf>, selected: HomeShelf?, modifier: Modifier = Modifier, onPick: (HomeShelf) -> Unit) {
    // At a large font the word needs the room more than the icon does.
    val icons = LocalDensity.current.fontScale < 1.5f
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        shelves.forEach { shelf ->
            val on = shelf == selected
            val tone = if (on) MaterialTheme.sd.onInk else MaterialTheme.colorScheme.onSurfaceVariant
            Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected = on, interactionSource = null, indication = null, role = Role.Tab) { onPick(shelf) },
                contentAlignment = Alignment.Center) {
                Row(Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(Radius.pill))
                    .background(if (on) MaterialTheme.sd.ink else MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    if (icons) Icon(shelf.icon, null, Modifier.size(18.dp), tint = tone)
                    Text(shelf.label, style = MaterialTheme.typography.labelLarge, color = tone, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private val HomeShelf.icon: ImageVector get() = when (this) {
    HomeShelf.RECENT -> DockIcons.Clock
    HomeShelf.LIKED -> DockIcons.Heart
    HomeShelf.NEW -> DockIcons.Library
}

/**
 * One of your packs in a compact row: its name and size, one tap to WhatsApp ([PackStep]) at the end of that line, and
 * its first five stickers with no boxes around them. The first moving one plays, to show what kind of pack it is.
 */
@Composable
internal fun HomePackRow(app: AppModel, pack: PackInfo, step: PackStep, modifier: Modifier = Modifier, onAdd: () -> Unit, onOpen: () -> Unit) {
    val stickers by produceState<List<StickerItem>?>(null, pack.id, pack.dataVersion, pack.count) {
        value = withContext(Dispatchers.Default) { app.library.packPreview(pack.id) }
    }
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth().clickable(interaction, indication = null, onClickLabel = PackGestures.OPEN, role = Role.Button, onClick = onOpen)
        .pressScale(interaction).padding(vertical = Spacing.xs)) {
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Column(Modifier.weight(1f)) {
                Text(pack.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(buildString {
                    append("${pack.count} ${stickerWord(pack.count)}")
                    if (pack.rating == Rating.ADULT) append(" · 18+")
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when (step) {
                PackStep.NONE -> {}
                PackStep.ADDED -> PackStepPill(step, Modifier)
                else -> PackStepPill(step, Modifier.clickable(role = Role.Button, onClick = rememberSingleClick(onClick = onAdd))
                    .semantics { contentDescription = step.spoken(pack.name) })
            }
        }
        // The row keeps its height while the stickers are read, so the page does not grow under the finger. A pack with
        // fewer than five leaves the rest blank.
        if (pack.count > 0) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val live = remember(stickers) { playingIds(stickers.orEmpty(), HomeMotion.PACK) }
            repeat(PACK_CARD_THUMBS) { i ->
                Box(Modifier.weight(1f).aspectRatio(1f)) {
                    stickers?.getOrNull(i)?.let { LiveSticker(app, it, Modifier.fillMaxSize(), it.id in live) }
                }
            }
        }
    }
}

/** Drawn 36 dp tall, 48 dp to touch. */
@Composable
private fun PackStepPill(step: PackStep, modifier: Modifier) {
    val sd = MaterialTheme.sd
    val added = step == PackStep.ADDED
    val tone = if (added) MaterialTheme.colorScheme.onSurfaceVariant else sd.onSuccessSoft
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 36.dp).clip(RoundedCornerShape(Radius.pill)).background(if (added) Color.Transparent else sd.successSoft)
            .padding(horizontal = Spacing.md),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(if (added) HomeIcons.Check else DockIcons.Chat, null, Modifier.size(18.dp), tint = if (added) sd.success else tone)
            Text(step.label, style = MaterialTheme.typography.labelLarge, color = tone)
        }
    }
}
