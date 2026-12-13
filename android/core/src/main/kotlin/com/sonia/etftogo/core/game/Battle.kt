@file:OptIn(ExperimentalSerializationApi::class, kotlinx.serialization.InternalSerializationApi::class)

package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.SwiftDate
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

// The card battle (card-battle design §4, contract §A.2–A.9, A.14). Battle numbers are game rules only: a card's
// strength comes from its code (its move), its series and its training, never from any ETF fact (fees, size, yield,
// volatility, listing date). `Battle.simulate` takes two decks and a seed and nothing else, so the result can not
// depend on fund data, the clock or the device, and both phones replay the same battle.

/** a = the player who issued the challenge, b = the one who accepted it. */
@Serializable
enum class BattleSide(val rawValue: String) {
    @SerialName("a") A("a"),
    @SerialName("b") B("b");

    val other: BattleSide get() = if (this == A) B else A
}

/** A card's four stats. Every card starts from the same base; each training point adds `perPoint` (design 4.2, 4.3). */
@Serializable
enum class BattleStat(val rawValue: String, val label: String) {
    @SerialName("atk") ATK("atk", "攻"),
    @SerialName("def") DEF("def", "守"),
    @SerialName("hp") HP("hp", "體"),
    @SerialName("spd") SPD("spd", "速");

    val base: Int get() = if (this == HP) 30 else 10
    val perPoint: Int get() = if (this == HP) 6 else 2
}

/** The stat points a card has handed out. JSON keys atk, def, hp, spd, always all four; a missing key reads as 0. */
@Serializable
data class StatAllocation(val atk: Int = 0, val def: Int = 0, val hp: Int = 0, val spd: Int = 0) {
    /** The points handed out. Saturates, so a damaged file with huge numbers reads as "too many" (and is reset). */
    val total: Int get() = Training.saturatingSum(listOf(atk, def, hp, spd))

    operator fun get(stat: BattleStat): Int = when (stat) {
        BattleStat.ATK -> atk
        BattleStat.DEF -> def
        BattleStat.HP -> hp
        BattleStat.SPD -> spd
    }

    /** A copy with `stat` set to `value`. */
    fun with(stat: BattleStat, value: Int): StatAllocation = when (stat) {
        BattleStat.ATK -> copy(atk = value)
        BattleStat.DEF -> copy(def = value)
        BattleStat.HP -> copy(hp = value)
        BattleStat.SPD -> copy(spd = value)
    }

    /** The stat's value in battle: its base plus `perPoint` for each point. Saturates like `total`. */
    fun value(stat: BattleStat): Int {
        val scaled = stat.perPoint.toLong() * this[stat]
        if (scaled > Int.MAX_VALUE || scaled < Int.MIN_VALUE) return if (this[stat] > 0) Int.MAX_VALUE else Int.MIN_VALUE
        return Training.saturatingSum(listOf(stat.base, scaled.toInt()))
    }

    /** No negative points, and no more than the `level − 1` a card of that level has earned. */
    fun fits(level: Int): Boolean = atk >= 0 && def >= 0 && hp >= 0 && spd >= 0 && total <= level - 1
}

/** The series' English keys (the battle's wire format and sync). */
val DexSeries.key: String get() = when (this) {
    DexSeries.MARKET_CAP -> "marketCap"
    DexSeries.HIGH_DIVIDEND -> "highDividend"
    DexSeries.BOND -> "bond"
    DexSeries.THEME -> "theme"
}

/**
 * The series this one beats: 市值型 → 主題 → 高股息 → 債券 → 市值型. A game rule only: it says nothing about which kind
 * of fund is better.
 */
val DexSeries.counters: DexSeries get() = when (this) {
    DexSeries.MARKET_CAP -> DexSeries.THEME
    DexSeries.THEME -> DexSeries.HIGH_DIVIDEND
    DexSeries.HIGH_DIVIDEND -> DexSeries.BOND
    DexSeries.BOND -> DexSeries.MARKET_CAP
}

/** One card of a deck, as it is sent to the server and stored with a battle (§A.17). */
@Serializable(with = DeckCardSerializer::class)
data class DeckCard(
    val code: String,
    /** Its place in the line-up, 1–5. */
    val order: Int,
    val series: DexSeries,
    val level: Int = 1,
    val alloc: StatAllocation = StatAllocation(),
    /** Only a level-10 card may have one. */
    val lv10: Lv10Choice? = null,
)

/**
 * The wire format: keys code, order, series, level, alloc, lv10. The series is written as its `key`; `lv10` is left
 * out when null and reads back as null when missing or null. An unknown series or choice, or a missing level or
 * allocation, is a decoding error: the wire format always has them.
 */
object DeckCardSerializer : KSerializer<DeckCard> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("com.sonia.etftogo.core.game.DeckCard") {
        element<String>("code")
        element<Int>("order")
        element<String>("series")
        element<Int>("level")
        element("alloc", StatAllocation.serializer().descriptor)
        element<String>("lv10", isOptional = true)
    }

    override fun serialize(encoder: Encoder, value: DeckCard) {
        (encoder as JsonEncoder).encodeJsonElement(toJson(value))
    }

    fun toJson(value: DeckCard): JsonObject {
        val map = linkedMapOf<String, JsonElement>(
            "code" to JsonPrimitive(value.code),
            "order" to JsonPrimitive(value.order),
            "series" to JsonPrimitive(value.series.key),
            "level" to JsonPrimitive(value.level),
            "alloc" to CoreJson.json.encodeToJsonElement(StatAllocation.serializer(), value.alloc),
        )
        value.lv10?.let { map["lv10"] = JsonPrimitive(it.rawValue) }
        return JsonObject(map)
    }

    override fun deserialize(decoder: Decoder): DeckCard {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("deck card is not an object")
        fun <T> required(key: String, serializer: KSerializer<T>): T {
            val element = obj[key] ?: throw SerializationException("missing $key")
            if (element is JsonNull) throw SerializationException("null $key")
            return CoreJson.decode(serializer, element)
        }
        val seriesKey = required("series", String.serializer())
        val series = DexSeries.fromKey(seriesKey) ?: throw SerializationException("Unknown series $seriesKey")
        var choice: Lv10Choice? = null
        val raw = obj["lv10"]?.takeIf { it !is JsonNull }?.let { CoreJson.decode(String.serializer(), it) }
        if (raw != null) choice = Lv10Choice.entries.firstOrNull { it.rawValue == raw } ?: throw SerializationException("Unknown level-10 choice $raw")
        return DeckCard(
            code = required("code", String.serializer()),
            order = required("order", Int.serializer()),
            series = series,
            level = required("level", Int.serializer()),
            alloc = required("alloc", StatAllocation.serializer()),
            lv10 = choice,
        )
    }
}

/** One side of one round, with 看破 already applied. */
data class BattleFighter(
    val side: BattleSide,
    val card: DeckCard,
    /** The moves in effect this round (those the opponent's 看破 cancelled are gone). */
    val moves: List<BattleMove>,
    /** The card's own moves that the opponent's 看破 cancelled this round. */
    val cancelled: List<BattleMove>,
    val enhanced: Boolean,
    val boost: Boolean,
    val atk: Int,
    val def: Int,
    val maxHP: Int,
    val spd: Int,
) {
    fun has(move: BattleMove): Boolean = move in moves

    companion object {
        /**
         * `opponent` is the card it meets this round: when that card's own moves (before any cancelling) include 看破,
         * every move of this one but 看破 stops working. 看破 is settled before the stats, so a cancelled 厚實 adds no 體.
         */
        fun make(card: DeckCard, side: BattleSide, opponent: DeckCard): BattleFighter {
            val own = BattleMoves.moves(card)
            val seen = BattleMove.INSIGHT in BattleMoves.moves(opponent)
            val moves = if (seen) own.filter { it == BattleMove.INSIGHT } else own
            val cancelled = if (seen) own.filter { it != BattleMove.INSIGHT } else emptyList()
            val enhanced = card.level >= Training.enhanceLevel
            var maxHP = card.alloc.value(BattleStat.HP)
            if (BattleMove.STURDY in moves) maxHP += if (enhanced) 10 else 4
            return BattleFighter(side, card, moves, cancelled, enhanced, card.level == Training.maxLevel && card.lv10 == Lv10Choice.BOOST,
                card.alloc.value(BattleStat.ATK), card.alloc.value(BattleStat.DEF), maxHP, card.alloc.value(BattleStat.SPD))
        }
    }
}

/** What happened, in order, for the replay to play. Each case carries what the screen shows at that moment. */
sealed class BattleEvent {
    data class RoundStart(val round: Int, val a: BattleFighter, val b: BattleFighter, val first: BattleSide, val bySeed: Boolean) : BattleEvent()

    /**
     * `attackerMoves` / `defenderMoves`: the moves that actually did something on this hit, in `BattleMove.entries`
     * order. `typePercent` and `roll` are the values used; hpA / hpB are after the hit.
     */
    data class Hit(
        val round: Int, val attacker: BattleSide, val number: Int, val damage: Int, val typePercent: Int, val roll: Int,
        val attackerMoves: List<BattleMove>, val defenderMoves: List<BattleMove>, val hpA: Int, val hpB: Int,
    ) : BattleEvent()

    data class Reflect(val round: Int, val by: BattleSide, val damage: Int, val hpA: Int, val hpB: Int) : BattleEvent()
    data class Heal(val round: Int, val side: BattleSide, val amount: Int, val hpA: Int, val hpB: Int) : BattleEvent()
    data class Knockout(val round: Int, val side: BattleSide) : BattleEvent()
    data class RoundEnd(val round: Int, val winner: BattleSide, val hpA: Int, val hpB: Int, val winsA: Int, val winsB: Int, val bySeed: Boolean) : BattleEvent()
    data class BattleEnd(val winner: BattleSide, val winsA: Int, val winsB: Int) : BattleEvent()
}

data class BattleResult(
    val winner: BattleSide,
    /** Each round's winner in order (3 to 5 of them). */
    val rounds: List<BattleSide>,
    val winsA: Int,
    val winsB: Int,
    val events: List<BattleEvent>,
)

/** A value for each side, read and written by side. */
private class BattleSides<V>(var a: V, var b: V) {
    operator fun get(side: BattleSide): V = if (side == BattleSide.A) a else b
    operator fun set(side: BattleSide, value: V) { if (side == BattleSide.A) a = value else b = value }
}

object Battle {
    /** Shown on every battle screen. */
    const val disclaimer = "對戰數值是遊戲規則，跟 ETF 的表現無關，不是評分或推薦。"
    const val deckSize = 5
    const val winsNeeded = 3
    /** Battles kept in `GameState.battleHistory`. */
    const val historyLimit = 50
    /** Coins for a win; at most `paidWinsPerDay` wins a Taipei day are paid. A loss pays no coins (design 4.6). */
    const val winCoins = 10
    const val paidWinsPerDay = 5
    /** The first battles of a Taipei day that earn a training point, won or lost. */
    const val trainedBattlesPerDay = 3

    /**
     * Five cards with different valid codes, orders exactly 1…5, levels 1…10, stat points that are not negative and
     * add up to no more than `level − 1`, and a level-10 choice only on a level-10 card.
     */
    fun isValid(deck: List<DeckCard>): Boolean {
        if (deck.size != deckSize || deck.map { it.code }.toSet().size != deckSize || deck.map { it.order }.toSet() != (1..deckSize).toSet()) return false
        return deck.all { card ->
            DataChecks.code(card.code) && card.level in 1..Training.maxLevel && card.alloc.fits(card.level) &&
                (card.lv10 == null || card.level == Training.maxLevel)
        }
    }

    /** The server's seed: exactly 16 lowercase hexadecimal characters, otherwise null. */
    fun seed(hex: String): ULong? {
        val bytes = hex.toByteArray(Charsets.UTF_8)
        if (bytes.size != 16 || !bytes.all { it in 48..57 || it in 97..102 }) return null
        return hex.toULong(16)
    }

    /** The seed as 16 lowercase hexadecimal characters, zero-padded on the left. */
    fun hex(seed: ULong): String = seed.toString(16).padStart(16, '0')

    /**
     * The type bonus of one hit, in percent: 150 when the attacker's series beats the defender's (170 with the level-10
     * boost), 75 when it is beaten, 100 across the wheel. An enhanced 看破 in effect turns the 75 into 100.
     */
    fun typePercent(attacker: BattleFighter, defender: BattleFighter): Int {
        val mine = attacker.card.series
        val theirs = defender.card.series
        if (mine.counters == theirs) return if (attacker.boost) 170 else 150
        if (theirs.counters == mine) return if (attacker.has(BattleMove.INSIGHT) && attacker.enhanced) 100 else 75
        return 100
    }

    /**
     * The whole battle, best of five, or null when either deck is invalid. The result depends on the two decks and the
     * seed only. The steps and the order the generator is drawn in follow the contract's reference model exactly
     * (§A.7, appendix 2), integer arithmetic throughout.
     */
    fun simulate(deckA: List<DeckCard>, deckB: List<DeckCard>, seed: ULong): BattleResult? {
        if (!isValid(deckA) || !isValid(deckB)) return null
        val lineA = deckA.sortedBy { it.order }
        val lineB = deckB.sortedBy { it.order }
        val rng = SplitMix64(seed)
        val wins = BattleSides(0, 0)
        val rounds = mutableListOf<BattleSide>()
        val events = mutableListOf<BattleEvent>()
        for (round in 1..deckSize) {
            val fighters = BattleSides(
                BattleFighter.make(lineA[round - 1], BattleSide.A, lineB[round - 1]),
                BattleFighter.make(lineB[round - 1], BattleSide.B, lineA[round - 1]),
            )
            val roundWinner = play(round, fighters, rng, wins, events)
            rounds += roundWinner
            if (wins[roundWinner] == winsNeeded) break
        }
        val winner = if (wins.a == winsNeeded) BattleSide.A else BattleSide.B
        events += BattleEvent.BattleEnd(winner, wins.a, wins.b)
        return BattleResult(winner, rounds, wins.a, wins.b, events)
    }

    /** One round: who goes first, the exchange of hits, 回氣, and who won it. Returns the round's winner. */
    private fun play(round: Int, fighters: BattleSides<BattleFighter>, rng: SplitMix64, wins: BattleSides<Int>, events: MutableList<BattleEvent>): BattleSide {
        val fa = fighters.a
        val fb = fighters.b
        val hp = BattleSides(fa.maxHP, fb.maxHP)
        val taken = BattleSides(0, 0)
        val reflects = BattleSides(0, 0)

        // 先制 first; otherwise the faster card; a draw only when both or neither have 先制 and the speeds are equal.
        val first: BattleSide
        var startBySeed = false
        if (fa.has(BattleMove.FIRST) != fb.has(BattleMove.FIRST)) {
            first = if (fa.has(BattleMove.FIRST)) BattleSide.A else BattleSide.B
        } else if (fa.spd != fb.spd) {
            first = if (fa.spd > fb.spd) BattleSide.A else BattleSide.B
        } else {
            first = if (rng.next() % 2uL == 0uL) BattleSide.A else BattleSide.B
            startBySeed = true
        }
        events += BattleEvent.RoundStart(round, fa, fb, first, startBySeed)

        val limit = BattleSides(if (fa.has(BattleMove.COMBO)) 6 else 5, if (fb.has(BattleMove.COMBO)) 6 else 5)
        for (turn in 0 until 2 * maxOf(limit.a, limit.b)) {
            val attacker = if (turn % 2 == 0) first else first.other
            val target = attacker.other
            val number = turn / 2 + 1
            // A hit past this side's limit is skipped and draws nothing.
            if (number > limit[attacker]) continue
            val x = fighters[attacker]
            val y = fighters[target]

            // Always drawn, even when 穩定 replaces it, so the numbers after it do not shift.
            var roll = 90 + (rng.next() % 21uL).toInt()
            var steadyAttacker = false
            var steadyDefender = false
            if (x.has(BattleMove.STEADY) && (x.enhanced || number <= 3)) {
                roll = 110; steadyAttacker = true
            } else if (y.has(BattleMove.STEADY) && y.enhanced) {
                roll = 90; steadyDefender = true
            }

            var defense = y.def
            if (x.has(BattleMove.PIERCE)) defense = maxOf(0, defense - if (x.enhanced) 3 else 1)
            val base2 = maxOf(0, 2 * x.atk - defense) // (攻 − 守 ÷ 2) × 2, kept whole
            val percent = typePercent(x, y)
            val countered = y.card.series.counters == x.card.series

            // Every multiplier goes into the numerator and the denominator; one division at the end. Swift's Int is
            // 64 bits, so this is Long.
            var numerator = base2.toLong() * percent * roll
            var denominator = 20_000L
            val used = mutableSetOf<BattleMove>()
            val guarded = mutableSetOf<BattleMove>()
            if (x.has(BattleMove.FIRST) && (number == 1 || (x.enhanced && number == 2))) {
                numerator *= 160; denominator *= 100; used += BattleMove.FIRST
            }
            if (x.has(BattleMove.CHARGE) && (number == 3 || (x.enhanced && number == 5))) {
                numerator *= 160; denominator *= 100; used += BattleMove.CHARGE
            }
            if (x.has(BattleMove.COMBO) && number == 6) {
                numerator *= if (x.enhanced) 150 else 60; denominator *= 100; used += BattleMove.COMBO
            }
            if (x.has(BattleMove.LAST_STAND) && hp[attacker] * 2 <= x.maxHP) {
                numerator *= if (x.enhanced) 160 else 125; denominator *= 100; used += BattleMove.LAST_STAND
            }
            if (y.has(BattleMove.IRON_WALL) && taken[target] < (if (y.enhanced) 2 else 1)) {
                numerator *= 50; denominator *= 100; guarded += BattleMove.IRON_WALL
            }
            if (y.has(BattleMove.INTIMIDATE)) {
                numerator *= if (y.enhanced) 80 else 90; denominator *= 100; guarded += BattleMove.INTIMIDATE
            }
            if (x.has(BattleMove.PIERCE)) used += BattleMove.PIERCE
            if (steadyAttacker) used += BattleMove.STEADY
            if (countered && x.has(BattleMove.INSIGHT) && x.enhanced) used += BattleMove.INSIGHT
            if (steadyDefender) guarded += BattleMove.STEADY

            // Rounded half up, never less than 1.
            val damage = maxOf(1L, (numerator + denominator / 2) / denominator).toInt()
            hp[target] = maxOf(0, hp[target] - damage)
            taken[target] = taken[target] + 1
            events += BattleEvent.Hit(round, attacker, number, damage, percent, roll,
                BattleMove.entries.filter { it in used }, BattleMove.entries.filter { it in guarded }, hp.a, hp.b)
            if (hp[target] == 0) {
                events += BattleEvent.Knockout(round, target)
                break
            }
            // 反擊 is not an attack: no moves, type or roll, and it does not count toward 鐵壁.
            if (y.has(BattleMove.COUNTER) && reflects[target] < 3) {
                val back = if (y.enhanced) 2 else 1
                hp[attacker] = maxOf(0, hp[attacker] - back)
                reflects[target] = reflects[target] + 1
                events += BattleEvent.Reflect(round, target, back, hp.a, hp.b)
                if (hp[attacker] == 0) {
                    events += BattleEvent.Knockout(round, attacker)
                    break
                }
            }
        }

        // 回氣 at the end of the round, a before b; a knocked-out card does not recover.
        for (side in listOf(BattleSide.A, BattleSide.B)) {
            val f = fighters[side]
            if (!f.has(BattleMove.RECOVER) || hp[side] <= 0) continue
            val amount = minOf(if (f.enhanced) 8 else 3, f.maxHP - hp[side])
            if (amount > 0) {
                hp[side] = hp[side] + amount
                events += BattleEvent.Heal(round, side, amount, hp.a, hp.b)
            }
        }

        // The higher share of 體 left wins; then the more 體 left; then a draw.
        val left = hp.a.toLong() * fb.maxHP
        val right = hp.b.toLong() * fa.maxHP
        val winner: BattleSide
        var endBySeed = false
        if (left != right) {
            winner = if (left > right) BattleSide.A else BattleSide.B
        } else if (hp.a != hp.b) {
            winner = if (hp.a > hp.b) BattleSide.A else BattleSide.B
        } else {
            winner = if (rng.next() % 2uL == 0uL) BattleSide.A else BattleSide.B
            endBySeed = true
        }
        wins[winner] = wins[winner] + 1
        events += BattleEvent.RoundEnd(round, winner, hp.a, hp.b, wins.a, wins.b, endBySeed)
        return winner
    }

    /** Reference battle 1 (§A.9): its decks and seed are the demo battle and the UI tests' challenge. */
    const val demoSeed = "0123456789abcdef"
    val demoDeckA: List<DeckCard> = listOf(
        DeckCard("0050", 1, DexSeries.MARKET_CAP),
        DeckCard("00878", 2, DexSeries.HIGH_DIVIDEND),
        DeckCard("006208", 3, DexSeries.MARKET_CAP),
        DeckCard("00679B", 4, DexSeries.BOND),
        DeckCard("00713", 5, DexSeries.HIGH_DIVIDEND),
    )
    val demoDeckB: List<DeckCard> = listOf(
        DeckCard("0056", 1, DexSeries.HIGH_DIVIDEND),
        DeckCard("00919", 2, DexSeries.HIGH_DIVIDEND),
        DeckCard("00720B", 3, DexSeries.BOND),
        DeckCard("00881", 4, DexSeries.THEME),
        DeckCard("00692", 5, DexSeries.MARKET_CAP),
    )

    /** The demo battle against 「小存」, played on our side (a) at `now` and not yet seen; the result is simulated. */
    fun demoRecord(now: Instant): BattleRecord {
        val result = seed(demoSeed)?.let { simulate(demoDeckA, demoDeckB, it) }
        return BattleRecord("demo-battle", now, BattleSide.A, "小存", demoDeckA, demoDeckB, demoSeed,
            result?.winner ?: BattleSide.A, result?.winsA ?: 0, result?.winsB ?: 0)
    }
}

/**
 * How a battle was played. Records saved before face-to-face battles, or with a kind this build does not know, are
 * `cloud`. `practice` is never kept in the history (the face-to-face session sees to that).
 */
@Serializable
enum class BattleKind(val rawValue: String) {
    @SerialName("cloud") CLOUD("cloud"),
    @SerialName("faceToFace") FACE_TO_FACE("faceToFace"),
    @SerialName("practice") PRACTICE("practice"),
}

/**
 * A finished battle, kept in `GameState.battleHistory` (newest first, at most `Battle.historyLimit`). JSON keys are the
 * property names. The decks and seed are stored, so the replay is computed again rather than saved.
 */
@Serializable(with = BattleRecordSerializer::class)
@KeepGeneratedSerializer
data class BattleRecord(
    /** The server's uuid in lowercase; the demo battle is "demo-battle". */
    val id: String,
    /** When it was accepted. */
    val playedAt: SwiftDate,
    val mySide: BattleSide,
    /** The opponent's nickname. */
    val opponent: String,
    val deckA: List<DeckCard>,
    val deckB: List<DeckCard>,
    /** 16 lowercase hexadecimal characters. */
    val seed: String,
    val winner: BattleSide,
    val winsA: Int,
    val winsB: Int,
    val kind: BattleKind = BattleKind.CLOUD,
    val seen: Boolean = false,
) {
    val won: Boolean get() = winner == mySide
    val myDeck: List<DeckCard> get() = if (mySide == BattleSide.A) deckA else deckB

    companion object {
        /** Newest first; the same moment by id, larger first. */
        val newestFirst: Comparator<BattleRecord> = Comparator { x, y ->
            if (x.playedAt != y.playedAt) y.playedAt.compareTo(x.playedAt) else y.id.compareTo(x.id)
        }
    }
}

/** `seen` falls back to false and `kind` to cloud; everything else must be there. */
object BattleRecordSerializer : KSerializer<BattleRecord> {
    private val plain = BattleRecord.generatedSerializer()
    // Not a class descriptor: `StrictShape` would refuse a mistyped lenient field before this decoder reads it as Swift's `try?` does.
    override val descriptor: SerialDescriptor = buildSerialDescriptor("com.sonia.etftogo.core.game.BattleRecord", SerialKind.CONTEXTUAL)
    override fun serialize(encoder: Encoder, value: BattleRecord) = plain.serialize(encoder, value)
    override fun deserialize(decoder: Decoder): BattleRecord {
        val obj = (decoder as JsonDecoder).decodeJsonElement() as? JsonObject ?: throw SerializationException("battle is not an object")
        fun <T> required(key: String, serializer: KSerializer<T>): T {
            val element = obj[key] ?: throw SerializationException("missing $key")
            if (element is JsonNull) throw SerializationException("null $key")
            return CoreJson.decode(serializer, element)
        }
        val deck = ListSerializer(DeckCard.serializer())
        return BattleRecord(
            id = required("id", String.serializer()),
            playedAt = com.sonia.etftogo.core.support.swiftInstant(required("playedAt", Double.serializer())),
            mySide = required("mySide", BattleSide.serializer()),
            opponent = required("opponent", String.serializer()),
            deckA = required("deckA", deck),
            deckB = required("deckB", deck),
            seed = required("seed", String.serializer()),
            winner = required("winner", BattleSide.serializer()),
            winsA = required("winsA", Int.serializer()),
            winsB = required("winsB", Int.serializer()),
            kind = try { obj["kind"]?.takeIf { it !is JsonNull }?.let { CoreJson.decode(BattleKind.serializer(), it) } } catch (_: Exception) { null } ?: BattleKind.CLOUD,
            seen = obj["seen"]?.takeIf { it !is JsonNull }?.let { CoreJson.decode(Boolean.serializer(), it) } ?: false,
        )
    }
}

/** What recording a battle paid. `new` is false for a battle already recorded (nothing was paid again). */
data class BattleReward(val new: Boolean, val coins: Int, val training: Int)

/**
 * Records a finished battle and pays for it (design 4.6, contract §A.14), once per battle id:
 * - every battle is kept (newest first, at most 50) and counted;
 * - the first `Battle.trainedBattlesPerDay` battles of the Taipei day `now` earn a training point, won or lost;
 * - a win pays `Battle.winCoins` coins for the first `Battle.paidWinsPerDay` wins of the day, straight into the coins:
 *   no experience, no `award`, no `xpByMonth`, so battling is never a shortcut to levels;
 * - a win with three or more cards of one series records that series for 「四個系列都贏過」.
 * The day is the day it is recorded, not the day it was played.
 */
fun GameState.recordBattle(record: BattleRecord, now: Instant): Pair<GameState, BattleReward> {
    val key = "battle|${record.id}"
    if (key in rewardKeys) return this to BattleReward(false, 0, 0)
    var game = copy(
        rewardKeys = rewardKeys + key,
        battleHistory = (battleHistory + record).sortedWith(BattleRecord.newestFirst).take(Battle.historyLimit),
    ).count(CounterKey.BATTLE_PLAYED)

    val today = gameDay(now)
    val trainedPrefix = "train|battle|$today|"
    var training = 0
    if (game.trainingLedger.keys.count { it.startsWith(trainedPrefix) } < Battle.trainedBattlesPerDay) {
        val (next, points) = game.earnTraining(trainedPrefix + record.id, Training.Source.BATTLE.points)
        game = next
        training = points
    }

    var paid = 0
    if (record.won) {
        game = game.count(CounterKey.BATTLE_WON)
        val paidPrefix = "battleWin|$today|"
        val paidKey = paidPrefix + record.id
        if (game.rewardKeys.count { it.startsWith(paidPrefix) } < Battle.paidWinsPerDay && paidKey !in game.rewardKeys) {
            game = game.copy(rewardKeys = game.rewardKeys + paidKey, coins = game.coins + Battle.winCoins)
            paid = Battle.winCoins
        }
        val deck = record.myDeck
        val won = DexSeries.entries.filter { series -> deck.count { it.series == series } >= 3 }.map { it.key }
        if (won.isNotEmpty()) game = game.copy(battleWonSeries = game.battleWonSeries + won)
    }
    return game to BattleReward(true, paid, training)
}

/** The replay of `id` was opened: its red dot goes. */
fun GameState.markBattleSeen(id: String): GameState =
    copy(battleHistory = battleHistory.map { if (it.id == id && !it.seen) it.copy(seen = true) else it })

/** Battles whose replay has not been opened yet (the lobby's red dot). */
val GameState.unseenBattles: Int get() = battleHistory.count { !it.seen }
