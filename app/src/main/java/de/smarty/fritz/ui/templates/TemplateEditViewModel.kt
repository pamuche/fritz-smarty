package de.smarty.fritz.ui.templates

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.FritzTemplate
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.ui.plan.PlanDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TemplateEditState(
    val loading: Boolean = true,
    val original: FritzTemplate? = null,
    val thermostats: List<Thermostat> = emptyList(),
    val name: String = "",
    val deviceIds: Set<String> = emptySet(),
    val draft: PlanDraft = PlanDraft.DEFAULT,
    /** Store Komfort/Absenk in the Vorlage (otherwise each thermostat keeps its own). */
    val withTemps: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
    val done: String? = null,
) {
    val isNew get() = original == null
    val canSave get() = !saving && name.isNotBlank() && deviceIds.isNotEmpty()
}

/** Create a new Vorlage ([templateId] = null) or edit an existing one (re-created on save). */
class TemplateEditViewModel(private val fritz: FritzClient, private val templateId: String?) : ViewModel() {
    private val _state = MutableStateFlow(TemplateEditState())
    val state: StateFlow<TemplateEditState> = _state

    init { load() }

    fun load() {
        _state.update { it.copy(loading = true) }
        viewModelScope.launch {
            runCatching {
                val th = fritz.thermostats()
                val t = templateId?.let { id -> fritz.templates().first { it.id == id } }
                _state.update { s ->
                    if (t == null) s.copy(loading = false, thermostats = th, deviceIds = th.map { it.id }.toSet())
                    else s.copy(
                        loading = false, thermostats = th, original = t, name = t.name,
                        deviceIds = th.filter { it.ain in t.deviceAins }.map { it.id }.toSet(),
                        withTemps = t.comfort != null && t.eco != null,
                        draft = PlanDraft(t.plan ?: PlanDraft.DEFAULT.plan, t.comfort ?: PlanDraft.DEFAULT.comfort, t.eco ?: PlanDraft.DEFAULT.eco),
                    )
                }
            }.onFailure { e -> _state.update { it.copy(loading = false, error = "Laden fehlgeschlagen: ${e.message}") } }
        }
    }

    fun setName(n: String) = _state.update { it.copy(name = n) }
    fun toggle(id: String) = _state.update { it.copy(deviceIds = if (id in it.deviceIds) it.deviceIds - id else it.deviceIds + id) }
    fun change(d: PlanDraft) = _state.update { it.copy(draft = d) }
    fun setWithTemps(on: Boolean) = _state.update { it.copy(withTemps = on) }

    fun save() {
        val s = _state.value
        if (!s.canSave) return
        viewModelScope.launch {
            _state.update { it.copy(saving = true) }
            runCatching {
                val ids = s.thermostats.filter { it.id in s.deviceIds }.map { it.id }
                val o = s.original
                val c = s.draft.comfort.takeIf { s.withTemps }
                val e = s.draft.eco.takeIf { s.withTemps }
                if (o == null) fritz.createTemplate(s.name.trim(), ids, s.draft.plan, c, e)
                else fritz.replaceTemplate(o, s.name.trim(), ids, s.draft.plan, c, e)
            }.onSuccess { t ->
                val tempsOk = !s.withTemps || (t.comfort == s.draft.comfort && t.eco == s.draft.eco)
                _state.update { it.copy(done = "Vorlage „${s.name.trim()}“ gespeichert" +
                    if (tempsOk) "" else " – Temperaturen wurden von der FRITZ!Box nicht übernommen") }
            }
                .onFailure { e -> _state.update { it.copy(error = "Speichern fehlgeschlagen: ${e.message}") } }
            _state.update { it.copy(saving = false) }
        }
    }

    fun dismissError() = _state.update { it.copy(error = null) }
}
