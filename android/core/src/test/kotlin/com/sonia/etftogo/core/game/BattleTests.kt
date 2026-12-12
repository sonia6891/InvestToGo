package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.support.CoreJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One event as the contract's appendix 1 writes it (scratch tool: the Python reference model), so a whole battle
 * compares as a list of strings (port of BattleTests.swift).
 */
private fun describe(event: BattleEvent): String = when (event) {
    is BattleEvent.RoundStart -> "start ${event.round} ${event.first.rawValue} ${event.bySeed}"
    is BattleEvent.Hit -> "hit ${event.round} ${event.attacker.rawValue} ${event.number} ${event.damage} ${event.roll} ${event.hpA} ${event.hpB}"
    is BattleEvent.Reflect -> "reflect ${event.round} ${event.by.rawValue} ${event.damage} ${event.hpA} ${event.hpB}"
    is BattleEvent.Heal -> "heal ${event.round} ${event.side.rawValue} ${event.amount} ${event.hpA} ${event.hpB}"
    is BattleEvent.Knockout -> "ko ${event.round} ${event.side.rawValue}"
    is BattleEvent.RoundEnd -> "end ${event.round} ${event.winner.rawValue} ${event.hpA} ${event.hpB} ${event.winsA} ${event.winsB} ${event.bySeed}"
    is BattleEvent.BattleEnd -> "battle ${event.winner.rawValue} ${event.winsA} ${event.winsB}"
}

/** The round an event belongs to; null for the battle's end. */
private fun roundNumber(event: BattleEvent): Int? = when (event) {
    is BattleEvent.RoundStart -> event.round
    is BattleEvent.Hit -> event.round
    is BattleEvent.Reflect -> event.round
    is BattleEvent.Heal -> event.round
    is BattleEvent.Knockout -> event.round
    is BattleEvent.RoundEnd -> event.round
    is BattleEvent.BattleEnd -> null
}

/** What a hit says beyond its numbers: the type bonus and the moves that worked. */
private data class HitInfo(
    val round: Int, val attacker: BattleSide, val number: Int, val typePercent: Int,
    val attackerMoves: List<BattleMove>, val defenderMoves: List<BattleMove>,
)

private fun hitInfo(events: List<BattleEvent>): List<HitInfo> = events.filterIsInstance<BattleEvent.Hit>().map {
    HitInfo(it.round, it.attacker, it.number, it.typePercent, it.attackerMoves, it.defenderMoves)
}

/** The two fighters of a round as the round's start event shows them. */
private fun fighters(events: List<BattleEvent>, round: Int): Pair<BattleFighter, BattleFighter>? =
    events.filterIsInstance<BattleEvent.RoundStart>().firstOrNull { it.round == round }?.let { it.a to it.b }

private fun stats(atk: Int, def: Int, hp: Int, spd: Int) = StatAllocation(atk, def, hp, spd)

/** Swift `cards[i].field = value` on an immutable deck. */
private fun List<DeckCard>.edit(i: Int, change: (DeckCard) -> DeckCard): List<DeckCard> =
    toMutableList().also { it[i] = change(it[i]) }

/**
 * Card battle (contract §A.2–A.9): the golden vectors, every move, best of five, invalid decks, the wire format, and
 * that no fund figure can reach a battle.
 */
class BattleTests {
    /** Round 1 is played by `lead`; orders 2–5 are plain level-1 市值型 cards (codes 2000–2003) that never play in it. */
    private fun deck(lead: DeckCard): List<DeckCard> =
        listOf(lead) + listOf("2000", "2001", "2002", "2003").mapIndexed { i, code -> DeckCard(code, i + 2, DexSeries.MARKET_CAP) }

    private fun lead(code: String, level: Int = 1, alloc: StatAllocation = StatAllocation()): DeckCard =
        DeckCard(code, 1, DexSeries.MARKET_CAP, level, alloc)

    /** Round 1's events of the two leads (seed 42 unless given). Empty when a deck is refused, so the comparison fails. */
    private fun roundOne(a: DeckCard, b: DeckCard, seed: ULong = 42uL): List<BattleEvent> {
        val result = Battle.simulate(deck(a), deck(b), seed) ?: return emptyList()
        return result.events.filter { roundNumber(it) == 1 }
    }

    private fun percent(attacker: DeckCard, defender: DeckCard): Int =
        Battle.typePercent(BattleFighter.make(attacker, BattleSide.A, defender), BattleFighter.make(defender, BattleSide.B, attacker))

    private val a = BattleSide.A
    private val b = BattleSide.B

    // Random numbers and moves (§A.9)

    @Test fun splitMix64GoldenVectors() {
        val zero = SplitMix64(0uL)
        assertEquals(listOf(0xe220a8397b1dcdafuL, 0x6e789e6aa1b965f4uL, 0x06c45d188009454fuL), listOf(zero.next(), zero.next(), zero.next()))
        val demo = SplitMix64(0x0123456789abcdefuL)
        assertEquals(listOf(0x157a3807a48faa9duL, 0xd573529b34a1d093uL, 0x2f90b72e996dccbeuL), listOf(demo.next(), demo.next(), demo.next()))
    }

    @Test fun fnvGoldenVectors() {
        assertEquals(0xcbf29ce484222325uL, BattleMoves.fnv1a64(""))
        assertEquals(0xaf63dc4c8601ec8cuL, BattleMoves.fnv1a64("a"))
        val hashes = mapOf(
            "0050" to 0xc29bd7f9ebb60f68uL, "00878" to 0x49f1d2ab76d77550uL, "006208" to 0x8b4edc8d219ddd39uL,
            "00679B" to 0xa4901d8d2fb69479uL, "00713" to 0x755c32ab8f762a7auL, "0056" to 0xc29bddf9ebb6199auL,
            "00919" to 0x40f6b6ab71aa0deauL, "00720B" to 0xc841be84b76c236auL,
        )
        for ((code, hash) in hashes) assertEquals(hash, BattleMoves.fnv1a64(code), code)
    }

    @Test fun eachCardsMovesAreFixedByItsCode() {
        // The case order is the index the hash picks from: changing it would change every card's move.
        assertEquals(listOf("first", "ironWall", "recover", "charge", "counter", "pierce", "combo", "sturdy", "lastStand",
            "intimidate", "insight", "steady"), BattleMove.entries.map { it.rawValue })
        val table = listOf(
            Triple("0050", BattleMove.LAST_STAND, BattleMove.INSIGHT), Triple("00878", BattleMove.COUNTER, BattleMove.COMBO),
            Triple("006208", BattleMove.PIERCE, BattleMove.IRON_WALL), Triple("00679B", BattleMove.IRON_WALL, BattleMove.INTIMIDATE),
            Triple("00713", BattleMove.COMBO, BattleMove.FIRST), Triple("0056", BattleMove.RECOVER, BattleMove.STURDY),
            Triple("00919", BattleMove.RECOVER, BattleMove.COMBO), Triple("00720B", BattleMove.RECOVER, BattleMove.PIERCE),
            Triple("00881", BattleMove.FIRST, BattleMove.LAST_STAND), Triple("00692", BattleMove.RECOVER, BattleMove.FIRST),
        )
        for ((code, primary, second) in table) {
            assertEquals(primary, BattleMoves.primary(code), code)
            assertEquals(second, BattleMoves.second(code), code)
        }
        for (n in 1000 until 1200) {
            val code = n.toString()
            assertNotEquals(BattleMoves.primary(code), BattleMoves.second(code), "The second move is another one")
        }
        // The second move only at level 10 and only when chosen.
        val ten = DeckCard("0050", 1, DexSeries.MARKET_CAP, level = 10, lv10 = Lv10Choice.MOVE)
        assertEquals(listOf(BattleMove.LAST_STAND, BattleMove.INSIGHT), BattleMoves.moves(ten))
        assertEquals(listOf(BattleMove.LAST_STAND), BattleMoves.moves(DeckCard("0050", 1, DexSeries.MARKET_CAP, level = 10, lv10 = Lv10Choice.BOOST)))
        assertEquals(listOf(BattleMove.LAST_STAND), BattleMoves.moves(DeckCard("0050", 1, DexSeries.MARKET_CAP, level = 9, lv10 = Lv10Choice.MOVE)))
        assertEquals(listOf(BattleMove.LAST_STAND), BattleMoves.moves(DeckCard("0050", 1, DexSeries.MARKET_CAP)))
    }

    @Test fun everyMoveHasItsWords() {
        for (move in BattleMove.entries) {
            assertFalse(move.label.isEmpty())
            assertFalse(move.summary.isEmpty())
            assertFalse(move.enhancedSummary.isEmpty())
            assertNotEquals(move.summary, move.enhancedSummary, move.rawValue)
        }
    }

    // Reference battles (§A.9, appendix 1)

    private val referenceOne = listOf(
        "start 1 b true", "hit 1 b 1 5 107 25 30", "hit 1 a 1 5 95 25 25", "hit 1 b 2 5 101 20 25",
        "hit 1 a 2 5 95 20 20", "hit 1 b 3 5 94 15 20", "hit 1 a 3 6 95 15 14", "hit 1 b 4 5 93 10 14",
        "hit 1 a 4 7 104 10 7", "hit 1 b 5 5 96 5 7", "hit 1 a 5 6 95 5 1", "heal 1 b 3 5 4",
        "end 1 a 5 4 1 0 false", "start 2 a true", "hit 2 a 1 5 92 30 25", "hit 2 b 1 5 97 25 25",
        "reflect 2 a 1 25 24", "hit 2 a 2 5 98 25 19", "hit 2 b 2 5 93 20 19", "reflect 2 a 1 20 18",
        "hit 2 a 3 5 95 20 13", "hit 2 b 3 6 110 14 13", "reflect 2 a 1 14 12", "hit 2 a 4 5 102 14 7",
        "hit 2 b 4 5 96 9 7", "hit 2 a 5 5 108 9 2", "hit 2 b 5 5 100 4 2", "heal 2 b 3 4 5",
        "end 2 b 4 5 1 1 false", "start 3 a true", "hit 3 a 1 4 91 30 26", "hit 3 b 1 8 100 22 26",
        "hit 3 a 2 4 99 22 22", "hit 3 b 2 8 100 14 22", "hit 3 a 3 4 98 14 18", "hit 3 b 3 7 97 7 18",
        "hit 3 a 4 4 98 7 14", "hit 3 b 4 7 91 0 14", "ko 3 a", "heal 3 b 3 0 17",
        "end 3 b 0 17 1 2 false", "start 4 b false", "hit 4 b 1 4 110 26 30", "hit 4 a 1 5 95 26 25",
        "hit 4 b 2 5 92 21 25", "hit 4 a 2 5 95 21 20", "hit 4 b 3 5 103 16 20", "hit 4 a 3 5 94 16 15",
        "hit 4 b 4 5 105 11 15", "hit 4 a 4 5 104 11 10", "hit 4 b 5 5 105 6 10", "hit 4 a 5 5 105 6 5",
        "end 4 a 6 5 2 2 false", "start 5 a true", "hit 5 a 1 5 90 30 25", "hit 5 b 1 5 91 25 25",
        "hit 5 a 2 5 104 25 20", "hit 5 b 2 5 105 20 20", "hit 5 a 3 5 109 20 15", "hit 5 b 3 5 103 15 15",
        "hit 5 a 4 5 101 15 10", "hit 5 b 4 5 95 10 10", "hit 5 a 5 6 110 10 4", "hit 5 b 5 5 104 5 4",
        "hit 5 a 6 3 99 5 1", "heal 5 b 3 5 4", "end 5 a 5 4 3 2 false", "battle a 3 2",
    )

    private val referenceTwo = listOf(
        "start 1 a false", "hit 1 a 1 10 106 42 32", "hit 1 b 1 7 105 35 32", "hit 1 a 2 10 106 35 22",
        "hit 1 b 2 7 94 28 22", "hit 1 a 3 10 106 28 12", "hit 1 b 3 7 99 21 12", "hit 1 a 4 14 98 21 0",
        "ko 1 b", "end 1 a 21 0 1 0 false", "start 2 b false", "hit 2 b 1 11 92 25 48",
        "reflect 2 a 2 25 46", "hit 2 a 1 9 98 25 37", "hit 2 b 2 11 95 14 37", "reflect 2 a 2 14 35",
        "hit 2 a 2 10 109 14 25", "hit 2 b 3 11 94 3 25", "reflect 2 a 2 3 23", "hit 2 a 3 9 105 3 14",
        "hit 2 b 4 13 105 0 14", "ko 2 a", "heal 2 b 8 0 22", "end 2 b 0 22 1 1 false",
        "start 3 a false", "hit 3 a 1 7 92 48 29", "hit 3 b 1 8 103 40 29", "hit 3 a 2 8 108 40 21",
        "hit 3 b 2 8 110 32 21", "hit 3 a 3 7 96 32 14", "hit 3 b 3 8 103 24 14", "hit 3 a 4 7 102 24 7",
        "hit 3 b 4 7 93 17 7", "hit 3 a 5 7 96 17 0", "ko 3 b", "end 3 a 17 0 2 1 false",
        "start 4 b false", "hit 4 b 1 2 97 40 30", "hit 4 a 1 5 96 40 25", "hit 4 b 2 1 104 39 25",
        "hit 4 a 2 6 110 39 19", "hit 4 b 3 2 106 37 19", "hit 4 a 3 5 91 37 14", "hit 4 b 4 2 91 35 14",
        "hit 4 a 4 5 94 35 9", "hit 4 b 5 2 110 33 9", "hit 4 a 5 5 108 33 4", "end 4 a 33 4 3 1 false",
        "battle a 3 1",
    )

    private val referenceTwoA = listOf(
        DeckCard("0050", 1, DexSeries.MARKET_CAP, 10, stats(3, 2, 2, 2), Lv10Choice.MOVE),
        DeckCard("00878", 2, DexSeries.HIGH_DIVIDEND, 5, stats(2, 1, 1, 0)),
        DeckCard("006208", 3, DexSeries.MARKET_CAP, 10, stats(2, 2, 3, 2), Lv10Choice.BOOST),
        DeckCard("00679B", 4, DexSeries.BOND, 6, stats(0, 3, 2, 0)),
        DeckCard("00713", 5, DexSeries.HIGH_DIVIDEND, 3, stats(1, 0, 1, 0)),
    )

    private val referenceTwoB = listOf(
        DeckCard("0056", 1, DexSeries.HIGH_DIVIDEND, 7, stats(2, 2, 2, 0)),
        DeckCard("00919", 2, DexSeries.HIGH_DIVIDEND, 10, stats(4, 0, 3, 2), Lv10Choice.MOVE),
        DeckCard("00720B", 3, DexSeries.BOND, 5, stats(1, 1, 1, 1)),
        DeckCard("00881", 4, DexSeries.THEME, 2, stats(0, 0, 0, 1)),
        DeckCard("00692", 5, DexSeries.MARKET_CAP, 4, stats(1, 1, 1, 0)),
    )

    @Test fun referenceBattleOneEventByEvent() {
        val seed = assertNotNull(Battle.seed(Battle.demoSeed))
        val result = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, seed))
        assertEquals(referenceOne, result.events.map(::describe))
        assertEquals(a, result.winner)
        assertEquals(listOf(a, b, b, a, a), result.rounds)
        assertEquals(3, result.winsA)
        assertEquals(2, result.winsB)
        // Round 3 is 006208 市值型 against 00720B 債券: 債券 beats 市值型 on the wheel.
        val third = hitInfo(result.events).filter { it.round == 3 }
        assertEquals(setOf(75), third.filter { it.attacker == a }.map { it.typePercent }.toSet())
        assertEquals(setOf(150), third.filter { it.attacker == b }.map { it.typePercent }.toSet())
        assertEquals(setOf(100), hitInfo(result.events).filter { it.round != 3 }.map { it.typePercent }.toSet())
    }

    @Test fun referenceBattleTwoEventByEvent() {
        val result = assertNotNull(Battle.simulate(referenceTwoA, referenceTwoB, 0uL))
        assertEquals(referenceTwo, result.events.map(::describe))
        assertEquals(a, result.winner)
        assertEquals(listOf(a, b, a, a), result.rounds)
        assertEquals(3, result.winsA)
        assertEquals(1, result.winsB)
        // 0050 learnt 看破 as its second move: 0056's 回氣 stops working in round 1.
        val first = assertNotNull(fighters(result.events, 1))
        assertEquals(listOf(BattleMove.LAST_STAND, BattleMove.INSIGHT), first.first.moves)
        assertEquals(emptyList(), first.second.moves)
        assertEquals(listOf(BattleMove.RECOVER), first.second.cancelled)
        assertEquals(42, first.first.maxHP)
        val second = assertNotNull(fighters(result.events, 2))
        assertEquals(listOf(BattleMove.RECOVER, BattleMove.COMBO), second.second.moves)
    }

    @Test fun theBattleIsTheSameEveryTime() {
        val seed = 0x0123456789abcdefuL
        val once = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, seed))
        repeat(5) { assertEquals(once, Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, seed)) }
        // The line-up is the order field, not the order the cards arrive in.
        val shuffledA = Battle.demoDeckA.reversed()
        val shuffledB = listOf(Battle.demoDeckB[2], Battle.demoDeckB[0], Battle.demoDeckB[4], Battle.demoDeckB[1], Battle.demoDeckB[3])
        assertEquals(once, Battle.simulate(shuffledA, shuffledB, seed))
        // The seed is the only chance: another seed, another battle.
        val other = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, 0uL))
        assertNotEquals(once.events, other.events)
        assertEquals(b, other.winner)
        assertEquals(listOf(a, b, b, a, b), other.rounds)
    }

    @Test fun swappedDecksAreAnotherBattle() {
        val seed = 0x0123456789abcdefuL
        val one = assertNotNull(Battle.simulate(Battle.demoDeckB, Battle.demoDeckA, seed))
        assertEquals(a, one.winner)
        assertEquals(listOf(a, b, a, b, a), one.rounds)
        val two = assertNotNull(Battle.simulate(referenceTwoB, referenceTwoA, 0uL))
        assertEquals(b, two.winner)
        assertEquals(listOf(b, a, b, b), two.rounds)
    }

    // Best of five

    @Test fun bestOfFiveStopsAtThreeWins() {
        val strong = (0 until 5).map { DeckCard((2000 + it).toString(), it + 1, DexSeries.MARKET_CAP, 10, stats(9, 0, 0, 0)) }
        val weak = (0 until 5).map { DeckCard((2000 + it).toString(), it + 1, DexSeries.MARKET_CAP) }
        val result = assertNotNull(Battle.simulate(strong, weak, 7uL))
        assertEquals(listOf(a, a, a), result.rounds, "Rounds 4 and 5 are not played")
        assertEquals(a, result.winner)
        assertEquals(3, result.winsA)
        assertEquals(0, result.winsB)
        assertEquals(3, result.events.mapNotNull(::roundNumber).max())
        assertEquals(BattleEvent.BattleEnd(a, 3, 0), result.events.last())
        assertEquals(1, result.events.count { it is BattleEvent.BattleEnd })
        // A full five rounds when it goes to 2–2.
        val five = assertNotNull(Battle.simulate(Battle.demoDeckA, Battle.demoDeckB, 0x0123456789abcdefuL))
        assertEquals(5, five.rounds.size)
        assertEquals(5, five.events.mapNotNull(::roundNumber).max())
    }

    // Stats and the type wheel

    @Test fun statsComeFromTheBaseAndTheTraining() {
        val plain = BattleFighter.make(DeckCard("2004", 1, DexSeries.BOND), a, DeckCard("2004", 1, DexSeries.BOND))
        assertEquals(listOf(10, 10, 30, 10), listOf(plain.atk, plain.def, plain.maxHP, plain.spd))
        assertFalse(plain.enhanced)
        val trained = BattleFighter.make(DeckCard("2004", 1, DexSeries.BOND, 10, stats(1, 2, 3, 3)), b, DeckCard("2004", 1, DexSeries.BOND))
        assertEquals(listOf(12, 14, 48, 16), listOf(trained.atk, trained.def, trained.maxHP, trained.spd))
        assertTrue(trained.enhanced)
        assertFalse(BattleFighter.make(DeckCard("2004", 1, DexSeries.BOND, 4), a, plain.card).enhanced, "Moves grow stronger from level 5")
        assertTrue(BattleFighter.make(DeckCard("2004", 1, DexSeries.BOND, 5), a, plain.card).enhanced)
    }

    @Test fun typeWheelMultipliers() {
        assertEquals(DexSeries.THEME, DexSeries.MARKET_CAP.counters)
        assertEquals(DexSeries.HIGH_DIVIDEND, DexSeries.THEME.counters)
        assertEquals(DexSeries.BOND, DexSeries.HIGH_DIVIDEND.counters)
        assertEquals(DexSeries.MARKET_CAP, DexSeries.BOND.counters)
        for (s in DexSeries.entries) {
            assertEquals(150, percent(DeckCard("2000", 1, s), DeckCard("2004", 1, s.counters)), s.key)
            assertEquals(75, percent(DeckCard("2000", 1, s.counters), DeckCard("2004", 1, s)), s.key)
            assertEquals(100, percent(DeckCard("2000", 1, s), DeckCard("2004", 1, s)), s.key)
        }
        // Across the wheel nobody has the edge.
        assertEquals(100, percent(DeckCard("2000", 1, DexSeries.MARKET_CAP), DeckCard("2004", 1, DexSeries.HIGH_DIVIDEND)))
        assertEquals(100, percent(DeckCard("2000", 1, DexSeries.HIGH_DIVIDEND), DeckCard("2004", 1, DexSeries.MARKET_CAP)))
        assertEquals(100, percent(DeckCard("2000", 1, DexSeries.THEME), DeckCard("2004", 1, DexSeries.BOND)))
        assertEquals(100, percent(DeckCard("2000", 1, DexSeries.BOND), DeckCard("2004", 1, DexSeries.THEME)))
    }

    @Test fun levelTenBoostRaisesOnlyTheAdvantage() {
        val boosted = DeckCard("2000", 1, DexSeries.MARKET_CAP, level = 10, lv10 = Lv10Choice.BOOST)
        assertEquals(170, percent(boosted, DeckCard("2004", 1, DexSeries.THEME)))
        assertEquals(75, percent(boosted, DeckCard("2004", 1, DexSeries.BOND)), "Being beaten is not softened")
        assertEquals(100, percent(boosted, DeckCard("2004", 1, DexSeries.HIGH_DIVIDEND)))
        val learnt = DeckCard("2000", 1, DexSeries.MARKET_CAP, level = 10, lv10 = Lv10Choice.MOVE)
        assertEquals(150, percent(learnt, DeckCard("2004", 1, DexSeries.THEME)), "The other choice keeps ×1.5")
    }

    @Test fun enhancedInsightCancelsTheDisadvantage() {
        // 1015's move is 看破; 市值型 beats 主題.
        assertEquals(BattleMove.INSIGHT, BattleMoves.primary("1015"))
        val beaten = DeckCard("2004", 1, DexSeries.MARKET_CAP)
        assertEquals(75, percent(DeckCard("1015", 1, DexSeries.THEME, 4), beaten))
        assertEquals(100, percent(DeckCard("1015", 1, DexSeries.THEME, 5), beaten))
        assertEquals(150, percent(DeckCard("1015", 1, DexSeries.MARKET_CAP, 5), DeckCard("2004", 1, DexSeries.THEME)))
    }

    // Every move (§A.5), round 1 of two one-card line-ups

    @Test fun firstGoesFirstAndHitsHarder() {
        assertEquals(BattleMove.FIRST, BattleMoves.primary("1004"))
        // 1006 is faster, but 先制 still goes first; hit 1 ×1.6.
        val events = roundOne(lead("1004"), lead("1006", 2, stats(0, 0, 0, 1)))
        assertEquals(listOf(
            "start 1 a false", "hit 1 a 1 9 109 30 21", "hit 1 b 1 5 109 25 21", "hit 1 a 2 5 90 25 16", "hit 1 b 2 5 99 20 16",
            "hit 1 a 3 5 103 20 11", "hit 1 b 3 5 108 15 11", "hit 1 a 4 5 106 15 6", "hit 1 b 4 6 110 9 6", "hit 1 a 5 5 103 9 1",
            "hit 1 b 5 5 95 4 1", "heal 1 b 3 4 4", "end 1 b 4 4 0 1 true",
        ), events.map(::describe))
        val hits = hitInfo(events)
        assertEquals(listOf(BattleMove.FIRST), hits.first { it.attacker == a && it.number == 1 }.attackerMoves)
        assertEquals(emptyList(), hits.first { it.attacker == a && it.number == 2 }.attackerMoves)
        // Both have 先制: the faster one goes first.
        assertEquals(listOf(
            "start 1 b false", "hit 1 b 1 9 109 21 30", "hit 1 a 1 9 109 21 21", "hit 1 b 2 5 90 16 21", "hit 1 a 2 5 99 16 16",
            "hit 1 b 3 5 103 11 16", "hit 1 a 3 5 108 11 11", "hit 1 b 4 5 106 6 11", "hit 1 a 4 6 110 6 5", "hit 1 b 5 5 103 1 5",
            "hit 1 a 5 5 95 1 0", "ko 1 b", "end 1 a 1 0 1 0 false",
        ), roundOne(lead("1004"), lead("1013", 2, stats(0, 0, 0, 1))).map(::describe))
        // Enhanced: hit 2 too.
        val enhanced = roundOne(lead("1004", 5), lead("1006"))
        assertEquals(listOf(
            "start 1 a false", "hit 1 a 1 9 109 30 21", "hit 1 b 1 5 109 25 21", "hit 1 a 2 7 90 25 14", "hit 1 b 2 5 99 20 14",
            "hit 1 a 3 5 103 20 9", "hit 1 b 3 5 108 15 9", "hit 1 a 4 5 106 15 4", "hit 1 b 4 6 110 9 4", "hit 1 a 5 5 103 9 0",
            "ko 1 b", "end 1 a 9 0 1 0 false",
        ), enhanced.map(::describe))
        assertEquals(listOf(BattleMove.FIRST), hitInfo(enhanced).first { it.attacker == a && it.number == 2 }.attackerMoves)
    }

    @Test fun ironWallHalvesTheFirstHitTaken() {
        assertEquals(BattleMove.IRON_WALL, BattleMoves.primary("1003"))
        val events = roundOne(lead("1003"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 3 109 27 30", "hit 1 a 1 5 90 27 25", "hit 1 b 2 5 99 22 25", "hit 1 a 2 5 103 22 20",
            "hit 1 b 3 5 108 17 20", "hit 1 a 3 5 106 17 15", "hit 1 b 4 6 110 11 15", "hit 1 a 4 5 103 11 10", "hit 1 b 5 5 95 6 10",
            "hit 1 a 5 5 95 6 5", "heal 1 b 3 6 8", "end 1 b 6 8 0 1 false",
        ), events.map(::describe))
        val hits = hitInfo(events)
        assertEquals(listOf(BattleMove.IRON_WALL), hits.first { it.attacker == b && it.number == 1 }.defenderMoves)
        assertEquals(emptyList(), hits.first { it.attacker == b && it.number == 2 }.defenderMoves)
        // Enhanced: the first two hits.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 3 109 27 30", "hit 1 a 1 5 90 27 25", "hit 1 b 2 2 99 25 25", "hit 1 a 2 5 103 25 20",
            "hit 1 b 3 5 108 20 20", "hit 1 a 3 5 106 20 15", "hit 1 b 4 6 110 14 15", "hit 1 a 4 5 103 14 10", "hit 1 b 5 5 95 9 10",
            "hit 1 a 5 5 95 9 5", "heal 1 b 3 9 8", "end 1 a 9 8 1 0 false",
        ), roundOne(lead("1003", 5), lead("1006")).map(::describe))
    }

    @Test fun recoverHealsAStandingCardUpToItsMaximum() {
        assertEquals(BattleMove.RECOVER, BattleMoves.primary("1006"))
        // Knocked out: no recovery.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 9 108 11 20", "hit 1 a 3 5 106 11 15", "hit 1 b 4 6 110 5 15", "hit 1 a 4 5 103 5 10", "hit 1 b 5 5 95 0 10",
            "ko 1 a", "end 1 b 0 10 0 1 false",
        ), roundOne(lead("1006"), lead("1009")).map(::describe))
        // Enhanced (8) but only 5 short of the maximum: heals 5.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 1 109 29 30", "hit 1 a 1 5 90 29 25", "hit 1 b 2 1 99 28 25", "hit 1 a 2 5 103 28 20",
            "hit 1 b 3 1 108 27 20", "hit 1 a 3 5 106 27 15", "hit 1 b 4 1 110 26 15", "hit 1 a 4 5 103 26 10", "hit 1 b 5 1 95 25 10",
            "hit 1 a 5 5 95 25 5", "heal 1 a 5 30 5", "end 1 a 30 5 1 0 false",
        ), roundOne(lead("1006", 10, stats(0, 9, 0, 0)), lead("1009")).map(::describe))
    }

    @Test fun chargeHitsHarderOnTheThirdHit() {
        assertEquals(BattleMove.CHARGE, BattleMoves.primary("1009"))
        val events = roundOne(lead("1009"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 8 106 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ), events.map(::describe))
        assertEquals(listOf(3), hitInfo(events).filter { it.attacker == a && it.attackerMoves.isNotEmpty() }.map { it.number })
        // Enhanced: the fifth too.
        val enhanced = roundOne(lead("1009", 5), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 8 106 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 8 95 4 0", "ko 1 b", "end 1 a 4 0 1 0 false",
        ), enhanced.map(::describe))
        assertEquals(listOf(3, 5), hitInfo(enhanced).filter { it.attacker == a && it.attackerMoves == listOf(BattleMove.CHARGE) }.map { it.number })
    }

    @Test fun counterStrikesBackThreeTimesARound() {
        assertEquals(BattleMove.COUNTER, BattleMoves.primary("1000"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "reflect 1 b 1 24 25", "hit 1 b 2 5 99 19 25",
            "hit 1 a 2 5 103 19 20", "reflect 1 b 1 18 20", "hit 1 b 3 5 108 13 20", "hit 1 a 3 5 106 13 15", "reflect 1 b 1 12 15",
            "hit 1 b 4 6 110 6 15", "hit 1 a 4 5 103 6 10", "hit 1 b 5 5 95 1 10", "hit 1 a 5 5 95 1 5", "heal 1 a 3 4 5",
            "end 1 b 4 5 0 1 false",
        ), roundOne(lead("1006"), lead("1000")).map(::describe))
        // Enhanced: 2 a time.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "reflect 1 b 2 23 25", "hit 1 b 2 5 99 18 25",
            "hit 1 a 2 5 103 18 20", "reflect 1 b 2 16 20", "hit 1 b 3 5 108 11 20", "hit 1 a 3 5 106 11 15", "reflect 1 b 2 9 15",
            "hit 1 b 4 6 110 3 15", "hit 1 a 4 5 103 3 10", "hit 1 b 5 5 95 0 10", "ko 1 a", "end 1 b 0 10 0 1 false",
        ), roundOne(lead("1006"), lead("1000", 5)).map(::describe))
        // A strike back can knock the attacker out, and the round ends there.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 9 99 21 30", "hit 1 a 1 5 92 21 25", "reflect 1 b 1 20 25", "hit 1 b 2 9 99 11 25",
            "hit 1 a 2 5 106 11 20", "reflect 1 b 1 10 20", "hit 1 b 3 9 101 1 20", "hit 1 a 3 8 100 1 12", "reflect 1 b 1 0 12",
            "ko 1 a", "end 1 b 0 12 0 1 false",
        ), roundOne(lead("1009"), lead("1000", 3, stats(2, 0, 0, 0)), seed = 12uL).map(::describe))
    }

    @Test fun pierceIgnoresSomeDefence() {
        // The floor at 守 0 can not be reached by a valid deck (守 is never below its base of 10), so it is the
        // arithmetic's guard only; these are the cases a deck can reach.
        assertEquals(BattleMove.PIERCE, BattleMoves.primary("1014"))
        val events = roundOne(lead("1014"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 6 103 20 19",
            "hit 1 b 3 5 108 15 19", "hit 1 a 3 6 106 15 13", "hit 1 b 4 6 110 9 13", "hit 1 a 4 6 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ), events.map(::describe))
        assertEquals(setOf(listOf(BattleMove.PIERCE)), hitInfo(events).filter { it.attacker == a }.map { it.attackerMoves }.toSet())
        // Enhanced against a defensive card (守 18 → 15); its enhanced 回氣 heals 8.
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 2 90 25 28", "hit 1 b 2 5 99 20 28", "hit 1 a 2 3 103 20 25",
            "hit 1 b 3 5 108 15 25", "hit 1 a 3 3 106 15 22", "hit 1 b 4 6 110 9 22", "hit 1 a 4 3 103 9 19", "hit 1 b 5 5 95 4 19",
            "hit 1 a 5 2 95 4 17", "heal 1 b 8 4 25", "end 1 b 4 25 0 1 false",
        ), roundOne(lead("1014", 5), lead("1006", 5, stats(0, 4, 0, 0))).map(::describe))
    }

    @Test fun comboAddsASixthHit() {
        assertEquals(BattleMove.COMBO, BattleMoves.primary("1002"))
        val events = roundOne(lead("1002"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 5 106 15 15", "hit 1 b 4 6 110 9 15", "hit 1 a 4 5 103 9 10", "hit 1 b 5 5 95 4 10",
            "hit 1 a 5 5 95 4 5", "hit 1 a 6 3 103 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ), events.map(::describe))
        assertEquals(listOf(BattleMove.COMBO), hitInfo(events).last().attackerMoves)
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 54", "hit 1 a 1 5 90 25 49", "hit 1 b 2 5 99 20 49", "hit 1 a 2 5 103 20 44",
            "hit 1 b 3 5 108 15 44", "hit 1 a 3 5 106 15 39", "hit 1 b 4 6 110 9 39", "hit 1 a 4 5 103 9 34", "hit 1 b 5 5 95 4 34",
            "hit 1 a 5 5 95 4 29", "hit 1 a 6 8 103 4 21", "heal 1 b 8 4 29", "end 1 b 4 29 0 1 false",
        ), roundOne(lead("1002", 5), lead("1006", 5, stats(0, 0, 4, 0))).map(::describe))
    }

    @Test fun sturdyAddsHP() {
        assertEquals(BattleMove.STURDY, BattleMoves.primary("1005"))
        val events = roundOne(lead("1005"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 29 30", "hit 1 a 1 5 90 29 25", "hit 1 b 2 5 99 24 25", "hit 1 a 2 5 103 24 20",
            "hit 1 b 3 5 108 19 20", "hit 1 a 3 5 106 19 15", "hit 1 b 4 6 110 13 15", "hit 1 a 4 5 103 13 10", "hit 1 b 5 5 95 8 10",
            "hit 1 a 5 5 95 8 5", "heal 1 b 3 8 8", "end 1 b 8 8 0 1 false",
        ), events.map(::describe))
        assertEquals(34, assertNotNull(fighters(events, 1)).first.maxHP)
        assertEquals(40, assertNotNull(fighters(roundOne(lead("1005", 5), lead("1006")), 1)).first.maxHP)
    }

    @Test fun lastStandHitsHarderAtHalfHP() {
        assertEquals(BattleMove.LAST_STAND, BattleMoves.primary("1008"))
        val events = roundOne(lead("1008"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 7 106 15 13", "hit 1 b 4 6 110 9 13", "hit 1 a 4 6 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 6 95 4 1", "heal 1 b 3 4 4", "end 1 a 4 4 1 0 true",
        ), events.map(::describe))
        assertEquals(listOf(3, 4, 5), hitInfo(events).filter { it.attacker == a && it.attackerMoves == listOf(BattleMove.LAST_STAND) }.map { it.number },
            "From 15 of 30 HP")
    }

    @Test fun intimidateSoftensEveryHitTaken() {
        assertEquals(BattleMove.INTIMIDATE, BattleMoves.primary("1007"))
        val events = roundOne(lead("1006"), lead("1007"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 4 90 25 26", "hit 1 b 2 5 99 20 26", "hit 1 a 2 5 103 20 21",
            "hit 1 b 3 5 108 15 21", "hit 1 a 3 5 106 15 16", "hit 1 b 4 6 110 9 16", "hit 1 a 4 5 103 9 11", "hit 1 b 5 5 95 4 11",
            "hit 1 a 5 4 95 4 7", "heal 1 a 3 7 7", "end 1 a 7 7 1 0 true",
        ), events.map(::describe))
        assertEquals(setOf(listOf(BattleMove.INTIMIDATE)), hitInfo(events).filter { it.attacker == a }.map { it.defenderMoves }.toSet())
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 4 90 25 26", "hit 1 b 2 5 99 20 26", "hit 1 a 2 4 103 20 22",
            "hit 1 b 3 5 108 15 22", "hit 1 a 3 4 106 15 18", "hit 1 b 4 6 110 9 18", "hit 1 a 4 4 103 9 14", "hit 1 b 5 5 95 4 14",
            "hit 1 a 5 4 95 4 10", "heal 1 a 3 7 10", "end 1 b 7 10 0 1 false",
        ), roundOne(lead("1006"), lead("1007", 5)).map(::describe))
    }

    @Test fun steadyFixesTheRollWithoutShiftingTheDraws() {
        assertEquals(BattleMove.STEADY, BattleMoves.primary("1001"))
        val events = roundOne(lead("1001"), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 6 110 25 24", "hit 1 b 2 5 99 20 24", "hit 1 a 2 6 110 20 18",
            "hit 1 b 3 5 108 15 18", "hit 1 a 3 6 110 15 12", "hit 1 b 4 6 110 9 12", "hit 1 a 4 5 103 9 7", "hit 1 b 5 5 95 4 7",
            "hit 1 a 5 5 95 4 2", "heal 1 b 3 4 5", "end 1 b 4 5 0 1 false",
        ), events.map(::describe))
        assertEquals(listOf(1, 2, 3), hitInfo(events).filter { it.attacker == a && it.attackerMoves == listOf(BattleMove.STEADY) }.map { it.number })
        // The other side's rolls are the ones it would have had against a card without 穩定.
        val without = roundOne(lead("1009"), lead("1006"))
        val rolls = { list: List<BattleEvent> -> list.filterIsInstance<BattleEvent.Hit>().filter { it.attacker == b }.map { it.roll } }
        assertEquals(rolls(without), rolls(events))
        assertEquals(listOf(109, 99, 108, 110, 95), rolls(events))
        // Enhanced: every own roll 110, every roll against it 90.
        val enhanced = roundOne(lead("1001", 5), lead("1006"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 90 25 30", "hit 1 a 1 6 110 25 24", "hit 1 b 2 5 90 20 24", "hit 1 a 2 6 110 20 18",
            "hit 1 b 3 5 90 15 18", "hit 1 a 3 6 110 15 12", "hit 1 b 4 5 90 10 12", "hit 1 a 4 6 110 10 6", "hit 1 b 5 5 90 5 6",
            "hit 1 a 5 6 110 5 0", "ko 1 b", "end 1 a 5 0 1 0 false",
        ), enhanced.map(::describe))
        assertEquals(setOf(listOf(BattleMove.STEADY)), hitInfo(enhanced).filter { it.attacker == b }.map { it.defenderMoves }.toSet())
    }

    @Test fun insightCancelsTheOpponentsMoves() {
        // 看破 against 厚實: the 厚實 is cancelled before the stats, so no extra HP.
        val events = roundOne(lead("1015"), lead("1005"))
        assertEquals(listOf(
            "start 1 b true", "hit 1 b 1 5 109 25 30", "hit 1 a 1 5 90 25 25", "hit 1 b 2 5 99 20 25", "hit 1 a 2 5 103 20 20",
            "hit 1 b 3 5 108 15 20", "hit 1 a 3 5 106 15 15", "hit 1 b 4 6 110 9 15", "hit 1 a 4 5 103 9 10", "hit 1 b 5 5 95 4 10",
            "hit 1 a 5 5 95 4 5", "end 1 b 4 5 0 1 false",
        ), events.map(::describe))
        val pair = assertNotNull(fighters(events, 1))
        assertEquals(listOf(BattleMove.INSIGHT), pair.first.moves)
        assertEquals(emptyList(), pair.second.moves)
        assertEquals(listOf(BattleMove.STURDY), pair.second.cancelled)
        assertEquals(30, pair.second.maxHP)
        // 看破 never cancels 看破.
        assertEquals(BattleMove.INSIGHT, BattleMoves.primary("1024"))
        val both = assertNotNull(fighters(roundOne(lead("1015"), lead("1024")), 1))
        assertEquals(listOf(BattleMove.INSIGHT), both.first.moves)
        assertEquals(listOf(BattleMove.INSIGHT), both.second.moves)
        assertEquals(emptyList(), both.second.cancelled)
    }

    // Invalid decks

    @Test fun invalidDecksAreRefused() {
        val good = Battle.demoDeckA
        assertTrue(Battle.isValid(good))
        assertFalse(Battle.isValid(good.take(4)), "Four cards")
        assertFalse(Battle.isValid(good + DeckCard("00881", 5, DexSeries.THEME)), "Six cards")
        var cards = good.edit(1) { it.copy(code = "0050") }
        assertFalse(Battle.isValid(cards), "The same card twice")
        cards = good.edit(1) { it.copy(order = 1) }
        assertFalse(Battle.isValid(cards), "The same place twice")
        assertFalse(Battle.isValid(good.map { it.copy(order = it.order - 1) }), "Places 0–4")
        cards = good.edit(0) { it.copy(level = 3, alloc = stats(1, 1, 0, 0)) }
        assertTrue(Battle.isValid(cards), "Level 3 has 2 points to hand out")
        cards = cards.edit(0) { it.copy(alloc = stats(1, 1, 1, 0)) }
        assertFalse(Battle.isValid(cards), "More points than the level gives")
        cards = cards.edit(0) { it.copy(alloc = stats(-1, 2, 0, 0)) }
        assertFalse(Battle.isValid(cards), "A negative stat")
        // Swift's Int.max is 64-bit; the Kotlin port keeps stats in 32-bit Int, so Int.MAX_VALUE is the same edge.
        cards = cards.edit(0) { it.copy(level = 10, alloc = stats(Int.MAX_VALUE, Int.MAX_VALUE, 0, 0)) }
        assertFalse(Battle.isValid(cards), "Huge numbers are refused, not a crash")
        cards = good.edit(0) { it.copy(level = 9, lv10 = Lv10Choice.MOVE) }
        assertFalse(Battle.isValid(cards), "A level-10 choice below level 10")
        cards = cards.edit(0) { it.copy(level = 10) }
        assertTrue(Battle.isValid(cards))
        cards = cards.edit(0) { it.copy(level = 11, lv10 = null) }
        assertFalse(Battle.isValid(cards), "Level 11")
        cards = cards.edit(0) { it.copy(level = 0) }
        assertFalse(Battle.isValid(cards), "Level 0")
        for (code in listOf("0050.TW", "abc", "", "0050b", "1234567")) {
            cards = good.edit(0) { it.copy(code = code) }
            assertFalse(Battle.isValid(cards), code)
        }
        cards = good.edit(2) { it.copy(level = 0) }
        assertNull(Battle.simulate(good, cards, 1uL))
        assertNull(Battle.simulate(cards, good, 1uL))
    }

    // Seeds and the wire format

    @Test fun seedIsSixteenLowercaseHexCharacters() {
        assertEquals(0x0123456789abcdefuL, Battle.seed("0123456789abcdef"))
        assertEquals(0uL, Battle.seed("0000000000000000"))
        assertEquals(ULong.MAX_VALUE, Battle.seed("ffffffffffffffff"))
        for (bad in listOf("0123456789ABCDEF", "0123456789abcde", "0123456789abcdef0", "0123456789abcdeg", "", "+123456789abcdef", " 123456789abcdef")) {
            assertNull(Battle.seed(bad), bad)
        }
        assertEquals("0000000000000000", Battle.hex(0uL))
        assertEquals("0123456789abcdef", Battle.hex(0x0123456789abcdefuL))
        assertEquals("ffffffffffffffff", Battle.hex(ULong.MAX_VALUE))
        assertEquals("0000000000000abc", Battle.hex(0xabcuL))
        for (value in listOf(0uL, 1uL, 42uL, 0xdeadbeefuL, ULong.MAX_VALUE)) assertEquals(value, Battle.seed(Battle.hex(value)))
    }

    private fun encode(card: DeckCard): JsonObject =
        CoreJson.json.parseToJsonElement(CoreJson.json.encodeToString(DeckCard.serializer(), card)).jsonObject

    private fun decodeCard(text: String): DeckCard = CoreJson.decode(DeckCard.serializer(), text)

    @Test fun deckCardWireFormat() {
        val card = DeckCard("00878", 2, DexSeries.HIGH_DIVIDEND, 3, stats(1, 0, 1, 0))
        val text = CoreJson.json.encodeToString(DeckCard.serializer(), card)
        val obj = encode(card)
        assertEquals(setOf("code", "order", "series", "level", "alloc"), obj.keys, "No fund figure, and no lv10 when there is none")
        assertEquals("highDividend", obj["series"]?.jsonPrimitive?.content)
        val alloc = assertNotNull(obj["alloc"]?.jsonObject)
        assertEquals(setOf("atk", "def", "hp", "spd"), alloc.keys)
        assertEquals(card, decodeCard(text))

        val ten = DeckCard("0050", 1, DexSeries.MARKET_CAP, level = 10, lv10 = Lv10Choice.BOOST)
        assertEquals(ten, decodeCard(CoreJson.json.encodeToString(DeckCard.serializer(), ten)))

        val withNull = """{"code":"0050","order":1,"series":"bond","level":1,"alloc":{"atk":0,"def":0,"hp":0,"spd":0},"lv10":null}"""
        assertNull(decodeCard(withNull).lv10)
        val shortAlloc = """{"code":"0050","order":1,"series":"theme","level":2,"alloc":{"atk":1}}"""
        val decoded = decodeCard(shortAlloc)
        assertEquals(stats(1, 0, 0, 0), decoded.alloc, "A missing stat reads as 0")
        assertEquals(DexSeries.THEME, decoded.series)

        val chinese = """{"code":"0050","order":1,"series":"市值型","level":1,"alloc":{}}"""
        assertFails("The wire uses the English keys") { decodeCard(chinese) }
        val unknownChoice = """{"code":"0050","order":1,"series":"bond","level":10,"alloc":{},"lv10":"both"}"""
        assertFails { decodeCard(unknownChoice) }
        val noLevel = """{"code":"0050","order":1,"series":"bond","alloc":{}}"""
        assertFails { decodeCard(noLevel) }
        for (s in DexSeries.entries) assertEquals(s, DexSeries.fromKey(s.key))
        assertNull(DexSeries.fromKey("marketcap"))
    }

    @Test fun battleRecordReadsWithoutSeen() {
        val record = Battle.demoRecord(Instant.ofEpochSecond(1_800_000_000))
        val text = CoreJson.json.encodeToString(BattleRecord.serializer(), record)
        val obj = CoreJson.json.parseToJsonElement(text).jsonObject
        assertTrue("seen" in obj.keys)
        val older = JsonObject(obj - "seen")
        val decoded = CoreJson.decode(BattleRecord.serializer(), older)
        assertEquals(record, decoded)
        assertFalse(decoded.seen)
    }

    // No fund data reaches a battle (design 4.2, spec 5.4)

    @Test fun changingEveryOfficialFigureChangesNoBattle() {
        val now = Instant.ofEpochSecond(1_800_000_000)
        val codesA = Battle.demoDeckA.map { it.code }
        val codesB = Battle.demoDeckB.map { it.code }
        val me = MutGame()
        val them = MutGame()
        for (code in codesA) me.collectAt(code, now)
        for (code in codesB) them.collectAt(code, now)
        me.ledger("train|demo", 500)
        them.ledger("train|demo", 500)
        for (code in codesA.take(3)) {
            repeat(4) { assertNull(me.levelUp(code)) }
            assertNull(me.allocate(code, BattleStat.ATK))
        }
        assertNull(them.levelUp(codesB[0]))

        // Two very different sets of official figures for the same ten funds.
        val funds = (codesA + codesB).map { Fund(it, "測試", Strategy.SAVING) }
        val lowFee = mutableMapOf<String, Double>(); val highFee = mutableMapOf<String, Double>()
        val lowAum = mutableMapOf<String, Double>(); val highAum = mutableMapOf<String, Double>()
        val lowYield = mutableMapOf<String, Double>(); val highYield = mutableMapOf<String, Double>()
        val lowVol = mutableMapOf<String, Double>(); val highVol = mutableMapOf<String, Double>()
        val lowListed = mutableMapOf<String, Instant>(); val highListed = mutableMapOf<String, Instant>()
        for ((i, fund) in funds.withIndex()) {
            lowFee[fund.id] = 0.1 + i.toDouble() / 100
            highFee[fund.id] = 2.0 - i.toDouble() / 100
            lowAum[fund.id] = (i + 1).toDouble()
            highAum[fund.id] = (1000 - i).toDouble()
            lowYield[fund.id] = i.toDouble()
            highYield[fund.id] = (20 - i).toDouble()
            lowVol[fund.id] = i.toDouble()
            highVol[fund.id] = (30 - i).toDouble()
            lowListed[fund.id] = Instant.ofEpochSecond(i.toLong() * 86_400 * 365)
            highListed[fund.id] = Instant.ofEpochSecond((20 - i).toLong() * 86_400 * 365)
        }
        val low = DexFacts(lowFee, lowAum, lowYield, lowVol, lowListed)
        val high = DexFacts(highFee, highAum, highYield, highVol, highListed)
        assertNotEquals(funds.map { Dex.stats(it, funds, low) }, funds.map { Dex.stats(it, funds, high) }, "The dex cards do change")

        // The decks are built from the code, the series and the training only.
        val deckA = Battle.demoDeckA.map { me.g.deckCard(it.code, it.order, it.series) }
        val deckB = Battle.demoDeckB.map { them.g.deckCard(it.code, it.order, it.series) }
        assertTrue(Battle.isValid(deckA))
        assertTrue(Battle.isValid(deckB))
        assertEquals(5, deckA[0].level)
        assertEquals(stats(1, 0, 0, 0), deckA[0].alloc)
        // `simulate` takes the decks and the seed and nothing else, so whichever figures the dex shows, the battle is
        // the one the decks and seed give.
        val seed = 0x0123456789abcdefuL
        val withLow = assertNotNull(Battle.simulate(deckA, deckB, seed))
        val withHigh = assertNotNull(Battle.simulate(deckA, deckB, seed))
        assertEquals(withLow, withHigh)
        // Untrained cards are exactly reference battle 1's, whatever the funds' figures.
        val fresh = MutGame()
        for (code in codesA) fresh.collectAt(code, now)
        assertEquals(Battle.demoDeckA, Battle.demoDeckA.map { fresh.g.deckCard(it.code, it.order, it.series) })
        // The wire format has no room for a fund figure.
        for (card in deckA + deckB) {
            assertTrue(setOf("code", "order", "series", "level", "alloc", "lv10").containsAll(encode(card).keys))
        }
    }

    @Test fun disclaimerSaysItIsAGame() {
        assertTrue(Battle.disclaimer.contains("遊戲規則"))
        assertTrue(Battle.disclaimer.contains("不是評分或推薦"))
    }
}
