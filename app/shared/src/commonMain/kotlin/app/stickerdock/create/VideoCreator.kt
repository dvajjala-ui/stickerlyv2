package app.stickerdock.create

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.stickerdock.core.StickerRules
import app.stickerdock.create.TrimMath.Grab
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A section of a video or GIF → moving sticker: a filmstrip trimmer picks up to 3 s, an optional caption goes on every
 * frame, and the encoder lowers frame rate or length when that is what it takes to fit WhatsApp's 500 KB. [onDone]
 * gets a finished, checked sticker and its caption.
 */
@Composable
internal fun VideoCreatorScreen(tools: CreatorTools, load: suspend () -> ClipLoad, onDone: (ByteArray, String) -> Unit, onClose: () -> Unit) {
    var loaded by remember { mutableStateOf<ClipLoad?>(null) }
    LaunchedEffect(Unit) { loaded = load() }
    val state = loaded
    if (state is ClipLoad.Ready) DisposableEffect(state) { onDispose { state.clip.close() } }
    Surface(Modifier.fillMaxSize()) {
        if (state is ClipLoad.Ready) Editor(tools, state.clip, onDone, onClose)
        else Column(Modifier.safeDrawingPadding()) {
            CreatorTopBar("Make a moving sticker", onClose)
            if (state is ClipLoad.Failed) CantOpenScreen(state.message, onClose) else OpeningScreen()
        }
    }
}

/** What one encode was made from. A result only counts while the screen still shows the same choices. */
private data class Inputs(val window: TrimMath.Window, val recipe: CreateRecipe)

@Composable
private fun Editor(tools: CreatorTools, clip: MovingClip, onDone: (ByteArray, String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val durationMs = clip.durationMs
    val fresh = remember { TrimMath.initial(durationMs) }
    var window by remember { mutableStateOf(fresh) }
    val blank = remember { CreateRecipe() }
    var recipe by remember { mutableStateOf(blank) }
    var grabbed by remember { mutableStateOf(Grab.NONE) }
    var made by remember { mutableStateOf<Pair<Inputs, StickerFit.Moving.Made>?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var finished by remember { mutableStateOf(false) }
    var framesRead by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var leaveAsked by remember { mutableStateOf(false) }
    val busy = job != null || finished
    val inputs = Inputs(window, recipe)
    val ready = made?.takeIf { it.first == inputs }?.second
    val setWindow: (TrimMath.Window, Grab) -> Unit = { w, edge -> window = w; grabbed = edge; problem = null }

    val leave: () -> Unit = {
        when (leaveRule(inputs != Inputs(fresh, blank), making = job != null, saving = finished)) {
            Leave.NOW -> onClose()
            Leave.WAIT -> Unit
            else -> leaveAsked = true
        }
    }
    if (leaveAsked && !finished) LeaveDialog(stopping = job != null, onStay = { leaveAsked = false }, onLeave = { job?.cancel(); onClose() })

    // A handful of small frames, read off the main thread and dropped if the screen closes first.
    val strip = remember { mutableStateListOf<ImageBitmap?>().apply { repeat(TrimMath.MIN_STRIP_FRAMES) { add(null) } } }
    LaunchedEffect(Unit) {
        // Exact frames for a short clip (its few key frames would repeat); quicker key frames for a long one.
        TrimMath.stripTimes(durationMs, strip.size).forEachIndexed { i, ms ->
            strip[i] = withContext(StickerWork) { clip.frame(ms, STRIP_FRAME_PX, exact = durationMs <= 15_000) }?.let(tools::seal)
        }
    }

    // The big picture follows the handle being dragged (the end handle shows the last frame), else the start.
    var poster by remember { mutableStateOf<ImageBitmap?>(null) }
    var posterMissing by remember { mutableStateOf(false) }
    val posterMs = if (grabbed == Grab.END) max(window.startMs, window.endMs - TrimMath.SNAP_MS) else window.startMs
    LaunchedEffect(posterMs) {
        delay(120)
        val frame = withContext(StickerWork) {
            clip.frame(posterMs, StickerRules.PIXELS, exact = true) ?: clip.frame(posterMs, StickerRules.PIXELS, exact = false)
        }
        if (frame != null) poster = tools.seal(frame)
        posterMissing = frame == null
    }

    /** Makes the sticker unless this one is already made; [then] runs on success, with the inputs it was made from. */
    fun make(then: (Inputs, StickerFit.Moving.Made) -> Unit) {
        if (job != null || finished) return // two taps can land before the buttons grey out
        val chosen = inputs
        problem = null; framesRead = null
        if (ready != null) { then(chosen, ready); return }
        job = scope.launch {
            try {
                val result = withContext(StickerWork) {
                    val work = coroutineContext.job
                    StickerMaking.moving(tools, clip, chosen.window.startMs, chosen.window.lengthMs, chosen.recipe) { done, of ->
                        work.ensureActive()
                        framesRead = done to of
                    }
                }
                when (result) {
                    is StickerFit.Moving.Made -> { made = chosen to result; then(chosen, result) }
                    StickerFit.Moving.CantRead -> problem = CreateText.CANT_OPEN_CLIP
                    StickerFit.Moving.NoMotion -> problem = CreateText.NO_MOTION
                    StickerFit.Moving.TooHeavy -> problem = CreateText.TOO_HEAVY
                    StickerFit.Moving.NoEncoder -> problem = CreateText.NO_ENCODER
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                problem = CreateText.FAILED
            } finally {
                job = null
            }
        }
    }

    Column(Modifier.safeDrawingPadding()) {
        CreatorTopBar("Make a moving sticker", leave)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ClipPreview(tools, poster, posterMissing, recipe, clip, window.startMs, ready)
            Text("Stickers play without sound.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ready?.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
            problem?.let { Problem(it) }
            if (job != null) {
                val read = framesRead
                val reading = read == null || read.first < read.second
                if (read != null && reading) LinearProgressIndicator({ read.first / read.second.toFloat() }, Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (reading) "Reading the clip…" else "Fitting it under 500 KB…", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilmstripTrimmer(durationMs, window, strip, enabled = !busy, onChange = setWindow, onRelease = { grabbed = Grab.NONE })
            // After a fine-adjust tap the big picture stays on the edge that moved, so each 0.1 s step can be seen.
            TrimReadout(durationMs, window, enabled = !busy, onChange = setWindow)
            if (!TrimMath.adjustable(durationMs)) Text("This clip is under half a second, so all of it is used.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(recipe.caption, { recipe = recipe.copy(caption = it.take(60)) }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text("Caption (optional)") }, maxLines = 3)
            if (recipe.caption.isNotBlank()) CaptionControls(recipe, enabled = !busy) { recipe = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ make { _, _ -> } }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !busy && ready == null) { Text("Preview") }
                Button({ make { from, sticker -> finished = true; onDone(sticker.bytes, from.recipe.caption.trim()) } },
                    Modifier.weight(1f).heightIn(min = 48.dp), enabled = !busy) { Text(if (finished) "Saving…" else "Save sticker") }
            }
        }
    }
}

/**
 * The frame at the handle with the caption on it, as the sticker will look. Once the sticker is [made] it plays at the
 * length and frame rate it was given.
 */
@Composable
private fun ClipPreview(tools: CreatorTools, poster: ImageBitmap?, missing: Boolean, recipe: CreateRecipe, clip: MovingClip,
                        startMs: Long, made: StickerFit.Moving.Made?) {
    val measurer = rememberCanvasMeasurer()
    val caption = remember(measurer, recipe) {
        if (recipe.caption.isBlank()) null
        else CaptionLayer(measurer, recipe.caption, recipe.captionAtTop, recipe.captionScale, recipe.captionStyle)
    }
    val moving = remember { mutableStateListOf<ImageBitmap>() }
    var shown by remember { mutableIntStateOf(0) }
    LaunchedEffect(made) {
        moving.clear(); shown = 0
        if (made == null) return@LaunchedEffect
        val frameMs = 1000L / made.fps
        for (i in 0 until (made.lengthMs / frameMs).toInt()) {
            withContext(StickerWork) { clip.frame((startMs + i * frameMs).coerceAtMost(clip.durationMs - 1), PLAY_PX, exact = true) }
                ?.let { moving += tools.seal(it) }
        }
        while (moving.isNotEmpty()) { delay(frameMs); shown = (shown + 1) % moving.size }
    }
    Box(Modifier.previewSquare().background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        val still = moving.getOrNull(shown) ?: poster
        when {
            still != null -> Canvas(Modifier.fillMaxSize().semantics {
                contentDescription = if (made != null) "Moving sticker preview" else "Frame from the clip"
            }) {
                scale(size.minDimension / StickerRules.PIXELS, pivot = Offset.Zero) {
                    val box = ClipMath.placement(still.width, still.height, ClipMath.VIDEO_MARGIN)
                    drawImage(still, IntOffset.Zero, IntSize(still.width, still.height), IntOffset(box.left.toInt(), box.top.toInt()),
                        IntSize(box.width.toInt(), box.height.toInt()), filterQuality = FilterQuality.Medium)
                    caption?.draw(this)
                }
            }
            // Never an endless spinner: say so when this moment of the clip has no picture to show.
            missing -> Text("This moment of the clip can't be shown.", Modifier.padding(24.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            else -> CircularProgressIndicator()
        }
    }
}

/** Filmstrip frames are fitted inside this square: sharp enough for a 56 dp cell, a few hundred KB in all. */
private const val STRIP_FRAME_PX = 256

/** Playback frames: small, because all of them are held at once. */
private const val PLAY_PX = 384
