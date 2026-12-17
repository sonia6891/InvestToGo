package com.sonia.etftogo.ui.pocket

import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.PricePoint
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.ui.HoldingForm
import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 怪獸, 資產總覽 and 資產配置's arithmetic (iPhone PortfolioViews.swift, HomeScreens.swift, Theme.swift). */
class PocketLogicTest {
    private fun holding(symbol: String, shares: Double, unitCost: Double, broker: String = "") =
        Holding(symbol = symbol, name = "名$symbol", shares = shares, unitCost = unitCost, broker = broker, strategy = Strategy.SAVING)
    private fun quote(symbol: String, price: Double, currency: String = "TWD") =
        Quote(symbol = symbol, price = price, date = "2026-06-01", fetchedAt = Instant.EPOCH, currency = currency)

    @Test
    fun thePocketSortsByValueAndCountsTheUnpriced() {
        val a = holding("0050", 100.0, 100.0)
        val b = holding("0056", 100.0, 30.0)
        val c = holding("00999", 10.0, 10.0)
        val values = mapOf(a.id to 12000.0, b.id to 4000.0)
        val s = PocketSummary.of(listOf(b, c, a)) { values[it.id] }
        assertEquals(listOf("0050", "0056", "00999"), s.rows.map { it.holding.symbol })
        assertEquals(16000.0, s.total)
        assertEquals(3000.0, s.gain)
        assertEquals(23.076923, s.gainPercent!!, 1e-5)
        assertEquals(1, s.missing)
        assertEquals(75.0, s.rows[0].share)
        assertEquals(20.0, s.rows[0].gainPercent)
        assertEquals("名0050 · 75.0%", PocketSummary.detail(s.rows[0]))
        assertEquals("名00999", PocketSummary.detail(s.rows[2]))
        val none = PocketSummary.of(listOf(c)) { null }
        assertNull(none.total)
        assertNull(none.gainPercent)
    }

    @Test
    fun theSummaryNeedsEveryValueAndAddsReceivedDividends() {
        val a = holding("0050", 100.0, 100.0)
        val b = holding("0056", 100.0, 30.0)
        val divs = listOf(Dividend(symbol = "0050", date = Instant.EPOCH, amount = 500.0, status = DividendStatus.PAID),
            Dividend(symbol = "0050", date = Instant.EPOCH, amount = 999.0, status = DividendStatus.ESTIMATED))
        val full = PortfolioSummary.of(listOf(a, b), divs) { if (it.symbol == "0050") 12000.0 else 4000.0 }
        assertEquals(13000.0, full.cost)
        assertEquals(3000.0, full.unrealized)
        assertEquals(3500.0, full.totalReturn)
        assertEquals(3500.0 / 13000 * 100, full.totalReturnPercent!!, 1e-9)
        val partial = PortfolioSummary.of(listOf(a, b), divs) { if (it.symbol == "0050") 12000.0 else null }
        assertNull(partial.marketValue)
        assertNull(partial.totalReturn)
        assertEquals(500.0, partial.paidTotal)
        // Nothing sold: buys in the log change nothing, and there is no 已實現損益 to show.
        val buys = listOf(Trade.amount(Instant.EPOCH, TradeAction.BUY, "0050", "0050", 100.0, 10_000.0, ""))
        val bought = PortfolioSummary.of(listOf(a, b), divs, buys) { if (it.symbol == "0050") 12000.0 else 4000.0 }
        assertEquals(full.totalReturn, bought.totalReturn)
        assertEquals(full.totalReturnPercent, bought.totalReturnPercent)
        assertEquals(13000.0, bought.investedCost)
        assertEquals(0, bought.sells)
        assertNull(bought.realizedPercent)
    }

    @Test
    fun theTotalReturnCountsWhatWasSold() {
        val a = holding("0050", 100.0, 100.0)
        val b = holding("0056", 100.0, 30.0, "元大")
        val divs = listOf(Dividend(symbol = "0050", date = Instant.EPOCH, amount = 500.0, status = DividendStatus.PAID))
        val trades = listOf(
            // 100 shares of 0050 sold for 15,000 that had cost 10,000.
            Trade.amount(Instant.EPOCH, TradeAction.SELL, "0050", "0050", 100.0, 15_000.0, "", realized = 5_000.0),
            // An older sale without its result: at 0056's average cost now (50 × 30 = 1,500), sold for 1,200.
            Trade.amount(Instant.EPOCH, TradeAction.SELL, "0056", "0056", 50.0, 1_200.0, "元大"),
        )
        val s = PortfolioSummary.of(listOf(a, b), divs, trades) { if (it.symbol == "0050") 12000.0 else 4000.0 }
        assertEquals(3000.0, s.unrealized)
        assertEquals(2, s.sells)
        assertEquals(4_700.0, s.realized, 1e-9)
        assertEquals(11_500.0, s.soldCost, 1e-9)
        assertEquals(4_700.0 / 11_500 * 100, s.realizedPercent!!, 1e-9)
        assertEquals(24_500.0, s.investedCost, 1e-9)
        // 未實現 3,000 + 已實現 4,700 + 已領配息 500, on 累計投入成本 13,000 + 11,500.
        assertEquals(8_200.0, s.totalReturn!!, 1e-9)
        assertEquals(8_200.0 / 24_500 * 100, s.totalReturnPercent!!, 1e-9)
        // Everything sold: no holdings, no market value, so no total to show.
        val gone = PortfolioSummary.of(emptyList(), divs, trades) { null }
        assertNull(gone.totalReturn)
        assertEquals(2, gone.sells)
    }

    @Test
    fun theTrendIsDrawnOnlyOnDaysEveryCodeHasAClose() {
        val a = holding("0050", 10.0, 1.0)
        val b = holding("0056", 5.0, 1.0)
        val a2 = holding("0050", 10.0, 1.0)
        val quotes = mapOf("0050" to quote("0050", 1.0), "0056" to quote("0056", 1.0))
        val histories = mapOf(
            "0050" to PriceHistory("0050", true, listOf(PricePoint("2026-06-01", 100.0), PricePoint("2026-06-02", 110.0)), "2026-06-02", "x"),
            "0056" to PriceHistory("0056", true, listOf(PricePoint("2026-06-02", 30.0), PricePoint("2026-06-03", 31.0)), "2026-06-03", "x"),
        )
        val points = OverviewTrend.portfolio(listOf(a, b, a2), quotes, histories)
        assertEquals(1, points.size)
        assertEquals(LocalDate.parse("2026-06-02"), points[0].date)
        assertEquals(20 * 110.0 + 5 * 30.0, points[0].value)
        assertEquals(emptyList(), OverviewTrend.missing(listOf(a, b), quotes, histories))
        assertEquals(listOf("0056"), OverviewTrend.missing(listOf(a, b), mapOf("0050" to quote("0050", 1.0), "0056" to quote("0056", 1.0, "USD")), histories))
        assertEquals(listOf("0056"), OverviewTrend.missing(listOf(a, b), quotes, mapOf("0050" to histories.getValue("0050"))))
        assertTrue(OverviewTrend.portfolio(listOf(a, b), quotes, mapOf("0050" to histories.getValue("0050"))).isEmpty())
    }

    @Test
    fun slicesGoLargestFirstWithoutEmptyOnes() {
        val items = listOf("債券" to 10.0, "股票" to 30.0, "股票" to 5.0, "商品" to 0.0, "現金" to 10.0)
        val slices = makeSlices(items, { it.first }, { it.second })
        assertEquals(listOf("股票", "債券", "現金"), slices.map { it.label })
        assertEquals(35.0, slices[0].amount)
        assertEquals(listOf(0, 1, 2), slices.map { it.index })
    }

    @Test
    fun allocationRemindsAboutTwoCodesMakingMostOfThePocket() {
        val slices = listOf(Slice("A", 50.0, 0), Slice("B", 20.0, 1), Slice("C", 30.0, 2)).sortedByDescending { it.amount }
        assertEquals(80.0, Allocation.topTwo(slices, 100.0))
        assertTrue(Allocation.concentrated(slices, 100.0))
        assertTrue(!Allocation.concentrated(slices.take(2), 100.0))
        assertEquals(0.0, Allocation.topTwo(slices, 0.0))
        val brokers = Allocation.brokers(listOf(holding("0050", 1.0, 10.0, "元大"), holding("0056", 2.0, 10.0), holding("00878", 1.0, 5.0, "元大")))
        assertEquals(listOf(Allocation.Broker("元大", 2, 15.0), Allocation.Broker("未指定券商", 1, 20.0)), brokers)
        assertEquals("依持有市值。類型依 ETF 名稱與策略整理。", Allocation.note(true, 0))
        assertEquals("尚缺報價，暫依投入成本。", Allocation.note(false, 2))
        val bond = Fund("00679B", "元大美債20年", Strategy.UNCLASSIFIED, fundType = "國外債券")
        assertEquals("債券", Allocation.spreadKey(0, bond, null))
        assertEquals("外幣", Allocation.spreadKey(2, bond, quote("00679B", 1.0, "USD")))
        assertEquals("新台幣", Allocation.spreadKey(2, bond, null))
    }

    @Test
    fun editingAHoldingKeepsItsIdAccountAndLegacyCode() {
        val old = Holding(symbol = "2330", name = "台積電", shares = 1000.0, unitCost = 500.123, broker = "元大", strategy = Strategy.UNCLASSIFIED,
            sourceAccount = "acct")
        val form = HoldingForm.of(old)
        assertEquals("1000", form.shares)
        assertEquals("500123", form.total, "A plain number, as typedNumber reads it")
        val edited = (form.copy(shares = "2000").build(Fund.starters, Instant.EPOCH) as HoldingForm.Result.Ok).holding
        assertEquals(old.id, edited.id)
        assertEquals("2330", edited.symbol)
        assertEquals("acct", edited.sourceAccount)
        assertEquals(Strategy.UNCLASSIFIED, edited.strategy)
        assertEquals(250.0615, edited.unitCost, 1e-9)
        assertEquals(HoldingForm.Result.Error("目前只支援 ETF，請輸入 ETF 名單中的代號。"), form.copy(symbol = "2317").build(Fund.starters, Instant.EPOCH))
        assertEquals("1.5", HoldingForm.of(old.copy(shares = 1.5)).shares)
    }

    /** iPhone `save()`: an undated holding stays undated unless the date is changed; untouched numbers keep the exact cost. */
    @Test
    fun editingAnUndatedHoldingDoesNotStampToday() {
        val old = Holding(symbol = "0050", name = "元大台灣50", shares = 3.0, unitCost = 100.0 / 3, broker = "", strategy = Strategy.SAVING)
        val opened = Instant.parse("2026-12-17T02:00:00Z")
        val form = HoldingForm.of(old).copy(broker = "國泰")
        val kept = (form.build(Fund.starters, opened, opened) as HoldingForm.Result.Ok).holding
        assertNull(kept.purchaseDate)
        assertEquals(100.0 / 3, kept.unitCost, 0.0)
        val dated = (form.build(Fund.starters, Instant.parse("2026-11-03T02:00:00Z"), opened) as HoldingForm.Result.Ok).holding
        assertEquals(Instant.parse("2026-11-03T02:00:00Z"), dated.purchaseDate)
    }
}
