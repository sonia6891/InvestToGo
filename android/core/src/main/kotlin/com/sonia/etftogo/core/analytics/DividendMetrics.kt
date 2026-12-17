package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.TAIPEI

// Port of PocketCore Analytics/DividendMetrics.swift.

/**
 * 近 12 個月配息率: the cash distributions per unit with an ex-date in the year up to [to], over the latest close.
 * Every figure keeps the dates it stands on, so a screen can say where it comes from and how old it is.
 */
data class PayoutRate(
    /** Cash per unit over the year. */
    val total: Double,
    /** How many ex-dates the year had. */
    val count: Int,
    val price: Double,
    val priceDate: String,
    /** The year is after [from] and up to [to] (yyyy-MM-dd). */
    val from: String,
    val to: String,
) {
    /** Percent. */
    val rate: Double get() = total / price * 100
}

/** 填息: whether, and on which trading day after the ex-date, the close came back to the close before it. */
sealed interface FillGap {
    /** Back at or above the close before the ex-date on the [days]th trading day (day 1 is the ex-date itself). */
    data class Filled(val days: Int, val on: String) : FillGap
    /** Not back yet after [days] trading days with a close (0: no close since the ex-date yet). */
    data class NotYet(val days: Int) : FillGap
    /** No close before the ex-date in the data, so there is nothing to compare with. */
    data object NoData : FillGap

    /** The 填息 column's words: 「填 3 天」, 「尚未填息」, or "—" when there is nothing to compare with. */
    val text: String get() = when (this) {
        is Filled -> "填 $days 天"
        is NotYet -> "尚未填息"
        NoData -> "—"
    }
}

/** Dividend figures worked out from the exchanges' own data (除權除息結果, 每日收盤), never estimated. */
object DividendMetrics {
    /** The same day a year earlier, in Taipei; null for a malformed day. */
    fun yearBefore(day: String): String? {
        val date = DataChecks.date(day) ?: return null
        return DataChecks.day(date.atZone(TAIPEI).minusYears(1).toInstant())
    }

    /**
     * The year's distributions over [price]. A fund listed less than a year before [today] ([listed]) has no whole
     * year yet and gets null, like one with no distribution in the year or no price. Two lists may carry the same
     * ex-date (an announcement and the result): each day counts once. An amount paid before a split is per old unit, so
     * it is divided by the ratios of the fund's [splits] after its ex-date and up to [today] (`SplitAdjust.units`).
     */
    fun payoutRate(events: List<DividendEvent>, price: Double, priceDate: String, today: String, listed: String? = null,
                   splits: List<SplitEvent> = emptyList()): PayoutRate? {
        if (!(price > 0 && price.isFinite())) return null
        val start = yearBefore(today) ?: return null
        if (listed != null && listed > start) return null
        val byDay = mutableMapOf<String, Double>()
        for (event in events) {
            if (event.exDate > start && event.exDate <= today && event.cash > 0 && event.cash.isFinite()) {
                byDay[event.exDate] = event.cash / SplitAdjust.units(event.symbol, event.exDate, splits, today)
            }
        }
        if (byDay.isEmpty()) return null
        val total = byDay.values.fold(0.0) { a, b -> a + b }
        return PayoutRate(total, byDay.size, price, priceDate, start, today)
    }

    /** The same labels as `OfficialDividends.frequency(of:)`, from the number of ex-dates in a year. */
    fun frequency(count: Int): String? = when {
        count >= 9 -> "月配"
        count in 5..8 -> "雙月配"
        count in 3..4 -> "季配"
        count == 2 -> "半年配"
        count == 1 -> "年配"
        else -> null
    }

    /**
     * 填息天數 for the distribution with ex-date [exDate], from plain daily closes (not adjusted ones: an adjusted
     * series has no gap to fill). The close before the ex-date is the target; counting starts on the ex-date. A split
     * after that close changes the unit, so later closes are put back in the old unit before comparing.
     */
    fun fillGap(exDate: String, bars: List<DailyBar>, splits: List<SplitEvent> = emptyList()): FillGap {
        val days = bars.sortedBy { it.date }
        val before = days.lastOrNull { it.date < exDate } ?: return FillGap.NoData
        if (!(before.close > 0)) return FillGap.NoData
        val after = days.filter { it.date >= exDate }
        val later = splits.filter { it.resumeDate > before.date && it.ratio > 0 && it.ratio.isFinite() }
        for ((offset, bar) in after.withIndex()) {
            val scale = later.filter { it.resumeDate <= bar.date }.fold(1.0) { a, s -> a * s.ratio }
            // A hair of tolerance: closes are two-decimal prices, a product with the split ratio is not.
            if (bar.close * scale >= before.close * (1 - 1e-9)) return FillGap.Filled(offset + 1, bar.date)
        }
        return FillGap.NotYet(after.size)
    }
}

/** One row of a fund's 除息紀錄: an ex-date with its payment day ("" when not announced) and cash per unit (null until announced). */
data class DividendLine(val ex: String, val pay: String, val amount: Double?) {
    val id: String get() = ex

    companion object {
        /**
         * The exchanges' notices (預告表, with a payment day when known) and results (除權除息結果) as one list, one row
         * per ex-date, newest first. A notice keeps its own amount; a result fills it in where the notice had none, and a
         * result with no notice (older than the notices on the phone) gets a row of its own.
         */
        fun merge(notices: List<OfficialDistribution>, results: List<DividendEvent>): List<DividendLine> {
            val byDay = mutableMapOf<String, DividendLine>()
            for (notice in notices) byDay[notice.ex] = DividendLine(notice.ex, notice.pay, notice.amount)
            for (result in results) {
                if (!(result.cash > 0 && result.cash.isFinite())) continue
                val line = byDay[result.exDate]
                if (line != null) {
                    if (line.amount == null) byDay[result.exDate] = line.copy(amount = result.cash)
                } else {
                    byDay[result.exDate] = DividendLine(result.exDate, "", result.cash)
                }
            }
            return byDay.values.sortedByDescending { it.ex }
        }
    }
}
