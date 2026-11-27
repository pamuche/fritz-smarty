package de.smarty.fritz

import de.smarty.fritz.data.fritz.AhaXmlParser
import de.smarty.fritz.data.fritz.Target
import org.junit.Assert.*
import org.junit.Test

class AhaXmlParserTest {
    private fun res(n: String) = javaClass.classLoader!!.getResource(n).readText()

    @Test fun parsesThermostatsFromFritzOs730() {
        val list = AhaXmlParser.thermostats(res("devicelist_730.xml"))
        assertTrue(list.isNotEmpty())
        val salon = list.first { it.name == "Salon" }
        assertEquals("119591045456", salon.ain)
        assertEquals(19.5f, salon.celsius!!, 0.01f)
        assertEquals(19.0f, salon.target.celsius!!, 0.01f)
        assertTrue(list.first { it.name == "Kombüse" }.batteryLow)
    }

    @Test fun statsAreOldestFirst() {
        val s = AhaXmlParser.temperatureStats(res("stats_730.xml"))!!
        assertEquals(96, s.values.size)
        assertEquals(900, s.gridSeconds)
        assertEquals(19.5f, s.values.last()!!, 0.01f) // XML lists newest first (= current reading)
    }

    @Test fun targetSteps() {
        assertEquals(Target(Target.OFF), Target(16).step(-1))
        assertEquals(Target(16), Target(Target.OFF).step(1))
        assertEquals(Target(Target.ON), Target(56).step(3))
        assertEquals(Target(40), Target(38).step(2))
    }
}

class GroupParsingTest {
    @Test fun membersOfGroupKnowTheirPlanOwner() {
        val xml = javaClass.classLoader!!.getResource("devicelist_group_730.xml").readText()
        val list = de.smarty.fritz.data.fritz.AhaXmlParser.thermostats(xml)
        val groups = de.smarty.fritz.data.fritz.AhaXmlParser.groupsByMember(xml, list.associate { it.id to it.name })
        val g = groups.getValue("16")
        org.junit.Assert.assertEquals("900", g.id)
        org.junit.Assert.assertEquals("CaRoMi", g.name)
        org.junit.Assert.assertEquals(4, g.memberNames.size)
    }
}
