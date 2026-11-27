package de.smarty.fritz.data.fritz

/**
 * A FRITZ!Box heating week plan: 7 days × 96 quarter-hours, each slot either Komfort (true)
 * or Absenk (false). Day 0 = Monday (matches the box's day bit 0).
 */
class WeekPlan(private val slots: BooleanArray = BooleanArray(SLOTS)) {
    init { require(slots.size == SLOTS) }

    operator fun get(day: Int, slot: Int) = slots[day * PER_DAY + slot]
    fun isComfort(index: Int) = slots[index]

    fun with(day: Int, from: Int, toExclusive: Int, comfort: Boolean): WeekPlan {
        val c = slots.copyOf()
        for (s in from.coerceAtLeast(0) until toExclusive.coerceAtMost(PER_DAY)) c[day * PER_DAY + s] = comfort
        return WeekPlan(c)
    }

    fun copyDay(from: Int, to: Collection<Int>): WeekPlan {
        val c = slots.copyOf()
        to.forEach { d -> System.arraycopy(slots, from * PER_DAY, c, d * PER_DAY, PER_DAY) }
        return WeekPlan(c)
    }

    val isEmpty get() = slots.none { it }

    /** Comfort periods of one day as (startSlot, endSlotExclusive). */
    fun periods(day: Int): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var start = -1
        for (s in 0..PER_DAY) {
            val on = s < PER_DAY && this[day, s]
            if (on && start < 0) start = s
            if (!on && start >= 0) { out += start until s; start = -1 }
        }
        return out
    }

    /**
     * Form fields for data.lua, same algorithm as the FRITZ!Box web UI (graphicalTimer.js):
     * every switch point "HHMM;mode" collects the days it applies to as a bitmask.
     */
    fun toFormFields(): Map<String, String> {
        if (slots.all { it }) return mapOf("timer_complete" to "1")
        if (isEmpty) return emptyMap()
        val points = linkedMapOf<String, Int>()
        for (i in 0 until SLOTS) {
            val prev = slots[(i - 1 + SLOTS) % SLOTS]
            if (slots[i] != prev) {
                val day = i / PER_DAY
                val slot = i % PER_DAY
                val key = "%02d%02d;%d".format(slot / 4, slot % 4 * 15, if (slots[i]) 1 else 0)
                points[key] = (points[key] ?: 0) or (1 shl day)
            }
        }
        return points.entries.withIndex().associate { (i, e) -> "timer_item_$i" to "${e.key};${e.value}" }
    }

    fun encode(): String = slots.joinToString("") { if (it) "1" else "0" }

    override fun equals(other: Any?) = other is WeekPlan && other.slots.contentEquals(slots)
    override fun hashCode() = slots.contentHashCode()

    companion object {
        const val PER_DAY = 96
        const val SLOTS = 7 * PER_DAY
        val DAY_NAMES = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

        fun decode(s: String) = WeekPlan(BooleanArray(SLOTS) { s.getOrNull(it) == '1' })

        /** Parses the web UI's `timerPlan` entries (start/end {d,h,m}, mode 1 = Komfort). */
        fun fromPeriods(periods: List<Period>): WeekPlan {
            val slots = BooleanArray(SLOTS)
            periods.filter { it.mode == 1 }.forEach { p ->
                val a = p.startIndex; val b = p.endIndex
                if (a >= b) { for (i in a until SLOTS) slots[i] = true; for (i in 0 until b) slots[i] = true }
                else for (i in a until b) slots[i] = true
            }
            return WeekPlan(slots)
        }
    }

    data class Period(val startDay: Int, val startH: Int, val startM: Int, val endDay: Int, val endH: Int, val endM: Int, val mode: Int) {
        val startIndex get() = startDay * PER_DAY + startH * 4 + startM / 15
        val endIndex get() = endDay * PER_DAY + endH * 4 + endM / 15
    }
}

/**
 * Settings of one thermostat as shown on the box's edit page. [fields] holds every form value so a
 * save can re-send everything unchanged except what we edit. Temperatures in °C: 7.5 = Aus, 28.5 = Max.
 */
data class HkrSettings(
    val deviceId: String,
    val fields: Map<String, String>,
    val plan: WeekPlan,
    val timerControl: Boolean,
) {
    /** Holiday period slots 1..4 that are switched on. */
    val enabledHolidaySlots: List<Int> get() = (1..4).filter { fields["Holiday${it}Enabled"] == "1" }
    /** A slot exists on this page and is free. */
    val freeHolidaySlot: Int? get() = (1..4).firstOrNull { "Holiday${it}ID" in fields && fields["Holiday${it}Enabled"] != "1" }

    val comfort: Float get() = fields["Heiztemp"]?.toFloatOrNull() ?: OFF
    val eco: Float get() = fields["Absenktemp"]?.toFloatOrNull() ?: OFF

    companion object {
        const val OFF = 7.5f
        const val MAX = 28.5f
        fun label(c: Float) = when {
            c <= OFF -> "Aus"
            c >= MAX -> "Max"
            else -> "%.1f°".format(c)
        }
    }
}
