package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** 已實現損益 and the cost of the shares sold (PocketCore RealizedGainsTests). */
class RealizedGainsTests {
    private fun holding(symbol: String, shares: Double, unitCost: Double, broker: String = "") =
        Holding(symbol = symbol, name = symbol, shares = shares, unitCost = unitCost, broker = broker, strategy = Strategy.SAVING)

    private fun trade(action: TradeAction, symbol: String, shares: Double, amount: Double, broker: String = "", realized: Double? = null) =
        Trade.amount(Instant.EPOCH, action, symbol, symbol, shares, amount, broker, realized)

    @Test fun nothingSoldIsNothingRealized() {
        val buys = listOf(trade(TradeAction.BUY, "0050", 1000.0, 50_000.0))
        assertEquals(RealizedGains(0.0, 0.0, 0), RealizedGains.of(listOf(holding("0050", 1000.0, 50.0)), buys))
        assertEquals(RealizedGains(), RealizedGains.of(emptyList(), emptyList()))
    }

    @Test fun eachSaleCountsItsResultAndTheCostOfWhatItSold() {
        val holdings = listOf(holding("0056", 900.0, 35.0, "元大"), holding("00878", 500.0, 20.0))
        val trades = listOf(
            // Logged with its result: 30,000 in, 25,000 of cost.
            trade(TradeAction.SELL, "0050", 500.0, 30_000.0, realized = 5_000.0),
            // A loss.
            trade(TradeAction.SELL, "0050", 100.0, 4_500.0, realized = -500.0),
            // Older, without a result: its holding's average cost now (100 × 35).
            trade(TradeAction.SELL, "0056", 100.0, 4_000.0, "元大"),
            // Older, the broker left out, the only holding of the code (200 × 20).
            trade(TradeAction.SELL, "00878", 200.0, 4_400.0),
            // Older, its holding gone: at the price sold, nothing made.
            trade(TradeAction.SELL, "006208", 10.0, 1_200.0, "國泰"),
            trade(TradeAction.BUY, "0056", 1000.0, 35_000.0, "元大"),
        )
        val gains = RealizedGains.of(holdings, trades)
        assertEquals(5, gains.sells)
        assertEquals(5_000.0 - 500 + 500 + 400 + 0, gains.realized, 1e-9)
        assertEquals(25_000.0 + 5_000 + 3_500 + 4_000 + 1_200, gains.soldCost, 1e-9)
        assertEquals(3_500.0, RealizedGains.basis(trades[2], holdings))
        // Two holdings of the code and no broker on the sale: none is its own, so at the price sold.
        val two = holdings + holding("0056", 100.0, 10.0, "國泰")
        assertEquals(4_000.0, RealizedGains.basis(trade(TradeAction.SELL, "0056", 100.0, 4_000.0), two))
    }
}
