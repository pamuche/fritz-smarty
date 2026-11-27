package de.smarty.fritz

import de.smarty.fritz.data.fritz.HkrPageParser
import de.smarty.fritz.data.fritz.WeekPlan
import org.junit.Assert.*
import org.junit.Test

class WeekPlanTest {
    /** Exactly what FRITZ!OS 7.30 returned after we wrote timer_item_0=0600;1;31, timer_item_1=0800;0;31. */
    private val recorded = """var timerData = {"timerControl":true,"timerPlan":[{"start":{"m":0,"d":0,"h":6},"mode":1,"end":{"m":0,"d":0,"h":8}},{"start":{"m":0,"d":1,"h":6},"mode":1,"end":{"m":0,"d":1,"h":8}},{"start":{"m":0,"d":2,"h":6},"mode":1,"end":{"m":0,"d":2,"h":8}},{"start":{"m":0,"d":3,"h":6},"mode":1,"end":{"m":0,"d":3,"h":8}},{"start":{"m":0,"d":4,"h":6},"mode":1,"end":{"m":0,"d":4,"h":8}}]};"""

    @Test fun parsesAndEncodesLikeTheWebUi() {
        val s = HkrPageParser.parse("16", """<input type="hidden" name="Heiztemp" value="21.5">$recorded""")
        assertEquals(21.5f, s.comfort, 0f)
        assertEquals(listOf(24 until 32), s.plan.periods(0))
        assertTrue(s.plan.periods(5).isEmpty())
        assertEquals(mapOf("timer_item_0" to "0600;1;31", "timer_item_1" to "0800;0;31"), s.plan.toFormFields())
    }

    @Test fun overnightPeriodWrapsAcrossDaysAndWeek() {
        val p = WeekPlan().with(6, 88, 96, true).with(0, 0, 24, true) // Sun 22:00 → Mon 06:00
        assertEquals(mapOf("timer_item_0" to "0600;0;1", "timer_item_1" to "2200;1;64"), p.toFormFields())
        assertEquals(p, WeekPlan.decode(p.encode()))
    }

    @Test fun emptyAndFull() {
        assertTrue(WeekPlan().toFormFields().isEmpty())
        assertEquals(mapOf("timer_complete" to "1"), WeekPlan(BooleanArray(WeekPlan.SLOTS) { true }).toFormFields())
    }
}
