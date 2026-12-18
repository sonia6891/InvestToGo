package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Port of SplitAdjustTests.swift. */
class SplitAdjustTests {
    private val today = "2026-12-17"
    private val split0053 = SplitEvent("0053", "2026-12-08", 8.0)
    private val reverse00674R = SplitEvent("00674R", "2026-04-22", 0.2)
    private val splits = listOf(SplitEvent("0050", "2025-06-18", 4.0), split0053, reverse00674R)

    private fun day(text: String): Instant = DataChecks.date(text)!!.plusSeconds(10 * 3600)
    private fun holding(symbol: String = "0053", shares: Double = 1000.0, unitCost: Double = 214.75, broker: String = "元大",
                        bought: String? = "2025-03-03") =
        Holding(symbol = symbol, name = symbol, shares = shares, unitCost = unitCost, broker = broker, strategy = Strategy.SAVING,
            purchaseDate = bought?.let(::day))

    // MARK: Detection

    @Test fun asksAboutAHoldingStillInTheOldUnit() {
        val q = assertNotNull(SplitAdjust.question(holding(), splits, 26.84, today, today))
        assertEquals(split0053, q.split)
        assertEquals(8000.0, q.shares)
        assertEquals(26.84375, q.unitCost, 1e-12)
        assertEquals("0053 分割", q.title)
        assertEquals("0053 在 12/8 分割（1 股變 8 股）。你記的 1,000 股要改成 8,000 股、每股成本 214.75 元改成 26.84 元嗎？總成本不變。", q.message)
        assertEquals("我記的已經是分割後的股數", q.keepTitle)
        // No purchase date: asked too.
        assertNotNull(SplitAdjust.question(holding(bought = null), splits, 26.84, today, today))
    }

    @Test fun aHoldingInTheNewUnitIsNotAsked() {
        assertNull(SplitAdjust.question(holding(unitCost = 26.0), splits, 26.84, today, today))
        // Even after the price doubled or halved since.
        assertNull(SplitAdjust.question(holding(unitCost = 26.0), splits, 13.0, today, today))
        assertNull(SplitAdjust.question(holding(unitCost = 26.0), splits, 60.0, today, today))
    }

    @Test fun boughtOnOrAfterTheResumeDayIsNotAsked() {
        assertNull(SplitAdjust.question(holding(bought = "2026-12-08"), splits, 26.84, today, today))
        assertNull(SplitAdjust.question(holding(bought = "2026-12-10"), splits, 26.84, today, today))
        assertNotNull(SplitAdjust.question(holding(bought = "2026-12-05"), splits, 26.84, today, today))
    }

    @Test fun needsAPriceFromTheResumeDayOn() {
        assertNull(SplitAdjust.question(holding(), splits, null, null, today))
        assertNull(SplitAdjust.question(holding(), splits, 0.0, today, today))
        // A close from before the split is still in the old unit.
        assertNull(SplitAdjust.question(holding(), splits, 26.84, "2026-12-05", today))
        assertNotNull(SplitAdjust.question(holding(), splits, 26.84, null, today))
    }

    @Test fun aDismissedQuestionStaysAway() {
        val h = holding()
        val key = SplitAdjust.dismissKey(h.id.toString().uppercase(), "0053", "2026-12-08")
        assertEquals(key, SplitAdjust.question(h, splits, 26.84, today, today)?.dismissKey)
        assertNull(SplitAdjust.question(h, splits, 26.84, today, today, dismissed = setOf(key)))
        // Another holding of the same code is still asked.
        assertNotNull(SplitAdjust.question(holding(), splits, 26.84, today, today, dismissed = setOf(key)))
        assertEquals(setOf("a", "b"), SplitAdjust.keys(SplitAdjust.adding(SplitAdjust.adding(null, "a"), "b", "a")))
    }

    @Test fun reverseSplitRoundsDownAndMentionsCash() {
        val h = holding(symbol = "00674R", shares = 1003.0, unitCost = 10.0, bought = "2025-11-03")
        val q = assertNotNull(SplitAdjust.question(h, splits, 52.0, today, today))
        assertEquals(200.0, q.shares)
        assertEquals(50.0, q.unitCost, 1e-9)
        assertEquals("00674R 反分割", q.title)
        assertEquals("00674R 在 4/22 反分割（5 股併成 1 股）。你記的 1,003 股要改成 200 股、每股成本 10 元改成 50 元嗎？不足 1 股的部分會以現金退還。", q.message)
        assertEquals("我記的已經是反分割後的股數", q.keepTitle)
        val whole = assertNotNull(SplitAdjust.question(h.copy(shares = 1000.0), splits, 52.0, today, today))
        assertEquals("00674R 在 4/22 反分割（5 股併成 1 股）。你記的 1,000 股要改成 200 股、每股成本 10 元改成 50 元嗎？總成本不變。不足 1 股的部分會以現金退還。", whole.message)
        // Converted already: the cost is above √0.2 of the price.
        assertNull(SplitAdjust.question(h.copy(shares = 200.0, unitCost = 50.0), splits, 52.0, today, today))
        // Under one new unit: nothing would be left to keep, so nothing is asked.
        assertNull(SplitAdjust.question(h.copy(shares = 3.0), splits, 52.0, today, today))
    }

    @Test fun onlyTheLatestSplitOfTheLastYearCounts() {
        // 0050's split was more than 365 days ago.
        assertNull(SplitAdjust.question(holding(symbol = "0050", unitCost = 180.0, bought = "2024-01-02"), splits, 60.0, "2026-06-01", today))
        assertNotNull(SplitAdjust.question(holding(symbol = "0050", unitCost = 180.0, bought = "2024-01-02"), splits, 60.0, "2026-06-01", "2026-06-01"))
        assertNull(SplitAdjust.recent("0053", splits, "2026-12-07"), "Before the resume day")
        assertEquals(split0053, SplitAdjust.recent("0053", splits + split0053, today))
        assertNull(SplitAdjust.recent("0053", listOf(split0053.copy(ratio = 1.0)), today))
    }

    @Test fun firstGoesThroughTheHoldingsInOrder() {
        val done = holding(unitCost = 26.0)
        val other = holding(symbol = "0056", unitCost = 30.0)
        val waiting = holding(broker = "富邦")
        val prices = mapOf("0053" to (26.84 to today), "0056" to (36.0 to today))
        val q = SplitAdjust.first(listOf(done, other, waiting), splits, today, emptySet()) { prices[it] }
        assertEquals(waiting.id, q?.holding?.id)
        assertNull(SplitAdjust.first(listOf(done, other), splits, today, emptySet()) { prices[it] })
    }

    // MARK: Converting

    @Test fun applyConvertsTheHoldingAndItsBrokersEarlierTrades() {
        val h = holding()
        val elsewhere = holding(broker = "富邦")
        val before = Trade(date = day("2025-03-03"), action = TradeAction.BUY, symbol = "0053", name = "0053", shares = 1000.0,
            unitCost = 214.75, broker = "元大", amount = 215_056.0)
        val sold = Trade(date = day("2026-11-20"), action = TradeAction.SELL, symbol = "0053", name = "0053", shares = 100.0,
            unitCost = 220.0, broker = "元大", amount = 21_950.0, realized = 450.0)
        val after = Trade(date = day("2026-12-10"), action = TradeAction.BUY, symbol = "0053", name = "0053", shares = 1000.0,
            unitCost = 27.0, broker = "元大", amount = 27_038.0)
        val otherBroker = before.copy(id = java.util.UUID.randomUUID(), broker = "富邦")
        val otherCode = before.copy(id = java.util.UUID.randomUUID(), symbol = "0056")
        val dividend = Dividend(symbol = "0053", date = day("2026-09-01"), amount = 1000.0, status = DividendStatus.PAID, shares = 1000.0, perShare = 1.0)
        val records = Portfolio(holdings = listOf(h, elsewhere), dividends = listOf(dividend), trades = listOf(before, sold, after, otherBroker, otherCode))
        val q = assertNotNull(SplitAdjust.question(h, splits, 26.84, today, today))
        val next = SplitAdjust.apply(records, q, 26.84)

        val converted = next.holdings.first { it.id == h.id }
        assertEquals(8000.0, converted.shares)
        assertEquals(26.84375, converted.unitCost, 1e-12)
        assertEquals(h.cost, converted.cost, 1e-6)
        assertEquals(elsewhere, next.holdings.first { it.id == elsewhere.id })
        val log = next.trades!!.associateBy { it.id }
        assertEquals(8000.0, log.getValue(before.id).shares)
        assertEquals(26.84375, log.getValue(before.id).unitCost, 1e-12)
        assertEquals(215_056.0, log.getValue(before.id).amount)
        assertEquals(800.0, log.getValue(sold.id).shares)
        assertEquals(27.5, log.getValue(sold.id).unitCost, 1e-12)
        assertEquals(21_950.0, log.getValue(sold.id).amount)
        assertEquals(450.0, log.getValue(sold.id).realized)
        assertEquals(after, log.getValue(after.id))
        assertEquals(otherBroker, log.getValue(otherBroker.id))
        assertEquals(otherCode, log.getValue(otherCode.id))
        assertEquals(records.dividends, next.dividends)

        // Converting again changes nothing: the cost is in the new unit now.
        assertEquals(next, SplitAdjust.apply(next, q, 26.84))
        assertNull(SplitAdjust.question(converted, splits, 26.84, today, today))
        // Without the trades (already converted for another holding at that broker).
        val holdingOnly = SplitAdjust.apply(records, q, 26.84, trades = false)
        assertEquals(8000.0, holdingOnly.holdings.first { it.id == h.id }.shares)
        assertEquals(records.trades, holdingOnly.trades)
        assertEquals(SplitAdjust.tradesKey("0053", "元大", "2026-12-08"), q.tradesKey)
    }

    @Test fun applyAfterAReverseSplitRoundsTheHoldingDown() {
        val h = holding(symbol = "00674R", shares = 1003.0, unitCost = 10.0, bought = "2025-11-03")
        val q = assertNotNull(SplitAdjust.question(h, splits, 52.0, today, today))
        val next = SplitAdjust.apply(Portfolio(holdings = listOf(h)), q, 52.0)
        assertEquals(200.0, next.holdings[0].shares)
        assertEquals(50.0, next.holdings[0].unitCost, 1e-9)
    }

    // MARK: Yields over today's unit

    @Test fun payoutRateDividesAmountsPaidBeforeASplit() {
        // 006208 paid 4.75 and 3.88 per old unit, then (as an example) split 1 into 8.
        val events = listOf(DividendEvent("006208", "2026-07-16", 4.75), DividendEvent("006208", "2026-11-17", 3.88))
        val split = listOf(SplitEvent("006208", "2027-01-20", 8.0), SplitEvent("0050", "2026-08-01", 4.0))
        val rate = assertNotNull(DividendMetrics.payoutRate(events, 20.0, "2027-02-01", "2027-02-01", splits = split))
        assertEquals((4.75 + 3.88) / 8, rate.total, 1e-12)
        assertEquals(2, rate.count)
        // A split after today changes nothing yet.
        assertEquals(8.63, DividendMetrics.payoutRate(events, 150.0, "2026-12-17", "2026-12-17", splits = split)!!.total, 1e-12)
        // 0050: 2.7 per old unit on 2025-01-17, split 1 into 4 on 2025-06-18.
        val old = listOf(DividendEvent("0050", "2025-01-17", 2.7))
        assertEquals(0.675, DividendMetrics.payoutRate(old, 50.0, "2025-12-31", "2025-12-31", splits = splits)!!.total, 1e-12)
        // An ex-date on the resume day is already per new unit.
        assertEquals(1.0, DividendMetrics.payoutRate(listOf(DividendEvent("0050", "2025-06-18", 1.0)), 50.0, "2025-12-31", "2025-12-31", splits = splits)!!.total, 1e-12)
        assertEquals(1.0, SplitAdjust.units("0050", "2025-06-18", splits, "2025-12-31"))
        assertEquals(4.0, SplitAdjust.units("0050", "2025-06-17", splits + splits, "2025-12-31"), "The same split twice counts once")
    }

    @Test fun trailingAmountDividesAmountsAnnouncedBeforeASplit() {
        val record = OfficialDividends(sources = mapOf("since" to "2025-06-01"),
            events = mapOf("006208" to listOf(OfficialDistribution("2026-11-17", "", 3.88), OfficialDistribution("2026-07-16", "", 4.75))))
        val split = listOf(SplitEvent("006208", "2027-01-20", 8.0))
        assertEquals((3.88 + 4.75) / 8, record.trailingAmount("006208", Instant.parse("2027-02-01T04:00:00Z"), split)!!, 1e-12)
        assertEquals(8.63, record.trailingAmount("006208", Instant.parse("2026-12-17T04:00:00Z"), split)!!, 1e-12)
        assertEquals(8.63, record.trailingAmount("006208", Instant.parse("2027-02-01T04:00:00Z"))!!, 1e-12)
    }

    /** A second phone that never kept that the trades were converted does not convert them again. */
    @Test fun tradesAlreadyInTheNewUnitAreNotConvertedAgain() {
        val split = SplitEvent("0050", "2026-12-08", 4.0)
        val a = Holding(symbol = "0050", name = "0050", shares = 1000.0, unitCost = 200.0, broker = "國泰", strategy = Strategy.INCOME)
        val b = a.copy(id = java.util.UUID.randomUUID(), shares = 500.0)
        val buy = Trade.amount(Instant.parse("2026-11-25T04:00:00Z"), TradeAction.BUY, "0050", "0050", 100.0, 20_000.0, "國泰")
        val once = SplitAdjust.apply(Portfolio(holdings = listOf(a, b), trades = listOf(buy)), SplitQuestion(a, split), 50.0)
        assertEquals(400.0, once.trades!!.single().shares)
        val twice = SplitAdjust.apply(once, SplitQuestion(once.holdings[1], split), 50.0)
        assertEquals(400.0, twice.trades!!.single().shares)
        assertEquals(2000.0, twice.holdings[1].shares)
        // A trade bought years ago in the old unit, near today's price, is still converted.
        val old = Trade.amount(Instant.parse("2016-03-01T04:00:00Z"), TradeAction.BUY, "0050", "0050", 1000.0, 60_000.0, "國泰")
        val alone = SplitAdjust.apply(Portfolio(holdings = listOf(a), trades = listOf(old)), SplitQuestion(a, split), 50.0)
        assertEquals(4000.0, alone.trades!!.single().shares)
    }
}
