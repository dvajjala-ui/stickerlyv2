package app.stickerdock.create

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Photo → sticker: background removal, touch-up, white outline, caption, pinch and drag to place, and a strip of
 * ready-made looks drawn with the user's own photo. Without [load] it makes a text sticker. [onDone] gets a finished,
 * checked sticker and its caption; [onClose] leaves with nothing.
 */
@Composable
internal fun PhotoCreatorScreen(tools: CreatorTools, load: (suspend () -> PhotoLoad)?, onDone: (ByteArray, String) -> Unit, onClose: () -> Unit) {
    var loaded by remember { mutableStateOf<PhotoLoad?>(null) }
    LaunchedEffect(Unit) { if (load != null) loaded = load() }
    Surface(Modifier.fillMaxSize()) {
        val state = loaded
        when {
            load == null -> Editor(tools, null, onDone, onClose)
            state is PhotoLoad.Ready -> Editor(tools, state.photo, onDone, onClose)
            else -> Column(Modifier.safeDrawingPadding()) {
                CreatorTopBar("Make a sticker", onClose)
                if (state is PhotoLoad.Failed) CantOpenScreen(state.message, onClose) else OpeningScreen()
            }
        }
    }
}

/** The cut-out at the photo's own size (for the touch-up brush) and trimmed (for the sticker). */
private class CutOut(val full: ImageBitmap, val trimmed: Subject)

@Composable
private fun Editor(tools: CreatorTools, photo: Subject?, onDone: (ByteArray, String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val textOnly = photo == null
    val blank = remember { CreateRecipe(textOnly = textOnly) }
    var recipe by remember { mutableStateOf(blank) }
    val history = remember { StickerEditHistory<CreateRecipe>() }
    fun edit(next: CreateRecipe, group: StickerEditGroup? = null) {
        if (next == recipe) return
        history.record(recipe, group)
        recipe = next
    }
    var cutOut by remember { mutableStateOf<CutOut?>(null) }
    var useCutOut by remember { mutableStateOf(false) }
    var cutting by remember { mutableStateOf(false) }
    var touchUp by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaveAsked by remember { mutableStateOf(false) }
    val subject = if (useCutOut) cutOut?.trimmed ?: photo else photo
    val leave: () -> Unit = {
        when (leaveRule(recipe != blank || useCutOut, making = false, saving = saving)) {
            Leave.NOW -> onClose()
            Leave.WAIT -> Unit // a moment's work; the screen closes itself when it is done
            else -> leaveAsked = true
        }
    }

    suspend fun prepared(full: ImageBitmap): CutOut = withContext(StickerWork) {
        CutOut(tools.seal(full), Subject(tools.seal(StickerMaking.trim(full)), seeThrough = true))
    }

    LaunchedEffect(useCutOut) {
        if (!useCutOut || cutOut != null || photo == null) return@LaunchedEffect
        cutting = true; problem = null
        val found = try {
            withContext(StickerWork) { tools.cutOut(photo.image) }?.let { prepared(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null // said below like a photo without a subject; the photo itself can still be used
        } finally {
            cutting = false
        }
        cutOut = found
        if (found == null) { useCutOut = false; problem = CreateText.NO_SUBJECT }
    }

    val full = cutOut?.full
    if (touchUp && full != null && photo != null) {
        TouchUpEditor(photo.image, full, onDone = { edited ->
            // Trimmed first, then swapped in together with leaving the editor, so the sticker never shows the old cut-out.
            scope.launch { cutOut = prepared(edited); useCutOut = true; touchUp = false }
        }, onCancel = { touchUp = false })
        return
    }

    if (leaveAsked && !saving) LeaveDialog(stopping = false, onStay = { leaveAsked = false }, onLeave = onClose)
    val save: () -> Unit = save@{
        if (saving) return@save // a second tap before the button greys out must not save twice
        saving = true; problem = null
        val chosen = recipe
        scope.launch {
            val made = try {
                Result.success(withContext(StickerWork) { StickerMaking.still(tools, subject, chosen) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            val sticker = made.getOrNull()
            if (sticker != null) {
                onDone(sticker, chosen.caption.trim()) // the button stays grey while the screen closes
                return@launch
            }
            saving = false
            problem = when {
                made.isSuccess -> CreateText.TOO_BIG
                made.exceptionOrNull() is NoEncoderException -> CreateText.NO_ENCODER
                else -> CreateText.FAILED
            }
        }
    }

    CreatorLayout(topBar = { CreatorTopBar(if (textOnly) "Make a text sticker" else "Make a sticker", leave) },
        picture = { StickerPreview(subject, recipe, movable = !textOnly && !saving) { edit(it(recipe), StickerEditGroup.PHOTO_POSITION) } }) {
        if (!textOnly) Text("Pinch to zoom, drag to move", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        problem?.let { Problem(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ history.undo(recipe)?.let { recipe = it } }, enabled = !saving && history.canUndo) { Text("Undo") }
            OutlinedButton({ history.redo(recipe)?.let { recipe = it } }, enabled = !saving && history.canRedo) { Text("Redo") }
        }
        LooksRow(tools, subject, recipe) { edit(it.applyTo(recipe)) }
        if (!textOnly) {
            SwitchRow(if (cutting) "Removing background…" else "Remove background", useCutOut, enabled = !cutting && !saving) { useCutOut = it }
            if (useCutOut && cutOut != null && !cutting) {
                OutlinedButton({ touchUp = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !saving) {
                    Text("Touch up cutout (erase / bring back)")
                }
            }
            // Only a cut-out or a clear picture has a shape to trace.
            if (subject?.seeThrough == true) SwitchRow("White outline", recipe.outline) { edit(recipe.copy(outline = it)) }
        }
        OutlinedTextField(recipe.caption, { edit(recipe.copy(caption = it.take(80)), StickerEditGroup.CAPTION) }, Modifier.fillMaxWidth(),
            label = { Text(if (textOnly) "Your text (Hinglish welcome)" else "Caption (Hinglish welcome)") },
            singleLine = false, maxLines = if (textOnly) 5 else 3)
        if (recipe.caption.isNotBlank()) CaptionControls(recipe, textOnly) { next ->
            val group = StickerEditGroup.TEXT_SIZE.takeIf { next.captionScale != recipe.captionScale }
            edit(next, group)
        }
        if (!textOnly) ChoiceRow("Frame", PhotoFrame.entries.map { it.title }, recipe.frame.ordinal) {
            edit(recipe.copy(frame = PhotoFrame.entries[it]))
        }
        ChoiceRow("Backdrop", Backdrop.labels, recipe.backdrop) { edit(recipe.copy(backdrop = it)) }
        ChoiceRow("Stamp", STAMPS.map { it.ifEmpty { "None" } }, STAMPS.indexOf(recipe.stamp).coerceAtLeast(0)) {
            edit(recipe.copy(stamp = STAMPS[it]))
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(save, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = !saving && !cutting && (!textOnly || recipe.caption.isNotBlank())) { Text(if (saving) "Saving…" else "Save sticker") }
    }
}

/** The sticker exactly as it will be saved, drawn live while it is pinched, dragged or typed on. */
@Composable
private fun StickerPreview(subject: Subject?, recipe: CreateRecipe, movable: Boolean, onChange: ((CreateRecipe) -> CreateRecipe) -> Unit) {
    val measurer = rememberCanvasMeasurer()
    val words = remember(measurer, recipe.caption, recipe.captionAtTop, recipe.captionScale, recipe.captionStyle, recipe.stamp) {
        StickerPainter.Words(measurer, recipe)
    }
    Canvas(Modifier.previewSquare()
        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .semantics { contentDescription = "Sticker preview" }
        .pointerInput(movable) {
            if (!movable) return@pointerInput
            detectTransformGestures { _, pan, zoom, _ ->
                onChange {
                    it.copy(zoom = (it.zoom * zoom).coerceIn(0.5f, 3f),
                        offsetX = (it.offsetX + pan.x / size.width).coerceIn(-0.5f, 0.5f),
                        offsetY = (it.offsetY + pan.y / size.height).coerceIn(-0.5f, 0.5f))
                }
            }
        }) { StickerPainter.draw(this, subject, recipe, words) }
}

@Composable
private fun SwitchRow(label: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(on, onChange, Modifier.semantics { contentDescription = label }, enabled = enabled)
    }
}

/** Where the caption goes, how big it is and how it looks. */
@Composable
internal fun CaptionControls(recipe: CreateRecipe, textOnly: Boolean = false, enabled: Boolean = true, onChange: (CreateRecipe) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!textOnly) {
            FilterChip(recipe.captionAtTop, { onChange(recipe.copy(captionAtTop = true)) }, { Text("Top") }, enabled = enabled)
            FilterChip(!recipe.captionAtTop, { onChange(recipe.copy(captionAtTop = false)) }, { Text("Bottom") }, enabled = enabled)
        } else Text("Size")
        Slider(recipe.captionScale, { onChange(recipe.copy(captionScale = it)) },
            Modifier.weight(1f).semantics { contentDescription = "Text size" }, enabled = enabled, valueRange = 0.6f..1.6f)
    }
    ChoiceRow(if (textOnly) "Text style" else "Caption style", CaptionLook.labels, recipe.captionStyle, enabled) {
        onChange(recipe.copy(captionStyle = it))
    }
}

/**
 * Ready-made looks, each drawn with the user's own photo and caption; a tap takes the look's style (and its sample line
 * while the caption is empty). The chosen look is outlined.
 */
@Composable
private fun LooksRow(tools: CreatorTools, subject: Subject?, recipe: CreateRecipe, onPick: (Look) -> Unit) {
    val previews by produceState(emptyList<ImageBitmap>(), subject, recipe.caption, recipe.captionScale, recipe.zoom,
        recipe.offsetX, recipe.offsetY) {
        delay(250) // typing and dragging wait a moment before eleven redraws
        val drawn = mutableListOf<ImageBitmap>()
        // One look at a time, so saving never waits behind an outdated strip.
        for (look in Look.ALL) drawn += withContext(StickerWork) {
            val styled = look.applyTo(recipe)
            tools.seal(StickerPainter.render(subject, styled, StickerPainter.Words(tools.measurer, styled), LOOK_PIXELS))
        }
        value = drawn
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (recipe.textOnly) "Looks" else "Templates", style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Look.ALL.forEachIndexed { index, look ->
                val chosen = look.matches(recipe)
                val shape = RoundedCornerShape(14.dp)
                Column(Modifier.width(84.dp).clip(shape).clickable(role = Role.Button) { onPick(look) }
                    .semantics { contentDescription = "${look.name} look"; selected = chosen },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(84.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(if (chosen) 3.dp else 1.dp,
                            if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)) {
                        previews.getOrNull(index)?.let { Image(it, null, Modifier.fillMaxSize().padding(4.dp)) }
                    }
                    Text(look.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** 84 dp at a phone's three pixels per dp. */
private const val LOOK_PIXELS = 252
