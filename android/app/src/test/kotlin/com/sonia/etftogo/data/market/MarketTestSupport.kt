package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.support.TAIPEI
import java.io.File
import java.time.Instant
import java.time.LocalDateTime

/** Loads files from the repository's SharedFixtures directory (as core's `Fixtures` does). */
object Fixtures {
    val root: File by lazy {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, "SharedFixtures")
            if (candidate.isDirectory) return@lazy candidate
            dir = dir.parentFile
        }
        error("SharedFixtures directory not found above ${System.getProperty("user.dir")}")
    }

    fun bytes(path: String): ByteArray = File(root, path).readBytes()
    fun text(path: String): String = bytes(path).decodeToString()
}

/** A clock the test moves. */
class TestClock(var now: Instant) {
    fun advance(seconds: Long) { now = now.plusSeconds(seconds) }
    fun advanceDays(days: Double) { now = now.plusMillis((days * 86_400_000).toLong()) }
}

/** Taipei wall time. */
fun taipei(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Instant =
    LocalDateTime.of(year, month, day, hour, minute).atZone(TAIPEI).toInstant()

/** Answers from a closure and keeps every request (method, address, body, key). */
class FakeHttp(var answer: (Call) -> ByteArray) : MarketHttp {
    data class Call(val method: String, val url: String, val body: ByteArray?, val key: String?, val accept: String?)

    val calls = mutableListOf<Call>()

    fun urls(part: String = ""): List<String> = synchronized(calls) { calls.map { it.url }.filter { part.isEmpty() || it.contains(part) } }

    override suspend fun get(url: String, key: String?, accept: String): ByteArray = take(Call("GET", url, null, key, accept))

    override suspend fun post(url: String, json: ByteArray?): ByteArray = take(Call("POST", url, json, null, null))

    private fun take(call: Call): ByteArray {
        synchronized(calls) { calls += call }
        return answer(call)
    }
}

/** A pause that waits for nothing, keeps each wait and moves the fake monotonic time on by it. */
class RecordedPause {
    var ticks = 0L
    val waits = mutableListOf<Long>()
    val pause: suspend (Long) -> Unit = { waits += it; ticks += it }
    val ticker: () -> Long = { ticks }
}

fun utf8(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)
