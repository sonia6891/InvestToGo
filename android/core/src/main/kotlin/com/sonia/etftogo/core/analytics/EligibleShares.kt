package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.round

/**
 * 符合資格股數 (PocketCore `EligibleShares`): the shares held at the close of the trading day before an ex-dividend date,
 * the ones the distribution is paid on. Buying on the ex-date or later gives no right to it (the last day to buy is the
 * trading day before); selling on the ex-date or later still keeps it (T+2 settlement: the seller is still in the
 * register on the record date).
 */
object EligibleShares {
    /**
     * Today's holdings of [symbol] brought back to the close before [exDate]: a 買進 dated (Taipei day) on or after
     * [exDate] is taken off, a 賣出 on or after it put back, each in the units before the ex-date. A split resuming on or
     * after [exDate] (and already by [today]) changed the units since, so every record is divided by the ratios it has
     * been through. A holding is in today's units, and a trade in the units of its own day (one on a split's resume day is
     * in the new units), unless today's [price] (dated [priceDay], when known) says otherwise: a holding still in the old
     * unit (never converted), or a trade before a split already converted by 「幫我換算」 ([SplitAdjust.preSplit] on its cost
     * per unit). With [holding] only that holding and its broker's trades count (trades follow holdings by code and
     * broker, as `applyTrade` files them); without it, or when it is gone, every holding of the code. Never below 0.
     */
    fun beforeExDate(
        portfolio: Portfolio, symbol: String, exDate: String, today: String,
        holding: UUID? = null, splits: List<SplitEvent> = emptyList(),
        price: Double? = null, priceDay: String? = null,
    ): Double {
        val window = SplitAdjust.distinct(splits).filter {
            it.symbol == symbol && it.resumeDate >= exDate && it.resumeDate <= today && it.ratio > 0 && it.ratio.isFinite()
        }
        val total = window.fold(1.0) { product, split -> product * split.ratio }
        // A price from before the latest split is still in the old unit and tells nothing.
        val latest = window.maxOfOrNull { it.resumeDate }
        val known = price?.takeIf { it > 0 && it.isFinite() && (latest == null || priceDay == null || priceDay >= latest) }
        fun same(a: Double, b: Double) = abs(a - b) < 1e-9
        /** The ratios a holding's shares have been through: all of them, or none while its cost is still in the old unit. */
        fun holdingDivisor(unitCost: Double): Double =
            if (known != null && unitCost > 0 && !same(total, 1.0) && SplitAdjust.preSplit(unitCost, known, total)) 1.0 else total
        /** The ratios a trade dated [day] has been through: those by its day, or all of them once it was converted. */
        fun tradeDivisor(day: String, unitCost: Double): Double {
            val own = window.filter { it.resumeDate <= day }.fold(1.0) { product, split -> product * split.ratio }
            val rest = total / own
            if (same(rest, 1.0) || known == null || !(unitCost > 0)) return own
            return if (SplitAdjust.preSplit(unitCost, known, rest)) own else total
        }
        val chosen = holding?.let { id -> portfolio.holdings.firstOrNull { it.id == id && it.symbol == symbol } }
        val held = if (chosen != null) listOf(chosen) else portfolio.holdings.filter { it.symbol == symbol }
        var shares = held.sumOf { it.shares / holdingDivisor(it.unitCost) }
        for (trade in portfolio.trades.orEmpty()) {
            if (trade.symbol != symbol || (trade.action != TradeAction.BUY && trade.action != TradeAction.SELL)) continue
            if (chosen != null && trade.broker != chosen.broker) continue
            if (!(trade.shares.isFinite() && trade.shares >= 0)) continue
            val day = DataChecks.day(trade.date)
            if (day < exDate) continue
            val before = trade.shares / tradeDivisor(day, trade.unitCost)
            shares += if (trade.action == TradeAction.BUY) -before else before
        }
        // A split's ratio such as 1/7 leaves a hair off a whole number of shares.
        val whole = round(shares)
        if (abs(shares - whole) < 1e-6) shares = whole
        return max(shares, 0.0)
    }
}
