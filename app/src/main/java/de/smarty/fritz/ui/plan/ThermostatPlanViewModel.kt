package de.smarty.fritz.ui.plan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.smarty.fritz.data.VacationManager
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.Thermostat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ThermostatPlanState(
    val thermostat: Thermostat? = null,
    val saved: PlanDraft? = null,
    val draft: PlanDraft? = null,
    val loadError: String? = null,
    val saving: Boolean = false,
    /** Vacation as set by this app (null = off). */
    val vacation: de.smarty.fritz.data.VacationStatus? = null,
    val error: String? = null,
    val info: String? = null,
    /** Set after a successful save so the screen can close. */
    val done: Boolean = false,
) {
    val dirty get() = draft != null && draft != saved
}

/** Custom week plan of one thermostat (or of its group). */
class ThermostatPlanViewModel(private val fritz: FritzClient, vacation: VacationManager, private val ain: String) : ViewModel() {
    private val _state = MutableStateFlow(ThermostatPlanState())
    val state: StateFlow<ThermostatPlanState> = _state

    init {
        viewModelScope.launch { vacation.status.collect { v -> _state.update { it.copy(vacation = v) } } }
        viewModelScope.launch {
            runCatching {
                val t = fritz.thermostats().first { it.ain == ain }
                val s = fritz.readSettings(t.planOwnerId)
                val d = PlanDraft(s.plan, s.comfort, s.eco)
                _state.update { it.copy(thermostat = t, saved = d, draft = d) }
            }.onFailure { e -> _state.update { it.copy(loadError = e.message) } }
        }
    }

    fun change(d: PlanDraft) = _state.update { it.copy(draft = d) }
    fun discard() = _state.update { it.copy(draft = it.saved) }

    /** Writes the plan to the thermostat (or group); with [templateName] also stores it as a FRITZ!Box Vorlage. */
    fun save(templateName: String? = null) {
        val s = _state.value
        val t = s.thermostat ?: return
        val d = s.draft ?: return
        viewModelScope.launch {
            _state.update { it.copy(saving = true, info = "Speichere …") }
            runCatching {
                if (s.dirty) {
                    if (s.vacation != null) fritz.writeSettings(t.planOwnerId, d.plan) // temperatures stay Aus until return
                    else fritz.writeSettings(t.planOwnerId, d.plan, d.comfort, d.eco)
                }
                if (templateName != null) {
                    // A Vorlage targets devices; for a group use all its members.
                    val ids = t.group?.let { g -> fritz.thermostats().filter { it.group?.id == g.id }.map { it.id } } ?: listOf(t.id)
                    fritz.createTemplate(templateName, ids, d.plan, d.comfort, d.eco)
                }
            }.onSuccess {
                _state.update {
                    it.copy(saved = d, done = true,
                        info = if (templateName != null) "Gespeichert und als Vorlage „$templateName“ gesichert" else "Gespeichert")
                }
            }.onFailure { e -> _state.update { it.copy(error = "Speichern fehlgeschlagen: ${e.message}") } }
            _state.update { it.copy(saving = false) }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
    fun dismissInfo() = _state.update { it.copy(info = null) }
}
