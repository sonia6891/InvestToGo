package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.analytics.StockValuation
import com.sonia.etftogo.core.sources.ValuationCore
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.SwiftDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * The exchanges' daily 個股本益比、殖利率及股價淨值比 tables and listed-company industries (core `ValuationCore`), cached
 * under [root] (iPhone `ValuationClient`, App/ValueAnalysisView.swift): the tables for a few hours (they change once a
 * trading day), the industries for a month. Requests carry nothing about the person.
 */
class ValuationClient(private val http: MarketHttp, private val root: File, private val clock: () -> Instant = Instant::now) {
    /** `missing` names an exchange that did not answer that time: its stocks are not in `stocks`, never guessed. */
    data class Tables(val fetched: Instant, val twseDate: String?, val tpexDate: String?, val stocks: Map<String, StockValuation>, val missing: List<String>)

    @Serializable private data class TablesFile(
        val fetched: SwiftDate,
        val twseDate: String? = null,
        val tpexDate: String? = null,
        val stocks: Map<String, StockValuation>,
        val missing: List<String>,
    )

    @Serializable private data class Companies(val fetched: SwiftDate, val industries: Map<String, String>)

    /**
     * The latest tables. A copy younger than six hours is used as it is (one hour when an exchange was missing). When
     * neither exchange answers, the last copy is returned with its own dates; without one, it throws.
     */
    suspend fun tables(): Tables {
        val file = File(root, "tables.json")
        val old = read(file, TablesFile.serializer())?.let { Tables(it.fetched, it.twseDate, it.tpexDate, it.stocks, it.missing) }
        val now = clock()
        val life = if (old?.missing?.isNotEmpty() == true) 3600L else 6 * 3600L
        if (old != null && Duration.between(old.fetched, now).seconds < life) return old
        val stocks = LinkedHashMap<String, StockValuation>()
        val missing = mutableListOf<String>()
        var twseDate: String? = null
        var tpexDate: String? = null
        try {
            val table = ValuationCore.decodeTWSE(http.get(ValuationCore.twseURL.toString()))
            twseDate = table.date
            table.stocks.forEach { (k, v) -> stocks.putIfAbsent(k, v) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            missing += "上市"
        }
        try {
            val table = ValuationCore.decodeTPEx(http.get(ValuationCore.tpexURL.toString()))
            tpexDate = table.date
            table.stocks.forEach { (k, v) -> stocks.putIfAbsent(k, v) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            missing += "上櫃"
        }
        if (stocks.isEmpty()) return old ?: throw AppDataError("暫時取不到證交所、櫃買中心的個股資料，稍後再試。")
        val value = Tables(now, twseDate, tpexDate, stocks, missing)
        write(file, TablesFile.serializer(), TablesFile(value.fetched, value.twseDate, value.tpexDate, value.stocks, value.missing))
        return value
    }

    /** Stock code → industry code, from both exchanges' company lists, refreshed once a month. */
    suspend fun industries(): Map<String, String> {
        val file = File(root, "industries.json")
        val old = read(file, Companies.serializer())
        val now = clock()
        if (old != null && Duration.between(old.fetched, now).seconds < 30 * 86_400L) return old.industries
        try {
            val codes = LinkedHashMap(ValuationCore.decodeCompanies(http.get(ValuationCore.twseCompaniesURL.toString()), "TWSE"))
            val otc = ValuationCore.decodeCompanies(http.get(ValuationCore.tpexCompaniesURL.toString()), "TPEx")
            otc.forEach { (k, v) -> codes.putIfAbsent(k, v) }
            write(file, Companies.serializer(), Companies(now, codes))
            return codes
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (old != null) return old.industries
            throw error
        }
    }

    private fun <T> read(file: File, serializer: KSerializer<T>): T? =
        if (!file.exists()) null else runCatching { CoreJson.decode(serializer, file.readBytes()) }.getOrNull()

    /** Best effort, like the history cache: a failed write only means the next visit downloads again. */
    private fun <T> write(file: File, serializer: KSerializer<T>, value: T) {
        runCatching { atomicWrite(file, CoreJson.json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8)) }
    }
}
