package app.stickerdock.android.create

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** One press-drag-release of the brush, as bitmap-space stamp centres. */
private class Stroke(val erase: Boolean, val dots: MutableList<BrushMath.Dot>, val radiusPx: Float)

/**
 * Erase/restore touch-up over the automatic cutout. [foreground] is the subject at [source]'s size (transparent
 * where the cutout removed pixels); erasing clears pixels, restoring paints them back from [source]. The result
 * is a new subject bitmap (same size as [source]); [onDone] gets it, [onCancel] keeps the original cutout.
 * All geometry is [BrushMath] (unit-tested); this composable only paints and lays out the controls.
 */
@Composable
fun TouchUpEditor(source: Bitmap, foreground: Bitmap, onDone: (Bitmap) -> Unit, onCancel: () -> Unit) {
    val maxSide = max(source.width, source.height)
    var erase by remember { mutableStateOf(true) }
    var brush by remember { mutableStateOf(0.4f) }
    var strokes by remember { mutableStateOf<List<Stroke>>(emptyList()) }
    var current by remember { mutableStateOf<Stroke?>(null) }
    // [base] holds the original cutout plus any strokes flushed past the undo limit (baked in permanently so
    // bounding the undo depth never discards committed paint). [work] is [base] + the still-undoable [strokes],
    // painted incrementally during a drag; `revision` forces the Canvas to re-read it.
    val base = remember { foreground.copy(Bitmap.Config.ARGB_8888, true) }
    val work = remember { foreground.copy(Bitmap.Config.ARGB_8888, true) }
    var revision by remember { mutableIntStateOf(0) }

    fun rerender() {
        val canvas = Canvas(work)
        canvas.drawColor(0, PorterDuff.Mode.CLEAR)
        canvas.drawBitmap(base, 0f, 0f, null)
        strokes.forEach { applyStroke(work, source, it) }
        revision++
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Touch up the cutout", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("Rub over any bit the cutout got wrong. Erase removes it; bring back paints the photo back in.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(20.dp))) {
                var last by remember { mutableStateOf<BrushMath.Dot?>(null) }
                ComposeCanvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { pos ->
                            val fit = BrushMath.fit(source.width, source.height, size.width.toFloat(), size.height.toFloat())
                            val dot = BrushMath.toBitmap(pos.x, pos.y, fit, source.width, source.height)
                            if (dot != null) {
                                val stroke = Stroke(erase, mutableListOf(dot), BrushMath.radiusPx(brush, maxSide))
                                current = stroke
                                stamp(work, source, stroke.erase, dot, stroke.radiusPx)
                                last = dot
                                revision++
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val stroke = current
                            val fit = BrushMath.fit(source.width, source.height, size.width.toFloat(), size.height.toFloat())
                            val dot = if (stroke != null) BrushMath.toBitmap(change.position.x, change.position.y, fit, source.width, source.height) else null
                            if (stroke != null && dot != null) {
                                val from = last ?: dot
                                BrushMath.stamps(from, dot, stroke.radiusPx).forEach {
                                    stroke.dots += it
                                    stamp(work, source, stroke.erase, it, stroke.radiusPx)
                                }
                                last = dot
                                revision++
                            }
                        },
                        onDragEnd = {
                            current?.let { stroke ->
                                val advanced = BrushMath.advance(strokes, stroke)
                                // Bake the stroke that fell past the undo limit into [base] so it is never lost;
                                // [work] already shows it, so this keeps a later rerender identical.
                                advanced.flushed?.let { applyStroke(base, source, it) }
                                strokes = advanced.history
                            }
                            current = null; last = null
                        },
                        onDragCancel = { current = null; last = null; rerender() },
                    )
                }) {
                    revision // re-read to invalidate when the bitmap changes
                    drawCheckerboard()
                    val fit = BrushMath.fit(source.width, source.height, size.width, size.height)
                    drawImage(
                        image = work.asImageBitmap(),
                        srcOffset = IntOffset.Zero, srcSize = IntSize(work.width, work.height),
                        dstOffset = IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
                        dstSize = IntSize((source.width * fit.scale).roundToInt(), (source.height * fit.scale).roundToInt()),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(erase, { erase = true }, { Text("Erase") })
                FilterChip(!erase, { erase = false }, { Text("Bring back") })
            }
            Text("Brush size", style = MaterialTheme.typography.bodySmall)
            Slider(brush, { brush = it }, valueRange = 0f..1f)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = strokes.isNotEmpty(), onClick = { strokes = BrushMath.undo(strokes); rerender() }) { Text("Undo") }
                OutlinedButton(enabled = strokes.isNotEmpty(), onClick = { strokes = emptyList(); rerender() }) { Text("Reset") }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
                Button(onClick = { onDone(work) }, modifier = Modifier.weight(1f)) { Text("Done") }
            }
        }
    }
}

/** A grey checkerboard so erased (transparent) areas of the sticker are obvious. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCheckerboard(cell: Float = 28f) {
    val light = Color(0xFFECEBE6)
    val dark = Color(0xFFD8D6CF)
    drawRect(light)
    var y = 0f; var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(dark, topLeft = Offset(x, y), size = androidx.compose.ui.geometry.Size(cell, cell))
            x += 2 * cell
        }
        y += cell; row++
    }
}

private fun applyStroke(work: Bitmap, source: Bitmap, stroke: Stroke) {
    stroke.dots.forEach { stamp(work, source, stroke.erase, it, stroke.radiusPx) }
}

/** Paints one brush stamp: clears to transparent (erase) or paints the photo back in a circle (restore). */
private fun stamp(work: Bitmap, source: Bitmap, erase: Boolean, dot: BrushMath.Dot, radius: Float) {
    val canvas = Canvas(work)
    if (erase) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        canvas.drawCircle(dot.x, dot.y, radius, paint)
    } else {
        canvas.save()
        canvas.clipPath(Path().apply { addCircle(dot.x, dot.y, radius, Path.Direction.CW) })
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
    }
}
