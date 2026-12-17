package com.sonia.etftogo.ui.records

import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.swiftRounded
import com.sonia.etftogo.core.support.typedNumber

/** The words and rules of 交易紀錄, 交易明細 and the trade form (iPhone `TradesView`, `TradeDetailSheet`, `TradeFormView`). */
object TradeLog {
    /** The page title: 「2026 年 12 月交易」 for a month, else 交易紀錄. */
    fun title(month: YearMonth?): String = month?.let { "${it.year} 年 ${it.month} 月交易" } ?: "交易紀錄"

    /** The month's entries (Taipei month), or all of them. */
    fun inMonth(trades: List<Trade>, month: YearMonth?): List<Trade> = trades.filter { month == null || YearMonth.of(it.date) == month }

    /** The three filters ("" = all), newest first. */
    fun filtered(all: List<Trade>, symbol: String, action: String, broker: String): List<Trade> =
        all.filter { (symbol.isEmpty() || it.symbol == symbol) && (action.isEmpty() || it.action.rawValue == action) && (broker.isEmpty() || it.broker == broker) }
            .sortedByDescending { it.date }

    fun symbols(all: List<Trade>): List<String> = all.map { it.symbol }.toSortedSet().toList()
    val actions: List<String> = TradeAction.entries.map { it.rawValue }
    fun brokers(all: List<Trade>): List<String> = all.map { it.broker }.filter { it.isNotEmpty() }.toSortedSet().toList()

    fun emptyTitle(month: YearMonth?): String = if (month == null) "還沒有交易紀錄" else "這個月沒有交易紀錄"
    const val emptyDetail = "改動持有時也會自動記在這裡"

    /** Buys and sells in the skin's accent and ink; the other kinds quieter (never the up/down colours). */
    enum class Tone { ACCENT, INK, SUB }
    fun tone(action: TradeAction): Tone = when (action) {
        TradeAction.BUY -> Tone.ACCENT
        TradeAction.SELL -> Tone.INK
        else -> Tone.SUB
    }

    const val deleteTitle = "刪除這筆交易紀錄？"

    fun restoreNote(trade: Trade): String = when (trade.action) {
        TradeAction.BUY -> "還原持有會從這個券商的 ${trade.symbol} 扣回 ${decimal(trade.shares)} 股與 ${money(trade.total)} 元成本；持有因此歸零時一併移除。"
        TradeAction.SELL -> "還原持有會把 ${decimal(trade.shares)} 股以賣出時的平均成本加回 ${trade.symbol}，這筆已實現損益也一併移除。"
        else -> "只會刪除這筆紀錄，目前的持有不會改變。"
    }

    // Form ---------------------------------------------------------------------------------------------------------

    fun formTitle(editing: Boolean): String = if (editing) "編輯交易紀錄" else "新增交易紀錄"
    fun amountTitle(sell: Boolean): String = if (sell) "成交金額（扣除費用後）" else "成交金額（含手續費）"
    fun saveTitle(editing: Boolean): String = if (editing) "儲存修改" else "儲存紀錄"

    /** The same line when adding and when editing. */
    fun formNote(sell: Boolean): String =
        if (sell) "賣出會從同一券商的持有扣掉股數，扣到 0 股就移除這筆持有。" else "買進會加進同一券商的這檔持有。"

    /**
     * What an edited trade's fields start with (iPhone `TradeFormView.load`): plain numbers in the region's decimal mark,
     * never 1.0E7, that [parse] reads back.
     */
    fun sharesText(shares: Double, decimalSeparator: Char = regionDecimalSeparator()): String = plainNumber(shares, decimalSeparator = decimalSeparator)
    /** The amount to the cent: NT$10,000,000 reads 10000000. */
    fun amountText(total: Double, decimalSeparator: Char = regionDecimalSeparator()): String =
        plainNumber(swiftRounded(total * 100) / 100, 2, decimalSeparator)

    /**
     * Shares and amount as numbers, read with the phone region's decimal separator (grouping allowed); null →
     * 「請填寫股數與成交金額。」.
     */
    fun parse(shares: String, amount: String, decimalSeparator: Char = regionDecimalSeparator()): Pair<Double, Double>? {
        val s = typedNumber(shares, decimalSeparator) ?: return null
        val a = typedNumber(amount, decimalSeparator) ?: return null
        return s to a
    }
    const val missingNumbers = "請填寫股數與成交金額。"
}
