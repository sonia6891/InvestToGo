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
     * Walks back from today's holdings of [symbol]: a 買進 dated (Taipei day) on or after [exDate] is taken off, a 賣出 on
     * or after it put back, and a split resuming on or after [exDate] (and already by [today]) undone by dividing by its
     * ratio, newest first: the close before the ex-date was in the old units. A trade on a split's resume day is in the
     * new units, so it is undone before the split. With [holding] only that holding's broker counts (trades follow
     * holdings by code and broker, as `applyTrade` files them); without it, or when it is gone, every holding of the
     * code. Never below 0.
     */
    fun beforeExDate(
        portfolio: Portfolio, symbol: String, exDate: String, today: String,
        holding: UUID? = null, splits: List<SplitEvent> = emptyList(),
    ): Double {
        val chosen = holding?.let { id -> portfolio.holdings.firstOrNull { it.id == id && it.symbol == symbol } }
        var shares = chosen?.shares ?: portfolio.holdings.filter { it.symbol == symbol }.sumOf { it.shares }
        // (day, rank, value): rank 1 a trade to undo (value: the shares to add back, negative for a 買進), rank 0 a split
        // (value: its ratio). Newest day first; within a day the trades, which came after the split, go first.
        val steps = mutableListOf<Triple<String, Int, Double>>()
        for (trade in portfolio.trades.orEmpty()) {
            if (trade.symbol != symbol || (trade.action != TradeAction.BUY && trade.action != TradeAction.SELL)) continue
            if (chosen != null && trade.broker != chosen.broker) continue
            if (!(trade.shares.isFinite() && trade.shares >= 0)) continue
            val day = DataChecks.day(trade.date)
            if (day < exDate) continue
            steps += Triple(day, 1, if (trade.action == TradeAction.BUY) -trade.shares else trade.shares)
        }
        for (split in splits) {
            if (split.symbol != symbol || split.resumeDate < exDate || split.resumeDate > today) continue
            if (!(split.ratio > 0 && split.ratio.isFinite())) continue
            steps += Triple(split.resumeDate, 0, split.ratio)
        }
        steps.sortWith(compareByDescending<Triple<String, Int, Double>> { it.first }.thenByDescending { it.second })
        for ((_, rank, value) in steps) {
            if (rank == 1) shares += value else shares /= value
        }
        // A split's ratio such as 1/7 leaves a hair off a whole number of shares.
        val whole = round(shares)
        if (abs(shares - whole) < 1e-6) shares = whole
        return max(shares, 0.0)
    }
}
