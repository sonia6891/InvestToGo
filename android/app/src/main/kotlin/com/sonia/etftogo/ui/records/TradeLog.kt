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
import com.sonia.etftogo.data.undoable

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
    const val emptyDetail = "新增紀錄，或新增、修改、刪除持有時，會自動記在這裡。"
    const val footnote = "交易紀錄是你在這裡的操作與手動輸入，不是券商成交回報。新增買進／賣出會同步調整持有股數。"

    /** Buys and sells in the skin's accent and ink; the other kinds quieter (never the up/down colours). */
    enum class Tone { ACCENT, INK, SUB }
    fun tone(action: TradeAction): Tone = when (action) {
        TradeAction.BUY -> Tone.ACCENT
        TradeAction.SELL -> Tone.INK
        else -> Tone.SUB
    }

    fun detailNote(action: TradeAction): String = if (undoable(action))
        "編輯會先還原這筆原本對持有的變動，再套用修改後的內容。刪除時可以選擇同時還原持有，或只刪除紀錄。"
    else "調整、移除與匯入的紀錄只會從清單刪除，不會改動目前的持有股數；需要時請到持有明細編輯。"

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

    fun formNote(sell: Boolean, editing: Boolean): String {
        val base = if (sell) "賣出會從同一券商的持有扣除股數，平均成本不變；股數歸零時移除該筆持有。"
            else "買進會加到同一檔、同一券商的持有並重新計算平均成本；沒有時新增一筆持有。"
        return if (editing) "修改會先還原原本這筆對持有的變動，再依新的內容調整。$base" else base
    }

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
