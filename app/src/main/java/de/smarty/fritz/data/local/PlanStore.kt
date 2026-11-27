package de.smarty.fritz.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Temperatures to restore after vacation (Komfort/Absenk are set to Aus while away). */
data class VacationBackup(val since: Long, val until: Long, val entries: List<Entry>) {
    data class Entry(val deviceId: String, val ain: String, val name: String, val comfort: Float, val eco: Float)
}

/** Holiday periods set by an earlier app version – only kept so they can be removed. */
data class HolidayRecord(val since: Long, val until: Long, val entries: List<Entry>) {
    data class Entry(val deviceId: String, val ain: String, val name: String, val slot: Int)
}

/** Vacation state of one box as JSON in the app's private storage; writes are atomic (temp file + rename). */
class PlanStore(context: Context, boxId: String) {
    private val suffix = if (boxId == SettingsStore.LEGACY_ID) "" else "-$boxId"
    private val vacationFile = File(context.filesDir, "vacation$suffix.json")
    private val holidayFile = File(context.filesDir, "holiday$suffix.json")

    private val _vacation = MutableStateFlow(loadVacation())
    val vacation: StateFlow<VacationBackup?> = _vacation

    private val _holiday = MutableStateFlow(loadHoliday())
    val holiday: StateFlow<HolidayRecord?> = _holiday

    @Synchronized
    fun setVacation(b: VacationBackup?) {
        if (b == null) vacationFile.delete()
        else writeAtomic(vacationFile, JSONObject().put("since", b.since).put("until", b.until)
            .put("entries", JSONArray(b.entries.map {
                JSONObject().put("deviceId", it.deviceId).put("ain", it.ain).put("name", it.name)
                    .put("comfort", it.comfort.toDouble()).put("eco", it.eco.toDouble())
            })).toString())
        _vacation.value = b
    }

    @Synchronized
    fun setHoliday(r: HolidayRecord?) {
        if (r == null) holidayFile.delete()
        else writeAtomic(holidayFile, JSONObject().put("since", r.since).put("until", r.until)
            .put("entries", JSONArray(r.entries.map {
                JSONObject().put("deviceId", it.deviceId).put("ain", it.ain).put("name", it.name).put("slot", it.slot)
            })).toString())
        _holiday.value = r
    }

    private fun loadVacation(): VacationBackup? = runCatching {
        val o = JSONObject(vacationFile.readText())
        val a = o.getJSONArray("entries")
        VacationBackup(o.getLong("since"), o.getLong("until"), (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            VacationBackup.Entry(e.getString("deviceId"), e.getString("ain"), e.getString("name"),
                e.getDouble("comfort").toFloat(), e.getDouble("eco").toFloat())
        })
    }.getOrNull()

    private fun loadHoliday(): HolidayRecord? = runCatching {
        val o = JSONObject(holidayFile.readText())
        val a = o.getJSONArray("entries")
        HolidayRecord(o.getLong("since"), o.getLong("until"), (0 until a.length()).map { i ->
            val e = a.getJSONObject(i)
            HolidayRecord.Entry(e.getString("deviceId"), e.getString("ain"), e.getString("name"), e.getInt("slot"))
        })
    }.getOrNull()

    private fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
    }
}
