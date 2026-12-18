package com.sonia.etftogo.ui.tools

import com.sonia.etftogo.core.analytics.Backtest
import com.sonia.etftogo.core.analytics.BacktestInput
import com.sonia.etftogo.core.analytics.BacktestLeg
import com.sonia.etftogo.core.analytics.BacktestResult
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.GoalPlanner
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.sync.SyncSettings
import com.sonia.etftogo.ui.research.ExposureLogic
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 持股透視, 存錢目標反推 and 回測, as the iPhone's (Tests/BacktestClientTests, AccountSyncTests). */
class MemberToolsTest {
    private fun date(year: Int, month: Int, day: Int) = ZonedDateTime.of(year, month, day, 12, 0, 0, 0, ZoneId.of("Asia/Taipei")).toInstant()
    private val isETF = { s: String -> s.startsWith("00") }

    // MARK: 回測 (BacktestClientTests)

    @Test fun estimateWords() {
        assertEquals("下載不到 1 分鐘，離開這頁會停止。", BacktestModel.estimateText(40, fugle = false))
        assertEquals("第一次下載約 5 分鐘，離開這頁會停止。", BacktestModel.estimateText(250, fugle = false))
        assertEquals("歷史資料已經在手機裡，不用再下載。", BacktestModel.estimateText(0, fugle = false))
        assertNull(BacktestModel.estimateText(null, fugle = false))
        assertEquals("用富果下載，不到 1 分鐘，離開這頁會停止。", BacktestModel.estimateText(null, fugle = true))
    }

    /** B11. N years is N × 12 monthly buys: five years at 10,000 a month is 600,000 put in. */
    @Test fun windowIsExactlyTwelveMonthsAYear() {
        val now = date(2026, 11, 14)
        for (years in listOf(1, 3, 5, 10)) {
            val (start, end) = BacktestModel.window(years, now)
            var months = 0
            var cursor = start
            while (cursor <= end) { months += 1; cursor = cursor.next() }
            assertEquals(years * 12, months, "$years 年")
            assertEquals(YearMonth(2026, 11), end)
        }
        assertEquals(YearMonth(2021, 12), BacktestModel.window(5, now).first)
        assertEquals(YearMonth(2026, 1), BacktestModel.window(1, date(2026, 12, 3)).first, "December wraps into the next year")

        val (start, end) = BacktestModel.window(5, now)
        val bars = mutableListOf<DailyBar>()
        var cursor = start
        while (cursor <= end) { bars += DailyBar(cursor.key + "-02", 50.0); cursor = cursor.next() }
        val result = Backtest.run(BacktestInput(listOf(BacktestLeg("0050", 1.0)), 10_000.0, start, end, true),
            mapOf("0050" to SymbolHistory(bars, emptyList(), emptyList(), false)))
        assertEquals(600_000.0, result.invested)
    }

    /** A3. 回測 takes ETFs only: a stock's 配股 and 減資 are not in the data. */
    @Test fun formTakesOnlyETFs() {
        assertEquals("0056", BacktestForm.adding(" 0056 ", listOf("0050"), isETF).getOrThrow())
        assertEquals("00679B", BacktestForm.adding("00679b", emptyList(), isETF).getOrThrow())
        fun problem(text: String, picked: List<String>) = (BacktestForm.adding(text, picked, isETF).exceptionOrNull() as? AppDataError)?.text
        assertEquals("回測只支援 ETF。", problem("2330", listOf("0050")))
        assertEquals("代號格式不符，請輸入像 0056 或 00679B 的代號。", problem("台積電", emptyList()))
        assertEquals("0050 已經在清單裡。", problem("0050", listOf("0050")))
        assertEquals("最多 3 檔。", problem("0056", listOf("0050", "006208", "00878")))
        assertEquals(listOf("0056", "00878"), BacktestForm.candidates(listOf("2330", "0050", "0056", "2454", "0056", "00878"), listOf("0050"), isETF),
            "Held and favourite stocks are not offered")
    }

    @Test fun formNumbers() {
        assertEquals(listOf("0050", "0056"), BacktestForm.symbols("0050,0056,0050,台積電"))
        assertEquals(listOf("50", ""), BacktestForm.weightTexts("50", 2))
        assertEquals(listOf("34", "33", "33"), BacktestForm.equalWeights(3))
        assertEquals("12.5", BacktestForm.cleanWeight("1a2.5%"))
        assertEquals("12.5", BacktestForm.cleanWeight("12,5"), "A de-DE keypad's comma is the point")
        assertEquals(1500.5, assertNotNull(BacktestForm.input(listOf("0050"), listOf("100"), "1.500,5", ',')).second)
        val input = assertNotNull(BacktestForm.input(listOf("0050", "0056"), listOf("60", "40"), "10,000"))
        assertEquals(listOf(BacktestLeg("0050", 0.6), BacktestLeg("0056", 0.4)), input.first)
        assertEquals(10_000.0, input.second)
        assertNull(BacktestForm.input(listOf("0050", "0056"), listOf("60", "30"), "10000"), "Not 100% in all")
        assertNull(BacktestForm.input(listOf("0050"), listOf("100"), "0"))
        assertNull(BacktestForm.input(listOf("0050", "0056"), listOf("100", "0"), "10000"), "Every weight above 0")
        assertEquals(5, BacktestForm.span(7))
        assertEquals(10, BacktestForm.span(10))
        val s = MemoryKeyValueStore()
        assertEquals("0050", BacktestSettings.symbolsText(s))
        assertEquals(5, BacktestSettings.years(s))
        assertTrue(BacktestSettings.reinvest(s))
        s.putBool(BacktestSettings.REINVEST_KEY, false)
        assertEquals(false, BacktestSettings.reinvest(s))
    }

    @Test fun resultWords() {
        val result = BacktestResult(invested = 600_000.0, endValue = 812_340.0, dividends = 41_280.0, xirr = 0.118, maxDrawdown = 0.234,
            curve = emptyList(), notes = listOf("說明"))
        val rows = BacktestForm.rows(result, fromFugle = false)
        assertEquals("600,000 元", rows[0].second)
        assertEquals("41,280 元", rows[1].second)
        assertEquals("23.4%", rows[3].second)
        assertEquals("已含在還原價", BacktestForm.rows(result, fromFugle = true)[1].second)
        assertEquals("年化報酬不適用", BacktestForm.rows(result.copy(xirr = null), false)[2].second)
        val months = (1..3).map { com.sonia.etftogo.core.analytics.CurvePoint(YearMonth(2026, it), 1000.0 * it, 1000.0 * it) }
        assertEquals(BacktestForm.SHORT_SPAN, BacktestForm.rows(result.copy(curve = months), false)[2].second)
        val year = (1..12).map { com.sonia.etftogo.core.analytics.CurvePoint(YearMonth(2026, it), 1000.0 * it, 1000.0 * it) }
        assertEquals("+11.8%", BacktestForm.rows(result.copy(curve = year), false)[2].second)
        // 「1 年前」 early in a month, before its first close: 11 points, still a year.
        assertEquals("+11.8%", BacktestForm.rows(result.copy(curve = year.drop(1)), false)[2].second)
        assertEquals(BacktestForm.SHORT_SPAN, BacktestForm.rows(result.copy(curve = year.drop(2)), false)[2].second)
        assertEquals(listOf("說明", BacktestForm.FUGLE_NOTE), BacktestForm.notes(result, true))
        assertEquals(BacktestForm.SOURCE_IDLE, BacktestForm.sourceLine(false, true))
        assertEquals(BacktestForm.SOURCE_FUGLE, BacktestForm.sourceLine(true, true))
        assertEquals(BacktestForm.SOURCE_EXCHANGES, BacktestForm.sourceLine(true, false))
    }

    @Test fun backtestAndGoalPlannerFieldsAreSyncedSettings() {
        val keys = SyncSettings.all.map { it.key }.toSet()
        for (key in GoalPlannerSettings.keys) assertTrue(key in keys, "$key is synced")
        for (key in listOf(BacktestSettings.SYMBOLS_KEY, BacktestSettings.WEIGHTS_KEY, BacktestSettings.MONTHLY_KEY, BacktestSettings.YEARS_KEY,
            BacktestSettings.REINVEST_KEY)) assertTrue(key in keys, "$key is synced")
    }

    // MARK: 存錢目標反推

    @Test fun goalPlannerScenarios() {
        val s = MemoryKeyValueStore()
        assertEquals("3000000", GoalPlannerSettings.read(s, GoalPlannerSettings.TARGET_KEY))
        assertEquals("6", GoalPlannerSettings.read(s, GoalPlannerSettings.RETURN_KEY))
        val rows = assertNotNull(GoalPlannerLogic.scenarios("3,000,000", "10", "0", "6"))
        assertEquals(GoalPlanner.scenarios(3_000_000.0, 10, 0.0, 6.0), rows)
        assertNotNull(GoalPlannerLogic.scenarios("3000000", "10", "", "-5"), "Empty 已有 is 0; a loss is allowed")
        assertNull(GoalPlannerLogic.scenarios("0", "10", "0", "6"))
        assertNull(GoalPlannerLogic.scenarios("3000000", "61", "0", "6"))
        assertNull(GoalPlannerLogic.scenarios("3000000", "10", "-1", "6"))
        assertNull(GoalPlannerLogic.scenarios("3000000", "10", "0", "31"))
        assertEquals("年報酬 6%" to "18,465 元／月", GoalPlannerLogic.rowText("6", "18,465"))
    }

    // MARK: 持股透視

    private fun holding(symbol: String) = Holding(symbol = symbol, name = symbol, shares = 1000.0, unitCost = 50.0, broker = "", strategy = Strategy.entries.first())
    private fun snapshot(symbol: String, vararg parts: Pair<String, Double>) =
        ComponentSnapshot(symbol, "2026-12-01", parts.map { FundComponent(it.first, it.first, it.second) })

    @Test fun overlapPairsShareTheSmallerWeight() {
        val components = mapOf(
            "0050" to snapshot("0050", "2330" to 50.0, "2317" to 5.0, "2454" to 4.0),
            "0056" to snapshot("0056", "2317" to 3.0, "2454" to 6.0, "2303" to 2.0),
            "00878" to snapshot("00878", "2412" to 4.0),
        )
        val pairs = ExposureLogic.pairs(listOf(holding("0056"), holding("0050"), holding("00878"), holding("0050")), components)
        assertEquals(3, pairs.size)
        assertEquals(ExposureLogic.OverlapPair("0050", "0056", 2, 7.0), pairs[0])
        assertTrue(pairs.drop(1).all { it.count == 0 })
        assertEquals(emptyList(), ExposureLogic.pairs(listOf(holding("0050")), components))
    }

    @Test fun exposureWords() {
        val p = Portfolio(holdings = listOf(holding("0050"), holding("0056"), holding("2330"), holding("00679B")),
            components = mapOf("0050" to snapshot("0050", "2330" to 50.0)))
        assertEquals(listOf("0056"), ExposureLogic.toFetch(p, isETF) { it.endsWith("B") }, "Saved, stocks and bond funds left out")
        assertEquals("取得 2 檔持有 ETF 的成分股", ExposureLogic.loadTitle(false, 2))
        assertEquals("取得中…", ExposureLogic.loadTitle(true, 2))
        assertEquals("已取得・資料日 2026-12-01", ExposureLogic.status(snapshot("0050", "2330" to 1.0), false, null, true, false))
        assertEquals("債券型，沒有股票成分", ExposureLogic.status(null, true, null, true, false))
        assertEquals("可從投信官網取得", ExposureLogic.status(null, false, null, true, false))
        assertEquals("用富果金鑰取得", ExposureLogic.status(null, false, null, false, true))
        assertEquals("需要富果金鑰", ExposureLogic.status(null, false, null, false, false))
        assertEquals(listOf("0056" to 2.0, "0050" to 1.0), ExposureLogic.slices(listOf(holding("0050"), holding("0056"), holding("0056"))) { 1.0 })
        assertEquals("12.5%", ExposureLogic.share(0.125))
        assertEquals(2, ExposureLogic.INDUSTRY_TAB)
        assertEquals("產業分布", ExposureLogic.tabs[ExposureLogic.INDUSTRY_TAB])
    }
}
