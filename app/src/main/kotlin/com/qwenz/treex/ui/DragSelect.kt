package com.qwenz.treex.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Hold an item and slide: everything from it to the finger gets selected, or unselected
 * when the first one already was. The list scrolls by itself near its edges.
 *
 * [order] is every item on screen order, [hit] finds the item under a point,
 * [onActive] tells when such a drag begins and ends.
 */
@Composable
fun Modifier.dragSelect(
    state: LazyListState,
    enabled: Boolean,
    vibrate: Boolean,
    order: List<String>,
    selection: Set<String>,
    hit: (Offset, width: Int) -> String?,
    onSelect: (Set<String>) -> Unit,
    onActive: (Boolean) -> Unit,
): Modifier {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val items by rememberUpdatedState(order)
    val chosen by rememberUpdatedState(selection)
    val find by rememberUpdatedState(hit)
    val select by rememberUpdatedState(onSelect)
    val active by rememberUpdatedState(onActive)
    val buzz by rememberUpdatedState(vibrate)
    var speed by remember { mutableFloatStateOf(0f) }
    val drag = remember { Drag() }

    fun update() {
        val from = items.indexOf(drag.anchor)
        val to = find(drag.position, drag.width)?.let { items.indexOf(it) } ?: return
        if (from < 0 || to < 0) return
        val range = items.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
        val next = if (drag.removing) drag.base - range else drag.base + range
        if (next != chosen) select(next)
    }

    LaunchedEffect(speed != 0f) {
        while (speed != 0f) {
            withFrameNanos {}
            state.scrollBy(speed)
            update()
        }
    }

    if (!enabled) return this
    return pointerInput(Unit) {
        val top = with(density) { 140.dp.toPx() }
        val bottom = with(density) { 170.dp.toPx() }
        val step = with(density) { 9.dp.toPx() }
        awaitEachGesture {
            // Watched before the rows see it, so a held row does not also get a click.
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val moved = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed || change.isConsumed || event.changes.size > 1 ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) break
                }
                true
            }
            if (moved != null) return@awaitEachGesture
            val anchor = find(down.position, size.width) ?: return@awaitEachGesture
            drag.anchor = anchor
            drag.base = chosen
            drag.removing = anchor in chosen
            drag.position = down.position
            drag.width = size.width
            if (buzz) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            var travelled = false
            try {
                // Announced before the first selection, so nothing around reacts to it mid-gesture.
                active(true)
                select(if (drag.removing) drag.base - anchor else drag.base + anchor)
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                    drag.position = change.position
                    travelled = travelled || abs(change.position.y - down.position.y) > viewConfiguration.touchSlop * 2 ||
                        abs(change.position.x - down.position.x) > viewConfiguration.touchSlop * 2
                    // A press held near an edge without moving must not scroll.
                    speed = when {
                        !travelled -> 0f
                        change.position.y < top -> -step * ((top - change.position.y) / top).coerceAtMost(1f) * 2
                        change.position.y > size.height - bottom ->
                            step * ((change.position.y - size.height + bottom) / bottom).coerceAtMost(1f) * 2
                        else -> 0f
                    }
                    if (travelled) update()
                }
            } finally {
                speed = 0f
                active(false)
            }
        }
    }
}

private class Drag {
    var anchor = ""
    var base = emptySet<String>()
    var removing = false
    var position = Offset.Zero
    var width = 0
}

/** The key and left-to-right position of the list item under [y]. */
fun LazyListState.keyAt(y: Float): Any? {
    val info = layoutInfo
    val inside = y + info.viewportStartOffset
    return info.visibleItemsInfo.firstOrNull { inside >= it.offset && inside < it.offset + it.size }?.key
}
