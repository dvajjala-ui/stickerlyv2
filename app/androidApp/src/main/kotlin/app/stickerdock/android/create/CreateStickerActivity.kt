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
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.stickerdock.android.AppGraph
import app.stickerdock.android.keyboard.KeyboardData
import app.stickerdock.android.media.StickerNormalizer
import app.stickerdock.core.StickerKind
import app.stickerdock.core.StickerRules
import app.stickerdock.library.AddResult
import app.stickerdock.library.Origin
import app.stickerdock.ui.StickerDockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Photo → sticker: optional background removal, white outline, outlined caption, pinch/drag to place. */
class CreateStickerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After process death the system brings this activity back with the same intent, so the photo is still known.
        val uri = intent.data ?: run { finish(); return }
        setContent { StickerDockTheme { ThemedSystemBars(); CreateScreen(uri) } }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) intent.data?.let { PickedMedia.release(this, it) }
    }

    @Composable
    private fun CreateScreen(uri: Uri) {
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
        var recipe by rememberSaveable(stateSaver = RecipeSaver) { mutableStateOf(CreateRecipe()) }
        var preview by remember { mutableStateOf<Bitmap?>(null) }
        var saving by remember { mutableStateOf(false) }
        var leaveAsked by remember { mutableStateOf(false) }
        var packMenu by remember { mutableStateOf(false) }
        // 18+ packs only show when the 18+ setting is on (review A16).
        val packs = remember { graph.library.packs(includeAdult = KeyboardData.adultEnabled(this)).filter { it.kind == StickerKind.STATIC && it.count < StickerRules.MAX_PACK } }
        var targetPack by remember { mutableStateOf(packs.firstOrNull { it.origin == "CREATED" }) }

        LaunchedEffect(uri) {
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
                    Cutout.Result.ModelDownloading -> "Still setting up background removal — try again in a moment."
                    else -> "Couldn't find a subject in this photo — try another one."
                }
                graph.events.record("create", "cutout: ${outcome::class.simpleName}")
                Toast.makeText(this@CreateStickerActivity, message, Toast.LENGTH_LONG).show()
            }
        }
        val subject = if (useCutout) cutout ?: source else source
        val changed = recipe != CreateRecipe() || useCutout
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
            Column(Modifier.safeDrawingPadding()) {
                CreatorTopBar("Make a sticker", leave)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                recipe = recipe.copy(zoom = (recipe.zoom * zoom).coerceIn(0.5f, 3f),
                                    offsetX = (recipe.offsetX + pan.x / size.width).coerceIn(-0.5f, 0.5f),
                                    offsetY = (recipe.offsetY + pan.y / size.height).coerceIn(-0.5f, 0.5f))
                            }
                        }, contentAlignment = Alignment.Center) {
                        preview?.let { Image(it.asImageBitmap(), "Sticker preview", Modifier.fillMaxSize()) }
                            ?: Text("Loading…")
                    }
                    Text("Pinch to zoom, drag to move", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (cutoutBusy) "Removing background…" else "Remove background", Modifier.weight(1f))
                        Switch(useCutout, { useCutout = it }, enabled = !cutoutBusy && !saving && source != null)
                    }
                    if (useCutout && rawForeground != null && !cutoutBusy) {
                        OutlinedButton({ touchUp = true }, Modifier.fillMaxWidth()) { Text("Touch up cutout (erase / bring back)") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("White outline", Modifier.weight(1f))
                        Switch(recipe.outline, { recipe = recipe.copy(outline = it) })
                    }
                    OutlinedTextField(recipe.caption, { recipe = recipe.copy(caption = it.take(80)) }, Modifier.fillMaxWidth(),
                        label = { Text("Caption (Hinglish welcome)") }, singleLine = false, maxLines = 3)
                    if (recipe.caption.isNotBlank()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(recipe.captionAtTop, { recipe = recipe.copy(captionAtTop = true) }, { Text("Top") })
                            FilterChip(!recipe.captionAtTop, { recipe = recipe.copy(captionAtTop = false) }, { Text("Bottom") })
                            Slider(recipe.captionScale, { recipe = recipe.copy(captionScale = it) }, Modifier.weight(1f), valueRange = 0.6f..1.6f)
                        }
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
                    Button(enabled = preview != null && !saving && !cutoutBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), onClick = save@{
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
    }

    private fun save(subject: Bitmap, recipe: CreateRecipe, packId: String?): String {
        val library = AppGraph.get(this).library
        val rendered = StickerComposer.render(subject, recipe)
        val bytes = try { StickerNormalizer.encodeStatic(rendered) } finally { rendered.recycle() } ?: return "Couldn't fit under 100 KB"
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

    companion object {
        /** [CreateRecipe] as a plain list, so the caption and placement come back after process death. */
        private val RecipeSaver = listSaver<CreateRecipe, Any>(
            save = { listOf(it.caption, it.captionAtTop, it.captionScale, it.outline, it.zoom, it.offsetX, it.offsetY) },
            restore = {
                CreateRecipe(it[0] as String, it[1] as Boolean, it[2] as Float, it[3] as Boolean, it[4] as Float,
                    it[5] as Float, it[6] as Float)
            },
        )

        fun start(context: Context, image: Uri) {
            PickedMedia.keep(context, image)
            context.startActivity(Intent(context, CreateStickerActivity::class.java).setData(image)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
}
