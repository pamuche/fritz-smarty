package de.smarty.fritz.ui.templates

import androidx.compose.foundation.clickable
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
import de.smarty.fritz.data.fritz.FritzTemplate
import de.smarty.fritz.ui.plan.PlanEditorBody

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplateEditScreen(vm: TemplateEditViewModel, onClose: (String?) -> Unit) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var painting by remember { mutableStateOf(false) }

    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it); vm.dismissError() } }
    LaunchedEffect(state.done) { state.done?.let { onClose(it) } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (state.isNew) "Neue Vorlage" else "Vorlage bearbeiten") },
                navigationIcon = { IconButton(onClick = { onClose(null) }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
                actions = {
                    TextButton(onClick = vm::save, enabled = state.canSave) { Text(if (state.saving) "Speichert …" else "Speichern") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState(), enabled = !painting).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(state.name, vm::setName, label = { Text("Name") }, singleLine = true,
                placeholder = { Text("z. B. Alltag") }, modifier = Modifier.fillMaxWidth())

            state.original?.extraParts?.takeIf { it.isNotEmpty() }?.let { parts ->
                Text("Hinweis: Diese Vorlage enthält auch ${parts.mapNotNull(FritzTemplate::label).joinToString(", ")}. " +
                    "Beim Speichern in der App werden nur Zeitschaltung und Temperaturen übernommen.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Text("Gilt für", style = MaterialTheme.typography.titleSmall)
            if (state.thermostats.isEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Thermostate konnten nicht geladen werden.", Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = vm::load) { Text("Erneut laden") }
            }
            state.thermostats.forEach { t ->
                Row(Modifier.fillMaxWidth().clickable { vm.toggle(t.id) }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(t.id in state.deviceIds, { vm.toggle(t.id) })
                    Text(t.name)
                }
            }
            HorizontalDivider()
            Text("Wochenplan", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().clickable(enabled = !state.saving) { vm.setWithTemps(!state.withTemps) },
                verticalAlignment = Alignment.CenterVertically) {
                Text("Temperaturen festlegen", Modifier.weight(1f))
                Switch(state.withTemps, vm::setWithTemps, enabled = !state.saving)
            }
            Text(if (state.withTemps) "Orange = Komfort, grau = Absenk." else
                "Orange = Komfort, grau = Absenk. Die Temperaturen stellt jeder Thermostat selbst ein.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            PlanEditorBody(state.draft, !state.saving, vm::change, onPainting = { painting = it }, showTemperatures = state.withTemps)
            if (!state.isNew) Text("Die FRITZ!Box kann Vorlagen nicht ändern – beim Speichern wird sie neu angelegt und die alte gelöscht.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
