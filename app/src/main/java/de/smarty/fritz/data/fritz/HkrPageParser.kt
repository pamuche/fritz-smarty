package de.smarty.fritz.data.fritz

/**
 * Parses the thermostat edit page (data.lua, page=home_auto_hkr_edit) of FRITZ!OS 7.x.
 * Kept separate so other FRITZ!OS versions can get their own parser.
 */
object HkrPageParser {
    private val inputRe = Regex("<input[^>]*>")
    private fun attr(tag: String, name: String) = Regex("""\b$name="([^"]*)"""").find(tag)?.groupValues?.get(1)

    fun parse(deviceId: String, html: String): HkrSettings {
        val fields = linkedMapOf<String, String>()
        inputRe.findAll(html).forEach { m ->
            val tag = m.value
            val name = attr(tag, "name") ?: return@forEach
            if (name == "apply" || name == "sid") return@forEach
            val type = attr(tag, "type") ?: ""
            if ((type == "checkbox" || type == "radio") && !Regex("""\bchecked\b""").containsMatchIn(tag)) return@forEach
            if (Regex("""\sdisabled\b""").containsMatchIn(tag)) return@forEach // not submitted by browsers either
            fields[name] = unescape(attr(tag, "value") ?: "on")
        }
        val timer = Regex("""var timerData = (\{"timerControl".*?\});""").find(html)?.groupValues?.get(1)
            ?: throw FritzException("Wochenplan nicht gefunden – FRITZ!OS-Version nicht unterstützt?")
        val control = timer.contains("\"timerControl\":true")
        Regex("""der Gruppe &quot;(.*?)&quot; zugeordnet""").find(html)?.let {
            throw FritzException("Der Wochenplan gehört zur Gruppe „${it.groupValues[1]}“")
        }
        if ("Heiztemp" !in fields) throw FritzException("Komfort-/Absenktemperatur nicht gefunden – FRITZ!OS-Version nicht unterstützt?")
        return HkrSettings(deviceId, fields, WeekPlan.fromPeriods(periods(timer)), control)
    }

    /** Splits the timerPlan array into objects and reads start/end/mode regardless of key order. */
    internal fun periods(json: String): List<WeekPlan.Period> {
        val arr = json.substringAfter("\"timerPlan\":[", "").substringBeforeLast("]")
        val objects = mutableListOf<String>()
        var depth = 0; var start = -1
        arr.forEachIndexed { i, c ->
            if (c == '{') { if (depth == 0) start = i; depth++ }
            if (c == '}') { depth--; if (depth == 0 && start >= 0) objects += arr.substring(start, i + 1) }
        }
        fun part(o: String, key: String): Map<String, Int> {
            val body = Regex("\"$key\":\\{([^}]*)\\}").find(o)?.groupValues?.get(1) ?: return emptyMap()
            return Regex("\"(\\w)\":(\\d+)").findAll(body).associate { it.groupValues[1] to it.groupValues[2].toInt() }
        }
        return objects.map { o ->
            val s = part(o, "start"); val e = part(o, "end")
            val mode = Regex("\"mode\":(\\d+)").find(o)?.groupValues?.get(1)?.toInt() ?: 1
            WeekPlan.Period(s["d"] ?: 0, s["h"] ?: 0, s["m"] ?: 0, e["d"] ?: 0, e["h"] ?: 0, e["m"] ?: 0, mode)
        }
    }

    private fun unescape(s: String) = s.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&amp;", "&")
}
