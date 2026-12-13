package com.sonia.etftogo.core.game

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DCAReminderPlanTests {
    private fun at(y: Int, m: Int, d: Int, h: Int = 9, min: Int = 0): Instant = taipei(y, m, d, h, min)
    private fun inputs(day: Int = 6, dayBefore: Boolean = true, showAmount: Boolean = true, amount: Long? = 5000,
                       symbol: String? = "0050", month: String = "2026-11", logged: Boolean = false) =
        DCAReminderInputs(day = day, minutes = 540, dayBefore = dayBefore, showAmount = showAmount, amount = amount,
            symbol = symbol, month = month, loggedThisMonth = logged)

    @Test fun afterThisMonthsDebitStartsNextMonth() {
        val r = DCAReminderPlan.requests(inputs(), at(2026, 11, 21, 10))
        assertEquals(24, r.size)
        assertEquals("dca-reminder-eve-2026-12", r.first().id)
        assertEquals(at(2026, 12, 5), r.first().fire)
        assertEquals("dca-reminder-2026-12", r[1].id)
        assertEquals(at(2026, 12, 6), r[1].fire)
        assertEquals("dca-reminder-2027-11", r.last().id)
    }

    @Test fun beforeThisMonthsDebitIncludesThisMonth() {
        val r = DCAReminderPlan.requests(inputs(), at(2026, 11, 3, 8))
        assertEquals(24, r.size)
        assertEquals("dca-reminder-eve-2026-11", r.first().id)
        assertEquals(at(2026, 11, 5), r.first().fire)
        assertEquals("dca-reminder-2027-10", r.last().id)
    }

    @Test fun loggedThisMonthSkipsIt() {
        val r = DCAReminderPlan.requests(inputs(logged = true), at(2026, 11, 3, 8))
        assertEquals(24, r.size)
        assertEquals("dca-reminder-eve-2026-12", r.first().id)
        assertEquals("dca-reminder-2027-11", r.last().id)
    }

    @Test fun unloggedMonthIsScheduledAgain() {
        val now = at(2026, 11, 3, 8)
        assertFalse(DCAReminderPlan.requests(inputs(logged = true), now).any { it.id == "dca-reminder-2026-11" })
        assertTrue(DCAReminderPlan.requests(inputs(logged = false), now).any { it.id == "dca-reminder-2026-11" })
    }

    @Test fun evePassedDayAhead() {
        val r = DCAReminderPlan.requests(inputs(), at(2026, 11, 5, 10))
        assertEquals(23, r.size)
        assertEquals("dca-reminder-2026-11", r.first().id)
        assertFalse(r.any { it.id == "dca-reminder-eve-2026-11" })
        assertEquals("dca-reminder-2027-10", r.last().id)
    }

    @Test fun noDayBefore() {
        val r = DCAReminderPlan.requests(inputs(dayBefore = false), at(2026, 11, 21))
        assertEquals(12, r.size)
        assertFalse(r.any { it.id.contains("-eve-") })
    }

    @Test fun dayThreeEveIsTheSecond() {
        val r = DCAReminderPlan.requests(inputs(day = 3), at(2026, 11, 21))
        assertEquals("dca-reminder-eve-2026-12", r.first().id)
        assertEquals(at(2026, 12, 2), r.first().fire)
    }

    @Test fun texts() {
        val now = at(2026, 11, 21)
        fun pair(i: DCAReminderInputs): List<String> {
            val r = DCAReminderPlan.requests(i, now)
            assertTrue(r.filter { !it.id.contains("-eve-") }.all { it.userInfo == mapOf("route" to "quickDCA") })
            return listOf(r[0].title, r[0].body, r[1].title, r[1].body)
        }
        assertEquals(listOf("定期定額提醒", "明天扣款日，帳戶記得留 5,000 元", "今天扣款日", "每月 5,000 元・0050，記一筆讓連續定投接下去"), pair(inputs()))
        assertEquals(listOf("定期定額提醒", "明天扣款日，記得確認定期定額", "今天扣款日", "記得確認定期定額"), pair(inputs(showAmount = false)))
        assertEquals(listOf("定期定額提醒", "明天是每月 6 日的扣款日。", "定期定額提醒", "今天是每月 6 日的扣款日，記得確認定期定額。"), pair(inputs(amount = null)))
        assertEquals(pair(inputs(amount = null)), pair(inputs(symbol = null)))
    }

    /** The day before opens the app only: 記一筆 from it would be dated a day early (M2). */
    @Test fun onlyTheDebitDayOpensQuickDCA() {
        val r = DCAReminderPlan.requests(inputs(), at(2026, 11, 21))
        val eves = r.filter { it.id.contains("-eve-") }
        val days = r.filter { !it.id.contains("-eve-") }
        assertEquals(12, eves.size)
        assertTrue(eves.all { it.userInfo.isEmpty() })
        assertEquals(12, days.size)
        assertTrue(days.all { it.userInfo == mapOf("route" to "quickDCA") })
    }

    @Test fun monthIDs() {
        assertEquals(listOf("dca-reminder-2026-12", "dca-reminder-eve-2026-12"), DCAReminderPlan.ids("2026-12"))
        // The plan's own ids for that month are these.
        val planned = DCAReminderPlan.requests(inputs(), at(2026, 11, 21)).map { it.id }.toSet()
        assertTrue(planned.containsAll(DCAReminderPlan.ids("2026-12")))
    }

    @Test fun idsAreUnique() {
        val ids = DCAReminderPlan.requests(inputs(), at(2026, 11, 3)).map { it.id }
        assertEquals(ids.size, ids.toSet().size)
    }
}
