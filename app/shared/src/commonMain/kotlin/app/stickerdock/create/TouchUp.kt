package app.stickerdock.create

import androidx.compose.foundation.Canvas as DrawArea
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** One press-drag-release of the brush, as picture-space stamp centres. */
private class BrushStroke(val erase: Boolean, val dots: MutableList<BrushMath.Dot>, val radius: Float)

/**
 * Erase and bring back over the automatic cut-out. [foreground] is the subject at [source]'s size (clear where the
 * background was removed); erasing clears pixels, bringing back paints them from [source]. [onDone] gets a new picture
 * of the same size, [onCancel] keeps the original. The geometry is [BrushMath]'s.
 */
@Composable
internal fun TouchUpEditor(source: ImageBitmap, foreground: ImageBitmap, onDone: (ImageBitmap) -> Unit, onCancel: () -> Unit) {
    val maxSide = max(source.width, source.height)
    var erase by remember { mutableStateOf(true) }
    var brush by remember { mutableStateOf(0.4f) }
    var strokes by remember { mutableStateOf<List<BrushStroke>>(emptyList()) }
    var current by remember { mutableStateOf<BrushStroke?>(null) }
    var leaving by remember { mutableStateOf(false) }
    // [base] holds the cut-out plus strokes past the undo limit; [work] is [base] plus the strokes that can still be
    // undone, painted as the finger moves. Neither is Compose state, so [revision] says when to draw again.
    val base = remember { StickerMaking.copy(foreground) }
    val work = remember { StickerMaking.copy(foreground) }
    var revision by remember { mutableIntStateOf(0) }

    fun repaint() {
        val all = IntSize(work.width, work.height)
        Canvas(work).drawImageRect(base, IntOffset.Zero, all, IntOffset.Zero, all, Paint().apply { blendMode = BlendMode.Src })
        strokes.forEach { replay(work, source, it) }
        revision++
    }

    Surface(Modifier.fillMaxSize()) {
        // The picture stays put (a scroll would fight the brush); only the controls under it scroll.
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Touch up the cutout", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Rub over any bit the cutout got wrong. Erase removes it. Bring back paints the photo back in.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.previewSquare()) {
                var last by remember { mutableStateOf<BrushMath.Dot?>(null) }
                DrawArea(Modifier.fillMaxSize().semantics { contentDescription = "Cutout. Drag to paint." }.pointerInput(Unit) {
                    fun dotAt(p: Offset): BrushMath.Dot? {
                        val fit = BrushMath.fit(source.width, source.height, size.width.toFloat(), size.height.toFloat())
                        return BrushMath.toBitmap(p.x, p.y, fit, source.width, source.height)
                    }
                    detectDragGestures(
                        onDragStart = { at ->
                            dotAt(at)?.let { dot ->
                                val stroke = BrushStroke(erase, mutableListOf(dot), BrushMath.radiusPx(brush, maxSide))
                                current = stroke
                                stamp(work, source, stroke.erase, dot, stroke.radius)
                                last = dot
                                revision++
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val stroke = current
                            val dot = if (stroke != null) dotAt(change.position) else null
                            if (stroke != null && dot != null) {
                                BrushMath.stamps(last ?: dot, dot, stroke.radius).forEach {
                                    stroke.dots += it
                                    stamp(work, source, stroke.erase, it, stroke.radius)
                                }
                                last = dot
                                revision++
                            }
                        },
                        onDragEnd = {
                            current?.let { stroke ->
                                val advanced = BrushMath.advance(strokes, stroke)
                                advanced.flushed?.let { replay(base, source, it) } // past the undo limit: kept for good
                                strokes = advanced.history
                            }
                            current = null; last = null
                        },
                        onDragCancel = { current = null; last = null; repaint() },
                    )
                }) {
                    revision // read, so a changed picture is drawn again
                    drawCheckerboard()
                    val fit = BrushMath.fit(source.width, source.height, size.width, size.height)
                    drawImage(work, IntOffset.Zero, IntSize(work.width, work.height), IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
                        IntSize((source.width * fit.scale).roundToInt(), (source.height * fit.scale).roundToInt()),
                        filterQuality = FilterQuality.Medium)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(erase, { erase = true }, { Text("Erase") })
                    FilterChip(!erase, { erase = false }, { Text("Bring back") })
                }
                Text("Brush size", style = MaterialTheme.typography.bodySmall)
                Slider(brush, { brush = it }, Modifier.semantics { contentDescription = "Brush size" }, valueRange = 0f..1f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ strokes = BrushMath.undo(strokes); repaint() }, enabled = strokes.isNotEmpty()) { Text("Undo") }
                    OutlinedButton({ strokes = emptyList(); repaint() }, enabled = strokes.isNotEmpty()) { Text("Undo all") }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onCancel, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !leaving) { Text("Cancel") }
                Button({ leaving = true; onDone(work) }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !leaving) { Text("Done") }
            }
        }
    }
}

/** A grey checkerboard, so clear areas of the sticker are obvious. */
private fun DrawScope.drawCheckerboard(cell: Float = 28f) {
    drawRect(Color(0xFFECEBE6))
    var y = 0f; var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(Color(0xFFD8D6CF), Offset(x, y), Size(cell, cell))
            x += 2 * cell
        }
        y += cell; row++
    }
}

private fun replay(target: ImageBitmap, source: ImageBitmap, stroke: BrushStroke) =
    stroke.dots.forEach { stamp(target, source, stroke.erase, it, stroke.radius) }

/** One brush stamp: clears a circle (erase) or paints the photo back into it. */
internal fun stamp(target: ImageBitmap, source: ImageBitmap, erase: Boolean, dot: BrushMath.Dot, radius: Float) {
    val canvas = Canvas(target)
    if (erase) {
        canvas.drawCircle(Offset(dot.x, dot.y), radius, Paint().apply { isAntiAlias = true; blendMode = BlendMode.Clear })
    } else {
        val whole = IntSize(source.width, source.height)
        canvas.save()
        canvas.clipPath(Path().apply { addOval(Rect(Offset(dot.x, dot.y), radius)) })
        canvas.drawImageRect(source, IntOffset.Zero, whole, IntOffset.Zero, whole, Paint())
        canvas.restore()
    }
}
