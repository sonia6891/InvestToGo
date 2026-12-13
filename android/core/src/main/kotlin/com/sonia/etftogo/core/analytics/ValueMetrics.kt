package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.swiftTrimAll
import kotlinx.serialization.Serializable

// Port of PocketCore Analytics/ValueMetrics.swift.

/**
 * One listed stock's figures from the exchanges' daily 本益比、殖利率及股價淨值比 tables; null where the table shows
 * none (a company with a loss has no 本益比).
 */
@Serializable
data class StockValuation(
    val pe: Double? = null,
    val pb: Double? = null,
    /** Percent. */
    val yield: Double? = null,
)

/** A holdings-weighted figure and how much of the fund it stands on. */
data class WeightedFigure(
    val value: Double,
    /** Disclosed weight (percent of the fund) of the holdings that had the figure. */
    val covered: Double,
    /** How many holdings had it. */
    val count: Int,
)

/**
 * 價值 for one ETF from its disclosed stock holdings. 本益比 and 股價淨值比 are weighted harmonic means (the fund's
 * share of price over its share of earnings or book value), 殖利率 a weighted mean. Each is null when the holdings
 * that have it cover less than [ValueMetrics.minimumCoverage] of the disclosed weight.
 */
data class FundValuation(
    val pe: WeightedFigure?,
    val pb: WeightedFigure?,
    val yield: WeightedFigure?,
    /** Sum of the disclosed holding weights (percent of the fund). */
    val disclosed: Double,
    /** The part of it found in the tables at all. */
    val matched: Double,
)

/** The fund's own 近 12 個月殖利率 at one month's last close. */
data class MonthYield(
    val month: String,
    val day: String,
    /** Percent. */
    val yield: Double,
)

object ValueMetrics {
    /** Below half of the disclosed weight a weighted figure says more about the gaps than the fund: not shown. */
    const val minimumCoverage = 0.5
    /** 殖利率歷史位置 needs at least two years of month-end figures. */
    const val minimumSamples = 24

    /**
     * The exchange code inside a holding's symbol ("2330", "2330 TT", "2330.TW" → "2330"); null for anything that
     * is not a Taiwan listing code (foreign tickers, bonds, futures).
     */
    fun key(symbol: String): String? {
        val first = symbol.swiftTrimAll().split(' ', '.').firstOrNull { it.isNotEmpty() } ?: ""
        val upper = first.uppercase()
        val ascii = upper.all { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' }
        if (!ascii || upper.length !in 4..6 || upper[0] !in '0'..'9') return null
        return upper
    }

    /** The fund's weighted figures from [table] (stock code → figures, see [key]). */
    fun fund(snapshot: ComponentSnapshot, table: Map<String, StockValuation>): FundValuation {
        val disclosed = snapshot.components.fold(0.0) { a, c -> a + maxOf(c.weight, 0.0) }
        var matched = 0.0
        val pe = mutableListOf<Pair<Double, Double>>()
        val pb = mutableListOf<Pair<Double, Double>>()
        val dividendYield = mutableListOf<Pair<Double, Double>>()
        for (holding in snapshot.components) {
            if (!(holding.weight > 0 && holding.weight.isFinite())) continue
            val code = key(holding.symbol) ?: continue
            val row = table[code] ?: continue
            matched += holding.weight
            row.pe?.let { if (it > 0 && it.isFinite()) pe += holding.weight to it }
            row.pb?.let { if (it > 0 && it.isFinite()) pb += holding.weight to it }
            // 0% is a real yield (no dividend paid), unlike a 0 本益比.
            row.yield?.let { if (it >= 0 && it.isFinite()) dividendYield += holding.weight to it }
        }
        return FundValuation(harmonic(pe, disclosed), harmonic(pb, disclosed), mean(dividendYield, disclosed), disclosed, matched)
    }

    private fun enough(covered: Double, disclosed: Double): Boolean = disclosed > 0 && covered / disclosed >= minimumCoverage

    /** Σw ÷ Σ(w ÷ x) over (weight, value) pairs. */
    fun harmonic(pairs: List<Pair<Double, Double>>, disclosed: Double): WeightedFigure? {
        val covered = pairs.fold(0.0) { a, p -> a + p.first }
        val inverse = pairs.fold(0.0) { a, p -> a + p.first / p.second }
        if (!(enough(covered, disclosed) && inverse > 0)) return null
        return WeightedFigure(covered / inverse, covered, pairs.size)
    }

    /** Σ(w × x) ÷ Σw over (weight, value) pairs. */
    fun mean(pairs: List<Pair<Double, Double>>, disclosed: Double): WeightedFigure? {
        val covered = pairs.fold(0.0) { a, p -> a + p.first }
        if (!(enough(covered, disclosed) && covered > 0)) return null
        val total = pairs.fold(0.0) { a, p -> a + p.first * p.second }
        return WeightedFigure(total / covered, covered, pairs.size)
    }

    /**
     * Where [value] sits among [history]: the share (0…100) of past values at or below it. null with fewer than
     * [minimum] past values, so a short record is never ranked.
     */
    fun percentile(value: Double, history: List<Double>, minimum: Int = minimumSamples): Double? {
        val past = history.filter { it.isFinite() }
        if (!value.isFinite() || past.size < minimum || past.isEmpty()) return null
        return past.count { it <= value }.toDouble() / past.size * 100
    }

    /**
     * The fund's 近 12 個月殖利率 at each month's last close: the cash distributions with an ex-date in the year up
     * to that close, over that close (plain closes, as the yield was then). Months whose year starts before the
     * first bar, or has a split in it (two units mixed), are left out.
     */
    fun monthlyYields(bars: List<DailyBar>, dividends: List<DividendEvent>, splits: List<SplitEvent> = emptyList()): List<MonthYield> {
        val days = bars.sortedBy { it.date }
        val first = days.firstOrNull() ?: return emptyList()
        val lastOfMonth = mutableMapOf<String, DailyBar>()
        for (bar in days) if (bar.close > 0 && bar.close.isFinite()) lastOfMonth[bar.date.take(7)] = bar
        val cash = mutableMapOf<String, Double>()
        for (event in dividends) if (event.cash > 0 && event.cash.isFinite()) cash[event.exDate] = event.cash
        val out = mutableListOf<MonthYield>()
        for (month in lastOfMonth.keys.sorted()) {
            val bar = lastOfMonth.getValue(month)
            val start = DividendMetrics.yearBefore(bar.date) ?: continue
            if (!(first.date <= start)) continue
            if (splits.any { it.resumeDate > start && it.resumeDate <= bar.date }) continue
            val total = cash.filter { it.key > start && it.key <= bar.date }.values.fold(0.0) { a, b -> a + b }
            out += MonthYield(month, bar.date, total / bar.close * 100)
        }
        return out
    }
}
