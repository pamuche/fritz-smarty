package de.smarty.fritz.ui.plan

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThermostatPlanScreen(vm: ThermostatPlanViewModel, onClose: () -> Unit) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var painting by remember { mutableStateOf(false) }
    var askName by remember { mutableStateOf(false) }

    LaunchedEffect(state.error) { state.error?.let { m -> vm.dismissError(); scope.launch { snackbar.showSnackbar(m) } } }
    LaunchedEffect(state.info) {
        state.info?.let { m -> vm.dismissInfo(); scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(m) } }
    }
    LaunchedEffect(state.done) { if (state.done) onClose() }

    val t = state.thermostat
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plan bearbeiten") },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        val draft = state.draft
        if (draft == null) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                state.loadError?.let { Text(it, color = MaterialTheme.colorScheme.error) } ?: CircularProgressIndicator()
            }
            return@Scaffold
        }
        val editable = !state.saving
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState(), enabled = !painting).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(t?.name ?: "", style = MaterialTheme.typography.headlineSmall)
            t?.group?.let { g ->
                Text("Plan der Gruppe „${g.name}“ – gilt für ${g.memberNames.joinToString(", ")}.",
                    color = MaterialTheme.colorScheme.primary)
            }

            if (state.vacation != null) Text("Urlaub aktiv: Temperaturen sind bis zur Rückkehr gesperrt – der Plan kann bearbeitet werden.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            PlanEditorBody(draft, editable, vm::change, onPainting = { painting = it }, showTemperatures = state.vacation == null)

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::discard, enabled = state.dirty && !state.saving, modifier = Modifier.weight(1f)) {
                    Text("Verwerfen")
                }
                Button(onClick = { vm.save() }, enabled = state.dirty && editable, modifier = Modifier.weight(1f)) {
                    Text(if (state.saving) "Speichert …" else "Speichern")
                }
            }
            FilledTonalButton(onClick = { askName = true }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.dirty) "Speichern + als Vorlage sichern" else "Als Vorlage sichern")
            }
            Text("Der Thermostat übernimmt Änderungen innerhalb von 15 Minuten (sofort nach Tastendruck am Gerät).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (askName) {
        var name by remember { mutableStateOf(t?.planOwnerName ?: "") }
        AlertDialog(
            onDismissRequest = { askName = false },
            title = { Text("Als Vorlage sichern") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Legt auf der FRITZ!Box eine Vorlage mit diesem Wochenplan an (ohne Temperaturen – die stellt jeder Thermostat selbst ein).")
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Name der Vorlage") })
                }
            },
            confirmButton = { TextButton(onClick = { vm.save(name.trim()); askName = false }, enabled = name.isNotBlank()) { Text("Sichern") } },
            dismissButton = { TextButton(onClick = { askName = false }) { Text("Abbrechen") } },
        )
    }
}
