package de.smarty.fritz.data

import android.content.Context
import android.util.Log
import androidx.work.*
import de.smarty.fritz.SmartyApp
import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.HkrSettings
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.data.fritz.WeekPlan
import de.smarty.fritz.data.local.HolidayRecord
import de.smarty.fritz.data.local.PlanStore
import de.smarty.fritz.data.local.SettingsStore
import de.smarty.fritz.data.local.VacationBackup
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** What the UI needs to know about vacation mode. */
data class VacationStatus(val since: Long, val until: Long) {
    val untilDateTime: LocalDateTime get() = LocalDateTime.ofInstant(Instant.ofEpochMilli(until), ZoneId.systemDefault())
    val overdue get() = until <= System.currentTimeMillis()
}

/**
 * Vacation = Komfort and Absenk set to Aus on every thermostat/group, so the week plans keep running but never heat.
 * Unlike FRITZ!OS holiday periods this leaves the buttons on the thermostats usable.
 * The temperatures are backed up on the phone and restored when vacation is switched off – automatically at the
 * return time by a background job (needs the phone in the home network; retries until it succeeds).
 * Week plans are never touched, so plan edits made during the vacation are kept.
 */
class VacationManager(
    private val context: Context,
    private val boxId: String,
    private val fritz: FritzClient,
    private val store: PlanStore,
) {
    private val work get() = if (boxId == SettingsStore.LEGACY_ID) WORK else "$WORK-$boxId"


    val status: Flow<VacationStatus?> = combine(store.vacation, store.holiday) { v, h ->
        v?.let { VacationStatus(it.since, it.until) } ?: h?.let { VacationStatus(it.since, it.until) }
    }

    /** [progress] gets (step, total, text) for the UI. */
    suspend fun activate(thermostats: List<Thermostat>, until: LocalDateTime, progress: (Int, Int, String) -> Unit = { _, _, _ -> }) {
        check(store.vacation.value == null && store.holiday.value == null) { "Urlaub ist bereits aktiv" }
        require(until.isAfter(LocalDateTime.now())) { "Rückkehr muss in der Zukunft liegen" }
        val owners = thermostats.distinctBy { it.planOwnerId }
        val total = owners.size * 2 + 1
        var step = 0
        // 1. Read everything before changing anything.
        val entries = owners.map { t ->
            progress(++step, total, "Sichere Temperaturen: ${t.planOwnerName}")
            val s = fritz.readSettings(t.planOwnerId)
            VacationBackup.Entry(t.planOwnerId, t.planOwnerAin, t.planOwnerName, s.comfort, s.eco)
        }
        val untilMs = until.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        store.setVacation(VacationBackup(System.currentTimeMillis(), untilMs, entries))
        scheduleRestore(untilMs)
        // 2. Switch off. On failure the backup stays, so switching off restores whatever was changed.
        entries.forEach { e ->
            progress(++step, total, "Schalte aus: ${e.name}")
            fritz.writeSettings(e.deviceId, comfort = HkrSettings.OFF, eco = HkrSettings.OFF)
        }
        progress(++step, total, "Alle Thermostate auf Aus")
        thermostats.forEach { fritz.setTarget(it.ain, Target(Target.OFF)) }
    }

    suspend fun deactivate(progress: (Int, Int, String) -> Unit = { _, _, _ -> }) {
        store.holiday.value?.let { removeHolidayPeriods(it, progress) }
        val b = store.vacation.value ?: return
        val remaining = b.entries.toMutableList()
        b.entries.forEachIndexed { i, e ->
            progress(i + 1, b.entries.size, "Stelle Temperaturen wieder her: ${e.name}")
            val s = fritz.writeSettings(e.deviceId, comfort = e.comfort, eco = e.eco)
            // What the (possibly edited) week plan wants right now.
            fritz.setTarget(e.ain, targetNow(s.plan, e.comfort, e.eco))
            remaining -= e
            store.setVacation(if (remaining.isEmpty()) null else b.copy(entries = remaining.toList()))
        }
        WorkManager.getInstance(context).cancelUniqueWork(work)
    }

    /** Cleanup for holiday periods set by the previous app version. */
    private suspend fun removeHolidayPeriods(h: HolidayRecord, progress: (Int, Int, String) -> Unit) {
        val remaining = h.entries.toMutableList()
        h.entries.forEachIndexed { i, e ->
            progress(i + 1, h.entries.size, "Entferne Urlaubszeitraum: ${e.name}")
            val s = fritz.readSettings(e.deviceId)
            val enabled = s.enabledHolidaySlots - e.slot
            val after = fritz.writeSettings(e.deviceId,
                overrides = mapOf("Holiday${e.slot}Enabled" to "0", "HolidayEnabledCount" to enabled.size.toString()),
                verify = { it.fields["Holiday${e.slot}Enabled"] != "1" })
            fritz.setTarget(e.ain, targetNow(after.plan, after.comfort, after.eco))
            remaining -= e
            store.setHoliday(if (remaining.isEmpty()) null else h.copy(entries = remaining.toList()))
        }
    }

    private fun scheduleRestore(untilMs: Long) {
        val delay = (untilMs - System.currentTimeMillis()).coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<RestoreWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
            .setInputData(workDataOf(KEY_BOX to boxId))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(work, ExistingWorkPolicy.REPLACE, req)
    }

    /** Ends the vacation at the return time; retried (every 10 min, growing) until the box is reachable. */
    class RestoreWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result {
            val app = applicationContext as SmartyApp
            // Jobs from the single-box version carry no box id.
            val boxId = inputData.getString(KEY_BOX) ?: SettingsStore.LEGACY_ID
            if (app.settings.box(boxId) == null) return Result.success() // box was deleted
            return runCatching { app.vacation(boxId).deactivate() }
                .fold({ Result.success() }, { e -> Log.w("Smarty", "Urlaub automatisch beenden fehlgeschlagen", e); Result.retry() })
        }
    }

    companion object {
        private const val WORK = "vacation-restore"
        private const val KEY_BOX = "box"

        fun targetNow(plan: WeekPlan, comfort: Float, eco: Float, now: LocalDateTime = LocalDateTime.now()): Target {
            val day = now.dayOfWeek.value - 1
            val slot = now.hour * 4 + now.minute / 15
            val c = if (plan[day, slot]) comfort else eco
            return if (c <= HkrSettings.OFF) Target(Target.OFF)
            else if (c >= HkrSettings.MAX) Target(Target.ON)
            else Target.ofCelsius(c)
        }
    }
}
