package app.stickerdock.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Picking many stickers like the phone's Gallery (owner, 9 Dec): while selecting, press and hold a sticker, then drag
 * across the grid to pick every sticker between where you started and where your finger is. Dragging back gives
 * them up again; what was picked before the drag stays picked. Near the top or bottom edge the grid scrolls.
 */
object DragSelect {
    /** [before] plus every id from [anchor] to [current] (either order) in [ids]. */
    fun run(ids: List<String>, before: Set<String>, anchor: Int, current: Int): Set<String> {
        if (ids.isEmpty()) return before
        val from = minOf(anchor, current).coerceIn(0, ids.lastIndex)
        val to = maxOf(anchor, current).coerceIn(0, ids.lastIndex)
        return before + ids.subList(from, to + 1)
    }

    /** Scroll speed in pixels per frame for a finger at [y] in a list [height] tall: faster the deeper into an edge. */
    fun edgeSpeed(y: Float, height: Float, edge: Float, max: Float): Float = when {
        edge <= 0f -> 0f
        y > height - edge -> max * ((y - (height - edge)) / edge).coerceIn(0f, 1f)
        y < edge -> -max * ((edge - y) / edge).coerceIn(0f, 1f)
        else -> 0f
    }
}

/** The grid item under [point] (in the grid's own coordinates), or null between items. */
internal fun LazyGridState.indexAt(point: Offset): Int? = layoutInfo.visibleItemsInfo.firstOrNull { item ->
    point.x >= item.offset.x && point.x < item.offset.x + item.size.width &&
        point.y >= item.offset.y && point.y < item.offset.y + item.size.height
}?.index

/**
 * Drag-to-select for a grid whose items are exactly [ids], in order. Put it on the LazyVerticalGrid only while
 * selecting: outside selection a long press belongs to the sticker (it shares). The drag ending with the finger's lift
 * consumes that lift, so the tile under the finger doesn't also count it as a tap.
 */
@Composable
internal fun Modifier.dragToSelect(
    state: LazyGridState,
    ids: List<String>,
    selection: Set<String>,
    onSelection: (Set<String>) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val currentIds by rememberUpdatedState(ids)
    val currentSelection by rememberUpdatedState(selection)
    val currentOnSelection by rememberUpdatedState(onSelection)
    var speed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(speed) {
        if (speed != 0f) while (isActive) { state.scrollBy(speed); delay(16) }
    }
    return pointerInput(state) {
        var anchor: Int? = null
        var last: Int? = null
        var before = emptySet<String>()
        val edge = 72.dp.toPx()
        val max = 18.dp.toPx()
        detectDragGesturesAfterLongPress(
            onDragStart = { offset ->
                val index = state.indexAt(offset)
                if (index != null && index in currentIds.indices) {
                    anchor = index; last = index; before = currentSelection
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    currentOnSelection(DragSelect.run(currentIds, before, index, index))
                }
            },
            onDragEnd = { anchor = null; speed = 0f },
            onDragCancel = { anchor = null; speed = 0f },
            onDrag = { change, _ ->
                val start = anchor
                if (start != null) {
                    speed = DragSelect.edgeSpeed(change.position.y, size.height.toFloat(), edge, max)
                    val index = state.indexAt(change.position)
                    if (index != null && index != last && index in currentIds.indices) {
                        last = index
                        currentOnSelection(DragSelect.run(currentIds, before, start, index))
                    }
                }
            },
        )
    }
}
