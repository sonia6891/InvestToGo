package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.OffsetDateTime

// The etftogo-battle Edge Function's replies (contract 2026-12-06 §B.6, iPhone BattleBackend.swift): read here, so the
// app's Supabase and memory backends and the tests share one reading. What goes over the wire is a nickname, a challenge
// code and five cards: never a holding, an amount or an e-mail address.

/** Why a battle call failed (iPhone `BattleTransportError`). */
sealed class BattleTransportError(message: String) : Exception(message) {
    /** The access token was refused: refreshed once and tried again. */
    data object Unauthorized : BattleTransportError(BattleText.expired)
    /** No network, or the server did not answer. */
    data object Offline : BattleTransportError(BattleText.offline)
    /** What the server said, shown as is (already in Traditional Chinese). */
    data class Server(val text: String) : BattleTransportError(text)
}

/** A battle as the server shows it to this account. Until it is done the opponent, deck b, the seed and acceptedAt are null. */
data class ServerBattle(
    val id: String,
    val code: String,
    val status: Status,
    /** a: this account issued it; b: this account accepted it. */
    val side: BattleSide,
    val challenger: String,
    val opponent: String?,
    val deckA: List<DeckCard>,
    val deckB: List<DeckCard>?,
    val seed: String?,
    val createdAt: Instant,
    val expiresAt: Instant,
    val acceptedAt: Instant?,
) {
    enum class Status(val rawValue: String) { WAITING("waiting"), DONE("done"), EXPIRED("expired") }

    /** The finished battle as this phone keeps it, played again from the decks and the seed. Null unless done and valid. */
    fun record(): BattleRecord? {
        if (status != Status.DONE) return null
        val b = deckB ?: return null
        val hex = seed ?: return null
        val value = Battle.seed(hex) ?: return null
        val result = Battle.simulate(deckA, b, value) ?: return null
        return BattleRecord(id = id.lowercase(), playedAt = acceptedAt ?: createdAt, mySide = side,
            opponent = if (side == BattleSide.A) (opponent ?: "") else challenger,
            deckA = deckA, deckB = b, seed = hex, winner = result.winner, winsA = result.winsA, winsB = result.winsB)
    }
}

/** One card of a challenge seen before accepting it: its code and series key only. */
data class PreviewCard(val code: String, val series: String) {
    val dexSeries: DexSeries? get() = DexSeries.fromKey(series)
}

data class ChallengePreview(val code: String, val challenger: String, val cards: List<PreviewCard>, val expiresAt: Instant)

object BattleWire {
    /** ISO 8601 in UTC, with or without a fraction of a second (Postgres can give microseconds). */
    fun date(text: String): Instant? =
        runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()
            ?: runCatching { Instant.parse(text) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(text.replace(" ", "T")).toInstant() }.getOrNull()

    private fun unreadable(): Nothing = throw BattleTransportError.Server(BattleText.unreadable)

    private fun root(bytes: ByteArray): JsonObject =
        runCatching { CoreJson.json.parseToJsonElement(bytes.decodeToString()) as? JsonObject }.getOrNull() ?: unreadable()

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.need(key: String): String = string(key) ?: unreadable()

    private fun deck(element: JsonElement?): List<DeckCard> {
        if (element !is JsonArray) unreadable()
        return runCatching { CoreJson.json.decodeFromJsonElement(ListSerializer(DeckCard.serializer()), element) }.getOrNull() ?: unreadable()
    }

    fun battle(element: JsonElement?): ServerBattle {
        val o = element as? JsonObject ?: unreadable()
        val status = ServerBattle.Status.entries.firstOrNull { it.rawValue == o.string("status") } ?: unreadable()
        val side = BattleSide.entries.firstOrNull { it.rawValue == o.string("side") } ?: unreadable()
        val deckB = o["deck_b"]?.takeIf { it !is JsonNull }?.let { deck(it) }
        fun optDate(key: String): Instant? = o[key]?.takeIf { it !is JsonNull }?.let { date(o.need(key)) ?: unreadable() }
        return ServerBattle(
            id = o.need("id"), code = o.need("code"), status = status, side = side, challenger = o.need("challenger"),
            opponent = o["opponent"]?.takeIf { it !is JsonNull }?.let { o.need("opponent") },
            deckA = deck(o["deck_a"]), deckB = deckB,
            seed = o["seed"]?.takeIf { it !is JsonNull }?.let { o.need("seed") },
            createdAt = date(o.need("created_at")) ?: unreadable(), expiresAt = date(o.need("expires_at")) ?: unreadable(),
            acceptedAt = optDate("accepted_at"),
        )
    }

    /** `{"ok":true,"nickname":…}`: the account's nickname, null when it has none. */
    fun nickname(bytes: ByteArray): String? {
        val o = root(bytes)
        val value = o["nickname"] ?: return null
        if (value is JsonNull) return null
        return o.string("nickname") ?: unreadable()
    }

    fun one(bytes: ByteArray): ServerBattle = battle(root(bytes)["battle"])

    /** The list keeps every battle it can read; one this build can not (a later build's series) is left out. */
    fun list(bytes: ByteArray): List<ServerBattle> {
        val items = root(bytes)["battles"] as? JsonArray ?: unreadable()
        return items.mapNotNull { runCatching { battle(it) }.getOrNull() }
    }

    fun challenge(bytes: ByteArray): ChallengePreview {
        val o = root(bytes)["challenge"] as? JsonObject ?: unreadable()
        val cards = (o["cards"] as? JsonArray ?: unreadable()).map {
            val c = it as? JsonObject ?: unreadable()
            PreviewCard(c.need("code"), c.need("series"))
        }
        return ChallengePreview(o.need("code"), o.need("challenger"), cards, date(o.need("expires_at")) ?: unreadable())
    }

    /** A request body: `{"action":…, …}` with a deck in the wire format. */
    fun body(action: String, code: String? = null, nickname: String? = null, id: String? = null, deck: List<DeckCard>? = null): String {
        val map = linkedMapOf<String, JsonElement>("action" to JsonPrimitive(action))
        if (code != null) map["code"] = JsonPrimitive(code)
        if (nickname != null) map["nickname"] = JsonPrimitive(nickname)
        if (id != null) map["id"] = JsonPrimitive(id)
        if (deck != null) map["deck"] = JsonArray(deck.map { DeckCardSerializer.toJson(it) })
        return JsonObject(map).toString()
    }

    /**
     * What a reply means when it is not a success; null for 2xx. 401 is a token to refresh. Any other failure says what
     * the function said; a 404 with no message of its own is the platform's (the function is not deployed).
     */
    fun problem(status: Int, body: ByteArray): BattleTransportError? {
        if (status in 200..299) return null
        if (status == 401) return BattleTransportError.Unauthorized
        val said = runCatching { (CoreJson.json.parseToJsonElement(body.decodeToString()) as? JsonObject)?.string("error") }.getOrNull()
        if (!said.isNullOrEmpty()) return BattleTransportError.Server(said)
        if (status == 404) return BattleTransportError.Server(BattleText.notOpen)
        return BattleTransportError.Server(BattleText.serverDown(status))
    }
}
