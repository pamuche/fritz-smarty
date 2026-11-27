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
    /** When vacation mode was switched on (epoch ms), null = off. */
    val vacationSince: Long? = null,
) {
    fun targetOf(t: Thermostat) = pending[t.ain] ?: t.target
    val vacationActive get() = vacationSince != null
}

class OverviewViewModel(private val fritz: FritzClient, private val vacation: VacationManager) : ViewModel() {
    private val _state = MutableStateFlow(OverviewState())
    val state: StateFlow<OverviewState> = _state
    private val commitJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            vacation.backup.collect { b -> _state.update { it.copy(vacationSince = b?.since) } }
        }
    }

    fun refresh() = viewModelScope.launch {
        runCatching { fritz.thermostats() }
            .onSuccess { list -> _state.update { it.copy(thermostats = list, loading = false, error = null) } }
            .onFailure { e -> _state.update { it.copy(loading = false, error = e.message) } }
    }

    /** Poll while the screen is visible (called from a LaunchedEffect). */
    suspend fun pollForever(intervalMs: Long = 30_000) {
        while (true) { refresh().join(); delay(intervalMs) }
    }

    fun preview(ain: String, target: Target) = _state.update { it.copy(pending = it.pending + (ain to target)) }

    fun commit(ain: String, target: Target) {
        preview(ain, target)
        commitJobs[ain]?.cancel()
        commitJobs[ain] = viewModelScope.launch {
            delay(600) // debounce rapid successive drags
            runCatching { fritz.setTarget(ain, target) }
                .onFailure { e -> _state.update { it.copy(error = "Temperatur konnte nicht gesetzt werden: ${e.message}") } }
            refresh().join()
            _state.update { it.copy(pending = it.pending - ain) }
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

    fun setVacation(on: Boolean) = viewModelScope.launch {
        val list = _state.value.thermostats
        _state.update {
            it.copy(busy = true, info = if (on) "Sichere Wochenpläne und schalte alle Thermostate dauerhaft aus …"
            else "Stelle Wochenpläne und Temperaturen wieder her …")
        }
        runCatching { if (on) vacation.activate(list) else vacation.restore() }
            .onSuccess {
                _state.update {
                    it.copy(info = if (on) "Urlaub aktiv – alle Thermostate aus, Wochenpläne gesichert"
                    else "Willkommen zurück – Wochenpläne wiederhergestellt")
                }
            }
            .onFailure { e ->
                _state.update {
                    it.copy(error = (if (on) "Urlaub einschalten" else "Wiederherstellen") +
                        " fehlgeschlagen: ${e.message}. Die Sicherung bleibt erhalten – bitte erneut versuchen.")
                }
            }
        refresh().join()
        _state.update { it.copy(busy = false) }
    }

    fun dismissInfo() = _state.update { it.copy(info = null) }

    fun dismissError() = _state.update { it.copy(error = null) }
}
