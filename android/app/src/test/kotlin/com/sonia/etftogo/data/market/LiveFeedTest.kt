package com.sonia.etftogo.data.market

import com.sonia.etftogo.core.models.OPEN_DATA_SOURCE
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.ui.sources.QuoteFeedStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** iPhone `PortfolioTests.testLiveProtocolMessages`, `testRealTradeBehindTrialMatch`, `testLiveMergeKeepsMissingFields`, `ShellHelpersTests.testQuoteFeedRowFollowsTheFeed`, and the feed itself. */
@OptIn(ExperimentalCoroutinesApi::class)
class LiveFeedTest {
    private fun tickOf(raw: String): LiveTick = (LiveProtocol.parse(raw) as LiveEvent.Tick).tick

    @Test fun protocolMessages() {
        assertEquals(LiveEvent.Authenticated, LiveProtocol.parse("""{"event":"authenticated","data":{"message":"Authenticated successfully"}}"""))
        assertEquals(LiveEvent.Subscribed(mapOf("2330" to "abc")), LiveProtocol.parse("""{"event":"subscribed","data":{"id":"abc","channel":"aggregates","symbol":"2330"}}"""))
        assertEquals(LiveEvent.Subscribed(mapOf("2330" to "a", "0050" to "b")),
            LiveProtocol.parse("""{"event":"subscribed","data":[{"id":"a","channel":"aggregates","symbol":"2330"},{"id":"b","channel":"aggregates","symbol":"0050"}]}"""))
        assertEquals(LiveEvent.Error(1001, "Subscription limit exceeded"), LiveProtocol.parse("""{"event":"error","data":{"code":1001,"message":"Subscription limit exceeded"}}"""))
        assertEquals(LiveEvent.Heartbeat, LiveProtocol.parse("""{"event":"heartbeat","data":{"time":1}}"""))
        assertEquals(LiveEvent.Other, LiveProtocol.parse("not json"))
        val tick = tickOf("""{"event":"data","channel":"aggregates","data":{"date":"2026-10-16","symbol":"2330","openPrice":1450,"highPrice":1465,"lowPrice":1445,"closePrice":1460,"lastPrice":1460,"change":15,"changePercent":1.04,"total":{"tradeVolume":21034},"isTrial":false}}""")
        assertEquals(1460.0, tick.price); assertEquals(21034.0, tick.volume); assertEquals("2026-10-16", tick.date); assertFalse(tick.trial)
        val early = tickOf("""{"event":"data","channel":"aggregates","data":{"symbol":"2330","lastPrice":1455,"closePrice":1440,"isTrial":true}}""")
        assertEquals(1455.0, early.price, "During the trial match the matched price is shown"); assertTrue(early.trial)
        assertEquals(LiveEvent.Other, LiveProtocol.parse("""{"event":"data","channel":"aggregates","data":{"symbol":"../x","closePrice":1}}"""))
        // The key only ever travels in the auth message, never in the address.
        val auth = Json.parseToJsonElement(LiveProtocol.auth("k-123")).jsonObject
        assertEquals("k-123", auth["data"]!!.jsonObject["apikey"]!!.jsonPrimitive.content)
        assertFalse(LiveProtocol.ENDPOINT.contains("k-123"))
        assertEquals(0.5, LiveProtocol.backoff(1, 0.0))
        assertEquals(60.0, LiveProtocol.backoff(20, 1.0))
        // 0 is still a number.
        val even = tickOf("""{"event":"data","channel":"aggregates","data":{"date":"2026-10-16","symbol":"0050","closePrice":109,"change":0,"changePercent":0,"total":{"tradeVolume":1},"isTrial":false}}""")
        assertEquals(0.0, even.change); assertEquals(0.0, even.changePercent); assertEquals(1.0, even.volume)
        assertEquals(1.0, tickOf("""{"event":"data","channel":"aggregates","data":{"symbol":"0050","closePrice":110,"change":1}}""").change)
        val saved = Quote("0050", 108.0, 1.2, "2026-10-16", Instant.EPOCH, "TWD", change = 1.3)
        assertEquals(0.0, LiveProtocol.merge(saved, even).change, "A flat stock shows no change, not the previous one")
        assertEquals(LiveEvent.Subscribed(mapOf("0050" to "1")), LiveProtocol.parse("""{"event":"subscribed","data":{"id":1,"channel":"aggregates","symbol":"0050"}}"""))
        assertEquals("""{"event":"subscribe","data":{"channel":"aggregates","symbols":["0050","2330"]}}""", LiveProtocol.subscribe(listOf("0050", "2330")))
        assertEquals("""{"event":"unsubscribe","data":{"ids":["a"]}}""", LiveProtocol.unsubscribe(listOf("a")))
    }

    @Test fun realTradeBehindTrialMatch() {
        val tick = LiveTick("2330", 1455.0, change = 15.0, changePercent = 1.04, date = "2026-10-16", trial = true, lastTrade = 1460.0)
        val shown = LiveProtocol.merge(null, tick)
        assertEquals(1455.0, shown.price); assertEquals(true, shown.trial)
        val rebuilt = assertNotNull(LiveProtocol.realTrade(shown, tick, null))
        assertEquals(1460.0, rebuilt.price); assertNull(rebuilt.trial)
        assertEquals(20.0, rebuilt.change!!, 0.0001); assertEquals(1.39, rebuilt.changePercent!!, 0.001)
        val same = Quote("2330", 1460.0, 1.39, "2026-10-16", Instant.now(), "TWD", change = 20.0, volume = 5000.0)
        assertEquals(5000.0, LiveProtocol.realTrade(shown, tick, same)?.volume, "The day's real trade is kept while it is still the latest")
        val morning = Quote("2330", 1450.0, 0.69, "2026-10-16", Instant.now(), "TWD", change = 10.0)
        assertEquals(1460.0, LiveProtocol.realTrade(shown, tick, morning)?.price, "A later trade from the push replaces an earlier one")
        val trade = tick.copy(trial = false, lastTrade = null)
        assertEquals(1455.0, LiveProtocol.realTrade(LiveProtocol.merge(null, trade), trade, morning)?.price)
        assertEquals(1460.0, tickOf("""{"event":"data","channel":"aggregates","data":{"symbol":"2330","lastPrice":1455,"closePrice":1460,"isTrial":true}}""").lastTrade)
    }

    @Test fun mergeKeepsMissingFields() {
        val saved = Quote("0050", 100.0, 1.0, "2026-10-16", Instant.EPOCH, "TWD", 1.0, 99.0, 101.0, 98.0, 5000.0, OPEN_DATA_SOURCE)
        val now = Instant.parse("2026-10-16T02:00:00Z")
        val tick = LiveTick("0050", 102.0, change = 2.0, changePercent = 2.0, high = 102.0, date = "2026-10-16")
        val merged = LiveProtocol.merge(saved, tick, now)
        assertEquals(102.0, merged.price); assertEquals(99.0, merged.open); assertEquals(102.0, merged.high); assertEquals(5000.0, merged.volume)
        assertEquals("2026-10-16", merged.date); assertEquals(now, merged.fetchedAt); assertNull(merged.trial); assertFalse(merged.isDailyClose); assertEquals("TWD", merged.currency)
        val fresh = LiveProtocol.merge(saved.copy(date = "2026-10-15"), tick, now)
        assertNull(fresh.open, "Yesterday's open, low and volume do not carry into today"); assertNull(fresh.low); assertNull(fresh.volume)
        assertEquals(102.0, fresh.high); assertEquals("TWD", fresh.currency); assertEquals("2026-10-16", fresh.date)
        val foreign = LiveProtocol.merge(null, LiveTick("00953K", 10.0, trial = true))
        assertEquals("UNKNOWN", foreign.currency); assertEquals(true, foreign.trial)
    }

    @Test fun quoteFeedRowFollowsTheFeed() {
        var status = LiveStatus()
        assertEquals(QuoteFeedStatus("每日收盤", QuoteFeedStatus.Tone.INFO, null), QuoteFeedStatus.of(false, status))
        assertEquals("收盤後", QuoteFeedStatus.of(true, status).status, "A key alone is not 盤中即時")
        status = status.copy(marketOpen = true)
        assertEquals("未連線", QuoteFeedStatus.of(true, status).status)
        status = status.copy(connecting = true)
        assertEquals(QuoteFeedStatus("連線中", QuoteFeedStatus.Tone.WAITING, null), QuoteFeedStatus.of(true, status))
        status = status.copy(running = true)
        assertEquals(QuoteFeedStatus("盤中即時", QuoteFeedStatus.Tone.OK, null), QuoteFeedStatus.of(true, status))
        status = status.copy(note = "金鑰已在其他裝置使用")
        assertEquals(QuoteFeedStatus("連線提醒", QuoteFeedStatus.Tone.ALERT, "金鑰已在其他裝置使用"), QuoteFeedStatus.of(true, status))
        assertEquals("每日收盤", QuoteFeedStatus.of(false, status).status, "Without a key there is no feed to report")
    }

    // --- the feed ------------------------------------------------------------------------------------------------------

    private class FakeSocket(val url: String, val listener: LiveSocketListener) : LiveSocket {
        val sent = mutableListOf<String>()
        var closed = false
        override fun send(text: String) { sent += text }
        override fun close() { closed = true }
    }

    private class Host(var holdings: List<String> = emptyList(), var favorites: Set<String> = emptySet()) : LiveFeedHost {
        val savedQuotes = mutableMapOf<String, Quote>()
        override fun targets() = holdings + favorites.sorted()
        override fun kept() = holdings.toSet() + favorites
        override fun saved(symbol: String) = savedQuotes[symbol]
        override fun save(quotes: Map<String, Quote>) { savedQuotes += quotes }
        override fun refreshing() = false
    }

    private class Rig(scope: TestScope, key: String = "k-123", open: Boolean = true, testing: Boolean = false, val host: Host = Host(listOf("0050", "2330", "006208", "00878", "0056", "00919"))) {
        val sockets = mutableListOf<FakeSocket>()
        var marketOpen = open
        // The paid snapshot is refused (free plan), then each REST quote answers with nothing new.
        val http = RecordedHttp(fail = { com.sonia.etftogo.core.models.StoreError.Http(403) })
        val feed = LiveFeed(scope, host, { key }, { url, listener -> FakeSocket(url, listener).also { sockets += it } }, http, testing,
            clock = { Instant.ofEpochMilli(scope.testScheduler.currentTime).plusSeconds(1_800_000_000) }, marketOpen = { marketOpen }, random = { 0.0 })
        val socket: FakeSocket get() = sockets.last()
    }

    @Test fun keyOnlyInTheAuthMessageAndTopFiveSubscribed() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        assertEquals(1, rig.sockets.size)
        assertEquals(LiveProtocol.ENDPOINT, rig.socket.url, "The address never carries the key")
        assertEquals(LiveProtocol.auth("k-123"), rig.socket.sent.first(), "The key goes first, in the auth message")
        assertTrue(rig.feed.status.value.connecting)
        rig.socket.listener.onText("""{"event":"authenticated"}"""); runCurrent()
        assertEquals(LiveProtocol.subscribe(listOf("0050", "2330", "006208", "00878", "0056")), rig.socket.sent.last(), "Free plan: 5 subscriptions, most important first")
        rig.socket.listener.onText("""{"event":"subscribed","data":[{"id":"a","channel":"aggregates","symbol":"0050"}]}"""); runCurrent()
        assertEquals(setOf("0050"), rig.feed.status.value.subscribed)
        assertTrue(rig.feed.status.value.running)
        rig.feed.stop()
    }

    @Test fun pushedPricesReachTheScreenAndTheRealTradeIsSavedOnLeaving() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        rig.socket.listener.onText("""{"event":"authenticated"}""")
        rig.socket.listener.onText("""{"event":"data","channel":"aggregates","data":{"date":"2026-10-16","symbol":"0050","closePrice":110,"change":1,"isTrial":false}}""")
        rig.socket.listener.onText("""{"event":"data","channel":"aggregates","data":{"date":"2026-10-16","symbol":"2330","lastPrice":1455,"closePrice":1460,"change":15,"isTrial":true}}""")
        runCurrent()
        assertTrue(rig.feed.quotes.value.isEmpty(), "Prices reach the screen at most every 0.7 s")
        advanceTimeBy(800)
        assertEquals(110.0, rig.feed.quotes.value["0050"]?.price)
        assertEquals(true, rig.feed.quotes.value["2330"]?.trial)
        rig.feed.stop()
        assertTrue(rig.socket.closed, "Leaving the front closes the stream")
        assertEquals(110.0, rig.host.savedQuotes["0050"]?.price)
        assertEquals(1460.0, rig.host.savedQuotes["2330"]?.price, "A trial-match price is never saved: the last real trade is")
        assertEquals(1460.0, rig.feed.quotes.value["2330"]?.price, "Nor shown once the feed stops")
        assertFalse(rig.feed.isLooping)
    }

    @Test fun nothingRunsWithoutKeyOutsideTheSessionOrInUiTests() = runTest {
        for (rig in listOf(Rig(this, key = ""), Rig(this, open = false), Rig(this, testing = true))) {
            rig.feed.start()
            runCurrent()
            assertTrue(rig.sockets.isEmpty())
            assertFalse(rig.feed.status.value.running)
            rig.feed.stop()
        }
        assertFalse(Rig(this, key = "").also { it.feed.start() }.feed.isLooping, "No key, no loop")
    }

    @Test fun theSessionEndingClosesTheStream() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        rig.socket.listener.onText("""{"event":"authenticated"}""")
        rig.socket.listener.onText("""{"event":"data","channel":"aggregates","data":{"date":"2026-10-16","symbol":"0050","closePrice":110,"isTrial":false}}""")
        advanceTimeBy(800)
        rig.marketOpen = false
        advanceTimeBy(2600)
        assertTrue(rig.socket.closed)
        assertEquals(110.0, rig.host.savedQuotes["0050"]?.price, "The day's last price is kept when the session ends")
        assertFalse(rig.feed.status.value.running)
        rig.feed.stop()
    }

    @Test fun refusedKeyStopsStreamingUntilTheKeyChanges() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        rig.socket.listener.onText("""{"event":"error","data":{"code":1000,"message":"Invalid key"}}"""); runCurrent()
        assertTrue(rig.socket.closed)
        assertEquals("富果拒絕這把金鑰，請到「富果行情連線」重新確認。", rig.feed.status.value.note)
        advanceTimeBy(10_000)
        assertEquals(1, rig.sockets.size, "No reconnecting with a refused key")
        rig.feed.restart()
        assertEquals(2, rig.sockets.size, "A new key starts over")
        rig.feed.stop()
    }

    @Test fun anotherDeviceOnTheSameKeyWaitsAMinute() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        rig.socket.listener.onText("""{"event":"error","data":{"code":1003,"message":"Maximum number of connections reached"}}"""); runCurrent()
        assertEquals("同一把金鑰正在其他裝置即時連線，這裡先改為定時更新。", rig.feed.status.value.note)
        advanceTimeBy(50_000)
        assertEquals(1, rig.sockets.size)
        advanceTimeBy(15_000)
        assertEquals(2, rig.sockets.size, "Tries again after a minute")
        rig.feed.stop()
    }

    @Test fun threeConnectionsThatNeverAuthenticatePauseStreaming() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        repeat(3) {
            rig.socket.listener.onEnded(null, "network down"); runCurrent()
            advanceTimeBy(3000)
        }
        assertEquals(LiveFeed.PAUSED_NOTE, rig.feed.status.value.note)
        val count = rig.sockets.size
        advanceTimeBy(60_000)
        assertEquals(count, rig.sockets.size, "Rests for five minutes")
        rig.feed.stop()
    }

    @Test fun focusedPageIsStreamedFirst() = runTest {
        val rig = Rig(this)
        rig.feed.start()
        rig.socket.listener.onText("""{"event":"authenticated"}"""); runCurrent()
        rig.socket.listener.onText("""{"event":"subscribed","data":[{"id":"a","channel":"aggregates","symbol":"0050"},{"id":"b","channel":"aggregates","symbol":"2330"},{"id":"c","channel":"aggregates","symbol":"006208"},{"id":"d","channel":"aggregates","symbol":"00878"},{"id":"e","channel":"aggregates","symbol":"0056"}]}""")
        runCurrent()
        rig.feed.focus("00940")
        advanceTimeBy(1100)
        assertEquals(LiveProtocol.unsubscribe(listOf("e")), rig.socket.sent[rig.socket.sent.size - 2], "The last of five makes room")
        assertEquals(LiveProtocol.subscribe(listOf("00940")), rig.socket.sent.last())
        rig.feed.stop()
    }
}
