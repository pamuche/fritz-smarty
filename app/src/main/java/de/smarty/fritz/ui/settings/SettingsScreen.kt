package de.smarty.fritz.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Credentials
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.local.Box
import de.smarty.fritz.data.local.SettingsStore
import kotlinx.coroutines.launch

/** All configured boxes: tap to edit, check mark = active. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxListScreen(store: SettingsStore, onBack: () -> Unit, onEdit: (Box?) -> Unit) {
    val boxes by store.boxes.collectAsState()
    val activeId by store.activeId.collectAsState()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("FRITZ!Boxen") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onEdit(null) }, icon = { Icon(Icons.Outlined.Add, null) },
                text = { Text("Box hinzufügen") })
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            items(boxes, key = { it.id }) { b ->
                ListItem(
                    headlineContent = { Text(b.label) },
                    supportingContent = { Text("${b.credentials.user} @ ${b.credentials.host}") },
                    leadingContent = { Icon(Icons.Outlined.Router, null) },
                    trailingContent = {
                        if (b.id == activeId) Icon(Icons.Outlined.CheckCircle, "Aktiv", tint = MaterialTheme.colorScheme.primary)
                    },
                    modifier = Modifier.clickable { onEdit(b) },
                )
            }
        }
    }
}

/** Add ([box] = null) or edit one box. On a successful test login it is saved and made the active box. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    store: SettingsStore,
    box: Box?,
    client: (String) -> FritzClient,
    canGoBack: Boolean,
    onDone: () -> Unit,
) {
    var name by remember { mutableStateOf(box?.name.orEmpty()) }
    var host by remember { mutableStateOf(box?.credentials?.host ?: "fritz.box") }
    var user by remember { mutableStateOf(box?.credentials?.user.orEmpty()) }
    var pass by remember { mutableStateOf(box?.credentials?.password.orEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (box == null) "Neue FRITZ!Box" else "FRITZ!Box-Verbindung") },
            navigationIcon = {
                if (canGoBack) IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") }
            },
            actions = {
                if (box != null && store.boxes.collectAsState().value.size > 1)
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Entfernen") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Name (z. B. Zuhause)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(host, { host = it }, label = { Text("Host") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("Benutzer") }, singleLine = true,
                modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text("Passwort") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            Text("Der Benutzer braucht die Berechtigung „Smart Home“; für Wochenpläne zusätzlich „FRITZ!Box Einstellungen“.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                enabled = !testing && user.isNotBlank() && pass.isNotEmpty(),
                onClick = {
                    testing = true; status = null
                    scope.launch {
                        // Test first, so a typo never replaces working settings of an existing box.
                        val creds = Credentials(host.trim().ifBlank { "fritz.box" }, user.trim(), pass)
                        val probe = FritzClient(credentials = { creds })
                        status = runCatching {
                            probe.testLogin()
                            val info = probe.boxInfo()
                            val id = store.save(box?.id, name.ifBlank { info.name }, creds)
                            client(id).invalidate()
                            store.select(id)
                            "Verbunden mit ${info.name} (FRITZ!OS ${info.osMajorMinor?.let { "${it.first}.${it.second}" } ?: info.version})"
                        }.getOrElse { "Fehlgeschlagen: ${it.message}" }
                        testing = false
                        if (status!!.startsWith("Verbunden")) onDone()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (testing) "Verbinde…" else "Speichern & verbinden") }
            status?.let { Text(it, color = if (it.startsWith("Fehlgeschlagen")) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
        }
    }

    if (confirmDelete && box != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("${box.label} entfernen?") },
        text = { Text("Die Zugangsdaten werden vom Telefon gelöscht. Ein laufender Urlaub dieser Box wird nicht mehr automatisch beendet.") },
        confirmButton = { TextButton(onClick = { store.delete(box.id); confirmDelete = false; onDone() }) { Text("Entfernen") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Abbrechen") } },
    )
}
