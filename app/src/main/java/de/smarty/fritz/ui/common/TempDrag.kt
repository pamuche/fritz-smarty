package de.smarty.fritz.ui.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Target
import kotlin.math.abs

/**
 * One gesture handler for tap *and* vertical drag, so the two never fight:
 * - movement below touch slop → [onTap]
 * - vertical movement beyond slop → drag: up = warmer, down = colder, one 0.5 °C step per [stepDp];
 *   live values via [onChange] (haptic tick per step), final value via [onCommit].
 * - mostly horizontal movement → ignored (lets the list scroll).
 */
fun Modifier.temperatureDrag(
    current: Target,
    enabled: Boolean,
    stepDp: Dp = 18.dp,
    onTap: () -> Unit = {},
    onDragging: (Boolean) -> Unit = {},
    onChange: (Target) -> Unit,
    onCommit: (Target) -> Unit,
): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    val stepPx = with(LocalDensity.current) { stepDp.toPx() }
    val latest by rememberUpdatedState(current)
    val tap by rememberUpdatedState(onTap)
    val dragging by rememberUpdatedState(onDragging)
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    val isEnabled by rememberUpdatedState(enabled)

    pointerInput(stepPx) {
        val slop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val start = latest
            var value = start
            var dx = 0f
            var dy = 0f
            var dragMode = false
            while (true) {
                val event = awaitPointerEvent()
                val p = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!p.pressed) {
                    if (dragMode) {
                        dragging(false)
                        if (value != start) commit(value)
                    } else if (abs(dx) < slop && abs(dy) < slop) {
                        p.consume(); tap()
                    }
                    break
                }
                val d = p.positionChange()
                dx += d.x; dy += d.y
                if (!dragMode) {
                    if (abs(dx) > slop && abs(dx) > abs(dy)) break // horizontal: not ours
                    if (isEnabled && abs(dy) > slop) { dragMode = true; dragging(true) }
                }
                if (dragMode) {
                    p.consume()
                    val next = start.step((-dy / stepPx).toInt())
                    if (next != value) {
                        value = next
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        change(next)
                    }
                }
            }
        }
    }
}
