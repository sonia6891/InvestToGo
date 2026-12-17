package com.sonia.etftogo.ui.pocket

import com.sonia.etftogo.core.analytics.RealizedGains
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.models.industry
import com.sonia.etftogo.core.models.region
import com.sonia.etftogo.data.market.ValuePoint
import java.time.LocalDate

/** 怪獸's figures (iPhone `PocketSummary`): a row per holding, largest value first, and the total. */
data class PocketSummary(
    val rows: List<Row>,
    /** Null when no holding has a price. */
    val total: Double?,
    /** Gain or loss of the priced holdings, and that as a percent of their cost. */
    val gain: Double,
    val gainPercent: Double?,
    val missing: Int,
) {
    data class Row(val holding: Holding, val value: Double?, /** Percent of the total. */ val share: Double?, /** On cost, in percent. */ val gainPercent: Double?)

    companion object {
        fun of(holdings: List<Holding>, value: (Holding) -> Double?): PocketSummary {
            val valued = holdings.map { it to value(it) }
            val priced = valued.filter { it.second != null }
            val total = if (priced.isEmpty()) null else priced.sumOf { it.second ?: 0.0 }
            val cost = priced.sumOf { it.first.cost }
            val gain = (total ?: 0.0) - cost
            val rows = valued.map { (holding, v) ->
                val share = v?.let { x -> total?.let { if (it > 0) x / it * 100 else null } }
                val percent = v?.let { x -> if (holding.cost > 0) (x - holding.cost) / holding.cost * 100 else null }
                Row(holding, v, share, percent)
            }.sortedByDescending { it.value ?: -1.0 }
            return PocketSummary(rows, total, gain, if (total != null && cost > 0) gain / cost * 100 else null, valued.size - priced.size)
        }

        /** 「名稱 · 49.8%」 under a holding's code. */
        fun detail(row: Row): String {
            val name = row.holding.name.ifEmpty { row.holding.symbol }
            return row.share?.let { "$name · ${"%.1f".format(java.util.Locale.ROOT, it)}%" } ?: name
        }
    }
}

/**
 * 資產總覽's 報酬與配息 (iPhone `PortfolioSummary`). [realized] and [soldCost] come from the 賣出 in the trade log
 * ([RealizedGains]); with nothing sold every figure is the holdings' own.
 */
data class PortfolioSummary(
    val cost: Double,
    val marketValue: Double?,
    val paidTotal: Double,
    /** 已實現損益: what the 賣出 made over the cost of the shares sold. */
    val realized: Double = 0.0,
    /** The cost of the shares sold. */
    val soldCost: Double = 0.0,
    val sells: Int = 0,
) {
    val unrealized: Double? get() = marketValue?.let { it - cost }
    val unrealizedPercent: Double? get() = unrealized?.let { if (cost > 0) it / cost * 100 else null }
    /** On the cost of the shares sold, in percent. */
    val realizedPercent: Double? get() = if (soldCost > 0) realized / soldCost * 100 else null
    /** 累計投入成本: the cost of the holdings now and of the shares sold. */
    val investedCost: Double get() = cost + soldCost
    /** 含息總報酬: 未實現 + 已實現 + 已領配息, on 累計投入成本. */
    val totalReturn: Double? get() = unrealized?.let { it + realized + paidTotal }
    val totalReturnPercent: Double? get() = totalReturn?.let { if (investedCost > 0) it / investedCost * 100 else null }

    companion object {
        /** 市值 only when every holding has one (iPhone `PortfolioStore.summary`). */
        fun of(holdings: List<Holding>, dividends: List<Dividend>, trades: List<Trade> = emptyList(), value: (Holding) -> Double?): PortfolioSummary {
            val values = holdings.map(value)
            val market = if (holdings.isEmpty() || values.any { it == null }) null else values.sumOf { it ?: 0.0 }
            val gains = RealizedGains.of(holdings, trades)
            return PortfolioSummary(holdings.sumOf { it.cost }, market, dividends.filter { it.status == DividendStatus.PAID }.sumOf { it.amount },
                gains.realized, gains.soldCost, gains.sells)
        }
    }
}

/** 資產歷史走勢 (iPhone `TrendMath.portfolio` and `OverviewTrend`). */
object OverviewTrend {
    /** Held codes without a 台幣 quote or a saved history: nothing is drawn until every one has both. */
    fun missing(holdings: List<Holding>, quotes: Map<String, Quote>, histories: Map<String, PriceHistory>?): List<String> =
        holdings.map { it.symbol }.toSet().sorted().filter { quotes[it]?.isTWD != true || histories?.get(it) == null }

    /** The pocket's value per day: the held shares × each day's close, only on days every code has a close. */
    fun portfolio(holdings: List<Holding>, quotes: Map<String, Quote>, histories: Map<String, PriceHistory>?): List<ValuePoint> {
        val shares = linkedMapOf<String, Double>()
        for (h in holdings) shares[h.symbol] = (shares[h.symbol] ?: 0.0) + h.shares
        if (shares.isEmpty()) return emptyList()
        val totals = HashMap<String, Double>()
        val counts = HashMap<String, Int>()
        for ((symbol, quantity) in shares) {
            val history = histories?.get(symbol)
            if (quotes[symbol]?.isTWD != true || history == null) return emptyList()
            for (point in history.points) {
                totals[point.date] = (totals[point.date] ?: 0.0) + quantity * point.close
                counts[point.date] = (counts[point.date] ?: 0) + 1
            }
        }
        return totals.filter { counts[it.key] == shares.size }
            .mapNotNull { (day, value) -> runCatching { ValuePoint(LocalDate.parse(day), value) }.getOrNull() }
            .sortedBy { it.date }
    }
}

/** A share of a donut or bar list (iPhone `Slice`); [index] picks the series colour. */
data class Slice(val label: String, val amount: Double, val index: Int)

/** Totals by key, largest first, zero and below left out (iPhone `makeSlices`). Ties go by label so the order is fixed. */
fun <T> makeSlices(items: List<T>, key: (T) -> String, value: (T) -> Double): List<Slice> {
    val totals = linkedMapOf<String, Double>()
    for (item in items) { val k = key(item); totals[k] = (totals[k] ?: 0.0) + value(item) }
    return totals.filter { it.value > 0 }.entries.sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
        .mapIndexed { i, e -> Slice(e.key, e.value, i) }
}

/** 資產配置 and 資產總覽's groupings (iPhone `AllocationSection`, `OverviewView.spreadKey`). */
object Allocation {
    val spreadTabs = listOf("產業", "國家", "幣別")
    val spreadNotes = listOf(
        "依 ETF 名稱歸類的主題，債券與商品另列；不是成分股的產業權重（成分股請看持股透視）。",
        "依基金類型與名稱判斷投資地區。",
        "依報價的交易幣別；外幣級別不計入台幣市值。",
    )
    val tabs = listOf("類型分類", "產業分布", "持股透視")

    /** The fund of a holding, or a bare one from the holding (iPhone `fund(for:)`). */
    fun fund(holding: Holding, funds: List<Fund>): Fund = funds.firstOrNull { it.id == holding.symbol } ?: Fund(holding.symbol, holding.name, holding.strategy)

    /** The theme from the ETF's name; bonds and commodities by asset kind. */
    fun industryKey(fund: Fund): String = fund.industry ?: fund.assetKind

    fun spreadKey(tab: Int, fund: Fund, quote: Quote?): String = when (tab) {
        0 -> industryKey(fund)
        1 -> fund.region
        else -> if (quote?.isTWD == false) "外幣" else "新台幣"
    }

    /** The top two codes' share of the total, in percent. */
    fun topTwo(bySymbol: List<Slice>, total: Double): Double = if (total > 0) bySymbol.take(2).sumOf { it.amount } / total * 100 else 0.0

    /** Two holdings making most of the pocket: a reminder about spreading, not a judgement of either fund. */
    fun concentrated(bySymbol: List<Slice>, total: Double): Boolean = bySymbol.size >= 3 && topTwo(bySymbol, total) >= 60

    data class Broker(val name: String, val count: Int, val cost: Double)

    fun brokers(holdings: List<Holding>): List<Broker> {
        fun name(h: Holding) = h.broker.ifEmpty { "未指定券商" }
        return holdings.map(::name).toSet().sorted().map { n -> holdings.filter { name(it) == n }.let { Broker(n, it.size, it.sumOf { h -> h.cost }) } }
    }

    /** 「依持有市值。類型依 ETF 名稱與策略整理。」 under the chart. */
    fun note(useValue: Boolean, tab: Int): String =
        "${if (useValue) "依持有市值" else "尚缺報價，暫依投入成本"}。${when (tab) { 0 -> "類型依 ETF 名稱與策略整理。"; 1 -> "依 ETF 名稱歸類的主題，債券與商品另列。"; else -> "" }}"

    /** 資產結構's note. */
    fun structureNote(useValue: Boolean): String = "${if (useValue) "依持有市值" else "尚缺報價，暫依投入成本"}・依 ETF 類型分為股票、債券、商品；不含未記錄的現金。"
}
