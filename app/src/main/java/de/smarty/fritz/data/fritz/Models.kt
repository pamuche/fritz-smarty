package de.smarty.fritz.data.fritz

/**
 * Thermostat target in AHA "half degrees": 16..56 = 8..28 °C, [OFF] = 253, [ON] = 254.
 */
@JvmInline
value class Target(val raw: Int) {
    val isOff get() = raw == OFF
    val isOn get() = raw == ON
    val celsius: Float? get() = if (raw in MIN..MAX) raw / 2f else null

    fun label(): String = when {
        isOff -> "Aus"
        isOn -> "Max"
        else -> "%.1f°".format(celsius)
    }

    /** Move by n half-degree steps; below 8 °C becomes OFF, above 28 °C becomes ON. */
    fun step(n: Int): Target {
        val base = when { isOff -> MIN - 1; isOn -> MAX + 1; else -> raw }
        val next = (base + n).coerceIn(MIN - 1, MAX + 1)
        return when (next) { MIN - 1 -> Target(OFF); MAX + 1 -> Target(ON); else -> Target(next) }
    }

    companion object {
        const val MIN = 16
        const val MAX = 56
        const val OFF = 253
        const val ON = 254
        fun ofCelsius(c: Float) = Target((c * 2).toInt().coerceIn(MIN, MAX))
    }
}

data class Thermostat(
    val ain: String,          // identifier with spaces removed
    val id: String,           // numeric device id (used by data.lua)
    val name: String,
    val product: String,
    val firmware: String,
    val present: Boolean,
    val celsius: Float?,      // measured incl. offset
    val offset: Float,
    val target: Target,
    val comfort: Target,
    val eco: Target,
    val battery: Int?,
    val batteryLow: Boolean,
    val windowOpen: Boolean,
    val boost: Boolean,
    val holiday: Boolean,
    val summer: Boolean,
    /** Manual access via app/UI disabled on the box → the app must not change the temperature. */
    val locked: Boolean,
    /** Buttons on the thermostat itself are locked ("Tastensperre") – app control still works. */
    val buttonsLocked: Boolean = false,
    val errorCode: Int,
    val nextChangeEpoch: Long?,
    val nextChangeTarget: Target?,
    /** Set when the thermostat belongs to a FRITZ!Box group; the group then owns the week plan. */
    val group: GroupRef? = null,
) {
    /** Device whose settings page holds the week plan: the group if grouped, else the thermostat itself. */
    val planOwnerId get() = group?.id ?: id
    val planOwnerAin get() = group?.ain ?: ain
    val planOwnerName get() = group?.name ?: name
}

data class GroupRef(val id: String, val ain: String, val name: String, val memberNames: List<String>)

/** Temperature history from getbasicdevicestats; [values] are oldest → newest, °C, null = gap. */
data class TemperatureStats(val gridSeconds: Int, val values: List<Float?>)

data class BoxInfo(val name: String, val version: String) {
    /** "149.07.30" → (7, 30) */
    val osMajorMinor: Pair<Int, Int>?
        get() = version.split('.').takeLast(2).mapNotNull { it.toIntOrNull() }
            .takeIf { it.size == 2 }?.let { it[0] to it[1] }
}

class FritzException(message: String, cause: Throwable? = null) : Exception(message, cause)
class FritzAuthException(message: String) : Exception(message)
