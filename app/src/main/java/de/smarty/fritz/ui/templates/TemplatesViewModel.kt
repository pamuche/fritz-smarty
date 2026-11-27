package de.smarty.fritz.ui.templates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.FritzTemplate
import de.smarty.fritz.data.fritz.Thermostat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TemplatesState(
    val templates: List<FritzTemplate> = emptyList(),
    val thermostats: List<Thermostat> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val info: String? = null,
) {
    fun names(t: FritzTemplate) = t.deviceAins.mapNotNull { a -> thermostats.firstOrNull { it.ain == a }?.name }
}

class TemplatesViewModel(private val fritz: FritzClient) : ViewModel() {
    private val _state = MutableStateFlow(TemplatesState())
    val state: StateFlow<TemplatesState> = _state


    fun manualRefresh() = viewModelScope.launch {
        _state.update { it.copy(refreshing = true) }
        refresh().join()
        _state.update { it.copy(refreshing = false, info = if (it.error == null) "Aktualisiert" else it.info) }
    }

    fun refresh() = viewModelScope.launch {
        runCatching { fritz.thermostats() to fritz.templates() }
            .onSuccess { (th, t) -> _state.update { it.copy(thermostats = th, templates = t, loading = false) } }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    private fun run(start: String, done: String, block: suspend () -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busy = true, info = start) }
        runCatching { block() }
            .onSuccess { _state.update { it.copy(info = done) } }
            .onFailure { e -> _state.update { it.copy(error = e.message) } }
        refresh().join()
        _state.update { it.copy(busy = false) }
    }

    fun apply(t: FritzTemplate) = run("Wende „${t.name}“ an …",
        "„${t.name}“ angewendet – die Thermostate übernehmen es innerhalb von 15 Minuten") { fritz.applyTemplate(t) }

    fun delete(t: FritzTemplate) = run("Lösche „${t.name}“ …", "„${t.name}“ gelöscht") { fritz.deleteTemplate(t) }

    fun showInfo(msg: String) = _state.update { it.copy(info = msg) }

    fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissInfo() = _state.update { it.copy(info = null) }
}
