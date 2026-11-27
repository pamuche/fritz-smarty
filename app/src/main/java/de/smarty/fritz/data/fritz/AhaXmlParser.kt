package de.smarty.fritz.data.fritz

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

object AhaXmlParser {
    private fun parse(xml: String): Element =
        DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(xml.byteInputStream(Charsets.UTF_8)).documentElement

    private fun Element.child(name: String): Element? {
        val nodes = childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n is Element && n.tagName == name) return n
        }
        return null
    }
    private fun Element.text(name: String): String? = child(name)?.textContent?.trim()
    private fun Element.int(name: String): Int? = text(name)?.toIntOrNull()

    /** Only devices with the thermostat bit (HKR, bit 6 = 64) are returned. */
    fun thermostats(xml: String): List<Thermostat> {
        val root = parse(xml)
        val nodes = root.getElementsByTagName("device")
        return (0 until nodes.length).mapNotNull { i ->
            val d = nodes.item(i) as Element
            val mask = d.getAttribute("functionbitmask").toIntOrNull() ?: 0
            if (mask and 64 == 0) return@mapNotNull null
            val hkr = d.child("hkr") ?: return@mapNotNull null
            val temp = d.child("temperature")
            val next = hkr.child("nextchange")
            Thermostat(
                ain = d.getAttribute("identifier").replace(" ", ""),
                id = d.getAttribute("id"),
                name = d.text("name") ?: "?",
                product = d.getAttribute("productname"),
                firmware = d.getAttribute("fwversion"),
                present = d.int("present") == 1,
                celsius = temp?.int("celsius")?.div(10f),
                offset = (temp?.int("offset") ?: 0) / 10f,
                target = Target(hkr.int("tsoll") ?: Target.OFF),
                comfort = Target(hkr.int("komfort") ?: Target.OFF),
                eco = Target(hkr.int("absenk") ?: Target.OFF),
                battery = hkr.int("battery") ?: d.int("battery"),
                batteryLow = hkr.int("batterylow") == 1,
                windowOpen = hkr.int("windowopenactiv") == 1,
                boost = hkr.int("boostactive") == 1,
                holiday = hkr.int("holidayactive") == 1,
                summer = hkr.int("summeractive") == 1,
                locked = hkr.int("lock") == 1,
                buttonsLocked = hkr.int("devicelock") == 1,
                errorCode = hkr.int("errorcode") ?: 0,
                nextChangeEpoch = next?.int("endperiod")?.toLong()?.takeIf { it > 0 },
                nextChangeTarget = next?.int("tchange")?.let(::Target),
            )
        }
    }

    /** Thermostat groups (<group> with HKR bit) → member device id → group. */
    fun groupsByMember(xml: String, names: Map<String, String>): Map<String, GroupRef> {
        val root = parse(xml)
        val nodes = root.getElementsByTagName("group")
        val out = mutableMapOf<String, GroupRef>()
        for (i in 0 until nodes.length) {
            val g = nodes.item(i) as Element
            val mask = g.getAttribute("functionbitmask").toIntOrNull() ?: 0
            if (mask and 64 == 0) continue
            val members = g.child("groupinfo")?.text("members")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val ref = GroupRef(g.getAttribute("id"), g.getAttribute("identifier").replace(" ", ""),
                g.text("name") ?: "Gruppe", members.mapNotNull { names[it] })
            members.forEach { out[it] = ref }
        }
        return out
    }

    /** getbasicdevicestats: AVM lists the newest value first; "-" marks gaps. */
    fun temperatureStats(xml: String): TemperatureStats? {
        val root = parse(xml)
        val temp = root.getElementsByTagName("temperature").item(0) as? Element ?: return null
        val stats = temp.getElementsByTagName("stats").item(0) as? Element ?: return null
        val values = stats.textContent.trim().split(',')
            .map { it.trim().toIntOrNull()?.div(10f) }
            .reversed()
        return TemperatureStats(stats.getAttribute("grid").toIntOrNull() ?: 900, values)
    }

    fun boxInfo(xml: String): BoxInfo {
        val root = parse(xml)
        fun tag(n: String) = root.getElementsByTagNameNS("*", n).item(0)?.textContent?.trim()
            ?: root.getElementsByTagName("j:$n").item(0)?.textContent?.trim() ?: ""
        return BoxInfo(tag("Name"), tag("Version"))
    }
}
