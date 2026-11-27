package de.smarty.fritz.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.smarty.fritz.data.fritz.Credentials
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.local.SettingsStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(store: SettingsStore, fritz: FritzClient, canGoBack: Boolean, onDone: () -> Unit) {
    val current = store.credentials.collectAsState().value
    var host by remember { mutableStateOf(current.host) }
    var user by remember { mutableStateOf(current.user) }
    var pass by remember { mutableStateOf(current.password) }
    var status by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("FRITZ!Box-Verbindung") },
            navigationIcon = {
                if (canGoBack) IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Zurück") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    store.save(Credentials(host, user, pass))
                    scope.launch {
                        status = runCatching {
                            fritz.testLogin()
                            val box = fritz.boxInfo()
                            "Verbunden mit ${box.name} (FRITZ!OS ${box.osMajorMinor?.let { "${it.first}.${it.second}" } ?: box.version})"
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
}
