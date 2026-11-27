package de.smarty.fritz.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    LaunchedEffect(Unit) { vm.pollForever() }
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
        Column(
            Modifier.padding(pad).verticalScroll(scroll, enabled = !dragging).padding(16.dp),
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
                when {
                    state.plan != null -> PlanPreview(state.plan!!)
                    state.planError != null -> Text(state.planError!!, color = MaterialTheme.colorScheme.error)
                    else -> Text("Lädt …", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.vacationActive) Text("Urlaub ist aktiv – Änderungen erst nach dem Urlaub.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val canEdit = state.plan != null && !state.vacationActive && !state.busy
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
                state.stats?.let { HistoryChart(it, target.celsius) } ?: Text("Lädt…")
            }
            Section("Gerät") { DeviceInfo(t) }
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
                        supportingContent = {
                            Text("Komfort ${HkrSettings.label(tp.comfort ?: HkrSettings.OFF)} · Absenk ${HkrSettings.label(tp.eco ?: HkrSettings.OFF)}")
                        },
                        modifier = Modifier.clickable { selected = tp },
                    )
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Plan und Temperaturen werden nur für „$target“ übernommen.")
                PlanPreview(PlanDraft(s.plan!!, s.comfort ?: HkrSettings.OFF, s.eco ?: HkrSettings.OFF))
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
    row("Modell", t.product)
    row("Firmware", t.firmware)
    row("AIN", t.ain)
    row("Batterie", t.battery?.let { "$it %" + if (t.batteryLow) " (schwach)" else "" } ?: "–")
    row("Komfort / Absenk", "${t.comfort.label()} / ${t.eco.label()}")
    row("Offset", "%+.1f°".format(t.offset))
    row("Fenster offen", if (t.windowOpen) "ja" else "nein")
    row("Urlaub / Sommer", "${if (t.holiday) "aktiv" else "–"} / ${if (t.summer) "aktiv" else "–"}")
    row("Gesperrt", if (t.locked) "ja" else "nein")
    if (t.errorCode != 0) row("Fehlercode", t.errorCode.toString())
}
