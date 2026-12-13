package com.sonia.etftogo.core.analytics

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.ExposureRow
import com.sonia.etftogo.core.models.FundComponent
import com.sonia.etftogo.core.sources.ValuationCore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Port of IndustryExposureTests.swift. */
class IndustryExposureTests {
    private fun json(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    @Test fun breakdownGroupsByIndustryAndKeepsUnknownApart() {
        val rows = listOf(
            ExposureRow("2330", "台積電", 600.0, setOf("0050")),
            ExposureRow("2454", "聯發科", 200.0, setOf("0050")),
            ExposureRow("2881 TT", "富邦金", 150.0, setOf("0056")),
            ExposureRow("AAPL US", "Apple", 50.0, setOf("00646")),
            ExposureRow("9999", "零", 0.0, setOf("0050")),
        )
        val industry = mapOf("2330" to "24", "2454" to "24", "2881" to "17")
        val shares = IndustryExposure.breakdown(rows) { code -> industry[code]?.let(ValuationCore::industryName) }
        assertEquals(listOf("半導體業", "金融保險", IndustryExposure.unknown), shares.map { it.name })
        assertEquals(800.0, shares[0].value, 1e-9)
        assertEquals(2, shares[0].stocks)
        assertEquals(50.0, shares[2].value, 1e-9)
    }

    @Test fun stockLookupInvertsTheSavedHoldings() {
        val components = mapOf(
            "0050" to ComponentSnapshot("0050", "2026-12-04", listOf(FundComponent("2330", "台積電", 58.0), FundComponent("2317", "鴻海", 5.0))),
            "0056" to ComponentSnapshot("0056", "2026-12-03", listOf(FundComponent("2317 TT", "鴻海", 2.0), FundComponent("2317", null, 1.0))),
            "00878" to ComponentSnapshot("00878", "2026-12-04", listOf(FundComponent("2330", null, 1.0))),
        )
        val byCode = StockLookup.search("2317", components)
        assertEquals("2317", byCode.firstOrNull()?.symbol)
        assertEquals("鴻海", byCode.firstOrNull()?.name)
        assertEquals(listOf("0050", "0056"), byCode.firstOrNull()?.holders?.map { it.fund })
        assertEquals(3.0, byCode.firstOrNull()?.holders?.lastOrNull()?.weight ?: 0.0, 1e-9, "Two lines of one fund are summed")
        assertEquals("2026-12-03", byCode.firstOrNull()?.holders?.lastOrNull()?.date)
        val byName = StockLookup.search("台積", components)
        assertEquals(listOf("2330"), byName.map { it.symbol })
        assertEquals(listOf("0050"), byName.firstOrNull()?.holders?.map { it.fund }, "A line without a name is found by code only")
        assertEquals(listOf("0050", "00878"), StockLookup.search("2330", components).firstOrNull()?.holders?.map { it.fund })
        assertTrue(StockLookup.search("  ", components).isEmpty())
        assertTrue(StockLookup.search("2", components).isEmpty(), "One character is too short for a code prefix")
    }

    @Test fun decodesTheExchangeValuationTables() {
        val twse = ValuationCore.decodeTWSE(json("""
        [{"Date":"1151204","Code":"2330","Name":"台積電","PEratio":"24.50","DividendYield":"1.35","PBratio":"6.80"},
         {"Date":"1151204","Code":"2409","Name":"友達","PEratio":"","DividendYield":"0.00","PBratio":"0.75"},
         {"Date":"1151204","Code":"","Name":"空白","PEratio":"1","DividendYield":"1","PBratio":"1"}]
        """))
        assertEquals("2026-12-04", twse.date)
        assertEquals(StockValuation(24.5, 6.8, 1.35), twse.stocks["2330"])
        assertEquals(StockValuation(null, 0.75, 0.0), twse.stocks["2409"])
        assertEquals(2, twse.stocks.size)
        val tpex = ValuationCore.decodeTPEx(json("""
        [{"Date":"1151204","SecuritiesCompanyCode":"6488","CompanyName":"環球晶","PriceEarningRatio":"18.2","YieldRatio":"3.1","PriceBookRatio":"2.4"}]
        """))
        assertEquals(StockValuation(18.2, 2.4, 3.1), tpex.stocks["6488"])
        assertFailsWith<Exception> { ValuationCore.decodeTWSE(json("{\"stat\":\"error\"}")) }
        assertFailsWith<Exception>("Rows without the columns are not an empty table") { ValuationCore.decodeTPEx(json("[{\"x\":\"1\"}]")) }
        assertEquals(0, ValuationCore.decodeTWSE(json("[]")).stocks.size)
    }

    @Test fun decodesTheCompanyLists() {
        val twse = ValuationCore.decodeCompanies(json("""
        [{"公司代號":"2330","公司簡稱":"台積電","產業別":"24"},{"公司代號":"1101","公司簡稱":"台泥","產業別":"01"}]
        """), "TWSE")
        assertEquals(mapOf("2330" to "24", "1101" to "01"), twse)
        val tpex = ValuationCore.decodeCompanies(json("""
        [{"SecuritiesCompanyCode":"6488","CompanyAbbreviation":"環球晶","SecuritiesIndustryCode":"24"}]
        """), "TPEx")
        assertEquals(mapOf("6488" to "24"), tpex)
        assertFailsWith<Exception> { ValuationCore.decodeCompanies(json("[{\"x\":\"1\"}]"), "TWSE") }
        assertEquals("半導體業", ValuationCore.industryName("24"))
        assertEquals("其他業", ValuationCore.industryName("77"))
    }
}
