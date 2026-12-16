package com.sonia.etftogo.net

import com.sonia.etftogo.core.support.AppDataError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A server's answer: its status and body (an error body too), for callers that read what a refusal said. */
class HttpAnswer(val status: Int, val body: ByteArray) {
    val ok: Boolean get() = status in 200..299
}

/**
 * The network as the account and cloud code sees it (so their tests run without one). [send] throws [IOException] when
 * the server could not be reached (no network, timeout); any status the server gave comes back as an [HttpAnswer].
 */
interface HttpTransport {
    suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer
}

/**
 * The app's one way out to the network (spec 7.5), on HttpURLConnection (no extra library). Every request:
 * - must pass [NetworkPolicy.allows] (https, an allowed host), checked before connecting;
 * - never follows a redirect (a 3xx is an error);
 * - carries no device identifier, no cookies, no cache;
 * - runs on the IO dispatcher with fixed timeouts.
 * Callers cache by the iPhone rules (catalogue once a day, holdings once per fund per day, backtest data by month).
 */
/**
 * The request went out whole, then no answer came in time ([HttpClient.send]): unlike a connection that never opened,
 * the server may have done (and counted) the work.
 */
class AnswerTimeout(cause: Throwable) : java.net.SocketTimeoutException("no answer in time after the request was sent") {
    init { initCause(cause) }
}

class HttpClient(private val connectTimeoutMs: Int = 15_000, private val readTimeoutMs: Int = 30_000) : HttpTransport {
    /** GET [url]; the body as bytes. Throws [AppDataError] with text a screen can show. */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): ByteArray = request("GET", url, headers, null)

    /** POST [body] (JSON or form, as [contentType] says) to [url]. */
    suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String> = emptyMap()): ByteArray =
        request("POST", url, headers + ("Content-Type" to contentType), body)

    /**
     * The same rules as [get] and [post], but every status the server gives is returned with its body (Supabase says why
     * it refused in the body). Throws [IOException] when there is no answer; a URL outside [NetworkPolicy] is refused
     * with [IllegalArgumentException] before connecting.
     */
    override suspend fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer =
        withContext(Dispatchers.IO) {
            require(NetworkPolicy.allows(url)) { "不允許連線到這個網址。" }
            val connection = URL(url).openConnection() as HttpURLConnection
            var sent = false
            try {
                connection.requestMethod = method
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body) }
                    sent = true
                }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                HttpAnswer(code, stream?.use { it.readBytes() } ?: ByteArray(0))
            } catch (error: java.net.SocketTimeoutException) {
                throw if (sent) AnswerTimeout(error) else error
            } catch (error: IOException) {
                throw error
            } catch (error: Exception) {
                throw IOException(error)
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?): ByteArray =
        withContext(Dispatchers.IO) {
            if (!NetworkPolicy.allows(url)) throw AppDataError("不允許連線到這個網址。")
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = connectTimeoutMs
                connection.readTimeout = readTimeoutMs
                headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                if (body != null) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body) }
                }
                val code = connection.responseCode
                if (code !in 200..299) throw AppDataError("資料來源暫時無法連線（HTTP $code），請稍後再試。")
                connection.inputStream.use { it.readBytes() }
            } catch (error: AppDataError) {
                throw error
            } catch (error: Exception) {
                throw AppDataError("無法連線，請檢查網路後再試一次。")
            } finally {
                connection.disconnect()
            }
        }
}
