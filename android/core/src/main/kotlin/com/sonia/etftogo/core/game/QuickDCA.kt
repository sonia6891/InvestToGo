package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.charCount
import com.sonia.etftogo.core.support.swiftRounded
import com.sonia.etftogo.core.support.swiftTrimAll
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.floor

/** The fund, amount and broker the quick-DCA sheet starts from. Swift's `Int` amount is 64 bits, so `Long`. */
@Serializable
data class QuickDCAPreset(
    @Required val symbol: String,
    @Required val amount: Long,
    @Required val broker: String,
) {
    val isValid: Boolean get() = DataChecks.code(symbol) && amount in 1L..1_000_000_000_000L && broker.charCount <= 120
}

data class QuickDCADefaults(val symbol: String?, val amount: Long?, val broker: String)

enum class QuickDCAProblem {
    UNKNOWN_FUND, INVALID_AMOUNT, INVALID_SHARES, INVALID_DEBIT;

    val message: String? get() = if (this == UNKNOWN_FUND) "找不到這檔 ETF" else null
}

object QuickDCA {
    fun defaults(preset: QuickDCAPreset?, onboardingSymbol: String?, onboardingMonthly: Long?, portfolio: Portfolio): QuickDCADefaults {
        val held = portfolio.holdings.map { it.symbol }.toSet()
        val latestHeldBuy = (portfolio.trades ?: emptyList()).filter { it.action == TradeAction.BUY && it.symbol in held }
            .maxByOrNull { it.date }?.symbol
        val amount: Long? = preset?.amount ?: if ((onboardingMonthly ?: 0) > 0) onboardingMonthly else null
        val symbol = preset?.symbol ?: onboardingSymbol ?: latestHeldBuy
        // The last quick DCA's own broker first; otherwise where this code was bought, so an empty broker never opens a
        // third holding of a code held at two brokers (QUICKDCA M9).
        val presetBroker = preset?.broker?.swiftTrimAll() ?: ""
        val broker = presetBroker.ifEmpty { symbol?.let { broker(it, portfolio) } ?: "" }
        return QuickDCADefaults(symbol, amount, broker)
    }

    /**
     * The broker a quick DCA of `symbol` should go to: the broker of that code's latest buy that named one, else the
     * only broker the code is held at; null when neither says.
     */
    fun broker(symbol: String, portfolio: Portfolio): String? {
        val named = (portfolio.trades ?: emptyList()).filter {
            it.action == TradeAction.BUY && it.symbol == symbol && it.broker.swiftTrimAll().isNotEmpty()
        }
        named.maxByOrNull { it.date }?.let { return it.broker.swiftTrimAll() }
        val held = portfolio.holdings.filter { it.symbol == symbol }.map { it.broker.swiftTrimAll() }.toSet()
        if (held.size != 1) return null
        return held.first().ifEmpty { null }
    }

    /**
     * Whole shares the monthly budget [amount] buys at [close] once the broker's fee is paid out of it: the largest n
     * with n × close + fee(n × close) ≤ budget. A Taiwan broker's 定期定額 debit includes the fee (成交金額＋手續費 stays
     * within the amount set: KGI and Chang Hwa Bank securities FAQs), so the budget does not all go into shares. The fee
     * is [SellCosts.fee] at the person's rate for the broker (0.1425% × their discount, at least their minimum).
     */
    fun estimatedShares(amount: Long?, close: Double?, rate: FeeRate): Long? {
        if (amount == null || close == null || !close.isFinite() || close <= 0) return null
        val budget = amount.toDouble()
        val valid = rate.valid
        // What n shares cost with the fee only grows with n, so the most the budget covers is found by halving. Past
        // 1e10 shares there is no estimate, so the search stops there and stays in exact whole numbers.
        var low = 0.0
        var high = minOf(floor(budget / close), 1e10 + 1)
        if (!(high >= 1)) return null
        while (low < high) {
            val mid = floor((low + high + 1) / 2)
            if (cost(mid, close, valid) <= budget + 1e-6) low = mid else high = mid - 1
        }
        if (low < 1 || low > 1e10) return null
        return low.toLong()
    }

    /**
     * 實際扣款（含手續費） for [shares] at [close]: the price plus the broker's fee at [rate], to the dollar. The sheet
     * starts from it; the person changes it to what the broker's statement says, and the buy's cost is what they keep.
     */
    fun debit(shares: Long?, close: Double?, rate: FeeRate): Long? {
        if (shares == null || shares < 1 || close == null || !close.isFinite() || close <= 0) return null
        val total = swiftRounded(cost(shares.toDouble(), close, rate.valid))
        if (!total.isFinite() || total < 1 || total > 1e12) return null
        return total.toLong()
    }

    /** The price of [shares] at [close] plus the broker's fee on it. */
    private fun cost(shares: Double, close: Double, rate: FeeRate): Double = shares * close + SellCosts.fee(shares * close, rate)

    fun closeNote(day: String): String? {
        if (DataChecks.date(day) == null) return null
        val parts = day.split("-")
        if (parts.size != 3) return null
        val month = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return "以 $month/$d 收盤價估算，可改成實際成交股數"
    }

    /**
     * What stops 「記好了」: an unknown code, then the budget ([amount], kept for next time), the share count, and the
     * debit (the buy's cost), each a whole number above 0.
     */
    fun problem(known: Boolean, shares: Long?, amount: Long?, debit: Long?): QuickDCAProblem? {
        if (!known) return QuickDCAProblem.UNKNOWN_FUND
        if (amount == null || amount !in 1L..1_000_000_000_000L) return QuickDCAProblem.INVALID_AMOUNT
        if (shares == null || shares !in 1L..10_000_000_000L) return QuickDCAProblem.INVALID_SHARES
        if (debit == null || debit !in 1L..1_000_000_000_000L) return QuickDCAProblem.INVALID_DEBIT
        return null
    }

    /** 「12,000」: grouped by thousands, as iPhone's zh_Hant_TW decimal formatter writes it. */
    fun amountText(amount: Long): String = "%,d".format(Locale.ROOT, amount)
}

/** A buy dated in `month` is still in the trade log. */
fun Portfolio.hasBuy(month: YearMonth): Boolean = (trades ?: emptyList()).any { it.action == TradeAction.BUY && YearMonth.of(it.date) == month }

/** 本月已記到定投, derived from the records: the streak month is set and a buy still stands. */
fun Portfolio.dcaLogged(month: YearMonth): Boolean = (game?.dcaMonths?.contains(month) ?: false) && hasBuy(month)

/** `isDone(quest, month)`, except that 本月定投一次 needs a buy still in the records. */
fun GameState.isDone(quest: Quest, month: YearMonth, records: Portfolio): Boolean {
    if (!isDone(quest, month)) return false
    return if (quest.trigger == QuestTrigger.DCA_LOGGED) records.hasBuy(month) else true
}
