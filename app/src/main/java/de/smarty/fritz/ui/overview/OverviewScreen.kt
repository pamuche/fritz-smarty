package de.smarty.fritz.ui.overview

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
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
) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.pollForever() }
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
                title = {},
                actions = {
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
            isRefreshing = state.loading && state.thermostats.isEmpty(),
            onRefresh = { vm.refresh() },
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
                if (state.thermostats.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    VacationCard(state.vacationActive, state.vacationSince, enabled = !state.busy, onToggle = vm::setVacation)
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
private fun Badge(icon: ImageVector) =
    Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)

@Composable
private fun VacationCard(active: Boolean, since: Long?, enabled: Boolean, onToggle: (Boolean) -> Unit) {
    val fmt = java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")
        .withZone(java.time.ZoneId.systemDefault())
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
                        active && since != null -> "Aktiv seit " + fmt.format(java.time.Instant.ofEpochMilli(since))
                        active -> "Aktiv"
                        else -> "Alle Thermostate dauerhaft aus – Wochenpläne werden gesichert und beim Ausschalten wiederhergestellt"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = active, onCheckedChange = onToggle, enabled = enabled)
        }
    }
}
