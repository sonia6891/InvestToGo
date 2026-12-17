package com.sonia.etftogo.ui.find

import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.PricePoint
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.OfficialDividends
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** iPhone App/DiscoverViews.swift `FundFilter`, `FilterGroup`, `FundPickerSheet.matches`, `WatchlistView`, `SeriesBasis`, `BasisView`. */
class FindLogicTest {
    private val f0050 = Fund("0050", "元大台灣50", Strategy.SAVING, "TWSE", fundType = "國內成分證券ETF")
    private val f0056 = Fund("0056", "元大高股息", Strategy.INCOME, "TWSE", fundType = "國內成分證券ETF")
    private val bond = Fund("00679B", "元大美債20年", Strategy.UNCLASSIFIED, "TPEx", fundType = "國外債券成分證券ETF")
    private val lever = Fund("00631L", "元大台灣50正2", Strategy.RISK, "TWSE", fundType = "槓桿型ETF")
    private val active = Fund("00981A", "主動統一台股增長", Strategy.UNCLASSIFIED, "TWSE", fundType = "國內成分證券ETF")
    private val semi = Fund("00891", "中信關鍵半導體", Strategy.UNCLASSIFIED, "TWSE", fundType = "國內成分證券ETF")
    private val gold = Fund("00635U", "期元大S&P黃金", Strategy.UNCLASSIFIED, "TWSE", fundType = "期貨ETF")
    private val all = listOf(f0050, f0056, bond, lever, active, semi, gold)

    private val none = FundFigures({ null }, { null }, { null })
    private fun matches(filter: FundFilter, fund: Fund, frequency: String? = null, yield: Double? = null, fee: Double? = null) =
        filter.matches(fund, frequency, yield, fee)

    // MARK: Bands

    @Test
    fun yieldBandsOpenAtEachEdge() {
        assertEquals("未滿 2%", FundFilter.yieldBand(0.0))
        assertEquals("未滿 2%", FundFilter.yieldBand(1.99))
        assertEquals("2–4%", FundFilter.yieldBand(2.0))
        assertEquals("2–4%", FundFilter.yieldBand(3.99))
        assertEquals("4–6%", FundFilter.yieldBand(4.0))
        assertEquals("6% 以上", FundFilter.yieldBand(6.0))
        assertEquals("6% 以上", FundFilter.yieldBand(25.0))
        assertNull(FundFilter.yieldBand(null))
        assertNull(FundFilter.yieldBand(-0.1))
        assertNull(FundFilter.yieldBand(Double.NaN))
        assertNull(FundFilter.yieldBand(Double.POSITIVE_INFINITY))
    }

    @Test
    fun feeBandsOpenAtEachEdge() {
        assertEquals("未滿 0.3%", FundFilter.feeBand(0.29))
        assertEquals("0.3–0.6%", FundFilter.feeBand(0.3))
        assertEquals("0.3–0.6%", FundFilter.feeBand(0.59))
        assertEquals("0.6–1%", FundFilter.feeBand(0.6))
        assertEquals("0.6–1%", FundFilter.feeBand(0.99))
        assertEquals("1% 以上", FundFilter.feeBand(1.0))
        assertNull(FundFilter.feeBand(null))
    }

    @Test
    fun aBandNeedsOneMoreNameThanEdges() {
        assertNull(FundFilter.band(1.0, listOf(2.0), listOf("a")))
    }

    // MARK: Filter groups

    @Test
    fun marketFiltersByListing() {
        val filter = FilterGroup.MARKET.toggle(FundFilter(), "上櫃")
        assertTrue(matches(filter, bond))
        assertFalse(matches(filter, f0050))
    }

    @Test
    fun managementIsOneChoice() {
        var filter = FilterGroup.MANAGEMENT.toggle(FundFilter(), "主動型")
        assertTrue(matches(filter, active))
        assertFalse(matches(filter, f0050))
        filter = FilterGroup.MANAGEMENT.toggle(filter, "被動型")
        assertEquals("被動型", filter.management)
        assertTrue(matches(filter, f0050))
        filter = FilterGroup.MANAGEMENT.toggle(filter, "被動型")
        assertNull(filter.management)
        assertTrue(filter.isEmpty)
    }

    @Test
    fun themeIndustryAssetAndStructure() {
        assertTrue(matches(FilterGroup.THEME.toggle(FundFilter(), "高股息"), f0056))
        assertFalse(matches(FilterGroup.THEME.toggle(FundFilter(), "高股息"), f0050))
        assertTrue(matches(FilterGroup.INDUSTRY.toggle(FundFilter(), "科技"), semi))
        // A bond fund has no industry: any industry choice leaves it out.
        assertFalse(matches(FilterGroup.INDUSTRY.toggle(FundFilter(), "跨產業"), bond))
        assertTrue(matches(FilterGroup.ASSET.toggle(FundFilter(), "債券"), bond))
        assertTrue(matches(FilterGroup.ASSET.toggle(FundFilter(), "商品"), gold))
        assertTrue(matches(FilterGroup.STRUCTURE.toggle(FundFilter(), "槓桿型"), lever))
        assertFalse(matches(FilterGroup.STRUCTURE.toggle(FundFilter(), "槓桿型"), f0050))
    }

    @Test
    fun frequencyNeedsAnOfficialLabel() {
        val filter = FilterGroup.FREQUENCY.toggle(FundFilter(), "季配")
        assertTrue(matches(filter, f0056, frequency = "季配"))
        assertFalse(matches(filter, f0056, frequency = "月配"))
        assertFalse(matches(filter, f0056, frequency = null))
    }

    @Test
    fun memberBandsLeaveOutFundsWithoutAFigure() {
        val byYield = FilterGroup.YIELD.toggle(FundFilter(), "4–6%")
        assertTrue(matches(byYield, f0056, yield = 5.2))
        assertFalse(matches(byYield, f0056, yield = 6.0))
        assertFalse(matches(byYield, f0056, yield = null))
        val byFee = FilterGroup.FEE.toggle(FundFilter(), "0.3–0.6%")
        assertTrue(matches(byFee, f0050, fee = 0.3))
        assertFalse(matches(byFee, f0050, fee = 0.6))
        assertFalse(matches(byFee, f0050, fee = null))
    }

    @Test
    fun optionsInOneGroupWidenAndGroupsNarrow() {
        var filter = FilterGroup.MARKET.toggle(FundFilter(), "上市")
        filter = FilterGroup.MARKET.toggle(filter, "上櫃")
        assertTrue(matches(filter, bond) && matches(filter, f0050))
        filter = FilterGroup.ASSET.toggle(filter, "債券")
        assertTrue(matches(filter, bond))
        assertFalse(matches(filter, f0050))
    }

    @Test
    fun groupsMetadata() {
        assertEquals(listOf("交易市場", "管理方式", "投資策略", "產業類別", "配息頻率", "資產類別", "商品結構", "近一年殖利率", "年度總費用率"),
            FilterGroup.entries.map { it.title })
        assertEquals(listOf(FilterGroup.YIELD, FilterGroup.FEE), FilterGroup.entries.filter { it.memberOnly })
        assertEquals("內建官方資料，至 2026-12-01", FilterGroup.YIELD.note("2026-12-01"))
        assertNull(FilterGroup.YIELD.note(null))
        assertEquals("投信投顧公會公布的年度實際比率", FilterGroup.FEE.note(null))
        assertNull(FilterGroup.MARKET.note("2026-12-01"))
        assertFalse(FilterGroup.FREQUENCY in FilterGroup.shown(false))
        assertEquals(9, FilterGroup.shown(true).size)
    }

    @Test
    fun everyGroupTogglesClearsAndReportsEmpty() {
        for (group in FilterGroup.entries) {
            val option = group.options.first()
            val on = group.toggle(FundFilter(), option)
            assertTrue(group.isOn(on, option), group.title)
            assertFalse(group.isEmpty(on), group.title)
            assertEquals(listOf(option), on.chips, group.title)
            assertTrue(group.toggle(on, null).isEmpty, group.title)
            assertTrue(group.clear(on).isEmpty, group.title)
            assertTrue(on.remove(option).isEmpty, group.title)
        }
    }

    @Test
    fun chipsFollowTheSheetOrder() {
        var filter = FundFilter()
        filter = FilterGroup.FEE.toggle(filter, "1% 以上")
        filter = FilterGroup.YIELD.toggle(filter, "6% 以上")
        filter = FilterGroup.YIELD.toggle(filter, "未滿 2%")
        filter = FilterGroup.MANAGEMENT.toggle(filter, "主動型")
        filter = FilterGroup.MARKET.toggle(filter, "上櫃")
        filter = FilterGroup.MARKET.toggle(filter, "上市")
        assertEquals(listOf("上市", "上櫃", "主動型", "未滿 2%", "6% 以上", "1% 以上"), filter.chips)
        assertEquals("更多條件（6）", Discover.moreTitle(filter))
        assertEquals("更多條件", Discover.moreTitle(FundFilter()))
    }

    // MARK: 找 ETF list, counts, words

    @Test
    fun searchMatchesCodeOrNameInAnyCase() {
        assertEquals(listOf(bond), Discover.funds(all, null, FundFilter(), " 00679b ", none))
        assertEquals(listOf(f0056), Discover.funds(all, null, FundFilter(), "高股息", none))
        assertEquals(listOf(gold), Discover.funds(all, null, FundFilter(), "s&p", none))
        assertEquals(all, Discover.funds(all, null, FundFilter(), "  ", none))
    }

    @Test
    fun seriesChipAndFilterBothApply() {
        assertEquals(listOf(bond), Discover.funds(all, DexSeries.BOND, FundFilter(), "", none))
        assertEquals(listOf(f0056), Discover.funds(all, DexSeries.HIGH_DIVIDEND, FundFilter(), "", none))
        assertEquals(listOf(f0050), Discover.funds(all, DexSeries.MARKET_CAP, FundFilter(), "", none))
        assertEquals(listOf(lever, active, semi, gold), Discover.funds(all, DexSeries.THEME, FundFilter(), "", none))
        val listed = FilterGroup.MARKET.toggle(FundFilter(), "上市")
        assertEquals(0, Discover.count(all, listed, DexSeries.BOND, none))
        assertEquals(6, Discover.count(all, listed, null, none))
        val yields = FundFigures({ null }, { if (it == "0056") 5.0 else null }, { null })
        assertEquals(1, Discover.count(all, FilterGroup.YIELD.toggle(FundFilter(), "4–6%"), null, yields))
    }

    @Test
    fun seriesCountsCoverEveryFund() {
        val counts = DexSeries.entries.associateWith { Discover.count(all, FundFilter(), it, none) }
        assertEquals(mapOf(DexSeries.MARKET_CAP to 1, DexSeries.HIGH_DIVIDEND to 1, DexSeries.BOND to 1, DexSeries.THEME to 4), counts)
        assertEquals(all.size, counts.values.sum())
        assertEquals("全部 · 7 檔", Discover.countText(null, 7))
        assertEquals("債券 · 1 檔", Discover.countText(DexSeries.BOND, 1))
    }

    @Test
    fun discoverWords() {
        assertEquals("沒有符合條件的 ETF", Discover.emptyText(""))
        assertEquals("找不到「abc」", Discover.emptyText("abc"))
        assertEquals("查看 12 檔結果", Discover.resultsTitle(12))
        assertEquals("怪獸會員可以依近一年殖利率篩選。", Discover.lockedText(FilterGroup.YIELD))
        assertEquals("怪獸會員可以依年度總費用率篩選。", Discover.lockedText(FilterGroup.FEE))
        assertEquals("目前沒有網路，先顯示上次取得的 ETF 名單。", Discover.failedText(true))
        assertEquals("ETF 名單這次沒有更新成功，先顯示上次的名單。", Discover.failedText(false))
        assertEquals("更新中…", Discover.refreshTitle(true))
        assertEquals("更新上市櫃名單", Discover.refreshTitle(false))
        assertEquals("我的圖鑑 3 / 280　›", Discover.dexBookText(3, 280))
    }

    @Test
    fun footerCountsListingsAndHidesAFailedMessage() {
        val catalog = CatalogSnapshot(funds = all, listedDate = "2026-12-10", fetchedDay = "2026-12-11", sources = emptyList())
        val lines = Discover.footer(all, catalog, "已更新上市與上櫃 ETF 名單。", failed = false)
        assertEquals("上市 6 · 上櫃 1 個代號。系列依名稱與基金類型歸類；配息頻率依近一年除息次數推算。", lines[0])
        assertEquals("上市資料日 2026-12-10 · 上櫃取得日 2026-12-11", lines[1])
        assertEquals("已更新上市與上櫃 ETF 名單。", lines[2])
        assertEquals(2, Discover.footer(all, catalog, "失敗", failed = true).size)
        assertEquals(1, Discover.footer(all, null, null, failed = false).size)
    }

    @Test
    fun dexBookCountsCollectedCardsOfListedFunds() {
        val a = Fund("99901", "測試債", Strategy.UNCLASSIFIED, "TWSE")
        val b = Fund("99902", "測試主題", Strategy.UNCLASSIFIED, "TWSE")
        assertEquals(1 to 2, Discover.dexBookCount(listOf(a, b), mapOf("99901" to Instant.EPOCH)))
        assertEquals(0 to 2, Discover.dexBookCount(listOf(a, b), emptyMap()))
    }

    @Test
    fun trailingYieldIsTheYearsDistributionsOverThePrice() {
        val now = Instant.parse("2026-12-12T04:00:00Z")
        val official = OfficialDividends(
            sources = mapOf("since" to "2024-01-01"),
            events = mapOf("0056" to listOf(
                OfficialDistribution("2026-10-20", "2026-11-10", 1.0),
                OfficialDistribution("2026-07-20", "2026-08-10", 1.0),
                OfficialDistribution("2025-07-20", "2025-08-10", 9.0),
            )),
        )
        assertEquals(5.0, Discover.trailingYield(official, "0056", 40.0, now)!!, 1e-9)
        assertNull(Discover.trailingYield(official, "0056", null, now))
        assertNull(Discover.trailingYield(official, "0056", 0.0, now))
        assertNull(Discover.trailingYield(official, "0050", 40.0, now))
        assertNull(Discover.trailingYield(official.copy(sources = mapOf("since" to "2026-06-01")), "0056", 40.0, now))
    }

    // MARK: Picker

    @Test
    fun pickerOrdersCodePrefixThenCodeThenName() {
        val funds = listOf(
            Fund("00878", "國泰永續高股息", Strategy.INCOME),
            Fund("0056", "元大高股息", Strategy.INCOME),
            Fund("00560", "測試五六", Strategy.UNCLASSIFIED),
            Fund("00956", "某某56", Strategy.UNCLASSIFIED),
            Fund("0056", "重複", Strategy.INCOME),
        )
        assertEquals(listOf("0056", "00560", "00956"), FundPicker.matches("56", funds).map { it.id })
        assertEquals(listOf("0056", "00560"), FundPicker.matches("005", funds).map { it.id })
        assertEquals(listOf("00878", "0056"), FundPicker.matches(" 高股息 ", funds).map { it.id })
        assertEquals(listOf("00878", "00560", "00956"), FundPicker.matches("", funds, excluded = setOf("0056")).map { it.id })
        assertEquals(listOf("00631L"), FundPicker.matches("631l", listOf(lever)).map { it.id })
        assertEquals("找不到「xyz」", FundPicker.emptyText("xyz"))
    }

    // MARK: Watchlist

    @Test
    fun watchlistTabsSplitByMarketInCodeOrder() {
        val known = all.associateBy { it.id }
        val groups = Watchlist.groups(setOf("00679B", "0056", "0050"), { known.getValue(it) })
        assertEquals(listOf("0050", "0056", "00679B"), groups[0].map { it.id })
        assertEquals(listOf("0050", "0056"), groups[1].map { it.id })
        assertEquals(listOf("00679B"), groups[2].map { it.id })
        assertEquals(listOf("全部 (3)", "台灣上市 (2)", "台灣上櫃 (1)"), Watchlist.tabTitles(groups))
    }

    @Test
    fun watchlistPicksUpToThree() {
        val favorites = listOf(f0050, f0056, bond, lever)
        val first = Watchlist.chosen(emptyList(), favorites)
        assertEquals(listOf("0050", "0056", "00679B"), first)
        assertEquals("比較所選標的 (3)", Watchlist.compareTitle(first))
        val (refused, message) = Watchlist.toggle("00631L", first)
        assertEquals(first, refused)
        assertEquals("最多比較 3 檔。", message)
        val (fewer, none) = Watchlist.toggle("0056", first)
        assertEquals(listOf("0050", "00679B"), fewer)
        assertNull(none)
        assertEquals(listOf("0050", "00679B", "00631L"), Watchlist.toggle("00631L", fewer).first)
        assertEquals(listOf("0050", "00679B"), Watchlist.chosen(fewer, favorites))
        assertTrue(Watchlist.canCompare(fewer))
        assertFalse(Watchlist.canCompare(listOf("0050")))
        assertEquals("比較所選標的 (1)", Watchlist.compareTitle(listOf("0050")))
        assertEquals(listOf("0050"), Watchlist.chosen(emptyList(), listOf(f0050)))
    }

    // MARK: 分類依據

    @Test
    fun seriesBasisNamesTheRuleThatPlacedTheFund() {
        assertEquals(listOf(DexSeries.BOND, DexSeries.HIGH_DIVIDEND, DexSeries.MARKET_CAP, DexSeries.THEME), SeriesBasis.rules.map { it.first })
        assertEquals("歸在「債券」系列：官方基金類型或名稱有「債」。", SeriesBasis.reason(bond))
        assertEquals("歸在「高股息」系列：名稱有「高股息」「高息」或「優息」。", SeriesBasis.reason(f0056))
        assertTrue(SeriesBasis.reason(f0050).startsWith("歸在「市值型」系列：追蹤整個市場大型公司的指數"))
        assertEquals("歸在「主題」系列：其餘的 ETF：產業、ESG、槓桿／反向、商品、期貨與主動式等。", SeriesBasis.reason(lever))
        assertEquals("3. 市值型", BasisText.ruleTitle(2, DexSeries.MARKET_CAP))
    }

    @Test
    fun basisFacetTexts() {
        val components = ComponentSnapshot("0050", "2026-12-01", (1..12).map { FundComponent("${2300 + it}", weight = it.toDouble()) })
        assertEquals((3..12).sum().toDouble(), BasisText.topTen(components))
        assertEquals("前十大 75%", BasisText.spread(components))
        assertEquals("需成分資料", BasisText.spread(null))
        assertEquals("年化 18.25%", BasisText.volatility(0.1825, 20.0))
        assertEquals("年化 20.1%（圖鑑資料）", BasisText.volatility(null, 20.1))
        assertEquals("需歷史資料", BasisText.volatility(null, null))
        assertEquals("-33.3%", BasisText.drawdown(-0.333))
        assertEquals("需歷史資料", BasisText.drawdown(null))
        assertEquals("季配・近一年 4 次", BasisText.paying("季配", 4, coversYear = true))
        assertEquals("未收錄", BasisText.paying(null, 0, coversYear = true))
        assertEquals("累積中", BasisText.paying(null, 0, coversYear = false))
    }

    @Test
    fun basisRecentCountIsTheYearUpToToday() {
        val official = OfficialDividends(events = mapOf("0056" to listOf(
            OfficialDistribution("2025-12-12", "x"), OfficialDistribution("2025-12-13", "x"),
            OfficialDistribution("2026-12-12", "x"), OfficialDistribution("2026-12-13", "x"),
        )))
        assertEquals(2, BasisText.recentCount(official, "0056", "2026-12-12"))
    }

    @Test
    fun basisNoteSaysWhereTheFiguresComeFrom() {
        val history = PriceHistory("0050", true, listOf(PricePoint("2026-12-10", 200.0)), "2026-12-11", "富果還原日收盤價")
        val components = ComponentSnapshot("0050", "2026-12-01", listOf(FundComponent("2330", weight = 50.0)))
        assertEquals("走勢：富果還原日收盤價，資料至 2026-12-10。成分股：2026-12-01。", BasisText.facetsNote(history, components, "2026-11-28"))
        assertEquals("圖鑑資料：至 2026-11-28。在詳情的「走勢」「持股」取得資料後，這裡會顯示完整數據。", BasisText.facetsNote(null, null, "2026-11-28"))
        assertEquals("走勢：富果還原日收盤價，資料至 2026-12-10。在詳情的「走勢」「持股」取得資料後，這裡會顯示完整數據。",
            BasisText.facetsNote(history, null, "2026-11-28"))
    }

    // MARK: 反查股票

    @Test
    fun stockLookupFetchesHeldAndWatchedEquityETFsItCanRead() {
        val names = mapOf("0050" to "元大台灣50", "00679B" to "元大美債20年", "00919" to "群益台灣精選高息", "00981A" to "主動統一台股增長", "2330" to "台積電")
        val fetch = { keySaved: Boolean ->
            StockLookupText.fetchable(
                held = listOf("0050", "2330", "00679B"), favorites = setOf("00919", "00981A", "0056"), saved = setOf("0056"),
                keySaved = keySaved, isETF = { it.startsWith("00") }, fundType = { null }, name = { names[it] ?: "" },
            )
        }
        assertEquals(listOf("0050", "00919"), fetch(false))
        assertEquals(listOf("0050", "00919", "00981A"), fetch(true))
        assertEquals("手機上還沒有任何 ETF 的成分股。", StockLookupText.coverage(0))
        assertEquals("以手機上 2 檔 ETF 的成分股反查：你持有、自選或打開過「持股」的 ETF。", StockLookupText.coverage(2))
        assertEquals("取得持有與自選的 2 檔 ETF 成分股", StockLookupText.fetchTitle(false, 2))
        assertEquals("取得中…", StockLookupText.fetchTitle(true, 2))
        assertEquals("手機上的成分股裡沒有「2330」。只查得到已取得成分股的 ETF。", StockLookupText.noMatch("2330"))
    }
}
