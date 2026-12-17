package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import kotlin.math.max

/**
 * 已實現損益 over the trade log (PocketCore `RealizedGains`): what the 賣出 brought in against the cost of the shares
 * sold. [realized] adds up their results, [soldCost] the cost of the shares sold (what 累計投入成本 adds to today's
 * holdings), [sells] how many there were.
 */
data class RealizedGains(val realized: Double = 0.0, val soldCost: Double = 0.0, val sells: Int = 0) {
    companion object {
        fun of(holdings: List<Holding>, trades: List<Trade>): RealizedGains {
            var realized = 0.0
            var cost = 0.0
            var sells = 0
            for (trade in trades) {
                if (trade.action != TradeAction.SELL) continue
                val basis = basis(trade, holdings)
                realized += trade.realized ?: (trade.total - basis)
                cost += basis
                sells += 1
            }
            return RealizedGains(realized, cost, sells)
        }

        /**
         * The cost of the shares a 賣出 sold, as undoing it puts them back (`applyTrade`'s undo): its proceeds less its
         * result; an older one without a result at the average cost of its holding (same code and broker) as it stands
         * now, else at the price sold (nothing made). Never below 0.
         */
        fun basis(trade: Trade, holdings: List<Holding>): Double {
            val stored = trade.realized
            val raw = if (stored != null) trade.total - stored else {
                val same = holdings.filter { it.symbol == trade.symbol }
                val holding = same.firstOrNull { it.broker == trade.broker } ?: same.singleOrNull()?.takeIf { trade.broker.isEmpty() }
                holding?.let { it.unitCost * trade.shares } ?: trade.total
            }
            return max(raw, 0.0)
        }
    }
}
