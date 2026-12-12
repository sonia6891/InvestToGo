package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.ExposureRow
import com.sonia.etftogo.core.support.charCount
import com.sonia.etftogo.core.support.swiftTrimAll

// Port of PocketCore Analytics/IndustryExposure.swift.

/** One industry's part of the look-through holdings. */
data class IndustryShare(
    val name: String,
    /** TWD held through ETFs (and directly) in the industry's stocks. */
    val value: Double,
    val stocks: Int,
) {
    val id: String get() = name
}

/** 產業分布 in 持股透視: the look-through rows grouped by the exchanges' industry of each stock. */
object IndustryExposure {
    /** Stocks with no industry in the company lists: foreign listings, bonds, futures, or a list not loaded yet. */
    const val unknown = "未分類"

    /** [industry] names the industry for a Taiwan listing code ([ValueMetrics.key]); null puts the row in [unknown]. */
    fun breakdown(rows: List<ExposureRow>, industry: (String) -> String?): List<IndustryShare> {
        val groups = mutableMapOf<String, IndustryShare>()
        for (row in rows) {
            if (!(row.value > 0 && row.value.isFinite())) continue
            val name = ValueMetrics.key(row.symbol)?.let(industry) ?: unknown
            val share = groups[name] ?: IndustryShare(name, 0.0, 0)
            groups[name] = share.copy(value = share.value + row.value, stocks = share.stocks + 1)
        }
        return groups.values.sortedWith { a, b ->
            if (a.value == b.value) a.name.compareTo(b.name) else b.value.compareTo(a.value)
        }
    }
}

/** One ETF holding the stock that was looked up. */
data class StockHolder(
    val fund: String,
    /** Percent of the fund. */
    val weight: Double,
    /** The holdings' disclosure day. */
    val date: String,
) {
    val id: String get() = fund
}

/** A stock and the ETFs (among those with holdings on the phone) that hold it. */
data class StockMatch(val symbol: String, val name: String, val holders: List<StockHolder>) {
    val id: String get() = symbol
}

/**
 * 反查股票: 「這檔股票被哪些 ETF 持有」, by turning the saved holdings inside out. It only knows the ETFs whose holdings
 * were downloaded on this phone, so a screen must say how many those are.
 */
object StockLookup {
    /**
     * Stocks whose code is [query] (or starts with it, from two characters) or whose name contains it, with their
     * holders by weight. The exact code comes first, then the stocks held by the most ETFs.
     */
    fun search(query: String, components: Map<String, ComponentSnapshot>, limit: Int = 20): List<StockMatch> {
        val text = query.swiftTrimAll()
        if (text.isEmpty()) return emptyList()
        val upper = text.uppercase()
        class Found(val symbol: String, var name: String, val holders: MutableList<StockHolder>)
        val found = mutableMapOf<String, Found>()
        for ((fund, snapshot) in components) {
            for (holding in snapshot.components) {
                if (!holding.weight.isFinite()) continue
                val code = ValueMetrics.key(holding.symbol) ?: holding.symbol.uppercase()
                val name = holding.name ?: ""
                val byCode = code == upper || (upper.charCount >= 2 && code.startsWith(upper))
                val byName = name.isNotEmpty() && name.contains(text, ignoreCase = true)
                if (!(byCode || byName)) continue
                val match = found.getOrPut(code) { Found(code, if (name.isEmpty()) code else name, mutableListOf()) }
                if (match.name == code && name.isNotEmpty()) match.name = name
                // A fund listing the stock on two lines counts once, with the weights summed.
                val i = match.holders.indexOfFirst { it.fund == fund }
                if (i >= 0) {
                    match.holders[i] = match.holders[i].copy(weight = match.holders[i].weight + holding.weight)
                } else {
                    match.holders += StockHolder(fund, holding.weight, snapshot.date)
                }
            }
        }
        val ordered = found.values.map { match ->
            StockMatch(match.symbol, match.name, match.holders.sortedWith { a, b ->
                if (a.weight == b.weight) a.fund.compareTo(b.fund) else b.weight.compareTo(a.weight)
            })
        }.sortedWith { a, b ->
            val exactA = a.symbol == upper
            val exactB = b.symbol == upper
            when {
                exactA != exactB -> if (exactA) -1 else 1
                a.holders.size != b.holders.size -> b.holders.size.compareTo(a.holders.size)
                else -> a.symbol.compareTo(b.symbol)
            }
        }
        return ordered.take(limit)
    }
}
