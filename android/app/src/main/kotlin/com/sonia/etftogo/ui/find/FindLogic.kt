package com.sonia.etftogo.ui.find

import com.sonia.etftogo.core.analytics.DividendMetrics
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.models.industry
import com.sonia.etftogo.core.models.managementType
import com.sonia.etftogo.core.models.marketName
import com.sonia.etftogo.core.models.structure
import com.sonia.etftogo.core.models.theme
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.sources.IssuerDirectory
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.swiftTrim
import com.sonia.etftogo.core.support.swiftTrimAll
import java.time.Instant

// Pure rules of 找 ETF, 我的自選, 分類依據 and 反查股票 (iPhone App/DiscoverViews.swift, App/StockLookupView.swift): what
// the screens filter, order, count and say. Unit-tested in src/test/.../ui/find.

/**
 * The filters (iPhone `FundFilter`): market, management, theme, industry, distribution frequency, asset class and
 * structure, and for 怪獸會員 two bands on published figures: 近一年殖利率 (the bundled 圖鑑 facts) and 年度總費用率 (the
 * bundled annual fees). A band only narrows the list; no band is put forward over another.
 */
data class FundFilter(
    val markets: Set<String> = emptySet(),
    val management: String? = null,
    val themes: Set<String> = emptySet(),
    val industries: Set<String> = emptySet(),
    val frequencies: Set<String> = emptySet(),
    val assets: Set<String> = emptySet(),
    val structures: Set<String> = emptySet(),
    val yieldBands: Set<String> = emptySet(),
    val feeBands: Set<String> = emptySet(),
) {
    val isEmpty: Boolean get() = this == FundFilter()

    /** `yield` and `fee` are the fund's published figures in %; a fund without one is left out once its band is chosen. */
    fun matches(fund: Fund, frequency: String?, yield: Double?, fee: Double?): Boolean {
        if (markets.isNotEmpty() && fund.marketName !in markets) return false
        if (management != null && management != fund.managementType) return false
        if (themes.isNotEmpty() && fund.theme !in themes) return false
        if (industries.isNotEmpty() && (fund.industry ?: "") !in industries) return false
        if (frequencies.isNotEmpty() && (frequency ?: "") !in frequencies) return false
        if (assets.isNotEmpty() && fund.assetKind !in assets) return false
        if (structures.isNotEmpty() && fund.structure !in structures) return false
        if (yieldBands.isNotEmpty() && (yieldBand(yield) ?: "") !in yieldBands) return false
        if (feeBands.isNotEmpty() && (feeBand(fee) ?: "") !in feeBands) return false
        return true
    }

    /** The chosen options in the order the sheet lists their groups. */
    val chips: List<String> get() = buildList {
        addAll(markets.sorted())
        management?.let { add(it) }
        addAll(themes.sorted())
        addAll(industries.sorted())
        addAll(frequencies.sorted())
        addAll(assets.sorted())
        addAll(structures.sorted())
        addAll(yieldOptions.filter { it in yieldBands })
        addAll(feeOptions.filter { it in feeBands })
    }

    fun remove(chip: String): FundFilter = copy(
        management = if (management == chip) null else management,
        markets = markets - chip, themes = themes - chip, industries = industries - chip, frequencies = frequencies - chip,
        assets = assets - chip, structures = structures - chip, yieldBands = yieldBands - chip, feeBands = feeBands - chip,
    )

    companion object {
        val yieldOptions = listOf("未滿 2%", "2–4%", "4–6%", "6% 以上")
        val feeOptions = listOf("未滿 0.3%", "0.3–0.6%", "0.6–1%", "1% 以上")

        /** The band of `value` between `edges` (each edge opens the next band); null without a usable figure. */
        fun band(value: Double?, edges: List<Double>, names: List<String>): String? {
            if (value == null || !value.isFinite() || value < 0 || names.size != edges.size + 1) return null
            val index = edges.indexOfFirst { value < it }.let { if (it < 0) edges.size else it }
            return names[index]
        }
        fun yieldBand(value: Double?): String? = band(value, listOf(2.0, 4.0, 6.0), yieldOptions)
        fun feeBand(value: Double?): String? = band(value, listOf(0.3, 0.6, 1.0), feeOptions)
    }
}

/** The sheet's groups (iPhone `FilterGroup`). */
enum class FilterGroup(val title: String, val options: List<String>) {
    MARKET("交易市場", listOf("上市", "上櫃")),
    MANAGEMENT("管理方式", listOf("主動型", "被動型")),
    THEME("投資策略", listOf("市值型", "高股息", "產業主題")),
    INDUSTRY("產業類別", listOf("科技", "金融", "傳產", "跨產業")),
    FREQUENCY("配息頻率", listOf("月配", "雙月配", "季配", "半年配", "年配", "不配息")),
    ASSET("資產類別", listOf("股票", "債券", "商品")),
    STRUCTURE("商品結構", listOf("一般型", "槓桿型", "反向型")),
    YIELD("近一年殖利率", FundFilter.yieldOptions),
    FEE("年度總費用率", FundFilter.feeOptions);

    /** 怪獸會員's criteria. */
    val memberOnly: Boolean get() = this == YIELD || this == FEE

    /** Where a member criterion's figures come from; [dexAsOf] is the bundled 圖鑑 facts' day (null: none bundled). */
    fun note(dexAsOf: String?): String? = when (this) {
        YIELD -> dexAsOf?.let { "內建官方資料，至 $it" }
        FEE -> "投信投顧公會公布的年度實際比率"
        else -> null
    }

    fun isOn(filter: FundFilter, option: String): Boolean = when (this) {
        MARKET -> option in filter.markets
        MANAGEMENT -> filter.management == option
        THEME -> option in filter.themes
        INDUSTRY -> option in filter.industries
        FREQUENCY -> option in filter.frequencies
        ASSET -> option in filter.assets
        STRUCTURE -> option in filter.structures
        YIELD -> option in filter.yieldBands
        FEE -> option in filter.feeBands
    }

    fun isEmpty(filter: FundFilter): Boolean = options.none { isOn(filter, it) }

    /** Flips [option]; null clears the group (「全部」). */
    fun toggle(filter: FundFilter, option: String?): FundFilter {
        if (option == null) return clear(filter)
        fun flip(set: Set<String>) = if (option in set) set - option else set + option
        return when (this) {
            MARKET -> filter.copy(markets = flip(filter.markets))
            MANAGEMENT -> filter.copy(management = if (filter.management == option) null else option)
            THEME -> filter.copy(themes = flip(filter.themes))
            INDUSTRY -> filter.copy(industries = flip(filter.industries))
            FREQUENCY -> filter.copy(frequencies = flip(filter.frequencies))
            ASSET -> filter.copy(assets = flip(filter.assets))
            STRUCTURE -> filter.copy(structures = flip(filter.structures))
            YIELD -> filter.copy(yieldBands = flip(filter.yieldBands))
            FEE -> filter.copy(feeBands = flip(filter.feeBands))
        }
    }

    fun clear(filter: FundFilter): FundFilter = when (this) {
        MARKET -> filter.copy(markets = emptySet())
        MANAGEMENT -> filter.copy(management = null)
        THEME -> filter.copy(themes = emptySet())
        INDUSTRY -> filter.copy(industries = emptySet())
        FREQUENCY -> filter.copy(frequencies = emptySet())
        ASSET -> filter.copy(assets = emptySet())
        STRUCTURE -> filter.copy(structures = emptySet())
        YIELD -> filter.copy(yieldBands = emptySet())
        FEE -> filter.copy(feeBands = emptySet())
    }

    companion object {
        /** The groups the sheet shows: 配息頻率 only once the official notices give frequencies. */
        fun shown(hasFrequencies: Boolean): List<FilterGroup> = entries.filter { it != FREQUENCY || hasFrequencies }
    }
}

/** A fund's published figures the filter reads (bundled 圖鑑 yield, bundled annual fee, official frequency). */
class FundFigures(
    val frequency: (String) -> String?,
    val yield: (String) -> Double?,
    val fee: (String) -> Double?,
)

/** 找 ETF's list, counts and words (iPhone `DiscoverView`, `FilterSheet.count`). */
object Discover {
    const val searchPrompt = "輸入代號或名稱"
    const val sheetNote = "交易市場、資產類別依官方名單的基金類型；產業與商品結構依名稱歸類；配息頻率依近一年除息次數推算，需累積滿一年的官方公告（上櫃 ETF 不提供），在那之前不列入篩選。近一年殖利率與年度總費用率取自內建的官方資料，沒有數字的 ETF 選了這兩項就不列出。"

    /** The list for a series chip (null 全部), the filter and the typed text (code or name, any case). */
    fun funds(all: List<Fund>, series: DexSeries?, filter: FundFilter, query: String, figures: FundFigures): List<Fund> {
        val text = query.swiftTrim()
        return all.filter { fund ->
            (series == null || DexSeries.of(fund) == series) &&
                filter.matches(fund, figures.frequency(fund.id), figures.yield(fund.id), figures.fee(fund.id)) &&
                (text.isEmpty() || fund.id.contains(text, ignoreCase = true) || fund.name.contains(text, ignoreCase = true))
        }
    }

    /** 「查看 n 檔結果」: what the list will show inside the chosen series, before any search. */
    fun count(all: List<Fund>, filter: FundFilter, series: DexSeries?, figures: FundFigures): Int =
        all.count { (series == null || DexSeries.of(it) == series) && filter.matches(it, figures.frequency(it.id), figures.yield(it.id), figures.fee(it.id)) }

    fun countText(series: DexSeries?, count: Int): String = "${series?.rawValue ?: "全部"} · $count 檔"

    fun moreTitle(filter: FundFilter): String = if (filter.isEmpty) "更多條件" else "更多條件（${filter.chips.size}）"

    fun resultsTitle(count: Int): String = "查看 $count 檔結果"

    fun emptyText(query: String): String = if (query.isEmpty()) "沒有符合條件的 ETF" else "找不到「$query」"

    fun lockedText(group: FilterGroup): String = "怪獸會員可以依${group.title}篩選。"

    fun failedText(offline: Boolean): String =
        if (offline) "目前沒有網路，先顯示上次取得的 ETF 名單。" else "ETF 名單這次沒有更新成功，先顯示上次的名單。"

    /** The footer's lines: listing counts, the list's days, the last refresh's message (not after a failure). */
    fun footer(funds: List<Fund>, catalog: CatalogSnapshot?, message: String?, failed: Boolean): List<String> = buildList {
        add("上市 ${funds.count { it.market == "TWSE" }} · 上櫃 ${funds.count { it.market == "TPEx" }} 個代號。系列依名稱與基金類型歸類；配息頻率依近一年除息次數推算。")
        catalog?.let { add("上市資料日 ${it.listedDate} · 上櫃取得日 ${it.fetchedDay}") }
        if (message != null && !failed) add(message)
    }

    fun refreshTitle(refreshing: Boolean): String = if (refreshing) "更新中…" else "更新上市櫃名單"

    /** 「我的圖鑑 got / total　›」 (iPhone `DexBook.count`): what the book counts, delisted cards included. */
    fun dexBookCount(funds: List<Fund>, collected: Map<String, Instant>): Pair<Int, Int> {
        var got = 0
        var total = 0
        for (series in DexSeries.entries) {
            val members = DexSeries.members(series, funds, collected)
            total += members.size
            got += members.count { it in collected }
        }
        return got to total
    }

    fun dexBookText(got: Int, total: Int): String = "我的圖鑑 $got / $total　›"

    /**
     * Past-year official distributions per unit over the latest price, in % (iPhone `PortfolioStore.trailingYield`,
     * App/ToolsView.swift); null without a price or without a whole year of notices. Amounts announced before one of
     * [splits] are per old unit and are divided by the ratios since.
     */
    fun trailingYield(official: OfficialDividends, symbol: String, price: Double?, now: Instant = Instant.now(),
                      splits: List<com.sonia.etftogo.core.sources.SplitEvent> = emptyList()): Double? {
        if (price == null || !(price > 0)) return null
        val amount = official.trailingAmount(symbol, now, splits) ?: return null
        return amount / price * 100
    }
}

/** The searchable list for choosing one fund (iPhone `FundPickerSheet.matches`). */
object FundPicker {
    /**
     * Every fund once, without `excluded`; for a query, codes that start with it, then codes that contain it, then names
     * that contain it. The order is the match's and the list's own: no fund is put forward over another.
     */
    fun matches(query: String, funds: List<Fund>, excluded: Set<String> = emptySet()): List<Fund> {
        val seen = HashSet<String>()
        val unique = funds.filter { it.id !in excluded && seen.add(it.id) }
        val typed = query.swiftTrimAll()
        if (typed.isEmpty()) return unique
        val code = typed.uppercase()
        val starts = unique.filter { it.id.startsWith(code) }
        val inCode = unique.filter { !it.id.startsWith(code) && it.id.contains(code) }
        val inName = unique.filter { !it.id.contains(code) && it.name.contains(typed, ignoreCase = true) }
        return starts + inCode + inName
    }

    fun emptyText(query: String): String = "找不到「$query」"
}

/** 我的自選 (iPhone `WatchlistView`): tabs by market, and picking up to three for 三檔比較. */
object Watchlist {
    const val limit = 3
    const val limitMessage = "最多比較 3 檔。"

    /** The starred funds in code order: 全部, 台灣上市, 台灣上櫃. */
    fun groups(favorites: Set<String>, fund: (String) -> Fund): List<List<Fund>> {
        val all = favorites.sorted().map(fund)
        return listOf(all, all.filter { it.market == "TWSE" }, all.filter { it.market == "TPEx" })
    }

    fun tabTitles(groups: List<List<Fund>>): List<String> =
        listOf("全部 (${groups[0].size})", "台灣上市 (${groups[1].size})", "台灣上櫃 (${groups[2].size})")

    /** What is compared: the picks, else the first three starred. */
    fun chosen(selection: List<String>, favorites: List<Fund>): List<String> =
        selection.ifEmpty { favorites.take(limit).map { it.id } }

    /** Picks or unpicks [code]; a fourth pick is refused with [limitMessage]. */
    fun toggle(code: String, chosen: List<String>): Pair<List<String>, String?> = when {
        code in chosen -> (chosen - code) to null
        chosen.size < limit -> (chosen + code) to null
        else -> chosen to limitMessage
    }

    fun compareTitle(chosen: List<String>): String = "比較所選標的 (${minOf(chosen.size, limit)})"

    fun canCompare(chosen: List<String>): Boolean = chosen.size >= 2
}

/**
 * How `DexSeries.of` places a fund, in words (iPhone `SeriesBasis`): the rules in the order they are tried, and the one
 * that placed it. Only the name and the official fund type count; a series says nothing about which fund is better.
 */
object SeriesBasis {
    val rules: List<Pair<DexSeries, String>> = listOf(
        DexSeries.BOND to "官方基金類型或名稱有「債」。",
        DexSeries.HIGH_DIVIDEND to "名稱有「高股息」「高息」或「優息」。",
        DexSeries.MARKET_CAP to "追蹤整個市場大型公司的指數，例如台灣50、中型100、MSCI台灣、S&P500、日經225、NASDAQ；名稱有正2、反1、槓桿、反向，或是成長、科技、生技、中小等切片的不算，期貨（名稱以「期」開頭）與主動式也不算。",
        DexSeries.THEME to "其餘的 ETF：產業、ESG、槓桿／反向、商品、期貨與主動式等。",
    )

    fun reason(fund: Fund): String {
        val series = DexSeries.of(fund)
        val rule = rules.firstOrNull { it.first == series }?.second ?: ""
        return "歸在「${series.rawValue}」系列：$rule"
    }
}

/** 分類依據's 實際數據 and notes (iPhone `BasisView`). */
object BasisText {
    const val facetsSubtitle = "只供參考，系列不是依這些數字分的"
    const val rulesFooter = "依序比對，第一個符合的就是它的系列。只看名稱與官方基金類型，不看績效，也不是推薦。"
    const val riskConvention = "風險標示依資產類型參考投信基金 RR 風險等級慣例：股票型約 RR4（中高）、槓桿／反向與期貨型 RR5（高）、債券型 RR2–RR3（中低～中）。實際等級以各基金公開說明書為準。"
    const val seriesNote = "系列是協助你快速理解 ETF 的整理方式，不代表報酬保證，也不直接等於風險等級。投資前請詳閱公開說明書。"

    /** The ten heaviest holdings' total weight, in %. */
    fun topTen(components: ComponentSnapshot?): Double? =
        components?.components?.sortedByDescending { it.weight }?.take(10)?.fold(0.0) { total, c -> total + c.weight }

    fun spread(components: ComponentSnapshot?): String = topTen(components)?.let { "前十大 ${decimal(it)}%" } ?: "需成分資料"

    /** [measured] is a fraction from the history; [dex] is the 圖鑑 facts' figure in %. */
    fun volatility(measured: Double?, dex: Double?): String =
        measured?.let { "年化 ${decimal(it * 100)}%" } ?: dex?.let { "年化 ${decimal(it)}%（圖鑑資料）" } ?: "需歷史資料"

    fun drawdown(value: Double?): String = value?.let { "${decimal(it * 100)}%" } ?: "需歷史資料"

    /** Ex-dates in the year before [today] (exclusive) up to [today]. */
    fun recentCount(official: OfficialDividends, symbol: String, today: String): Int {
        val yearAgo = DividendMetrics.yearBefore(today) ?: today
        return official.list(symbol).count { it.ex > yearAgo && it.ex <= today }
    }

    fun paying(frequency: String?, recent: Int, coversYear: Boolean): String =
        frequency?.let { "$it・近一年 $recent 次" } ?: if (coversYear) "未收錄" else "累積中"

    fun facetsNote(history: PriceHistory?, components: ComponentSnapshot?, dexAsOf: String?): String = buildString {
        if (history != null) append("走勢：${history.source}，資料至 ${history.points.lastOrNull()?.date ?: history.fetchedDay}。")
        if (components != null) append("成分股：${components.date}。")
        if (dexAsOf != null && history == null) append("圖鑑資料：至 $dexAsOf。")
        if (history == null || components == null) append("在詳情的「走勢」「持股」取得資料後，這裡會顯示完整數據。")
    }

    fun ruleTitle(index: Int, series: DexSeries): String = "${index + 1}. ${series.rawValue}"
}

/** 反查股票 (iPhone `StockLookupSearch`): which ETFs' holdings are on the phone, and which can still be fetched. */
object StockLookupText {
    const val prompt = "股票代號或名稱，例如 2330"
    const val offline = "目前沒有網路，先顯示上次的成分股。"

    /**
     * Held and watched ETFs with no holdings saved that can be fetched: the six fund companies the app reads, or any
     * company with a 富果 key. Bond ETFs have no stock holdings.
     */
    fun fetchable(
        held: List<String>, favorites: Set<String>, saved: Set<String>, keySaved: Boolean,
        isETF: (String) -> Boolean, fundType: (String) -> String?, name: (String) -> String,
    ): List<String> = (held.toSet() + favorites).sorted().filter { code ->
        code !in saved && isETF(code) && !IssuerDirectory.isBondFund(code, fundType(code)) &&
            (keySaved || IssuerDirectory.issuer(name(code)) != null)
    }

    fun coverage(count: Int): String =
        if (count == 0) "手機上還沒有任何 ETF 的成分股。" else "以手機上 $count 檔 ETF 的成分股反查：你持有、自選或打開過「持股」的 ETF。"

    fun fetchTitle(busy: Boolean, count: Int): String = if (busy) "取得中…" else "取得持有與自選的 $count 檔 ETF 成分股"

    fun noMatch(query: String): String = "手機上的成分股裡沒有「$query」。只查得到已取得成分股的 ETF。"

    fun holderLine(name: String, date: String): String = "$name・資料日 $date"
}
