package de.smarty.fritz.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.smarty.fritz.data.VacationManager
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.FritzTemplate
import de.smarty.fritz.data.fritz.HkrSettings
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.data.fritz.TemperatureStats
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.ui.plan.PlanDraft
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailState(
    val thermostat: Thermostat? = null,
    val pending: Target? = null,
    val stats: TemperatureStats? = null,
    val error: String? = null,
    val info: String? = null,
    /** The plan currently configured on the box (thermostat or its group). */
    val plan: PlanDraft? = null,
    val planError: String? = null,
    /** Vorlagen that contain a week plan and can be copied onto this thermostat. */
    val templates: List<FritzTemplate> = emptyList(),
    val busy: Boolean = false,
    val refreshing: Boolean = false,
    /** Button lock as configured on the box (immediate), null until read; AHA's devicelock lags until the device syncs. */
    val buttonLock: Boolean? = null,
    /** Vacation as set by this app (null = off). */
    val vacation: de.smarty.fritz.data.VacationStatus? = null,
) {
    val target get() = pending ?: thermostat?.target
}

class DetailViewModel(
    private val fritz: FritzClient,
    vacation: VacationManager,
    private val ain: String,
) : ViewModel() {
    private val _state = MutableStateFlow(DetailState())
    val state: StateFlow<DetailState> = _state
    private var commitJob: Job? = null

    init {
        viewModelScope.launch { vacation.status.collect { v -> _state.update { it.copy(vacation = v) } } }
    }

    suspend fun pollForever() {
        var first = true
        while (true) {
            runCatching {
                val t = fritz.thermostats().first { it.ain == ain }
                val stats = fritz.temperatureStats(ain)
                _state.update { it.copy(thermostat = t, stats = stats ?: it.stats) }
                if (first) { first = false; loadPlan(); loadTemplates() }
            }.onFailure { e -> _state.update { it.copy(error = e.message) } }
            delay(60_000)
        }
    }

    /** Pull-to-refresh: temperatures, chart, plan, Vorlagen, button lock. */
    fun manualRefresh() = viewModelScope.launch {
        _state.update { it.copy(refreshing = true) }
        runCatching {
            val t = fritz.thermostats().first { it.ain == ain }
            val stats = fritz.temperatureStats(ain)
            _state.update { it.copy(thermostat = t, stats = stats ?: it.stats) }
            loadPlan(); loadTemplates()
        }.onSuccess { _state.update { it.copy(info = "Aktualisiert") } }
            .onFailure { e -> _state.update { it.copy(error = "Aktualisieren fehlgeschlagen: ${e.message}") } }
        _state.update { it.copy(refreshing = false) }
    }

    /** Re-read plan and Vorlagen, e.g. after returning from an editor. */
    fun reload() = viewModelScope.launch { loadPlan(); loadTemplates() }

    private suspend fun loadPlan() {
        val th = _state.value.thermostat ?: return
        runCatching { fritz.readSettings(th.id) }
            .onSuccess { s -> _state.update { it.copy(buttonLock = "locklocal" in s.fields) } }
        val owner = th.planOwnerId
        runCatching { fritz.readSettings(owner) }
            .onSuccess { s -> _state.update { it.copy(plan = PlanDraft(s.plan, s.comfort, s.eco), planError = null) } }
            .onFailure { e -> _state.update { it.copy(planError = e.message) } }
    }

    private suspend fun loadTemplates() {
        runCatching { fritz.templates().filter { it.hasPlan } }
            .onSuccess { t -> _state.update { it.copy(templates = t) } }
    }

    /** Copies a Vorlage's week plan onto this thermostat only (not applytemplate); its temperatures stay. */
    fun useTemplate(t: FritzTemplate) {
        val owner = _state.value.thermostat?.planOwnerId ?: return
        val plan = t.plan ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, info = "Übernehme „${t.name}“ …") }
            runCatching {
                fritz.writeSettings(owner, plan)
            }.onSuccess { s ->
                _state.update {
                    it.copy(plan = PlanDraft(s.plan, s.comfort, s.eco),
                        info = "„${t.name}“ übernommen – der Thermostat übernimmt es innerhalb von 15 Minuten")
                }
            }.onFailure { e -> _state.update { it.copy(error = "Übernehmen fehlgeschlagen: ${e.message}") } }
            _state.update { it.copy(busy = false) }
        }
    }

    fun setButtonLock(locked: Boolean) {
        val t = _state.value.thermostat ?: return
        viewModelScope.launch {
            val before = _state.value.buttonLock
            _state.update { it.copy(busy = true, buttonLock = locked) } // optimistic
            runCatching { fritz.setButtonLock(t.id, locked) }
                .onSuccess {
                    _state.update {
                        it.copy(info = if (locked) "Tastensperre ein – wird beim nächsten Abgleich übertragen"
                        else "Tastensperre aus – wird beim nächsten Abgleich übertragen")
                    }
                }
                .onFailure { e ->
                    _state.update { it.copy(buttonLock = before, error = "Tastensperre nicht geändert: ${e.message}") }
                }
            _state.update { it.copy(busy = false) }
        }
    }

    // --- Temperature ---------------------------------------------------------------------------

    fun preview(t: Target) = _state.update { it.copy(pending = t) }

    fun commit(t: Target) {
        preview(t)
        commitJob?.cancel()
        commitJob = viewModelScope.launch {
            delay(600)
            runCatching { fritz.setTarget(ain, t) }
                .onFailure { e ->
                    _state.update { it.copy(pending = null, error = "Temperatur nicht gesetzt – zurückgesetzt (${e.message})") }
                }
            runCatching { fritz.thermostats().first { it.ain == ain } }
                .onSuccess { th -> _state.update { it.copy(thermostat = th) } }
            _state.update { it.copy(pending = null) }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissInfo() = _state.update { it.copy(info = null) }
}
