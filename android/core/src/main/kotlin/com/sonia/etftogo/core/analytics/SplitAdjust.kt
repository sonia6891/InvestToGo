package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.swiftRounded
import kotlin.math.floor
import kotlin.math.sqrt

// Port of PocketCore Analytics/SplitAdjust.swift.

/**
 * A holding recorded before an ETF split, and what it becomes in the new unit (iPhone `SplitQuestion`). 集保 converts
 * the units in the account by itself and the total cost stays the same, so the shares multiply by the ratio and the
 * cost per unit divides by it. After a reverse split ([reverse]) units under one are paid out in cash, so the shares
 * round down to whole units.
 */
data class SplitQuestion(val holding: Holding, val split: SplitEvent) {
    val reverse: Boolean get() = split.ratio < 1
    /** The shares in the new unit. */
    val shares: Double get() = SplitAdjust.convertedShares(holding.shares, split.ratio)
    /** The cost per unit in the new unit. */
    val unitCost: Double get() = holding.unitCost / split.ratio
    /** What 「我記的已經是分割後的股數」 stores, so this holding is not asked about this split again on this phone. */
    val dismissKey: String get() = SplitAdjust.dismissKey(holding.id.toString().uppercase(), holding.symbol, split.resumeDate)
    /** What 「幫我換算」 stores once the trades of this code at this broker are converted, so a second holding there does not convert them again. */
    val tradesKey: String get() = SplitAdjust.tradesKey(holding.symbol, holding.broker, split.resumeDate)

    /** 「0053 分割」, 「00674R 反分割」. */
    val title: String get() = "${holding.symbol} ${if (reverse) "反分割" else "分割"}"

    /**
     * 「0053 在 12/8 分割（1 股變 8 股）。你記的 1,000 股要改成 8,000 股、每股成本 214.75 元改成 26.84 元嗎？總成本不變。」;
     * after a reverse split it says that units under one come back in cash.
     */
    val message: String get() {
        val day = SplitAdjust.monthDay(split.resumeDate)
        val head = if (reverse) "${holding.symbol} 在 $day 反分割（${SplitAdjust.count(1 / split.ratio)} 股併成 1 股）。"
            else "${holding.symbol} 在 $day 分割（1 股變 ${SplitAdjust.count(split.ratio)} 股）。"
        val ask = "你記的 ${decimal(holding.shares)} 股要改成 ${decimal(shares)} 股、每股成本 ${decimal(holding.unitCost)} 元改成 ${decimal(unitCost)} 元嗎？"
        val whole = holding.shares * split.ratio - shares < 1e-6
        val tail = if (!reverse) "總成本不變。" else (if (whole) "總成本不變。" else "") + "不足 1 股的部分會以現金退還。"
        return head + ask + tail
    }

    /** The button that converts. */
    val convertTitle: String get() = "幫我換算"
    /** The button that keeps the holding as it is. */
    val keepTitle: String get() = if (reverse) "我記的已經是反分割後的股數" else "我記的已經是分割後的股數"
}

/**
 * ETF splits (證交所 ETF 分割／反分割) for the person's own records and for per-unit figures over a year. Holdings recorded
 * before a split keep the old unit until they are converted ([question], [apply]); distributions paid before a split
 * are per old unit, as the issuers and the exchange show them, so a yield over today's price divides them by the
 * ratios since ([units]).
 */
object SplitAdjust {
    /** How long after a split holdings recorded before it are still asked about. */
    const val QUESTION_DAYS = 365L

    private fun usable(split: SplitEvent) = split.ratio > 0 && split.ratio.isFinite() && split.ratio != 1.0

    /** The same split listed twice (two downloads put together) counts once. */
    fun distinct(splits: List<SplitEvent>): List<SplitEvent> = splits.distinctBy { it.symbol to it.resumeDate }

    /**
     * How many of today's units one unit of [symbol] held on [day] became: the product of the ratios of its splits after
     * [day] and up to [today]. A split on [day] itself is not counted: an ex-date on the resume day is already in the new
     * unit. 1 without such a split.
     */
    fun units(symbol: String, day: String, splits: List<SplitEvent>, today: String): Double =
        distinct(splits).filter { it.symbol == symbol && usable(it) && it.resumeDate > day && it.resumeDate <= today }
            .fold(1.0) { product, split -> product * split.ratio }

    /** [symbol]'s latest split on or before [today] and at most [QUESTION_DAYS] days before it; null when none. */
    fun recent(symbol: String, splits: List<SplitEvent>, today: String): SplitEvent? {
        val now = DataChecks.date(today) ?: return null
        val earliest = DataChecks.day(now.minusSeconds(QUESTION_DAYS * 86_400))
        return distinct(splits).filter { it.symbol == symbol && usable(it) && it.resumeDate <= today && it.resumeDate >= earliest }
            .maxByOrNull { it.resumeDate }
    }

    /**
     * Whether a cost per unit [unitCost] against today's [price] is still in the unit before a split with [ratio]: it is
     * on the far side of the geometric middle of the two units (above √ratio for a split, below it for a reverse one).
     * A holding already converted, or recorded in the new unit, never is, whatever the price did in between, so asking
     * again after a sync or on a second phone finds nothing.
     */
    fun preSplit(unitCost: Double, price: Double, ratio: Double): Boolean {
        if (!(unitCost > 0 && price > 0 && ratio > 0 && ratio.isFinite() && ratio != 1.0)) return false
        val x = unitCost / price
        return if (ratio > 1) x > sqrt(ratio) else x < sqrt(ratio)
    }

    /** Shares in the new unit: × ratio, rounded down to whole units after a reverse split (the rest is paid in cash). */
    fun convertedShares(shares: Double, ratio: Double): Double =
        if (ratio >= 1) shares * ratio else floor(shares * ratio + 1e-9)

    /**
     * The question for [holding], or null. It is asked when its code had a split in the past [QUESTION_DAYS] days
     * ([recent]), the holding was bought before the resume day (or has no purchase date), [dismissed] does not hold its
     * [SplitQuestion.dismissKey], the latest [price] (dated [priceDay], when known) is from the resume day on, and the
     * holding's cost per unit is still in the old unit ([preSplit]). A reverse split that would leave no whole unit is not
     * asked about.
     */
    fun question(holding: Holding, splits: List<SplitEvent>, price: Double?, priceDay: String?, today: String,
                 dismissed: Set<String> = emptySet()): SplitQuestion? {
        val split = recent(holding.symbol, splits, today) ?: return null
        val bought = holding.purchaseDate?.let { DataChecks.day(it) }
        if (bought != null && bought >= split.resumeDate) return null
        if (price == null || !(price > 0 && price.isFinite())) return null
        if (priceDay != null && priceDay < split.resumeDate) return null
        if (!(holding.shares > 0) || !preSplit(holding.unitCost, price, split.ratio)) return null
        val question = SplitQuestion(holding, split)
        if (question.dismissKey in dismissed || !(question.shares > 0)) return null
        return question
    }

    /** The first holding, in the list's order, that has a question; [quote] gives a code's latest price and its day. */
    fun first(holdings: List<Holding>, splits: List<SplitEvent>, today: String, dismissed: Set<String>,
              quote: (String) -> Pair<Double, String>?): SplitQuestion? =
        holdings.firstNotNullOfOrNull { holding ->
            if (recent(holding.symbol, splits, today) == null) return@firstNotNullOfOrNull null
            val price = quote(holding.symbol)
            question(holding, splits, price?.first, price?.second, today, dismissed)
        }

    /**
     * 「幫我換算」: the holding in the new unit and, with [trades], the trade log entries of the same code at the same
     * broker dated (Taipei) before the resume day (shares × ratio, cost per unit ÷ ratio; the money paid or received and
     * the realized gain stay). The trades are left as they are when another holding of the same code at the same broker,
     * bought before the resume day, is already in the new unit: 「幫我換算」 converted them with it (on this phone or another
     * that did not keep [SplitQuestion.tradesKey]). A trade's own cost says nothing here: one bought years ago in the old
     * unit can be near today's price. Dividend records are left as they are. Nothing changes when the holding is gone or
     * its cost against [price] is no longer in the old unit (converted meanwhile, on this phone or another).
     */
    fun apply(portfolio: Portfolio, question: SplitQuestion, price: Double, trades: Boolean = true): Portfolio {
        val split = question.split
        val holding = portfolio.holdings.firstOrNull { it.id == question.holding.id } ?: return portfolio
        val ratio = split.ratio
        if (holding.symbol != split.symbol || !usable(split) || !preSplit(holding.unitCost, price, ratio)) return portfolio
        val shares = convertedShares(holding.shares, ratio)
        if (!(shares > 0)) return portfolio
        val holdings = portfolio.holdings.map { if (it.id == holding.id) it.copy(shares = shares, unitCost = it.unitCost / ratio) else it }
        val converted = portfolio.holdings.any {
            it.id != holding.id && it.symbol == holding.symbol && it.broker == holding.broker && it.shares > 0 && it.unitCost > 0 &&
                (it.purchaseDate?.let { day -> DataChecks.day(day) < split.resumeDate } ?: true) && !preSplit(it.unitCost, price, ratio)
        }
        val log = if (!trades || converted) portfolio.trades else portfolio.trades?.map { trade ->
            if (trade.symbol == holding.symbol && trade.broker == holding.broker && DataChecks.day(trade.date) < split.resumeDate)
                trade.copy(shares = trade.shares * ratio, unitCost = trade.unitCost / ratio)
            else trade
        }
        return portfolio.copy(holdings = holdings, trades = log)
    }

    /** iPhone keys: holding id (upper-case, as Swift writes a UUID), code and resume day. */
    fun dismissKey(holdingID: String, symbol: String, resumeDate: String): String = "$holdingID|$symbol|$resumeDate"
    fun tradesKey(symbol: String, broker: String, resumeDate: String): String = "trades|$symbol|$broker|$resumeDate"

    /** The kept keys from their stored text (one per line). */
    fun keys(stored: String?): Set<String> = stored?.split('\n')?.filter { it.isNotEmpty() }?.toSet() ?: emptySet()
    /** [stored] with [added] (one key per line, in the order they were kept). */
    fun adding(stored: String?, vararg added: String): String {
        val list = stored?.split('\n')?.filter { it.isNotEmpty() }?.toMutableList() ?: mutableListOf()
        for (key in added) if (key !in list) list += key
        return list.joinToString("\n")
    }

    /** "2026-12-08" → "12/8". */
    internal fun monthDay(day: String): String {
        val parts = day.split('-')
        if (parts.size != 3) return day
        return "${parts[1].toIntOrNull() ?: parts[1]}/${parts[2].toIntOrNull() ?: parts[2]}"
    }

    /** A ratio as a whole count of units ("8"). */
    internal fun count(value: Double): String = swiftRounded(value).toLong().toString()
}
