package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.analytics.SplitAdjust
import com.sonia.etftogo.core.sources.OfficialHistory
import com.sonia.etftogo.core.sources.SplitEvent
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Duration
import java.time.Instant

/**
 * 證交所's ETF splits (TWTCAU, 分割及反分割) of about the last [WINDOW_DAYS] days (iPhone `RecentSplits`), for the 分割
 * question on 怪獸's holdings (ui/pocket/SplitQuestionCard.kt) and the split-adjusted 近一年殖利率. Kept on the phone in
 * [file] (`portfolio.json.splits`), never in the synced records. Asked for at most once a Taipei day, from launch and
 * every return to the front, never in UI tests. Offline, or when the request fails, the list on file stays and nothing
 * is said: the list only brings questions and corrections, nothing waits on it.
 *
 * Other code reads [events] (every cached split) or [of] (one code's).
 */
class RecentSplits(
    private val http: MarketHttp,
    private val file: File,
    private val clock: () -> Instant = Instant::now,
    /** False in UI tests: the file is read, nothing is downloaded. */
    private val enabled: Boolean = true,
    private val offline: () -> Boolean = { false },
) {
    @Serializable private data class Cached(val fetchedDay: String, val events: List<SplitEvent>)

    companion object {
        /** How far back the list reaches: the questions look a year back, the yields a year before an ex-date. */
        const val WINDOW_DAYS = 400L
        /** A failed request is tried again on a later return, not before this many minutes. */
        const val RETRY_MINUTES = 20L
    }

    private val _events = MutableStateFlow<List<SplitEvent>>(emptyList())
    /** Every cached split, as 證交所 lists them (each once). Empty until the file is read or the first download. */
    val events: StateFlow<List<SplitEvent>> = _events.asStateFlow()
    private var fetchedDay: String? = null
    private var attemptAt: Instant? = null
    private val lock = Mutex()

    init { load() }

    /** [symbol]'s cached splits, oldest first. */
    fun of(symbol: String): List<SplitEvent> = _events.value.filter { it.symbol == symbol }.sortedBy { it.resumeDate }

    private fun load() {
        val cached = runCatching { if (file.exists()) CoreJson.decode(Cached.serializer(), file.readText()) else null }.getOrNull() ?: return
        if (cached.events.any { !(it.ratio > 0 && it.ratio.isFinite()) || it.symbol.isEmpty() || DataChecks.date(it.resumeDate) == null }) return
        fetchedDay = cached.fetchedDay
        _events.value = cached.events
    }

    /** Downloads the list unless today's is on the phone (or a try failed less than [RETRY_MINUTES] ago); quiet on failure. */
    suspend fun refresh() = lock.withLock {
        if (!enabled) return@withLock
        val now = clock()
        val today = DataChecks.day(now)
        if (fetchedDay == today || offline()) return@withLock
        attemptAt?.let { if (Duration.between(it, now).toMinutes() < RETRY_MINUTES) return@withLock }
        attemptAt = now
        try {
            val url = OfficialHistory.splitsURL(now.minusSeconds(WINDOW_DAYS * 86_400), now).toString()
            val fresh = SplitAdjust.distinct(OfficialHistory.splits(http.get(url)))
            fetchedDay = today
            _events.value = fresh
            runCatching { atomicWrite(file, CoreJson.json.encodeToString(Cached.serializer(), Cached(today, fresh)).toByteArray()) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Offline, 證交所 busy or a changed format: the list on file stays.
        }
    }
}
