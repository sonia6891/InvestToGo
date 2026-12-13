package com.sonia.etftogo.data.market

import com.sonia.etftogo.account.SessionCipher
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.PriceHistory
import com.sonia.etftogo.core.models.PricePoint
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.sources.Fugle
import com.sonia.etftogo.core.sources.decodeComponents
import com.sonia.etftogo.core.sources.decodeHistory
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate

/**
 * The viewer's own 富果 key (iPhone `SecureKey`, Keychain `…WhenUnlockedThisDeviceOnly`). [saved] tells screens whether
 * one is kept; [read] gives it to the clients that send it to api.fugle.tw only.
 */
interface FugleKeyStore {
    val saved: StateFlow<Boolean>
    fun read(): String
    fun save(key: String)
    fun remove()
}

/** UI tests and unit tests: in memory. */
class MemoryFugleKeyStore(initial: String = "") : FugleKeyStore {
    private var key = initial
    private val _saved = MutableStateFlow(initial.isNotEmpty())
    override val saved: StateFlow<Boolean> = _saved.asStateFlow()
    override fun read(): String = key
    override fun save(key: String) { this.key = key; _saved.value = key.isNotEmpty() }
    override fun remove() { key = ""; _saved.value = false }
}

/**
 * The key sealed with a Keystore AES key (`KeystoreCipher("etftogo.fugle.key")`) in one file the app keeps in
 * `noBackupFilesDir`: never in Google's backup, a device transfer or the cloud sync; a new phone needs it pasted again.
 * A file that cannot be opened (the Keystore key is gone) reads as no key and is removed.
 */
class FileFugleKeyStore(private val file: File, private val cipher: SessionCipher) : FugleKeyStore {
    private val _saved = MutableStateFlow(file.exists())
    override val saved: StateFlow<Boolean> = _saved.asStateFlow()

    override fun read(): String {
        if (!file.exists()) return ""
        return try { String(cipher.open(file.readBytes()), Charsets.UTF_8) } catch (_: Exception) { file.delete(); _saved.value = false; "" }
    }

    override fun save(key: String) {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) throw AppDataError("請先輸入金鑰。")
        try {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeBytes(cipher.seal(trimmed.toByteArray(Charsets.UTF_8)))
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: Exception) {
            throw StoreError.Keychain(-1)
        }
        _saved.value = true
    }

    override fun remove() { file.delete(); _saved.value = false }
}

/** 富果's REST data with the viewer's key (iPhone `Fugle.quote`, App/ResearchData.swift). */
class FugleClient(private val http: MarketHttp, private val keys: FugleKeyStore, private val pause: suspend (Long) -> Unit = { delay(it) }) {
    companion object {
        const val BASE = "https://api.fugle.tw/marketdata/v1.0/stock"
        val years = listOf(1, 3, 5, 10, 16)
        private val symbolPattern = Regex("^[0-9A-Z]{4,8}$")
    }

    private fun key(): String = keys.read().ifEmpty { throw StoreError.MissingKey }

    /** The intraday quote; the ticker is asked for the trading currency only when it is not [known]. */
    suspend fun quote(symbol: String, known: String? = null): Quote {
        if (!symbolPattern.matches(symbol)) throw StoreError.InvalidQuote
        val key = key()
        val bytes = http.get("$BASE/intraday/quote/$symbol", key)
        if (known != null && known != "UNKNOWN") return Fugle.decode(bytes, symbol).copy(currency = known)
        val ticker = Json.parseToJsonElement(String(http.get("$BASE/intraday/ticker/$symbol", key), Charsets.UTF_8)).jsonObject
        if (ticker["symbol"]?.jsonPrimitive?.contentOrNull != symbol) throw StoreError.InvalidQuote
        return Fugle.decode(bytes, symbol).copy(currency = ticker["tradingCurrency"]?.jsonPrimitive?.contentOrNull ?: "UNKNOWN")
    }

    private suspend fun data(path: String, symbol: String, query: List<Pair<String, String>> = emptyList()): ByteArray {
        if (!DataChecks.code(symbol)) throw StoreError.InvalidQuote
        val q = if (query.isEmpty()) "" else "?" + query.joinToString("&") { "${it.first}=${it.second}" }
        return http.get("$BASE/$path/$symbol$q", key())
    }

    suspend fun components(symbol: String): ComponentSnapshot = Fugle.decodeComponents(data("ownership/etf-holdings", symbol), symbol)

    /** Adjusted daily closes, a year per request 1.1 s apart, from 2010 at the earliest. */
    suspend fun history(symbol: String, years: Int, today: LocalDate = LocalDate.now(TAIPEI)): PriceHistory {
        if (years !in FugleClient.years) throw AppDataError("不支援此查詢區間。")
        val earliest = LocalDate.of(2010, 1, 1)
        var cursor = maxOf(today.minusYears(years.toLong()), earliest)
        val points = mutableListOf<PricePoint>()
        while (cursor <= today) {
            val end = minOf(cursor.plusDays(359), today)
            try {
                val bytes = data("historical/candles", symbol, listOf("from" to cursor.toString(), "to" to end.toString(), "timeframe" to "D",
                    "adjusted" to "true", "fields" to "close", "sort" to "asc"))
                val chunk = Fugle.decodeHistory(bytes, symbol)
                if (!chunk.all { it.date >= cursor.toString() && it.date <= end.toString() }) throw AppDataError("歷史回傳日期超出查詢區間。")
                points += chunk
            } catch (error: StoreError.Http) {
                if (error.code != 404) throw error
            }
            cursor = end.plusDays(1)
            if (cursor <= today) pause(1100)
        }
        val history = PriceHistory(symbol, true, points.sortedBy { it.date }, today.toString(), "富果還原日收盤價")
        history.validate()
        return history
    }
}
