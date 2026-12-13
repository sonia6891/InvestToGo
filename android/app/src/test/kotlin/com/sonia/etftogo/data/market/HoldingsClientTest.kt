package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.sources.Issuer
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import com.sonia.etftogo.core.support.toSwiftSeconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** iPhone HoldingsClientTests, with the fund companies' recorded answers from SharedFixtures/member/issuers. */
class HoldingsClientTest {
    private val root: File = Files.createTempDirectory("holdings").toFile()
    private val prefs = MemoryKeyValueStore()
    private val fugleSnapshot = { symbol: String -> ComponentSnapshot(symbol, "2026-11-12", listOf(FundComponent("2330", "台積電", 30.0)), "富果／投信揭露資料") }

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    /** Noon in Taipei on Saturday 2026-11-14: the day before is the latest trading day. */
    private fun saturday() = TestClock(taipei(2026, 11, 14))

    private fun client(http: FakeHttp, clock: TestClock, key: Boolean = false, offline: Boolean = false, pause: RecordedPause? = null) =
        HoldingsClient(http, File(root, "kept"), prefs, minIntervalMs = if (pause == null) 0 else 500, clock = { clock.now }, fugleKeySaved = { key },
            fugle = { fugleSnapshot(it) }, deviceOffline = { offline }, pause = pause?.pause ?: {}, ticker = pause?.ticker ?: { 0L })

    private fun issuer(name: String) = Fixtures.bytes("member/issuers/$name")

    private suspend fun fails(text: String, block: suspend () -> Unit) {
        val error = try { block(); null } catch (e: AppDataError) { e }
        assertEquals(text, assertNotNull(error, "Expected 「$text」").text)
    }

    private fun body(call: FakeHttp.Call): JsonObject = Json.parseToJsonElement(String(call.body!!, Charsets.UTF_8)).jsonObject

    private val cathayAnswers: (FakeHttp.Call) -> ByteArray = { call ->
        when {
            call.url.contains("GetETFList") -> issuer("E_cathay_GetETFList_00878.json")
            call.url.contains("GetETFAssets") -> utf8("""{"result":{"preDate":"2026/11/13"},"returnCode":"2000","success":true}""")
            else -> issuer("E_cathay_GetETFDetailStockList_00878.json")
        }
    }

    @Test
    fun oneFetchPerTaipeiDay() = runBlocking<Unit> {
        val http = FakeHttp { issuer("E_yuanta_PCF_Daily_0050.json") }
        val clock = saturday()
        val subject = client(http, clock)
        val first = subject.components("0050", "元大台灣50")
        assertEquals("元大投信", first.source)
        assertEquals("2026-11-11", first.date)
        assertEquals(first, subject.components("0050", "元大台灣50"))
        assertEquals(listOf("https://etfapi.yuantaetfs.com/ectranslation/api/bridge?APIType=ETFAPI&FuncId=PCF/Daily&ticker=0050"), http.urls())
        assertEquals("*/*", http.calls.single().accept)
        assertTrue(File(root, "kept/0050.json").exists())
        // Today's copy is on disk: a new client (the app opened again) does not ask either.
        client(http, clock).components("0050", "元大台灣50")
        assertEquals(1, http.calls.size)
        // The next Taipei day asks again.
        clock.advanceDays(1.0)
        subject.components("0050", "元大台灣50")
        assertEquals(2, http.calls.size)
    }

    @Test
    fun unknownIssuerWithoutKey() = runBlocking<Unit> {
        val http = FakeHttp { ByteArray(0) }
        fails("統一投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。") { client(http, saturday()).components("00939", "統一台灣高息動能") }
        assertTrue(http.calls.isEmpty(), "Nobody is asked about a fund from another company")
        assertEquals("富果／投信揭露資料", client(http, saturday(), key = true).components("00939", "統一台灣高息動能").source)
        assertTrue(http.calls.isEmpty())
    }

    @Test
    fun unsupportedMessageNamesTheCompany() {
        assertEquals("野村投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。", HoldingsClient.unsupportedMessage("主動野村臺灣優選"))
        assertTrue(HoldingsClient.unsupportedMessage("主動第一金優股息").startsWith("第一金投信暫不支援"))
        assertTrue(HoldingsClient.unsupportedMessage("某某台灣").startsWith(HoldingsClient.UNSUPPORTED))
    }

    @Test
    fun isSupported() {
        assertTrue(HoldingsClient.isSupported("0050", "元大台灣50"))
        assertTrue(HoldingsClient.isSupported("0050"), "The name from the bundled list")
        assertTrue(HoldingsClient.isSupported("00982A", "主動群益台灣強棒"))
        assertTrue(!HoldingsClient.isSupported("00981A", "主動統一台股增長"), "統一 is not read yet")
        assertTrue(!HoldingsClient.isSupported("00679B", "元大美債20年"), "a bond ETF has no stock holdings")
        assertTrue(!HoldingsClient.isSupported("00982D", "主動富邦動態入息", "國外成分證券主動式交易所交易基金(債券)"))
        assertTrue(!HoldingsClient.isSupported("not a code", "元大台灣50"))
        assertTrue(!HoldingsClient.isSupported("99999X"), "a code missing from the list, with no name")
    }

    @Test
    fun companyFailureFallsBackToFugleWhenAKeyIsSaved() = runBlocking<Unit> {
        val http = FakeHttp { utf8("<html>維護中</html>") }
        assertEquals("富果／投信揭露資料", client(http, saturday(), key = true).components("0050", "元大台灣50").source)
    }

    @Test
    fun oddCodeAsksNobody() = runBlocking<Unit> {
        val http = FakeHttp { issuer("E_yuanta_PCF_Daily_0050.json") }
        fails("ETF 代號格式不符。") { client(http, saturday()).components("0050&x=1", "元大台灣50") }
        assertTrue(http.calls.isEmpty())
    }

    /** A bond ETF has no stock rows: said at once, nobody asked, no pause, with or without a 富果 key. */
    @Test
    fun bondFundAsksNobody() = runBlocking<Unit> {
        val http = FakeHttp { utf8("<html>維護中</html>") }
        for (key in listOf(false, true)) {
            val subject = client(http, saturday(), key = key)
            fails("債券型 ETF 沒有股票成分可顯示") { subject.components("00679B", "元大美債20年", "指數股票型") }
            fails("債券型 ETF 沒有股票成分可顯示") { subject.components("00937B", "群益ESG投等債20+") }
            fails("債券型 ETF 沒有股票成分可顯示") { subject.components("00999", "元大某債", "國外成分證券指數股票型基金(債券)") }
            fails("債券型 ETF 沒有股票成分可顯示") { subject.components("00679B", "元大美債20年") }
        }
        assertTrue(http.calls.isEmpty())
        assertEquals(null, prefs.getString(HoldingsClient.failedKey("00679B")))
    }

    // MARK: Each company's requests

    @Test
    fun cathayChainAndThirtyDayLookup() = runBlocking<Unit> {
        val http = FakeHttp(cathayAnswers)
        val clock = saturday()
        val pause = RecordedPause()
        val subject = client(http, clock, pause = pause)
        val value = subject.components("00878", "國泰永續高股息")
        assertEquals("2026-11-13", value.date)
        assertEquals(11.26, value.components.first().weight, 1e-9)
        assertEquals(listOf(
            "https://cwapi.cathaysite.com.tw/api/ETF/GetETFList?Keyword=00878",
            "https://cwapi.cathaysite.com.tw/api/ETF/GetETFAssets?FundCode=CN",
            "https://cwapi.cathaysite.com.tw/api/ETF/GetETFDetailStockList?FundCode=CN&SearchDate=2026-11-13",
        ), http.urls())
        assertEquals(listOf("GET", "GET", "GET"), http.calls.map { it.method })
        assertEquals(listOf(500L, 500L), pause.waits, "Half a second between the starts of two requests")
        // Kept under the iPhone's key name.
        val saved = Json.parseToJsonElement(assertNotNull(prefs.getString("holdings.lookup.cathay.00878"))).jsonObject
        assertEquals("CN", saved["id"]?.jsonPrimitive?.content)
        assertEquals(clock.now.toSwiftSeconds(), saved["at"]?.jsonPrimitive?.content?.toDouble())
        // The fund code is kept for 30 days: the next day asks for the date and the holdings only.
        clock.advanceDays(1.0)
        subject.components("00878", "國泰永續高股息")
        assertEquals(1, http.urls("GetETFList").size)
        assertEquals(5, http.calls.size)
        clock.advanceDays(30.0)
        subject.components("00878", "國泰永續高股息")
        assertEquals(2, http.urls("GetETFList").size, "After 30 days the fund code is asked for again")
    }

    @Test
    fun ctbcEncodesTheTokenAndStepsBackADay() = runBlocking<Unit> {
        val token = "aB+/c9=="
        val http = FakeHttp { call ->
            when {
                call.url.contains("home/AuthToken") -> utf8("""{"ResultCode":0,"Data":{"token":"aB+/c9=="}}""")
                call.url.contains("etf/ETFList") -> issuer("E_ctbc_ETFList_sample.json")
                body(call)["StartDate"]?.jsonPrimitive?.content == "2026/11/13" -> issuer("E_ctbc_ETFHoldingWeight_00934.json")
                // Nothing on Saturday: empty lists, as the site answers for a day it has no data for.
                else -> utf8("""{"ResultCode":0,"ResultMsg":"","Data":{"Fund":[],"FundAssets":[],"FundAssetsDetail":[]}}""")
            }
        }
        val value = client(http, saturday()).components("00934", "中信成長高股息")
        assertEquals("2026-11-13", value.date)
        assertEquals("中國信託投信", value.source)
        assertEquals(listOf("POST", "POST", "POST", "POST"), http.calls.map { it.method })
        assertEquals(listOf(
            "https://www.ctbcinvestments.com.tw/API/home/AuthToken?token=www.ctbcinvestments.com",
            "https://www.ctbcinvestments.com.tw/API/etf/ETFList?token=aB%2B%2Fc9%3D%3D",
            "https://www.ctbcinvestments.com.tw/API/etf/ETFHoldingWeight?token=aB%2B%2Fc9%3D%3D",
            "https://www.ctbcinvestments.com.tw/API/etf/ETFHoldingWeight?token=aB%2B%2Fc9%3D%3D",
        ), http.urls())
        val calls = http.calls
        assertEquals("www.ctbcinvestments.com", body(calls[0])["token"]?.jsonPrimitive?.content)
        assertEquals(token, body(calls[1])["token"]?.jsonPrimitive?.content, "In the body the token goes as it came")
        assertEquals("Y", body(calls[1])["IsWithETF"]?.jsonPrimitive?.content)
        assertEquals("E0024", body(calls[2])["FID"]?.jsonPrimitive?.content, "The company's own id, not the ETF code")
        assertEquals("2026/11/14", body(calls[2])["StartDate"]?.jsonPrimitive?.content)
        assertEquals("2026/11/13", body(calls[3])["StartDate"]?.jsonPrimitive?.content)
    }

    @Test
    fun fhtrustAsksWithSlashesAndGivesUpAfterThirteenDays() = runBlocking<Unit> {
        val http = FakeHttp { call ->
            when {
                call.url.endsWith("/ETF/etf_list") -> issuer("E_fhtrust_etf_list_excerpt.html")
                call.url.endsWith("qDate=2026/11/11") -> issuer("E_fhtrust_assets_00929.json")
                else -> utf8("""{"result":[]}""")
            }
        }
        val clock = saturday()
        val value = client(http, clock).components("00929", "復華台灣科技優息")
        assertEquals("2026-11-11", value.date)
        assertEquals(listOf(
            "https://www.fhtrust.com.tw/ETF/etf_list",
            "https://www.fhtrust.com.tw/api/assets?fundID=ETF21&qDate=2026/11/14",
            "https://www.fhtrust.com.tw/api/assets?fundID=ETF21&qDate=2026/11/13",
            "https://www.fhtrust.com.tw/api/assets?fundID=ETF21&qDate=2026/11/12",
            "https://www.fhtrust.com.tw/api/assets?fundID=ETF21&qDate=2026/11/11",
        ), http.urls())
        // Two weeks on nothing parses for today or the twelve days before it: thirteen tries, then the plain message.
        clock.advanceDays(14.0)
        val subject = client(http, clock)
        val before = http.urls("api/assets").size
        fails("暫時取不到，稍後再試") { subject.components("00929", "復華台灣科技優息") }
        val asked = http.urls("api/assets").drop(before)
        assertEquals(HoldingsClient.DAYS_BACK + 1, asked.size)
        assertEquals("2026/11/28", asked.first().takeLast(10))
        assertEquals("2026/11/16", asked.last().takeLast(10))
        assertEquals(1, http.urls("etf_list").size, "The fund id from two weeks ago was still good")
        // After a failure (and its half-hour pause) the id is asked for again.
        clock.advanceDays(31.0 / 1440)
        fails("暫時取不到，稍後再試") { subject.components("00929", "復華台灣科技優息") }
        assertEquals(2, http.urls("etf_list").size)
        // A request that fails ends the search at once.
        http.answer = { call -> if (call.url.endsWith("/ETF/etf_list")) issuer("E_fhtrust_etf_list_excerpt.html") else throw StoreError.Http(502) }
        clock.advanceDays(31.0 / 1440)
        val start = http.urls("api/assets").size
        fails("暫時取不到，稍後再試") { subject.components("00929", "復華台灣科技優息") }
        assertEquals(1, http.urls("api/assets").size - start)
    }

    @Test
    fun capitalPostsTheFundNumber() = runBlocking<Unit> {
        val http = FakeHttp { call -> if (call.url.endsWith("/etf/items")) issuer("E_capital_items_sample.json") else issuer("E_capital_buyback_00919.json") }
        val value = client(http, saturday()).components("00919", "群益台灣精選高息")
        assertEquals("2026-11-13", value.date)
        assertEquals("群益投信", value.source)
        val calls = http.calls
        assertEquals(listOf("POST", "POST"), calls.map { it.method })
        assertEquals(listOf("https://www.capitalfund.com.tw/CFWeb/api/etf/items", "https://www.capitalfund.com.tw/CFWeb/api/etf/buyback"), http.urls())
        assertEquals(null, calls[0].body, "The list is asked for without a body, as the site does")
        val sent = body(calls[1])
        assertEquals("195", sent["fundId"]?.jsonPrimitive?.content)
        assertEquals(JsonNull, sent["date"])
        assertEquals(2, sent.size)
    }

    @Test
    fun fubonPageInBig5() = runBlocking<Unit> {
        val html = Fixtures.text("member/issuers/E_fubon_Assets_006208_excerpt.html")
        val big5 = html.toByteArray(Charset.forName("Big5"))
        assertEquals(html, HoldingsClient.page(big5))
        assertEquals(html, HoldingsClient.page(utf8(html)))
        val http = FakeHttp { big5 }
        val value = client(http, saturday()).components("006208", "富邦台50")
        assertEquals("2026-11-13", value.date)
        assertEquals("富邦投信", value.source)
        assertEquals(listOf("https://websys.fsit.com.tw/FubonETF/Fund/Assets.aspx?stkId=006208"), http.urls())
    }

    @Test
    fun escaped() {
        assertEquals("aB%2B%2Fc9%3D%3D%20%26%3F%23", HoldingsClient.escaped("aB+/c9== &?#"))
        assertEquals("www.ctbcinvestments.com", HoldingsClient.escaped("www.ctbcinvestments.com"))
        assertEquals("%E5%85%83", HoldingsClient.escaped("元"))
    }

    // MARK: Pause after a failure

    @Test
    fun failureStartsAHalfHourPause() = runBlocking<Unit> {
        val http = FakeHttp { throw StoreError.Http(503) }
        val clock = saturday()
        val subject = client(http, clock)
        fails("暫時取不到，稍後再試") { subject.components("0050", "元大台灣50") }
        assertEquals(clock.now.toSwiftSeconds(), prefs.getDouble("holdings.failed.0050"))
        // A second tap, and the app opened again: the same words, but nobody is asked.
        fails("暫時取不到，稍後再試") { subject.components("0050", "元大台灣50") }
        fails("暫時取不到，稍後再試") { client(http, clock).components("0050", "元大台灣50") }
        clock.advanceDays(29.0 / 1440)
        fails("暫時取不到，稍後再試") { subject.components("0050", "元大台灣50") }
        assertEquals(1, http.calls.size, "Only the first call reached 元大")
        // Another ETF is not held back by this one's pause.
        http.answer = { utf8(String(issuer("E_yuanta_PCF_Daily_0050.json"), Charsets.UTF_8).replace("\"0050\"", "\"0056\"")) }
        subject.components("0056", "元大高股息")
        assertEquals(2, http.calls.size)
        // After 30 minutes it tries again; a success ends the pause.
        clock.advanceDays(2.0 / 1440)
        http.answer = { issuer("E_yuanta_PCF_Daily_0050.json") }
        subject.components("0050", "元大台灣50")
        assertEquals(3, http.calls.size)
        assertEquals(null, prefs.getString("holdings.failed.0050"))
    }

    /** The saved fund id is dropped once for a failure, not on every tap during the pause. */
    @Test
    fun lookupIsDroppedOncePerPause() = runBlocking<Unit> {
        val http = FakeHttp { call -> if (call.url.contains("GetETFList")) issuer("E_cathay_GetETFList_00878.json") else utf8("<html>維護中</html>") }
        val clock = saturday()
        val subject = client(http, clock)
        repeat(3) { fails("暫時取不到，稍後再試") { subject.components("00878", "國泰永續高股息") } }
        assertEquals(1, http.urls("GetETFList").size)
        assertEquals(2, http.calls.size, "The list and the date, once; the two later taps asked nothing")
        clock.advanceDays(31.0 / 1440)
        fails("暫時取不到，稍後再試") { subject.components("00878", "國泰永續高股息") }
        assertEquals(2, http.urls("GetETFList").size, "After the pause the fund code is looked up afresh")
        assertEquals(4, http.calls.size)
    }

    /** No network on the phone is not the company's failure: no pause, and the saved fund id stays. */
    @Test
    fun offlineFailureStartsNoPause() = runBlocking<Unit> {
        val http = FakeHttp { call -> if (call.url.contains("GetETFList")) issuer("E_cathay_GetETFList_00878.json") else throw IOException("offline") }
        val clock = saturday()
        val subject = client(http, clock, offline = true)
        fails("暫時取不到，稍後再試") { subject.components("00878", "國泰永續高股息") }
        assertEquals(2, http.calls.size, "The list, then the date, which found no network")
        assertEquals(null, prefs.getString("holdings.failed.00878"))
        http.answer = cathayAnswers
        val value = subject.components("00878", "國泰永續高股息")
        assertEquals("國泰投信", value.source)
        assertEquals(4, http.calls.size, "No half-hour pause after an offline failure")
        assertEquals(1, http.urls("GetETFList").size, "The saved fund code was kept")
        // A timeout with the phone online: the company's site may be down, so the pause starts.
        clock.advanceDays(1.0)
        http.answer = { throw IOException("timed out") }
        val online = client(http, clock)
        fails("暫時取不到，稍後再試") { online.components("00878", "國泰永續高股息") }
        val before = http.calls.size
        fails("暫時取不到，稍後再試") { online.components("00878", "國泰永續高股息") }
        assertEquals(before, http.calls.size, "Paused: nobody is asked")
    }

    /** Two screens asking at once share one download. */
    @Test
    fun aSecondCallerWaitsForTheFirst() = runBlocking<Unit> {
        val gate = CompletableDeferred<Unit>()
        var count = 0
        val slow = object : MarketHttp {
            override suspend fun get(url: String, key: String?, accept: String): ByteArray { count += 1; gate.await(); return issuer("E_yuanta_PCF_Daily_0050.json") }
            override suspend fun post(url: String, json: ByteArray?): ByteArray = error("no posts")
        }
        val clock = saturday()
        val subject = HoldingsClient(slow, File(root, "kept"), prefs, minIntervalMs = 0, clock = { clock.now }, pause = {})
        val a = async { subject.components("0050", "元大台灣50") }
        yield()
        val b = async { subject.components("0050", "元大台灣50") }
        yield()
        gate.complete(Unit)
        assertEquals(a.await(), b.await())
        assertEquals(1, count)
    }

    @Test
    fun theFailedIssuerKeyNames() {
        assertEquals("holdings.lookup.ctbc.00934", HoldingsClient.lookupKey(Issuer.CTBC, "00934"))
        assertEquals("holdings.failed.0050", HoldingsClient.failedKey("0050"))
    }
}
