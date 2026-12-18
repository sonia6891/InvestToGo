package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.sources.CatalogSnapshot
import com.sonia.etftogo.core.sources.Issuer
import com.sonia.etftogo.core.sources.IssuerDirectory
import com.sonia.etftogo.core.sources.IssuerHoldings
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.toSwiftSeconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.Instant

/**
 * An ETF's holdings (成分股與權重), iPhone `HoldingsClient` (App/Member/HoldingsClient.swift). The fund company's own
 * public page comes first (元大, 國泰, 富邦, 群益, 復華, 中信, told apart by the fund's name); 富果 when a key is saved and
 * the company is not one of the six or its page fails. Requests carry only the ETF code, the company's own id for it and
 * a date. One download per ETF per Taipei day: after that the copy in `<root>/<code>.json` is returned.
 *
 * The company ids are kept in [prefs] under the iPhone's UserDefaults key names (`holdings.lookup.<issuer>.<code>`, a
 * JSON `{"id","at"}`; `holdings.failed.<code>`), times in seconds since 2001 as the iPhone stores them.
 *
 * Not ported: the iPhone reports a company's failure to its crash reporter (`HoldingsFailure`); Android has no crash
 * reporting yet, so nothing is reported. The iPhone also treats a request that says "not connected" / "data not
 * allowed" (URLError) as the phone being offline; here only [deviceOffline] says so.
 */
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
    /** The monotonic clock the pacing reads (the iPhone paces on the real time, not on [clock]). */
    private val ticker: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    companion object {
        /**
         * Thrown when the fund is not from one of the six companies and no 富果 key is saved ([unsupportedMessage] adds
         * the company's name, when known, and the way around it).
         */
        const val UNSUPPORTED = "這家投信還看不到"
        /** Thrown when the company's page could not be read (and 富果 could not step in). */
        const val UNAVAILABLE = "暫時取不到，稍後再試"
        /** How far back [newestDay] looks: 農曆年 closes the market for six days or more in a row, a weekend on each side. */
        const val DAYS_BACK = 12
        /** After a company's page fails for an ETF, that ETF is not asked for again for this long (seconds). */
        const val COOLDOWN_SECONDS = 30 * 60.0
        private const val LOOKUP_LIFE_SECONDS = 30 * 86_400.0

        /**
         * 「統一投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。」: which company, and that a 富果 key
         * fills the gap. A name that names no known company gets the plain message with the same hint.
         */
        fun unsupportedMessage(fundName: String): String {
            val hint = "；在設定的「富果行情連線」存自己的金鑰，就能讀到它的成分股。"
            val company = IssuerDirectory.companyName(fundName) ?: return UNSUPPORTED + hint
            return "${company}暫不支援$hint"
        }

        /** The bundled ETF list by code, for [isSupported] when no name is given. */
        private val bundledByCode: Map<String, Fund> by lazy {
            val map = LinkedHashMap<String, Fund>()
            CatalogSnapshot.bundled()?.funds?.forEach { map.putIfAbsent(it.id, it) }
            map
        }

        /**
         * Whether this ETF's holdings can be read from its fund company's own page, with no 富果 key: a stock ETF from
         * one of the six companies. [fundName] and [fundType] default to the bundled ETF list's; an ETF missing from it
         * is not supported. A bond ETF is not (it has no stock holdings). With a 富果 key saved any ETF may still be read.
         */
        fun isSupported(symbol: String, fundName: String? = null, fundType: String? = null): Boolean {
            if (!DataChecks.code(symbol)) return false
            val listed = bundledByCode[symbol]
            val name = fundName ?: listed?.name ?: return false
            if (IssuerDirectory.isBondFund(symbol, fundType ?: listed?.fundType)) return false
            return IssuerDirectory.issuer(name) != null
        }

        /** A value for a query string: everything but letters, digits and - . _ ~ is percent-encoded. */
        fun escaped(value: String): String {
            val out = StringBuilder()
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val c = (byte.toInt() and 0xFF).toChar()
                if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '.' || c == '_' || c == '~') out.append(c)
                else out.append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
            return out.toString()
        }

        /** A page's text: UTF-8, or Big5 when the bytes are not UTF-8 (older 投信 pages). */
        fun page(bytes: ByteArray): String {
            val utf8 = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                utf8.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                String(bytes, Charset.forName("Big5"))
            }
        }

        internal fun failedKey(symbol: String) = "holdings.failed.$symbol"
        internal fun lookupKey(issuer: Issuer, symbol: String) = "holdings.lookup.${issuer.rawValue}.$symbol"
    }

    /** What was downloaded, and on which Taipei day. */
    @Serializable private data class Kept(val day: String, val snapshot: ComponentSnapshot)

    /** Downloads under way, by ETF code: a second caller waits for the first one's answer. */
    private val running = mutableMapOf<String, CompletableDeferred<ComponentSnapshot>>()
    private val runningLock = Mutex()
    /** When the next request may start (on [ticker]). */
    private var nextSlot = Long.MIN_VALUE
    private val paceLock = Mutex()

    /**
     * The holdings of [symbol]. [fundName] is the fund's short name from the ETF list (「元大台灣50」, 「主動群益台灣強棒」):
     * it tells which company to ask. [fundType] is the catalogue's type for it, when it has one. A bond ETF has no stock
     * holdings to show: that is said at once ([IssuerDirectory.bondFund]), with no request and no pause.
     */
    suspend fun components(symbol: String, fundName: String, fundType: String? = null): ComponentSnapshot {
        if (!DataChecks.code(symbol)) throw AppDataError("ETF 代號格式不符。")
        if (IssuerDirectory.isBondFund(symbol, fundType)) throw AppDataError(IssuerDirectory.bondFund)
        val today = DataChecks.day(clock())
        kept(symbol)?.takeIf { it.day == today }?.let { return it.snapshot }
        val (task, mine) = runningLock.withLock {
            running[symbol]?.let { return@withLock it to false }
            // A company's page failed for this ETF in the last half hour: nobody is asked again yet.
            val failed = prefs.getDouble(failedKey(symbol))
            if (failed != null && (clock().toSwiftSeconds() - failed).let { it >= 0 && it < COOLDOWN_SECONDS }) throw AppDataError(UNAVAILABLE)
            val created = CompletableDeferred<ComponentSnapshot>()
            running[symbol] = created
            created to true
        }
        if (!mine) return task.await()
        try {
            val value = load(symbol, fundName, today)
            task.complete(value)
            return value
        } catch (error: Throwable) {
            task.completeExceptionally(error)
            throw error
        } finally {
            runningLock.withLock { running.remove(symbol) }
        }
    }

    private suspend fun load(symbol: String, fundName: String, today: String): ComponentSnapshot {
        val issuer = IssuerDirectory.issuer(fundName)
        val snapshot = when {
            issuer != null -> fromCompany(issuer, symbol)
            // 富果's own messages (金鑰無效, 方案沒有權限…) say more than 暫時取不到, so they pass through.
            fugleKeySaved() -> fugle(symbol)
            else -> throw AppDataError(unsupportedMessage(fundName))
        }
        if (snapshot.symbol != symbol) throw AppDataError(UNAVAILABLE)
        prefs.remove(failedKey(symbol))
        keep(Kept(today, snapshot), symbol)
        return snapshot
    }

    /**
     * The company's own page, then 富果 when it fails and a key is saved. A failure starts the half-hour pause; a
     * cancelled download does not, and a phone with no network ([deviceOffline]) starts no pause and keeps the saved id:
     * the next call, with the network back, asks again at once.
     */
    private suspend fun fromCompany(issuer: Issuer, symbol: String): ComponentSnapshot {
        try {
            return chain(issuer, symbol)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            // No network is the phone's trouble, not the company's: it neither drops the saved id nor starts the pause.
            val offline = deviceOffline()
            // The saved id may have gone stale; the next try (after the pause) asks the company for it again.
            if (!offline) prefs.remove(lookupKey(issuer, symbol))
            if (fugleKeySaved()) {
                try { return fugle(symbol) } catch (error: CancellationException) { throw error } catch (_: Exception) {}
            }
            currentCoroutineContext().ensureActive()
            if (!offline) prefs.putDouble(failedKey(symbol), clock().toSwiftSeconds())
            throw AppDataError(UNAVAILABLE)
        }
    }

    // MARK: The six companies

    /** One company's requests, in the order its own site makes them. */
    private suspend fun chain(issuer: Issuer, symbol: String): ComponentSnapshot = when (issuer) {
        Issuer.YUANTA -> {
            val body = get("https://etfapi.yuantaetfs.com/ectranslation/api/bridge?APIType=ETFAPI&FuncId=PCF/Daily&ticker=$symbol")
            IssuerHoldings.yuanta(body, symbol)
        }

        Issuer.CATHAY -> {
            val api = "https://cwapi.cathaysite.com.tw/api/ETF/"
            val code = lookup(issuer, symbol) { IssuerHoldings.cathayFundCode(get(api + "GetETFList?Keyword=$symbol"), symbol) }
            val fund = escaped(code)
            // The holdings list has no date of its own: the fund's latest day is asked for first.
            val day = IssuerHoldings.cathayAssetsDate(get(api + "GetETFAssets?FundCode=$fund"))
                ?: throw AppDataError("國泰投信持股資料格式不符（缺少資料日期）")
            val body = get(api + "GetETFDetailStockList?FundCode=$fund&SearchDate=$day")
            IssuerHoldings.cathay(body, symbol, day)
        }

        Issuer.FUBON -> {
            val body = get("https://websys.fsit.com.tw/FubonETF/Fund/Assets.aspx?stkId=$symbol")
            IssuerHoldings.fubon(page(body), symbol)
        }

        Issuer.CAPITAL -> {
            val api = "https://www.capitalfund.com.tw/CFWeb/api/etf/"
            val fundNo = lookup(issuer, symbol) { IssuerHoldings.capitalFundNo(post(api + "items", null), symbol) }
            val body = post(api + "buyback", JsonObject(mapOf("fundId" to JsonPrimitive(fundNo), "date" to JsonNull)))
            IssuerHoldings.capital(body, symbol)
        }

        Issuer.FHTRUST -> {
            val id = lookup(issuer, symbol) { IssuerHoldings.fhtrustFundID(page(get("https://www.fhtrust.com.tw/ETF/etf_list")), symbol) }
            val fund = escaped(id)
            // The date keeps its slashes: qDate=2026/11/13.
            newestDay({ day -> get("https://www.fhtrust.com.tw/api/assets?fundID=$fund&qDate=$day") }) { IssuerHoldings.fhtrust(it, symbol) }
        }

        Issuer.CTBC -> {
            val api = "https://www.ctbcinvestments.com.tw/API/"
            val site = "www.ctbcinvestments.com"
            val hello = post(api + "home/AuthToken?token=" + escaped(site), json("token" to site))
            val token = IssuerHoldings.ctbcToken(hello) ?: throw AppDataError("中國信託投信持股資料格式不符（缺少連線代碼）")
            // In the address the token is percent-encoded (it can hold + / =); in the body it goes as it came.
            val query = "?token=" + escaped(token)
            val fid = lookup(issuer, symbol) {
                IssuerHoldings.ctbcFID(post(api + "etf/ETFList" + query, json("token" to token, "IsWithETF" to "Y")), symbol)
            }
            newestDay({ day -> post(api + "etf/ETFHoldingWeight" + query, json("token" to token, "FID" to fid, "StartDate" to day)) }) {
                IssuerHoldings.ctbc(it, symbol)
            }
        }
    }

    private fun json(vararg pairs: Pair<String, String>): JsonObject = JsonObject(pairs.associate { it.first to JsonPrimitive(it.second) })

    /**
     * 復華 and 中信 answer for one day at a time and have nothing on a day without trading: today first, then up to
     * [DAYS_BACK] days back ("yyyy/MM/dd", Taipei). Only an answer that does not parse moves on to the day before; a
     * request that fails ends the search.
     */
    private suspend fun newestDay(fetch: suspend (String) -> ByteArray, parse: (ByteArray) -> ComponentSnapshot): ComponentSnapshot {
        val now = clock().atZone(TAIPEI)
        var last: Exception = AppDataError(UNAVAILABLE)
        for (back in 0..DAYS_BACK) {
            val date = now.minusDays(back.toLong()).toInstant()
            val body = fetch(DataChecks.day(date).replace("-", "/"))
            try { return parse(body) } catch (error: Exception) { last = error }
        }
        throw last
    }

    // MARK: Fund ids

    /** The company's own id for the ETF: the saved one while it is under 30 days old, else [find] asks for it. */
    private suspend fun lookup(issuer: Issuer, symbol: String, find: suspend () -> String?): String {
        val key = lookupKey(issuer, symbol)
        val now = clock().toSwiftSeconds()
        val saved = prefs.getString(key)?.let { runCatching { CoreJson.json.parseToJsonElement(it).jsonObject }.getOrNull() }
        val savedID = saved?.get("id")?.let { primitive(it)?.contentOrNull }
        val savedAt = saved?.get("at")?.let { primitive(it)?.doubleOrNull }
        if (!savedID.isNullOrEmpty() && savedAt != null && (now - savedAt).let { it >= 0 && it < LOOKUP_LIFE_SECONDS }) return savedID
        val id = find()
        if (id.isNullOrEmpty()) throw AppDataError("${issuer.displayName}的 ETF 清單裡沒有這檔")
        prefs.putString(key, JsonObject(mapOf("id" to JsonPrimitive(id), "at" to JsonPrimitive(now))).toString())
        return id
    }

    private fun primitive(element: JsonElement): JsonPrimitive? = runCatching { element.jsonPrimitive }.getOrNull()

    // MARK: Requests

    private suspend fun get(address: String): ByteArray { pace(); return http.get(address, accept = "*/*") }

    private suspend fun post(address: String, body: JsonObject?): ByteArray {
        val bytes = body?.toString()?.toByteArray(Charsets.UTF_8)
        pace()
        return http.post(address, bytes)
    }

    /** At least [minIntervalMs] between the starts of two requests, whichever company they go to. */
    private suspend fun pace() {
        val wait = paceLock.withLock {
            val now = ticker()
            val slot = maxOf(now, nextSlot)
            nextSlot = slot + minIntervalMs
            slot - now
        }
        if (wait > 0) pause(wait)
    }

    // MARK: Today's copy

    private fun file(symbol: String) = File(root, "$symbol.json")

    private fun kept(symbol: String): Kept? {
        val file = file(symbol)
        if (!file.exists()) return null
        val value = runCatching { CoreJson.decode(Kept.serializer(), file.readBytes()) }.getOrNull() ?: return null
        if (value.snapshot.symbol != symbol || runCatching { value.snapshot.validate() }.isFailure) return null
        return value
    }

    /** Best effort: a failed write only means the next call downloads again. */
    private fun keep(value: Kept, symbol: String) {
        runCatching { atomicWrite(file(symbol), CoreJson.json.encodeToString(Kept.serializer(), value).toByteArray(Charsets.UTF_8)) }
    }
}
