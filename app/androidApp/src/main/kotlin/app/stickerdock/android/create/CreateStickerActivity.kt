package app.stickerdock.android.create

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.stickerdock.android.AppGraph
import app.stickerdock.android.keyboard.KeyboardData
import app.stickerdock.android.media.StickerNormalizer
import app.stickerdock.core.StickerKind
import app.stickerdock.create.PhotoFrame
import app.stickerdock.create.StickerEditGroup
import app.stickerdock.create.StickerEditHistory
import app.stickerdock.core.StickerRules
import app.stickerdock.create.CreatorLayout
import app.stickerdock.create.previewSquare
import app.stickerdock.library.AddResult
import app.stickerdock.library.Origin
import app.stickerdock.ui.StickerDockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Photo → sticker: optional background removal, white outline, outlined caption, pinch/drag to place, and a strip of
 * ready-made looks drawn with the user's own photo. Started without a photo ([startText]) it makes a text sticker.
 */
class CreateStickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After process death the system brings this activity back with the same intent, so the photo is still known.
        val textOnly = intent.getBooleanExtra(EXTRA_TEXT, false)
        val uri = intent.data
        if (uri == null && !textOnly) { finish(); return }
        setContent { StickerDockTheme { ThemedSystemBars(); CreateScreen(uri, textOnly) } }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) intent.data?.let { PickedMedia.release(this, it) }
    }

    @Composable
    private fun CreateScreen(uri: Uri?, textOnly: Boolean) {
        val graph = remember { AppGraph.get(this) }
        val scope = rememberCoroutineScope()
        var source by remember { mutableStateOf<Bitmap?>(null) }
        var cutout by remember { mutableStateOf<Bitmap?>(null) }
        // The subject at the photo's own size (untrimmed), kept so the touch-up brush can line it up with the
        // original photo; [cutout] is this trimmed for framing.
        var rawForeground by remember { mutableStateOf<Bitmap?>(null) }
        var touchUp by remember { mutableStateOf(false) }
        // The caption, placement and "remove background" choice survive process death (the cutout is made again).
        var useCutout by rememberSaveable { mutableStateOf(false) }
        var cutoutBusy by remember { mutableStateOf(false) }
        val blank = remember { CreateRecipe(textOnly = textOnly) }
        var recipe by rememberSaveable(stateSaver = RecipeSaver) { mutableStateOf(blank) }
        val history = remember { StickerEditHistory<CreateRecipe>() }
        fun edit(next: CreateRecipe, group: StickerEditGroup? = null) {
            if (next == recipe) return
            history.record(recipe, group)
            recipe = next
        }
        var preview by remember { mutableStateOf<Bitmap?>(null) }
        var saving by remember { mutableStateOf(false) }
        var leaveAsked by remember { mutableStateOf(false) }
        var packMenu by remember { mutableStateOf(false) }
        // 18+ packs only show when the 18+ setting is on (review A16).
        val packs = remember { graph.library.packs(includeAdult = KeyboardData.adultEnabled(this)).filter { it.kind == StickerKind.STATIC && it.count < StickerRules.MAX_PACK } }
        var targetPack by remember { mutableStateOf(packs.firstOrNull { it.origin == "CREATED" }) }

        LaunchedEffect(uri) {
            // A text sticker has no photo: a clear 1 px subject stands in, and the composer draws only the words.
            if (uri == null) { source = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888); return@LaunchedEffect }
            // Empty, huge, not a picture, or a read grant that is gone: a sentence and back out, never a crash (review A2).
            when (val read = withContext(Dispatchers.IO) { PickedMedia.readImage(this@CreateStickerActivity, uri) }) {
                is PickedMedia.Image.Ok -> source = read.bitmap
                is PickedMedia.Image.Failed -> {
                    graph.events.record("create", "couldn't open image: ${read.log}")
                    Toast.makeText(this@CreateStickerActivity, read.message, Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
        // Runs when the switch is turned on, and again after process death if it was on (the cutout itself isn't saved).
        LaunchedEffect(source, useCutout) {
            val photo = source ?: return@LaunchedEffect
            if (!useCutout || cutout != null) return@LaunchedEffect
            cutoutBusy = true
            val outcome = withContext(Dispatchers.Default) { Cutout.subject(photo) }
            val found = (outcome as? Cutout.Result.Found)?.bitmap
            rawForeground = found
            cutout = found?.let { withContext(Dispatchers.Default) { Cutout.trim(it) } }
            cutoutBusy = false
            if (cutout == null) {
                useCutout = false
                val message = when (outcome) {
                    Cutout.Result.ModelDownloading -> "Still setting up background removal. Try again in a moment."
                    else -> "Couldn't find a subject in this photo. Try another one."
                }
                graph.events.record("create", "cutout: ${outcome::class.simpleName}")
                Toast.makeText(this@CreateStickerActivity, message, Toast.LENGTH_LONG).show()
            }
        }
        val subject = if (useCutout) cutout ?: source else source
        val changed = recipe != blank || useCutout
        val leave: () -> Unit = {
            when (leaveRule(changed, making = false, saving = saving)) {
                Leave.NOW -> finish()
                Leave.WAIT -> Unit // the write takes a moment; the screen closes itself when it is done
                else -> leaveAsked = true
            }
        }
        // Only intercept system back when there is something to ask, so an untouched creator closes as usual.
        BackHandler(enabled = leaveRule(changed, making = false, saving = saving) != Leave.NOW, onBack = leave)
        if (leaveAsked && !saving) LeaveDialog(stopping = false, onStay = { leaveAsked = false }, onLeave = ::finish)
        LaunchedEffect(subject, recipe) {
            val s = subject ?: return@LaunchedEffect
            delay(40)
            preview = withContext(Dispatchers.Default) { StickerComposer.render(s, recipe) }
        }
        // Every look drawn with this photo and caption (Sticker.ly's step 2); typing waits a moment before eleven redraws.
        val lookPreviews by produceState(emptyList<Bitmap>(), subject, recipe.caption, recipe.captionScale, recipe.zoom,
            recipe.offsetX, recipe.offsetY) {
            val s = subject ?: return@produceState
            delay(250)
            val base = recipe
            // Stops between looks once the text or photo has moved on, so an outdated strip doesn't hold a core.
            value = withContext(Dispatchers.Default) {
                Look.ALL.map { ensureActive(); StickerComposer.thumbnail(s, it.applyTo(base)) }
            }
        }

        // Full-screen touch-up over the cutout; returns an edited subject (or keeps the original on cancel).
        val foregroundForEdit = rawForeground
        val sourceForEdit = source
        if (touchUp && foregroundForEdit != null && sourceForEdit != null) {
            // Back from the touch-up returns to the sticker (same as its Cancel), not out of the creator.
            BackHandler { touchUp = false }
            TouchUpEditor(sourceForEdit, foregroundForEdit,
                onDone = { edited ->
                    // Trim first, then apply the new cutout and leave the editor together, so the main screen
                    // never briefly shows — or a quick Save never uses — the pre-touch-up cutout.
                    scope.launch {
                        val trimmed = withContext(Dispatchers.Default) { Cutout.trim(edited) }
                        rawForeground = edited
                        cutout = trimmed
                        useCutout = true
                        touchUp = false
                    }
                },
                onCancel = { touchUp = false })
            return
        }

        Surface(Modifier.fillMaxSize()) {
            CreatorLayout(topBar = { CreatorTopBar(if (textOnly) "Make a text sticker" else "Make a sticker", leave) }, picture = {
                Box(Modifier.previewSquare()
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            edit(recipe.copy(zoom = (recipe.zoom * zoom).coerceIn(0.5f, 3f),
                                offsetX = (recipe.offsetX + pan.x / size.width).coerceIn(-0.5f, 0.5f),
                                offsetY = (recipe.offsetY + pan.y / size.height).coerceIn(-0.5f, 0.5f)), StickerEditGroup.PHOTO_POSITION)
                        }
                    }, contentAlignment = Alignment.Center) {
                    preview?.let { Image(it.asImageBitmap(), "Sticker preview", Modifier.fillMaxSize()) }
                        ?: Text("Loading…")
                }
            }) {
                if (!textOnly) Text("Pinch to zoom, drag to move", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ history.undo(recipe)?.let { recipe = it } }, enabled = !saving && history.canUndo) { Text("Undo") }
                    OutlinedButton({ history.redo(recipe)?.let { recipe = it } }, enabled = !saving && history.canRedo) { Text("Redo") }
                }
                LooksRow(lookPreviews, recipe) { edit(it.applyTo(recipe)) }
                if (!textOnly) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (cutoutBusy) "Removing background…" else "Remove background", Modifier.weight(1f))
                        Switch(useCutout, { useCutout = it }, enabled = !cutoutBusy && !saving && source != null)
                    }
                    if (useCutout && rawForeground != null && !cutoutBusy) {
                        OutlinedButton({ touchUp = true }, Modifier.fillMaxWidth()) { Text("Touch up cutout (erase / bring back)") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("White outline", Modifier.weight(1f))
                        Switch(recipe.outline, { edit(recipe.copy(outline = it)) })
                    }
                }
                OutlinedTextField(recipe.caption, { edit(recipe.copy(caption = it.take(80)), StickerEditGroup.CAPTION) }, Modifier.fillMaxWidth(),
                    label = { Text(if (textOnly) "Your text (Hinglish welcome)" else "Caption (Hinglish welcome)") },
                    singleLine = false, maxLines = if (textOnly) 5 else 3)
                if (recipe.caption.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (!textOnly) {
                            FilterChip(recipe.captionAtTop, { edit(recipe.copy(captionAtTop = true)) }, { Text("Top") })
                            FilterChip(!recipe.captionAtTop, { edit(recipe.copy(captionAtTop = false)) }, { Text("Bottom") })
                        } else Text("Size")
                        Slider(recipe.captionScale, { edit(recipe.copy(captionScale = it), StickerEditGroup.TEXT_SIZE) },
                            Modifier.weight(1f), valueRange = 0.6f..1.6f)
                    }
                    ChoiceRow(if (textOnly) "Text style" else "Caption style", CaptionLayer.labels, recipe.captionStyle) {
                        edit(recipe.copy(captionStyle = it))
                    }
                }
                if (!textOnly) ChoiceRow("Frame", PhotoFrame.entries.map { it.title }, recipe.frame.ordinal) {
                    edit(recipe.copy(frame = PhotoFrame.entries[it]))
                }
                ChoiceRow("Backdrop", Backdrop.labels, recipe.backdrop) { edit(recipe.copy(backdrop = it)) }
                ChoiceRow("Stamp", STAMPS.map { it.ifEmpty { "None" } }, STAMPS.indexOf(recipe.stamp).coerceAtLeast(0)) {
                    edit(recipe.copy(stamp = STAMPS[it]))
                }
                Box {
                    OutlinedButton({ packMenu = true }, Modifier.fillMaxWidth()) {
                        Text("Save to: " + (targetPack?.name ?: "New pack “My creations”"))
                    }
                    DropdownMenu(packMenu, { packMenu = false }) {
                        DropdownMenuItem({ Text("New pack “My creations”") }, { targetPack = null; packMenu = false })
                        packs.forEach { p -> DropdownMenuItem({ Text("${p.name} (${p.count}/30)") }, { targetPack = p; packMenu = false }) }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                Button(enabled = preview != null && !saving && !cutoutBusy && (!textOnly || recipe.caption.isNotBlank()), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = save@{
                    val picture = subject
                    if (saving || picture == null) return@save // a second tap before the button greys out must not save twice
                    saving = true
                    val chosen = recipe
                    val pack = targetPack?.id
                    // The activity's scope and a step that can't be cancelled: leaving the screen never cuts the write short.
                    lifecycleScope.launch {
                        val saved = withContext(NonCancellable + Dispatchers.IO) { runCatching { save(picture, chosen, pack) } }
                        saving = false
                        val message = saved.getOrElse {
                            graph.events.record("create", "save failed: ${it.javaClass.simpleName}")
                            "Couldn't save the sticker. Try again."
                        }
                        Toast.makeText(this@CreateStickerActivity, message, Toast.LENGTH_LONG).show()
                        if (saved.isSuccess && message.startsWith("Saved")) finish()
                    }
                }) { Text(if (saving) "Saving…" else "Save sticker") }
            }
        }
    }

    private fun save(subject: Bitmap, recipe: CreateRecipe, packId: String?): String {
        val library = AppGraph.get(this).library
        val rendered = StickerComposer.render(subject, recipe)
        val bytes = try { StickerNormalizer.encodeStatic(rendered) } finally { rendered.recycle() } ?: return "Couldn't fit the sticker under 100 KB. Try another photo."
        val tags = recipe.caption.lowercase().split(Regex("\\W+")).filter { it.length > 1 }.joinToString(" ")
        val result = library.addSticker(bytes, Origin.CREATE, originRef = "Created", label = recipe.caption, tags = tags,
            dhash = StickerNormalizer.dhash(bytes))
        val id = when (result) {
            is AddResult.Added -> result.id
            is AddResult.Duplicate -> return "You already have this sticker"
            is AddResult.Rejected -> return result.reason
        }
        val target = packId ?: library.packs(includeAdult = KeyboardData.adultEnabled(this)).firstOrNull { it.origin == "CREATED" && it.kind == StickerKind.STATIC && it.count < 30 }?.id
            ?: library.createPack("My creations", StickerKind.STATIC, origin = "CREATED")
        library.addToPack(target, listOf(id))
        return "Saved to ${library.pack(target)?.name}"
    }

    /**
     * Ready-made looks, each drawn with the user's own photo and caption; a tap takes the look's style (and its sample
     * line while the caption is empty). The chosen look is outlined.
     */
    @Composable
    private fun LooksRow(previews: List<Bitmap>, recipe: CreateRecipe, onPick: (Look) -> Unit) {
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
                            previews.getOrNull(index)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().padding(4.dp)) }
                        }
                        Text(look.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    /** A label and a scrolling row of chips, one of them chosen. */
    @Composable
    private fun ChoiceRow(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEachIndexed { index, option -> FilterChip(index == selected, { onSelect(index) }, { Text(option) }) }
            }
        }
    }

    companion object {
        /** Emoji stamps for the chest, like Sticker.ly's "Emotion" templates. */
        private val STAMPS = listOf("", "💔", "🔥", "😂", "💀", "👉👈", "🙏", "❤️", "😭", "🤡")

        /** [CreateRecipe] as a plain list, so the caption, placement and look come back after process death. */
        private val RecipeSaver = listSaver<CreateRecipe, Any>(
            save = { listOf(it.caption, it.captionAtTop, it.captionScale, it.outline, it.zoom, it.offsetX, it.offsetY,
                it.captionStyle, it.backdrop, it.stamp, it.textOnly, it.frame.name) },
            restore = {
                CreateRecipe(it[0] as String, it[1] as Boolean, it[2] as Float, it[3] as Boolean, it[4] as Float,
                    it[5] as Float, it[6] as Float, it.getOrNull(7) as? Int ?: 0, it.getOrNull(8) as? Int ?: 0,
                    it.getOrNull(9) as? String ?: "", it.getOrNull(10) as? Boolean ?: false,
                    PhotoFrame.entries.firstOrNull { frame -> frame.name == it.getOrNull(11) } ?: PhotoFrame.NONE)
            },
        )

        private const val EXTRA_TEXT = "text_sticker"

        /** The creator with no photo: a text sticker. */
        fun startText(context: Context) {
            context.startActivity(Intent(context, CreateStickerActivity::class.java).putExtra(EXTRA_TEXT, true))
        }

        fun start(context: Context, image: Uri) {
            PickedMedia.keep(context, image)
            context.startActivity(Intent(context, CreateStickerActivity::class.java).setData(image)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
}
