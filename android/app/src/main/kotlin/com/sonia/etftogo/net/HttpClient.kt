package com.sonia.etftogo.net

import com.sonia.etftogo.core.support.AppDataError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * The app's one way out to the network (spec 7.5), on HttpURLConnection (no extra library). Every request:
 * - must pass [NetworkPolicy.allows] (https, an allowed host), checked before connecting;
 * - never follows a redirect (a 3xx is an error);
 * - carries no device identifier, no cookies, no cache;
 * - runs on the IO dispatcher with fixed timeouts.
 * Callers cache by the iPhone rules (catalogue once a day, holdings once per fund per day, backtest data by month).
 */
class HttpClient(private val connectTimeoutMs: Int = 15_000, private val readTimeoutMs: Int = 30_000) {
    /** GET [url]; the body as bytes. Throws [AppDataError] with text a screen can show. */
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): ByteArray = request("GET", url, headers, null)

    /** POST [body] (JSON or form, as [contentType] says) to [url]. */
    suspend fun post(url: String, body: ByteArray, contentType: String, headers: Map<String, String> = emptyMap()): ByteArray =
        request("POST", url, headers + ("Content-Type" to contentType), body)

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
