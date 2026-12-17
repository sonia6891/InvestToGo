package com.sonia.etftogo.records

import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.DCAReminderInputs
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.QuickDCAPreset
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.reminders.DCAReminders
import com.sonia.etftogo.reminders.DividendReminders
import com.sonia.etftogo.reminders.ExDividendEvent
import com.sonia.etftogo.reminders.ExDividendReminders
import com.sonia.etftogo.reminders.PlannedNote
import com.sonia.etftogo.reminders.ReminderPrivacy
import com.sonia.etftogo.reminders.ReminderQueue
import com.sonia.etftogo.ui.records.AppNotice
import com.sonia.etftogo.ui.records.ReminderCenterText
import com.sonia.etftogo.ui.records.TradeLog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 交易紀錄, 提醒中心 and 通知中心: ports of iPhone Tests/DCARemindersTests, ExDividendRemindersTests,
 * DividendReminderResyncTests and ShellHelpersTests (notices), plus TradesView's words.
 */
class RecordsBatchOneTest {
    private val taipei = ZoneId.of("Asia/Taipei")
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = LocalDate.of(y, m, d).atTime(h, 0).atZone(taipei).toInstant()
    private fun holding(symbol: String = "0050") = Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)

    // MARK: 交易紀錄

    @Test fun tradesTitleAndFilters() {
        assertEquals("交易紀錄", TradeLog.title(null))
        assertEquals("2026 年 12 月交易", TradeLog.title(YearMonth(2026, 12)))
        val a = Trade.amount(at(2026, 12, 3), TradeAction.BUY, "0050", "元大台灣50", 10.0, 2000.0, "國泰")
        val b = Trade.amount(at(2026, 11, 3), TradeAction.SELL, "0056", "高股息", 5.0, 200.0, "")
        val c = Trade.of(TradeAction.ADJUST, holding("00878"), at(2026, 12, 9))
        val all = listOf(a, b, c)
        assertEquals(listOf(c, a), TradeLog.inMonth(all, YearMonth(2026, 12)).let { TradeLog.filtered(it, "", "", "") }, "This month, newest first")
        assertEquals(listOf(a), TradeLog.filtered(all, "", "買進", ""))
        assertEquals(listOf(a), TradeLog.filtered(all, "", "", "國泰"))
        assertEquals(listOf("國泰"), TradeLog.brokers(all), "Empty brokers are not offered")
        assertEquals(listOf("買進", "賣出", "調整", "移除", "匯入"), TradeLog.actions)
        assertEquals("這個月沒有交易紀錄", TradeLog.emptyTitle(YearMonth(2026, 12)))
    }

    @Test fun tradeDeleteNotesAndForm() {
        val buy = Trade.amount(at(2026, 12, 3), TradeAction.BUY, "0050", "x", 10.0, 2000.0, "國泰")
        assertEquals("還原持有會從這個券商的 0050 扣回 10 股與 2,000 元成本；持有因此歸零時一併移除。", TradeLog.restoreNote(buy))
        assertEquals("只會刪除這筆紀錄，目前的持有不會改變。", TradeLog.restoreNote(buy.copy(action = TradeAction.BROKER_IMPORT)))
        assertEquals("10", TradeLog.sharesText(10.0)); assertEquals("10.5", TradeLog.sharesText(10.5))
        assertEquals("2000", TradeLog.amountText(2000.0)); assertEquals("1234.57", TradeLog.amountText(1234.565))
        assertEquals("10000000", TradeLog.amountText(1e7))
        assertEquals(1000.0 to 2500.0, TradeLog.parse("1,000", " 2500 "))
        // Where "," is the decimal point (de-DE): the fields get "10,5" and read "1.000" as a thousand.
        assertEquals("10,5", TradeLog.sharesText(10.5, ','))
        assertEquals("1234,57", TradeLog.amountText(1234.565, ','))
        assertEquals(1000.0 to 2500.5, TradeLog.parse("1.000", "2.500,5", ','))
        assertEquals(10.5 to 1234.57, TradeLog.parse(TradeLog.sharesText(10.5, ','), TradeLog.amountText(1234.565, ','), ','))
        assertNull(TradeLog.parse("", "1"))
        assertEquals("買進會加進同一券商的這檔持有。", TradeLog.formNote(sell = false))
        assertEquals("賣出會從同一券商的持有扣掉股數，扣到 0 股就移除這筆持有。", TradeLog.formNote(sell = true))
        assertEquals("成交金額（扣除費用後）", TradeLog.amountTitle(true))
    }

    // MARK: 扣款日提醒 (DCARemindersTests)

    private val settings = MemoryKeyValueStore()
    private val nov22 = at(2026, 11, 22)
    private fun turnOn(day: Int = 6, minutes: Int = 540, eve: Boolean = true) {
        settings.putBool(AppSettings.Keys.remind, true)
        settings.putString(AppSettings.Keys.debitDay, day.toString())
        settings.putString(AppSettings.Keys.remindMinutes, minutes.toString())
        settings.putBool(AppSettings.Keys.remindEve, eve)
    }

    @Test fun inputsOffWhenReminderOff() {
        settings.putBool(AppSettings.Keys.remind, false); settings.putString(AppSettings.Keys.debitDay, "6")
        assertNull(DCAReminders.inputs(Portfolio(), settings, nov22))
        settings.putBool(AppSettings.Keys.remind, true); settings.putString(AppSettings.Keys.debitDay, "0")
        assertNull(DCAReminders.inputs(Portfolio(), settings, nov22))
    }

    @Test fun inputsFromSettingsAndPreset() {
        turnOn()
        val data = Portfolio(quickDCA = QuickDCAPreset("0050", 5000, ""))
        assertEquals(DCAReminderInputs(6, 540, true, true, 5000, "0050", YearMonth.of(nov22).key, false), DCAReminders.inputs(data, settings, nov22))
    }

    @Test fun inputsFallBackToOnboardingValues() {
        turnOn()
        settings.putString(AppSettings.Keys.symbol, "006208"); settings.putString(AppSettings.Keys.monthly, "3000")
        val result = DCAReminders.inputs(Portfolio(), settings, nov22)
        assertEquals(3000L, result?.amount); assertEquals("006208", result?.symbol)
    }

    @Test fun showAmountOffAndLoggedMonth() {
        turnOn()
        settings.putBool(AppSettings.Keys.remindShowAmount, false)
        assertEquals(false, DCAReminders.inputs(Portfolio(), settings, nov22)?.showAmount)
        val logged = Portfolio(game = GameState(dcaMonths = setOf(YearMonth.of(nov22))), trades = listOf(Trade.of(TradeAction.BUY, holding(), nov22)))
        assertEquals(true, DCAReminders.inputs(logged, settings, nov22)?.loggedThisMonth)
        assertEquals(false, DCAReminders.inputs(logged.copy(trades = emptyList()), settings, nov22)?.loggedThisMonth)
    }

    @Test fun summaryAndNotes() {
        assertEquals("每月扣款日通知你確認定期定額", DCAReminders.summary(false, 6, 540, true))
        assertEquals("每月 6 日 09:00 通知，前一天也提醒", DCAReminders.summary(true, 6, 540, true))
        assertEquals("每月 3 日 20:30 通知", DCAReminders.summary(true, 3, 20 * 60 + 30, false))
        assertEquals(3, DCAReminders.shownDay(null)); assertEquals(7, DCAReminders.shownDay(7))
        turnOn()
        val notes = DCAReminders.notes(DCAReminders.inputs(Portfolio(), settings, nov22), nov22)
        assertEquals("dca-reminder-2026-12", notes.first { !it.id.contains("eve") }.id)
        assertEquals("quickDCA", notes.first { !it.id.contains("eve") }.route, "Only the debit day's note opens 記一筆")
        assertNull(notes.first { it.id.contains("eve") }.route)
        assertEquals(24, notes.size, "Twelve months, the day and the day before")
    }

    @Test fun dividendReminderCapLeavesRoomForDCA() {
        assertEquals(39, DividendReminders.limit)
        assertTrue(DividendReminders.limit + 24 + 1 <= 64)
        assertEquals(DividendReminders.paymentLimit(true) + ExDividendReminders.limit, DividendReminders.limit)
    }

    // MARK: 除息提醒 / 配息入帳提醒 (ExDividendRemindersTests)

    private fun official(events: Map<String, List<OfficialDistribution>>) = OfficialDividends(events = events)

    @Test fun heldAndWatchedFundsOnlyAndOnlyUpcoming() {
        val record = official(mapOf(
            "0050" to listOf(OfficialDistribution("2026-12-01", "", 1.0), OfficialDistribution("2026-12-18", "", 1.5)),
            "0056" to listOf(OfficialDistribution("2026-12-20", "", 0.8)),
            "00878" to listOf(OfficialDistribution("2026-12-19", "", 0.5)),
        ))
        assertEquals(listOf(ExDividendEvent("0050", "2026-12-18", 1.5), ExDividendEvent("0056", "2026-12-20", 0.8)),
            ExDividendReminders.events(record, setOf("0050", "0056"), emptyList(), "2026-12-06"))
    }

    @Test fun recordedExDayIsNotRemindedAgainAndRepeatsCollapse() {
        val ex = DataChecks.date("2026-12-18")!!
        val recorded = listOf(Dividend(symbol = "0050", date = ex.plusSeconds(86_400L * 20), amount = 1000.0, status = DividendStatus.ANNOUNCED, exDate = ex))
        val record = official(mapOf(
            "0050" to listOf(OfficialDistribution("2026-12-18", "", 1.5)),
            "0056" to listOf(OfficialDistribution("2026-12-20", "", 0.8), OfficialDistribution("2026-12-20", "2027-01-10", 0.8)),
        ))
        val events = ExDividendReminders.events(record, setOf("0050", "0056"), recorded, "2026-12-06")
        assertEquals(listOf("0056"), events.map { it.symbol })
    }

    @Test fun symbolsAreHoldingsAndWatchlist() {
        assertEquals(setOf("0050", "00878"), ExDividendReminders.symbols(Portfolio(holdings = listOf(holding()), favorites = setOf("00878", "0050"))))
    }

    @Test fun firesTheDayBeforeAtNineAndGroupsADay() {
        val fire = ExDividendReminders.fire("2026-12-01", taipei)!!.atZone(taipei)
        assertEquals(LocalDate.of(2026, 11, 30), fire.toLocalDate()); assertEquals(9, fire.hour)
        assertNull(ExDividendReminders.fire("not-a-day"))
        val events = listOf(
            ExDividendEvent("0050", "2026-12-06", 1.0), ExDividendEvent("0050", "2026-12-18", 1.5),
            ExDividendEvent("0056", "2026-12-18", 0.8), ExDividendEvent("00878", "2026-12-19", null),
        )
        val now = at(2026, 12, 6)
        val plan = ExDividendReminders.plan(events, now, true, false, zone = taipei)
        assertEquals(listOf("exdiv-2026-12-18", "exdiv-2026-12-19"), plan.map { it.id })
        assertEquals("0050、0056 明天除息", plan.first().title)
        assertEquals("dividendCalendar", plan.first().route)
        assertEquals(listOf("exdiv-2026-12-18"), ExDividendReminders.plan(events, now, true, false, limit = 1, zone = taipei).map { it.id })
        assertFalse(ExDividendReminders.prefix.startsWith("dividend-"))
    }

    @Test fun contentFollowsShowAmountAndAppLock() {
        val group = listOf(ExDividendEvent("0050", "2026-12-18", 1.5), ExDividendEvent("0056", "2026-12-18", 0.8))
        val shown = ExDividendReminders.content(group, "2026-12-18", true, false)
        assertTrue(shown.second.contains("12/18")); assertTrue(shown.second.contains("0050 ${decimal(1.5)} 元"))
        assertFalse(ExDividendReminders.content(group, "2026-12-18", false, false).second.contains("元"))
        val locked = ExDividendReminders.content(group, "2026-12-18", true, true)
        assertFalse(locked.first.contains("0050") || locked.second.contains("0050"))
        val quiet = DividendReminders.content("0050", DividendStatus.ANNOUNCED, 1234.0, false, false)
        assertEquals("0050 已公告配息預計今天入帳，確認後在配息明細按「我已確認入帳」。", quiet.second)
        assertTrue(DividendReminders.content("0050", DividendStatus.ANNOUNCED, 1234.0, true, false).second.contains(money(1234.0)))
        val hidden = DividendReminders.content("0050", DividendStatus.ESTIMATED, 1234.0, true, true)
        assertFalse(hidden.second.contains(money(1234.0)) || hidden.first.contains("0050"))
    }

    @Test fun privacyReadsTheSwitches() {
        assertTrue(ReminderPrivacy.of(settings).showAmount); assertFalse(ReminderPrivacy.of(settings).locked)
        settings.putBool(AppSettings.Keys.remindShowAmount, false); settings.putBool(AppSettings.Keys.appLockOn, true)
        assertEquals(ReminderPrivacy(false, true), ReminderPrivacy.of(settings))
    }

    @Test fun paymentPlanAndSignature() {
        val now = at(2026, 12, 6)
        val items = listOf(
            Dividend(symbol = "0050", date = at(2026, 12, 20), amount = 1000.0, status = DividendStatus.ANNOUNCED),
            Dividend(symbol = "0056", date = at(2026, 12, 1), amount = 500.0, status = DividendStatus.ESTIMATED),
            Dividend(symbol = "00878", date = at(2026, 12, 25), amount = 300.0, status = DividendStatus.PAID),
        )
        val plan = DividendReminders.plan(items, ReminderPrivacy(true, false), false, now, taipei)
        assertEquals(1, plan.size, "Past and paid records are left out")
        assertEquals(9, Instant.ofEpochMilli(plan.single().fire).atZone(taipei).hour)
        val before = DividendReminders.signature(items, settings)
        assertNotEquals(before, DividendReminders.signature(listOf(items[0].copy(amount = 1200.0)) + items.drop(1), settings))
    }

    @Test fun queueReplacesAGroupAndPostsWhatIsDue() {
        val a = PlannedNote("dca-reminder-2026-12", 1000, "t", "b")
        val b = PlannedNote("dividend-X", 500, "t", "b")
        val list = ReminderQueue.replace(listOf(a, b), "dca-reminder", listOf(a.copy(fire = 200_000)))
        assertEquals(listOf("dividend-X", "dca-reminder-2026-12"), list.map { it.id })
        assertEquals(500L, ReminderQueue.next(list))
        val (due, rest) = ReminderQueue.due(list, 0)
        assertEquals(listOf("dividend-X"), due.map { it.id }, "A minute's grace")
        assertEquals(listOf("dca-reminder-2026-12"), rest.map { it.id })
        assertEquals(ReminderQueue.notificationId("x"), ReminderQueue.notificationId("x"))
    }

    // MARK: 提醒中心 words

    @Test fun reminderCenterWords() {
        assertEquals("已排 2 天的除息提醒。", ReminderCenterText.exScheduled(2))
        assertEquals("目前沒有即將除息的持有或自選 ETF。", ReminderCenterText.exScheduled(0))
        assertEquals("已排 3 則提醒。", ReminderCenterText.paymentScheduled(3))
        assertEquals("怪獸會員專屬・價格到了就通知", ReminderCenterText.priceLine(false, 0))
        assertEquals("2 個提醒開著", ReminderCenterText.priceLine(true, 2))
        val today = LocalDate.of(2026, 12, 6)
        val list = listOf(Dividend(symbol = "0050", date = at(2026, 12, 6, 9), amount = 1.0, status = DividendStatus.ANNOUNCED),
            Dividend(symbol = "0056", date = at(2026, 12, 5), amount = 1.0, status = DividendStatus.ANNOUNCED))
        assertEquals(listOf("0050"), ReminderCenterText.upcoming(list, today, taipei).map { it.symbol })
    }

    // MARK: 通知中心 (ShellHelpersTests)

    private fun notice(id: String, day: String) = AppNotice(id, "App 重要通知", SkinArtName.POCKET_ICON, "測試", day, null)

    @Test fun readIDsReadTheStoredList() {
        assertEquals(emptySet(), AppNotice.readIDs(""))
        assertEquals(setOf("a", "b"), AppNotice.readIDs("a,b"))
        assertEquals(setOf("x", "y"), AppNotice.readIDs(AppNotice.stored(setOf("x", "y"), listOf("x"))))
    }

    @Test fun appNewsFromBeforeTheStartIsNotUnread() {
        val old = notice("app-2026-12-01-news", "2026-12-01"); val same = notice("app-2026-12-06-news", "2026-12-06")
        assertFalse(AppNotice.isUnread(old, emptySet(), "2026-12-06"))
        assertTrue(AppNotice.isUnread(same, emptySet(), "2026-12-06"))
        assertTrue(AppNotice.isUnread(old, emptySet(), null))
        assertFalse(AppNotice.isUnread(same, setOf(same.id), null))
        assertTrue(AppNotice.isUnread(AppNotice("paid-1", "配息入帳通知", SkinArtName.DIVIDENDS, "測試", "2026-11-01", null), emptySet(), "2026-12-06"))
    }

    @Test fun appNewsIsCurrentAndDated() {
        val ids = AppNotice.appNews.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        AppNotice.appNews.forEach { assertTrue(it.id.startsWith("app-")); assertTrue(DataChecks.date(it.day) != null); assertFalse(it.text.contains("NT$")) }
    }

    @Test fun noticesFromRecordsOfficialAndAlerts() {
        val now = at(2026, 12, 6)
        val h = holding()
        val p = Portfolio(holdings = listOf(h), dividends = listOf(
            Dividend(symbol = "0050", date = at(2026, 12, 1), amount = 1200.0, status = DividendStatus.PAID),
            Dividend(symbol = "0056", date = at(2026, 12, 10), amount = 300.0, status = DividendStatus.ANNOUNCED),
        ))
        val official = official(mapOf("0050" to listOf(OfficialDistribution("2026-12-18", "", 1.5), OfficialDistribution("2027-03-18", "", null))))
        val alerts = listOf(PriceAlert(symbol = "0050", above = true, price = 200.0, enabled = false, firedAt = at(2026, 12, 5)))
        val all = AppNotice.all(p, alerts, official, now, taipei)
        val kinds = all.map { it.kind }.toSet()
        assertEquals(setOf("配息入帳通知", "配息提醒", "除息公告", "到價提醒", "App 重要通知"), kinds)
        assertEquals("0050 已入帳股息 1,200 元", all.first { it.kind == "配息入帳通知" }.text)
        assertEquals("0050 將於 12/18 除息，每單位 1.5 元", all.first { it.kind == "除息公告" }.text)
        assertEquals(AppRoute.PriceAlerts, all.first { it.kind == "到價提醒" }.route)
        assertEquals(all.sortedByDescending { it.day }, all)
        assertEquals(all.size, AppNotice.unreadCount(all, "", null))
    }
}
