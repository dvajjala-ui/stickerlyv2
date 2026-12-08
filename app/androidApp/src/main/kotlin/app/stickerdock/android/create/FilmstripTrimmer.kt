package app.stickerdock.android.create

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.stickerdock.android.media.TrimMath
import app.stickerdock.android.media.TrimMath.Grab

/** Height of the filmstrip's frames. */
private val STRIP_HEIGHT = 56.dp

/** Each handle answers touches from 32 dp outside its edge of the window to 16 dp inside it: 48 dp in all. */
private val HANDLE_OUTER = 32.dp
private val HANDLE_INNER = 16.dp

/** The drawn handle: a 16 dp bar just outside the window's edge. */
private val HANDLE_WIDTH = 16.dp

/** How many frames the filmstrip shows on this screen (8–10), given the creator's 16 dp side padding. */
@Composable
fun rememberStripFrames(): Int {
    val screen = LocalConfiguration.current.screenWidthDp
    return remember(screen) {
        TrimMath.stripFrames((screen - 2 * 16 - 2 * HANDLE_OUTER.value).coerceAtLeast(0f), STRIP_HEIGHT.value)
    }
}

/**
 * The clip as a strip of [frames] with a draggable window over the part that becomes the sticker. Drag a handle to
 * change where the window starts or ends, or the window itself to move it; [onChange] gets the new window and what
 * was grabbed, [onRelease] fires when the finger lifts. All the rules (0.5–5 s, clamping, snapping, which handle a
 * touch means) are [TrimMath]'s and unit-tested there; this only draws and forwards touches. The strip is inset by
 * the handles' outer reach so a handle at either end of the clip stays fully on screen and grabbable.
 */
@Composable
fun FilmstripTrimmer(
    durationMs: Long,
    window: TrimMath.Window,
    frames: List<Bitmap?>,
    enabled: Boolean,
    onChange: (TrimMath.Window, Grab) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val insetPx = with(density) { HANDLE_OUTER.toPx() }
    val innerPx = with(density) { HANDLE_INNER.toPx() }
    val handlePx = with(density) { HANDLE_WIDTH.toPx() }
    val framePx = with(density) { 3.dp.toPx() }
    val current by rememberUpdatedState(window)
    val changed by rememberUpdatedState(onChange)
    val released by rememberUpdatedState(onRelease)
    val adjustable = enabled && TrimMath.adjustable(durationMs)
    val accent = MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 1f else 0.4f)
    val grip = MaterialTheme.colorScheme.onPrimary
    val dim = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)

    Box(modifier.fillMaxWidth().height(STRIP_HEIGHT + 8.dp)
        .semantics { contentDescription = "Part of the clip used: ${TrimMath.readout(window)}" }
        .pointerInput(durationMs, adjustable) {
            if (!adjustable) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown()
                val strip = size.width - 2 * insetPx
                val startX = insetPx + TrimMath.pxAt(current.startMs, strip, durationMs)
                val endX = insetPx + TrimMath.pxAt(current.endMs, strip, durationMs)
                val grab = TrimMath.grabAt(down.position.x, startX, endX, insetPx, innerPx)
                if (grab == Grab.NONE) return@awaitEachGesture
                down.consume()
                // Keep the finger's distance from the edge it took hold of, so the edge doesn't jump under it.
                val anchor = down.position.x - if (grab == Grab.END) endX else startX
                drag(down.id) { change ->
                    val ms = TrimMath.msAt(change.position.x - anchor - insetPx, strip, durationMs)
                    val next = when (grab) {
                        Grab.START -> TrimMath.dragStart(current, ms, durationMs)
                        Grab.END -> TrimMath.dragEnd(current, ms, durationMs)
                        else -> TrimMath.moveTo(current, ms, durationMs)
                    }
                    if (next != current) changed(next, grab)
                    change.consume()
                }
                released()
            }
        }, contentAlignment = Alignment.Center) {
        Row(Modifier.padding(horizontal = HANDLE_OUTER).fillMaxWidth().height(STRIP_HEIGHT).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            frames.forEach { frame ->
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (frame != null) Image(remember(frame) { frame.asImageBitmap() }, null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop)
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val strip = size.width - 2 * insetPx
            val top = (size.height - STRIP_HEIGHT.toPx()) / 2f
            val height = STRIP_HEIGHT.toPx()
            val startX = insetPx + TrimMath.pxAt(window.startMs, strip, durationMs)
            val endX = insetPx + TrimMath.pxAt(window.endMs, strip, durationMs)
            // Wash out what is left out, frame what is kept.
            drawRect(dim, Offset(insetPx, top), Size(startX - insetPx, height))
            drawRect(dim, Offset(endX, top), Size(insetPx + strip - endX, height))
            drawRect(accent, Offset(startX, top), Size(endX - startX, framePx))
            drawRect(accent, Offset(startX, top + height - framePx), Size(endX - startX, framePx))
            if (TrimMath.adjustable(durationMs)) {
                val radius = CornerRadius(handlePx / 2f)
                for (x in floatArrayOf(startX - handlePx, endX)) {
                    drawRoundRect(accent, Offset(x, top), Size(handlePx, height), radius)
                    drawRoundRect(grip, Offset(x + handlePx / 2f - 1.dp.toPx(), top + height / 2f - 8.dp.toPx()),
                        Size(2.dp.toPx(), 16.dp.toPx()), CornerRadius(1.dp.toPx()))
                }
            } else {
                // Nothing to trim (a clip of half a second or less): close the frame, no handles.
                drawRect(accent, Offset(startX, top), Size(framePx, height))
                drawRect(accent, Offset(endX - framePx, top), Size(framePx, height))
            }
        }
    }
}

/**
 * The time readout ("0.8–2.8 s · 2.0 s") and fine-adjust buttons that move the start or the end by 0.1 s. The
 * buttons make a long clip aimable (on a one-minute clip a finger's width is several seconds) and give people who
 * can't drag a way to trim.
 */
@Composable
fun TrimReadout(durationMs: Long, window: TrimMath.Window, enabled: Boolean, onChange: (TrimMath.Window, Grab) -> Unit) {
    val adjustable = enabled && TrimMath.adjustable(durationMs)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(TrimMath.readout(window), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (TrimMath.adjustable(durationMs)) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Nudges("Start", Grab.START, durationMs, window, adjustable, onChange)
            Spacer(Modifier.weight(1f))
            Nudges("End", Grab.END, durationMs, window, adjustable, onChange)
        }
    }
}

@Composable
private fun Nudges(label: String, edge: Grab, durationMs: Long, window: TrimMath.Window, enabled: Boolean,
                   onChange: (TrimMath.Window, Grab) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for ((sign, delta, spoken) in listOf(Triple("−", -TrimMath.SNAP_MS, "earlier"), Triple("+", TrimMath.SNAP_MS, "later"))) {
            OutlinedIconButton({ onChange(TrimMath.nudge(window, edge, delta, durationMs), edge) }, Modifier.size(48.dp), enabled = enabled) {
                Text(sign, Modifier.clearAndSetSemantics { contentDescription = "$label 0.1 seconds $spoken" },
                    style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
