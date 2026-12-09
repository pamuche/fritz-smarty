package de.smarty.fritz.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.data.fritz.HkrSettings
import de.smarty.fritz.ui.plan.PlanDraft
import de.smarty.fritz.ui.plan.PlanPreview
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.ui.common.TempRing
import de.smarty.fritz.ui.common.temperatureDrag
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(vm: DetailViewModel, title: String, onBack: () -> Unit, onEditPlan: () -> Unit) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scroll = rememberScrollState()
    var dragging by remember { mutableStateOf(false) }
    // Poll only while visible; restarting (screen on, app back in front) refreshes right away.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) { vm.pollForever() }
    }
    var returned by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (returned) vm.reload() else returned = true } // re-read after the editor
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); vm.dismissError() } }
    LaunchedEffect(state.info) {
        state.info?.let { msg ->
            vm.dismissInfo()
            scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.thermostat?.name ?: title) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        val t = state.thermostat
        if (t == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        val target = state.target ?: t.target
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(state.refreshing, onRefresh = { vm.manualRefresh() },
            modifier = Modifier.padding(pad)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll, enabled = !dragging).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .temperatureDrag(target, t.present && !t.locked, stepDp = 14.dp,
                        onDragging = { dragging = it }, onChange = vm::preview, onCommit = vm::commit),
                contentAlignment = Alignment.Center,
            ) {
                TempRing(t.celsius, target, size = 240.dp, stroke = 18.dp,
                    measuredStyle = MaterialTheme.typography.displayLarge)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                val quick = listOf("Aus" to Target(Target.OFF)) +
                    listOfNotNull(t.eco.takeIf { it.celsius != null }?.let { "Absenk" to it },
                        t.comfort.takeIf { it.celsius != null }?.let { "Komfort" to it }) +
                    listOf("Max" to Target(Target.ON))
                quick.forEach { (label, v) ->
                    FilterChip(selected = target == v, onClick = { vm.commit(v) }, label = { Text(label) })
                }
            }
            NextChange(t)

            Section("Wochenplan") {
                var choose by remember { mutableStateOf(false) }
                t.group?.let { g ->
                    Text("Plan der Gruppe „${g.name}“", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                }
                // Holiday period active (from this app or set on the box) → the plan is paused.
                val holidayUntil = state.vacation?.untilDateTime
                if (t.holiday || holidayUntil != null) Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Luggage, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Wochenplan pausiert – Urlaub", style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer)
                            Text(
                                (holidayUntil?.let { "Komfort und Absenk auf Aus bis " + de.smarty.fritz.ui.overview.VacationFormat.format(it) }
                                    ?: "Urlaubszeitraum auf der FRITZ!Box aktiv") + ". Danach heizt der Plan wieder.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        }
                    }
                }
                val paused = t.holiday || holidayUntil != null
                when {
                    state.plan != null -> PlanPreview(state.plan!!, Modifier.alpha(if (paused) 0.4f else 1f))
                    state.planError != null -> Text(state.planError!!, color = MaterialTheme.colorScheme.error)
                    else -> Text("Lädt …", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val canEdit = state.plan != null && !state.busy
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { choose = true }, enabled = canEdit && state.templates.isNotEmpty(),
                        modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.BookmarkBorder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Vorlage wählen")
                    }
                    FilledTonalButton(onClick = onEditPlan, enabled = canEdit, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                        Text("Bearbeiten")
                    }
                }
                if (choose) ChooseTemplateDialog(state.templates, t.planOwnerName,
                    onDismiss = { choose = false }) { tp -> vm.useTemplate(tp); choose = false }
            }
            Section("Letzte 24 Stunden") {
                state.stats?.let { HistoryChart(it, target.celsius, onScrubbing = { dragging = it }) } ?: Text("Lädt…")
            }
            Section("Gerät") {
                DeviceInfo(t)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Tastensperre am Gerät")
                        val onHoliday = t.holiday
                        Text(if (onHoliday) "Während des Urlaubs sperrt die FRITZ!Box die Tasten automatisch – " +
                                "danach wieder frei. App-Steuerung funktioniert weiter."
                            else "Sperrt die Tasten am Thermostat. App und FRITZ!Box steuern weiter.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = state.buttonLock ?: t.buttonsLocked, onCheckedChange = vm::setButtonLock,
                        enabled = !state.busy && state.buttonLock != null && !t.holiday)
                }
            }
            TechDetails(t)
        }
        }
    }
}

@Composable
private fun ChooseTemplateDialog(
    templates: List<de.smarty.fritz.data.fritz.FritzTemplate>,
    target: String,
    onDismiss: () -> Unit,
    onChoose: (de.smarty.fritz.data.fritz.FritzTemplate) -> Unit,
) {
    var selected by remember { mutableStateOf<de.smarty.fritz.data.fritz.FritzTemplate?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(selected?.let { "„${it.name}“ übernehmen?" } ?: "Vorlage wählen") },
        text = {
            val s = selected
            if (s == null) Column(Modifier.verticalScroll(rememberScrollState())) {
                templates.forEach { tp ->
                    ListItem(
                        headlineContent = { Text(tp.name) },
                        supportingContent = { Text(tp.appliesLabel) },
                        modifier = Modifier.clickable { selected = tp },
                    )
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Der Wochenplan wird nur für „$target“ übernommen. Komfort- und Absenktemperatur bleiben.")
                PlanPreview(PlanDraft(s.plan!!, HkrSettings.OFF, HkrSettings.OFF), showTemperatures = false)
            }
        },
        confirmButton = {
            selected?.let { s -> TextButton(onClick = { onChoose(s) }) { Text("Übernehmen") } }
        },
        dismissButton = {
            TextButton(onClick = { if (selected != null) selected = null else onDismiss() }) {
                Text(if (selected != null) "Zurück" else "Abbrechen")
            }
        },
    )
}

@Composable
private fun NextChange(t: Thermostat) {
    val at = t.nextChangeEpoch ?: return
    val next = t.nextChangeTarget ?: return
    val fmt = DateTimeFormatter.ofPattern("EEE HH:mm", java.util.Locale.GERMAN).withZone(ZoneId.systemDefault())
    AssistChip(onClick = {}, leadingIcon = { Icon(Icons.Outlined.Schedule, null) },
        label = { Text("Nächste Änderung: ${next.label()} am ${fmt.format(Instant.ofEpochSecond(at))}") },
        modifier = Modifier.fillMaxWidth().wrapContentWidth())
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun DeviceInfo(t: Thermostat) {
    @Composable fun row(k: String, v: String) = Row {
        Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(v)
    }
    row("Batterie", t.battery?.let { "$it %" + if (t.batteryLow) " (schwach)" else "" } ?: "–")
    row("Komfort / Absenk", "${t.comfort.label()} / ${t.eco.label()}")
    row("Offset", "%+.1f°".format(t.offset))
    row("Fenster offen", if (t.windowOpen) "ja" else "nein")
    row("Urlaub / Sommer", "${if (t.holiday) "aktiv" else "–"} / ${if (t.summer) "aktiv" else "–"}")
    row("App-Zugriff gesperrt", if (t.locked) "ja" else "nein")
    if (t.errorCode != 0) row("Fehlercode", t.errorCode.toString())
}

/** Model, firmware and AIN – rarely needed, so collapsed by default. */
@Composable
private fun TechDetails(t: Thermostat) {
    var open by rememberSaveable { mutableStateOf(false) }
    ElevatedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Technische Details", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (open) "Zuklappen" else "Aufklappen")
            }
            if (open) {
                @Composable fun row(k: String, v: String) = Row {
                    Text(k, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(v)
                }
                row("Modell", t.product)
                row("Firmware", t.firmware)
                row("AIN", t.ain)
                row("Geräte-ID", t.id)
            }
        }
    }
}
