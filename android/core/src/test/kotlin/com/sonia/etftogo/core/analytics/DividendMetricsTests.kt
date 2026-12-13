package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.SplitEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of DividendMetricsTests.swift. */
class DividendMetricsTests {
    private fun cash(day: String, amount: Double) = DividendEvent("0056", day, amount)

    @Test fun payoutRateUsesTheYearUpToToday() {
        val events = listOf(cash("2025-12-05", 9.0), cash("2025-12-06", 1.0), cash("2026-03-20", 1.0), cash("2026-06-19", 1.0),
            cash("2026-09-18", 1.0), cash("2026-12-07", 5.0))
        val rate = assertNotNull(DividendMetrics.payoutRate(events, 40.0, "2026-12-04", "2026-12-06"))
        // The year starts after 2025-12-06, so that day is out; 2026-12-07 has not come yet.
        assertEquals("2025-12-06", rate.from)
        assertEquals("2026-12-06", rate.to)
        assertEquals(3, rate.count)
        assertEquals(3.0, rate.total, 1e-9)
        assertEquals(7.5, rate.rate, 1e-9)
        assertEquals("季配", DividendMetrics.frequency(rate.count))
    }

    @Test fun payoutRateCountsADayOnceAndNeedsAWholeYear() {
        val twice = listOf(cash("2026-06-19", 1.0), cash("2026-06-19", 1.0))
        assertEquals(1.0, DividendMetrics.payoutRate(twice, 20.0, "2026-12-04", "2026-12-06")?.total)
        assertNull(DividendMetrics.payoutRate(twice, 20.0, "2026-12-04", "2026-12-06", listed = "2026-01-02"), "Listed under a year ago: no whole year yet")
        assertNull(DividendMetrics.payoutRate(emptyList(), 20.0, "2026-12-04", "2026-12-06"))
        assertNull(DividendMetrics.payoutRate(twice, 0.0, "2026-12-04", "2026-12-06"))
    }

    @Test fun frequencyLabels() {
        assertEquals("月配", DividendMetrics.frequency(12))
        assertEquals("雙月配", DividendMetrics.frequency(6))
        assertEquals("半年配", DividendMetrics.frequency(2))
        assertEquals("年配", DividendMetrics.frequency(1))
        assertNull(DividendMetrics.frequency(0))
    }

    @Test fun fillGapCountsTradingDaysFromTheExDate() {
        val bars = listOf(DailyBar("2026-06-17", 40.0), DailyBar("2026-06-18", 38.5), DailyBar("2026-06-19", 37.0),
            DailyBar("2026-06-22", 37.8), DailyBar("2026-06-23", 38.5), DailyBar("2026-06-24", 38.6))
        assertEquals(FillGap.Filled(3, "2026-06-23"), DividendMetrics.fillGap("2026-06-19", bars))
        assertEquals(FillGap.NotYet(5), DividendMetrics.fillGap("2026-06-18", bars))
        assertEquals(FillGap.NotYet(0), DividendMetrics.fillGap("2026-06-25", bars))
        assertEquals(FillGap.NoData, DividendMetrics.fillGap("2026-06-17", bars))
        // Back at the old close on the ex-date itself: day 1.
        val same = listOf(DailyBar("2026-06-18", 10.0), DailyBar("2026-06-19", 10.0))
        assertEquals(FillGap.Filled(1, "2026-06-19"), DividendMetrics.fillGap("2026-06-19", same))
    }

    @Test fun fillGapPutsClosesAfterASplitBackInTheOldUnit() {
        val bars = listOf(DailyBar("2025-06-10", 188.0), DailyBar("2025-06-11", 185.0), DailyBar("2025-06-18", 47.5))
        val splits = listOf(SplitEvent("0050", "2025-06-18", 4.0))
        assertEquals(FillGap.Filled(2, "2025-06-18"), DividendMetrics.fillGap("2025-06-11", bars, splits))
        assertEquals(FillGap.NotYet(2), DividendMetrics.fillGap("2025-06-11", bars), "Without the split it looks unfilled")
    }

    @Test fun yearBefore() {
        assertEquals("2025-12-06", DividendMetrics.yearBefore("2026-12-06"))
        assertEquals("2023-02-28", DividendMetrics.yearBefore("2024-02-29"))
        assertNull(DividendMetrics.yearBefore("bad"))
    }

    @Test fun fillGapWords() {
        assertEquals("填 3 天", FillGap.Filled(3, "2026-06-23").text)
        assertEquals("尚未填息", FillGap.NotYet(5).text)
        assertEquals("尚未填息", FillGap.NotYet(0).text)
        assertEquals("—", FillGap.NoData.text)
    }

    @Test fun dividendLinesMergeNoticesAndResults() {
        val notices = listOf(OfficialDistribution("2026-10-21", "2026-11-13", 0.866), OfficialDistribution("2027-01-20", "", null),
            OfficialDistribution("2026-07-17", "", null))
        val results = listOf(cash("2026-07-17", 0.82), cash("2026-04-22", 0.78), cash("2026-10-21", 0.9), cash("2026-01-20", 0.0))
        val lines = DividendLine.merge(notices, results)
        assertEquals(listOf("2027-01-20", "2026-10-21", "2026-07-17", "2026-04-22"), lines.map { it.ex }, "Newest first; a zero result is no row")
        assertNull(lines[0].amount, "An announced day without an amount stays 待公布")
        assertEquals(DividendLine("2026-10-21", "2026-11-13", 0.866), lines[1], "The notice keeps its own amount")
        assertEquals(0.82, lines[2].amount, "A result fills in a notice without an amount")
        assertEquals(DividendLine("2026-04-22", "", 0.78), lines[3], "A result without a notice gets its own row")
        assertTrue(DividendLine.merge(emptyList(), emptyList()).isEmpty())
    }
}
