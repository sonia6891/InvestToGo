package com.sonia.etftogo.records

import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.support.monthDay
import com.sonia.etftogo.reminders.CheckGate
import com.sonia.etftogo.reminders.PriceAlertMonitor
import com.sonia.etftogo.ui.member.PriceAlertText
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 到價提醒: ports of iPhone PriceAlertMonitorTests (gate, form price, status, fire-once). */
class PriceAlertsTest {
    @Test fun checksOnReturnAreFiveMinutesApart() {
        assertEquals(Duration.ofSeconds(300), PriceAlertMonitor.foregroundGap)
        val gate = CheckGate(PriceAlertMonitor.foregroundGap)
        val start = Instant.ofEpochSecond(1_800_000_000)
        fun comeBack(after: Long) = gate.open(start.plusSeconds(after))
        assertTrue(comeBack(0), "The first return checks")
        assertFalse(comeBack(10))
        assertFalse(comeBack(299))
        assertTrue(comeBack(300))
        assertFalse(comeBack(599), "Counted from the last check that ran")
        assertTrue(comeBack(600))
        assertEquals(start.plusSeconds(600), gate.last)
        assertTrue(comeBack(-3600), "A clock set back does not stop the checks")
        assertFalse(comeBack(-3500))
    }

    @Test fun priceTypedIntoTheForm() {
        assertEquals(18.5, PriceAlertText.price("18.5"))
        assertEquals(AlertEngine.maxPrice, PriceAlertText.price("1,000,000"))
        assertEquals("價格太大了，請確認後再試。", assertFailsWith<Exception> { PriceAlertText.price("1000000.01") }.message)
        for (text in listOf("", "0", "-5", "abc")) assertEquals("請輸入大於 0 的價格。", assertFailsWith<Exception> { PriceAlertText.price(text) }.message, text)
        // Where "," is the decimal point (de-DE), "18,5" is 18.5 and "1.000" is a thousand.
        assertEquals(18.5, PriceAlertText.price("18,5", ','))
        assertEquals(1000.0, PriceAlertText.price("1.000", ','))
    }

    @Test fun statusLine() {
        val fired = Instant.parse("2026-11-14T02:00:00Z")
        var alert = PriceAlert(symbol = "0050", above = true, price = 200.0)
        assertEquals("監看中", PriceAlertText.status(alert))
        alert = alert.copy(enabled = false)
        assertEquals("已停用", PriceAlertText.status(alert))
        alert = alert.copy(firedAt = fired)
        assertEquals("${monthDay(fired)} 已到價，提醒已停用", PriceAlertText.status(alert))
        assertEquals("監看中・上次到價 ${monthDay(fired)}", PriceAlertText.status(alert.copy(enabled = true)))
    }

    /** iPhone testCheckNotifiesOnceAndSwitchesTheAlertOff and testLapsedMemberIsNeverNotified, on the judging step. */
    @Test fun firesOnceSavedFirstAndNeverForALapsedMember() {
        val now = Instant.parse("2026-12-11T04:00:00Z")
        val alerts = listOf(PriceAlert(symbol = "0050", above = true, price = 100.0), PriceAlert(symbol = "00878", above = false, price = 20.0))
        val prices = mapOf("0050" to 120.0, "00878" to 21.0)
        var saved: List<PriceAlert>? = null
        val fired = PriceAlertMonitor.fire(alerts, prices, true, now) { saved = it; null }
        assertEquals(listOf("0050"), fired.map { it.symbol })
        assertEquals(listOf(false, true), saved!!.map { it.enabled })
        assertEquals(now, saved!!.first().firedAt)
        assertTrue(PriceAlertMonitor.fire(saved!!, prices, true, now) { error("nothing to save") }.isEmpty(), "Switched off: never twice")
        assertTrue(PriceAlertMonitor.fire(alerts, prices, false, now) { error("nothing to save") }.isEmpty(), "A lapsed member is never notified")
        assertTrue(PriceAlertMonitor.fire(alerts, prices, true, now) { "壞掉" }.isEmpty(), "A failed save says nothing")
    }
}

/** 主動式追蹤 and 怪獸月報: ports of iPhone ActiveTrackingTests and FinalReviewFixTests (report words). */
class MemberPagesTest {
    private fun holding(symbol: String) = com.sonia.etftogo.core.models.Holding(symbol = symbol, name = "", shares = 1000.0, unitCost = 10.0,
        broker = "", strategy = com.sonia.etftogo.core.models.Strategy.UNCLASSIFIED)

    @Test fun trackedFundsAreTheActiveOnesHeldOrFavourite() {
        val p = com.sonia.etftogo.core.models.Portfolio(holdings = listOf(holding("0050"), holding("00982A")), favorites = setOf("00981A", "00982A", "00878", "00982D"))
        val fund = { s: String -> com.sonia.etftogo.core.models.Fund(s, s, com.sonia.etftogo.core.models.Strategy.UNCLASSIFIED) }
        val tracked = com.sonia.etftogo.ui.member.ActiveTracking.tracked(p, { it.startsWith("00") }, { it.endsWith("D") }, fund)
        assertEquals(listOf("00981A", "00982A"), tracked.map { it.id }, "Active, held or favourite, by code; bond funds left out")
    }

    @Test fun refreshOnAppearAndWords() {
        val a = com.sonia.etftogo.ui.member.ActiveTracking
        assertTrue(a.refreshesOnAppear(member = true, testing = false, offline = false))
        assertFalse(a.refreshesOnAppear(member = false, testing = false, offline = false))
        assertFalse(a.refreshesOnAppear(member = true, testing = true, offline = false))
        assertFalse(a.refreshesOnAppear(member = true, testing = false, offline = true))
        assertTrue("統一" in a.unsupportedNote && "富果" in a.unsupportedNote)
        assertEquals("目前支援元大、國泰、富邦、群益、復華、中信六家投信。", a.supported)
    }

    @Test fun reportRules() {
        val r = com.sonia.etftogo.ui.member.ReportRules
        assertEquals("目前等級", r.levelLabel)
        assertEquals("存股獸", r.brand)
        val now = Instant.parse("2026-01-05T04:00:00Z")
        assertEquals(com.sonia.etftogo.core.game.YearMonth(2025, 12), r.lastMonth(now), "Only ended months")
        assertEquals(2025, r.lastYear(now))
        assertTrue(r.showDividends(null), "On until switched off")
        assertFalse(r.showDividends("false"))
        val card = com.sonia.etftogo.core.analytics.ReportCard("t", 0.0, 2, 0, 0, 1, null, emptyList())
        assertEquals("有做到", r.dcaText(card, true))
        assertEquals("2 個月", r.dcaText(card, false))
        assertEquals("沒有紀錄", r.dcaText(card.copy(dcaMonths = 0), true))
    }
}
