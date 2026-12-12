package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.analytics.StockValuation
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant

// STUBS: the signatures screens code against. Bodies are filled by the data-layer port (iPhone
// App/Member/OfficialHistoryClient.swift, App/OfficialPriceHistory.swift, App/Member/HoldingsClient.swift,
// App/ValueAnalysisView.swift `ValuationClient`).

/** The exchanges' month files, dividends and splits, cached and paced (iPhone `OfficialHistoryClient`). */
class OfficialHistoryClient(
    private val http: MarketHttp,
    private val root: File,
    private val minIntervalMs: Long = 2000,
    private val clock: () -> Instant = Instant::now,
    private val fugleKeySaved: () -> Boolean = { false },
    private val fugleBars: suspend (String, Int) -> List<DailyBar> = { _, _ -> emptyList() },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    companion object { const val NOT_FOUND = "找不到這檔的歷史資料" }

    val usesFugle: Boolean get() = fugleKeySaved()

    suspend fun history(
        symbol: String, market: String?, listed: YearMonth? = null, from: YearMonth, to: YearMonth,
        fugle: Boolean = true, fellBack: () -> Unit = {}, progress: (Double) -> Unit = {},
    ): SymbolHistory = throw AppDataError(NOT_FOUND)

    fun estimatedSeconds(symbol: String, market: String?, listed: YearMonth? = null, from: YearMonth, to: YearMonth): Int = 0
}

/** Adjusted histories from the exchanges' data (iPhone `OfficialPriceHistory`). */
object OfficialPriceHistory {
    const val SOURCE = "證交所／櫃買中心日收盤，依官方除息與分割資料還原"
    const val FUGLE_SOURCE = "富果還原日收盤價"
    const val SUSPECT_NOTE = "有一段價格跳動無法用除息或分割解釋，可能少了分割資料"
    val officialYears = listOf(1, 3, 5, 10)
    val fugleYears = listOf(1, 3, 5, 10, 16)

    fun make(symbol: String, history: SymbolHistory, today: String): PriceHistory = throw AppDataError(OfficialHistoryClient.NOT_FOUND)
    fun window(years: Int, now: Instant = Instant.now()): Pair<YearMonth, YearMonth> { val to = YearMonth.of(now); return to to to }
    fun listed(fund: Fund?): YearMonth? = null
    suspend fun load(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient, progress: (Double) -> Unit = {}): PriceHistory =
        throw AppDataError(OfficialHistoryClient.NOT_FOUND)
    suspend fun record(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient, progress: (Double) -> Unit = {}): SymbolHistory =
        throw AppDataError(OfficialHistoryClient.NOT_FOUND)
    fun waitText(seconds: Int?): String? = null
    fun message(error: Throwable): String = failureText(error)
}

/**
 * One screen's download of a fund's adjusted history (iPhone `PriceHistoryLoader`): progress, the expected wait and the
 * result; kept for the app's run ([cached]); saved with the records only through [start]'s `save`.
 */
class PriceHistoryLoader(private val client: OfficialHistoryClient, private val scope: CoroutineScope) {
    companion object { fun cached(symbol: String): PriceHistory? = null }
    private val _history = MutableStateFlow<PriceHistory?>(null); val history: StateFlow<PriceHistory?> = _history.asStateFlow()
    private val _running = MutableStateFlow(false); val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _progress = MutableStateFlow(0.0); val progress: StateFlow<Double> = _progress.asStateFlow()
    private val _error = MutableStateFlow<String?>(null); val error: StateFlow<String?> = _error.asStateFlow()
    private val _estimate = MutableStateFlow<Int?>(null); val estimate: StateFlow<Int?> = _estimate.asStateFlow()

    suspend fun refreshEstimate(symbol: String, fund: Fund?, years: Int) {}
    /** [save]: also put the result in the records (「更新歷史績效」). */
    fun start(symbol: String, fund: Fund?, years: Int, save: ((PriceHistory) -> Unit)? = null) {}
    fun cancel() {}
}

/** The plain closes and dividends behind 填息 and 殖利率歷史位置 (iPhone `DividendRecordLoader`). */
class DividendRecordLoader(private val client: OfficialHistoryClient, private val scope: CoroutineScope) {
    private val _record = MutableStateFlow<SymbolHistory?>(null); val record: StateFlow<SymbolHistory?> = _record.asStateFlow()
    private val _running = MutableStateFlow(false); val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _progress = MutableStateFlow(0.0); val progress: StateFlow<Double> = _progress.asStateFlow()
    private val _error = MutableStateFlow<String?>(null); val error: StateFlow<String?> = _error.asStateFlow()
    private val _estimate = MutableStateFlow<Int?>(null); val estimate: StateFlow<Int?> = _estimate.asStateFlow()

    fun show(symbol: String, years: Int) {}
    suspend fun refreshEstimate(symbol: String, fund: Fund?, years: Int) {}
    fun start(symbol: String, fund: Fund?, years: Int = 1) {}
    fun cancel() {}
}

/** An ETF's holdings from its fund company's own page, or 富果 with a key (iPhone `HoldingsClient`). */
class HoldingsClient(
    private val http: MarketHttp,
    private val root: File,
    private val prefs: KeyValueStore,
    private val minIntervalMs: Long = 500,
    private val clock: () -> Instant = Instant::now,
    private val fugleKeySaved: () -> Boolean = { false },
    private val fugle: suspend (String) -> ComponentSnapshot = { throw AppDataError(UNAVAILABLE) },
    private val deviceOffline: () -> Boolean = { false },
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    companion object {
        const val UNSUPPORTED = "這家投信暫不支援"
        const val UNAVAILABLE = "暫時取不到，稍後再試"
        fun unsupportedMessage(fundName: String): String = UNSUPPORTED
        fun isSupported(symbol: String, fundName: String? = null, fundType: String? = null): Boolean = false
    }

    suspend fun components(symbol: String, fundName: String, fundType: String? = null): ComponentSnapshot = throw AppDataError(UNAVAILABLE)
}

/** The exchanges' P/E, yield and P/B tables and the companies' industries, cached (iPhone `ValuationClient`). */
class ValuationClient(private val http: MarketHttp, private val root: File, private val clock: () -> Instant = Instant::now) {
    /** `missing` names an exchange that did not answer that time: its stocks are not in `stocks`, never guessed. */
    data class Tables(val fetched: Instant, val twseDate: String?, val tpexDate: String?, val stocks: Map<String, StockValuation>, val missing: List<String>)

    suspend fun tables(): Tables = throw AppDataError("目前取不到官方資料，稍後再試。")
    suspend fun industries(): Map<String, String> = emptyMap()
}
