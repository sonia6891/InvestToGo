package com.sonia.etftogo.battle

import com.sonia.etftogo.account.AuthError
import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.account.FakeTransport
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.BattleTransportError
import com.sonia.etftogo.core.game.DeckCardSerializer
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.ServerBattle
import com.sonia.etftogo.core.models.Portfolio
import kotlinx.coroutines.test.runTest
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The battle client on Android (iPhone BattleBackendTests): the Edge Function call, the in-memory server, the service. */
class BattleServiceTest {
    private val deck = Battle.demoDeckA.joinToString(",", "[", "]") { DeckCardSerializer.toJson(it).toString() }
    private val waiting = """{"ok":true,"battle":{"id":"b1","code":"123456","status":"waiting","side":"a","challenger":"小明","opponent":null,
        "deck_a":$deck,"deck_b":null,"seed":null,"created_at":"2026-12-06T04:00:00Z","expires_at":"2026-12-13T04:00:00Z","accepted_at":null}}"""

    // MARK: The Edge Function

    @Test
    fun callsGoToTheBattleFunctionWithTheAccountsToken() = runTest {
        val http = FakeTransport { FakeTransport.json(200, waiting) }
        val battle = SupabaseBattleBackend(http).issue(Battle.demoDeckA, "token-1")
        assertEquals("b1", battle.id)
        val sent = http.sent.single()
        assertEquals("POST", sent.method)
        assertEquals("${CloudConfig.base}/functions/v1/etftogo-battle", sent.url)
        assertEquals("Bearer token-1", sent.headers["Authorization"])
        assertEquals("application/json", sent.headers["Content-Type"])
        assertTrue(sent.headers.containsKey("apikey"))
        assertTrue(sent.body.startsWith("""{"action":"issue","deck":[{"code":"0050""""), sent.body)
        assertFalse("email" in sent.body || "amount" in sent.body, "Only the cards go out")
    }

    @Test
    fun failuresReadAsTheServerSaidThem() = runTest {
        assertFailsWith<BattleTransportError.Offline> { SupabaseBattleBackend(FakeTransport.offline()).list("t") }
        assertFailsWith<BattleTransportError.Unauthorized> {
            SupabaseBattleBackend(FakeTransport { FakeTransport.json(401, """{"error":"登入已過期，請重新登入。"}""") }).list("t")
        }
        val refused = assertFailsWith<BattleTransportError.Server> {
            SupabaseBattleBackend(FakeTransport { FakeTransport.json(404, """{"error":"找不到這個挑戰碼，可能打錯或已經失效。"}""") }).peek("999999", "t")
        }
        assertEquals("找不到這個挑戰碼，可能打錯或已經失效。", refused.text)
        val body = FakeTransport { FakeTransport.json(200, """{"ok":true,"nickname":"小明"}""") }
        assertEquals("小明", SupabaseBattleBackend(body).setNickname("小明", "t"))
        assertEquals("""{"action":"nickname","nickname":"小明"}""", body.sent.single().body)
    }

    // MARK: The in-memory server

    @Test
    fun theMemoryServerPlaysTheDemoChallenge() = runTest {
        val server = MemoryBattleBackend()
        assertNull(server.nickname("t"))
        assertEquals(BattleText.nicknameRequired, assertFailsWith<BattleTransportError.Server> { server.issue(Battle.demoDeckA, "t") }.text)
        assertEquals("小明", server.setNickname("　小明　", "t"))
        val preview = server.peek(MemoryBattleBackend.demoCode, "t")
        assertEquals("小存", preview.challenger)
        assertEquals(5, preview.cards.size)
        assertEquals(BattleText.codeNotFound, assertFailsWith<BattleTransportError.Server> { server.peek(MemoryBattleBackend.missingCode, "t") }.text)
        val done = server.accept(MemoryBattleBackend.demoCode, Battle.demoDeckA, "t")
        assertEquals(BattleSide.B, done.side)
        assertEquals(BattleText.codeUsed, assertFailsWith<BattleTransportError.Server> { server.peek(MemoryBattleBackend.demoCode, "t") }.text)
        val issued = server.issue(Battle.demoDeckA, "t")
        assertEquals(MemoryBattleBackend.issuedCode, issued.code)
        assertEquals(BattleText.ownChallenge, assertFailsWith<BattleTransportError.Server> { server.peek(issued.code, "t") }.text)
        assertTrue(server.list("t").all { it.status == ServerBattle.Status.DONE }, "小存 accepts what this phone issued")
    }

    // MARK: The service

    private class Games : BattleGames {
        var game = GameState()
        override fun update(change: (GameState) -> GameState) { game = change(game) }
        override fun portfolio(): Portfolio = Portfolio(game = game)
    }

    private fun service(backend: BattleBackend, games: Games = Games(), signedIn: () -> Boolean = { true },
                        tokens: MutableList<Boolean> = mutableListOf(), syncs: MutableList<Unit> = mutableListOf(), now: () -> Instant = Instant::now) =
        BattleService(backend, signedIn, { refresh -> tokens += refresh; if (refresh) "fresh" else "old" }, { syncs += Unit }, games, now)

    @Test
    fun aRefusedTokenIsRefreshedOnce() = runTest {
        val seen = mutableListOf<String>()
        val backend = object : BattleBackend by MemoryBattleBackend() {
            override suspend fun nickname(token: String): String? {
                seen += token
                if (token == "old") throw BattleTransportError.Unauthorized
                return "小明"
            }
        }
        val tokens = mutableListOf<Boolean>()
        val battles = service(backend, tokens = tokens)
        battles.loadNickname()
        assertEquals(listOf("old", "fresh"), seen)
        assertEquals(listOf(false, true), tokens)
        assertEquals("小明", battles.nickname.value)
        assertTrue(battles.nicknameLoaded.value)
    }

    @Test
    fun nothingIsCalledWhileSignedOut() = runTest {
        val battles = service(MemoryBattleBackend(), signedIn = { false })
        assertFailsWith<BattleSignedOut> { battles.loadNickname() }
        assertFailsWith<BattleSignedOut> { battles.issue(Battle.demoDeckA) }
        battles.refreshIfStale()
        assertEquals(BattleText.signedOut, BattleService.message(BattleSignedOut()))
    }

    @Test
    fun acceptingSyncsFirstAndKeepsTheBattleOnce() = runTest {
        val games = Games()
        val syncs = mutableListOf<Unit>()
        val battles = service(MemoryBattleBackend(MemoryBattleBackend.demoNickname), games, syncs = syncs)
        battles.loadNickname()
        val id = battles.accept(MemoryBattleBackend.demoCode, Battle.demoDeckA)
        assertEquals(1, syncs.size)
        val record = games.game.battleHistory.single { it.id == id }
        assertEquals("小存", record.opponent)
        assertTrue(battles.rewards.value.containsKey(id))
        battles.refresh()
        assertEquals(1, games.game.battleHistory.count { it.id == id }, "A battle is kept once")
    }

    @Test
    fun issuedChallengesWaitUntilAccepted() = runTest {
        val battles = service(MemoryBattleBackend(MemoryBattleBackend.demoNickname))
        val issued = battles.issue(Battle.demoDeckA)
        assertEquals(listOf(issued.id), battles.waiting.value.map { it.id })
        battles.refresh()
        assertTrue(battles.waiting.value.isEmpty(), "The memory server's 小存 accepted it")
    }

    @Test
    fun theLobbyRefreshWaitsFiveMinutes() = runTest {
        var lists = 0
        val backend = object : BattleBackend by MemoryBattleBackend() {
            override suspend fun list(token: String): List<ServerBattle> { lists += 1; return emptyList() }
        }
        var clock = Instant.parse("2026-12-13T00:00:00Z")
        val battles = service(backend, now = { clock })
        battles.refreshIfStale(clock)
        battles.refreshIfStale(clock.plusSeconds(299))
        assertEquals(1, lists)
        clock = clock.plusSeconds(300)
        battles.refreshIfStale(clock)
        assertEquals(2, lists)
    }

    @Test
    fun messagesSayWhatWentWrong() {
        assertEquals(BattleText.offline, BattleService.message(BattleTransportError.Offline))
        assertEquals(BattleText.expired, BattleService.message(BattleTransportError.Unauthorized))
        assertEquals(BattleText.offline, BattleService.message(AuthError.Offline))
        assertEquals("x", BattleService.message(BattleTransportError.Server("x")))
        assertEquals(BattleText.unknown, BattleService.message(IllegalStateException()))
    }

    @Test
    fun challengeLinksOpenOnlyRealCodes() {
        assertTrue(BattleLinks.request("etftogo://battle?code=123456"))
        assertEquals("123456", BattleLinks.requested.value)
        BattleLinks.handled()
        assertNull(BattleLinks.requested.value)
        assertFalse(BattleLinks.request("etftogo://lobby"))
        assertFalse(BattleLinks.request(null))
        assertNull(BattleLinks.requested.value)
    }
}
