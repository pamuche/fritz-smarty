package de.smarty.fritz.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.ui.theme.heatColor

/** 270° arc showing the target (8…28 °C) with the measured temperature in the centre. */
@Composable
fun TempRing(
    measured: Float?,
    target: Target,
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    stroke: Dp = 10.dp,
    measuredStyle: TextStyle = MaterialTheme.typography.headlineMedium,
) {
    val fraction = when {
        target.isOff -> 0f
        target.isOn -> 1f
        else -> ((target.raw - Target.MIN).toFloat() / (Target.MAX - Target.MIN))
    }
    val sweep by animateFloatAsState(270f * fraction, label = "sweep")
    val color by animateColorAsState(
        if (target.isOff) MaterialTheme.colorScheme.outline else heatColor(target.celsius ?: 28f), label = "col")
    val track = MaterialTheme.colorScheme.surfaceVariant
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val tl = Offset(s / 2, s / 2)
            val sz = Size(this.size.width - s, this.size.height - s)
            drawArc(track, 135f, 270f, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
            if (sweep > 0.5f) drawArc(color, 135f, sweep, false, tl, sz, style = Stroke(s, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(target.label(), style = measuredStyle, color = if (target.isOff) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            Text((measured?.let { "%.1f°".format(it) } ?: "–"),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
