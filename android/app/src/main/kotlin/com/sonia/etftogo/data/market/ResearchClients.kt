package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.sources.DailyBar
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.sources.OfficialHistory
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.SwiftDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.math.ceil

// iPhone App/Member/OfficialHistoryClient.swift and App/OfficialPriceHistory.swift. HoldingsClient and ValuationClient
// are in their own files.

/**
 * Price history for 回測, 走勢 and 歷史績效 (iPhone `OfficialHistoryClient`). With a 富果 key saved it is 富果's adjusted
 * closes ([fugleBars]); without one, or when 富果 does not answer (a key that stopped working, a 429, a plan without
 * history), the exchanges' own monthly closes, cash dividends and ETF splits, cached under [root] and paced at one
 * request every [minIntervalMs]. Requests carry only the ETF code and dates.
 *
 * Files under [root] (the iPhone's layout): `<code>/<yyyy-MM>.json` and `<code>/market.txt`, `dividends/<market>-<year>.json`,
 * `splits.json`. [pause] is how the pacing waits (tests record it); [ticker] is the monotonic clock the pacing reads
 * (the iPhone paces on the real time, not on [clock]).
 */
class OfficialHistoryClient(
    private val http: MarketHttp,
    private val root: File,
    private val minIntervalMs: Long = 2000,
    private val clock: () -> Instant = Instant::now,
    private val fugleKeySaved: () -> Boolean = { false },
    private val fugleBars: suspend (String, Int) -> List<DailyBar> = { _, _ -> emptyList() },
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val ticker: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    companion object {
        /** Thrown when neither exchange has a single bar for the code. */
        const val NOT_FOUND = "找不到這檔的歷史資料"
        private const val DAY_SECONDS = 86_400L

        /** Midnight in Taipei on the first day of the month. */
        internal fun start(month: YearMonth): Instant = LocalDate.of(month.year, month.month, 1).atStartOfDay(TAIPEI).toInstant()

        /** Noon in Taipei on that day. */
        internal fun date(year: Int, month: Int, day: Int): Instant = LocalDate.of(year, month, day).atTime(12, 0).atZone(TAIPEI).toInstant()
    }

    @Serializable private data class CachedBars(val fetched: SwiftDate, val bars: List<DailyBar>)
    @Serializable private data class CachedDividends(val fetched: SwiftDate, val events: List<DividendEvent>)
    @Serializable private data class CachedSplits(val fetched: SwiftDate, val fromYear: Int, val events: List<SplitEvent>)

    /** When the next official request may start (on [ticker]); one limiter for every endpoint. */
    private var nextSlot = Long.MIN_VALUE
    private val paceLock = Mutex()

    /** Whether `history` asks 富果 first (a key is saved). What a result really came from is its `fromFugle`. */
    val usesFugle: Boolean get() = fugleKeySaved()

    /**
     * The same client reading the same files as if no key were saved (iPhone `DividendRecordLoader.refreshEstimate`'s
     * probe): the exchanges' record is read even with a 富果 key.
     */
    fun withoutFugle(): OfficialHistoryClient = OfficialHistoryClient(http, root, minIntervalMs, clock, { false }, fugleBars, pause, ticker)

    /** The months to read: `from` (or the listing month, when later) to `to`, capped at the current Taipei month. */
    private fun plan(from: YearMonth, to: YearMonth, listed: YearMonth?): List<YearMonth> {
        val last = minOf(to, YearMonth.of(clock()))
        var cursor = maxOf(from, listed ?: from)
        val months = mutableListOf<YearMonth>()
        while (cursor <= last) { months += cursor; cursor = cursor.next() }
        return months
    }

    /**
     * Bars from [from] to [to] (capped at the current Taipei month) with the dividends and splits that go with them.
     * [market] is "TWSE" or "TPEx"; null tries 上市 first, then 上櫃 when a month comes back empty. [listed] is the
     * listing month from the catalogue: earlier months are not asked for. Without it months are read newest first and
     * reading stops at three empty months in a row behind the bars (the fund was not listed yet). [progress] gets 0…1.
     * Thrown results are never cached; a failed refresh falls back to the copy on disk. 富果 is asked only with a key
     * saved and [fugle] true. When it fails for any reason but a cancellation, [fellBack] is called and the exchanges
     * are read instead: a key is never a prerequisite. The result's `fromFugle` says which of the two it is.
     */
    suspend fun history(
        symbol: String, market: String?, listed: YearMonth? = null, from: YearMonth, to: YearMonth,
        fugle: Boolean = true, fellBack: () -> Unit = {}, progress: (Double) -> Unit = {},
    ): SymbolHistory {
        if (!DataChecks.code(symbol)) throw AppDataError("ETF 代號格式不符。")
        val months = plan(from, to, listed)
        val firstMonth = months.firstOrNull() ?: return SymbolHistory(emptyList(), emptyList(), emptyList(), false)
        val last = months.last()

        if (fugle && fugleKeySaved()) {
            val span = (last.year - from.year) * 12 + last.month - from.month + 1
            val years = listOf(1, 3, 5, 10, 16).firstOrNull { it * 12 >= span - 1 } ?: 16
            try {
                val bars = fugleBars(symbol, years).filter { it.date >= from.key + "-01" && it.date <= last.key + "-31" }
                progress(1.0)
                return SymbolHistory(bars, emptyList(), emptyList(), suspect = false, fromFugle = true)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                // An invalid key, a 429, a plan without history: the exchanges have the data all the same.
                fellBack()
            }
        }

        val total = (months.size + (last.year - firstMonth.year + 1) + 1).toDouble()
        var done = 0.0
        var saved = savedMarket(symbol)
        var resolved = market ?: saved
        var misses = 0
        var emptyRun = 0
        val bars = mutableListOf<DailyBar>()
        // Newest first: a month the fund trades in settles an unknown market soonest, and the months before the
        // listing come last, where the stop rule ends them.
        for (month in months.reversed()) {
            currentCoroutineContext().ensureActive()
            val (found, foundMarket) = monthBars(symbol, month, resolved)
            if (resolved == null) {
                if (foundMarket != null) {
                    resolved = foundMarket
                } else {
                    // Three months with nothing on either exchange: not a code they know. Nothing was cached for it.
                    misses += 1
                    if (misses >= 3) throw AppDataError(NOT_FOUND)
                }
            }
            val known = resolved
            if (known != null && saved != known) { saveMarket(known, symbol); saved = known }
            bars += found
            done += 1; progress(done / total)
            if (found.isEmpty()) {
                emptyRun += 1
                // Behind the bars: before the listing. With no bars at all: six empty months is enough to give up.
                if (emptyRun >= (if (bars.isEmpty()) 6 else 3)) break
            } else {
                emptyRun = 0
            }
        }
        val exchange = resolved ?: throw AppDataError(NOT_FOUND)
        bars.sortBy { it.date }
        val firstYear = bars.firstOrNull()?.date?.take(4)?.toIntOrNull()
        if (firstYear == null) {
            progress(1.0)
            return SymbolHistory(bars, emptyList(), emptyList(), false)
        }

        // Dividends and splits only matter from the first bar on.
        val dividends = mutableListOf<DividendEvent>()
        for (year in firstYear..maxOf(firstYear, last.year)) {
            currentCoroutineContext().ensureActive()
            dividends += yearDividends(exchange, year).filter { it.symbol == symbol }
            done += 1; progress(minOf(1.0, done / total))
        }
        // 櫃買中心 has no split list; an unexplained jump there only marks the series as suspect.
        val splits = if (exchange != "TPEx") splitEvents(firstYear).filter { it.symbol == symbol } else emptyList()
        val suspect = OfficialHistory.suspectedSplits(bars, dividends, splits).isNotEmpty()
        progress(1.0)
        return SymbolHistory(bars, dividends, splits, suspect)
    }

    /**
     * Roughly how long [history] will spend downloading what is not on the phone yet, in seconds: 2 s for each request,
     * 8 s for each of 證交所's half-year dividend tables (they are slow to answer). 0 with a 富果 key. Only reads the
     * cache. Without a listing month it counts every month, so it can run high.
     */
    fun estimatedSeconds(symbol: String, market: String?, listed: YearMonth? = null, from: YearMonth, to: YearMonth): Int {
        if (!DataChecks.code(symbol) || fugleKeySaved()) return 0
        val months = plan(from, to, listed)
        val firstMonth = months.firstOrNull() ?: return 0
        val last = months.last()
        val now = clock()
        val known = market ?: savedMarket(symbol)
        var seconds = 0
        for (month in months) {
            val cached = read(monthFile(symbol, month), CachedBars.serializer())
            if (cached != null && isFresh(cached.fetched, start(month.next()), now)) continue
            seconds += 2
        }
        for (year in firstMonth.year..last.year) {
            val cached = read(dividendsFile(known ?: "TWSE", year), CachedDividends.serializer())
            if (cached != null && isFresh(cached.fetched, start(YearMonth(year + 1, 1)), now)) continue
            seconds += if (known == "TPEx") 2 else if (date(year, 7, 1) <= now) 16 else 8
        }
        if (known != "TPEx") {
            val cached = read(splitsFile, CachedSplits.serializer())
            var fresh = false
            if (cached != null && cached.fromYear <= firstMonth.year) fresh = isFresh(cached.fetched, Instant.MAX, now)
            if (!fresh) seconds += 2
        }
        return seconds
    }

    private fun monthFile(symbol: String, month: YearMonth) = File(File(root, symbol), "${month.key}.json")
    private fun dividendsFile(market: String, year: Int) = File(File(root, "dividends"), "$market-$year.json")
    private val splitsFile: File get() = File(root, "splits.json")

    // MARK: Months

    /**
     * One month of closes. A cached month is kept for good once it was fetched after the month ended; before that (the
     * current month) it is refetched when older than a day.
     */
    private suspend fun monthBars(symbol: String, month: YearMonth, market: String?): Pair<List<DailyBar>, String?> {
        val file = monthFile(symbol, month)
        val old = read(file, CachedBars.serializer())
        val now = clock()
        if (old != null && isFresh(old.fetched, start(month.next()), now)) return old.bars to market
        try {
            var found = market
            var bars = emptyList<DailyBar>()
            if (market != "TPEx") {
                bars = OfficialHistory.twseMonth(request(OfficialHistory.twseMonthURL(symbol, month).toString()))
                if (bars.isNotEmpty()) found = "TWSE"
            }
            if (market == "TPEx" || (market == null && bars.isEmpty())) {
                bars = OfficialHistory.tpexMonth(request(OfficialHistory.tpexMonthURL(symbol, month).toString()))
                if (bars.isNotEmpty()) found = "TPEx"
            }
            val prefix = month.key + "-"
            bars = bars.filter { it.date.startsWith(prefix) }
            // Empty on both exchanges with the market unknown: maybe not a real code, so no folder is made for it.
            if (found != null) write(file, CachedBars.serializer(), CachedBars(now, bars))
            return bars to found
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (old != null) return old.bars to market
            throw error
        }
    }

    private fun savedMarket(symbol: String): String? {
        val text = runCatching { File(File(root, symbol), "market.txt").readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return text.takeIf { it == "TWSE" || it == "TPEx" }
    }

    private fun saveMarket(market: String, symbol: String) {
        runCatching { atomicWrite(File(File(root, symbol), "market.txt"), market.toByteArray(Charsets.UTF_8)) }
    }

    // MARK: Dividends and splits

    /** Every cash dividend on one market in one calendar year (the endpoints are market-wide), cached per year. */
    private suspend fun yearDividends(market: String, year: Int): List<DividendEvent> {
        val file = dividendsFile(market, year)
        val old = read(file, CachedDividends.serializer())
        val now = clock()
        if (old != null && isFresh(old.fetched, start(YearMonth(year + 1, 1)), now)) return old.events
        try {
            val events = mutableListOf<DividendEvent>()
            // 證交所's table takes 15 s or more for a whole year, so it is asked for in halves.
            val halves = if (market == "TPEx") listOf(listOf(1, 1, 12, 31)) else listOf(listOf(1, 1, 6, 30), listOf(7, 1, 12, 31))
            for ((m0, d0, m1, d1) in halves) {
                val start = date(year, m0, d0)
                if (start > now) continue
                val end = minOf(date(year, m1, d1), now)
                events += if (market == "TPEx") {
                    OfficialHistory.tpexDividends(request(OfficialHistory.tpexDividendsURL(start, end).toString()))
                } else {
                    OfficialHistory.twseDividends(request(OfficialHistory.twseDividendsURL(start, end).toString()))
                }
            }
            write(file, CachedDividends.serializer(), CachedDividends(now, events))
            return events
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (old != null) return old.events
            throw error
        }
    }

    /** 證交所's ETF splits from `fromYear` to today in one request, refetched when older than a day. */
    private suspend fun splitEvents(fromYear: Int): List<SplitEvent> {
        val file = splitsFile
        val cached = read(file, CachedSplits.serializer())
        val old = cached?.takeIf { it.fromYear <= fromYear }
        val now = clock()
        if (old != null && isFresh(old.fetched, Instant.MAX, now)) return old.events
        try {
            val year = minOf(fromYear, cached?.fromYear ?: fromYear)
            val events = OfficialHistory.splits(request(OfficialHistory.splitsURL(date(year, 1, 1), now).toString()))
            write(file, CachedSplits.serializer(), CachedSplits(now, year, events))
            return events
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (old != null) return old.events
            throw error
        }
    }

    // MARK: Pacing, dates and files

    /** At least [minIntervalMs] between the starts of two official requests, whoever asks. */
    private suspend fun request(url: String): ByteArray {
        val wait = paceLock.withLock {
            val now = ticker()
            val slot = maxOf(now, nextSlot)
            nextSlot = slot + minIntervalMs
            slot - now
        }
        if (wait > 0) pause(wait)
        return http.get(url)
    }

    /** Fetched after the period ended (nothing more will come), or less than a day ago. */
    private fun isFresh(fetched: Instant, completeAt: Instant, now: Instant): Boolean =
        fetched >= completeAt || now.epochSecond - fetched.epochSecond < DAY_SECONDS

    private fun <T> read(file: File, serializer: KSerializer<T>): T? =
        if (!file.exists()) null else runCatching { CoreJson.decode(serializer, file.readBytes()) }.getOrNull()

    /** The cache is best effort: a failed write only means the next run downloads again. */
    private fun <T> write(file: File, serializer: KSerializer<T>, value: T) {
        runCatching { atomicWrite(file, CoreJson.json.encodeToString(serializer, value).toByteArray(Charsets.UTF_8)) }
    }
}

/** Writes through a temporary file beside [file], creating its folder. */
internal fun atomicWrite(file: File, bytes: ByteArray) {
    file.parentFile?.mkdirs()
    val temp = File(file.parentFile, file.name + ".tmp")
    temp.writeBytes(bytes)
    Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/**
 * 走勢、歷史績效 and 三檔比較 without a 富果 key (iPhone `OfficialPriceHistory`): the exchanges' daily closes, cash
 * dividends and ETF splits ([OfficialHistoryClient]) turned into an adjusted [PriceHistory] (`OfficialHistory.adjustedCloses`).
 * With a key saved the client asks 富果 first and falls back to the exchanges when 富果 does not answer.
 */
object OfficialPriceHistory {
    /** The history's source when it was built from the exchanges' data. */
    const val SOURCE = "證交所／櫃買中心日收盤，依官方除息與分割資料還原"
    const val FUGLE_SOURCE = "富果還原日收盤價"
    /** Added to the source when a close jumps in a way no dividend or known split explains. */
    const val SUSPECT_NOTE = "有一段價格跳動無法用除息或分割解釋，可能少了分割資料"
    /** The spans 歷史績效 offers: the exchanges' data is read a month at a time, so the longest wait stays bearable. */
    val officialYears = listOf(1, 3, 5, 10)
    val fugleYears = listOf(1, 3, 5, 10, 16)

    /** The history from what the client returned. 富果's bars are adjusted already; the exchanges' are adjusted here. */
    fun make(symbol: String, history: SymbolHistory, today: String): PriceHistory {
        val points = if (history.fromFugle) OfficialHistory.adjustedCloses(history.bars, emptyList(), emptyList())
            else OfficialHistory.adjustedCloses(history.bars, history.dividends, history.splits)
        var source = if (history.fromFugle) FUGLE_SOURCE else SOURCE
        if (history.suspect && !history.fromFugle) source += "（$SUSPECT_NOTE）"
        val value = PriceHistory(symbol, true, points.filter { it.date <= today }, today, source)
        value.validate()
        return value
    }

    /** From the same month [years] back to the current Taipei month. */
    fun window(years: Int, now: Instant = Instant.now()): Pair<YearMonth, YearMonth> {
        val to = YearMonth.of(now)
        var from = to
        repeat(maxOf(years, 1) * 12) { from = from.previous() }
        return from to to
    }

    /** The listing month from the catalogue, so months before it are not asked for. */
    fun listed(fund: Fund?): YearMonth? = fund?.listingDate?.let { DataChecks.date(it) }?.let { YearMonth.of(it) }

    /** Downloads what is not on the phone yet and builds the history; 三檔比較 and [PriceHistoryLoader] use it. */
    suspend fun load(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient, progress: (Double) -> Unit = {}): PriceHistory {
        val (from, to) = window(years)
        val raw = client.history(symbol, fund?.market, listed(fund), from, to, progress = progress)
        return make(symbol, raw, DataChecks.day())
    }

    /** The plain closes, cash dividends and splits (never 富果's adjusted bars), for 填息 and 殖利率歷史位置. */
    suspend fun record(symbol: String, fund: Fund?, years: Int, client: OfficialHistoryClient, progress: (Double) -> Unit = {}): SymbolHistory {
        val (from, to) = window(years)
        return client.history(symbol, fund?.market, listed(fund), from, to, fugle = false, progress = progress)
    }

    /** The wait before a download, from [OfficialHistoryClient.estimatedSeconds]. */
    fun waitText(seconds: Int?): String? {
        if (seconds == null) return null
        if (seconds <= 0) return "資料已經在手機裡。"
        if (seconds < 60) return "第一次下載不到 1 分鐘。"
        return "第一次下載大約 ${ceil(seconds / 60.0).toInt()} 分鐘，之後會快很多。"
    }

    /** What went wrong, in the app's words. */
    fun message(error: Throwable): String {
        if (error is AppDataError && error.text == OfficialHistoryClient.NOT_FOUND) return "找不到這檔的歷史資料。"
        // iPhone: a URLError (no answer at all).
        if (error is IOException) return "目前取不到官方資料，稍後再試。"
        return failureText(error)
    }
}

/**
 * One screen's download of a fund's adjusted history (iPhone `PriceHistoryLoader`): progress, the expected wait and the
 * result. A result is kept for the rest of the app's run ([cached]), but saved with the records only through [start]'s
 * `save`, so browsing funds does not fill the backup with price series. [io] is where the download and the file reads
 * run (tests pass their own).
 */
class PriceHistoryLoader(
    private val client: OfficialHistoryClient,
    private val scope: CoroutineScope,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    companion object {
        private val kept = ConcurrentHashMap<String, PriceHistory>()
        /** The adjusted history built on this run for a code, if any. */
        fun cached(symbol: String): PriceHistory? = kept[symbol]
        internal fun forgetAll() = kept.clear()
    }

    private val _history = MutableStateFlow<PriceHistory?>(null); val history: StateFlow<PriceHistory?> = _history.asStateFlow()
    private val _running = MutableStateFlow(false); val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _progress = MutableStateFlow(0.0); val progress: StateFlow<Double> = _progress.asStateFlow()
    private val _error = MutableStateFlow<String?>(null); val error: StateFlow<String?> = _error.asStateFlow()
    /** Seconds still to download for the last span asked about; null until worked out. */
    private val _estimate = MutableStateFlow<Int?>(null); val estimate: StateFlow<Int?> = _estimate.asStateFlow()
    private var job: Job? = null
    @Volatile private var runID = 0

    /** Reads the cache only (no network) to see how long [years] would take. */
    suspend fun refreshEstimate(symbol: String, fund: Fund?, years: Int) {
        val (from, to) = OfficialPriceHistory.window(years)
        _estimate.value = withContext(io) { client.estimatedSeconds(symbol, fund?.market, OfficialPriceHistory.listed(fund), from, to) }
    }

    /** Starts a download, replacing one under way. [save]: also put the result in the records (「更新歷史績效」). */
    fun start(symbol: String, fund: Fund?, years: Int, save: ((PriceHistory) -> Unit)? = null) {
        job?.cancel()
        val id = ++runID
        _running.value = true; _progress.value = 0.0; _error.value = null
        job = scope.launch {
            try {
                val value = withContext(io) { OfficialPriceHistory.load(symbol, fund, years, client) { report(id, it) } }
                if (id != runID) return@launch
                kept[symbol] = value
                _history.value = value
                save?.invoke(value)
                _running.value = false
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (id != runID) return@launch
                _running.value = false
                _error.value = OfficialPriceHistory.message(error)
            }
        }
    }

    /** Stops a download (leaving the page): what finished is cached on the phone for the next try. */
    fun cancel() {
        job?.cancel(); job = null
        runID += 1
        _running.value = false
    }

    private fun report(id: Int, value: Double) {
        if (id != runID || !_running.value) return
        _progress.value = maxOf(_progress.value, minOf(1.0, value))
    }
}

/**
 * The plain closes and dividends behind 填息天數, 近 12 個月配息率 (a year) and 殖利率歷史位置 (three years), for one
 * screen (iPhone `DividendRecordLoader`). Like [PriceHistoryLoader] it keeps the result for the app's run and saves
 * nothing with the records.
 */
class DividendRecordLoader(
    private val client: OfficialHistoryClient,
    private val scope: CoroutineScope,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    companion object {
        private val kept = ConcurrentHashMap<String, SymbolHistory>()
        private fun key(symbol: String, years: Int) = "$symbol#$years"
        internal fun forgetAll() = kept.clear()
    }

    private val _record = MutableStateFlow<SymbolHistory?>(null); val record: StateFlow<SymbolHistory?> = _record.asStateFlow()
    private val _running = MutableStateFlow(false); val running: StateFlow<Boolean> = _running.asStateFlow()
    private val _progress = MutableStateFlow(0.0); val progress: StateFlow<Double> = _progress.asStateFlow()
    private val _error = MutableStateFlow<String?>(null); val error: StateFlow<String?> = _error.asStateFlow()
    /** Seconds still to download for the last span asked about; null until worked out. */
    private val _estimate = MutableStateFlow<Int?>(null); val estimate: StateFlow<Int?> = _estimate.asStateFlow()
    private var job: Job? = null
    @Volatile private var runID = 0

    /** The record read on this run for [years], without starting anything. */
    fun show(symbol: String, years: Int) {
        kept[key(symbol, years)]?.let { _record.value = it }
    }

    /**
     * Reads the cache only (no network) to see how long [years] would take. The exchanges' record is read even with a
     * 富果 key, so the estimate is worked out as if there were none.
     */
    suspend fun refreshEstimate(symbol: String, fund: Fund?, years: Int) {
        val (from, to) = OfficialPriceHistory.window(years)
        val probe = client.withoutFugle()
        _estimate.value = withContext(io) { probe.estimatedSeconds(symbol, fund?.market, OfficialPriceHistory.listed(fund), from, to) }
    }

    /** Starts reading [years] of the fund's official record (a year of it is usually on the phone after 走勢). */
    fun start(symbol: String, fund: Fund?, years: Int = 1) {
        kept[key(symbol, years)]?.let { _record.value = it; return }
        job?.cancel()
        val id = ++runID
        _running.value = true; _progress.value = 0.0; _error.value = null
        job = scope.launch {
            try {
                val value = withContext(io) { OfficialPriceHistory.record(symbol, fund, years, client) { report(id, it) } }
                if (id != runID) return@launch
                kept[key(symbol, years)] = value
                _record.value = value
                _running.value = false
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (id != runID) return@launch
                _running.value = false
                _error.value = OfficialPriceHistory.message(error)
            }
        }
    }

    fun cancel() {
        job?.cancel(); job = null
        runID += 1
        _running.value = false
    }

    private fun report(id: Int, value: Double) {
        if (id != runID || !_running.value) return
        _progress.value = maxOf(_progress.value, minOf(1.0, value))
    }
}
