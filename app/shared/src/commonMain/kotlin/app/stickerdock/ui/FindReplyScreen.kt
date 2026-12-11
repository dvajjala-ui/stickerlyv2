package app.stickerdock.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.stickerdock.core.ReplyIntent
import app.stickerdock.core.ReplyTone
import app.stickerdock.host.ReplyScreenshot
import app.stickerdock.host.ReplyShare
import app.stickerdock.library.StickerFilter
import app.stickerdock.library.StickerItem
import app.stickerdock.resources.Res
import app.stickerdock.resources.reply_playful
import app.stickerdock.resources.reply_surprised
import app.stickerdock.resources.reply_warm
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

private const val EXAMPLE_MESSAGE = "Can we move the call to tomorrow?"

@Composable
internal fun FindReplyScreen(
    app: AppModel,
    onBack: () -> Unit,
    onBrowse: () -> Unit,
    sharedInput: ReplyShare? = null,
    onSharedInputHandled: () -> Unit = {},
) {
    var tone by rememberSaveable { mutableStateOf(ReplyTone.PLAYFUL) }
    // Chat text stays in this screen's composition and is excluded from Android saved state.
    var excerpt by remember { mutableStateOf("") }
    var lines by remember { mutableStateOf(emptyList<String>()) }
    var confirmed by remember { mutableStateOf(false) }
    var readingPickedScreenshot by remember { mutableStateOf(false) }
    val reading = readingPickedScreenshot || sharedInput is ReplyShare.Screenshot
    var notice by remember { mutableStateOf<String?>(null) }
    var pickerJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    val snackbar = remember { SnackbarHostState() }
    val intent = if (confirmed) ReplyIntent.detect(excerpt) else null
    val draft = intent?.draft(tone)
    val colors = MaterialTheme.colorScheme

    fun applyScreenshot(result: ReplyScreenshot?) {
        when (result) {
            is ReplyScreenshot.Lines -> {
                lines = result.values
                excerpt = ""
                confirmed = false
            }
            ReplyScreenshot.ModelUnavailable ->
                notice = "Can't read the text right now. Try again later, or paste the message instead."
            ReplyScreenshot.Unreadable ->
                notice = "Couldn’t read that image. Try another screenshot or paste a message."
            null -> Unit
        }
    }

    LaunchedEffect(sharedInput) {
        if (sharedInput == null) return@LaunchedEffect
        try {
            pickerJob?.cancelAndJoin()
            focus.clearFocus()
            excerpt = ""
            lines = emptyList()
            confirmed = false
            notice = null
            when (sharedInput) {
                is ReplyShare.Text -> excerpt = sharedInput.value.take(ReplyShare.MESSAGE_LIMIT)
                is ReplyShare.Screenshot -> applyScreenshot(app.host.readSharedReplyScreenshot(sharedInput.source))
            }
        } finally {
            onSharedInputHandled()
        }
    }

    Scaffold(
        topBar = { PaperAppBar("Find a reply", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        Box(Modifier.padding(inner).consumeWindowInsets(inner).imePadding().fillMaxSize(),
            contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = ScreenWidth).fillMaxWidth().verticalScroll(rememberScrollState()).padding(Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.lg),
            ) {
                Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
                    Column(Modifier.fillMaxWidth().padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        Text("Reply to a message", style = MaterialTheme.typography.titleLarge)
                        Text("Paste a message and we'll suggest stickers. It stays on your phone.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(excerpt, {
                            excerpt = it.take(ReplyShare.MESSAGE_LIMIT)
                            confirmed = false
                        }, Modifier.fillMaxWidth(), enabled = !reading, shape = MaterialTheme.shapes.medium,
                            label = { Text("Paste a message") }, minLines = 2, maxLines = 4)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (app.host.canReadReplyScreenshot) OutlinedButton(
                                enabled = !reading,
                                onClick = {
                                    focus.clearFocus()
                                    readingPickedScreenshot = true
                                    notice = null
                                    pickerJob = scope.launch {
                                        try {
                                            applyScreenshot(app.host.readReplyScreenshot())
                                        } finally {
                                            readingPickedScreenshot = false
                                        }
                                    }
                                },
                            ) { Text(if (reading) "Reading screenshot…" else "Choose screenshot") }
                            if (excerpt.isBlank() && lines.isEmpty()) TextButton(
                                onClick = { excerpt = EXAMPLE_MESSAGE; notice = null }, enabled = !reading,
                            ) { Text("Try an example") }
                            if (excerpt.isNotEmpty() || lines.isNotEmpty()) TextButton(
                                onClick = { excerpt = ""; lines = emptyList(); confirmed = false; notice = null },
                                enabled = !reading,
                            ) { Text("Clear message") }
                        }
                        notice?.let { Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                        if (lines.isNotEmpty()) {
                            Text("Choose a line to review and edit", style = MaterialTheme.typography.labelLarge)
                            lines.forEach { line ->
                                TextButton(onClick = { excerpt = line; lines = emptyList(); confirmed = false }) {
                                    Text(line, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (excerpt.isNotBlank() && !confirmed) {
                            Button(
                                onClick = { focus.clearFocus(); lines = emptyList(); confirmed = true },
                                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp), enabled = !reading,
                            ) { Text("Find stickers") }
                        }
                    }
                }
                ReplyTonePicker(tone, app.reduceMotion) { tone = it }
                if (confirmed && intent == null) {
                    Text("No specific match for this message. Try a tone.",
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                key(tone, intent, confirmed) {
                    ReplyStickerSuggestions(app, tone, intent, onBrowse, onBrowseTone = { confirmed = false })
                }
                if (draft != null) {
                    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerLow) {
                        Column(Modifier.fillMaxWidth().padding(Spacing.md)) {
                            Text(draft, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(draft))
                                scope.notify(snackbar, "Reply copied")
                            }) { Text("Copy reply") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyTonePicker(tone: ReplyTone, reduceMotion: Boolean, onSelect: (ReplyTone) -> Unit) {
    val artwork = when (tone) {
        ReplyTone.PLAYFUL -> Res.drawable.reply_playful
        ReplyTone.WARM -> Res.drawable.reply_warm
        ReplyTone.SURPRISED -> Res.drawable.reply_surprised
    }
    val settle = remember { Animatable(1f) }
    var previous by remember { mutableStateOf(tone) }
    LaunchedEffect(tone, reduceMotion) {
        val changed = previous != tone
        previous = tone
        if (changed && !reduceMotion) {
            settle.snapTo(0f)
            settle.animateTo(1f, tween(210))
        } else {
            settle.snapTo(1f)
        }
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
        Column(Modifier.fillMaxWidth().padding(Spacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Image(painterResource(artwork), null, Modifier.size(44.dp).graphicsLayer {
                    val lift = if (reduceMotion) 0f else 1f - settle.value
                    rotationZ = -11f * lift
                    translationY = -5.dp.toPx() * lift
                })
                Text("Pick the tone", style = MaterialTheme.typography.titleLarge)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                ReplyTone.entries.forEach { option ->
                    FilterChip(tone == option, { onSelect(option) }, { Text(option.title) }, Modifier.sizeIn(minHeight = 48.dp))
                }
            }
        }
    }
}

@Composable
private fun ReplyStickerSuggestions(
    app: AppModel,
    tone: ReplyTone,
    intent: ReplyIntent?,
    onBrowse: () -> Unit,
    onBrowseTone: () -> Unit,
) {
    val suggestions: List<StickerItem>? by remember(app.library, tone, intent) {
        val intentWords = intent?.stickerWords.orEmpty()
        val words = (intentWords + tone.keywords).distinct()
        // Exact words only: a near-miss ("call" for "calm") is a wrong suggestion here, not a forgiven typo.
        combine(words.map { app.library.stickersFlow(StickerFilter(query = it, limit = 8, typos = false)) }) { matches ->
            val byWord = matches.map { stickers -> stickers.map { it.id }.toSet() }
            val candidates = matches.take(if (intent == null) matches.size else intentWords.size)
            candidates.flatten().distinctBy { it.id }.sortedByDescending { sticker ->
                byWord.indices.sumOf { index ->
                    if (sticker.id !in byWord[index]) 0 else if (words[index] in intentWords) 4 else 2
                } + if (sticker.favorite) 1 else 0
            }.take(if (intent == null) 9 else 3)
        }
    }.collectAsState(initial = null)
    Text(if (intent != null) "Suggested stickers" else "${tone.title} stickers",
        style = MaterialTheme.typography.titleMedium)
    val stickers = suggestions
    when {
        stickers == null -> Text("Looking in My stickers…", color = MaterialTheme.colorScheme.onSurfaceVariant)
        stickers.isEmpty() -> {
            if (intent == null) {
                Text("No ${tone.title.lowercase()} stickers in your library yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onBrowse) { Text(if (app.discover.configured) "Browse Discover" else "Open My stickers") }
            } else {
                Text("No close matches in My stickers yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onBrowseTone) { Text("Browse by tone") }
            }
        }
        else -> QuickStickerGrid(app, stickers)
    }
}
