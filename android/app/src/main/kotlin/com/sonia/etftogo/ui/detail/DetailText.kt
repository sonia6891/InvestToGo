package com.sonia.etftogo.ui.detail

import com.sonia.etftogo.core.analytics.DividendMetrics
import com.sonia.etftogo.core.analytics.FillGap
import com.sonia.etftogo.core.analytics.MonthYield
import com.sonia.etftogo.core.analytics.PayoutRate
import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.analytics.WeightedFigure
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.FeeRecord
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.PerformanceStats
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.models.issuer
import com.sonia.etftogo.core.models.managementType
import com.sonia.etftogo.core.models.marketName
import com.sonia.etftogo.core.models.region
import com.sonia.etftogo.core.models.riskLevel
import com.sonia.etftogo.core.models.riskSentence
import com.sonia.etftogo.core.models.structure
import com.sonia.etftogo.core.sources.AnnualExpense
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.core.sources.IssuerDirectory
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.plainNumber
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.typedInt
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.data.market.slashDay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// The words of ETF 詳情 and its parts (iPhone App/DiscoverViews.swift FundDetail…, App/ResearchViews.swift,
// App/ValueAnalysisView.swift, App/IndustryExposureView.swift, App/LiveQuoteLink.swift), kept out of Compose so they are
// unit-tested. Every string is the iPhone's own.

/** A label and its value on a card (iPhone `DetailRow`). */
data class DetailRow(val title: String, val value: String, val note: String? = null)

/** The page frame: tabs, header lines, share text and the 看即時價 address (iPhone `FundDetail`, `LiveQuoteButton`). */
object FundDetailText {
    val tabs = listOf("走勢", "持股", "配息", "價值", "資訊")
    /** The 價值 tab, which 價值分析 opens the page on (iPhone `FundDetail.valueTab`). */
    const val VALUE_TAB = 3

    fun codeLine(code: String): String = "ETF×$code"

    /** Under the price: 「2026/12/11 收盤價」, or the quote's day and when it was fetched. */
    fun updated(quote: Quote?, zone: ZoneId = ZoneId.systemDefault()): String {
        if (quote == null) return "尚無報價・按「更新報價」取得"
        if (quote.isDailyClose) return "${slashDay(quote.date)} 收盤價"
        return "報價日期 ${quote.date} · 取得於 ${fetchedText(quote.fetchedAt, zone)}"
    }

    /** Swift's `.formatted(date: .abbreviated, time: .shortened)` in zh-Hant-TW: 「2026年12月12日 下午3:04」. */
    fun fetchedText(at: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("y年M月d日 ah:mm", Locale.TAIWAN).withZone(zone).format(at)

    fun failure(offline: Boolean, failure: String?): String =
        if (offline) "目前沒有網路，先顯示上次的報價。" else "報價這次沒有更新成功：${failure ?: ""}"

    fun refreshButton(refreshing: Boolean): String = if (refreshing) "更新中…" else "更新報價"

    fun favorite(on: Boolean): String = if (on) "★ 自選" else "☆ 自選"
    fun favoriteSpoken(on: Boolean): String = if (on) "取消自選" else "加入自選"

    fun shareText(fund: Fund): String = "${fund.id} ${fund.name}｜存股獸"

    fun dcaLink(code: String): String = "→ 用 $code 試算定期定額 ←"
    fun dcaSpoken(code: String): String = "用 $code 試算定期定額"

    /** 看即時價 shows only without a 富果 key and for a plain code (iPhone `LiveQuoteButton`). */
    fun showsLiveQuote(keySaved: Boolean, symbol: String): Boolean = !keySaved && DataChecks.code(symbol)

    /** Yahoo 股市's page; OTC codes are .TWO. */
    fun liveQuoteURL(symbol: String, market: String?): String =
        "https://tw.stock.yahoo.com/quote/$symbol${if (market == "TPEx") ".TWO" else ".TW"}"
}

/** 圖鑑 sizes (iPhone `DexText.size`), in 億元. */
object FundSizeText {
    fun size(yi: Double): String {
        if (yi >= 10_000) return String.format(Locale.US, "%.2f 兆", yi / 10_000)
        if (yi >= 10) return String.format(Locale.US, "%,d 億", Math.round(yi))
        return "${decimal(Math.round(yi * 10) / 10.0)} 億"
    }

    /** Where 基金規模 comes from (iPhone `FundSize.source`). */
    fun source(fund: Fund, snapshot: DexSnapshot? = DexSnapshot.bundled): String? {
        snapshot ?: return null
        if (fund.market == "TPEx") {
            val month = snapshot.sizeMonth
            val label = if (month.length == 6) "${month.take(4)}/${month.takeLast(2)}" else month
            return "櫃買中心 $label 月報"
        }
        return "證交所 ${snapshot.asOf}"
    }
}

/** 走勢's six facts and their footnote (iPhone `FundFacts`). */
object FundFactsText {
    fun facts(fee: AnnualExpense?, dex: DexSnapshot.Row?, trailingYield: Double?, frequency: String?, components: Int?): List<Pair<String, String>> {
        val yieldValue = trailingYield ?: dex?.yield
        return listOf(
            (fee?.let { "${decimal(it.total)}%" } ?: "—") to "內扣費用 / 年",
            (yieldValue?.let { "${decimal(it)}%" } ?: "—") to "近一年殖利率",
            (frequency ?: "—") to "配息頻率",
            (components?.let { "$it 檔" } ?: "—") to "成分股",
            (dex?.aum?.let(FundSizeText::size) ?: "—") to "基金規模",
            (dex?.volatility?.let { "${decimal(it)}%" } ?: "—") to "年化波動",
        )
    }

    fun footnote(fund: Fund, fee: AnnualExpense?, snapshot: DexSnapshot?, ownYield: Boolean): String {
        val parts = mutableListOf<String>()
        if (fee != null) parts += "內扣費用：${fee.year} 年實際比率。"
        if (snapshot != null) {
            val source = FundSizeText.source(fund, snapshot)
            if (source != null && snapshot.funds[fund.id]?.aum != null) parts += "基金規模：$source。"
            parts += "年化波動：至 ${snapshot.asOf} 一年的日報酬（含配息）。"
            if (!ownYield) parts += "殖利率：至 ${snapshot.asOf} 一年的配息 ÷ 當日收盤。"
        }
        if (ownYield) parts += "殖利率：近一年官方配息 ÷ 最新報價。"
        return parts.joinToString("")
    }

    /** 走勢 with no line yet. */
    fun placeholder(running: Boolean, keySaved: Boolean): String = when {
        running -> "正在讀取證交所／櫃買中心近一年的日收盤…"
        keySaved -> "按下面的「更新歷史績效」，用你的富果金鑰取得還原日收盤價。"
        else -> "按下面的「更新歷史績效」，用證交所／櫃買中心的日收盤與除權息資料還原後再畫，不用試算資料代替。"
    }

    fun sourceLine(history: PriceHistory): String = "${history.source}・資料至 ${history.points.lastOrNull()?.date ?: ""}"

    /** The chart ranges 走勢 offers (iPhone 1月／3月／1年／5年／全部). */
    val ranges = listOf(
        com.sonia.etftogo.data.market.ChartRange.MONTH, com.sonia.etftogo.data.market.ChartRange.QUARTER,
        com.sonia.etftogo.data.market.ChartRange.YEAR, com.sonia.etftogo.data.market.ChartRange.FIVE_YEARS,
        com.sonia.etftogo.data.market.ChartRange.ALL,
    )
}

/** 持股 tab's 基金資訊 (iPhone `FundHoldingsContent`). */
object HoldingsInfoText {
    const val FOOTER = "基金公司依基金名稱判斷；費用為公布的年度實際比率；基金規模為證交所、櫃買中心公布的數字。追蹤指數與保管銀行暫不顯示。"

    fun rows(fund: Fund, fee: AnnualExpense?, size: Double?, sizeSource: String?, frequency: String?): List<DetailRow> {
        val rows = mutableListOf<DetailRow>()
        fund.issuer?.let { rows += DetailRow("基金公司", it) }
        fund.fullName?.let { rows += DetailRow("基金全名", it) }
        fund.fundType?.let { rows += DetailRow("基金類型", it) }
        if (size != null) rows += DetailRow("基金規模", FundSizeText.size(size), sizeSource)
        if (fee != null) {
            rows += DetailRow("經理費", "${decimal(fee.management)}%", "${fee.year} 年實際")
            rows += DetailRow("年度總費用率", "${decimal(fee.total)}%")
        }
        frequency?.let { rows += DetailRow("配息頻率", it) }
        fund.listingDate?.let { rows += DetailRow("掛牌日期", it) }
        if (rows.isEmpty()) rows += DetailRow("代號", fund.id)
        return rows
    }
}

/** 配息 tab (iPhone `FundDividends`). */
object DividendText {
    const val TABLE_FOOTER = "除息日與金額：證交所、櫃買中心的除權息公告與結果；交易所資料多半沒有發放日，請以投信公告為準。填息：從除息日起算第幾個交易日，收盤回到除息前一天的收盤價（含）以上；只看近一年的日收盤。"

    fun officialFrequency(frequency: String?, coversYear: Boolean): String = frequency ?: if (coversYear) "未收錄" else "累積中"

    fun frequencyLine(rate: PayoutRate): String {
        val pays = "近 12 個月每單位配 ${decimal(rate.total)} 元，共 ${rate.count} 次"
        val frequency = DividendMetrics.frequency(rate.count) ?: return "$pays。"
        return "$pays（$frequency）。"
    }

    fun payoutNote(rate: PayoutRate?): String? = rate?.let {
        "以 ${it.priceDate} 價格 ${priceText(it.price)} 元計算；配息：證交所、櫃買中心的除權息公告與結果（${it.from} 之後到 ${it.to}）。配息率不等於報酬率，配息可能來自收益或本金。"
    }

    fun rateText(rate: PayoutRate): String = "${decimal(rate.rate)}%"

    /** When there is no rate and nothing is loading (iPhone's `young` / no price / no payout branches). */
    fun noRate(young: Boolean, hasPrice: Boolean): String = when {
        young -> "上市未滿一年，還沒有完整一年的配息，先不算。"
        !hasPrice -> "還沒有價格，暫時算不出配息率。"
        else -> "近 12 個月沒有配息。"
    }

    const val LOADING = "讀取證交所／櫃買中心近一年的除權息與收盤資料…"
    const val NEEDS_RECORD = "要用近一年的官方除權息資料計算。"

    fun emptyTable(coversYear: Boolean, since: String?): String =
        if (coversYear) "近一年沒有這檔的除息資料。" else "目前沒有這檔的除息公告；官方公告自 ${slashDay(since ?: "")} 起累積。"

    fun amount(value: Double?): String = value?.let { "${decimal(it)} 元" } ?: "待公布"
    fun pay(day: String): String? = if (day.isEmpty()) null else "發放 ${slashDay(day)}"

    /** The 填息 column. */
    fun fill(ex: String, today: String, record: SymbolHistory?, running: Boolean): String {
        if (ex > today) return "未除息"
        if (record == null) return if (running) "…" else "—"
        return DividendMetrics.fillGap(ex, record.bars, record.splits).text
    }

    fun fillText(gap: FillGap): String = gap.text

    /** Your own record's line: 「2026/11/12 入帳」 (iPhone `DividendAccentRow`). */
    fun verb(status: com.sonia.etftogo.core.models.DividendStatus): String = when (status) {
        com.sonia.etftogo.core.models.DividendStatus.PAID -> "入帳"
        com.sonia.etftogo.core.models.DividendStatus.ANNOUNCED -> "發放"
        com.sonia.etftogo.core.models.DividendStatus.ESTIMATED -> "預估"
    }

    /** Listed less than a year before [today]. */
    fun young(listed: String?, today: String): Boolean {
        val start = DividendMetrics.yearBefore(today) ?: return false
        return listed != null && listed > start
    }

    /** The listing day as yyyy-MM-dd, or null (iPhone `listed`). */
    fun listed(fund: Fund): String? = fund.listingDate?.let { DataChecks.date(it) }?.let { DataChecks.day(it) }
}

/** How a fund is placed in a series (iPhone `SeriesBasis`). Only the name and the official type count. */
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

/** 資訊 tab (iPhone `FundInfo`). */
object FundInfoText {
    const val SERIES_NOTE = "系列是整理 ETF 的方式，不是收益保證，也不代表哪一檔比較好。配息可能來自收益或本金；槓桿與反向型每日重設，波動會放大。"
    const val BASIS_LINK = "為什麼是這個系列？查看分類依據 ›"

    fun basics(fund: Fund): List<DetailRow> {
        val rows = mutableListOf(DetailRow("代號", fund.id), DetailRow("名稱", fund.name))
        fund.fullName?.let { rows += DetailRow("基金全名", it) }
        fund.fundType?.let { rows += DetailRow("基金類型", it) }
        rows += listOf(DetailRow("管理方式", fund.managementType), DetailRow("資產類別", fund.assetKind), DetailRow("商品結構", fund.structure),
            DetailRow("投資地區", fund.region), DetailRow("市場", fund.marketName))
        fund.listingDate?.let { rows += DetailRow("掛牌日期", it) }
        return rows
    }

    fun seriesTitle(fund: Fund): String = "系列：${DexSeries.of(fund).rawValue}・風險${fund.riskLevel}"
    fun seriesText(fund: Fund): String = SeriesBasis.reason(fund) + fund.riskSentence
}

/** 資訊's fees (iPhone `FeesContent`, `FeeEditor`). */
object FeeText {
    const val MIXING = "經理費與保管費可能依基金規模分級距；年度總費用率還包含其他實際支出。不要把兩項契約費率相加，當成完整年度總費用率。"
    const val NO_ANNUAL = "這檔尚未配對到已核對的年度費用資料。新掛牌、主動式、期貨型或更名基金可能缺值；不顯示為 0%。"
    const val NO_RECORD = "尚未收錄經核對的費用率，缺值不當成 0%。"
    const val RECORDED_FOOTER = "使用者記錄，尚未由 App 核驗最新契約。"
    const val NOT_NUMBERS = "費用率及年度須為數字。"

    fun officialURL(fund: Fund): String =
        if (fund.market == "TPEx") "https://info.tpex.org.tw/ETF/zh/" else "https://www.twse.com.tw/zh/ETFortune/etfInfo/${fund.id}"

    fun totalTitle(fee: AnnualExpense): String = "${fee.year} 年總費用率"
    fun totalValue(fee: AnnualExpense): String = "${decimal(fee.total)}%"

    fun annualNote(fee: AnnualExpense, catalog: AnnualFeeCatalog): String =
        "統計截至 ${fee.year}/12/31；取得日 ${catalog.fetchedDay}。基金統編 ${fee.fundID}。全年累計實際比率，並非現行契約費率；當年新成立基金可能未涵蓋完整一年。總費用率使用原始公布值，各項四捨五入後可能不完全相加一致。交易費用扣抵申購／買回交易費，不能全部相加。"

    fun annualRows(fee: AnnualExpense): List<DetailRow> = listOf(
        DetailRow("經理費", "${decimal(fee.management)}%"), DetailRow("保管費", "${decimal(fee.custody)}%"),
        DetailRow("交易手續費", "${decimal(fee.commission)}%"), DetailRow("交易稅", "${decimal(fee.tax)}%"),
        DetailRow("申購／買回交易費（扣抵）", "${decimal(fee.subscriptionOffset)}%"),
        DetailRow("保證費", "${decimal(fee.guarantee)}%"), DetailRow("其他費用", "${decimal(fee.other)}%"),
    )

    fun recordedRows(fee: FeeRecord): List<DetailRow> {
        val rows = mutableListOf(DetailRow("經理費", fee.management.ifEmpty { "—" }), DetailRow("保管費", fee.custody.ifEmpty { "—" }))
        val rate = fee.annualExpensePercent
        val year = fee.expenseYear
        if (rate != null && year != null) rows += DetailRow("$year 年總費用率", "${decimal(rate)}%")
        rows += DetailRow("資料日期", fee.effectiveDate)
        if (fee.note.isNotEmpty()) rows += DetailRow("備註", fee.note)
        return rows
    }

    /** 記錄費用資料's 儲存: the record, or the words to show (iPhone `FeeEditor.save`). */
    fun record(symbol: String, day: String, management: String, custody: String, expense: String, year: String, source: String, note: String,
               decimalSeparator: Char = regionDecimalSeparator()): Result<FeeRecord> {
        // Read with the phone region's decimal separator: "0,43" is 0.43 in de-DE.
        val rate = typedNumber(expense, decimalSeparator)
        val yearValue = typedInt(year, decimalSeparator)
        if ((expense.isNotEmpty() && rate == null) || (year.isNotEmpty() && yearValue == null)) return Result.failure(IllegalArgumentException(NOT_NUMBERS))
        return Result.success(FeeRecord(symbol, day, management, custody, rate, yearValue, source, note))
    }

    /** A saved rate back in its field as a plain number in the region's decimal mark ("0.5", "1"; "0,5" in de-DE). */
    fun field(value: Double?, decimalSeparator: Char = regionDecimalSeparator()): String =
        value?.let { plainNumber(it, decimalSeparator = decimalSeparator) } ?: ""
}

/** 歷史績效 (iPhone `HistoryContent`). */
object HistoryText {
    fun spans(keySaved: Boolean, official: List<Int>, fugle: List<Int>): List<Int> = if (keySaved) fugle else official
    fun chip(span: Int): String = if (span == 16) "最長 16 年" else "$span 年"

    fun note(keySaved: Boolean): String =
        if (keySaved) "用你存的富果金鑰取還原日收盤價，最早自 2010 年或基金上市日開始；富果沒有回應時，改用證交所、櫃買中心的資料。"
        else "不需要金鑰：用證交所、櫃買中心的日收盤價，依官方除息與分割資料還原。資料一個月一個月讀（每次間隔 2 秒），讀過的會留在手機裡，最長 10 年。"

    fun running(keySaved: Boolean): String =
        if (keySaved) "正在取得還原日收盤價…" else "正在讀取證交所／櫃買中心的日收盤與除權息資料…"

    /** The expected wait under the button: only without a key and while nothing runs. */
    fun waitLine(keySaved: Boolean, running: Boolean, estimate: Int?, waitText: (Int?) -> String?): String? =
        if (running || keySaved) null else waitText(estimate)

    const val CONNECTION_LINK = "前往行情連線，用富果金鑰取更長的區間 ›"

    fun statsFooter(history: PriceHistory): String =
        "資料取得日 ${history.fetchedDay}；${history.source}。依還原價格計算，並非你的交易損益；未另計稅費、匯率或個人配息再投入。年化報酬至少需一年，波動率至少需 20 個報酬樣本。無資料期間不補造價格。"

    fun stat(value: Double?): String = value?.let { "${decimal(it * 100)}%" } ?: "資料期間不足"

    fun statRows(stats: PerformanceStats): List<Pair<String, String>> = listOf(
        "區間報酬" to stat(stats.change), "年化報酬" to stat(stats.annualized), "最大回撤" to stat(stats.drawdown),
        "年化波動率" to stat(stats.volatility),
    )

    fun period(history: PriceHistory): String = "${history.points.firstOrNull()?.date ?: ""} ～ ${history.points.lastOrNull()?.date ?: ""}"
    fun count(history: PriceHistory): String = "${history.points.size} 筆"

    /** `try? PerformanceStats(history)`. */
    fun stats(history: PriceHistory?): PerformanceStats? = history?.let { runCatching { PerformanceStats(it) }.getOrNull() }
}

/** 成分股 (iPhone `ComponentsContent`, `ComponentRow`). */
object ComponentsText {
    const val INTRO = "元大、國泰、富邦、群益、復華、中信的 ETF 直接讀投信官網公開的持股；其他投信要在「行情連線」存富果金鑰。每檔一天更新一次。"
    const val NO_OVERLAP_NOTE = "沒有資料不代表沒有重疊持股。"
    const val IMPORT_NOTE = "自己整理的成分檔可以匯入：JSON 檔，含代號（symbol）、資料日期（date）和每檔股票的代號、名稱與權重（components）。代號要和這檔相同，匯入後會標示為使用者匯入。"

    fun title(symbol: String): String = "$symbol 成分股"

    fun emptyReason(bond: Boolean, supported: Boolean, keySaved: Boolean, busy: Boolean, unsupported: String): String = when {
        bond -> IssuerDirectory.bondFund + "。"
        supported -> if (busy) "正在從投信官網讀取公開的持股…" else "按「更新成分股」從投信官網讀取公開的持股。"
        keySaved -> "按「更新成分股」，用你存的富果金鑰讀取。"
        else -> unsupported
    }

    fun showsConnection(bond: Boolean, supported: Boolean, keySaved: Boolean): Boolean = !bond && !supported && !keySaved

    fun detailsNote(snapshot: ComponentSnapshot): String =
        "只包含已揭露股票部位，可能未含現金、債券與期貨；不是基金全部資產。" + (snapshot.source?.let { "來源：$it。" } ?: "")

    fun summaryRows(snapshot: ComponentSnapshot): List<DetailRow> {
        val topTen = snapshot.components.sortedByDescending { it.weight }.take(10).fold(0.0) { a, c -> a + c.weight }
        return listOf(DetailRow("資料日期", snapshot.date), DetailRow("揭露股票權重", "${decimal(snapshot.totalWeight)}%"),
            DetailRow("前十大合計", "${decimal(topTen)}%"))
    }

    fun allSubtitle(count: Int): String = "$count 檔，依權重排列"
    fun weight(value: Double): String = "${decimal(value)}%"
    fun bar(weight: Double): Double = weight.coerceIn(0.0, 100.0) / 100

    /** Fetched by itself once a run: a stock ETF of the six companies with nothing saved, not under UI tests. */
    fun autoloads(automatic: Boolean, saved: Boolean, busy: Boolean, tried: Boolean, etf: Boolean, bond: Boolean, supported: Boolean): Boolean =
        automatic && !saved && !busy && !tried && etf && !bond && supported
}

/** 價值 (iPhone `FundValueContent`, `ValuePreview`, `ValueAnalysisPicker`). */
object ValueText {
    const val HISTORY_YEARS = 3
    const val PICKER_INTRO = "選一檔 ETF，看它成分股加權的本益比、股價淨值比與殖利率。"
    const val POSITION_SUBTITLE = "這檔自己的近 12 個月殖利率，和它過去每個月比"
    const val POSITION_INTRO = "用證交所、櫃買中心近三年的日收盤與除權息結果計算。"
    const val POSITION_LOADING = "讀取官方日收盤與除權息資料…"
    const val POSITION_SHORT = "資料還不到兩年份的月底殖利率（上市未滿三年或期間缺資料），先不比較。"
    val NOT_SHOWN = listOf(
        "折溢價：交易所的開放資料沒有可以核對的每日淨值，暫不顯示，不用估計值代替。",
        "配息來源（股利、收益平準金、資本利得）：各投信公告的格式不一，還沒有可核對的官方資料，暫不顯示。",
    )
    /** What a non-member sees under the lock: a fixed sample, never a real fund's figures. */
    val PREVIEW = listOf("本益比" to "18.6 倍", "股價淨值比" to "2.4 倍", "殖利率" to "3.2%")

    fun weightedSubtitle(snapshot: ComponentSnapshot): String = "依 ${snapshot.date} 揭露的持股權重"

    fun figureNote(figure: WeightedFigure?, disclosed: Double, tablesLoaded: Boolean, loading: Boolean): String = when {
        figure != null -> "涵蓋揭露權重 ${decimal(figure.covered / disclosed * 100)}%・${figure.count} 檔"
        !tablesLoaded -> if (loading) "讀取證交所、櫃買中心資料中…" else "還沒有個股資料"
        else -> "資料不足：有數字的上市櫃個股不到揭露權重的一半"
    }

    fun figureValue(figure: WeightedFigure?, unit: String): String = figure?.let { "${decimal(it.value)}$unit" } ?: "—"

    fun footnote(snapshot: ComponentSnapshot, twseDate: String?, tpexDate: String?, missing: List<String>?, tablesLoaded: Boolean): String {
        val parts = mutableListOf<String>()
        if (tablesLoaded) {
            val twse = twseDate?.let { "證交所 $it" } ?: "證交所"
            val tpex = tpexDate?.let { "櫃買中心 $it" } ?: "櫃買中心"
            parts += "個股本益比、淨值比、殖利率：$twse、$tpex。"
            if (!missing.isNullOrEmpty()) parts += "${missing.joinToString("、")}資料這次沒取到，那部分不列入。"
        }
        parts += "成分股：${snapshot.source ?: "投信揭露"} ${snapshot.date}。"
        parts += "本益比與淨值比用加權調和平均，殖利率用加權平均；虧損公司沒有本益比，不列入。海外股票、債券、現金與期貨不列入。"
        return parts.joinToString("")
    }

    fun bondNote(): String = IssuerDirectory.bondFund + "，所以沒有本益比與淨值比。"

    fun yieldLabel(current: MonthYield): String = "近 12 個月殖利率（${current.day}）"
    fun rankLine(count: Int, rank: Double): String = "高於或等於自己過去 $count 個月中 ${decimal(rank)}% 的月份。"
    fun positionNote(first: MonthYield, current: MonthYield): String =
        "每月以月底收盤與前 12 個月實際配息計算（${first.month}～${current.month}）；資料：證交所／櫃買中心日收盤與除權息結果。位置高只代表殖利率比自己過去高，可能是配息變多，也可能是價格下跌。"

    /** 價值分析's list: held and 自選 codes, once each, sorted. */
    fun pickerCodes(held: List<String>, favorites: Set<String>): List<String> = (held.toSet() + favorites).sorted()
}

/** 產業分布 (iPhone `IndustryBreakdown`). */
object IndustryText {
    const val EMPTY = "取得持有 ETF 的成分股後，會依證交所、櫃買中心的產業別加總背後的股票。"
    val PREVIEW = listOf("半導體業" to 0.42, "金融保險" to 0.18, "電子零組件業" to 0.09)

    fun subtitle(loaded: Boolean, loading: Boolean): String = if (loaded) "依你的台幣持有市值" else if (loading) "讀取產業別中…" else "產業別還沒取得"

    fun footer(unknown: String): String =
        "比重＝透過 ETF 間接持有的金額 ÷ 你的台幣持有市值；只含已揭露的股票部位，現金與未取得成分股的 ETF 不列入，所以加總可能不到 100%。產業別：證交所、櫃買中心上市櫃公司基本資料。${unknown}是名單上沒有的股票，例如海外股票。"

    fun failure(message: String): String = "產業別這次沒取到：$message"
    fun share(value: Double): String = "${decimal(value * 100)}%"
    fun stocks(count: Int): String = "$count 檔"
}

/** 選一檔 ETF's search (iPhone `FundPickerSheet.matches`). */
object FundPickerText {
    /** Every fund once, without [excluded]; for a query, codes that start with it, then codes that contain it, then names. */
    fun matches(query: String, funds: List<Fund>, excluded: Set<String> = emptySet()): List<Fund> {
        val seen = HashSet<String>()
        val unique = funds.filter { it.id !in excluded && seen.add(it.id) }
        val typed = query.trim()
        if (typed.isEmpty()) return unique
        val code = typed.uppercase()
        val starts = unique.filter { it.id.startsWith(code) }
        val inCode = unique.filter { !it.id.startsWith(code) && it.id.contains(code) }
        val inName = unique.filter { !it.id.contains(code) && it.name.contains(typed, ignoreCase = true) }
        return starts + inCode + inName
    }

    fun notFound(query: String): String = "找不到「$query」"
}
