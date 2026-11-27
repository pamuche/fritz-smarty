package de.smarty.fritz.data

import de.smarty.fritz.data.fritz.FritzClient
import de.smarty.fritz.data.fritz.HkrSettings
import de.smarty.fritz.data.fritz.Target
import de.smarty.fritz.data.fritz.Thermostat
import de.smarty.fritz.data.fritz.WeekPlan
import de.smarty.fritz.data.local.PlanStore
import de.smarty.fritz.data.local.VacationBackup
import java.time.LocalDateTime

/**
 * Vacation = Komfort and Absenk set to "Aus" on every thermostat, so the week plans keep running but never heat.
 * The plans and temperatures are backed up locally first; the backup is only deleted after a complete restore.
 */
class VacationManager(private val fritz: FritzClient, private val store: PlanStore) {
    val backup get() = store.vacation

    suspend fun activate(thermostats: List<Thermostat>) {
        check(store.vacation.value == null) { "Urlaub ist bereits aktiv" }
        // 1. Read everything before changing anything.
        val owners = thermostats.distinctBy { it.planOwnerId }
        val entries = owners.map { t ->
            val s = fritz.readSettings(t.planOwnerId)
            VacationBackup.Entry(t.planOwnerId, t.planOwnerAin, t.planOwnerName, s.comfort, s.eco, s.plan)
        }
        store.setVacation(VacationBackup(System.currentTimeMillis(), entries))
        // 2. Switch off. If something fails, the backup stays and "restore" can still be used.
        entries.forEach { e ->
            fritz.writeSettings(e.deviceId, comfort = HkrSettings.OFF, eco = HkrSettings.OFF)
            fritz.setTarget(e.ain, Target(Target.OFF)) // group AIN switches all members
        }
        thermostats.forEach { fritz.setTarget(it.ain, Target(Target.OFF)) }
    }

    suspend fun restore() {
        val b = store.vacation.value ?: return
        b.entries.forEach { e ->
            fritz.writeSettings(e.deviceId, plan = e.plan, comfort = e.comfort, eco = e.eco)
            // Set the temperature that the plan wants right now, not just at the next switch time.
            fritz.setTarget(e.ain, targetNow(e.plan, e.comfort, e.eco))
        }
        store.setVacation(null)
    }

    companion object {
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
