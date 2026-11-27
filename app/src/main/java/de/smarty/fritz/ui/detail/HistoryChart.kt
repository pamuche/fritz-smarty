package de.smarty.fritz.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.TemperatureStats
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Measured temperature (oldest → newest) with a °C axis on the left and a dashed target line.
 * Tap or slide horizontally to inspect a point: time and temperature appear in a bubble.
 */
@Composable
fun HistoryChart(stats: TemperatureStats, target: Float?, onScrubbing: (Boolean) -> Unit = {}, modifier: Modifier = Modifier) {
    val values = stats.values
    val known = values.filterNotNull()
    if (known.size < 2) { Text("Noch nicht genug Daten", modifier); return }

    val lo = floor(minOf(known.min(), target ?: known.min()) - 0.5f)
    val hi = ceil(maxOf(known.max(), target ?: known.max()) + 0.5f)
    val axisStep = if (hi - lo > 6) 2f else 1f

    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val targetColor = MaterialTheme.colorScheme.tertiary
    val bubbleBg = MaterialTheme.colorScheme.inverseSurface
    val bubbleFg = MaterialTheme.colorScheme.inverseOnSurface
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val bubbleStyle = MaterialTheme.typography.labelLarge.copy(color = bubbleFg, textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    val haptic = LocalHapticFeedback.current
    val scrub by rememberUpdatedState(onScrubbing)

    // Newest sample is "now"; each step back is one grid interval.
    val now = remember(stats) { LocalDateTime.now() }
    fun timeOf(i: Int) = now.minusSeconds((values.size - 1 - i).toLong() * stats.gridSeconds)
    val hm = DateTimeFormatter.ofPattern("HH:mm")

    var selected by remember(stats) { mutableStateOf<Int?>(null) }

    Column(modifier) {
        Text("Min %.1f° · Max %.1f° · Ø %.1f°".format(known.min(), known.max(), known.average()),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(androidx.compose.ui.Alignment.End))

        Canvas(
            Modifier.fillMaxWidth().height(200.dp).padding(top = 8.dp)
                .pointerInput(values) {
                    val axisW = 34.dp.toPx()
                    fun indexAt(x: Float): Int {
                        val w = size.width - axisW
                        val i = ((x - axisW) / w * (values.size - 1)).roundToInt().coerceIn(0, values.size - 1)
                        // Snap to the nearest sample that has a value.
                        return (0 until values.size).filter { values[it] != null }.minByOrNull { abs(it - i) } ?: i
                    }
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var dx = 0f; var dy = 0f; var dragging = false
                        selected = indexAt(down.position.x)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!p.pressed) { if (dragging) scrub(false); break }
                            val d = p.positionChange(); dx += d.x; dy += d.y
                            if (!dragging) {
                                if (abs(dy) > slop && abs(dy) > abs(dx)) break // let the page scroll
                                if (abs(dx) > slop) { dragging = true; scrub(true) }
                            }
                            if (dragging) {
                                p.consume()
                                val i = indexAt(p.position.x)
                                if (i != selected) { selected = i; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                            }
                        }
                    }
                },
        ) {
            val axisW = 34.dp.toPx()
            val top = 4.dp.toPx()
            val bottom = size.height - 4.dp.toPx()
            fun y(v: Float) = top + (bottom - top) * (1 - (v - lo) / (hi - lo))
            val plotW = size.width - axisW
            val dx = plotW / (values.size - 1)
            fun x(i: Int) = axisW + i * dx

            // Axis labels + grid lines
            var deg = lo
            while (deg <= hi + 0.01f) {
                drawLine(grid, Offset(axisW, y(deg)), Offset(size.width, y(deg)), 1f)
                val label = measurer.measure("%.0f°".format(deg), axisStyle)
                drawText(label, topLeft = Offset(axisW - label.size.width - 6.dp.toPx(), y(deg) - label.size.height / 2f))
                deg += axisStep
            }
            target?.let {
                drawLine(targetColor, Offset(axisW, y(it)), Offset(size.width, y(it)), 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }

            // Curve, split at gaps
            val segments = mutableListOf<MutableList<Offset>>()
            values.forEachIndexed { i, v ->
                if (v == null) { if (segments.lastOrNull()?.isNotEmpty() == true) segments.add(mutableListOf()) }
                else { if (segments.isEmpty()) segments.add(mutableListOf()); segments.last().add(Offset(x(i), y(v))) }
            }
            segments.filter { it.size > 1 }.forEach { pts ->
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (k in 1 until pts.size) {
                        val p = pts[k - 1]; val c = pts[k]; val mx = (p.x + c.x) / 2
                        cubicTo(mx, p.y, mx, c.y, c.x, c.y)
                    }
                }
                val area = Path().apply {
                    addPath(path); lineTo(pts.last().x, bottom); lineTo(pts[0].x, bottom); close()
                }
                drawPath(area, Brush.verticalGradient(listOf(line.copy(alpha = .35f), line.copy(alpha = 0f))))
                drawPath(path, line, style = Stroke(5f, cap = StrokeCap.Round))
            }

            // Selected point: guide line, dot and bubble
            selected?.let { i ->
                val v = values[i] ?: return@let
                val px = x(i); val py = y(v)
                drawLine(grid, Offset(px, top), Offset(px, bottom), 2f)
                drawCircle(bubbleBg, 9f, Offset(px, py))
                drawCircle(line, 6f, Offset(px, py))
                val text = measurer.measure("${hm.format(timeOf(i))}\n%.1f °C".format(v), bubbleStyle)
                val pad = 8.dp.toPx()
                val bw = text.size.width + 2 * pad
                val bh = text.size.height + 2 * pad
                val bx = (px - bw / 2).coerceIn(axisW, size.width - bw)
                val by = if (py - bh - 12.dp.toPx() > top) py - bh - 12.dp.toPx() else py + 12.dp.toPx()
                drawRoundRect(bubbleBg, Offset(bx, by), Size(bw, bh), CornerRadius(8.dp.toPx()))
                drawText(text, topLeft = Offset(bx + pad, by + pad))
            }
        }

        // Time axis
        Row(Modifier.fillMaxWidth().padding(start = 34.dp)) {
            val hours = values.size * stats.gridSeconds / 3600
            listOf(hours, hours * 2 / 3, hours / 3, 0).forEachIndexed { i, h ->
                Text(if (h == 0) "jetzt" else hm.format(now.minusHours(h.toLong())),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = when (i) { 0 -> TextAlign.Start; 3 -> TextAlign.End; else -> TextAlign.Center })
            }
        }
        Text(if (selected == null) "Tippen oder wischen für einzelne Werte · gestrichelt = aktuelle Solltemperatur"
            else "Gestrichelt = aktuelle Solltemperatur",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp))
    }
}
