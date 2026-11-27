package de.smarty.fritz.data.fritz

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

/** A FRITZ!Box Smart Home "Vorlage". [ain] is what applytemplate needs. */
data class FritzTemplate(
    val id: String,
    val ain: String,
    val name: String,
    /** Thermostat AINs (spaces removed) the template applies to. */
    val deviceAins: List<String>,
    /** e.g. hkr_time_table, hkr_holidays, hkr_summer … */
    val applies: List<String>,
    val comfort: Float? = null,
    val eco: Float? = null,
    /** Week plan stored in the template; null if it doesn't contain one. */
    val plan: WeekPlan? = null,
) {
    val hasPlan get() = plan != null
    /** Parts that the app can't re-create when editing (they'd be lost). */
    val extraParts get() = applies.filter { it != "hkr_time_table" && it != "hkr_temperature" }

    val appliesLabel: String get() = applies.mapNotNull { label(it) }.joinToString(" · ")

    companion object {
        fun label(part: String) = when (part) {
            "hkr_time_table" -> "Zeitschaltung"
            "hkr_holidays" -> "Urlaub"
            "hkr_summer" -> "Heizung aus"
            "hkr_temperature" -> "Temperatur"
            else -> null
        }
    }
}

object TemplateParser {
    fun list(xml: String): List<FritzTemplate> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(xml.byteInputStream(Charsets.UTF_8)).documentElement
        val nodes = root.getElementsByTagName("template")
        return (0 until nodes.length).map { i ->
            val t = nodes.item(i) as Element
            val devs = t.getElementsByTagName("device")
            val name = t.getElementsByTagName("name").item(0)?.textContent?.trim() ?: "?"
            val mask = (t.getElementsByTagName("applymask").item(0) as? Element)?.childNodes
            FritzTemplate(
                id = t.getAttribute("id"),
                ain = t.getAttribute("identifier").replace(" ", ""),
                name = name,
                deviceAins = (0 until devs.length).map { (devs.item(it) as Element).getAttribute("identifier").replace(" ", "") },
                applies = mask?.let { m -> (0 until m.length).mapNotNull { (m.item(it) as? Element)?.tagName } }.orEmpty(),
            )
        }
    }

    data class Details(val comfort: Float?, val eco: Float?, val plan: WeekPlan?)

    private val DAYS = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

    /** Komfort/Absenk and week plan per template id from the web UI's sh_organize/sh_templ JSON. */
    fun details(json: String): Map<String, Details> {
        val templates = JSONObject(json).optJSONObject("data")?.optJSONArray("templates") ?: JSONArray()
        return (0 until templates.length()).associate { i ->
            val t = templates.getJSONObject(i)
            val skill = t.optJSONArray("skills")?.optJSONObject(0)
            var comfort: Float? = null
            var eco: Float? = null
            skill?.optJSONArray("presets")?.let { p ->
                for (k in 0 until p.length()) {
                    val o = p.getJSONObject(k)
                    when (o.optString("name")) {
                        "UPPER_TEMPERATURE" -> comfort = o.optDouble("temperature").toFloat()
                        "LOWER_TEMPERATURE" -> eco = o.optDouble("temperature").toFloat()
                    }
                }
            }
            var plan: WeekPlan? = null
            val schedules = skill?.optJSONObject("timeControl")?.optJSONArray("timeSchedules")
            if (schedules != null) for (k in 0 until schedules.length()) {
                val s = schedules.getJSONObject(k)
                if (s.optString("name") == "TEMPERATURE" && s.optString("kind") == "WEEKLY_TIMETABLE") {
                    plan = planFromActions(s.optJSONArray("actions") ?: JSONArray())
                }
            }
            t.get("id").toString() to Details(comfort, eco, plan)
        }
    }

    /** Switch points ("WED 12:30 → UPPER") → 7×96 grid; state holds until the next point, wrapping over the week. */
    internal fun planFromActions(actions: JSONArray): WeekPlan {
        val points = (0 until actions.length()).mapNotNull { i ->
            val a = actions.getJSONObject(i)
            if (!a.optBoolean("isEnabled", true)) return@mapNotNull null
            val ts = a.optJSONObject("timeSetting") ?: return@mapNotNull null
            val day = DAYS.indexOf(ts.optString("dayOfWeek")).takeIf { it >= 0 } ?: return@mapNotNull null
            val (h, m) = ts.optJSONObject("time")?.optString("startTime")?.split(":")?.let { it[0].toInt() to it[1].toInt() }
                ?: return@mapNotNull null
            // Wizard-made Vorlagen store SET_ON/SET_OFF (= Komfort/Absenk); web-UI copies of devices store presets.
            val desc = a.optJSONObject("description")
            val comfort = when (desc?.optString("action")) {
                "SET_ON" -> true
                "SET_OFF" -> false
                else -> desc?.optJSONObject("presetTemperature")?.optString("name") == "UPPER_TEMPERATURE"
            }
            (day * WeekPlan.PER_DAY + h * 4 + m / 15) to comfort
        }.sortedBy { it.first }
        if (points.isEmpty()) return WeekPlan()
        val slots = BooleanArray(WeekPlan.SLOTS)
        var state = points.last().second // wraps from the end of the week
        var p = 0
        for (i in 0 until WeekPlan.SLOTS) {
            while (p < points.size && points[p].first == i) { state = points[p].second; p++ }
            slots[i] = state
        }
        return WeekPlan.decode(slots.joinToString("") { if (it) "1" else "0" })
    }
}
