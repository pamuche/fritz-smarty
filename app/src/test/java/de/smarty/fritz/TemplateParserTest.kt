package de.smarty.fritz

import de.smarty.fritz.data.fritz.TemplateParser
import org.junit.Assert.*
import org.junit.Test

class TemplateParserTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource(n).readText()

    @Test fun listsTemplatesWithDevicesAndApplyMask() {
        val t = TemplateParser.list(res("templates_730.xml")).single()
        assertEquals("popo", t.name)
        assertEquals("tmp545AAE-42E586B8A", t.ain)
        assertEquals(4, t.deviceAins.size)
        assertEquals("Urlaub · Zeitschaltung", t.appliesLabel)
    }

    @Test fun readsPresetsAndPlanFromWebUiJson() {
        val d = TemplateParser.details(res("sh_templ_730.json")).getValue("60100")
        assertEquals(21f, d.comfort)
        assertEquals(16f, d.eco)
        val plan = d.plan!!
        // WED 12:30 → Komfort, 12:45 → Absenk  ⇒ exactly one quarter-hour (slot 50) on Wednesday
        assertEquals(listOf(50 until 51), plan.periods(2))
        // THU 12:30 → 19:45 Komfort
        assertEquals(listOf(50 until 79), plan.periods(3))
        assertTrue(plan.periods(0).isEmpty())
    }

    @Test fun wizardTemplatesUseOnOffActions() {
        val actions = org.json.JSONArray("""[{"isEnabled":true,"timeSetting":{"time":{"startTime":"06:00:00"},"dayOfWeek":"MON"},"description":{"action":"SET_ON"}},{"isEnabled":true,"timeSetting":{"time":{"startTime":"08:00:00"},"dayOfWeek":"MON"},"description":{"action":"SET_OFF"}}]""")
        val plan = TemplateParser.planFromActions(actions)
        assertEquals(listOf(24 until 32), plan.periods(0))
        assertTrue(plan.periods(1).isEmpty())
    }
}
