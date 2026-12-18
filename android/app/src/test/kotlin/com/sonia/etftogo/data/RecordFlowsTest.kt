package com.sonia.etftogo.data

import com.sonia.etftogo.core.analytics.FeeRate
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.checkedIn
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.core.game.levelUpDue
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iPhone `PortfolioStore` reward flows (App/Models.swift, Harvest.swift, QuickDCADraft.swift), on a temp folder. */
class RecordFlowsTest {
    private val dir: File = Files.createTempDirectory("flows").toFile()
    private var now = Instant.parse("2026-12-11T04:00:00Z")
    private val settings = MemoryKeyValueStore()
    private val closes = MarketCloses("""{"closeDate":{"twse":"2026-12-10"},"close":{"0050":[200.0,1.0,199,201,198,1000000,0]}}""".toByteArray())
    private fun data() = AppData(dir, settings, { closes }) { now }
    private val dec = Instant.parse("2026-12-05T02:00:00Z")

    @Test
    fun aBuyCreatesTheHoldingThenAddsToItAtTheAverageCost() {
        val app = data()
        assertNull(app.applyTrade(TradeAction.BUY, "0050", dec, 10.0, 2000.0, "國泰"))
        assertNull(app.applyTrade(TradeAction.BUY, "0050", dec, 10.0, 2200.0, "國泰"))
        val h = app.portfolio.value.holdings.single()
        assertEquals(20.0, h.shares)
        assertEquals(210.0, h.unitCost, 1e-9)
        assertEquals("元大台灣50", h.name)
        assertEquals(2, app.portfolio.value.trades!!.size)
    }

    @Test
    fun aSellRecordsTheResultAndRemovesTheHoldingAtZero() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", dec, 10.0, 2000.0, "")
        assertEquals("賣出股數超過持有（10 股）。", app.applyTrade(TradeAction.SELL, "0050", dec, 11.0, 2400.0, ""))
        assertNull(app.applyTrade(TradeAction.SELL, "0050", dec, 10.0, 2500.0, ""))
        assertTrue(app.portfolio.value.holdings.isEmpty())
        assertEquals(500.0, app.portfolio.value.trades!!.last().realized)
    }

    @Test
    fun anUnknownCodeCannotBeBoughtWithoutAName() {
        assertEquals("清單沒有這檔，請先用「新增持有」填寫名稱。", data().applyTrade(TradeAction.BUY, "009999", dec, 1.0, 10.0, ""))
    }

    @Test
    fun removingABuyWithRestoreUndoesItAndReplaceKeepsTheIdAndPlace() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", dec, 10.0, 2000.0, "")
        app.applyTrade(TradeAction.BUY, "0050", dec, 5.0, 1000.0, "")
        val first = app.portfolio.value.trades!!.first()
        assertNull(app.replaceTrade(first, TradeAction.BUY, "0050", dec, 20.0, 4000.0, ""))
        val trades = app.portfolio.value.trades!!
        assertEquals(first.id, trades.first().id)
        assertEquals(20.0, trades.first().shares)
        assertEquals(25.0, app.portfolio.value.holdings.single().shares)
        assertNull(app.removeTrade(trades.last(), restoreHolding = true))
        assertEquals(20.0, app.portfolio.value.holdings.single().shares)
        assertEquals(1, app.portfolio.value.trades!!.size)
        assertEquals("只有買進與賣出可以編輯。", app.replaceTrade(trades.first().copy(action = TradeAction.ADJUST), TradeAction.BUY, "0050", dec, 1.0, 1.0, ""))
    }

    /** iPhone `replaceTrade`: editing the only 買進 keeps the holding (id, name, 策略, account) so its 配息 stay on it. */
    @Test
    fun editingTheOnlyBuyKeepsTheHoldingAndItsDividends() {
        val app = data()
        app.update { it.copy(holdings = listOf(Holding(symbol = "2330", name = "台積電", shares = 10.0, unitCost = 500.0, broker = "國泰",
            strategy = Strategy.RISK, sourceAccount = "主帳戶", purchaseDate = Instant.parse("2026-01-05T02:00:00Z")))) }
        val holding = app.portfolio.value.holdings.single()
        app.update { it.copy(trades = listOf(com.sonia.etftogo.core.models.Trade.amount(Instant.parse("2026-01-05T02:00:00Z"), TradeAction.BUY,
            "2330", "台積電", 10.0, 5000.0, "國泰", null))) }
        app.update { it.copy(dividends = listOf(Dividend(symbol = "2330", date = dec, amount = 40.0, status = DividendStatus.PAID, holdingID = holding.id))) }
        val buy = app.portfolio.value.trades!!.single()
        // 2330 is not on the bundled ETF list: the edit takes the name from the holding it replaces.
        assertNull(app.replaceTrade(buy, TradeAction.BUY, "2330", Instant.parse("2026-01-06T02:00:00Z"), 12.0, 6000.0, "國泰"))
        val edited = app.portfolio.value.holdings.single()
        assertEquals(holding.id, edited.id)
        assertEquals("台積電", edited.name)
        assertEquals(Strategy.RISK, edited.strategy)
        assertEquals("主帳戶", edited.sourceAccount)
        assertEquals(12.0, edited.shares)
        assertEquals(Instant.parse("2026-01-06T02:00:00Z"), edited.purchaseDate, "the purchase date was the buy's: it follows the edit")
        // A purchase date of its own (not the buy's day) stays.
        app.update { p -> p.copy(holdings = p.holdings.map { it.copy(purchaseDate = Instant.parse("2025-12-20T02:00:00Z")) }) }
        assertNull(app.replaceTrade(app.portfolio.value.trades!!.single(), TradeAction.BUY, "2330", Instant.parse("2026-01-07T02:00:00Z"), 12.0, 6000.0, "國泰"))
        assertEquals(Instant.parse("2025-12-20T02:00:00Z"), app.portfolio.value.holdings.single().purchaseDate)
        assertEquals(holding.id, app.portfolio.value.holdings.single().id)
    }

    /** Undoing (or re-pricing) a 買進 a later 賣出 followed would leave the average cost wrong: refused, the way out said. */
    @Test
    fun aBuyALaterSellFollowedIsNotUndoneOnTheHolding() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-01-05T02:00:00Z"), 1000.0, 100_000.0, "國泰")
        app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-02-05T02:00:00Z"), 1000.0, 120_000.0, "國泰")
        app.applyTrade(TradeAction.SELL, "0050", Instant.parse("2026-03-05T02:00:00Z"), 500.0, 70_000.0, "國泰")
        val before = app.portfolio.value.holdings.single()
        val second = app.portfolio.value.trades!!.first { it.total == 120_000.0 }
        assertEquals(laterSellUndo, app.removeTrade(second, restoreHolding = true))
        assertEquals(laterSellEdit, app.replaceTrade(second, TradeAction.BUY, "0050", second.date, 1000.0, 121_000.0, "國泰"))
        assertEquals(before, app.portfolio.value.holdings.single(), "the holding is left as it was")
        // Only the date: nothing about the cost changes, so it is allowed.
        assertNull(app.replaceTrade(second, TradeAction.BUY, "0050", Instant.parse("2026-02-06T02:00:00Z"), 1000.0, 120_000.0, "國泰"))
        assertEquals(1500.0, app.portfolio.value.holdings.single().shares)
        // 「只刪除紀錄」 (the holding left alone) always works.
        assertNull(app.removeTrade(app.portfolio.value.trades!!.first { it.total == 120_000.0 }))
        assertEquals(2, app.portfolio.value.trades!!.size)
    }

    /** A sell that left fewer shares than the 買進 itself: a date-only edit still goes through, the holding untouched. */
    @Test
    fun aBuysDateCanBeFixedAfterASellLeftFewerSharesThanItBought() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-01-05T02:00:00Z"), 1000.0, 100_000.0, "國泰")
        app.applyTrade(TradeAction.SELL, "0050", Instant.parse("2026-03-05T02:00:00Z"), 600.0, 70_000.0, "國泰")
        val before = app.portfolio.value.holdings.single()
        val buy = app.portfolio.value.trades!!.first { it.action == TradeAction.BUY }
        val moved = Instant.parse("2026-01-06T02:00:00Z")
        assertNull(app.replaceTrade(buy, TradeAction.BUY, "0050", moved, 1000.0, 100_000.0, "國泰"))
        assertEquals(before, app.portfolio.value.holdings.single(), "the holding is left as it was")
        val edited = app.portfolio.value.trades!!.first { it.id == buy.id }
        assertEquals(moved, edited.date)
        assertEquals(2, app.portfolio.value.trades!!.size)
    }

    @Test
    fun undoingAFullSellBringsTheHoldingBackUnderItsOldId() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", dec, 10.0, 2000.0, "")
        val id = app.portfolio.value.holdings.single().id
        app.update { it.copy(dividends = listOf(Dividend(symbol = "0050", date = dec, amount = 30.0, status = DividendStatus.PAID, holdingID = id))) }
        app.applyTrade(TradeAction.SELL, "0050", dec, 10.0, 2500.0, "")
        assertTrue(app.portfolio.value.holdings.isEmpty())
        assertNull(app.removeTrade(app.portfolio.value.trades!!.last(), restoreHolding = true))
        assertEquals(id, app.portfolio.value.holdings.single().id)
    }

    @Test
    fun quickDCAStartsFromOnboardingAndTheLastCloseThenSavesABuyAndThePreset() {
        settings.putString(AppSettings.Keys.symbol, "0050")
        settings.putString(AppSettings.Keys.monthly, "5000")
        val app = data()
        val draft = app.quickDCADraft()
        assertEquals("0050", draft.symbol)
        assertEquals(5000L, draft.amount)
        assertEquals(24L, draft.shares, "25 shares at 200 are the whole 5,000, with nothing left for the fee")
        assertEquals(4820L, draft.debit, "4,800 and the list price's 20 minimum fee")
        assertEquals("以 12/10 收盤價估算，可改成實際成交股數", draft.closeNote)
        assertNull(app.logQuickDCA(draft.copy(broker = " 國泰 ", debit = 4801)))
        val p = app.portfolio.value
        assertEquals(YearMonth(2026, 12) in p.game!!.dcaMonths, true)
        assertEquals("國泰", p.quickDCA!!.broker)
        assertEquals(5000L, p.quickDCA!!.amount, "The budget stays next time's amount")
        val buy = p.trades!!.last()
        assertEquals(4801.0, buy.amount, "The buy costs the debit typed from the statement, not the budget")
        assertEquals(24.0, buy.shares)
        assertTrue(p.game!!.xp > 0)
        assertEquals("找不到這檔 ETF", app.logQuickDCA(draft.copy(symbol = "009999")))
        assertEquals("請填寫股數與成交金額。", app.logQuickDCA(draft.copy(debit = null)))
        assertEquals("請填寫股數與成交金額。", app.logQuickDCA(draft.copy(debit = 0)))
    }

    @Test
    fun quickDCAEstimatesWithThePersonsBrokerFee() {
        settings.putString(AppSettings.Keys.symbol, "0050")
        settings.putString(AppSettings.Keys.monthly, "5000")
        // Their own default discount: 2.8 折, at least 1.
        SellCosts.save(mapOf("" to FeeRate(2.8, 1.0)), settings)
        val draft = data().quickDCADraft()
        assertEquals(24L, draft.shares)
        assertEquals(4801L, draft.debit, "4,800 and the discounted fee (1)")
    }

    @Test
    fun backfillMarksAPastGapWithoutExperience() {
        val app = data()
        app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-09-05T02:00:00Z"), 1.0, 200.0, "")
        app.applyTrade(TradeAction.BUY, "0050", Instant.parse("2026-11-05T02:00:00Z"), 1.0, 200.0, "")
        val report = app.dcaStreak()
        assertEquals(YearMonth(2026, 10), report.backfillCandidate)
        val xp = app.portfolio.value.game?.xp ?: 0
        assertNull(app.markDCABackfill(YearMonth(2026, 10)))
        assertEquals(setOf(YearMonth(2026, 10)), app.portfolio.value.game!!.dcaBackfills)
        assertEquals(xp, app.portfolio.value.game!!.xp)
        assertEquals(3, app.dcaStreak().currentStreak)
    }

    @Test
    fun launchMigratesAndChecksInOnceADay() {
        val app = data()
        app.launch()
        val game = app.portfolio.value.game!!
        assertTrue(game.checkedIn(gameDay(now)))
        val saved = File(dir, "ETFToGo/portfolio.json").readText()
        assertNull(app.checkIn())
        assertEquals(saved, File(dir, "ETFToGo/portfolio.json").readText())
    }

    @Test
    fun levelUpIsAcceptedOnce() {
        val app = data()
        app.updateGame { it.copy(xp = 5000, coins = 5000) }
        val due = app.portfolio.value.game!!.levelUpDue
        assertNotNull(due)
        assertNull(app.acceptLevelUp(due))
        assertNull(app.portfolio.value.game!!.levelUpDue)
        assertEquals(5000, app.portfolio.value.game!!.celebratedCoins)
    }

    @Test
    fun aPaidDividendEarnsOnceAndASummerOneUnlocksTheHarvestSkin() {
        val app = data()
        app.saveHolding(Holding(symbol = "0056", name = "元大高股息", shares = 1000.0, unitCost = 30.0, broker = "", strategy = Strategy.INCOME))
        val announced = Dividend(symbol = "0056", date = dec, amount = 800.0, status = DividendStatus.ANNOUNCED)
        assertNull(app.saveDividend(announced))
        assertEquals(0, app.pendingReward.value)
        assertNull(app.markPaid(announced))
        assertEquals(20, app.pendingReward.value)
        assertNull(app.markPaid(announced))
        assertEquals(20, app.pendingReward.value)
        app.clearPendingReward()
        assertFalse(Achievements.exDividendSkinID in (app.portfolio.value.game ?: GameState()).unlocked)
        assertNull(app.recordDividend(Dividend(symbol = "0056", date = Instant.parse("2026-08-15T02:00:00Z"), amount = 500.0, status = DividendStatus.PAID)))
        assertTrue(Achievements.exDividendSkinID in app.portfolio.value.game!!.unlocked)
        assertEquals("請填寫代號、股數與每股配息；扣繳後的入帳金額必須大於 0。", app.saveDividend(announced.copy(amount = 0.0)))
    }

    @Test
    fun confirmPaidMovesAFutureDateToToday() {
        val app = data()
        val later = Dividend(symbol = "0056", date = Instant.parse("2027-01-20T02:00:00Z"), amount = 100.0, status = DividendStatus.ANNOUNCED)
        app.saveDividend(later)
        assertNull(app.confirmPaid(later, java.time.ZoneId.of("Asia/Taipei")))
        val saved = app.portfolio.value.dividends.single()
        assertEquals(DividendStatus.PAID, saved.status)
        assertEquals("證券帳務", saved.source)
        assertEquals(Instant.parse("2026-12-10T16:00:00Z"), saved.date)
    }
}
