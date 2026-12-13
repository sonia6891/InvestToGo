package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.sources.ValuationCore
import com.sonia.etftogo.core.support.AppDataError
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValuationClientTest {
    private val root: File = Files.createTempDirectory("valuation").toFile()

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    private val twse = utf8("""[{"Date":"1151204","Code":"2330","Name":"台積電","PEratio":"25.10","DividendYield":"1.50","PBratio":"7.20"}]""")
    private val tpex = utf8("""[{"Date":"1151204","SecuritiesCompanyCode":"6488","CompanyName":"環球晶","PriceEarningRatio":"20.00","YieldRatio":"3.00","PriceBookRatio":"2.00"}]""")
    private val twseCompanies = utf8("""[{"公司代號":"2330","產業別":"24"}]""")
    private val tpexCompanies = utf8("""[{"SecuritiesCompanyCode":"6488","SecuritiesIndustryCode":"24"}]""")

    private var tpexDown = false
    private var allDown = false
    private val http = FakeHttp { call ->
        if (allDown) throw StoreError.Http(503)
        when (call.url) {
            ValuationCore.twseURL.toString() -> twse
            ValuationCore.tpexURL.toString() -> if (tpexDown) throw StoreError.Http(503) else tpex
            ValuationCore.twseCompaniesURL.toString() -> twseCompanies
            ValuationCore.tpexCompaniesURL.toString() -> tpexCompanies
            else -> throw StoreError.Http(404)
        }
    }

    @Test
    fun tablesAreKeptSixHours() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 4, 18))
        val first = ValuationClient(http, root) { clock.now }.tables()
        assertEquals(setOf("2330", "6488"), first.stocks.keys)
        assertEquals(25.10, first.stocks["2330"]?.pe)
        assertTrue(first.missing.isEmpty())
        assertTrue(File(root, "tables.json").exists())
        clock.advance(5 * 3600 + 3599)
        // A new client reads the copy on disk.
        assertEquals(first, ValuationClient(http, root) { clock.now }.tables())
        assertEquals(2, http.calls.size)
        clock.advance(2)
        ValuationClient(http, root) { clock.now }.tables()
        assertEquals(4, http.calls.size, "Six hours on, both tables are asked for again")
    }

    @Test
    fun aMissingExchangeIsNamedAndKeptOnlyAnHour() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 4, 18))
        tpexDown = true
        val subject = ValuationClient(http, root) { clock.now }
        val partial = subject.tables()
        assertEquals(listOf("上櫃"), partial.missing)
        assertEquals(setOf("2330"), partial.stocks.keys)
        assertNull(partial.tpexDate)
        clock.advance(3599)
        subject.tables()
        assertEquals(2, http.calls.size)
        clock.advance(2)
        tpexDown = false
        val whole = subject.tables()
        assertTrue(whole.missing.isEmpty())
        assertEquals(4, http.calls.size)
    }

    @Test
    fun neitherExchangeAnswering() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 4, 18))
        allDown = true
        val error = assertFailsWith<AppDataError> { ValuationClient(http, root) { clock.now }.tables() }
        assertEquals("暫時取不到證交所、櫃買中心的個股資料，稍後再試。", error.text)
        allDown = false
        val kept = ValuationClient(http, root) { clock.now }.tables()
        clock.advance(7 * 3600)
        allDown = true
        assertEquals(kept, ValuationClient(http, root) { clock.now }.tables(), "The last copy with its own dates")
    }

    @Test
    fun industriesAreKeptThirtyDays() = runBlocking<Unit> {
        val clock = TestClock(taipei(2026, 12, 4, 18))
        val subject = ValuationClient(http, root) { clock.now }
        assertEquals(mapOf("2330" to "24", "6488" to "24"), subject.industries())
        clock.advance(30 * 86_400 - 1)
        subject.industries()
        assertEquals(2, http.calls.size)
        clock.advance(2)
        allDown = true
        assertEquals(mapOf("2330" to "24", "6488" to "24"), subject.industries(), "A failed refresh keeps the old list")
        assertEquals(3, http.calls.size)
        root.deleteRecursively()
        assertFailsWith<StoreError.Http> { ValuationClient(http, root) { clock.now }.industries() }
    }
}
