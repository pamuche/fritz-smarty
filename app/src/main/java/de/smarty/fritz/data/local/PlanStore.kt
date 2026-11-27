package de.smarty.fritz.data.local

import android.content.Context
import de.smarty.fritz.data.fritz.WeekPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Everything needed to undo vacation mode. */
data class VacationBackup(val since: Long, val entries: List<Entry>) {
    data class Entry(val deviceId: String, val ain: String, val name: String, val comfort: Float, val eco: Float, val plan: WeekPlan)
}

/** Vacation backup as JSON in the app's private storage; writes are atomic (temp file + rename). */
class PlanStore(context: Context) {
    private val dir = context.filesDir
    private val vacationFile = File(dir, "vacation_backup.json")

    private val _vacation = MutableStateFlow(loadVacation())
    val vacation: StateFlow<VacationBackup?> = _vacation

    @Synchronized
    fun setVacation(backup: VacationBackup?) {
        if (backup == null) vacationFile.delete()
        else writeAtomic(vacationFile, JSONObject().apply {
            put("since", backup.since)
            put("entries", JSONArray(backup.entries.map { e ->
                JSONObject().put("deviceId", e.deviceId).put("ain", e.ain).put("name", e.name)
                    .put("comfort", e.comfort.toDouble()).put("eco", e.eco.toDouble()).put("plan", e.plan.encode())
            }))
        }.toString())
        _vacation.value = backup
    }

    private fun loadVacation(): VacationBackup? = runCatching {
        val o = JSONObject(vacationFile.readText())
        val a = o.getJSONArray("entries")
        VacationBackup(o.getLong("since"), (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            VacationBackup.Entry(e.getString("deviceId"), e.getString("ain"), e.getString("name"),
                e.getDouble("comfort").toFloat(), e.getDouble("eco").toFloat(), WeekPlan.decode(e.getString("plan")))
        })
    }.getOrNull()

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
