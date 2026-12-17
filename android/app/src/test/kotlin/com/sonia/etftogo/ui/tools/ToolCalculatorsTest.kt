package com.sonia.etftogo.ui.tools

import com.sonia.etftogo.core.analytics.FeeSavings
import com.sonia.etftogo.core.importing.LegacyPlan
import com.sonia.etftogo.core.models.ComboItem
import com.sonia.etftogo.core.models.ComboScenario
import com.sonia.etftogo.core.models.ComboSettings
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.PricePoint
import com.sonia.etftogo.core.models.Projection
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.support.money
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The 試算 tools' rules and words, as the iPhone's (`ToolsView.swift`, `PlanView.swift`, `ComboViews.swift`; Tests/FinalFixTests, FinalReviewFixTests). */
class ToolCalculatorsTest {
    private fun holding(symbol: String, shares: Double = 1000.0, unitCost: Double = 50.0) =
        Holding(symbol = symbol, name = symbol, shares = shares, unitCost = unitCost, broker = "", strategy = Strategy.entries.first())

    // MARK: 三檔比較 (iPhone FinalFixTests re-review N3)

    @Test fun comparisonDefaultsPickedNeedsTwoOwnCodes() {
        assertFalse(ComparisonDefaults.picked(null))
        assertFalse(ComparisonDefaults.picked(listOf("0050")))
        assertTrue(ComparisonDefaults.symbols(listOf("0050")).size >= 2, "The screen still pads to two")
        assertFalse(ComparisonDefaults.picked(listOf("0050", "0050")))
        assertTrue(ComparisonDefaults.picked(listOf("0050", "00878")))
    }

    @Test fun comparisonSymbolsPadAndPick() {
        assertEquals(listOf("0050", "00878", "00919"), ComparisonDefaults.symbols(null))
        assertEquals(listOf("0056", "0050", "00878"), ComparisonDefaults.symbols(listOf("0056")))
        assertEquals(listOf("006208", "0056"), ComparisonDefaults.symbols(listOf("006208", "0056")))
        assertEquals(listOf(0 to 1), ComparisonDefaults.pairs(2))
        assertEquals(listOf(0 to 1, 0 to 2, 1 to 2), ComparisonDefaults.pairs(3))
        assertEquals(listOf("0050", "00919"), ComparisonDefaults.set(listOf("0050", "00878"), 1, "00919"))
        assertEquals(listOf("0050", "00878", "00919"), ComparisonDefaults.set(listOf("0050", "00878"), 2, "00919"))
        assertEquals(listOf("0050"), ComparisonDefaults.set(listOf("0050", "00878"), 1, "0050"), "A duplicate keeps the first")
        assertEquals("取得 0050、00878 的一年績效資料", ComparisonDefaults.loadTitle(false, listOf("0050", "00878")))
        assertEquals("取得中…", ComparisonDefaults.loadTitle(true, listOf("0050")))
    }

    @Test fun yearStatsNeedAWholeYearAndTwentyDays() {
        val now = ZonedDateTime.of(2026, 12, 12, 10, 0, 0, 0, ZoneId.of("Asia/Taipei"))
        val start = LocalDate.of(2025, 12, 1)
        val points = (0 until 370).map { PricePoint(start.plusDays(it.toLong()).toString(), 100.0 + it * 0.1) }
        val history = PriceHistory("0050", true, points, "2026-12-12", "test")
        val portfolio = Portfolio(histories = mapOf("0050" to history))
        val stats = assertNotNull(YearStats.of(portfolio, "0050", now))
        assertTrue(stats.change > 0)
        assertNull(YearStats.of(portfolio, "0056", now), "No history")
        val short = Portfolio(histories = mapOf("0050" to history.copy(points = points.drop(30))))
        assertNull(YearStats.of(short, "0050", now), "The record starts after a year ago")
    }

    @Test fun comparisonCells() {
        assertEquals("—", ComparisonCells.price(null))
        assertEquals("未收錄", ComparisonCells.fee(null))
        assertEquals("0.43%", ComparisonCells.fee(0.43))
        assertEquals("12.5%", ComparisonCells.volatility(YearStats.Value(0.1, 0.125), 30.0), "The saved history first")
        assertEquals("30%", ComparisonCells.volatility(YearStats.Value(0.1, null), 30.0), "Then the 圖鑑 figure, already in %")
        assertEquals("—", ComparisonCells.volatility(null, null))
        assertEquals("5.2%", ComparisonCells.yieldText(null, 5.2))
        assertEquals("▲ 10.00%", ComparisonCells.change(YearStats.Value(0.1, null)))
        assertEquals("—", ComparisonCells.change(null))
    }

    @Test fun feeSavingsLogKeepsTheEstimateAsBase64() {
        val settings = MemoryKeyValueStore()
        val now = Instant.parse("2026-12-12T02:00:00Z")
        val quote = { s: String -> Quote(s, 100.0, date = "2026-12-11", fetchedAt = now, currency = "TWD") }
        val p = Portfolio(holdings = listOf(holding("0050")), comparison = listOf("0050", "0056"))
        FeeSavingsLog.record(p, quote, mapOf("0050" to 0.2, "0056" to 0.7), settings, now)
        val saved = FeeSavings.decode(Base64.getDecoder().decode(settings.getString(FeeSavings.key)!!))
        assertEquals(1, saved.size)
        assertEquals("0050", saved[0].symbol, "Held the lower-fee one")
        assertEquals("0056", saved[0].against)
        assertEquals(500, saved[0].amount, "100,000 held × 0.5 points saved a year")
        val unpicked = MemoryKeyValueStore()
        FeeSavingsLog.record(p.copy(comparison = listOf("0056")), quote, mapOf("0050" to 0.2, "0056" to 0.7), unpicked, now)
        assertNull(unpicked.getString(FeeSavings.key), "Padded defaults do not count")
    }

    // MARK: 定期定額試算

    @Test fun calculatorFigures() {
        val r = CalculatorLogic.compute("100000", "5,000", "10", "4")
        assertTrue(r.valid)
        assertEquals(100000.0 + 5000.0 * 120, r.principal)
        assertEquals(Projection.value(100000.0, 5000.0, 10, 4.0), r.total)
        assertFalse(CalculatorLogic.compute("100000", "5000", "41", "4").valid, "40 years at most")
        assertFalse(CalculatorLogic.compute("-1", "5000", "10", "4").valid)
        assertFalse(CalculatorLogic.compute("100000", "5000", "10", "50").valid)
        assertTrue(CalculatorLogic.compute("100000", "5000", "10", "-20").valid, "A negative return is a scenario too")
        assertEquals("固定每月投入，試算累積成果", CalculatorLogic.subtitle(null, null))
        assertEquals("只試算 0056 元大高股息", CalculatorLogic.subtitle("0056", "元大高股息"))
    }

    @Test fun calculatorSingleFundRate() {
        assertEquals("5.12" to "報酬率先帶入 0056 近一年殖利率 5.12%（只算配息、不含價格漲跌），可自行調整。", CalculatorLogic.singleRate("0056", 5.1234))
        assertEquals("4" to "0056 還沒有一整年的配息紀錄，報酬率先用 4%，可自行調整。", CalculatorLogic.singleRate("0056", null))
        assertEquals("4", CalculatorLogic.singleRate("0056", 31.0).first, "An implausible yield is not used")
        assertEquals("5,12", CalculatorLogic.singleRate("0056", 5.1234, ',').first, "The field's number in the region's decimal mark")
    }

    @Test fun calculatorSavesAPlanKeepingTheDistributionAssumptions() {
        val saved = LegacyPlan(1.0, 1.0, 5, 0.05, 0.06, 12, 0.0, 0.1)
        val plan = assertNotNull(CalculatorLogic.plan(saved, "200000", "6000", "15", "5"))
        assertEquals(LegacyPlan(200000.0, 6000.0, 15, 0.05, 0.06, 12, 0.0, 0.1), plan)
        assertEquals(0.04, assertNotNull(CalculatorLogic.plan(null, "0", "5000", "10", "6")).distributionRate)
        assertNull(CalculatorLogic.plan(null, "0", "5000", "10", "x"), "The return must be a number")
        assertNull(CalculatorLogic.plan(null, "0", "5000", "51", "6"))
    }

    @Test fun calculatorGain() {
        assertEquals("▲ ${money(1000.0)} (+10.00%)", CalculatorLogic.gainText(1000.0, 10000.0))
        assertEquals("▼ 500", CalculatorLogic.gainText(-500.0, 0.0), "No cost to compare with: direction and amount")
    }

    // MARK: 領息目標試算

    @Test fun goalFigures() {
        val f = GoalLogic.figures(GoalLogic.Saved(target = 10000.0, assumedYield = 5.0, capital = 1_200_000.0))
        assertEquals(5000.0, f.monthly)
        assertEquals(60000.0, f.yearly)
        assertEquals(0.5, f.rate)
        assertEquals(2_400_000.0 - 1_200_000.0, f.gap)
        assertEquals("50%", GoalLogic.rateText(f.rate))
        assertEquals("999%", GoalLogic.rateText(20.0), "Capped at 999%")
        assertEquals("再投入 1,200,000 元，預期每月領息可達 10,000 元", GoalLogic.gapText(f.gap, 10000.0))
        assertEquals("目前資金已可達成每月 10,000 元的目標", GoalLogic.gapText(0.0, 10000.0))
        assertEquals(GoalLogic.Saved(10000.0, 5.0, -1.0), GoalLogic.read(MemoryKeyValueStore()), "The iPhone's @AppStorage defaults")
    }

    @Test fun goalApplyKeepsWhatIsInRange() {
        val s = GoalLogic.Saved(10000.0, 5.0, 0.0)
        val (next, ok) = GoalLogic.apply(s, "20,000", "abc", "6")
        assertTrue(ok)
        assertEquals(GoalLogic.Saved(20000.0, 6.0, 0.0), next)
        val (kept, bad) = GoalLogic.apply(s, "2e10", "100", "31")
        assertFalse(bad)
        assertEquals(GoalLogic.Saved(10000.0, 5.0, 100.0), kept, "Over 1e9 and a 31% yield are not taken")
        assertEquals("—", GoalLogic.progressText(1200.0, 0.0))
        assertEquals("1%", GoalLogic.progressText(1200.0, 10000.0))
    }

    @Test fun goalCountsPaidDividendsOfTwelveMonths() {
        val now = ZonedDateTime.of(2026, 12, 12, 12, 0, 0, 0, ZoneId.of("Asia/Taipei"))
        fun d(daysAgo: Long, amount: Double, status: DividendStatus = DividendStatus.PAID) =
            Dividend(symbol = "0056", date = now.minusDays(daysAgo).toInstant(), amount = amount, status = status)
        val list = listOf(d(10, 100.0), d(300, 200.0), d(400, 999.0), d(5, 50.0, DividendStatus.ANNOUNCED), d(-3, 70.0))
        assertEquals(300.0, GoalLogic.lastYearPaid(list, now))
    }

    // MARK: 股息複利試算

    @Test fun planOpensWithTheSavedPlanOrOnboardingsAmount() {
        assertEquals(PlanLogic.defaultPlan, PlanLogic.opening(null, null))
        assertEquals(8000.0, PlanLogic.opening(null, 8000).monthly)
        val saved = PlanLogic.defaultPlan.copy(years = 7)
        assertEquals(saved, PlanLogic.opening(saved, 8000))
        assertEquals(PlanLogic.Fields("300000", "10000", "20", "6", "4", "0", true), PlanLogic.fields(PlanLogic.defaultPlan, '.'))
        val german = PlanLogic.fields(PlanLogic.defaultPlan.copy(totalReturn = 0.045), ',')
        assertEquals("4,5", german.returnPercent)
        assertEquals(0.045, PlanLogic.plan(PlanLogic.defaultPlan, german, 4, ',').getOrThrow().totalReturn, 1e-12, "Not 45%")
    }

    @Test fun planRunValidates() {
        val f = PlanLogic.Fields("300,000", "10000", "20", "-5", "4", "0", false)
        val plan = PlanLogic.plan(PlanLogic.defaultPlan, f, 12).getOrThrow()
        assertEquals(-0.05, plan.totalReturn, 1e-12)
        assertEquals(12, plan.frequency)
        assertEquals(0.0, plan.reinvest)
        val failed = PlanLogic.plan(PlanLogic.defaultPlan, f.copy(years = "51"), 4)
        assertEquals("備份格式不支援或資料不完整；現有資料未變更。", (failed.exceptionOrNull() as com.sonia.etftogo.core.support.AppDataError).text,
            "The iPhone shows the validation error's own words")
        val rows = assertNotNull(PlanLogic.rows(plan))
        assertEquals(21, rows.size)
        assertTrue(PlanLogic.reinvestNote(plan, rows.last()).startsWith("股息不再投入，期末累計保留現金 "))
        assertEquals("股息全部再投入。", PlanLogic.reinvestNote(PlanLogic.defaultPlan, rows.last()))
    }

    // MARK: 組合試算 (iPhone FinalReviewFixTests)

    @Test fun comboGate() {
        for (scenario in ComboScenario.entries) {
            assertEquals(scenario, ComboGate.opening(scenario, member = false, fromSettings = true), "$scenario picked in 試算設定")
            assertEquals(ComboScenario.BASE, ComboGate.opening(scenario, member = false, fromSettings = false), "Opened any other way a non-member starts on 基準")
            assertEquals(scenario, ComboGate.opening(scenario, member = true, fromSettings = true))
            assertEquals(scenario, ComboGate.opening(scenario, member = true, fromSettings = false))
            assertEquals(scenario != ComboScenario.BASE, ComboGate.crowned(scenario, member = false), "$scenario")
            assertFalse(ComboGate.crowned(scenario, member = true), "A member sees no crown")
        }
        assertEquals(ComboScenario.BASE, ComboGate.preselected(ComboScenario.CONSERVATIVE, member = false))
        assertEquals(ComboScenario.CONSERVATIVE, ComboGate.preselected(ComboScenario.CONSERVATIVE, member = true))
        assertEquals(ComboScenario.OPTIMISTIC, ComboGate.preselected(ComboScenario.OPTIMISTIC, member = true))
        assertEquals(ComboScenario.BASE, ComboGate.preselected(ComboScenario.STRESS, member = true), "壓力測試 is not one of the three offered there")
        assertEquals("怪獸會員專屬", ComboGate.MEMBER_ONLY)
    }

    @Test fun comboLinesFromHoldingsOrTheSimulation() {
        val isETF = { s: String -> s.startsWith("00") }
        val holdings = listOf(holding("0050", 10.0, 100.0), holding("0056", 100.0, 30.0), holding("2330", 1.0, 600.0), holding("0050", 5.0, 100.0))
        val lines = ComboLogic.lines(ComboSettings(), holdings, isETF) { null }
        assertEquals(listOf("0056" to 3000.0, "0050" to 1500.0), lines.map { it.symbol to it.amount }, "ETFs only, added up, largest first")
        assertEquals(listOf("0050"), ComboLogic.lines(ComboSettings(excluded = listOf("0056")), holdings, isETF) { null }.map { it.symbol })
        val sim = ComboSettings(source = 1, simulated = listOf(ComboItem("00878", 1000.0), ComboItem("2330", 5.0)))
        assertEquals(listOf("00878"), ComboLogic.lines(sim, holdings, isETF) { null }.map { it.symbol })
        assertEquals(4500.0, ComboLogic.start(lines))
        val now = Instant.parse("2026-12-12T00:00:00Z")
        val copied = ComboLogic.withSimulation(ComboSettings(), lines, now)
        assertEquals(1, copied.source)
        assertEquals(now, copied.snapshotAt)
        assertEquals(listOf(ComboItem("0056", 3000.0), ComboItem("0050", 1500.0)), copied.simulated)
        assertEquals(sim, ComboLogic.withSimulation(sim, lines, now), "Already simulated: unchanged")
    }

    @Test fun comboDefaultYieldWeighsByAmount() {
        val lines = ComboLogic.lines(ComboSettings(source = 1, simulated = listOf(ComboItem("0050", 1000.0), ComboItem("0056", 3000.0))), emptyList(), { true }) { null }
        val y = ComboLogic.defaultYield(lines, { 100.0 }, { if (it == "0050") 2.0 else 6.0 })
        assertEquals(5.0, y)
        assertEquals(4.0, ComboLogic.defaultYield(lines, { null }, { 1.0 }), "No price: 4%")
    }

    @Test fun comboSettingsRun() {
        val c = ComboSettings()
        val next = ComboLogic.run(c, "12,000", "6", "", true, 10, true, true, ComboScenario.OPTIMISTIC).getOrThrow()
        assertEquals(12000.0, next.monthly)
        assertEquals(6.0, next.etfReturn)
        assertEquals(0.0, next.stockPercent)
        assertTrue(next.startOfMonth && next.buyFee)
        assertEquals(10, next.years)
        assertEquals(ComboScenario.OPTIMISTIC, next.scenario)
        assertEquals("每月投資金額請填 0 以上的金額。", ComboLogic.run(c, "-1", "6", "", false, 5, true, false, ComboScenario.BASE).exceptionOrNull()?.message)
        assertEquals("年總報酬請填 −50% 到 50% 之間。", ComboLogic.run(c, "1000", "50", "", false, 5, true, false, ComboScenario.BASE).exceptionOrNull()?.message)
        assertEquals("現金殖利率請填 0–30%。", ComboLogic.run(c, "1000", "5", "30", false, 5, false, false, ComboScenario.BASE).exceptionOrNull()?.message)
        assertEquals(4.5, ComboLogic.run(c, "1000", "5", "4.5", false, 5, false, false, ComboScenario.BASE).getOrThrow().etfYield)
    }

    @Test fun comboItemSheetChecks() {
        val name = { s: String -> if (s == "0050") "元大台灣50" else if (s == "2330") "台積電" else s }
        val isETF = { s: String -> s.startsWith("00") }
        val c = ComboSettings(source = 1)
        assertEquals("找不到這個代號，請確認。", ComboLogic.saveItem(c, null, "9999", "1000", name, isETF).exceptionOrNull()?.message)
        assertEquals("這不是 ETF，試算只收 ETF。", ComboLogic.saveItem(c, null, "2330", "1000", name, isETF).exceptionOrNull()?.message)
        assertEquals("請填寫大於 0 的試算金額。", ComboLogic.saveItem(c, null, "0050", "0", name, isETF).exceptionOrNull()?.message)
        val added = ComboLogic.saveItem(c, null, " 0050 ", "1,000", name, isETF).getOrThrow()
        assertEquals(listOf(ComboItem("0050", 1000.0)), added.simulated)
        val changed = ComboLogic.saveItem(added, ComboItem("0050", 1000.0), "", "2500", name, isETF).getOrThrow()
        assertEquals(listOf(ComboItem("0050", 2500.0)), changed.simulated)
        assertEquals(emptyList(), ComboLogic.remove(changed, "0050").simulated)
        assertEquals(listOf("0050"), ComboLogic.remove(ComboSettings(source = 0), "0050").excluded)
    }

    @Test fun comboWords() {
        val c = ComboSettings(etfReturn = 5.0)
        assertEquals("-2%", ComboLogic.scenarioLabel(c, ComboScenario.CONSERVATIVE))
        assertEquals("8%", ComboLogic.scenarioLabel(c, ComboScenario.OPTIMISTIC))
        assertEquals("第 1 年 −30%", ComboLogic.scenarioLabel(c, ComboScenario.STRESS))
        assertEquals("壓力測試・第 1 年 −30%，之後 5%", ComboLogic.heading(c, ComboScenario.STRESS))
        assertEquals("基準情境・假設年總報酬 5%", ComboLogic.heading(c, ComboScenario.BASE))
        assertEquals("逐月複利，月底投入，全數投入 ETF", ComboLogic.bullets(c)[0])
        assertEquals("本例未計手續費、證交稅與股利所得稅", ComboLogic.bullets(c)[2])
        assertEquals(listOf("conservative", "base", "optimistic", "stress"), ComboScenario.entries.map(ComboLogic::caseName))
        assertEquals(3.0, ComboLogic.swiftRound(2.5))
        assertEquals(-3.0, ComboLogic.swiftRound(-2.5))
    }
}
