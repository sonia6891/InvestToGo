package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Answers like the exchanges do (iPhone BacktestClientTests' `FakeHistoryFetcher`). [barDay] is the ROC date of the one
 * bar every 證交所 month answers with; without it each month answers with its own 2nd. Months before [listedFrom]
 * (yyyyMM) are empty. [known] false: no exchange has the code.
 */
private class FakeExchanges(val barDay: String? = null, val listedFrom: Int? = null, val known: Boolean = true) {
    var broken = false
    val http = FakeHttp { call -> answer(call.url) }

    fun count(part: String) = http.urls(part).size

    private fun answer(text: String): ByteArray {
        val empty = utf8("{\"stat\":\"很抱歉，沒有符合條件的資料!\",\"total\":0}")
        if (text.contains("STOCK_DAY")) {
            if (broken) return utf8("<html>maintenance</html>")
            val month = text.substringAfter("date=").take(6).toIntOrNull()
            if (!known || month == null) return empty
            if (listedFrom != null && month < listedFrom) return empty
            val day = barDay ?: "%d/%02d/02".format(month / 100 - 1911, month % 100)
            return utf8("{\"stat\":\"OK\",\"fields\":[\"日期\",\"收盤價\"],\"data\":[[\"$day\",\"50.00\"]]}")
        }
        if (text.contains("tradingStock")) return utf8("{\"tables\":[{\"fields\":[\"日 期\",\"收盤\"],\"data\":[]}]}")
        return empty
    }
}

class OfficialHistoryClientTest {
    private val root: File = Files.createTempDirectory("history").toFile()

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    private fun client(fake: FakeExchanges, clock: TestClock, key: Boolean = false, fugleBars: suspend (String, Int) -> List<DailyBar> = { _, _ -> emptyList() }) =
        OfficialHistoryClient(fake.http, root, minIntervalMs = 0, clock = { clock.now }, fugleKeySaved = { key }, fugleBars = fugleBars, pause = {})

    private val june = YearMonth(2025, 6)

    @Test
    fun cachedPastMonthIsNotRefetched() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        val clock = TestClock(taipei(2026, 11, 14))
        val first = client(fake, clock).history("0050", "TWSE", from = june, to = june)
        assertEquals(listOf(DailyBar("2025-06-02", 50.0)), first.bars)
        // A new client reads the same folder: the cache is on disk, not in memory.
        clock.advance(40 * 86_400)
        val second = client(fake, clock).history("0050", "TWSE", from = june, to = june)
        assertEquals(first.bars, second.bars)
        assertEquals(1, fake.count("STOCK_DAY"), "A month that had ended when it was fetched is never asked for again")
        assertEquals(2, fake.count("TWT49U"), "The dividends of 2025 (two half-year requests) were complete the first time")
        assertTrue(File(root, "0050/2025-06.json").exists())
        assertTrue(File(root, "dividends/TWSE-2025.json").exists())
        assertTrue(File(root, "splits.json").exists())
    }

    @Test
    fun currentMonthRefetchedAfterADay() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "115/11/02")
        val clock = TestClock(taipei(2026, 11, 14))
        val month = YearMonth(2026, 11)
        val subject = client(fake, clock)
        subject.history("0050", "TWSE", from = month, to = month)
        clock.advance(3600)
        subject.history("0050", "TWSE", from = month, to = month)
        assertEquals(1, fake.count("STOCK_DAY"), "An hour later the current month is still fresh")
        clock.advance(24 * 3600)
        val third = subject.history("0050", "TWSE", from = month, to = month)
        assertEquals(2, fake.count("STOCK_DAY"), "25 hours after the fetch the current month is asked for again")
        assertEquals(1, third.bars.size)
    }

    /** A month fetched while it was running is partial: once it has ended it is fetched one more time, then kept. */
    @Test
    fun monthFetchedBeforeItEndedIsCompletedLater() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "115/11/02")
        val clock = TestClock(taipei(2026, 11, 14))
        val month = YearMonth(2026, 11)
        val subject = client(fake, clock)
        subject.history("0050", "TWSE", from = month, to = month)
        clock.advance(30 * 86_400)
        subject.history("0050", "TWSE", from = month, to = month)
        clock.advance(30 * 86_400)
        subject.history("0050", "TWSE", from = month, to = month)
        assertEquals(2, fake.count("STOCK_DAY"))
    }

    @Test
    fun thrownMonthIsNotCached() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        val subject = client(fake, TestClock(taipei(2026, 11, 14)))
        fake.broken = true
        assertFailsWith<AppDataError> { subject.history("0050", "TWSE", from = june, to = june) }
        fake.broken = false
        assertEquals(1, subject.history("0050", "TWSE", from = june, to = june).bars.size, "The failed answer was not kept as an empty month")
        assertEquals(2, fake.count("STOCK_DAY"))
    }

    /** A refresh that fails falls back to the copy on disk. */
    @Test
    fun failedRefreshKeepsTheCopyOnDisk() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "115/11/02")
        val clock = TestClock(taipei(2026, 11, 14))
        val month = YearMonth(2026, 11)
        val subject = client(fake, clock)
        subject.history("0050", "TWSE", from = month, to = month)
        clock.advance(2 * 86_400)
        fake.broken = true
        assertEquals(listOf(DailyBar("2026-11-02", 50.0)), subject.history("0050", "TWSE", from = month, to = month).bars)
        assertEquals(2, fake.count("STOCK_DAY"))
    }

    /** Without a market from the catalogue, 上市 is asked first and 上櫃 only when 上市 has nothing; the answer is saved. */
    @Test
    fun unknownMarketTriesTWSEThenStaysThere() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        val history = client(fake, TestClock(taipei(2026, 11, 14))).history("0050", null, from = YearMonth(2025, 5), to = june)
        // The fake answers every month with the same June bar, so May keeps none of it.
        assertEquals(listOf(DailyBar("2025-06-02", 50.0)), history.bars)
        assertEquals(2, fake.count("STOCK_DAY"))
        assertEquals(0, fake.count("tradingStock"), "June settled the market as 上市, so May did not ask 櫃買中心")
        assertEquals("TWSE", File(root, "0050/market.txt").readText())
    }

    /** With no listing month from the catalogue, the months before the listing end at three empty ones in a row. */
    @Test
    fun monthsBeforeListingStopAfterThreeEmpty() = runBlocking<Unit> {
        val fake = FakeExchanges(listedFrom = 202506)
        val history = client(fake, TestClock(taipei(2026, 11, 14))).history("0050", "TWSE", from = YearMonth(2024, 1), to = YearMonth(2025, 12))
        assertEquals(7, history.bars.size, "June to December 2025")
        assertEquals("2025-06-02", history.bars.first().date)
        assertEquals(10, fake.count("STOCK_DAY"), "Seven months with bars, then May, April and March; not the 14 before those")
    }

    /** With no bars at all, six empty months is enough to give up. */
    @Test
    fun sixEmptyMonthsWithNoBarsGiveUp() = runBlocking<Unit> {
        val fake = FakeExchanges(listedFrom = 209901)
        val history = client(fake, TestClock(taipei(2026, 11, 14))).history("0050", "TWSE", from = YearMonth(2024, 1), to = YearMonth(2025, 12))
        assertTrue(history.bars.isEmpty())
        assertEquals(6, fake.count("STOCK_DAY"))
        assertEquals(6, fake.http.calls.size, "No dividends or splits without a bar")
    }

    @Test
    fun listingMonthFromTheCatalogueStartsThere() = runBlocking<Unit> {
        val fake = FakeExchanges(listedFrom = 202506)
        val history = client(fake, TestClock(taipei(2026, 11, 14))).history("0050", "TWSE", listed = june, from = YearMonth(2024, 1), to = YearMonth(2025, 12))
        assertEquals(7, history.bars.size)
        assertEquals(7, fake.count("STOCK_DAY"))
    }

    /** A code neither exchange has: three months on both, then an error, and no folder for it. */
    @Test
    fun unknownCodeThrowsAfterThreeMonths() = runBlocking<Unit> {
        val fake = FakeExchanges(known = false)
        val error = assertFailsWith<AppDataError> {
            client(fake, TestClock(taipei(2026, 11, 14))).history("9999", null, from = YearMonth(2016, 11), to = YearMonth(2026, 11))
        }
        assertEquals("找不到這檔的歷史資料", error.text)
        assertEquals(3, fake.count("STOCK_DAY"))
        assertEquals(3, fake.count("tradingStock"))
        assertEquals(6, fake.http.calls.size, "No dividend or split requests either")
        assertFalse(File(root, "9999").exists(), "Nothing is cached for it")
    }

    @Test
    fun oddCodeAsksNobody() = runBlocking<Unit> {
        val fake = FakeExchanges()
        val error = assertFailsWith<AppDataError> { client(fake, TestClock(taipei(2026, 11, 14))).history("0050&x", "TWSE", from = june, to = june) }
        assertEquals("ETF 代號格式不符。", error.text)
        assertTrue(fake.http.calls.isEmpty())
    }

    /** The wait is worked out from what is not on the phone yet: 2 s a request, 8 s for each half-year of 證交所 dividends. */
    @Test
    fun estimateCountsOnlyWhatIsNotCached() = runBlocking<Unit> {
        val fake = FakeExchanges()
        val subject = client(fake, TestClock(taipei(2026, 11, 14)))
        assertEquals(2 + 16 + 2, subject.estimatedSeconds("0050", "TWSE", from = june, to = june), "One month, two half-years of dividends, the split list")
        assertEquals(2 + 2, subject.estimatedSeconds("00679B", "TPEx", from = june, to = june), "上櫃: one dividend request a year, no split list")
        subject.history("0050", "TWSE", from = june, to = june)
        assertEquals(0, subject.estimatedSeconds("0050", "TWSE", from = june, to = june))
        assertEquals(4, fake.http.calls.size, "Estimating asked the network for nothing")
        // With a 富果 key there is nothing to wait for; the probe without one still counts the exchanges' files.
        val keyed = client(fake, TestClock(taipei(2026, 11, 14)), key = true)
        assertEquals(0, keyed.estimatedSeconds("0056", "TWSE", from = june, to = june))
        assertEquals(2, keyed.withoutFugle().estimatedSeconds("0056", "TWSE", from = june, to = june), "The 0056 month only: dividends and splits are on disk")
    }

    /** At least minInterval between the starts of two requests. */
    @Test
    fun requestsArePaced() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        val pause = RecordedPause()
        val subject = OfficialHistoryClient(fake.http, root, minIntervalMs = 2000, clock = { taipei(2026, 11, 14) }, pause = pause.pause, ticker = pause.ticker)
        subject.history("0050", "TWSE", from = june, to = june)
        assertEquals(4, fake.http.calls.size)
        assertEquals(listOf(2000L, 2000L, 2000L), pause.waits, "The first request goes at once, each next one 2 s after it")
        // Time passed on its own: no wait.
        pause.ticks += 10_000
        subject.history("0056", "TWSE", from = june, to = june)
        assertEquals(listOf(2000L, 2000L, 2000L), pause.waits)
    }

    /** A saved 富果 key that does not work is not a dead end: the exchanges are read instead, and the result says so. */
    @Test
    fun fugleFailureFallsBackToTheExchanges() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        var asked = 0
        var fell = 0
        val subject = client(fake, TestClock(taipei(2026, 11, 14)), key = true) { _, _ -> asked += 1; throw StoreError.Http(401) }
        assertTrue(subject.usesFugle)
        val history = subject.history("0050", "TWSE", from = june, to = june, fellBack = { fell += 1 })
        assertEquals(1, asked, "富果 was asked first")
        assertEquals(1, fell, "The caller hears that the exchanges are being read instead")
        assertFalse(history.fromFugle)
        assertEquals(listOf(DailyBar("2025-06-02", 50.0)), history.bars)
        assertEquals(1, fake.count("STOCK_DAY"))
    }

    @Test
    fun fugleAnswerIsMarkedAsFugle() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        var years = 0
        val subject = client(fake, TestClock(taipei(2026, 11, 14)), key = true) { _, y -> years = y; listOf(DailyBar("2025-05-30", 48.0), DailyBar("2025-06-03", 51.0)) }
        val history = subject.history("0050", "TWSE", from = june, to = june)
        assertTrue(history.fromFugle)
        assertEquals(listOf(DailyBar("2025-06-03", 51.0)), history.bars, "Only the bars inside the window")
        assertEquals(1, years)
        assertTrue(fake.http.calls.isEmpty())
        // fugle = false reads the exchanges even with a key.
        val official = subject.history("0050", "TWSE", from = june, to = june, fugle = false)
        assertFalse(official.fromFugle)
        assertEquals(listOf(DailyBar("2025-06-02", 50.0)), official.bars)
        // Five years back asks 富果 for five.
        subject.history("0050", "TWSE", from = YearMonth(2021, 11), to = YearMonth(2026, 11))
        assertEquals(5, years)
    }

    /** A cancelled 富果 request is a cancellation, not a reason to start the long official download. */
    @Test
    fun cancelledFugleRequestDoesNotFallBack() = runBlocking<Unit> {
        val fake = FakeExchanges(barDay = "114/06/02")
        var fell = false
        val subject = client(fake, TestClock(taipei(2026, 11, 14)), key = true) { _, _ -> throw CancellationException("gone") }
        assertFailsWith<CancellationException> { subject.history("0050", "TWSE", from = june, to = june, fellBack = { fell = true }) }
        assertFalse(fell)
        assertTrue(fake.http.calls.isEmpty())
    }

    /** The recorded answers: 0050's June 2025 closes, the 2025 dividends and the 1:4 split resuming 2025-06-18. */
    @Test
    fun recordedAnswersFor0050WithItsSplit() = runBlocking<Unit> {
        val http = FakeHttp { call ->
            when {
                call.url.contains("STOCK_DAY") -> Fixtures.bytes("member/official/A_twse_STOCK_DAY_0050_202506.json")
                call.url.contains("TWT49U?startDate=20250101") -> Fixtures.bytes("member/official/C_twse_TWT49U_2025_sample.json")
                call.url.contains("TWTCAU") -> Fixtures.bytes("member/official/D_twse_TWTCAU_2015_2026.json")
                else -> utf8("{\"stat\":\"很抱歉，沒有符合條件的資料!\",\"total\":0}")
            }
        }
        val subject = OfficialHistoryClient(http, root, minIntervalMs = 0, clock = { taipei(2026, 11, 14) }, pause = {})
        var last = 0.0
        val raw = subject.history("0050", "TWSE", from = june, to = june, progress = { assertTrue(it >= last); last = it })
        assertEquals(1.0, last)
        assertEquals(listOf("2025-06-02", "2025-06-10", "2025-06-18", "2025-06-19"), raw.bars.map { it.date })
        assertEquals(listOf(4.0), raw.splits.map { it.ratio })
        assertEquals(listOf("2025-06-18"), raw.splits.map { it.resumeDate })
        assertTrue(raw.dividends.all { it.symbol == "0050" })
        assertFalse(raw.suspect, "The split explains the jump")
        assertEquals(listOf(
            "https://www.twse.com.tw/rwd/zh/afterTrading/STOCK_DAY?date=20250601&stockNo=0050&response=json",
            "https://www.twse.com.tw/rwd/zh/exRight/TWT49U?startDate=20250101&endDate=20250630&response=json",
            "https://www.twse.com.tw/rwd/zh/exRight/TWT49U?startDate=20250701&endDate=20251231&response=json",
            "https://www.twse.com.tw/rwd/zh/split/TWTCAU?startDate=20250101&endDate=20261114&response=json",
        ), http.urls())
        val history = OfficialPriceHistory.make("0050", raw, "2026-11-14")
        assertEquals(175.90 / 4, history.points.first().close, 1e-9)
        assertEquals(47.10, history.points.last().close, 1e-9)
        assertEquals(OfficialPriceHistory.SOURCE, history.source)
    }

    /** 上櫃: the month from 櫃買中心, one dividend request for the year, and no split list. */
    @Test
    fun recordedAnswersForAnOTCFund() = runBlocking<Unit> {
        val http = FakeHttp { call ->
            when {
                call.url.contains("tradingStock") -> Fixtures.bytes("member/official/B_tpex_tradingStock_00679B_202506.json")
                call.url.contains("exDailyQ") -> Fixtures.bytes("member/official/C_tpex_exDailyQ_2025_sample.json")
                else -> throw StoreError.Http(500)
            }
        }
        val subject = OfficialHistoryClient(http, root, minIntervalMs = 0, clock = { taipei(2026, 11, 14) }, pause = {})
        val raw = subject.history("00679B", "TPEx", from = june, to = june)
        assertTrue(raw.bars.isNotEmpty())
        assertTrue(raw.bars.all { it.date.startsWith("2025-06-") })
        assertTrue(raw.splits.isEmpty())
        assertEquals(1, http.urls("tradingStock").size)
        assertEquals(1, http.urls("exDailyQ").size)
        assertEquals(2, http.calls.size)
        assertTrue(http.urls("exDailyQ").single().contains("startDate=2025/01/01&endDate=2025/12/31"))
    }
}

/** iPhone OfficialPriceHistoryTests and the loaders. */
@OptIn(ExperimentalCoroutinesApi::class)
class OfficialPriceHistoryTest {
    private val bars = listOf(DailyBar("2025-06-02", 100.0), DailyBar("2025-06-03", 99.0), DailyBar("2025-06-04", 99.5))
    private val cash = listOf(DividendEvent("0056", "2025-06-03", 1.0))
    private val root: File = Files.createTempDirectory("loaders").toFile()

    @AfterTest fun cleanUp() {
        root.deleteRecursively()
        PriceHistoryLoader.forgetAll()
        DividendRecordLoader.forgetAll()
    }

    @Test
    fun exchangeClosesAreAdjustedByTheirDividends() {
        val history = OfficialPriceHistory.make("0056", SymbolHistory(bars, cash, emptyList(), false), "2025-12-31")
        assertTrue(history.adjusted)
        assertEquals(OfficialPriceHistory.SOURCE, history.source)
        assertEquals("2025-12-31", history.fetchedDay)
        assertEquals(listOf(99.0, 99.0, 99.5), history.points.map { it.close }.map { Math.round(it * 1e9) / 1e9 })
    }

    @Test
    fun fugleClosesAreKeptAsTheyCame() {
        val history = OfficialPriceHistory.make("0056", SymbolHistory(bars, cash, emptyList(), true, fromFugle = true), "2025-12-31")
        assertEquals(listOf(100.0, 99.0, 99.5), history.points.map { it.close })
        assertEquals(OfficialPriceHistory.FUGLE_SOURCE, history.source)
    }

    @Test
    fun suspectSeriesCarriesANote() {
        val history = OfficialPriceHistory.make("0056", SymbolHistory(bars, emptyList(), emptyList(), true), "2025-12-31")
        assertEquals(OfficialPriceHistory.SOURCE + "（" + OfficialPriceHistory.SUSPECT_NOTE + "）", history.source)
    }

    @Test
    fun futureBarsAreDroppedAndOneCloseIsNotAHistory() {
        val later = bars + DailyBar("2026-01-05", 101.0)
        assertEquals("2025-06-04", OfficialPriceHistory.make("0056", SymbolHistory(later, emptyList(), emptyList(), false), "2025-12-31").points.last().date)
        assertFailsWith<AppDataError> { OfficialPriceHistory.make("0056", SymbolHistory(bars.take(1), emptyList(), emptyList(), false), "2025-12-31") }
    }

    @Test
    fun windowRunsBackWholeYears() {
        val now = DataChecks.date("2026-12-06")!!
        val one = OfficialPriceHistory.window(1, now)
        assertEquals(YearMonth(2026, 12), one.second)
        assertEquals(YearMonth(2025, 12), one.first)
        assertEquals(YearMonth(2023, 12), OfficialPriceHistory.window(3, now).first)
        assertEquals(one.first, OfficialPriceHistory.window(0, now).first)
    }

    @Test
    fun listingMonth() {
        assertEquals(YearMonth(2007, 12), OfficialPriceHistory.listed(Fund("0056", "元大高股息", Strategy.INCOME, listingDate = "2007-12-26")))
        assertNull(OfficialPriceHistory.listed(Fund("0056", "元大高股息", Strategy.INCOME)))
        assertNull(OfficialPriceHistory.listed(null))
    }

    @Test
    fun waitWords() {
        assertNull(OfficialPriceHistory.waitText(null))
        assertEquals("資料已經在手機裡。", OfficialPriceHistory.waitText(0))
        assertEquals("第一次下載不到 1 分鐘。", OfficialPriceHistory.waitText(30))
        assertEquals("第一次下載大約 3 分鐘，之後會快很多。", OfficialPriceHistory.waitText(125))
    }

    @Test
    fun failureWords() {
        assertEquals("找不到這檔的歷史資料。", OfficialPriceHistory.message(AppDataError(OfficialHistoryClient.NOT_FOUND)))
        assertEquals("目前取不到官方資料，稍後再試。", OfficialPriceHistory.message(IOException("offline")))
        assertEquals(StoreError.Http(503).text, OfficialPriceHistory.message(StoreError.Http(503)))
    }

    /** Every month answers with a bar on its 2nd at 50, so any window has a history. */
    private fun everyMonth(): FakeHttp = FakeHttp { call ->
        if (call.url.contains("STOCK_DAY")) {
            val month = call.url.substringAfter("date=").take(6).toInt()
            utf8("{\"stat\":\"OK\",\"fields\":[\"日期\",\"收盤價\"],\"data\":[[\"%d/%02d/01\",\"50.00\"],[\"%d/%02d/02\",\"51.00\"]]}"
                .format(month / 100 - 1911, month % 100, month / 100 - 1911, month % 100))
        } else utf8("{\"stat\":\"很抱歉，沒有符合條件的資料!\",\"total\":0}")
    }

    @Test
    fun priceHistoryLoaderKeepsTheResultForTheRunAndSavesOnlyWhenAsked() = runTest {
        val http = everyMonth()
        val client = OfficialHistoryClient(http, root, minIntervalMs = 0, pause = {})
        val loader = PriceHistoryLoader(client, this, EmptyCoroutineContext)
        val fund = Fund("0050", "元大台灣50", Strategy.SAVING, market = "TWSE")
        loader.refreshEstimate("0050", fund, 1)
        assertTrue((loader.estimate.value ?: 0) > 0)
        assertNull(PriceHistoryLoader.cached("0050"))
        val saved = mutableListOf<String>()
        loader.start("0050", fund, 1) { saved += it.symbol }
        assertTrue(loader.running.value)
        advanceUntilIdle()
        assertFalse(loader.running.value)
        assertNull(loader.error.value)
        assertEquals(1.0, loader.progress.value)
        val history = assertNotNull(loader.history.value)
        assertEquals(OfficialPriceHistory.SOURCE, history.source)
        assertEquals(history, PriceHistoryLoader.cached("0050"))
        assertEquals(listOf("0050"), saved)
        loader.refreshEstimate("0050", fund, 1)
        assertEquals(0, loader.estimate.value, "Everything is on disk now")
        // Without save nothing goes to the records.
        PriceHistoryLoader(client, this, EmptyCoroutineContext).start("0050", fund, 1)
        advanceUntilIdle()
        assertEquals(listOf("0050"), saved)
    }

    @Test
    fun priceHistoryLoaderSaysWhatWentWrong() = runTest {
        val http = FakeHttp { call ->
            if (call.url.contains("tradingStock")) utf8("{\"tables\":[{\"fields\":[\"日 期\",\"收盤\"],\"data\":[]}]}")
            else utf8("{\"stat\":\"很抱歉，沒有符合條件的資料!\",\"total\":0}")
        }
        val loader = PriceHistoryLoader(OfficialHistoryClient(http, root, minIntervalMs = 0, pause = {}), this, EmptyCoroutineContext)
        loader.start("9999", null, 1)
        advanceUntilIdle()
        assertFalse(loader.running.value)
        assertEquals("找不到這檔的歷史資料。", loader.error.value)
        assertNull(loader.history.value)
    }

    @Test
    fun cancelledLoaderStopsAndSaysNothing() = runTest {
        val http = everyMonth()
        val loader = PriceHistoryLoader(OfficialHistoryClient(http, root, minIntervalMs = 1000, pause = { kotlinx.coroutines.delay(it) }), this, EmptyCoroutineContext)
        loader.start("0050", null, 1)
        kotlinx.coroutines.yield()
        loader.cancel()
        advanceUntilIdle()
        assertFalse(loader.running.value)
        assertNull(loader.error.value)
        assertNull(loader.history.value)
        assertTrue(http.calls.size < 5)
    }

    @Test
    fun dividendRecordLoaderReadsTheExchangesEvenWithAKey() = runTest {
        val http = everyMonth()
        var fugleAsked = 0
        val client = OfficialHistoryClient(http, root, minIntervalMs = 0, fugleKeySaved = { true },
            fugleBars = { _, _ -> fugleAsked += 1; emptyList() }, pause = {})
        val fund = Fund("0056", "元大高股息", Strategy.INCOME, market = "TWSE")
        val loader = DividendRecordLoader(client, this, EmptyCoroutineContext)
        loader.refreshEstimate("0056", fund, 1)
        assertTrue((loader.estimate.value ?: 0) > 0, "Worked out as if there were no key")
        loader.start("0056", fund, 1)
        advanceUntilIdle()
        val record = assertNotNull(loader.record.value)
        assertFalse(record.fromFugle)
        assertEquals(0, fugleAsked)
        // Kept for the run: another screen shows it without a request.
        val before = http.calls.size
        val other = DividendRecordLoader(client, this, EmptyCoroutineContext)
        other.show("0056", 1)
        assertEquals(record, other.record.value)
        other.start("0056", fund, 1)
        assertFalse(other.running.value)
        assertEquals(before, http.calls.size)
        // Another span is its own download.
        other.show("0056", 3)
        assertEquals(record, other.record.value, "show finds nothing for 3 years and leaves the record as it was")
    }
}

