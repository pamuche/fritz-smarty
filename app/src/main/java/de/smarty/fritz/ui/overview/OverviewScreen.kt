package de.smarty.fritz.ui.overview

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Target
import kotlinx.coroutines.launch
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.ui.common.TempRing
import de.smarty.fritz.ui.common.temperatureDrag

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverviewScreen(
    vm: OverviewViewModel,
    onOpen: (Thermostat) -> Unit,
    onSettings: () -> Unit,
    onTemplates: () -> Unit,
    boxSwitcher: @Composable () -> Unit = {},
) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }

    // Poll only while visible; restarting (screen on, app back in front) refreshes right away.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { vm.pollForever() }
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); vm.dismissError() }
    }
    LaunchedEffect(state.info) {
        // Show in a separate coroutine: clearing info re-keys this effect, which would cancel it.
        state.info?.let { msg ->
            vm.dismissInfo()
            scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = boxSwitcher,
                actions = {
                    IconButton(onClick = { vm.manualRefresh() }, enabled = !state.refreshing) {
                        Icon(Icons.Outlined.Refresh, "Aktualisieren")
                    }
                    IconButton(
                        onClick = vm::allOffNow,
                        enabled = !state.busy && state.thermostats.isNotEmpty(),
                    ) { Icon(Icons.Outlined.PowerSettingsNew, "Jetzt alle aus") }
                    IconButton(onClick = onTemplates) { Icon(Icons.Outlined.BookmarkBorder, "Vorlagen") }
                    IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Einstellungen") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(
            isRefreshing = state.refreshing || (state.loading && state.thermostats.isEmpty()),
            onRefresh = { vm.manualRefresh() },
            modifier = Modifier.padding(pad),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(170.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                userScrollEnabled = !dragging,
                modifier = Modifier.fillMaxSize(),
            ) {
                items(state.thermostats, key = { it.ain }) { t ->
                    ThermostatCard(
                        t = t,
                        target = state.targetOf(t),
                        onClick = { onOpen(t) },
                        onDragging = { dragging = it },
                        onPreview = { vm.preview(t.ain, it) },
                        onCommit = { vm.commit(t.ain, it) },
                    )
                }
                if (state.templates.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text("Vorlagen", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(state.templates, key = { "tpl-" + it.id }, span = { GridItemSpan(maxLineSpan) }) { t ->
                        TemplateCard(
                            t = t,
                            thermostats = state.names(t),
                            applying = state.applying == t.id,
                            enabled = state.applying == null && !state.busy,
                            onApply = { vm.applyTemplate(t) },
                        )
                    }
                }
                if (state.thermostats.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    VacationCard(state.vacation, state.vacationProgress, enabled = !state.busy, onStart = { vm.setVacation(it) }, onStop = { vm.setVacation(null) })
                }
            }
        }
    }
}

@Composable
private fun ThermostatCard(
    t: Thermostat,
    target: Target,
    onClick: () -> Unit,
    onDragging: (Boolean) -> Unit,
    onPreview: (Target) -> Unit,
    onCommit: (Target) -> Unit,
) {
    var active by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (active) 1.04f else 1f, label = "s")
    Card(
        modifier = Modifier
            .temperatureDrag(
                current = target,
                enabled = t.present && !t.locked,
                onTap = onClick,
                onDragging = { active = it; onDragging(it) },
                onChange = onPreview,
                onCommit = onCommit,
            )
            .scale(scale), // after the gesture modifier so touch coordinates aren't scaled
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (!t.present) Badge(Icons.Outlined.CloudOff)
                if (t.batteryLow) Badge(Icons.Outlined.BatteryAlert)
                if (t.windowOpen) Badge(Icons.Outlined.Window)
                if (t.boost) Badge(Icons.Outlined.LocalFireDepartment)
                if (t.locked) Badge(Icons.Outlined.Lock)
            }
            Spacer(Modifier.height(8.dp))
            TempRing(t.celsius, target)
            if (!t.present) Text(
                "Nicht erreichbar",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun TemplateCard(
    t: de.smarty.fritz.data.fritz.FritzTemplate,
    thermostats: List<String>,
    applying: Boolean,
    enabled: Boolean,
    onApply: () -> Unit,
) {
    fun fmt(v: Float) = when {
        v < 8f -> "Aus"
        v > 28f -> "An"
        else -> "%.1f °C".format(java.util.Locale.GERMAN, v)
    }
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(t.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (t.comfort != null || t.eco != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    t.comfort?.let { TempChip(Icons.Outlined.WbSunny, "Komfort", fmt(it)) }
                    t.eco?.let { TempChip(Icons.Outlined.DarkMode, "Absenk", fmt(it)) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Outlined.Thermostat, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(thermostats.ifEmpty { listOf("${t.deviceAins.size} Gerät(e)") }.joinToString(", "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(12.dp))
            if (applying) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            else FilledTonalButton(onClick = onApply, enabled = enabled) { Text("Anwenden") }
        }
    }
}

@Composable
private fun TempChip(icon: ImageVector, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, label, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Badge(icon: ImageVector) =
    Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)

@Composable
private fun VacationCard(
    status: de.smarty.fritz.data.VacationStatus?,
    progress: Pair<Float, String>?,
    enabled: Boolean,
    onStart: (java.time.LocalDateTime) -> Unit,
    onStop: () -> Unit,
) {
    val active = status != null
    var asking by remember { mutableStateOf(false) }
    ElevatedCard(
        Modifier.fillMaxWidth(),
        colors = if (active) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.elevatedCardColors(),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Luggage, null, Modifier.size(32.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text("Urlaub", style = MaterialTheme.typography.titleLarge)
                Text(
                    when {
                        status != null && status.overdue -> "Rückkehrzeit erreicht – wird wiederhergestellt, sobald die FRITZ!Box erreichbar ist"
                        status != null -> "Heizung aus bis " + VacationFormat.format(status.untilDateTime)
                        else -> "Alle Thermostate aus bis zum Rückkehrtag – Tasten am Thermostat bleiben bedienbar"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            if (progress != null) CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
            else Switch(checked = active, enabled = enabled, onCheckedChange = { on -> if (on) asking = true else onStop() })
        }
        progress?.let { (fraction, text) ->
            Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    if (asking) VacationDialog(onDismiss = { asking = false }) { until -> asking = false; onStart(until) }
}

/** Duration in days; return time defaults to 10:00 and can be moved by the hour. */
@Composable
private fun VacationDialog(onDismiss: () -> Unit, onConfirm: (java.time.LocalDateTime) -> Unit) {
    var days by remember { mutableStateOf(7) }
    var hour by remember { mutableStateOf(10) }
    val until = java.time.LocalDate.now().plusDays(days.toLong()).atTime(hour, 0)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Luggage, null) },
        title = { Text("Urlaub") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Stepper("Dauer", if (days == 1) "1 Tag" else "$days Tage",
                    onMinus = { days = (days - 1).coerceAtLeast(1) }, onPlus = { days = (days + 1).coerceAtMost(300) },
                    minusEnabled = days > 1, plusEnabled = days < 300)
                Stepper("Rückkehr um", "%02d:00 Uhr".format(hour),
                    onMinus = { hour = (hour - 1).coerceAtLeast(0) }, onPlus = { hour = (hour + 1).coerceAtMost(23) },
                    minusEnabled = hour > 0, plusEnabled = hour < 23)
                Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text("Heizung aus bis", style = MaterialTheme.typography.labelMedium)
                        Text(VacationFormat.format(until), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Text("Komfort und Absenk werden auf Aus gestellt und zur Rückkehrzeit von der App wiederhergestellt " +
                    "(Handy im Heimnetz nötig, sonst sobald es wieder verbunden ist). Vorher beenden: Schalter aus.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(until) }) { Text("Urlaub starten") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun Stepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit, minusEnabled: Boolean, plusEnabled: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalIconButton(onClick = onMinus, enabled = minusEnabled) { Icon(Icons.Outlined.Remove, "weniger") }
        Text(value, Modifier.width(96.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.titleMedium)
        FilledTonalIconButton(onClick = onPlus, enabled = plusEnabled) { Icon(Icons.Outlined.Add, "mehr") }
    }
}

/** Top-bar title: name of the active box; a dropdown to switch when more than one is configured. */
@Composable
fun BoxSwitcher(boxes: List<de.smarty.fritz.data.local.Box>, activeId: String?, onSelect: (String) -> Unit) {
    val active = boxes.firstOrNull { it.id == activeId } ?: return
    if (boxes.size < 2) { Text(active.label, maxLines = 1, overflow = TextOverflow.Ellipsis); return }
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(active.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Outlined.ArrowDropDown, "Box wechseln")
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            boxes.forEach { b ->
                DropdownMenuItem(
                    text = { Text(b.label) },
                    leadingIcon = { if (b.id == activeId) Icon(Icons.Outlined.Check, null) },
                    onClick = { open = false; if (b.id != activeId) onSelect(b.id) },
                )
            }
        }
    }
}
