package com.sonia.etftogo.core.game

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DividendHarvestTests {
    private fun date(y: Int, m: Int, d: Int) = taipei(y, m, d)
    private fun receipt(symbol: String, y: Int, m: Int, amount: Double) = DividendReceipt(symbol, date(y, m, 15), amount)
    private val now = date(2026, 8, 20)

    @Test fun noReceiptsIsEmpty() {
        val r = DividendHarvest.report(emptyList(), now)
        assertFalse(r.hasHarvest)
        assertEquals(0.0, r.totalReceived)
        assertEquals(0.0, r.thisYearReceived)
        assertEquals(0.0, r.milestoneReached)
        assertEquals(DividendHarvest.milestoneStep, r.nextMilestone)
        assertEquals(0.0, r.milestoneFraction)
        assertTrue(r.contributions.isEmpty())
    }

    @Test fun totalsSumAllReceipts() {
        val r = DividendHarvest.report(listOf(receipt("0056", 2025, 3, 800.0), receipt("0056", 2026, 6, 1_200.0),
            receipt("00878", 2026, 7, 500.0)), now)
        assertTrue(r.hasHarvest)
        assertEquals(2_500.0, r.totalReceived)
        assertEquals(1_700.0, r.thisYearReceived)
    }

    @Test fun thisYearUsesTaipeiYearBoundary() {
        // 台北時間 2025 年最後一天入帳的算去年，2026 年第一天入帳的算今年。
        val r = DividendHarvest.report(listOf(receipt("0056", 2025, 12, 900.0), receipt("0056", 2026, 1, 100.0)), now)
        assertEquals(1_000.0, r.totalReceived)
        assertEquals(100.0, r.thisYearReceived)
    }

    @Test fun futureReceiptCountsInTotalButNotThisYear() {
        val r = DividendHarvest.report(listOf(receipt("0056", 2027, 2, 700.0)), now)
        assertEquals(700.0, r.totalReceived)
        assertEquals(0.0, r.thisYearReceived)
    }

    // Milestones

    @Test fun milestoneBelowFirstStep() {
        val r = DividendHarvest.report(listOf(receipt("0056", 2026, 5, 999.0)), now)
        assertEquals(0.0, r.milestoneReached)
        assertEquals(1_000.0, r.nextMilestone)
        assertEquals(0.999, r.milestoneFraction, 1e-9)
        assertEquals(1.0, r.milestoneShortfall)
    }

    @Test fun milestoneExactlyOnStepStartsNextStep() {
        val r = DividendHarvest.report(listOf(receipt("0056", 2026, 5, 1_000.0)), now)
        assertEquals(1_000.0, r.milestoneReached)
        assertEquals(2_000.0, r.nextMilestone)
        assertEquals(0.0, r.milestoneFraction)
        assertEquals(1_000.0, r.milestoneShortfall)
    }

    @Test fun milestoneMidStep() {
        val r = DividendHarvest.report(listOf(receipt("0056", 2026, 5, 2_500.0)), now)
        assertEquals(2_000.0, r.milestoneReached)
        assertEquals(3_000.0, r.nextMilestone)
        assertEquals(0.5, r.milestoneFraction, 1e-9)
        assertEquals(500.0, r.milestoneShortfall)
    }

    // Contributions

    @Test fun contributionsSortedByAmountWithFractions() {
        val r = DividendHarvest.report(listOf(receipt("00878", 2026, 4, 500.0), receipt("0056", 2026, 4, 1_500.0),
            receipt("0056", 2026, 8, 500.0)), now)
        assertEquals(listOf("0056", "00878"), r.contributions.map { it.symbol })
        assertEquals(2_000.0, r.contributions[0].amount)
        assertEquals(0.8, r.contributions[0].fraction, 1e-9)
        assertEquals(0.2, r.contributions[1].fraction, 1e-9)
        assertEquals(1.0, r.contributions.fold(0.0) { sum, c -> sum + c.fraction }, 1e-9)
    }

    @Test fun contributionTieBreaksBySymbol() {
        val r = DividendHarvest.report(listOf(receipt("00919", 2026, 4, 300.0), receipt("0056", 2026, 4, 300.0)), now)
        assertEquals(listOf("0056", "00919"), r.contributions.map { it.symbol })
    }

    // Dirty data

    @Test fun dirtyReceiptsAreIgnored() {
        val dirty = listOf(
            DividendReceipt("0056", date(2026, 5, 15), -50.0),
            DividendReceipt("0056", date(2026, 5, 15), Double.NaN),
            DividendReceipt("0056", date(2026, 5, 15), Double.POSITIVE_INFINITY),
            DividendReceipt("", date(2026, 5, 15), 400.0),
        )
        val r = DividendHarvest.report(dirty, now)
        assertFalse(r.hasHarvest)
        assertEquals(0.0, r.totalReceived)
        assertTrue(r.contributions.isEmpty())
    }
}
