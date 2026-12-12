package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.SplitEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Port of ValueMetricsTests.swift. */
class ValueMetricsTests {
    private fun snapshot(rows: List<Pair<String, Double>>) =
        ComponentSnapshot("0050", "2026-12-04", rows.map { FundComponent(it.first, null, it.second) }, "測試")

    @Test fun keyFindsTheTaiwanCode() {
        assertEquals("2330", ValueMetrics.key("2330"))
        assertEquals("2330", ValueMetrics.key(" 2330 TT"))
        assertEquals("2330", ValueMetrics.key("2330.TW"))
        assertEquals("00679B", ValueMetrics.key("00679b"))
        assertNull(ValueMetrics.key("AAPL US"))
        assertNull(ValueMetrics.key("123"))
        assertNull(ValueMetrics.key(""))
    }

    @Test fun weightedFiguresAndCoverage() {
        val table = mapOf(
            "2330" to StockValuation(20.0, 5.0, 2.0),
            "2317" to StockValuation(10.0, 1.0, 4.0),
            // A loss: no 本益比, but a 0% yield is real.
            "2409" to StockValuation(null, 0.8, 0.0),
        )
        val value = ValueMetrics.fund(snapshot(listOf("2330" to 40.0, "2317 TT" to 40.0, "2409" to 10.0, "AAPL US" to 10.0)), table)
        assertEquals(100.0, value.disclosed, 1e-9)
        assertEquals(90.0, value.matched, 1e-9)
        val pe = assertNotNull(value.pe)
        // Harmonic: 80 ÷ (40/20 + 40/10) = 13.33…
        assertEquals(80.0 / 6.0, pe.value, 1e-9)
        assertEquals(80.0, pe.covered, 1e-9)
        assertEquals(2, pe.count)
        val pb = assertNotNull(value.pb)
        val pbWeights = 40.0 / 5.0 + 40.0 / 1.0 + 10.0 / 0.8
        assertEquals(90.0 / pbWeights, pb.value, 1e-9)
        val yield = assertNotNull(value.yield)
        val yieldSum = 40.0 * 2.0 + 40.0 * 4.0 + 10.0 * 0.0
        assertEquals(yieldSum / 90.0, yield.value, 1e-9)
        assertEquals(3, yield.count)
    }

    @Test fun figuresBelowHalfTheDisclosedWeightAreNotShown() {
        val table = mapOf("2330" to StockValuation(20.0, 5.0, 2.0))
        val value = ValueMetrics.fund(snapshot(listOf("2330" to 40.0, "AAPL US" to 60.0)), table)
        assertNull(value.pe)
        assertNull(value.pb)
        assertNull(value.yield)
        assertEquals(40.0, value.matched, 1e-9)
        assertNotNull(ValueMetrics.fund(snapshot(listOf("2330" to 50.0, "AAPL US" to 50.0)), table).pe, "Exactly half is enough")
    }

    @Test fun percentileNeedsEnoughHistory() {
        val history = (1..24).map { it.toDouble() }
        assertEquals(50.0, assertNotNull(ValueMetrics.percentile(12.0, history)), 1e-9)
        assertEquals(100.0, assertNotNull(ValueMetrics.percentile(30.0, history)), 1e-9)
        assertEquals(0.0, assertNotNull(ValueMetrics.percentile(0.0, history)), 1e-9)
        assertNull(ValueMetrics.percentile(12.0, history.take(23)))
    }

    @Test fun monthlyYieldsStartOnceAYearIsCovered() {
        val bars = mutableListOf<DailyBar>()
        for (year in listOf(2024, 2025)) for (month in 1..12) bars += DailyBar("%04d-%02d-28".format(year, month), 50.0)
        val dividends = listOf(DividendEvent("0056", "2024-07-15", 1.0), DividendEvent("0056", "2025-07-15", 2.0))
        val yields = ValueMetrics.monthlyYields(bars, dividends)
        // The first month whose whole year is inside the bars is 2025-01 (year after 2024-01-28).
        assertEquals("2025-01", yields.firstOrNull()?.month)
        assertEquals(12, yields.size)
        assertEquals(2.0, yields.firstOrNull()?.yield ?: 0.0, 1e-9)
        assertEquals(4.0, yields.lastOrNull()?.yield ?: 0.0, 1e-9)
        // A split inside the year mixes two units: that month is left out.
        val split = listOf(SplitEvent("0056", "2025-11-10", 2.0))
        assertFalse(ValueMetrics.monthlyYields(bars, dividends, split).any { it.month == "2025-12" })
    }
}
