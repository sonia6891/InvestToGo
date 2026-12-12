package com.sonia.etftogo.core.sources

import com.sonia.etftogo.core.analytics.StockValuation
import com.sonia.etftogo.core.analytics.ValueMetrics
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.swiftDescription
import com.sonia.etftogo.core.support.swiftDouble
import com.sonia.etftogo.core.support.swiftTrimAll
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.net.URI

/**
 * Port of PocketCore Sources/ValuationCore.swift. The exchanges' free open data behind 價值 and 產業分布: the daily
 * 個股本益比、殖利率及股價淨值比 tables (證交所 BWIBBU_ALL, 櫃買中心 上櫃個股本益比分析) and the listed-company lists with each
 * company's industry (證交所 t187ap03_L, 櫃買中心 mopsfin_t187ap03_O). Requests carry nothing about the person.
 */
object ValuationCore {
    val twseURL = URI("https://openapi.twse.com.tw/v1/exchangeReport/BWIBBU_ALL")
    val tpexURL = URI("https://www.tpex.org.tw/openapi/v1/tpex_mainboard_peratio_analysis")
    val twseCompaniesURL = URI("https://openapi.twse.com.tw/v1/opendata/t187ap03_L")
    val tpexCompaniesURL = URI("https://www.tpex.org.tw/openapi/v1/mopsfin_t187ap03_O")

    /** One exchange's table: stock code → figures, and the trading day it is for (null when the rows do not say). */
    data class Table(val date: String?, val stocks: Map<String, StockValuation>)

    /** 證交所: Code, PEratio, DividendYield, PBratio and Date (ROC, "1151204"). A blank or "-" cell is null. */
    fun decodeTWSE(bytes: ByteArray): Table =
        table(bytes, "上市本益比資料", listOf("Code"), listOf("PEratio"), listOf("DividendYield"), listOf("PBratio"))

    /**
     * 櫃買中心: SecuritiesCompanyCode, PriceEarningRatio, YieldRatio, PriceBookRatio and Date. The other spellings are
     * accepted too, so a renamed column does not lose the whole table.
     */
    fun decodeTPEx(bytes: ByteArray): Table =
        table(bytes, "上櫃本益比資料", listOf("SecuritiesCompanyCode", "Code"), listOf("PriceEarningRatio", "PEratio"),
            listOf("YieldRatio", "DividendYield"), listOf("PriceBookRatio", "PBratio"))

    /**
     * Stock code → industry code ("24") from 證交所's list (公司代號, 產業別) or 櫃買中心's (SecuritiesCompanyCode,
     * SecuritiesIndustryCode).
     */
    fun decodeCompanies(bytes: ByteArray, market: String): Map<String, String> {
        val keys = if (market == "TPEx") "SecuritiesCompanyCode" to "SecuritiesIndustryCode" else "公司代號" to "產業別"
        val rows = DataChecks.jsonRows(bytes) ?: throw AppDataError(if (market == "TPEx") "上櫃公司名單格式不符。" else "上市公司名單格式不符。")
        val out = linkedMapOf<String, String>()
        for (row in rows) {
            val raw = text(row, listOf(keys.first)) ?: continue
            val code = ValueMetrics.key(raw) ?: continue
            val industry = text(row, listOf(keys.second)) ?: continue
            out[code] = industry
        }
        if (rows.isNotEmpty() && out.isEmpty()) throw AppDataError(if (market == "TPEx") "上櫃公司名單欄位不符。" else "上市公司名單欄位不符。")
        return out
    }

    /** The industry codes both exchanges use, as their lists name them. */
    val industries: Map<String, String> = mapOf(
        "01" to "水泥工業", "02" to "食品工業", "03" to "塑膠工業", "04" to "紡織纖維", "05" to "電機機械", "06" to "電器電纜",
        "08" to "玻璃陶瓷", "09" to "造紙工業", "10" to "鋼鐵工業", "11" to "橡膠工業", "12" to "汽車工業", "14" to "建材營造",
        "15" to "航運業", "16" to "觀光餐旅", "17" to "金融保險", "18" to "貿易百貨", "19" to "綜合", "20" to "其他業",
        "21" to "化學工業", "22" to "生技醫療業", "23" to "油電燃氣業", "24" to "半導體業", "25" to "電腦及週邊設備業",
        "26" to "光電業", "27" to "通信網路業", "28" to "電子零組件業", "29" to "電子通路業", "30" to "資訊服務業",
        "31" to "其他電子業", "32" to "文化創意業", "33" to "農業科技業", "34" to "電子商務", "35" to "綠能環保",
        "36" to "數位雲端", "37" to "運動休閒", "38" to "居家生活", "80" to "管理股票", "91" to "存託憑證",
    )

    /** The industry's name; a code missing from the table is 其他業 like the exchanges' own catch-all. */
    fun industryName(code: String): String = industries[code] ?: "其他業"

    // Parsing

    private fun table(bytes: ByteArray, what: String, code: List<String>, pe: List<String>, yield: List<String>, pb: List<String>): Table {
        val rows = DataChecks.jsonRows(bytes) ?: throw AppDataError("${what}格式不符。")
        val stocks = linkedMapOf<String, StockValuation>()
        var date: String? = null
        for (row in rows) {
            val raw = text(row, code) ?: continue
            val symbol = ValueMetrics.key(raw) ?: continue
            stocks[symbol] = StockValuation(number(row, pe), number(row, pb), number(row, yield))
            if (date == null) text(row, listOf("Date"))?.let { date = DataChecks.rocDay(it) }
        }
        if (rows.isNotEmpty() && stocks.isEmpty()) throw AppDataError("${what}欄位不符。")
        return Table(date, stocks)
    }

    /**
     * The first of [keys] with a non-empty value; numbers come back as their text (`"\(raw)"` of the NSNumber on iPhone:
     * whole numbers without a fraction, true and false as 1 and 0).
     */
    private fun text(row: JsonObject, keys: List<String>): String? {
        for (key in keys) {
            val raw = row[key] as? JsonPrimitive ?: continue
            if (raw is JsonNull) continue
            val value = when {
                raw.isString -> raw.content
                raw.booleanOrNull != null -> if (raw.booleanOrNull == true) "1" else "0"
                raw.content.toLongOrNull() != null -> raw.content.toLong().toString()
                else -> raw.doubleOrNull?.let { d ->
                    if (d.isFinite() && d == Math.rint(d) && kotlin.math.abs(d) < 1e15) d.toLong().toString() else swiftDescription(d)
                } ?: raw.content
            }.swiftTrimAll()
            if (value.isNotEmpty()) return value
        }
        return null
    }

    private fun number(row: JsonObject, keys: List<String>): Double? {
        val value = text(row, keys) ?: return null
        val number = swiftDouble(value.replace(",", "")) ?: return null
        return if (number.isFinite() && number >= 0) number else null
    }
}
