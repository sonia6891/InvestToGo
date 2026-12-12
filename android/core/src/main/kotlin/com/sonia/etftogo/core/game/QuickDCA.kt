package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.charCount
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
    UNKNOWN_FUND, INVALID_AMOUNT, INVALID_SHARES;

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

    fun estimatedShares(amount: Long?, close: Double?): Long? {
        if (amount == null || close == null || !close.isFinite() || close <= 0) return null
        val shares = floor(amount.toDouble() / close)
        if (!shares.isFinite() || shares < 1 || shares > 1e10) return null
        return shares.toLong()
    }

    fun closeNote(day: String): String? {
        if (DataChecks.date(day) == null) return null
        val parts = day.split("-")
        if (parts.size != 3) return null
        val month = parts[1].toIntOrNull() ?: return null
        val d = parts[2].toIntOrNull() ?: return null
        return "以 $month/$d 收盤價估算，可改成實際成交股數"
    }

    fun problem(known: Boolean, shares: Long?, amount: Long?): QuickDCAProblem? {
        if (!known) return QuickDCAProblem.UNKNOWN_FUND
        if (amount == null || amount !in 1L..1_000_000_000_000L) return QuickDCAProblem.INVALID_AMOUNT
        if (shares == null || shares !in 1L..10_000_000_000L) return QuickDCAProblem.INVALID_SHARES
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
