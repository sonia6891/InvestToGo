package com.sonia.etftogo.ui.dividends

import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.support.DataChecks
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The rules behind 配息, 近期配息, 年度配息統計, 配息行事曆, 配息紀錄 and the dividend form (iPhone DividendScreens.swift et al.). */
class DividendLogicTest {
    private val taipei = ZoneId.of("Asia/Taipei")
    private fun day(text: String): Instant = DataChecks.date(text)!!
    private fun paid(symbol: String, date: String, amount: Double, holding: UUID? = null, ex: String? = null) =
        Dividend(symbol = symbol, date = day(date), amount = amount, status = DividendStatus.PAID, holdingID = holding, exDate = ex?.let(::day))
    private fun holding(symbol: String, shares: Double, broker: String = "") =
        Holding(symbol = symbol, name = symbol, shares = shares, unitCost = 10.0, broker = broker, strategy = Strategy.SAVING)

    @Test
    fun officialSummaryNamesTheDaysAndTheAmount() {
        assertEquals("10/22 除息・11/11 發放・每單位 1.35 元", officialSummary(OfficialDistribution("2026-10-22", "2026-11-11", 1.35)))
        assertEquals("10/22 除息、金額待公布", officialSummary(OfficialDistribution("2026-10-22", "", null), separator = "、"))
    }

    @Test
    fun theYearCountsOnlyReceivedRecordsAndComparesWithTheSamePeriod() {
        val now = day("2026-06-15")
        val records = listOf(
            paid("0050", "2026-01-20", 1000.0), paid("0056", "2026-04-20", 920.0),
            Dividend(symbol = "0056", date = day("2026-05-20"), amount = 999.0, status = DividendStatus.ANNOUNCED),
            paid("0050", "2025-02-01", 500.0), paid("0050", "2025-07-01", 9999.0),
        )
        val year = DividendYear.of(records, now, taipei)
        assertEquals(1920.0, year.total)
        assertEquals(2, year.count)
        assertEquals(setOf(1, 4), year.months)
        assertEquals(500.0, year.previous)
        assertEquals("領了 2 次 · 比去年多 1,420", year.tag(false))
        assertEquals("領了 2 次 · 比去年多 ＊＊＊＊", year.tag(true))
        assertEquals("領了 1 次", DividendYear(100.0, 1).tag(false))
        assertEquals("領了 1 次 · 和去年同期一樣", DividendYear(100.0, 1, previous = 100.0).tag(false))
        assertEquals("領了 1 次 · 比去年少 50", DividendYear(50.0, 1, previous = 100.0).tag(false))
    }

    @Test
    fun upcomingMergesBrokersAndDropsWhatIsLogged() {
        val a = holding("0056", 1000.0, "甲")
        val b = holding("0056", 500.0, "乙")
        val c = holding("0050", 200.0)
        val event = OfficialDistribution("2026-07-16", "", 0.866)
        val entries = listOf(a to event, b to event, c to OfficialDistribution("2026-07-10", "", null), c to OfficialDistribution("2026-06-01", "", 1.0))
        val list = UpcomingDividend.from(entries, "2026-06-20")
        assertEquals(listOf("0050-2026-07-10", "0056-2026-07-16"), list.map { it.id })
        assertEquals(1500.0, list[1].shares)
        assertNull(list[1].holding)
        assertEquals(1299.0, list[1].estimate)
        assertEquals(c.id, list[0].holding)
        assertNull(list[0].estimate)
        val logged = listOf(Dividend(symbol = "0056", date = day("2026-08-01"), amount = 1.0, status = DividendStatus.ESTIMATED))
        assertEquals(listOf("0050-2026-07-10"), UpcomingDividend.from(entries, "2026-06-20", logged).map { it.id })
    }

    @Test
    fun recentKeepsFortyFiveDaysOldestFirstByStatus() {
        val now = Instant.parse("2026-06-30T04:00:00Z")
        val records = listOf(paid("0050", "2026-06-20", 1.0), paid("0050", "2026-04-01", 1.0),
            Dividend(symbol = "0056", date = day("2026-05-20"), amount = 2.0, status = DividendStatus.ESTIMATED))
        val groups = RecentDividends.groups(records, now, taipei)
        assertEquals(listOf(day("2026-05-20"), day("2026-06-20")), groups[0].map { it.date })
        assertEquals(1, groups[1].size)
        assertEquals(0, groups[2].size)
        assertEquals(1, groups[3].size)
    }

    @Test
    fun aMonthSplitsReceivedFromComingAndListsThreeEarlier() {
        val records = listOf(paid("0050", "2026-06-02", 10.0), Dividend(symbol = "0056", date = day("2026-06-25"), amount = 5.0, status = DividendStatus.ANNOUNCED),
            paid("A", "2026-05-01", 1.0), paid("B", "2026-04-01", 1.0), paid("C", "2026-03-01", 1.0), paid("D", "2026-02-01", 1.0))
        val lists = MonthDividends.of(records, YearMonth(2026, 6), taipei)
        assertEquals(listOf("0050"), lists.paid.map { it.symbol })
        assertEquals(listOf("0056"), lists.pending.map { it.symbol })
        assertEquals(listOf("A", "B", "C"), lists.history.map { it.symbol })
        assertEquals("2026年 6月", MonthDividends.title(YearMonth(2026, 6)))
    }

    @Test
    fun aYearsBarsTotalsAndCSV() {
        val now = day("2026-06-15")
        val records = listOf(paid("0050", "2026-03-10", 100.0), paid("0050", "2026-03-20", 50.0), paid("0056", "2026-05-01", 300.0),
            paid("0050", "2025-03-01", 300.0), paid("0050", "2025-08-01", 1000.0))
        val year = YearDividends.of(records, 2026, now, taipei)
        assertEquals(450.0, year.total)
        assertEquals(300.0, year.previous)
        assertEquals(50.0, year.change!!, 1e-9)
        assertEquals(150.0, year.months[2])
        assertEquals(6, year.highlight)
        val last = YearDividends.of(records, 2025, now, taipei)
        assertEquals(8, last.highlight)
        assertEquals(1300.0, last.total)
        val csv = YearDividends.csv(listOf(paid("0050", "2026-03-10", 100.0).copy(perShare = 1.5, shares = 70.0, note = "說\"明"))) { "元大台灣50" }
        assertTrue(csv.startsWith("﻿入帳日期,代號,名稱,除息日,每單位配息,股數,扣繳費用,入帳金額,紀錄類型,備註\r\n"))
        assertTrue(csv.endsWith("\"2026-03-10\",\"0050\",\"元大台灣50\",\"\",\"1.5\",\"70.0\",\"0.0\",\"100.0\",\"\",\"說\"\"明\""))
        assertEquals("配息紀錄-2026.csv", YearDividends.fileName(2026))
    }

    @Test
    fun aHoldingsRecordsIncludeTheCodesUnfiledOnesByYear() {
        val h = holding("0056", 1000.0)
        val other = UUID.randomUUID()
        val records = listOf(paid("0056", "2025-10-01", 10.0, h.id), paid("0056", "2026-01-01", 20.0), paid("0056", "2026-04-01", 30.0, other), paid("0050", "2026-02-01", 1.0))
        val mine = HoldingDividends.records(h, records)
        assertEquals(listOf(20.0, 10.0), mine.map { it.amount })
        val years = HoldingDividends.byYear(mine, taipei)
        assertEquals(listOf(2026, 2025), years.map { it.year })
        assertEquals(20.0, years[0].received)
    }

    @Test
    fun theCalendarMarksRecordsAndAnnouncementsInOrder() {
        val month = YearMonth(2026, 7)
        val record = paid("0056", "2026-07-16", 866.0, ex = "2026-06-18")
        val official = mapOf(
            "0056" to listOf(OfficialDistribution("2026-06-18", "2026-07-16", 0.866), OfficialDistribution("2026-07-20", "2026-08-12", 1.0)),
            "00878" to listOf(OfficialDistribution("2026-07-20", "", null)),
        )
        val items = DividendCalendar.items(month, listOf(record), official, setOf("0056"), setOf("00878"))
        assertEquals(listOf("record-${record.id.toString().uppercase()}"), items["2026-07-16"]!!.map { it.id })
        assertEquals(listOf("ex-0056-2026-07-20", "ex-00878-2026-07-20"), items["2026-07-20"]!!.map { it.id })
        assertTrue(items["2026-07-20"]!![0].held)
        assertTrue(!items["2026-07-20"]!![1].held)
        assertEquals(null, items["2026-08-12"])
        assertEquals(3 to 31, DividendCalendar.grid(month))
        assertEquals(0 to 30, DividendCalendar.grid(YearMonth(2026, 11)))
        assertEquals("2026-07-08", DividendCalendar.key(month, 8))
        assertEquals("7 月 16 日 週四", DividendCalendar.dayTitle("2026-07-16"))
        assertEquals("2026-07-16", DividendCalendar.defaultDay(items, "2026-06-01", month))
        assertEquals("2026-07-03", DividendCalendar.defaultDay(items, "2026-07-03", month))
        val pay = DividendCalendarItem(DividendCalendarItem.Kind.PayDay, "0056", "2026-08-12", 1.0, "2026-07-20", true)
        assertEquals("07/20 除息 · 每單位 1 元", DividendCalendar.announcement(pay))
        assertEquals("7 月 16 日，今天，1 筆紀錄", DividendCalendar.spoken(month, 16, items["2026-07-16"]!!, true))
    }

    @Test
    fun theFormFillsFromAnAnnouncementAndBuildsTheRecord() {
        val now = day("2026-06-20")
        val start = DividendFormState(symbol = "0056", date = now, exDate = now)
        val withPay = start.apply(OfficialDistribution("2026-06-18", "2026-07-16", 0.866), "2026-06-20", 1500.0)
        assertEquals("0.866", withPay.perShare)
        assertEquals("1500", withPay.shares)
        assertEquals(DividendSource.ANNOUNCEMENT, withPay.source)
        assertEquals(day("2026-07-16"), withPay.date)
        assertTrue(withPay.hasExDate)
        val noPay = start.apply(OfficialDistribution("2026-06-18", "", 0.866), "2026-06-20", 0.0)
        assertTrue(noPay.needsPayDate)
        assertEquals(DividendFormState.Result.Error("公告沒有發放日，請依投信公告選擇發放日期再儲存。"), noPay.build(null, null))
        assertEquals("應得股息 1,299 元 ＝ 預計入帳 1,299 元", withPay.preview)
        val ok = (withPay.copy(deduction = "10", source = DividendSource.BROKER).build(null, null) as DividendFormState.Result.Ok).dividend
        assertEquals(1289.0, ok.amount)
        assertEquals(DividendStatus.PAID, ok.status)
        assertEquals("證券帳務", ok.source)
        assertEquals(day("2026-06-18"), ok.exDate)
        assertEquals(DividendFormState.Result.Error("請輸入正確的 ETF 代號。"), start.copy(symbol = "").build(null, null))
        assertEquals(DividendFormState.Result.Error("請填寫符合資格股數與每股配息金額。"), start.build(null, null))
        val legacy = Dividend(symbol = "0050", date = now, amount = 1234.0, status = DividendStatus.PAID)
        val form = DividendFormState.of(legacy)
        assertTrue(form.legacy)
        assertEquals("1234", form.total, "A plain number, as typedNumber reads it")
        assertEquals(1234.0, (form.build(legacy, null) as DividendFormState.Result.Ok).dividend.amount)
    }

    @Test
    fun theFormCountsTheSharesBackToTheDayBeforeTheExDate() {
        val now = day("2026-06-20")
        val start = DividendFormState(symbol = "0056", date = now, exDate = now)
        val event = OfficialDistribution("2026-06-18", "2026-07-16", 0.866)
        // 1,500 held now, 500 of them bought on the ex-date.
        val applied = start.fillShares(1500.0).apply(event, "2026-06-20", 1000.0, 1500.0)
        assertEquals("1000", applied.shares, "the form's own value follows the announced ex-date")
        assertEquals("2026-06-18", applied.exDay)
        assertTrue(applied.showsCountedBack)
        // Typed over: kept, and the note goes.
        val typed = applied.copy(shares = "1200")
        assertTrue(!typed.showsCountedBack)
        assertEquals("1200", typed.refill(800.0, 1500.0).shares)
        assertEquals("300", start.copy(shares = "300").apply(event, "2026-06-20", 1000.0, 1500.0).shares, "帶入 never replaces a typed value")
        // Still the form's own: follows another ex-date, and the note goes when nothing differs.
        val moved = applied.refill(1500.0, 1500.0)
        assertEquals("1500", moved.shares)
        assertTrue(!moved.showsCountedBack)
        // Everything bought on or after the ex-date: 0, with the note; nothing held at all: empty.
        val none = start.fillShares(0.0, 1500.0)
        assertEquals("0", none.shares)
        assertTrue(none.showsCountedBack)
        assertEquals("", none.refill(0.0, 0.0).shares)
        assertEquals("", start.fillShares(0.0).shares)
        assertEquals(null, start.copy(hasExDate = false).exDay)
    }

    @Test
    fun recordSharesWithAnExDateAreThoseHeldTheDayBefore() {
        val a = holding("0056", 1500.0)
        val bought = Trade.amount(day("2026-06-18").plusSeconds(3600), TradeAction.BUY, "0056", "0056", 500.0, 15000.0, "")
        val p = Portfolio(holdings = listOf(a), trades = listOf(bought))
        assertEquals(1500.0, eligibleShares(p, "0056", a.id, null, "2026-06-20"), "no ex-date: held now")
        assertEquals(1000.0, eligibleShares(p, "0056", a.id, "2026-06-18", "2026-06-20"))
        assertEquals(1500.0, eligibleShares(p, "0056", null, "2026-06-19", "2026-06-20"))
    }

    @Test
    fun recordSharesFollowTheHoldingOrTheWholeCode() {
        val a = holding("0056", 1000.0)
        val b = holding("0056", 500.0)
        val p = Portfolio(holdings = listOf(a, b))
        assertEquals(1000.0, dividendShares(p, "0056", a.id))
        assertEquals(1500.0, dividendShares(p, "0056", null))
        assertEquals(null, DividendCalendar.onlyHolding(p.holdings, "0056"))
        assertEquals(routeUUID(a.id.routeID()), a.id)
        assertEquals(routeUUID(a.id.toString().lowercase()), a.id)
    }
}
