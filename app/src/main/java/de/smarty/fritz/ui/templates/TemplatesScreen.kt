package de.smarty.fritz.ui.templates

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.FritzTemplate
import de.smarty.fritz.data.fritz.HkrSettings
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TemplatesScreen(vm: TemplatesViewModel, message: String?, onBack: () -> Unit, onEdit: (FritzTemplate?) -> Unit) {
    val state by vm.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.refresh() } // also after returning from the editor
    LaunchedEffect(message) { message?.let(vm::showInfo) }
    var confirmApply by remember { mutableStateOf<FritzTemplate?>(null) }
    var confirmDelete by remember { mutableStateOf<FritzTemplate?>(null) }

    LaunchedEffect(state.error) { state.error?.let { msg -> vm.dismissError(); scope.launch { snackbar.showSnackbar(msg) } } }
    LaunchedEffect(state.info) {
        state.info?.let { msg -> vm.dismissInfo(); scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg) } }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vorlagen") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { if (!state.busy) onEdit(null) },
                icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text("Neue Vorlage") },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        PullToRefreshBox(state.refreshing || (state.loading && state.templates.isEmpty()),
            onRefresh = { vm.manualRefresh() }, Modifier.padding(pad)) {
            LazyColumn(
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (!state.loading && state.templates.isEmpty()) item {
                    Text("Noch keine Vorlagen auf der FRITZ!Box.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(state.templates, key = { it.id }) { t ->
                    TemplateCard(t, state.names(t), enabled = !state.busy,
                        onApply = { confirmApply = t }, onDelete = { confirmDelete = t }, onClick = { onEdit(t) })
                }
            }
        }
    }

    confirmApply?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmApply = null },
            icon = { Icon(Icons.Outlined.PlayArrow, null) },
            title = { Text("„${t.name}“ anwenden?") },
            text = { Text("Überschreibt ${t.appliesLabel.ifEmpty { "die Einstellungen" }} von: ${state.names(t).joinToString(", ")}.") },
            confirmButton = { TextButton(onClick = { vm.apply(t); confirmApply = null }) { Text("Anwenden") } },
            dismissButton = { TextButton(onClick = { confirmApply = null }) { Text("Abbrechen") } },
        )
    }
    confirmDelete?.let { t ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            icon = { Icon(Icons.Outlined.Delete, null) },
            title = { Text("„${t.name}“ löschen?") },
            text = { Text("Die Vorlage wird von der FRITZ!Box gelöscht. Die Thermostate behalten ihre aktuellen Einstellungen.") },
            confirmButton = { TextButton(onClick = { vm.delete(t); confirmDelete = null }) { Text("Löschen") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Abbrechen") } },
        )
    }
}

@Composable
fun TemplateCard(t: FritzTemplate, names: List<String>, enabled: Boolean, onApply: () -> Unit, onDelete: () -> Unit, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.BookmarkBorder, null)
                Spacer(Modifier.width(12.dp))
                Text(t.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete, enabled = enabled) { Icon(Icons.Outlined.Delete, "Löschen") }
            }
            if (t.appliesLabel.isNotEmpty()) Text(t.appliesLabel, style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary)
            val temps = if (t.comfort != null || t.eco != null)
                "Komfort ${t.comfort?.let(HkrSettings::label) ?: "–"} · Absenk ${t.eco?.let(HkrSettings::label) ?: "–"}" else null
            temps?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            (t.plan ?: de.smarty.fritz.data.fritz.WeekPlan().takeIf { "hkr_time_table" in t.applies })?.let { p ->
                de.smarty.fritz.ui.plan.PlanPreview(de.smarty.fritz.ui.plan.PlanDraft(p, t.comfort ?: 7.5f, t.eco ?: 7.5f),
                    Modifier.padding(vertical = 4.dp), showTemperatures = false)
            }
            Text(names.joinToString(", ").ifEmpty { "Keine Thermostate" }, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            FilledTonalButton(onClick = onApply, enabled = enabled && names.isNotEmpty(), modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Anwenden")
            }
        }
    }
}

