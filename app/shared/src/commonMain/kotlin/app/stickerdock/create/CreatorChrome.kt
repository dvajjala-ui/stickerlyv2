package app.stickerdock.create

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.stickerdock.ui.isLowAndWide
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Drawing, measuring and encoding away from the screen, one job at a time: the text measurer isn't made for more. */
internal val StickerWork: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)

/** What the creators say when something can't be done. */
internal object CreateText {
    const val NO_ENCODER = "Stickers can't be made on this iPhone right now. Restart StickerDock and try again."
    const val TOO_BIG = "This sticker won't fit under 100 KB. Try a simpler photo or no backdrop."
    const val NO_SUBJECT = "Couldn't find a subject in this photo. Try another one."
    const val TOO_HEAVY = "This part is too busy to shrink. Try a shorter section."
    const val NO_MOTION = "Pick a part of the video where something moves."
    const val CANT_OPEN_CLIP = "This video couldn't be opened. Try another one."
    const val FAILED = "Couldn't make the sticker. Try again."
}

/** Measures words for the on-screen preview, in canvas pixels like the saved sticker. */
@Composable
internal fun rememberCanvasMeasurer(): TextMeasurer {
    val fonts = LocalFontFamilyResolver.current
    return remember(fonts) { TextMeasurer(fonts, StickerPainter.DENSITY, LayoutDirection.Ltr) }
}

/** The square picture area: as wide as the screen, or a size that leaves room for the controls when it lies on its side. */
@Composable
internal fun Modifier.previewSquare(): Modifier =
    (if (isLowAndWide()) height(220.dp) else fillMaxWidth()).aspectRatio(1f).clip(RoundedCornerShape(20.dp))

/** Back arrow (48 dp) and the screen's title. */
@Composable
internal fun CreatorTopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** "Leave without saving?" or, while a sticker is being made, whether to stop making it. */
@Composable
internal fun LeaveDialog(stopping: Boolean, onStay: () -> Unit, onLeave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onStay,
        title = { Text(if (stopping) "Stop making this sticker?" else "Leave without saving?") },
        text = { Text(if (stopping) "It isn't saved yet. If you leave now it won't be kept." else "Your sticker won't be kept.") },
        confirmButton = { TextButton(onLeave) { Text(if (stopping) "Stop and leave" else "Discard") } },
        dismissButton = { TextButton(onStay) { Text(if (stopping) "Keep going" else "Keep editing") } },
    )
}

@Composable
internal fun OpeningScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** The picked photo or video can't be used: why, and the way out. */
@Composable
internal fun CantOpenScreen(message: String, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Button(onClose, Modifier.heightIn(min = 48.dp)) { Text("Go back") }
    }
}

/** A problem said in place, read out by VoiceOver when it appears. */
@Composable
internal fun Problem(text: String) {
    Surface(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.errorContainer, contentColor = MaterialTheme.colorScheme.onErrorContainer) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** A label and a scrolling row of chips, one of them chosen. */
@Composable
internal fun ChoiceRow(label: String, options: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEachIndexed { index, option -> FilterChip(index == selected, { onSelect(index) }, { Text(option) }, enabled = enabled) }
        }
    }
}
