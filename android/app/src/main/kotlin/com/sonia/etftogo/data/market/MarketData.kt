package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.OPEN_DATA_SOURCE
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.core.sources.CatalogAPI
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.sources.OpenData
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.data.AppData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToLong

/**
 * The ETF list, the exchanges' daily closes, the official dividend notices and quotes (iPhone `PortfolioStore`'s
 * `catalog`/`daily`/`official`, `refreshCatalog`, `refreshDaily`, `refreshOfficial`, `refresh(symbols:)`, `quote(_:)`).
 * Cached beside the records as on iPhone: `portfolio.json.catalog`, `.official`, `.daily`. Screens read the StateFlows
 * and call the suspend functions from their own scope; nothing here touches Compose.
 *
 * 富果 is used only when the viewer saved a key ([keys]); otherwise every price is the exchanges' published close.
 */
class MarketData(
    root: File,
    val http: MarketHttp,
    val keys: FugleKeyStore,
    private val data: AppData,
    private val clock: () -> Instant = Instant::now,
    /** `--ui-testing`: no automatic downloads, never waits on the network (iPhone `OfficialPriceHistory.automatic`). */
    val testing: Boolean = false,
    /** `--ui-testing --offline`. */
    val forcedOffline: Boolean = false,
    /** The bundled last closes (App/Resources/market-data.json), or null. */
    private val bundled: MarketSnapshot? = null,
) {
    private val base = File(root, "ETFToGo/portfolio.json")
    private fun side(ext: String) = File(base.path + ".$ext")

    val fugle = FugleClient(http, keys)

    /** 盤中即時 with the viewer's 富果 key (iPhone `store.live`); null until AppStore sets it up. */
    var live: LiveFeed? = null
    private val noLive = MutableStateFlow<Map<String, Quote>>(emptyMap())
    /** This session's streamed and polled prices; screens collect it so a new price redraws them. */
    val liveQuotes: StateFlow<Map<String, Quote>> get() = live?.quotes ?: noLive

    private val _catalog = MutableStateFlow(CatalogSnapshot.bundled())
    /** The ETF list (bundled until a refresh or the cached copy is read). */
    val catalog: StateFlow<CatalogSnapshot?> = _catalog.asStateFlow()
    private val _catalogMessage = MutableStateFlow<String?>(null)
    val catalogMessage: StateFlow<String?> = _catalogMessage.asStateFlow()
    private val _catalogRefreshing = MutableStateFlow(false)
    val catalogRefreshing: StateFlow<Boolean> = _catalogRefreshing.asStateFlow()
    private val _catalogFailed = MutableStateFlow(false)
    /** The last 更新上市櫃名單 failed; 找 ETF shows LoadFailed over the list it still has. */
    val catalogFailed: StateFlow<Boolean> = _catalogFailed.asStateFlow()

    private val _official = MutableStateFlow(OfficialDividends.bundled())
    val official: StateFlow<OfficialDividends> = _official.asStateFlow()
    private val _officialRefreshing = MutableStateFlow(false)
    val officialRefreshing: StateFlow<Boolean> = _officialRefreshing.asStateFlow()
    private val _officialMessage = MutableStateFlow<String?>(null)
    val officialMessage: StateFlow<String?> = _officialMessage.asStateFlow()
    private val _officialFailed = MutableStateFlow(false)
    val officialFailed: StateFlow<Boolean> = _officialFailed.asStateFlow()

    private val _daily = MutableStateFlow<OpenData.Day?>(null)
    /** The latest trading day's closes from the exchanges' open data, cached on the device. */
    val daily: StateFlow<OpenData.Day?> = _daily.asStateFlow()
    private var dailyAttemptAt: Instant? = null

    private val _refreshing = MutableStateFlow(false)
    /** A quote refresh somebody asked for is under way (更新報價 says 「更新中…」). */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()
    private val _message = MutableStateFlow<String?>(null)
    /** The last refresh's words for the person (iPhone `store.message`). */
    val message: StateFlow<String?> = _message.asStateFlow()
    private val _quoteFailure = MutableStateFlow<String?>(null)
    /** The last quote refresh started from a detail page failed (its LoadFailed); null after a success. */
    val quoteFailure: StateFlow<String?> = _quoteFailure.asStateFlow()

    private val _offline = MutableStateFlow(forcedOffline)
    /** The phone cannot reach the network (iPhone `Connectivity.offline`); AppStore follows the system's answer. */
    val offline: StateFlow<Boolean> = _offline.asStateFlow()
    fun setOffline(value: Boolean) { if (!forcedOffline) _offline.value = value }

    /**
     * 證交所's ETF splits of about the last 400 days (iPhone `RecentSplits.shared`), cached beside the records as
     * `portfolio.json.splits` and never synced: `splits.events`, `splits.of(symbol)`. AppStore refreshes it at launch and
     * on every return to the front (at most once a day).
     */
    val splits = RecentSplits(http, side("splits"), clock, enabled = !testing, offline = { _offline.value })

    /** The bundled annual fee table (投信投顧公會). */
    val annualFees: AnnualFeeCatalog? get() = AnnualFeeCatalog.bundled

    private var sideFilesRead = false
    private var catalogPublished = false
    private val sideLock = Mutex()

    init { DexSeries.useListing(dexFunds) }

    /** Every listed fund (iPhone `store.funds`). */
    val funds: List<Fund> get() = _catalog.value?.funds ?: emptyList()

    /** The list without repeated codes (iPhone `dexFunds`). */
    val dexFunds: List<Fund> get() { val seen = HashSet<String>(); return funds.filter { seen.add(it.id) } }

    fun fund(symbol: String): Fund? = funds.firstOrNull { it.id == symbol }

    /** The catalogue entry, or a bare fund when the code is not in it (iPhone `dexFund`). */
    fun dexFund(symbol: String): Fund = fund(symbol) ?: Fund(symbol, data.name(symbol), Strategy.UNCLASSIFIED)

    fun name(symbol: String): String = fund(symbol)?.name ?: data.name(symbol)

    /** ETF codes start with 00 or are in the official list (iPhone `isETF`). */
    fun isETF(symbol: String): Boolean = symbol.startsWith("00") || funds.any { it.id == symbol }

    /**
     * The freshest price (iPhone `quote(_:)`): the saved quote, else the newest exchange close (fetched on the device,
     * else bundled); a close wins when the saved quote is more than an hour older than it.
     */
    fun quote(symbol: String): Quote? {
        var own = data.portfolio.value.quotes[symbol]
        // A trial-match price only while its auction can still be running (each lasts at most half an hour).
        liveQuotes.value[symbol]?.let { live ->
            if ((live.trial != true || live.fetchedAt.plusSeconds(1800) > clock()) && live.fetchedAt > (own?.fetchedAt ?: Instant.MIN)) own = live
        }
        val market = fund(symbol)?.market
        val close = listOfNotNull(_daily.value?.quotes?.get(symbol), bundled?.close(symbol, market)).maxByOrNull { it.fetchedAt }
            ?: return own
        if (own == null) return close
        return if (own.fetchedAt.plusSeconds(3600) < close.fetchedAt) close else own
    }

    /**
     * When the newest data on screen was fetched (iPhone `lastDataStamp`): the latest saved or exchange quote, else the
     * ETF list's day (`timed` false).
     */
    fun lastDataStamp(): Pair<Instant, Boolean>? {
        val fetched = data.portfolio.value.quotes.values.map { it.fetchedAt } + listOfNotNull(_daily.value?.fetchedAt)
        fetched.maxOrNull()?.let { return it to true }
        return _catalog.value?.let { DataChecks.date(it.fetchedDay) }?.let { it to false }
    }

    // MARK: Side files

    /** Reads the cached catalogue, official dividends and day's closes once (iPhone `ensureSideFiles`). */
    suspend fun ensureSideFiles() = sideLock.withLock {
        if (sideFilesRead) return@withLock
        sideFilesRead = true
        read(side("catalog")) { CoreJson.decode(CatalogSnapshot.serializer(), it).also { c -> c.validate() } }
            ?.let { if (!catalogPublished) publishCatalog(it) }
        read(side("official")) { CoreJson.decode(OfficialDividends.serializer(), it).takeIf { o -> o.since != null } }
            ?.let { if (it.isNewer(_official.value)) _official.value = it }
        read(side("daily")) { bytes ->
            CoreJson.decode(OpenData.Day.serializer(), bytes).takeIf { d ->
                d.quotes.all { it.key == it.value.symbol && it.value.isValid } && d.indices.values.all { it.isValid }
            }
        }?.let { if (_daily.value == null) _daily.value = it }
    }

    private fun <T> read(file: File, decode: (ByteArray) -> T?): T? =
        if (!file.exists()) null else runCatching { decode(file.readBytes()) }.getOrNull()

    private fun write(file: File, bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(bytes)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private fun publishCatalog(value: CatalogSnapshot) {
        _catalog.value = value
        DexSeries.useListing(dexFunds)
    }

    // MARK: ETF list

    /** [automatic] (at launch) skips when today's list is on the device; 立即更新 always fetches (iPhone `refreshCatalog`). */
    suspend fun refreshCatalog(automatic: Boolean = false) {
        ensureSideFiles()
        if (_catalogRefreshing.value) return
        if (automatic && (testing || _catalog.value?.fetchedDay == DataChecks.day(clock()))) return
        _catalogRefreshing.value = true
        try {
            if (forcedOffline) throw AppDataError("目前沒有網路，先顯示上次的 ETF 名單。")
            val (listed, twse, otc) = coroutineScope {
                val a = async { http.get(CatalogAPI.listedURL) }
                val b = async { http.get(CatalogAPI.twseURL) }
                val c = async { http.get(CatalogAPI.otcURL) }
                Triple(a.await(), b.await(), c.await())
            }
            val old = _catalog.value
            val next = CatalogAPI.decode(listed, twse, otc, old, DataChecks.day(clock())).copy(fetchedAt = clock())
            if (old != null) {
                if (next.listedDate < old.listedDate) throw AppDataError("新取得的資料日期比目前舊，未覆寫。")
                for (market in listOf("TWSE", "TPEx")) {
                    if (next.funds.count { it.market == market } < old.funds.count { it.market == market } * 0.8) throw AppDataError("名單數量異常減少，保留原有清單。")
                }
            }
            write(side("catalog"), CoreJson.json.encodeToString(CatalogSnapshot.serializer(), next).toByteArray())
            publishCatalog(next)
            catalogPublished = true
            _catalogMessage.value = "已更新上市與上櫃 ETF 名單。"
            _catalogFailed.value = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _catalogMessage.value = failureText(error)
            _catalogFailed.value = true
        } finally {
            _catalogRefreshing.value = false
        }
    }

    // MARK: Official dividends

    /** Both exchanges' notices merged into the record; a source that fails keeps the earlier data (iPhone `refreshOfficial`). */
    suspend fun refreshOfficial() {
        ensureSideFiles()
        if (_officialRefreshing.value) return
        _officialRefreshing.value = true
        try {
            val markets = (_catalog.value?.funds ?: Fund.starters).associate { it.id to (it.market ?: "") }
            if (forcedOffline) throw AppDataError("目前沒有網路，先顯示上次的配息資料。")
            var next = _official.value
            if (next.since == null) next = OfficialDividends(sources = mapOf("since" to DataChecks.day(clock())))
            val errors = mutableListOf<String>()
            var unreachable = 0
            for ((market, url, label) in listOf(Triple("TWSE", OfficialDividends.twseURL.toString(), "上市"), Triple("TPEx", OfficialDividends.tpexURL.toString(), "上櫃"))) {
                try {
                    val fresh = OfficialDividends.decode(http.get(url), market, markets)
                    next = next.merging(fresh, frequency = market == "TWSE", now = clock())
                    next = next.copy(sources = next.sources + (market.lowercase() to DataChecks.day(clock())))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (error is java.io.IOException) unreachable++
                    errors += "$label：${failureText(error)}"
                }
            }
            if (unreachable == 2) throw java.io.IOException("offline")
            if (errors.size == 2) throw AppDataError("無法更新官方配息資料，保留原本資料。${errors.joinToString("；")}")
            next = next.copy(fetchedAt = clock())
            write(side("official"), CoreJson.json.encodeToString(OfficialDividends.serializer(), next).toByteArray())
            _official.value = next
            _officialMessage.value = "已更新官方配息資料。"
            _officialFailed.value = false
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            _officialMessage.value = if (error is java.io.IOException) "無法更新官方配息資料，保留原本資料。目前無法連線。" else failureText(error)
            _officialFailed.value = true
        } finally {
            _officialRefreshing.value = false
        }
    }

    // MARK: Daily closes

    /**
     * The latest trading day's closes, fetched only while either exchange is behind the day that should be out: on its
     * own at most every 20 minutes, when asked ([manual]) at most once a minute. Returns whether data is at hand.
     */
    suspend fun refreshDaily(manual: Boolean = false): Boolean {
        ensureSideFiles()
        if (testing) return _daily.value != null
        val now = clock()
        val behind = (_daily.value?.settledDay ?: "") < OpenData.expectedDay(now)
        val since = dailyAttemptAt?.let { Duration.between(it, now).seconds } ?: Long.MAX_VALUE
        if (!behind || since < (if (manual) 60 else 20 * 60)) return _daily.value != null
        dailyAttemptAt = now
        val fresh = fetchDay() ?: return _daily.value != null
        val old = _daily.value
        var quotes = (old?.quotes ?: emptyMap()).toMutableMap()
        fresh.quotes.forEach { (k, v) -> val o = quotes[k]; if (o == null || v.date >= o.date) quotes[k] = v }
        val indices = (old?.indices ?: emptyMap()).toMutableMap()
        fresh.indices.forEach { (k, v) -> val o = indices[k]; if (o == null || v.date >= o.date) indices[k] = v }
        var merged = OpenData.Day(quotes, indices, fresh.fetchedAt)
        DataChecks.date(merged.day)?.let { latest ->
            val cutoff = DataChecks.day(latest.minusSeconds(14 * 86400))
            quotes = quotes.filterValues { it.date >= cutoff }.toMutableMap()
            merged = OpenData.Day(quotes, indices, fresh.fetchedAt)
        }
        _daily.value = merged
        runCatching { write(side("daily"), CoreJson.json.encodeToString(OpenData.Day.serializer(), merged).toByteArray()) }
        return true
    }

    private suspend fun fetchDay(): OpenData.Day? = coroutineScope {
        suspend fun <T> load(url: String, decode: (ByteArray) -> T): T? = try { decode(http.get(url)) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val listed = async { load(OpenData.twseQuotes.toString(), OpenData::decodeTWSE) }
        val otc = async { load(OpenData.tpexQuotes.toString(), OpenData::decodeTPEx) }
        val taiex = async { load(OpenData.twseIndices.toString(), OpenData::decodeTAIEX) }
        val tpex = async { load(OpenData.tpexIndex.toString(), OpenData::decodeTPExIndex) }
        val quotes = (otc.await() ?: emptyMap()) + (listed.await() ?: emptyMap())
        val indices = listOfNotNull(taiex.await()?.let { "taiex" to it }, tpex.await()?.let { "tpex" to it }).toMap()
        if (quotes.isEmpty() && indices.isEmpty()) null else OpenData.Day(quotes, indices, clock())
    }

    // MARK: Quotes

    /**
     * 更新報價 (iPhone `refresh(symbols:inline:)`): without a 富果 key the latest closes, saved where newer; with one, each
     * symbol's intraday quote. [inline]: a failure goes to [quoteFailure] for the page's own LoadFailed.
     */
    suspend fun refresh(symbols: List<String>? = null, inline: Boolean = false) {
        ensureSideFiles()
        if (_refreshing.value) return
        _refreshing.value = true
        val started = clock()
        _message.value = null
        if (inline) _quoteFailure.value = null
        val fetched = mutableMapOf<String, Quote>()
        try {
            val key = keys.read()
            val targets = (symbols ?: data.portfolio.value.holdings.map { it.symbol }).toSortedSet().toList()
            if (targets.isEmpty()) { _message.value = "請先新增持有，或到單檔 ETF 頁面更新報價。"; return }
            if (forcedOffline) { if (inline) throw AppDataError("目前沒有網路，先顯示上次的報價。") else return }
            if (key.isEmpty()) {
                if (!refreshDaily(manual = true)) throw AppDataError("暫時取不到收盤資料，保留上次報價。")
                val closes = _daily.value?.quotes ?: throw AppDataError("暫時取不到收盤資料，保留上次報價。")
                if (targets.none { closes[it] != null }) throw AppDataError("目前沒有這些代號的收盤資料，保留上次報價。")
                val saved = data.portfolio.value.quotes
                closes.filter { it.key in targets && it.value.fetchedAt > (saved[it.key]?.fetchedAt ?: Instant.MIN) }.forEach { fetched[it.key] = it.value }
                if (fetched.isEmpty()) { _message.value = "收盤資料已是最新（${slashDay(_daily.value?.day ?: "")}）。"; return }
            } else {
                // In a list, prices streamed in the last minute are already current.
                val stale = if (targets.size == 1) targets else targets.filter { live?.fresh(it) != true }
                for (symbol in stale) fetched[symbol] = fugle.quote(symbol, data.portfolio.value.quotes[symbol]?.currency)
            }
            // Trial-match prices only show (through the live feed) and are never saved as the day's price.
            live?.showTrial(fetched, started)
            data.keepFetched(fetched)?.let { throw AppDataError(it) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (fetched.isNotEmpty()) { live?.showTrial(fetched, started); data.keepFetched(fetched) }
            val text = failureText(error)
            if (inline) _quoteFailure.value = text else _message.value = text
        } finally {
            _refreshing.value = false
        }
    }

    fun clearMessage() { _message.value = null }

    /** A page appearing starts without another page's quote failure (iPhone clears `quoteFailure` on appear). */
    fun clearQuoteFailure() { _quoteFailure.value = null }
}

/** What a failed request says to the person. */
fun failureText(error: Throwable): String = when (error) {
    is AppDataError -> error.text
    is java.io.IOException -> "連不上網路，檢查一下再試一次。"
    else -> error.message ?: "出了點問題，等一下再試。"
}

/** The bundled last closes (iPhone `MarketSnapshot`, App/Resources/market-data.json). */
class MarketSnapshot(bytes: ByteArray) {
    val fetchedDay: String
    private val closeDate: Map<String, String>
    private val closes: Map<String, List<Double?>>

    init {
        val root = Json.parseToJsonElement(String(bytes, Charsets.UTF_8)).jsonObject
        fetchedDay = root["fetchedDay"]?.jsonPrimitive?.contentOrNull ?: ""
        closeDate = (root["closeDate"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap()
        closes = (root["close"] as? JsonObject)?.mapValues { (_, row) ->
            (row as? JsonArray)?.map { runCatching { it.jsonPrimitive.doubleOrNull }.getOrNull()?.takeIf { d -> d.isFinite() } } ?: emptyList()
        } ?: emptyMap()
    }

    /** The exchange's last close as a quote, dated with the trading day of the fund's market. */
    fun close(symbol: String, market: String?): Quote? {
        val row = closes[symbol] ?: return null
        if (row.size < 6) return null
        val price = row[0] ?: return null
        if (price <= 0) return null
        val day = closeDate[if (market == "TPEx") "tpex" else "twse"] ?: closeDate["twse"] ?: ""
        val change = row[1]
        val previous = change?.let { price - it }
        val percent = if ((previous ?: 0.0) > 0) (change ?: 0.0) / previous!! * 100 else null
        val fetched = DataChecks.date(day)?.plusSeconds((13.5 * 3600).toLong()) ?: Instant.EPOCH
        var quote = Quote(symbol, price, percent, day, fetched, "TWD", change, row[2], row[3], row[4], row[5]?.let { (it / 1000).roundToLong().toDouble() }, OPEN_DATA_SOURCE)
        if (!quote.isValid) quote = quote.copy(open = null, high = null, low = null, volume = null)
        return quote.takeIf { it.isValid }
    }
}
