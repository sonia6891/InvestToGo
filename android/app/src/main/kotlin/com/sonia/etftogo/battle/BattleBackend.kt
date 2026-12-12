package com.sonia.etftogo.battle

import com.sonia.etftogo.account.CloudConfig
import com.sonia.etftogo.core.game.Battle
import com.sonia.etftogo.core.game.BattleSide
import com.sonia.etftogo.core.game.BattleText
import com.sonia.etftogo.core.game.BattleTransportError
import com.sonia.etftogo.core.game.BattleWire
import com.sonia.etftogo.core.game.ChallengePreview
import com.sonia.etftogo.core.game.DeckCard
import com.sonia.etftogo.core.game.NicknameRules
import com.sonia.etftogo.core.game.PreviewCard
import com.sonia.etftogo.core.game.ServerBattle
import com.sonia.etftogo.core.game.key
import com.sonia.etftogo.net.HttpTransport
import java.io.IOException
import java.time.Instant

// 對戰的後台用戶端 (contract 2026-12-06 §C.3, iPhone BattleBackend.swift): the app talks only to the etftogo-battle Edge
// Function, with the signed-in account's own access token. What goes over the wire is a nickname, a challenge code and
// five cards (code, order, series, level, stat points): never a holding, an amount or an e-mail address.

interface BattleBackend {
    suspend fun nickname(token: String): String?
    suspend fun setNickname(nickname: String, token: String): String
    suspend fun issue(deck: List<DeckCard>, token: String): ServerBattle
    suspend fun peek(code: String, token: String): ChallengePreview
    suspend fun accept(code: String, deck: List<DeckCard>, token: String): ServerBattle
    suspend fun list(token: String): List<ServerBattle>
    suspend fun get(id: String, token: String): ServerBattle
}

/** The etftogo-battle Edge Function, called the way the sync and member functions are. */
class SupabaseBattleBackend(private val http: HttpTransport) : BattleBackend {
    private val url = "${CloudConfig.base}/functions/v1/etftogo-battle"

    override suspend fun nickname(token: String): String? = BattleWire.nickname(post(BattleWire.body("nickname"), token))

    override suspend fun setNickname(nickname: String, token: String): String =
        BattleWire.nickname(post(BattleWire.body("nickname", nickname = nickname), token)) ?: throw BattleTransportError.Server(BattleText.unreadable)

    override suspend fun issue(deck: List<DeckCard>, token: String): ServerBattle = BattleWire.one(post(BattleWire.body("issue", deck = deck), token))

    override suspend fun peek(code: String, token: String): ChallengePreview = BattleWire.challenge(post(BattleWire.body("peek", code = code), token))

    override suspend fun accept(code: String, deck: List<DeckCard>, token: String): ServerBattle =
        BattleWire.one(post(BattleWire.body("accept", code = code, deck = deck), token))

    override suspend fun list(token: String): List<ServerBattle> = BattleWire.list(post(BattleWire.body("list"), token))

    override suspend fun get(id: String, token: String): ServerBattle = BattleWire.one(post(BattleWire.body("get", id = id), token))

    private suspend fun post(body: String, token: String): ByteArray {
        val answer = try {
            http.send("POST", url, mapOf(
                "Content-Type" to "application/json",
                "apikey" to CloudConfig.anonKey,
                "Authorization" to "Bearer $token",
            ), body.toByteArray())
        } catch (_: IOException) {
            throw BattleTransportError.Offline
        }
        BattleWire.problem(answer.status, answer.body)?.let { throw it }
        return answer.body
    }
}

/**
 * The battle server in memory, for unit tests and `--ui-testing` launches (iPhone `MemoryBattleBackend`): code 123456
 * is 「小存」's challenge with `Battle.demoDeckB`; a challenge this phone issues gets code 654321 and is accepted by
 * 「小存」 the next time the list is read. Both use `Battle.demoSeed`.
 */
class MemoryBattleBackend(nickname: String? = null, private val now: () -> Instant = Instant::now) : BattleBackend {
    companion object {
        const val demoCode = "123456"
        const val issuedCode = "654321"
        const val missingCode = "000000"
        const val demoChallenger = "小存"
        const val demoNickname = "測試玩家"
    }

    var storedNickname: String? = nickname
        private set
    /** This account's battles, newest first. */
    var battles: List<ServerBattle> = emptyList()
        private set
    private var demoTaken = false
    private var counter = 0
    private val demoExpires = now().plusSeconds(7 * 86_400)

    override suspend fun nickname(token: String): String? = storedNickname

    override suspend fun setNickname(nickname: String, token: String): String {
        NicknameRules.problem(nickname)?.let { throw BattleTransportError.Server(NicknameRules.message(it)) }
        return NicknameRules.fold(nickname).also { storedNickname = it }
    }

    override suspend fun issue(deck: List<DeckCard>, token: String): ServerBattle {
        val name = storedNickname ?: throw BattleTransportError.Server(BattleText.nicknameRequired)
        if (!Battle.isValid(deck)) throw BattleTransportError.Server(BattleText.deckShape)
        val start = now()
        val battle = ServerBattle(nextID(), issuedCode, ServerBattle.Status.WAITING, BattleSide.A, name, null, deck, null, null,
            start, start.plusSeconds(7 * 86_400), null)
        battles = listOf(battle) + battles
        return battle
    }

    override suspend fun peek(code: String, token: String): ChallengePreview {
        check(code)
        val cards = Battle.demoDeckB.map { PreviewCard(it.code, it.series.key) }.sortedBy { it.code }
        return ChallengePreview(code, demoChallenger, cards, demoExpires)
    }

    override suspend fun accept(code: String, deck: List<DeckCard>, token: String): ServerBattle {
        val name = storedNickname ?: throw BattleTransportError.Server(BattleText.nicknameRequired)
        check(code)
        if (!Battle.isValid(deck)) throw BattleTransportError.Server(BattleText.deckShape)
        val at = now()
        val battle = ServerBattle(nextID(), code, ServerBattle.Status.DONE, BattleSide.B, demoChallenger, name, Battle.demoDeckB, deck,
            Battle.demoSeed, at.minusSeconds(3_600), demoExpires, at)
        demoTaken = true
        battles = listOf(battle) + battles
        return battle
    }

    /** Reading the list is when 「小存」 accepts the challenges this phone issued. */
    override suspend fun list(token: String): List<ServerBattle> {
        battles = battles.map { b ->
            if (b.status != ServerBattle.Status.WAITING || b.side != BattleSide.A) b
            else b.copy(status = ServerBattle.Status.DONE, opponent = demoChallenger, deckB = Battle.demoDeckB, seed = Battle.demoSeed, acceptedAt = now())
        }
        return battles
    }

    override suspend fun get(id: String, token: String): ServerBattle =
        battles.firstOrNull { it.id == id } ?: throw BattleTransportError.Server(BattleText.battleNotFound)

    /** The server's refusals in its order: a code this phone issued, a code that is not the demo's, the demo's once taken. */
    private fun check(code: String) {
        if (battles.any { it.side == BattleSide.A && it.code == code }) throw BattleTransportError.Server(BattleText.ownChallenge)
        if (code != demoCode) throw BattleTransportError.Server(BattleText.codeNotFound)
        if (demoTaken) throw BattleTransportError.Server(BattleText.codeUsed)
    }

    private fun nextID(): String { counter += 1; return "memory-$counter" }
}
