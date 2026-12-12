package com.sonia.etftogo.data.market

import com.sonia.etftogo.account.AesGcmCipher
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.CatalogAPI
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.sources.OpenData
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.data.AppData
import com.sonia.etftogo.net.HttpAnswer
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import javax.crypto.spec.SecretKeySpec
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MarketDataTest {
    private val dir: File = Files.createTempDirectory("market").toFile()
    /** Wednesday 2026-11-11, 15:00 in Taipei: the day's closes should be out (OpenData.expectedDay is that day). */
    private val clock = TestClock(taipei(2026, 11, 11, 15))
    private val settings = MemoryKeyValueStore()
    private val data = AppData(dir, settings) { clock.now }

    @AfterTest fun cleanUp() { dir.deleteRecursively() }

    private fun market(http: MarketHttp, keys: FugleKeyStore = MemoryFugleKeyStore()) = MarketData(dir, http, keys, data, clock = { clock.now })

    private fun side(ext: String) = File(dir, "ETFToGo/portfolio.json.$ext")

    // MARK: ETF list

    private val catalogHttp = FakeHttp { call ->
        when (call.url) {
            CatalogAPI.listedURL -> Fixtures.bytes("member/catalog/F_twse_openapi_t187ap47_L_sample.json")
            CatalogAPI.twseURL -> Fixtures.bytes("official/twse-stock-day-all.json")
            CatalogAPI.otcURL -> Fixtures.bytes("official/tpex-daily-close.json")
            else -> throw StoreError.Http(404)
        }
    }

    /** The fixtures hold 5 上市 ETFs and 4 上櫃 ETFs, listed day 2026-11-12. */
    private fun saveOldCatalog(listedDate: String = "2026-11-01", fetchedDay: String = "2026-11-01", twse: Int = 2, tpex: Int = 2) {
        val funds = (1..twse).map { Fund("009%02d".format(it), "上市$it", Strategy.UNCLASSIFIED, "TWSE") } +
            (1..tpex).map { Fund("007%02d".format(it), "上櫃$it", Strategy.UNCLASSIFIED, "TPEx") }
        val old = CatalogSnapshot(funds, listedDate, fetchedDay, listOf("test"))
        side("catalog").parentFile.mkdirs()
        side("catalog").writeText(CoreJson.json.encodeToString(CatalogSnapshot.serializer(), old))
    }

    @Test
    fun catalogueRefreshReplacesTheListAndKeepsIt() = runBlocking<Unit> {
        clock.now = taipei(2026, 11, 14)
        saveOldCatalog()
        val subject = market(catalogHttp)
        subject.refreshCatalog()
        assertEquals("已更新上市與上櫃 ETF 名單。", subject.catalogMessage.value)
        assertFalse(subject.catalogFailed.value)
        val list = assertNotNull(subject.catalog.value)
        assertEquals("2026-11-12", list.listedDate)
        assertEquals("2026-11-14", list.fetchedDay)
        assertEquals(clock.now, list.fetchedAt)
        assertEquals(5, list.funds.count { it.market == "TWSE" })
        assertEquals(4, list.funds.count { it.market == "TPEx" })
        // Saved beside the records: a new MarketData reads it.
        val again = market(FakeHttp { throw IOException("offline") })
        again.ensureSideFiles()
        assertEquals(list.funds.map { it.id }, again.catalog.value?.funds?.map { it.id })
    }

    @Test
    fun anOlderListIsRefused() = runBlocking<Unit> {
        clock.now = taipei(2026, 11, 14)
        saveOldCatalog(listedDate = "2026-11-13")
        val subject = market(catalogHttp)
        subject.refreshCatalog()
        assertEquals("新取得的資料日期比目前舊，未覆寫。", subject.catalogMessage.value)
        assertTrue(subject.catalogFailed.value)
        assertEquals("2026-11-13", subject.catalog.value?.listedDate)
    }

    @Test
    fun aMarketShrinkingBelowEightyPercentIsRefused() = runBlocking<Unit> {
        clock.now = taipei(2026, 11, 14)
        // 上櫃 had 6, the new list has 4 (< 4.8).
        saveOldCatalog(tpex = 6)
        val subject = market(catalogHttp)
        subject.refreshCatalog()
        assertEquals("名單數量異常減少，保留原有清單。", subject.catalogMessage.value)
        assertTrue(subject.catalogFailed.value)
        assertEquals(6, subject.catalog.value?.funds?.count { it.market == "TPEx" })
        // 5 before, 4 now: exactly 80% passes.
        dir.deleteRecursively()
        saveOldCatalog(tpex = 5)
        val other = market(catalogHttp)
        other.refreshCatalog()
        assertFalse(other.catalogFailed.value)
    }

    @Test
    fun theAutomaticRefreshSkipsWhenTodaysListIsThere() = runBlocking<Unit> {
        clock.now = taipei(2026, 11, 14)
        saveOldCatalog(fetchedDay = "2026-11-14")
        val subject = market(catalogHttp)
        subject.refreshCatalog(automatic = true)
        assertTrue(catalogHttp.calls.isEmpty())
        assertNull(subject.catalogMessage.value)
        // 立即更新 always asks.
        subject.refreshCatalog()
        assertEquals(3, catalogHttp.calls.size)
        // The next day the automatic one asks too.
        clock.advance(86_400)
        subject.refreshCatalog(automatic = true)
        assertEquals(6, catalogHttp.calls.size)
    }

    // MARK: Daily closes

    private fun close(symbol: String, day: String, price: Double) =
        Quote(symbol, price, date = day, fetchedAt = java.time.LocalDate.parse(day).atTime(13, 30).atZone(TAIPEI).toInstant(), currency = "TWD")

    private fun saveOldDay(vararg quotes: Quote) {
        val day = OpenData.Day(quotes.associateBy { it.symbol }, emptyMap(), taipei(2026, 11, 6, 15))
        side("daily").parentFile.mkdirs()
        side("daily").writeText(CoreJson.json.encodeToString(OpenData.Day.serializer(), day))
    }

    private val dailyHttp = FakeHttp { call ->
        when (call.url) {
            OpenData.twseQuotes.toString() -> Fixtures.bytes("official/twse-stock-day-all.json")
            OpenData.tpexQuotes.toString() -> Fixtures.bytes("official/tpex-daily-close.json")
            else -> throw StoreError.Http(404)
        }
    }

    @Test
    fun refreshDailyKeepsTheNewestCloseOfEachCodeAndDropsStaleOnes() = runBlocking<Unit> {
        saveOldDay(close("0050", "2026-11-05", 90.0), close("00900", "2026-11-09", 15.0), close("00999", "2026-10-20", 10.0))
        val subject = market(dailyHttp)
        assertTrue(subject.refreshDaily())
        val day = assertNotNull(subject.daily.value)
        assertEquals("2026-11-10", day.quotes["0050"]?.date, "The newer close replaces the older")
        assertEquals(99.70, day.quotes["0050"]?.price)
        assertEquals("2026-11-11", day.quotes["00679B"]?.date)
        assertEquals("2026-11-09", day.quotes["00900"]?.date, "A code the new day does not have keeps its close")
        assertNull(day.quotes["00999"], "Older than 14 days before the newest day: dropped")
        assertEquals(clock.now, day.fetchedAt)
        assertTrue(side("daily").exists())
        assertEquals(4, dailyHttp.calls.size)
    }

    @Test
    fun refreshDailyAsksOnlyWhenBehindAndNotTooOften() = runBlocking<Unit> {
        val failing = FakeHttp { throw IOException("offline") }
        val subject = market(failing)
        assertFalse(subject.refreshDaily())
        assertEquals(4, failing.calls.size)
        // On its own: at most every 20 minutes.
        clock.advance(19 * 60)
        subject.refreshDaily()
        assertEquals(4, failing.calls.size)
        // Asked for: at most once a minute.
        subject.refreshDaily(manual = true)
        assertEquals(8, failing.calls.size)
        clock.advance(59)
        subject.refreshDaily(manual = true)
        assertEquals(8, failing.calls.size)
        clock.advance(2)
        failing.answer = dailyHttp.answer
        assertTrue(subject.refreshDaily(manual = true))
        assertEquals(12, failing.calls.size)
        // Not behind any more (the newest day is the expected one): nothing is asked, however often.
        clock.advance(3600)
        assertTrue(subject.refreshDaily(manual = true))
        assertEquals(12, failing.calls.size)
    }

    @Test
    fun refreshDailyIsNotAskedWhenTheDayIsInHand() = runBlocking<Unit> {
        saveOldDay(close("0050", "2026-11-11", 99.0))
        val subject = market(dailyHttp)
        assertTrue(subject.refreshDaily(manual = true))
        assertTrue(dailyHttp.calls.isEmpty())
    }

    // MARK: Quotes

    @Test
    fun theCloseWinsOnlyWhenTheOwnQuoteIsMoreThanAnHourOlder() = runBlocking<Unit> {
        val closeAt = taipei(2026, 11, 11, 13, 30)
        saveOldDay(close("0050", "2026-11-11", 99.0))
        val subject = market(dailyHttp)
        subject.ensureSideFiles()
        assertEquals(99.0, subject.quote("0050")?.price, "No quote of its own: the close")
        data.keepFetched(mapOf("0050" to Quote("0050", 97.0, date = "2026-11-11", fetchedAt = closeAt.minusSeconds(3601), currency = "TWD")))
        assertEquals(99.0, subject.quote("0050")?.price, "More than an hour older: the close")
        data.keepFetched(mapOf("0050" to Quote("0050", 98.0, date = "2026-11-11", fetchedAt = closeAt.minusSeconds(3599), currency = "TWD")))
        assertEquals(98.0, subject.quote("0050")?.price, "Within the hour: the own quote")
        assertNull(subject.quote("0056"))
    }

    @Test
    fun refreshWithoutAKeyUsesTheCloses() = runBlocking<Unit> {
        val subject = market(dailyHttp)
        subject.refresh(listOf("0050", "00679B"))
        assertNull(subject.message.value)
        assertEquals(99.70, data.portfolio.value.quotes["0050"]?.price)
        assertNotNull(data.portfolio.value.quotes["00679B"])
        assertTrue(dailyHttp.urls("fugle").isEmpty())
        // Nothing newer: said so with the day.
        subject.refresh(listOf("0050"))
        assertEquals("收盤資料已是最新（2026/11/11）。", subject.message.value)
        // A code the closes do not have.
        subject.refresh(listOf("1234"))
        assertEquals("目前沒有這些代號的收盤資料，保留上次報價。", subject.message.value)
        // Nothing held and nothing asked.
        subject.refresh()
        assertEquals("請先新增持有，或到單檔 ETF 頁面更新報價。", subject.message.value)
    }

    @Test
    fun refreshWithAKeyAsksFugle() = runBlocking<Unit> {
        val http = FakeHttp { call ->
            when {
                call.url == "${FugleClient.BASE}/intraday/quote/0050" ->
                    utf8("""{"symbol":"0050","date":"2026-11-11","closePrice":99.7,"changePercent":1.2,"change":1.15}""")
                call.url == "${FugleClient.BASE}/intraday/ticker/0050" -> utf8("""{"symbol":"0050","tradingCurrency":"TWD"}""")
                else -> throw StoreError.Http(404)
            }
        }
        val subject = market(http, MemoryFugleKeyStore("secret"))
        subject.refresh(listOf("0050"), inline = true)
        assertNull(subject.quoteFailure.value)
        assertEquals(99.7, data.portfolio.value.quotes["0050"]?.price)
        assertEquals("TWD", data.portfolio.value.quotes["0050"]?.currency)
        assertEquals(listOf("secret", "secret"), http.calls.map { it.key })
        // The currency is known now: one request.
        subject.refresh(listOf("0050"))
        assertEquals(3, http.calls.size)
        // A failure on a detail page goes to its own LoadFailed.
        http.answer = { throw StoreError.Http(401) }
        subject.refresh(listOf("0050"), inline = true)
        assertEquals("金鑰無效或已失效，請重新確認行情金鑰。", subject.quoteFailure.value)
    }

    // MARK: Official dividends

    private fun officialHttp(twse: () -> ByteArray, tpex: () -> ByteArray) = FakeHttp { call ->
        when (call.url) {
            OfficialDividends.twseURL.toString() -> twse()
            OfficialDividends.tpexURL.toString() -> tpex()
            else -> throw StoreError.Http(404)
        }
    }

    @Test
    fun refreshOfficialWithOneSourceFailing() = runBlocking<Unit> {
        val subject = market(officialHttp({ Fixtures.bytes("official/twse-twt48u.json") }, { throw StoreError.Http(500) }))
        subject.refreshOfficial()
        assertEquals("已更新官方配息資料。", subject.officialMessage.value)
        assertFalse(subject.officialFailed.value)
        assertEquals("2026-11-11", subject.official.value.sources["twse"])
        assertTrue(side("official").exists())
    }

    @Test
    fun refreshOfficialWithBothFailing() = runBlocking<Unit> {
        val before = market(FakeHttp { throw IOException() }).official.value
        val offline = market(officialHttp({ throw IOException("offline") }, { throw IOException("offline") }))
        offline.refreshOfficial()
        assertEquals("無法更新官方配息資料，保留原本資料。目前無法連線。", offline.officialMessage.value)
        assertTrue(offline.officialFailed.value)
        assertEquals(before, offline.official.value)
        val refused = market(officialHttp({ throw StoreError.Http(500) }, { throw StoreError.Http(503) }))
        refused.refreshOfficial()
        assertEquals("無法更新官方配息資料，保留原本資料。上市：${StoreError.Http(500).text}；上櫃：${StoreError.Http(503).text}", refused.officialMessage.value)
        assertFalse(side("official").exists())
    }

    // MARK: 富果, the key, the pace

    @Test
    fun fugleHistorySkipsChunksItHasNoDataFor() = runBlocking<Unit> {
        val http = FakeHttp { call ->
            if (call.url.contains("from=2025-11-14")) throw StoreError.Http(404)
            utf8("""{"symbol":"0050","adjusted":true,"timeframe":"D","data":[{"date":"2026-11-10","close":99.0},{"date":"2026-11-11","close":99.5}]}""")
        }
        val pauses = mutableListOf<Long>()
        val client = FugleClient(http, MemoryFugleKeyStore("secret")) { pauses += it }
        val history = client.history("0050", 1, LocalDate.of(2026, 11, 14))
        assertEquals(listOf("2026-11-10", "2026-11-11"), history.points.map { it.date })
        assertEquals(FugleClient.BASE + "/historical/candles/0050?from=2025-11-14&to=2026-11-08&timeframe=D&adjusted=true&fields=close&sort=asc", http.urls().first())
        assertEquals(2, http.calls.size)
        assertEquals(listOf(1100L), pauses)
        // Any other failure is not skipped.
        http.answer = { throw StoreError.Http(429) }
        assertFailsWith<StoreError.Http> { client.history("0050", 1, LocalDate.of(2026, 11, 14)) }
        // No key: nothing is asked.
        assertFailsWith<StoreError.MissingKey> { FugleClient(http, MemoryFugleKeyStore()).history("0050", 1) }
    }

    private class RecordingTransport(var status: Int = 200) : HttpTransport {
        val sent = mutableListOf<Pair<String, Map<String, String>>>()
        override suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
            sent += url to headers
            return HttpAnswer(status, utf8("{}"))
        }
    }

    @Test
    fun theKeyGoesToFugleOnly() = runBlocking<Unit> {
        val transport = RecordingTransport()
        val http = PublicHttp(transport)
        http.get("https://api.fugle.tw/marketdata/v1.0/stock/intraday/quote/0050", "secret")
        assertEquals("secret", transport.sent.single().second["X-API-KEY"])
        val refused = assertFailsWith<AppDataError> { http.get("https://openapi.twse.com.tw/v1/exchangeReport/STOCK_DAY_ALL", "secret") }
        assertEquals("金鑰只能傳給富果。", refused.text)
        assertEquals(1, transport.sent.size, "Nothing went out")
        http.get("https://openapi.twse.com.tw/v1/exchangeReport/STOCK_DAY_ALL")
        assertNull(transport.sent.last().second["X-API-KEY"])
        assertEquals("只接受安全的資料連線。", assertFailsWith<AppDataError> { http.get("http://example.com/") }.text)
        assertEquals("不支援的資料連線。", assertFailsWith<AppDataError> { http.post("https://api.fugle.tw/x", null) }.text)
        // A refusal without a key keeps the last data; with a key it is the key's trouble.
        transport.status = 403
        assertEquals("資料服務暫時拒絕連線（403），保留上次成功資料。", assertFailsWith<AppDataError> { http.get("https://openapi.twse.com.tw/v1/x") }.text)
        assertEquals(403, assertFailsWith<StoreError.Http> { http.get("https://api.fugle.tw/x", "secret") }.code)
    }

    private val cipher = AesGcmCipher { SecretKeySpec(ByteArray(16) { it.toByte() }, "AES") }

    @Test
    fun theKeyIsSealedOnDisk() {
        val file = File(dir, "fugle/key.bin")
        val store = FileFugleKeyStore(file, cipher)
        assertFalse(store.saved.value)
        assertEquals("", store.read())
        store.save("  my-key  ")
        assertTrue(store.saved.value)
        assertEquals("my-key", store.read())
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("my-key"), "Never kept in plain text")
        // A new store (the app opened again) reads it.
        val again = FileFugleKeyStore(file, cipher)
        assertTrue(again.saved.value)
        assertEquals("my-key", again.read())
        assertEquals("請先輸入金鑰。", assertFailsWith<AppDataError> { store.save("   ") }.text)
        store.remove()
        assertFalse(store.saved.value)
        assertFalse(file.exists())
    }

    @Test
    fun anUnreadableKeyFileIsNoKey() {
        val file = File(dir, "fugle/key.bin")
        file.parentFile.mkdirs()
        file.writeBytes(ByteArray(40) { 7 })
        val store = FileFugleKeyStore(file, cipher)
        assertTrue(store.saved.value)
        assertEquals("", store.read())
        assertFalse(store.saved.value)
        assertFalse(file.exists())
        // Sealed with another key (the Keystore key was replaced): the same.
        FileFugleKeyStore(file, AesGcmCipher { SecretKeySpec(ByteArray(16) { 9 }, "AES") }).save("other")
        assertEquals("", FileFugleKeyStore(file, cipher).read())
    }

    @Test
    fun requestPace() = runBlocking<Unit> {
        var now = 0L
        val pace = RequestPace(2, 1.0) { now }
        assertEquals(0.0, pace.take())
        now = 400
        assertEquals(0.0, pace.take())
        now = 500
        assertEquals(0.5, pace.take(), "The third waits until the first is a second old")
        now = 1000
        assertEquals(0.0, pace.take())
        assertEquals(0.4, pace.take(), 1e-9)
        now = 1400
        assertEquals(0.0, pace.take())
    }

    @Test
    fun recordedHttpPicksTheLongestPrefix() = runBlocking<Unit> {
        val http = RecordedHttp(mapOf("https://a.tw/x" to utf8("short"), "https://a.tw/x/y" to utf8("long")))
        assertEquals("long", String(http.get("https://a.tw/x/y?z=1")))
        assertEquals("short", String(http.get("https://a.tw/x?z=1")))
        assertEquals(404, assertFailsWith<StoreError.Http> { http.get("https://b.tw/") }.code)
        assertNotEquals(0, http.requests.size)
    }
}
