package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.StoreError
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.TaiwanMarket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Duration
import java.time.Instant
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/* ---------- live market data during trading hours (iPhone App/LiveFeed.swift) ----------
   With the viewer's Fugle key: streaming (aggregates channel) for the symbols that matter most, the key sent only in
   the auth message, never in a URL; REST within the plan's rate limit for the rest. Free plan:
   1 connection, 5 subscriptions, 60 intraday requests a minute; paid plans: whole-market snapshot every 5 seconds.
   Without a key there is no intraday feed: prices are each trading day's close from the exchanges' open data.
   It runs only while the app is in front and the Taiwan market is open, and stops when the app goes to the background. */

data class LiveTick(
    val symbol: String,
    val price: Double,
    val change: Double? = null,
    val changePercent: Double? = null,
    val open: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val volume: Double? = null,
    val date: String? = null,
    val trial: Boolean = false,
    /** During a trial match: the last real trade (closePrice). */
    val lastTrade: Double? = null,
)

sealed interface LiveEvent {
    data object Authenticated : LiveEvent
    data class Subscribed(val ids: Map<String, String>) : LiveEvent
    data class Tick(val tick: LiveTick) : LiveEvent
    data class Error(val code: Int, val message: String) : LiveEvent
    data object Heartbeat : LiveEvent
    data object Other : LiveEvent
}

/** Message shapes of Fugle's streaming API, kept apart from the connection so they can be tested (iPhone `LiveProtocol`). */
object LiveProtocol {
    const val ENDPOINT = "wss://api.fugle.tw/marketdata/v1.0/stock/streaming"

    fun auth(key: String): String = buildJsonObject { put("event", "auth"); putJsonObject("data") { put("apikey", key) } }.toString()
    fun subscribe(symbols: List<String>): String = buildJsonObject {
        put("event", "subscribe")
        putJsonObject("data") { put("channel", "aggregates"); putJsonArray("symbols") { symbols.forEach { add(JsonPrimitive(it)) } } }
    }.toString()
    fun unsubscribe(ids: List<String>): String = buildJsonObject {
        put("event", "unsubscribe"); putJsonObject("data") { putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } } }
    }.toString()
    fun ping(): String = buildJsonObject { put("event", "ping"); putJsonObject("data") { put("state", "etftogo") } }.toString()

    /** A JSON number (not a string, not true/false). */
    private fun number(value: JsonElement?): Double? {
        val p = value as? JsonPrimitive ?: return null
        if (p.isString || p.booleanOrNull != null) return null
        return p.doubleOrNull?.takeIf { it.isFinite() }
    }
    private fun text(value: JsonElement?): String? = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun identifier(value: JsonElement?): String? {
        text(value)?.takeIf { it.isNotEmpty() }?.let { return it }
        val p = value as? JsonPrimitive ?: return null
        if (p.isString || p.booleanOrNull != null) return null
        return p.content.takeIf { p.doubleOrNull != null }
    }

    fun parse(raw: String): LiveEvent {
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return LiveEvent.Other
        return when (text(root["event"])) {
            "authenticated" -> LiveEvent.Authenticated
            "heartbeat", "pong" -> LiveEvent.Heartbeat
            "subscribed" -> {
                // One symbol answers with an object, several with an array; some versions put the fields at the top level.
                val entries = when (val data = root["data"]) {
                    is JsonArray -> data.mapNotNull { it as? JsonObject }
                    is JsonObject -> listOf(data)
                    else -> listOf(root)
                }
                val map = mutableMapOf<String, String>()
                for (entry in entries) {
                    val channel = text(entry["channel"]) ?: "aggregates"
                    val symbol = text(entry["symbol"]); val id = identifier(entry["id"])
                    if (channel == "aggregates" && symbol != null && id != null) map[symbol] = id
                }
                LiveEvent.Subscribed(map)
            }
            "data" -> {
                val data = root["data"] as? JsonObject
                if (text(root["channel"]) != "aggregates" || data == null) LiveEvent.Other
                else tick(data)?.let { LiveEvent.Tick(it) } ?: LiveEvent.Other
            }
            "error" -> {
                val data = root["data"] as? JsonObject
                val code = (number(root["code"]) ?: number(data?.get("code")) ?: 0.0).toInt()
                LiveEvent.Error(code, text(data?.get("message")) ?: text(root["message"]) ?: "")
            }
            else -> LiveEvent.Other
        }
    }

    fun tick(data: JsonObject): LiveTick? {
        val symbol = text(data["symbol"]) ?: return null
        if (!DataChecks.code(symbol)) return null
        val trial = (data["isTrial"] as? JsonPrimitive)?.booleanOrNull ?: false
        // During the trial match only lastPrice moves; closePrice is the last real trade.
        val price = (if (trial) number(data["lastPrice"]) else number(data["closePrice"]) ?: number(data["lastPrice"])) ?: return null
        if (price <= 0) return null
        val total = data["total"] as? JsonObject
        return LiveTick(symbol, price, number(data["change"]), number(data["changePercent"]), number(data["openPrice"]),
            number(data["highPrice"]), number(data["lowPrice"]), number(total?.get("tradeVolume")), text(data["date"]), trial,
            if (trial) number(data["closePrice"]) else null)
    }

    /** Field by field, because a push does not carry everything a REST quote does. Only the same trading day's figures carry over; the currency always does. */
    fun merge(previous: Quote?, tick: LiveTick, now: Instant = Instant.now()): Quote {
        val sameDay = previous != null && (tick.date == null || tick.date == previous.date)
        val base = if (sameDay) previous!! else Quote(tick.symbol, tick.price, null, tick.date ?: DataChecks.day(now), now, previous?.currency)
        return base.copy(
            symbol = tick.symbol, price = tick.price,
            change = tick.change ?: base.change, changePercent = tick.changePercent ?: base.changePercent,
            open = tick.open ?: base.open, high = tick.high ?: base.high, low = tick.low ?: base.low,
            volume = tick.volume ?: base.volume, date = tick.date ?: base.date, fetchedAt = now,
            trial = if (tick.trial) true else null, source = null,
            currency = base.currency ?: guessCurrency(tick.symbol),
        )
    }

    /**
     * The last real trade behind a pushed quote: the quote itself, or during a trial match the day's earlier real one,
     * else one rebuilt from the push's closePrice (the change measured from the same reference price).
     */
    fun realTrade(quote: Quote, tick: LiveTick, known: Quote?): Quote? {
        if (!tick.trial) return quote
        // The earlier one only while it is still the latest trade; the push says otherwise once the auction moved on.
        if (known != null && known.date == quote.date && known.trial != true && (tick.lastTrade == null || tick.lastTrade == known.price)) return known
        val trade = tick.lastTrade?.takeIf { it > 0 } ?: return null
        val change = tick.change
        val real = if (change != null && tick.price - change > 0) {
            val reference = tick.price - change
            quote.copy(price = trade, trial = null, change = Math.round((trade - reference) * 10000) / 10000.0,
                changePercent = Math.round((trade - reference) / reference * 10000) / 100.0)
        } else quote.copy(price = trade, trial = null, change = null, changePercent = null)
        return real.takeIf { it.isValid }
    }

    /** Foreign-currency share classes end in C or K; everything else on TWSE/TPEx trades in NT$. */
    fun guessCurrency(symbol: String): String = if (symbol.endsWith("C") || symbol.endsWith("K")) "UNKNOWN" else "TWD"

    /** Seconds before reconnect attempt [attempt]: exponential up to a minute, with jitter so devices do not reconnect together. */
    fun backoff(attempt: Int, random: Double = Math.random()): Double {
        val base = min(2.0.pow((maxOf(attempt, 1) - 1).toDouble()), 60.0)
        return base / 2 + base / 2 * random
    }
}

/** What 資料更新 shows about the feed (iPhone `LiveStatus`). */
data class LiveStatus(
    /** Market open, key present, app in front. */
    val running: Boolean = false,
    val marketOpen: Boolean = false,
    val connecting: Boolean = false,
    val reconnecting: Boolean = false,
    val subscribed: Set<String> = emptySet(),
    val pollSeconds: Int = 0,
    val paidPlan: Boolean = false,
    /** A Fugle key is saved; without one there is no intraday feed, only each day's close. */
    val hasKey: Boolean = false,
    val note: String = "",
    val lastUpdate: Instant? = null,
)

/** One WebSocket, so tests never reach a real socket (OkHttp in the app, [OkHttpLiveSockets]). */
interface LiveSocket {
    fun send(text: String)
    fun close()
}

interface LiveSocketListener {
    fun onText(text: String)
    /** The connection ended or failed; [code]/[reason] are the close frame's when there was one. */
    fun onEnded(code: Int?, reason: String)
}

fun interface LiveSockets { fun open(url: String, listener: LiveSocketListener): LiveSocket }

/** What the feed needs from the rest of the app (iPhone's `store`). */
interface LiveFeedHost {
    /** Symbols to keep fresh, most important first: the open detail page, holdings by value, then the watchlist. */
    fun targets(): List<String>
    /** Holdings and watchlist codes, whose last prices are saved when the feed stops. */
    fun kept(): Set<String>
    /** The saved quote of a code. */
    fun saved(symbol: String): Quote?
    /** Saves real trades (never trial-match prices), keeping the later price of each code. */
    fun save(quotes: Map<String, Quote>)
    /** A quote refresh is under way; polling waits for it. */
    fun refreshing(): Boolean
}

/**
 * The feed (iPhone `LiveFeed`). Every state change runs on [scope]; the socket's callbacks are posted onto it, so in
 * the app (viewModelScope, the main thread) nothing here is touched from two threads at once.
 */
class LiveFeed(
    private val scope: CoroutineScope,
    private val host: LiveFeedHost,
    private val readKey: () -> String,
    private val sockets: LiveSockets,
    private val http: MarketHttp,
    private val testing: Boolean = false,
    private val clock: () -> Instant = Instant::now,
    private val marketOpen: (Instant) -> Boolean = TaiwanMarket::isOpen,
    private val random: () -> Double = Math::random,
) {
    companion object {
        const val PAUSED_NOTE = "連不上即時串流，先改為定時更新，稍後自動再試。"
        private const val REST = "https://api.fugle.tw/marketdata/v1.0/stock"
        private val symbolPattern = Regex("^[0-9A-Z]{3,8}$")
        private val far = Instant.EPOCH
    }

    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    /** Streamed and polled prices of this session (iPhone `store.liveQuotes`); trial-match prices only show here. */
    val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()
    private val _status = MutableStateFlow(LiveStatus())
    val status: StateFlow<LiveStatus> = _status.asStateFlow()
    private val _focus = MutableStateFlow<String?>(null)
    /** The detail page on screen (iPhone `store.liveFocus`): streamed first. */
    val focus: StateFlow<String?> = _focus.asStateFlow()

    private var apiKey = ""
    private var active = false
    private var loop: Job? = null
    private var socket: LiveSocket? = null
    private var generation = 0
    private var authed = false
    private var subs = mutableMapOf<String, String>()
    private var pending = mutableMapOf<String, Instant>()
    private var cap = Int.MAX_VALUE
    private var paid: Boolean? = null
    private var retry = 0
    private var fails = 0
    /** Fugle refused the key (stream error 1000 or HTTP 401): no streaming until the key changes. */
    private var keyRejected = false
    /** Streaming rests for a while after connections that never authenticated (no network, captive portal). */
    private var pausedUntil = far
    private var note = ""
    private var busyUntil = far
    private var backoffUntil = far
    private var reconnectAt: Instant? = null
    private var lastMessage = far
    private var lastPing = far
    private var lastLoop: Instant? = null
    private var pollAt = far
    private var pollIndex = 0
    private var pollSeconds = 0
    private var polling = false
    private var catchUp = mutableListOf<String>()
    private val buffer = mutableMapOf<String, Quote>()
    private var flushQueued = false
    private var lastUpdate: Instant? = null
    private var wasWanted = false
    /** The last real trade of each symbol, saved instead of a trial-match price when the app leaves. */
    private val lastReal = mutableMapOf<String, Quote>()

    /** True while the 2.5 s loop runs. Without a key there is nothing to poll, so it stays false. */
    val isLooping: Boolean get() = loop != null

    private val wanted: Boolean get() = active && apiKey.isNotEmpty() && marketOpen(clock()) && !testing
    private val limit: Int get() = min(cap, if (paid == true) 280 else 5)

    /** The app came to the front: start the loop and connect if the market is open. */
    fun start() {
        if (active) return
        active = true
        apiKey = readKey()
        // No key, no loop: nothing to poll or stream. Saving a key calls restart(), which starts it.
        if (loop == null && apiKey.isNotEmpty()) {
            loop = scope.launch {
                while (isActive) {
                    delay(2500)
                    step()
                }
            }
        }
        resume()
    }

    /** The app left the front: close the stream, stop requests, keep the last prices of holdings and watchlist. */
    fun stop() {
        active = false; wasWanted = false
        loop?.cancel(); loop = null
        closeSocket()
        keepLastPrices()
        publish()
    }

    /** A new or removed key, or a new plan: start over. */
    fun restart() {
        keyRejected = false; fails = 0; cap = Int.MAX_VALUE; paid = null; note = ""; busyUntil = far; backoffUntil = far
        val wasActive = active
        stop()
        if (wasActive) start() else publish()
    }

    /** The detail page on screen changed (null when it closed). */
    fun focus(symbol: String?) {
        if (_focus.value == symbol) return
        _focus.value = symbol
        syncSoon()
    }

    /** Which symbols matter changed (a detail page opened, holdings or watchlist edited). */
    fun syncSoon() {
        scope.launch { delay(1000); sync() }
    }

    private fun resume() {
        retry = 0; closeSocket(); reconnectAt = null
        pollAt = far; lastLoop = clock()
        // Each return to the app tries streaming again, unless Fugle refused the key.
        fails = 0; pausedUntil = far
        if (note == PAUSED_NOTE) note = ""
        wasWanted = wanted
        if (!wanted) { publish(); return }
        // The stream may not resend current prices, so the most important symbols are fetched once first.
        catchUp = if (paid == true) mutableListOf() else targets().take(5).toMutableList()
        connect()
        publish()
    }

    internal suspend fun step() {
        val now = clock()
        // Measured from the end of the previous step, so a slow request is not taken for a frozen app.
        val gap = lastLoop?.let { Duration.between(it, now).toMillis() / 1000.0 } ?: 0.0
        try {
            val want = wanted
            // The session just ended: save the day's last prices of holdings and watchlist.
            if (wasWanted && !want) keepLastPrices()
            wasWanted = want
            if (!want) { if (socket != null) closeSocket(); publish(); return }
            if (gap > 15) { resume(); return } // the app was frozen and its timers stood still
            val open = socket
            if (open != null && authed) {
                if (seconds(lastMessage, now) > 35) { closeSocket(); scheduleReconnect() }
                else if (seconds(lastPing, now) > 25) { lastPing = now; open.send(LiveProtocol.ping()) }
            } else if (open == null && (reconnectAt ?: far) <= now) {
                connect()
            }
            // A refresh draws on the same request allowance, so polling waits for it.
            if (now < backoffUntil || polling || host.refreshing()) return
            if (now >= pollAt) poll()
        } finally {
            lastLoop = clock()
        }
    }

    private fun seconds(from: Instant, to: Instant): Double = Duration.between(from, to).toMillis() / 1000.0

    /* ---------- stream ---------- */
    private fun connect() {
        val now = clock()
        if (socket != null || keyRejected || now < busyUntil || now < pausedUntil || !wanted) return
        reconnectAt = null
        generation += 1
        val current = generation
        authed = false; subs = mutableMapOf(); pending = mutableMapOf(); lastMessage = now
        val opened = sockets.open(LiveProtocol.ENDPOINT, object : LiveSocketListener {
            override fun onText(text: String) { scope.launch { if (generation == current) handle(text) } }
            override fun onEnded(code: Int?, reason: String) { scope.launch { if (generation == current) socketEnded(code, reason) } }
        })
        socket = opened
        // The key goes only in the auth message, never in the address.
        opened.send(LiveProtocol.auth(apiKey))
        publish()
    }

    internal fun handle(text: String) {
        lastMessage = clock()
        when (val event = LiveProtocol.parse(text)) {
            LiveEvent.Authenticated -> {
                authed = true; retry = 0; fails = 0; note = ""; subs = mutableMapOf(); pending = mutableMapOf(); lastPing = clock()
                sync()
            }
            is LiveEvent.Subscribed -> {
                for ((symbol, id) in event.ids) { subs[symbol] = id; pending.remove(symbol) }
                publish()
            }
            is LiveEvent.Tick -> {
                val tick = event.tick
                val previous = buffer[tick.symbol] ?: _quotes.value[tick.symbol] ?: host.saved(tick.symbol)
                val quote = LiveProtocol.merge(previous, tick, clock())
                if (quote.isValid) {
                    buffer[tick.symbol] = quote; queueFlush()
                    LiveProtocol.realTrade(quote, tick, lastReal[tick.symbol])?.let { lastReal[tick.symbol] = it }
                }
            }
            is LiveEvent.Error -> failed(event.code, event.message)
            LiveEvent.Heartbeat, LiveEvent.Other -> Unit
        }
    }

    private fun failed(code: Int, message: String) {
        when {
            code == 1000 -> { keyRejected = true; note = "富果拒絕這把金鑰，請到「富果行情連線」重新確認。"; closeSocket() }
            code == 1003 || message.contains("maximum number of connections", ignoreCase = true) -> busy()
            code == 1001 -> { cap = subs.size; pending = mutableMapOf(); note = "已達即時訂閱上限，其餘改為定時更新。" }
        }
        publish()
    }

    private fun busy() {
        closeSocket()
        busyUntil = clock().plusSeconds(60)
        note = "同一把金鑰正在其他裝置即時連線，這裡先改為定時更新。"
    }

    private fun socketEnded(code: Int?, reason: String) {
        val wasAuthed = authed
        socket = null; authed = false; subs = mutableMapOf(); pending = mutableMapOf()
        generation += 1
        if (code == 1013 || reason.contains("maximum number of connections", ignoreCase = true)) { busy(); publish(); return }
        if (keyRejected) { publish(); return }
        if (!wasAuthed) {
            fails += 1
            // Three connections in a row that never authenticated: rest for five minutes, polling meanwhile.
            if (fails >= 3) {
                fails = 0; retry = 0; reconnectAt = null; pausedUntil = clock().plusSeconds(300); note = PAUSED_NOTE; publish(); return
            }
        }
        scheduleReconnect()
    }

    private fun scheduleReconnect() {
        retry += 1
        reconnectAt = clock().plusMillis((LiveProtocol.backoff(retry, random()) * 1000).toLong())
        publish()
    }

    private fun closeSocket() {
        generation += 1
        socket?.close()
        socket = null; authed = false; subs = mutableMapOf(); pending = mutableMapOf()
    }

    private fun targets(): List<String> {
        val out = LinkedHashSet<String>()
        _focus.value?.let { if (DataChecks.code(it)) out += it }
        host.targets().filter { DataChecks.code(it) }.forEach { out += it }
        return out.toList()
    }

    /** Unsubscribe what is no longer wanted (by the ids the server returned), subscribe what is missing. */
    private fun sync() {
        val open = socket
        if (open == null || !authed) { publish(); return }
        val now = clock()
        pending = pending.filterValues { seconds(it, now) < 10 }.toMutableMap()
        val want = targets().take(limit)
        val drop = subs.filterKeys { it !in want }
        if (drop.isNotEmpty()) {
            open.send(LiveProtocol.unsubscribe(drop.values.toList()))
            drop.keys.forEach { subs.remove(it) }
        }
        val room = maxOf(0, limit - subs.size - pending.size)
        val add = want.filter { subs[it] == null && pending[it] == null }.take(room)
        if (add.isNotEmpty()) {
            add.forEach { pending[it] = now }
            open.send(LiveProtocol.subscribe(add))
        }
        publish()
    }

    /* ---------- REST ---------- */
    private suspend fun request(path: String, symbol: String, query: String = ""): ByteArray {
        if (!symbolPattern.matches(symbol)) throw StoreError.InvalidQuote
        return http.get("$REST/$path/$symbol$query", apiKey)
    }

    private suspend fun quote(symbol: String): Quote {
        val value = com.sonia.etftogo.core.sources.Fugle.decode(request("intraday/quote", symbol), symbol, clock())
        return value.copy(currency = host.saved(symbol)?.currency ?: LiveProtocol.guessCurrency(symbol))
    }

    private suspend fun snapshot(): Map<String, Quote> {
        val out = mutableMapOf<String, Quote>()
        for (market in listOf("TSE", "OTC")) {
            val bytes = request("snapshot/quotes", market, "?type=ALLBUT0999")
            val root = runCatching { Json.parseToJsonElement(String(bytes, Charsets.UTF_8)) as? JsonObject }.getOrNull() ?: continue
            val rows = root["data"] as? JsonArray ?: continue
            val day = (root["date"] as? JsonPrimitive)?.contentOrNull ?: DataChecks.day(clock())
            for (row in rows) {
                val fields = (row as? JsonObject)?.toMutableMap() ?: continue
                if (fields["date"] == null) fields["date"] = JsonPrimitive(day)
                fields["tradeVolume"]?.let { fields["total"] = JsonObject(mapOf("tradeVolume" to it)) }
                val tick = LiveProtocol.tick(JsonObject(fields)) ?: continue
                val quote = LiveProtocol.merge(host.saved(tick.symbol), tick, clock())
                if (quote.isValid) {
                    out[tick.symbol] = quote
                    LiveProtocol.realTrade(quote, tick, lastReal[tick.symbol])?.let { lastReal[tick.symbol] = it }
                }
            }
        }
        return out
    }

    private fun streamedRecently(symbol: String): Boolean {
        if (subs[symbol] == null) return false
        val current = buffer[symbol] ?: _quotes.value[symbol] ?: return false
        return seconds(current.fetchedAt, clock()) < 6
    }

    /**
     * Paid plans: the whole market every 5 s. Free plan: one quote per step, so a round stays near 40 requests a minute
     * after first catching up the symbols the stream has not sent yet.
     */
    private suspend fun poll() {
        polling = true
        try {
            if (paid != false) {
                val quotes = snapshot()
                paid = true
                for ((symbol, quote) in quotes) if (!streamedRecently(symbol)) buffer[symbol] = quote
                pollAt = clock().plusSeconds(5)
                queueFlush()
                return
            }
            if (catchUp.isNotEmpty()) {
                val symbol = catchUp.removeAt(0)
                val value = quote(symbol)
                if (!streamedRecently(symbol)) { buffer[symbol] = value; queueFlush() }
                if (value.trial != true) lastReal[symbol] = value
                pollAt = clock().plusMillis(1200)
                return
            }
            val rest = targets().filter { subs[it] == null }
            if (rest.isEmpty()) { pollSeconds = 0; pollAt = clock().plusSeconds(10); publish(); return }
            val cycle = maxOf(10.0, rest.size * 60.0 / 40)
            pollSeconds = cycle.roundToInt()
            val symbol = rest[pollIndex % rest.size]
            pollIndex += 1
            val value = quote(symbol)
            if (!streamedRecently(symbol)) { buffer[symbol] = value; queueFlush() }
            if (value.trial != true) lastReal[symbol] = value
            pollAt = clock().plusMillis((maxOf(1.5, cycle / rest.size) * 1000).toLong())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (error is StoreError.Http && error.code == 403 && paid != false) { paid = false; pollAt = clock(); publish(); return }
            restFailed(error)
            pollAt = clock().plusSeconds(15)
        } finally {
            polling = false
        }
    }

    private fun restFailed(error: Exception) {
        if (error !is StoreError.Http) return
        if (error.code == 429) { backoffUntil = clock().plusSeconds(60); note = "報價請求次數已達上限，1 分鐘後再更新。"; publish() }
        if (error.code == 401) { keyRejected = true; closeSocket(); note = "金鑰無效或已失效，請重新確認。"; publish() }
    }

    /* ---------- publishing ---------- */
    /** Prices reach the screen at most every 0.7 s. */
    private fun queueFlush() {
        if (flushQueued) return
        flushQueued = true
        scope.launch { delay(700); flush() }
    }

    private fun flush() {
        flushQueued = false
        if (buffer.isEmpty()) return
        _quotes.value = _quotes.value + buffer
        buffer.clear()
        lastUpdate = clock()
        publish()
    }

    private fun publish() {
        val open = socket
        val status = LiveStatus(
            running = wanted, marketOpen = marketOpen(clock()), connecting = open != null && !authed,
            reconnecting = open == null && reconnectAt != null, subscribed = subs.keys.toSet(), pollSeconds = pollSeconds,
            paidPlan = paid == true, hasKey = apiKey.isNotEmpty() || (!active && readKey().isNotEmpty()), note = note, lastUpdate = lastUpdate,
        )
        if (_status.value != status) _status.value = status
    }

    /** Saves the latest streamed prices of holdings and watchlist, so the next launch starts from them. */
    private fun keepLastPrices() {
        flush()
        val shown = _quotes.value
        val keep = host.kept()
        // A trial-match price is not a trade, so the last real one is saved instead.
        val save = keep.mapNotNull { symbol ->
            val live = shown[symbol] ?: return@mapNotNull null
            val quote = (if (live.trial == true) lastReal[symbol] else live)?.takeIf { it.isValid } ?: return@mapNotNull null
            if ((host.saved(symbol)?.fetchedAt ?: Instant.MIN) < quote.fetchedAt) symbol to quote else null
        }.toMap()
        if (save.isNotEmpty()) host.save(save)
        // Trial-match prices are not shown once the feed stops: the saved real trade (or the last one seen) takes over.
        if (shown.values.any { it.trial == true }) {
            val kept = shown.filterValues { it.trial != true }.toMutableMap()
            for ((symbol, quote) in shown) if (quote.trial == true) lastReal[symbol]?.takeIf { it.date == quote.date }?.let { kept[symbol] = it }
            _quotes.value = kept
        }
    }

    /**
     * A manual refresh's trial-match prices only show (through [quotes]) and are never saved as the day's price
     * (iPhone `keepFetched`): a real trade streamed in since [started], or anything newer, is kept.
     */
    fun showTrial(fetched: Map<String, Quote>, started: Instant) {
        val trial = fetched.filterValues { it.trial == true }
        if (trial.isEmpty()) return
        val next = _quotes.value.toMutableMap()
        for ((symbol, new) in trial) {
            val old = next[symbol]
            if (old == null || !((old.trial != true && old.date == new.date && old.fetchedAt >= started) || old.fetchedAt > new.fetchedAt)) next[symbol] = new
        }
        _quotes.value = next
    }

    /** Codes streamed or polled in the last minute: a list refresh skips them (iPhone `refresh`'s `stale`). */
    fun fresh(symbol: String): Boolean = _quotes.value[symbol]?.let { seconds(it.fetchedAt, clock()) < 60 } ?: false
}
