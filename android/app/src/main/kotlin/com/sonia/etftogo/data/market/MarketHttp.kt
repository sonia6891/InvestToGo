package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.net.HttpTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.URI

/**
 * The public data sources as the market code sees them (iPhone `PublicHTTP`, `HistoryFetching`, `HoldingsTransport`), so
 * every client is tested with recorded answers. A status other than 200 throws [StoreError.Http] (401/403 without a key:
 * [AppDataError] 「資料服務暫時拒絕連線」); no answer throws [IOException].
 */
interface MarketHttp {
    /** GET; [key] is the viewer's 富果 key and is sent to api.fugle.tw only. [accept] is any type for the issuers' pages. */
    suspend fun get(url: String, key: String? = null, accept: String = "application/json"): ByteArray

    /** POST a JSON body (or none) to an issuer's page; never carries a key. */
    suspend fun post(url: String, json: ByteArray?): ByteArray
}

/** At most [limit] requests in any [windowSeconds] (iPhone `RequestPace`); [take] answers how long to wait. */
class RequestPace(private val limit: Int, private val windowSeconds: Double, private val clock: () -> Long = System::currentTimeMillis) {
    private val stamps = ArrayDeque<Long>()
    private val lock = Mutex()

    /** 0 when a request may go now (and counts it), else the seconds to wait before asking again. */
    suspend fun take(): Double = lock.withLock {
        val now = clock()
        val window = (windowSeconds * 1000).toLong()
        while (stamps.isNotEmpty() && now - stamps.first() >= window) stamps.removeFirst()
        if (stamps.size < limit) { stamps.addLast(now); 0.0 } else (stamps.first() + window - now) / 1000.0
    }
}

/** [MarketHttp] over the app's [HttpTransport] (the one network gate, [com.sonia.etftogo.net.NetworkPolicy]). */
class PublicHttp(private val transport: HttpTransport) : MarketHttp {
    companion object {
        const val FUGLE_HOST = "api.fugle.tw"
        /** Fugle's free plan allows 60 requests a minute, shared by every caller. */
        val fugle = RequestPace(55, 60.0)
    }

    override suspend fun get(url: String, key: String?, accept: String): ByteArray {
        val host = runCatching { URI(url).host }.getOrNull()
        if (!url.startsWith("https://")) throw AppDataError("只接受安全的資料連線。")
        if (host == FUGLE_HOST) while (true) {
            val wait = fugle.take()
            if (wait == 0.0) break
            delay((wait * 1000).toLong().coerceAtLeast(1))
        }
        val headers = mutableMapOf("Accept" to accept)
        if (key != null) {
            if (host != FUGLE_HOST) throw AppDataError("金鑰只能傳給富果。")
            headers["X-API-KEY"] = key
        }
        return answer(transport.send("GET", url, headers, null), keyed = key != null)
    }

    override suspend fun post(url: String, json: ByteArray?): ByteArray {
        if (!url.startsWith("https://")) throw AppDataError("只接受安全的資料連線。")
        if (runCatching { URI(url).host }.getOrNull() == FUGLE_HOST) throw AppDataError("不支援的資料連線。")
        val headers = mutableMapOf("Accept" to "application/json, */*")
        if (json != null) headers["Content-Type"] = "application/json; charset=utf-8"
        return answer(transport.send("POST", url, headers, json), keyed = false)
    }

    private fun answer(answer: com.sonia.etftogo.net.HttpAnswer, keyed: Boolean): ByteArray {
        if (answer.status == 200) return answer.body
        if (!keyed && (answer.status == 401 || answer.status == 403)) throw AppDataError("資料服務暫時拒絕連線（${answer.status}），保留上次成功資料。")
        throw StoreError.Http(answer.status)
    }
}

/** Unit tests: answers recorded per URL (a prefix match picks the longest), and every request kept. */
class RecordedHttp(private val answers: Map<String, ByteArray> = emptyMap(), private val fail: (String) -> Throwable? = { null }) : MarketHttp {
    val requests = mutableListOf<String>()
    val keys = mutableListOf<String?>()

    override suspend fun get(url: String, key: String?, accept: String): ByteArray {
        requests += url; keys += key
        fail(url)?.let { throw it }
        return answers[url] ?: answers.entries.filter { url.startsWith(it.key) }.maxByOrNull { it.key.length }?.value ?: throw StoreError.Http(404)
    }

    override suspend fun post(url: String, json: ByteArray?): ByteArray = get(url, null, "*/*")
}
