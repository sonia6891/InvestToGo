package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** 符合資格股數: the shares held at the close before the ex-date (PocketCore EligibleSharesTests). */
class EligibleSharesTests {
    private fun holding(shares: Double, broker: String = "", symbol: String = "0056") =
        Holding(symbol = symbol, name = symbol, shares = shares, unitCost = 30.0, broker = broker, strategy = Strategy.INCOME)

    /** Noon in Taipei on [day]. */
    private fun noon(day: String): Instant = DataChecks.date(day)!!.plusSeconds(12 * 3600)

    private fun trade(action: TradeAction, shares: Double, at: Instant, broker: String = "", symbol: String = "0056") =
        Trade.amount(at, action, symbol, symbol, shares, shares * 30, broker)

    private fun held(p: Portfolio, holding: java.util.UUID? = null, splits: List<SplitEvent> = emptyList(), ex: String = "2026-06-18") =
        EligibleShares.beforeExDate(p, "0056", ex, "2026-07-01", holding, splits)

    @Test fun withoutTradesTheyAreTheSharesHeldNow() {
        val a = holding(1000.0, "元大")
        val b = holding(500.0, "國泰")
        val p = Portfolio(holdings = listOf(a, b, holding(70.0, symbol = "0050")))
        assertEquals(1500.0, held(p))
        assertEquals(1000.0, held(p, a.id))
        assertEquals(500.0, held(p, b.id))
    }

    @Test fun aBuyOnTheExDateHasNoRightToItButTheDayBeforeHas() {
        val p = Portfolio(holdings = listOf(holding(1700.0)), trades = listOf(
            trade(TradeAction.BUY, 1000.0, noon("2026-06-10")),
            trade(TradeAction.BUY, 200.0, noon("2026-06-17")),
            trade(TradeAction.BUY, 500.0, noon("2026-06-18")),
        ))
        assertEquals(1200.0, held(p))
    }

    @Test fun aSaleOnTheExDateStillKeepsIt() {
        val p = Portfolio(holdings = listOf(holding(400.0)), trades = listOf(
            trade(TradeAction.SELL, 100.0, noon("2026-06-17")),
            trade(TradeAction.SELL, 500.0, noon("2026-06-18")),
            trade(TradeAction.BUY, 300.0, noon("2026-06-25")),
        ))
        // Held 600 at the close of 06-17 (after its own sale): 400 now − 300 bought + 500 sold on the ex-date.
        assertEquals(600.0, held(p))
    }

    @Test fun theDayIsTaipeis() {
        // 2026-06-17 23:59 and 2026-06-18 00:30 in Taipei.
        val before = Instant.parse("2026-06-17T15:59:00Z")
        val after = Instant.parse("2026-06-17T16:30:00Z")
        val p = Portfolio(holdings = listOf(holding(300.0)), trades = listOf(trade(TradeAction.BUY, 100.0, before), trade(TradeAction.BUY, 200.0, after)))
        assertEquals(100.0, held(p))
    }

    @Test fun aChosenHoldingCountsOnlyItsBrokersTrades() {
        val a = holding(1000.0, "元大")
        val b = holding(800.0, "國泰")
        val p = Portfolio(holdings = listOf(a, b), trades = listOf(
            trade(TradeAction.BUY, 300.0, noon("2026-06-20"), "國泰"),
            trade(TradeAction.SELL, 200.0, noon("2026-06-19"), "元大"),
        ))
        assertEquals(1200.0, held(p, a.id))
        assertEquals(500.0, held(p, b.id))
        assertEquals(1700.0, held(p))
    }

    @Test fun aHoldingSoldOffAfterTheExDateStillCounts() {
        val gone = holding(1000.0)
        val p = Portfolio(trades = listOf(trade(TradeAction.BUY, 1000.0, noon("2026-05-02")), trade(TradeAction.SELL, 1000.0, noon("2026-06-22"))))
        assertEquals(1000.0, held(p))
        assertEquals(1000.0, held(p, gone.id), "A holding no longer here: every holding of the code")
        assertEquals(0.0, held(Portfolio(holdings = listOf(holding(500.0)), trades = listOf(trade(TradeAction.BUY, 500.0, noon("2026-06-18"))))),
            "Bought only on the ex-date: nothing")
    }

    @Test fun otherKindsAndOtherCodesChangeNothing() {
        val now = holding(1000.0)
        val p = Portfolio(holdings = listOf(now), trades = listOf(
            Trade.of(TradeAction.ADJUST, now, noon("2026-06-20")),
            Trade.of(TradeAction.BROKER_IMPORT, now, noon("2026-06-21")),
            trade(TradeAction.BUY, 999.0, noon("2026-06-20"), symbol = "0050"),
        ))
        assertEquals(1000.0, held(p))
    }

    @Test fun neverBelowZero() {
        val p = Portfolio(holdings = listOf(holding(100.0)), trades = listOf(trade(TradeAction.BUY, 500.0, noon("2026-06-20"))))
        assertEquals(0.0, held(p))
    }

    @Test fun aSplitAfterTheExDateIsUndone() {
        // 0050 went 1 → 4 on 2025-06-18; an ex-date in January, today in July.
        val split = SplitEvent("0050", "2025-06-18", 4.0)
        fun of(p: Portfolio) = EligibleShares.beforeExDate(p, "0050", "2025-01-17", "2025-07-01", splits = listOf(split))
        assertEquals(1000.0, of(Portfolio(holdings = listOf(holding(4000.0, symbol = "0050")))))
        // 100 bought before the split (old units), 400 on its resume day and 400 later (new units).
        val p = Portfolio(holdings = listOf(holding(4400.0 + 400 + 400, symbol = "0050")), trades = listOf(
            trade(TradeAction.BUY, 100.0, noon("2025-03-03"), symbol = "0050"),
            trade(TradeAction.BUY, 400.0, noon("2025-06-18"), symbol = "0050"),
            trade(TradeAction.BUY, 400.0, noon("2025-06-20"), symbol = "0050"),
        ))
        assertEquals(1000.0, of(p))
        // Not yet resumed by today, resumed before the ex-date, another code's, or no ratio: nothing undone.
        assertEquals(4000.0, EligibleShares.beforeExDate(Portfolio(holdings = listOf(holding(4000.0, symbol = "0050"))), "0050", "2025-01-17", "2025-06-17",
            splits = listOf(split)))
        assertEquals(4000.0, EligibleShares.beforeExDate(Portfolio(holdings = listOf(holding(4000.0, symbol = "0050"))), "0050", "2025-07-17", "2025-08-01",
            splits = listOf(split, SplitEvent("0056", "2025-07-20", 2.0), SplitEvent("0050", "2025-07-20", 0.0))))
    }

    @Test fun aReverseSplitComesBackToWholeShares() {
        // 7 → 1: 100 units now were 700 before.
        val p = Portfolio(holdings = listOf(holding(100.0)))
        assertEquals(700.0, held(p, splits = listOf(SplitEvent("0056", "2026-06-25", 1.0 / 7))))
    }

    /** A split between the ex-date and today: today's price tells which records were converted (「幫我換算」) and which were not. */
    @Test fun todaysPriceTellsConvertedAndUnconvertedRecordsApart() {
        // 1 → 4 resuming 12/8, after an ex-date of 11/20; 50 today in the new unit (200 before). 1000 held at the
        // ex-date, 100 more bought on 11/25 at 200.
        val split = SplitEvent("0050", "2026-12-08", 4.0)
        fun h(shares: Double, cost: Double) = Holding(symbol = "0050", name = "0050", shares = shares, unitCost = cost, broker = "", strategy = Strategy.INCOME)
        fun t(shares: Double) = Trade.amount(noon("2026-11-25"), TradeAction.BUY, "0050", "0050", shares, 20_000.0, "")
        fun of(p: Portfolio, priceDay: String = "2026-12-18", price: Double = 50.0) =
            EligibleShares.beforeExDate(p, "0050", "2026-11-20", "2026-12-18", splits = listOf(split), price = price, priceDay = priceDay)
        // Nothing converted: 1100 in the old unit.
        assertEquals(1000.0, of(Portfolio(holdings = listOf(h(1100.0, 200.0)), trades = listOf(t(100.0)))))
        // 「幫我換算」: the holding and the trade both in the new unit.
        assertEquals(1000.0, of(Portfolio(holdings = listOf(h(4400.0, 50.0)), trades = listOf(t(400.0)))))
        // The holding recorded in the new unit, the trade left in the old one.
        assertEquals(1000.0, of(Portfolio(holdings = listOf(h(4400.0, 50.0)), trades = listOf(t(100.0)))))
        // A price from before the split tells nothing: read as without a price.
        assertEquals(1000.0, of(Portfolio(holdings = listOf(h(4400.0, 50.0)), trades = listOf(t(100.0))), priceDay = "2026-12-05", price = 200.0))
    }
}

