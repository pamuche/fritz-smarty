package de.smarty.fritz.ui.overview

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.smarty.fritz.data.VacationManager
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.data.fritz.Thermostat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class OverviewState(
    val thermostats: List<Thermostat> = emptyList(),
    /** Optimistic targets while a drag/commit is in flight. */
    val pending: Map<String, Target> = emptyMap(),
    val loading: Boolean = true,
    val error: String? = null,
    /** Short feedback shown after pressing a switch. */
    val info: String? = null,
    val busy: Boolean = false,
    /** Manual pull-to-refresh in progress (keeps the spinner visible). */
    val refreshing: Boolean = false,
    /** Running vacation switch: (fraction 0..1, text); null = idle. */
    val vacationProgress: Pair<Float, String>? = null,
    /** Vacation mode state, null = off. */
    val vacation: de.smarty.fritz.data.VacationStatus? = null,
    /** Vorlagen that target at least one thermostat. */
    val templates: List<de.smarty.fritz.data.fritz.FritzTemplate> = emptyList(),
    /** Template id currently being applied. */
    val applying: String? = null,
) {
    fun names(t: de.smarty.fritz.data.fritz.FritzTemplate) =
        t.deviceAins.mapNotNull { a -> thermostats.firstOrNull { it.ain == a }?.name }
    fun targetOf(t: Thermostat) = pending[t.ain] ?: t.target
    val vacationActive get() = vacation != null
}

class OverviewViewModel(private val fritz: FritzClient, private val vacation: VacationManager) : ViewModel() {
    private val _state = MutableStateFlow(OverviewState())
    val state: StateFlow<OverviewState> = _state
    private val commitJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            vacation.status.collect { v -> _state.update { it.copy(vacation = v) } }
        }
    }

    fun manualRefresh() = viewModelScope.launch {
        _state.update { it.copy(refreshing = true) }
        refresh().join()
        loadTemplates()
        _state.update { it.copy(refreshing = false, info = if (it.error == null) "Aktualisiert" else it.info) }
    }

    fun refresh() = viewModelScope.launch {
        runCatching { fritz.thermostats() }
            .onSuccess { list -> _state.update { it.copy(thermostats = list, loading = false, error = null) } }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    /** Templates change rarely and cost two requests: loaded at start, on pull-to-refresh and after applying. */
    private suspend fun loadTemplates() {
        runCatching { fritz.templates() }.onSuccess { list ->
            _state.update { s -> s.copy(templates = list.filter { it.deviceAins.isNotEmpty() }) }
        }
    }

    fun applyTemplate(t: de.smarty.fritz.data.fritz.FritzTemplate) = viewModelScope.launch {
        _state.update { it.copy(applying = t.id, info = "Wende „${t.name}“ an …") }
        runCatching { fritz.applyTemplate(t) }
            .onSuccess { _state.update { it.copy(info = "„${t.name}“ angewendet – die Thermostate übernehmen es innerhalb von 15 Minuten") } }
            .onFailure { e -> _state.update { it.copy(error = "Anwenden fehlgeschlagen: ${e.message}") } }
        refresh().join()
        _state.update { it.copy(applying = null) }
    }

    /** Poll while the screen is visible; restarted (with a fresh Vorlagen load) each time it comes back. */
    suspend fun pollForever(intervalMs: Long = 30_000) {
        viewModelScope.launch { loadTemplates() }
        while (true) { refresh().join(); delay(intervalMs) }
    }

    fun preview(ain: String, target: Target) = _state.update { it.copy(pending = it.pending + (ain to target)) }

    fun commit(ain: String, target: Target) {
        preview(ain, target)
        commitJobs[ain]?.cancel()
        commitJobs[ain] = viewModelScope.launch {
            delay(600) // debounce rapid successive drags
            val ok = runCatching { fritz.setTarget(ain, target) }
                .onFailure { e ->
                    // Snap the card back to the value the box really has, right away.
                    _state.update {
                        it.copy(pending = it.pending - ain,
                            error = "Temperatur nicht gesetzt – zurückgesetzt (${e.message})")
                    }
                }.isSuccess
            refresh().join()
            if (ok) _state.update { it.copy(pending = it.pending - ain) }
        }
    }

    /** Sets every thermostat to OFF once; the week plan takes over again at its next switch time. */
    fun allOffNow() = viewModelScope.launch {
        val s = _state.value
        _state.update { it.copy(busy = true, info = "Schalte alle Thermostate aus …") }
        runCatching { s.thermostats.forEach { fritz.setTarget(it.ain, Target(Target.OFF)) } }
            .onSuccess { _state.update { it.copy(info = "Alle aus – bis zur nächsten Schaltzeit im Wochenplan") } }
            .onFailure { e -> _state.update { it.copy(error = "Schalten fehlgeschlagen: ${e.message}") } }
        refresh().join()
        _state.update { it.copy(busy = false) }
    }

    /** [until] = return time when switching on; null when switching off. */
    fun setVacation(until: java.time.LocalDateTime?) = viewModelScope.launch {
        val on = until != null
        val list = _state.value.thermostats
        _state.update { it.copy(busy = true) }
        val progress = { step: Int, total: Int, text: String ->
            _state.update { it.copy(vacationProgress = step.toFloat() / total to "$step von $total: $text") }
        }
        _state.update { it.copy(vacationProgress = 0f to if (on) "Starte Urlaub …" else "Beende Urlaub …") }
        runCatching { if (until != null) vacation.activate(list, until, progress) else vacation.deactivate(progress) }
            .onSuccess {
                _state.update {
                    it.copy(info = if (on) "Urlaub aktiv – Heizung aus bis ${VacationFormat.format(until!!)}"
                    else "Urlaub beendet – Temperaturen wiederhergestellt")
                }
            }
            .onFailure { e ->
                _state.update {
                    it.copy(error = (if (on) "Urlaub starten" else "Urlaub beenden") +
                        " fehlgeschlagen: ${e.message}. Die Sicherung bleibt erhalten – Schalter aus stellt wieder her.")
                }
            }
        _state.update { it.copy(vacationProgress = null) }
        refresh().join()
        _state.update { it.copy(busy = false) }
    }

    fun dismissInfo() = _state.update { it.copy(info = null) }

    fun dismissError() = _state.update { it.copy(error = null) }
}

object VacationFormat {
    private val fmt = java.time.format.DateTimeFormatter.ofPattern("EE dd.MM.yyyy, HH:mm 'Uhr'", java.util.Locale.GERMAN)
    fun format(t: java.time.LocalDateTime): String = fmt.format(t)
}
