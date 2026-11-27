package de.smarty.fritz.ui.plan

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.Stroke
import de.smarty.fritz.data.fritz.HkrSettings
import de.smarty.fritz.data.fritz.WeekPlan
import java.time.LocalDateTime
import kotlin.math.abs

/** Week plan + its two temperatures, as edited in the UI. */
data class PlanDraft(val plan: WeekPlan, val comfort: Float, val eco: Float) {
    fun withComfort(c: Float) = copy(comfort = c.coerceIn(HkrSettings.OFF, HkrSettings.MAX))
    fun withEco(c: Float) = copy(eco = c.coerceIn(HkrSettings.OFF, HkrSettings.MAX))

    companion object {
        val DEFAULT = PlanDraft(WeekPlan(), 21f, 17f)
    }
}

/** Read-only compact week view for the detail page. */
@Composable
fun PlanPreview(draft: PlanDraft, modifier: Modifier = Modifier, showTemperatures: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showTemperatures) Text("Komfort ${HkrSettings.label(draft.comfort)} · Absenk ${HkrSettings.label(draft.eco)}",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (draft.plan.isEmpty) {
            Text("Kein Komfort-Zeitraum – ganztägig Absenktemperatur", style = MaterialTheme.typography.bodyMedium)
        }
        HourScale()
        val now = LocalDateTime.now()
        for (day in 0 until 7) {
            DayBar(day, draft.plan, height = 14.dp,
                nowSlot = if (now.dayOfWeek.value - 1 == day) now.hour * 4 + now.minute / 15 else null)
        }
    }
}

/** Full editor: temperatures, brush, 7 paintable day rows with copy menu. */
@Composable
fun PlanEditorBody(
    draft: PlanDraft,
    editable: Boolean,
    onChange: (PlanDraft) -> Unit,
    onPainting: (Boolean) -> Unit,
    showTemperatures: Boolean = true,
) {
    var brushComfort by remember { mutableStateOf(true) }
    val latest by rememberUpdatedState(draft)
    var strokeBase by remember { mutableStateOf<WeekPlan?>(null) }

    if (showTemperatures) {
        TempStepper("Komfort", draft.comfort, editable, MaterialTheme.colorScheme.primary) { onChange(latest.withComfort(it)) }
        TempStepper("Absenk", draft.eco, editable, MaterialTheme.colorScheme.surfaceVariant) { onChange(latest.withEco(it)) }
    }

    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(brushComfort, { brushComfort = true }, SegmentedButtonDefaults.itemShape(0, 2), enabled = editable,
            label = { Text("Komfort malen") })
        SegmentedButton(!brushComfort, { brushComfort = false }, SegmentedButtonDefaults.itemShape(1, 2), enabled = editable,
            label = { Text("Absenk malen") })
    }
    Text("Über einen Tag wischen; Tippen setzt eine Stunde. Tippen auf den Tag zum Kopieren.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HourScale()
    val now = LocalDateTime.now()
    for (day in 0 until 7) {
        DayBar(
            day = day, plan = draft.plan, height = 34.dp,
            nowSlot = if (now.dayOfWeek.value - 1 == day) now.hour * 4 + now.minute / 15 else null,
            editable = editable,
            onPainting = onPainting,
            onBegin = { strokeBase = latest.plan },
            onStroke = { a, b ->
                strokeBase?.let { base -> onChange(latest.copy(plan = base.with(day, minOf(a, b), maxOf(a, b) + 1, brushComfort))) }
            },
            onCopy = { to -> onChange(latest.copy(plan = latest.plan.copyDay(day, to))) },
            onClear = { onChange(latest.copy(plan = latest.plan.with(day, 0, WeekPlan.PER_DAY, false))) },
            brushLabel = if (brushComfort) "Komfort" else "Absenk",
        )
    }
}

@Composable
private fun HourScale() {
    Row(Modifier.fillMaxWidth().padding(start = 36.dp)) {
        listOf("0", "6", "12", "18", "24").forEachIndexed { i, h ->
            Text(h, Modifier.weight(if (i == 4) 0.0001f else 1f), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TempStepper(label: String, value: Float, enabled: Boolean, color: Color, onChange: (Float) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp))) { drawRect(color) }
        Spacer(Modifier.width(8.dp))
        Text("${label}temperatur", Modifier.weight(1f))
        FilledTonalIconButton(onClick = { onChange(value - 0.5f) }, enabled = enabled && value > HkrSettings.OFF) {
            Icon(Icons.Outlined.Remove, "kälter")
        }
        Text(HkrSettings.label(value), Modifier.width(64.dp), textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium)
        FilledTonalIconButton(onClick = { onChange(value + 0.5f) }, enabled = enabled && value < HkrSettings.MAX) {
            Icon(Icons.Outlined.Add, "wärmer")
        }
    }
}

@Composable
private fun DayBar(
    day: Int,
    plan: WeekPlan,
    height: Dp,
    nowSlot: Int?,
    editable: Boolean = false,
    onPainting: (Boolean) -> Unit = {},
    onBegin: () -> Unit = {},
    onStroke: (Int, Int) -> Unit = { _, _ -> },
    onCopy: (List<Int>) -> Unit = {},
    onClear: () -> Unit = {},
    brushLabel: String = "",
) {
    val comfortColor = MaterialTheme.colorScheme.primary
    val ecoColor = MaterialTheme.colorScheme.surfaceVariant
    val grid = MaterialTheme.colorScheme.outline.copy(alpha = .35f)
    val nowColor = MaterialTheme.colorScheme.error
    val selColor = MaterialTheme.colorScheme.onSurface
    val haptic = LocalHapticFeedback.current
    val begin by rememberUpdatedState(onBegin)
    val strokeCb by rememberUpdatedState(onStroke)
    val painting by rememberUpdatedState(onPainting)
    var menu by remember { mutableStateOf(false) }
    // Live selection while the finger is down: (startSlot, currentSlot) and finger x in px.
    var sel by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var fingerX by remember { mutableStateOf(0f) }
    val density = LocalDensity.current

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            Text(WeekPlan.DAY_NAMES[day],
                Modifier.width(36.dp).clickable(enabled = editable) { menu = true },
                style = MaterialTheme.typography.labelLarge,
                color = if (nowSlot != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            if (editable) DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Auf Mo–Fr kopieren") }, { onCopy((0..4).toList()); menu = false })
                DropdownMenuItem({ Text("Auf Sa–So kopieren") }, { onCopy(listOf(5, 6)); menu = false })
                DropdownMenuItem({ Text("Auf alle Tage kopieren") }, { onCopy((0..6).toList()); menu = false })
                HorizontalDivider()
                DropdownMenuItem({ Text("Tag leeren (nur Absenk)") }, { onClear(); menu = false })
            }
        }
        Box(Modifier.weight(1f)) {
        sel?.let { (a, b) ->
            // Floating time label above the finger (Popup so it isn't clipped by the row above).
            val labelWidth = with(density) { 150.dp.roundToPx() }
            val above = with(density) { (height + 44.dp).roundToPx() }
            Popup(offset = IntOffset((fingerX.toInt() - labelWidth / 2), -above + with(density) { height.roundToPx() })) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    shadowElevation = 6.dp,
                    modifier = Modifier.width(150.dp),
                ) {
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${slotTime(minOf(a, b))} – ${slotTime(maxOf(a, b) + 1)}",
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.inverseOnSurface)
                        Text("${WeekPlan.DAY_NAMES[day]} · $brushLabel", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = .8f))
                    }
                }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(if (height < 20.dp) 4.dp else 8.dp))
                .pointerInput(editable) {
                    if (!editable) return@pointerInput
                    val slop = viewConfiguration.touchSlop
                    fun slotAt(x: Float) = (x / size.width * WeekPlan.PER_DAY).toInt().coerceIn(0, WeekPlan.PER_DAY - 1)
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val start = slotAt(down.position.x)
                        fingerX = down.position.x
                        sel = (start / 4 * 4) to (start / 4 * 4 + 3) // preview of a tap (one hour)
                        var dx = 0f; var dy = 0f
                        var drag = false
                        var last = -1
                        while (true) {
                            val ev = awaitPointerEvent()
                            val p = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!p.pressed) {
                                sel = null
                                if (drag) painting(false)
                                else if (abs(dx) < slop && abs(dy) < slop) {
                                    val h = start / 4 * 4
                                    begin(); strokeCb(h, h + 3)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                break
                            }
                            val d = p.positionChange(); dx += d.x; dy += d.y
                            if (!drag) {
                                if (abs(dy) > slop && abs(dy) > abs(dx)) { sel = null; break } // vertical → page scrolls
                                if (abs(dx) > slop) { drag = true; painting(true); begin() }
                            }
                            if (drag) {
                                p.consume()
                                val cur = slotAt(p.position.x)
                                fingerX = p.position.x.coerceIn(0f, size.width.toFloat())
                                sel = start to cur
                                if (cur != last) {
                                    last = cur
                                    strokeCb(start, cur)
                                    if (cur % 4 == 0) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        }
                    }
                },
        ) {
            val w = size.width / WeekPlan.PER_DAY
            drawRect(ecoColor)
            plan.periods(day).forEach { r ->
                drawRoundRect(comfortColor, Offset(r.first * w, 0f), Size((r.last + 1 - r.first) * w, size.height),
                    CornerRadius(4f, 4f))
            }
            for (h in 1 until 24) {
                val x = h * 4 * w
                drawLine(grid, Offset(x, if (h % 6 == 0) 0f else size.height * .7f), Offset(x, size.height), 1.5f)
            }
            nowSlot?.let { drawLine(nowColor, Offset(it * w, 0f), Offset(it * w, size.height), 4f) }
            sel?.let { (a, b) ->
                val x0 = minOf(a, b) * w; val x1 = (maxOf(a, b) + 1) * w
                drawRect(selColor, Offset(x0, 0f), Size(x1 - x0, size.height), style = Stroke(3.dp.toPx()))
                drawLine(selColor, Offset(fingerX, 0f), Offset(fingerX, size.height), 2.dp.toPx())
            }
        }
        }
    }
}

/** Slot index → "HH:MM" (96 → "24:00"). */
private fun slotTime(slot: Int) = "%02d:%02d".format(slot / 4, slot % 4 * 15)
