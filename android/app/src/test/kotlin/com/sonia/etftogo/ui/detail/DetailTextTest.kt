package com.sonia.etftogo.ui.detail

import com.sonia.etftogo.core.analytics.DividendMetrics
import com.sonia.etftogo.core.analytics.MonthYield
import com.sonia.etftogo.core.analytics.PayoutRate
import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.analytics.WeightedFigure
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.FeeRecord
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.OPEN_DATA_SOURCE
import com.sonia.etftogo.core.models.PricePoint
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.AnnualExpense
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.data.market.ChartRange
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** ETF 詳情's words against the iPhone's (App/DiscoverViews.swift, ResearchViews.swift, ValueAnalysisView.swift…). */
class DetailTextTest {
    private val fund = Fund("0050", "元大台灣50", Strategy.SAVING, "TWSE", "元大台灣卓越50證券投資信託基金", "國內成分股指數股票型", "2003-06-30")
    private val otc = Fund("006201", "元大富櫃50", Strategy.SAVING, "TPEx")
    private val fee = AnnualExpense("0050", "A1", "元大台灣50", 2025, 0.01, 0.02, 0.0, 0.15, 0.035, 0.0, 0.01, 0.43)
    private val snapshot = DexSnapshot("2026-12-10", "202611", 240, mapOf("0050" to DexSnapshot.Row(aum = 5432.1, yield = 2.5, volatility = 18.25)))

    @Test fun tabsAndPageWords() {
        assertEquals(listOf("走勢", "持股", "配息", "價值", "資訊"), FundDetailText.tabs)
        assertEquals("價值", FundDetailText.tabs[FundDetailText.VALUE_TAB])
        assertEquals("ETF×0050", FundDetailText.codeLine("0050"))
        assertEquals("0050 元大台灣50｜存股獸", FundDetailText.shareText(fund))
        assertEquals("→ 用 0050 試算定期定額 ←", FundDetailText.dcaLink("0050"))
        assertEquals("用 0050 試算定期定額", FundDetailText.dcaSpoken("0050"))
        assertEquals("★ 自選", FundDetailText.favorite(true))
        assertEquals("☆ 自選", FundDetailText.favorite(false))
        assertEquals("取消自選", FundDetailText.favoriteSpoken(true))
        assertEquals("加入自選", FundDetailText.favoriteSpoken(false))
        assertEquals("更新中…", FundDetailText.refreshButton(true))
        assertEquals("更新報價", FundDetailText.refreshButton(false))
        assertEquals("目前沒有網路，先顯示上次的報價。", FundDetailText.failure(true, "x"))
        assertEquals("報價這次沒有更新成功：無法連線", FundDetailText.failure(false, "無法連線"))
    }

    @Test fun updatedLine() {
        assertEquals("尚無報價・按「更新報價」取得", FundDetailText.updated(null))
        val close = Quote("0050", 190.0, null, "2026-12-11", Instant.parse("2026-12-11T05:30:00Z"), "TWD", source = OPEN_DATA_SOURCE)
        assertEquals("2026/12/11 收盤價", FundDetailText.updated(close))
        val live = close.copy(source = null)
        assertEquals("報價日期 2026-12-11 · 取得於 2026年12月11日 下午1:30", FundDetailText.updated(live, ZoneId.of("Asia/Taipei")))
    }

    @Test fun liveQuoteAddress() {
        assertEquals("https://tw.stock.yahoo.com/quote/0050.TW", FundDetailText.liveQuoteURL("0050", "TWSE"))
        assertEquals("https://tw.stock.yahoo.com/quote/006201.TWO", FundDetailText.liveQuoteURL("006201", "TPEx"))
        assertEquals("https://tw.stock.yahoo.com/quote/0050.TW", FundDetailText.liveQuoteURL("0050", null))
        assertTrue(FundDetailText.showsLiveQuote(false, "0050"))
        assertFalse(FundDetailText.showsLiveQuote(true, "0050"))
    }

    @Test fun sizes() {
        assertEquals("1.25 兆", FundSizeText.size(12_500.0))
        assertEquals("5,432 億", FundSizeText.size(5432.1))
        assertEquals("12 億", FundSizeText.size(12.4))
        assertEquals("3.5 億", FundSizeText.size(3.46))
        assertEquals("證交所 2026-12-10", FundSizeText.source(fund, snapshot))
        assertEquals("櫃買中心 2026/11 月報", FundSizeText.source(otc, snapshot))
        assertNull(FundSizeText.source(fund, null))
    }

    @Test fun sixFacts() {
        val facts = FundFactsText.facts(fee, snapshot.funds["0050"], null, "半年配", 50)
        assertEquals(listOf("0.43%" to "內扣費用 / 年", "2.5%" to "近一年殖利率", "半年配" to "配息頻率", "50 檔" to "成分股",
            "5,432 億" to "基金規模", "18.25%" to "年化波動"), facts)
        assertEquals("3.1%", FundFactsText.facts(null, snapshot.funds["0050"], 3.1, null, null)[1].first)
        assertEquals(List(6) { "—" }, FundFactsText.facts(null, null, null, null, null).map { it.first })
        assertEquals("內扣費用：2025 年實際比率。基金規模：證交所 2026-12-10。年化波動：至 2026-12-10 一年的日報酬（含配息）。殖利率：至 2026-12-10 一年的配息 ÷ 當日收盤。",
            FundFactsText.footnote(fund, fee, snapshot, false))
        assertEquals("年化波動：至 2026-12-10 一年的日報酬（含配息）。殖利率：近一年官方配息 ÷ 最新報價。",
            FundFactsText.footnote(otc, null, snapshot, true))
        assertEquals(listOf("1月", "3月", "1年", "5年", "全部"), FundFactsText.ranges.map(ChartRange::label))
        assertEquals("正在讀取證交所／櫃買中心近一年的日收盤…", FundFactsText.placeholder(true, false))
        assertEquals("按下面的「更新歷史績效」，用你的富果金鑰取得還原日收盤價。", FundFactsText.placeholder(false, true))
    }

    @Test fun holdingsInfo() {
        val rows = HoldingsInfoText.rows(fund, fee, 5432.1, "證交所 2026-12-10", "半年配")
        assertEquals(listOf("基金公司", "基金全名", "基金類型", "基金規模", "經理費", "年度總費用率", "配息頻率", "掛牌日期"), rows.map { it.title })
        assertEquals(DetailRow("經理費", "0.15%", "2025 年實際"), rows[4])
        assertEquals(listOf(DetailRow("代號", "9999X")), HoldingsInfoText.rows(Fund("9999X", "x", Strategy.UNCLASSIFIED), null, null, null, null))
    }

    @Test fun dividendWords() {
        val rate = PayoutRate(3.2, 2, 160.0, "2026-12-11", "2025-12-11", "2026-12-11")
        assertEquals("2%", DividendText.rateText(rate))
        assertEquals("近 12 個月每單位配 3.2 元，共 2 次（半年配）。", DividendText.frequencyLine(rate))
        assertEquals("近 12 個月每單位配 3.2 元，共 0 次。", DividendText.frequencyLine(rate.copy(count = 0)))
        assertEquals("以 2026-12-11 價格 160.00 元計算；配息：證交所、櫃買中心的除權息公告與結果（2025-12-11 之後到 2026-12-11）。配息率不等於報酬率，配息可能來自收益或本金。",
            DividendText.payoutNote(rate))
        assertNull(DividendText.payoutNote(null))
        assertEquals("季配", DividendText.officialFrequency("季配", false))
        assertEquals("未收錄", DividendText.officialFrequency(null, true))
        assertEquals("累積中", DividendText.officialFrequency(null, false))
        assertEquals("上市未滿一年，還沒有完整一年的配息，先不算。", DividendText.noRate(true, true))
        assertEquals("還沒有價格，暫時算不出配息率。", DividendText.noRate(false, false))
        assertEquals("近 12 個月沒有配息。", DividendText.noRate(false, true))
        assertEquals("近一年沒有這檔的除息資料。", DividendText.emptyTable(true, null))
        assertEquals("目前沒有這檔的除息公告；官方公告自 2026/03/01 起累積。", DividendText.emptyTable(false, "2026-03-01"))
        assertEquals("1.5 元", DividendText.amount(1.5))
        assertEquals("待公布", DividendText.amount(null))
        assertEquals("發放 2026/12/20", DividendText.pay("2026-12-20"))
        assertNull(DividendText.pay(""))
        assertEquals("入帳", DividendText.verb(DividendStatus.PAID))
        assertEquals("發放", DividendText.verb(DividendStatus.ANNOUNCED))
        assertEquals("預估", DividendText.verb(DividendStatus.ESTIMATED))
    }

    @Test fun fillColumn() {
        assertEquals("未除息", DividendText.fill("2026-12-20", "2026-12-11", null, false))
        assertEquals("…", DividendText.fill("2026-10-20", "2026-12-11", null, true))
        assertEquals("—", DividendText.fill("2026-10-20", "2026-12-11", null, false))
        val bars = listOf(DailyBar("2026-10-17", 100.0), DailyBar("2026-10-20", 98.0), DailyBar("2026-10-21", 99.0), DailyBar("2026-10-22", 100.0))
        val record = SymbolHistory(bars, emptyList(), emptyList(), false, false)
        assertEquals("填 3 天", DividendText.fill("2026-10-20", "2026-12-11", record, false))
        val notYet = SymbolHistory(bars.take(3), emptyList(), emptyList(), false, false)
        assertEquals("尚未填息", DividendText.fill("2026-10-20", "2026-12-11", notYet, false))
        assertEquals(DividendMetrics.fillGap("2026-10-20", bars).text, DividendText.fill("2026-10-20", "2026-12-11", record, true))
    }

    @Test fun youngFunds() {
        assertTrue(DividendText.young("2026-06-01", "2026-12-11"))
        assertFalse(DividendText.young("2020-06-01", "2026-12-11"))
        assertFalse(DividendText.young(null, "2026-12-11"))
        assertEquals("2003-06-30", DividendText.listed(fund))
    }

    @Test fun infoAndSeries() {
        assertEquals(listOf("代號", "名稱", "基金全名", "基金類型", "管理方式", "資產類別", "商品結構", "投資地區", "市場", "掛牌日期"),
            FundInfoText.basics(fund).map { it.title })
        assertEquals("系列：市值型・風險中高", FundInfoText.seriesTitle(fund))
        assertTrue(FundInfoText.seriesText(fund).startsWith("歸在「市值型」系列：追蹤整個市場大型公司的指數"))
        assertTrue(FundInfoText.seriesText(fund).endsWith("股價波動直接反映在淨值，屬中高風險。"))
        assertEquals("歸在「債券」系列：官方基金類型或名稱有「債」。", SeriesBasis.reason(Fund("00679B", "元大美債20年", Strategy.UNCLASSIFIED)))
        assertEquals("為什麼是這個系列？查看分類依據 ›", FundInfoText.BASIS_LINK)
    }

    @Test fun fees() {
        assertEquals("https://www.twse.com.tw/zh/ETFortune/etfInfo/0050", FeeText.officialURL(fund))
        assertEquals("https://info.tpex.org.tw/ETF/zh/", FeeText.officialURL(otc))
        assertEquals("2025 年總費用率", FeeText.totalTitle(fee))
        assertEquals("0.43%", FeeText.totalValue(fee))
        assertEquals(listOf("經理費", "保管費", "交易手續費", "交易稅", "申購／買回交易費（扣抵）", "保證費", "其他費用"), FeeText.annualRows(fee).map { it.title })
        val catalog = AnnualFeeCatalog("2026-06-01", AnnualFeeCatalog.SOURCE_URL, mapOf("0050" to fee))
        assertTrue(FeeText.annualNote(fee, catalog).startsWith("統計截至 2025/12/31；取得日 2026-06-01。基金統編 A1。"))
        val record = FeeRecord("0050", "2026-01-02", "0.15%", "0.035%", 0.43, 2025, "", "說明書")
        assertEquals(listOf(DetailRow("經理費", "0.15%"), DetailRow("保管費", "0.035%"), DetailRow("2025 年總費用率", "0.43%"),
            DetailRow("資料日期", "2026-01-02"), DetailRow("備註", "說明書")), FeeText.recordedRows(record))
        assertEquals(DetailRow("經理費", "—"), FeeText.recordedRows(record.copy(management = ""))[0])
        assertEquals("費用率及年度須為數字。", FeeText.record("0050", "2026-01-02", "a", "b", "x", "", "", "").exceptionOrNull()?.message)
        assertEquals("費用率及年度須為數字。", FeeText.record("0050", "2026-01-02", "a", "b", "", "20.5", "", "").exceptionOrNull()?.message)
        assertEquals(record.copy(note = ""), FeeText.record("0050", "2026-01-02", "0.15%", "0.035%", "0.43", "2025", "", "").getOrNull())
        assertEquals("0.43", FeeText.field(0.43, '.'))
        assertEquals("1", FeeText.field(1.0, '.'))
        assertEquals("0,43", FeeText.field(0.43, ','))
        assertEquals(record.copy(note = ""), FeeText.record("0050", "2026-01-02", "0.15%", "0.035%", "0,43", "2025", "", "", ',').getOrNull())
    }

    @Test fun history() {
        assertEquals(listOf(1, 3, 5, 10), HistoryText.spans(false, listOf(1, 3, 5, 10), listOf(1, 3, 5, 10, 16)))
        assertEquals(listOf(1, 3, 5, 10, 16), HistoryText.spans(true, listOf(1, 3, 5, 10), listOf(1, 3, 5, 10, 16)))
        assertEquals("最長 16 年", HistoryText.chip(16))
        assertEquals("3 年", HistoryText.chip(3))
        assertTrue(HistoryText.note(false).startsWith("不需要金鑰："))
        assertTrue(HistoryText.note(true).startsWith("用你存的富果金鑰"))
        val wait = { s: Int? -> s?.let { "約需 $it 秒" } }
        assertEquals("約需 24 秒", HistoryText.waitLine(false, false, 24, wait))
        assertNull(HistoryText.waitLine(true, false, 24, wait))
        assertNull(HistoryText.waitLine(false, true, 24, wait))
        assertEquals("資料期間不足", HistoryText.stat(null))
        assertEquals("12.5%", HistoryText.stat(0.125))
        val history = PriceHistory("0050", true, listOf(PricePoint("2025-01-02", 100.0), PricePoint("2026-01-02", 110.0)), "2026-01-03", "來源")
        assertEquals("2025-01-02 ～ 2026-01-02", HistoryText.period(history))
        assertEquals("2 筆", HistoryText.count(history))
        assertTrue(HistoryText.statsFooter(history).startsWith("資料取得日 2026-01-03；來源。"))
        val stats = HistoryText.stats(history)!!
        assertEquals(listOf("區間報酬", "年化報酬", "最大回撤", "年化波動率"), HistoryText.statRows(stats).map { it.first })
        assertEquals("10%", HistoryText.statRows(stats)[0].second)
        assertNull(HistoryText.stats(null))
    }

    @Test fun components() {
        assertEquals("債券型 ETF 沒有股票成分可顯示。", ComponentsText.emptyReason(true, true, true, false, "u"))
        assertEquals("正在從投信官網讀取公開的持股…", ComponentsText.emptyReason(false, true, false, true, "u"))
        assertEquals("按「更新成分股」從投信官網讀取公開的持股。", ComponentsText.emptyReason(false, true, false, false, "u"))
        assertEquals("按「更新成分股」，用你存的富果金鑰讀取。", ComponentsText.emptyReason(false, false, true, false, "u"))
        assertEquals("u", ComponentsText.emptyReason(false, false, false, false, "u"))
        assertTrue(ComponentsText.showsConnection(false, false, false))
        assertFalse(ComponentsText.showsConnection(true, false, false))
        val snap = ComponentSnapshot("0050", "2026-12-10", (1..12).map { FundComponent("$it", "股$it", 12.0 - it) }, "元大投信")
        assertEquals(listOf(DetailRow("資料日期", "2026-12-10"), DetailRow("揭露股票權重", "66%"), DetailRow("前十大合計", "65%")), ComponentsText.summaryRows(snap))
        assertEquals("只包含已揭露股票部位，可能未含現金、債券與期貨；不是基金全部資產。來源：元大投信。", ComponentsText.detailsNote(snap))
        assertEquals("12 檔，依權重排列", ComponentsText.allSubtitle(12))
        assertEquals(1.0, ComponentsText.bar(130.0))
        assertTrue(ComponentsText.autoloads(true, false, false, false, true, false, true))
        assertFalse(ComponentsText.autoloads(false, false, false, false, true, false, true))
        assertFalse(ComponentsText.autoloads(true, false, false, true, true, false, true))
    }

    @Test fun value() {
        val figure = WeightedFigure(18.64, 45.0, 30)
        assertEquals("涵蓋揭露權重 50%・30 檔", ValueText.figureNote(figure, 90.0, true, false))
        assertEquals("讀取證交所、櫃買中心資料中…", ValueText.figureNote(null, 90.0, false, true))
        assertEquals("還沒有個股資料", ValueText.figureNote(null, 90.0, false, false))
        assertEquals("資料不足：有數字的上市櫃個股不到揭露權重的一半", ValueText.figureNote(null, 90.0, true, false))
        assertEquals("18.64 倍", ValueText.figureValue(figure, " 倍"))
        assertEquals("—", ValueText.figureValue(null, "%"))
        val snap = ComponentSnapshot("0050", "2026-12-10", listOf(FundComponent("2330", "台積電", 50.0)), null)
        assertEquals("個股本益比、淨值比、殖利率：證交所 20261211、櫃買中心。上櫃資料這次沒取到，那部分不列入。成分股：投信揭露 2026-12-10。本益比與淨值比用加權調和平均，殖利率用加權平均；虧損公司沒有本益比，不列入。海外股票、債券、現金與期貨不列入。",
            ValueText.footnote(snap, "20261211", null, listOf("上櫃"), true))
        assertTrue(ValueText.footnote(snap, null, null, null, false).startsWith("成分股：投信揭露 2026-12-10。"))
        assertEquals("依 2026-12-10 揭露的持股權重", ValueText.weightedSubtitle(snap))
        assertEquals("債券型 ETF 沒有股票成分可顯示，所以沒有本益比與淨值比。", ValueText.bondNote())
        val first = MonthYield("2024-01", "2024-01-31", 3.0)
        val current = MonthYield("2026-11", "2026-11-28", 4.25)
        assertEquals("近 12 個月殖利率（2026-11-28）", ValueText.yieldLabel(current))
        assertEquals("高於或等於自己過去 23 個月中 82.61% 的月份。", ValueText.rankLine(23, 82.6087))
        assertTrue(ValueText.positionNote(first, current).startsWith("每月以月底收盤與前 12 個月實際配息計算（2024-01～2026-11）"))
        assertEquals(listOf("0050", "0056", "00878"), ValueText.pickerCodes(listOf("0056", "0050", "0056"), setOf("00878", "0050")))
        assertEquals(listOf("本益比" to "18.6 倍", "股價淨值比" to "2.4 倍", "殖利率" to "3.2%"), ValueText.PREVIEW)
    }

    @Test fun industry() {
        assertEquals("依你的台幣持有市值", IndustryText.subtitle(true, false))
        assertEquals("讀取產業別中…", IndustryText.subtitle(false, true))
        assertEquals("產業別還沒取得", IndustryText.subtitle(false, false))
        assertTrue(IndustryText.footer("未分類").endsWith("未分類是名單上沒有的股票，例如海外股票。"))
        assertEquals("產業別這次沒取到：無法連線", IndustryText.failure("無法連線"))
        assertEquals("42%", IndustryText.share(0.42))
        assertEquals("3 檔", IndustryText.stocks(3))
    }

    @Test fun picker() {
        val funds = listOf(fund, Fund("0056", "元大高股息", Strategy.INCOME), Fund("00850", "元大臺灣ESG永續", Strategy.UNCLASSIFIED), fund)
        assertEquals(listOf("0050", "0056", "00850"), FundPickerText.matches("", funds).map { it.id })
        assertEquals(listOf("00850"), FundPickerText.matches("850", funds).map { it.id })
        assertEquals(listOf("0056"), FundPickerText.matches("高股息", funds).map { it.id })
        assertEquals(listOf("0050", "0056"), FundPickerText.matches("005", funds).map { it.id })
        assertEquals(listOf("0056"), FundPickerText.matches("005", funds, setOf("0050")).map { it.id })
        assertEquals("找不到「xyz」", FundPickerText.notFound("xyz"))
    }
}
