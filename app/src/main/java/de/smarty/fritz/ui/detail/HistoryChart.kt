package de.smarty.fritz.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.TemperatureStats
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.floor

/** Smooth area line of measured temperature, newest at the right, with 1 °C grid lines. */
@Composable
fun HistoryChart(stats: TemperatureStats, target: Float?, modifier: Modifier = Modifier) {
    val values = stats.values
    val known = values.filterNotNull()
    if (known.size < 2) { Text("Noch nicht genug Daten", modifier); return }
    val lo = floor(minOf(known.min(), target ?: known.min()) - 0.5f)
    val hi = ceil(maxOf(known.max(), target ?: known.max()) + 0.5f)
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val targetColor = MaterialTheme.colorScheme.tertiary
    val hours = values.size * stats.gridSeconds / 3600

    Column(modifier) {
        Row {
            Text("%.0f°–%.0f°".format(lo, hi), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("Min %.1f° · Max %.1f° · Ø %.1f°".format(known.min(), known.max(), known.average()),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Canvas(Modifier.fillMaxWidth().height(180.dp).padding(vertical = 8.dp)) {
            fun y(v: Float) = size.height * (1 - (v - lo) / (hi - lo))
            val dx = size.width / (values.size - 1)
            var deg = lo
            while (deg <= hi) {
                drawLine(grid, Offset(0f, y(deg)), Offset(size.width, y(deg)), 1f)
                deg += 1f
            }
            target?.let {
                drawLine(targetColor, Offset(0f, y(it)), Offset(size.width, y(it)), 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)))
            }
            // Split on gaps so missing samples don't draw misleading lines.
            val segments = mutableListOf<MutableList<Offset>>()
            values.forEachIndexed { i, v ->
                if (v == null) { if (segments.lastOrNull()?.isNotEmpty() == true) segments.add(mutableListOf()) }
                else { if (segments.isEmpty()) segments.add(mutableListOf()); segments.last().add(Offset(i * dx, y(v))) }
            }
            segments.filter { it.size > 1 }.forEach { pts ->
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    for (i in 1 until pts.size) {
                        val p = pts[i - 1]; val c = pts[i]; val mx = (p.x + c.x) / 2
                        cubicTo(mx, p.y, mx, c.y, c.x, c.y)
                    }
                }
                val area = Path().apply {
                    addPath(path); lineTo(pts.last().x, size.height); lineTo(pts[0].x, size.height); close()
                }
                drawPath(area, Brush.verticalGradient(listOf(line.copy(alpha = .35f), line.copy(alpha = 0f))))
                drawPath(path, line, style = Stroke(5f, cap = StrokeCap.Round))
            }
        }
        Row {
            val fmt = DateTimeFormatter.ofPattern("HH:mm")
            val now = LocalTime.now()
            listOf(hours, hours * 2 / 3, hours / 3, 0).forEachIndexed { i, h ->
                Text(if (h == 0) "jetzt" else now.minusHours(h.toLong()).format(fmt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    textAlign = when (i) { 0 -> androidx.compose.ui.text.style.TextAlign.Start
                        3 -> androidx.compose.ui.text.style.TextAlign.End
                        else -> androidx.compose.ui.text.style.TextAlign.Center })
            }
        }
    }
}
