package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * What a finished battle pays and keeps (design 4.6, contract §A.14): once per battle, three trained battles and five
 * paid wins a Taipei day, coins without experience, the history of 50, and the series won with
 * (port of BattleRewardTests.swift).
 */
class BattleRewardTests {
    private fun date(y: Int, m: Int, d: Int, hour: Int = 12, minute: Int = 0): Instant = taipei(y, m, d, hour, minute)
    private val now: Instant get() = date(2026, 12, 6)

    private fun record(
        id: String, won: Boolean = true, playedAt: Instant? = null, mySide: BattleSide = BattleSide.A,
        deck: List<DeckCard> = Battle.demoDeckA, kind: BattleKind = BattleKind.CLOUD,
    ): BattleRecord {
        val winner = if (won) mySide else mySide.other
        return BattleRecord(
            id, playedAt ?: now, mySide, "對手",
            if (mySide == BattleSide.A) deck else Battle.demoDeckB, if (mySide == BattleSide.A) Battle.demoDeckB else deck,
            Battle.demoSeed, winner, if (winner == BattleSide.A) 3 else 1, if (winner == BattleSide.B) 3 else 1, kind,
        )
    }

    /**
     * Five cards, `count` of them of `series` and the rest one each of the other series in turn, so no other series
     * reaches three.
     */
    private fun deck(count: Int, series: DexSeries): List<DeckCard> {
        val others = DexSeries.entries.filter { it != series }
        return (0 until 5).map {
            DeckCard((3000 + it).toString(), it + 1, if (it < count) series else others[(it - count) % others.size])
        }
    }

    @Test fun aBattleIsPaidOnce() {
        val g = MutGame()
        assertEquals(BattleReward(true, 10, 1), g.recordBattle(record("b1"), now))
        assertEquals(BattleReward(false, 0, 0), g.recordBattle(record("b1"), now),
            "The same battle again (a second fetch, another device) pays nothing")
        assertEquals(listOf("b1"), g.g.battleHistory.map { it.id })
        assertEquals(1, g.g.counter(CounterKey.BATTLE_PLAYED))
        assertEquals(1, g.g.counter(CounterKey.BATTLE_WON))
        assertEquals(10, g.g.coins)
        assertEquals(1, g.g.trainingEarned)
    }

    @Test fun winsPayCoinsButNoExperience() {
        val g = MutGame()
        g.recordBattle(record("b1"), now)
        g.recordBattle(record("b2", won = false), now)
        assertEquals(10, g.g.coins, "A loss pays no coins")
        assertEquals(0, g.g.xp, "Battling is never a shortcut to levels")
        assertTrue(g.g.xpByMonth.isEmpty())
        assertNull(g.g.levelUpDue)
        assertEquals(2, g.g.counter(CounterKey.BATTLE_PLAYED))
        assertEquals(1, g.g.counter(CounterKey.BATTLE_WON))
    }

    @Test fun threeTrainedBattlesADay() {
        val g = MutGame()
        val today = (1..4).map { g.recordBattle(record("t$it", won = it % 2 == 0), now).training }
        assertEquals(listOf(1, 1, 1, 0), today, "Won or lost, the first three of the day")
        assertEquals(3, g.g.trainingLedger.keys.count { it.startsWith("train|battle|2026-12-06|") })
        // The day is the day it is recorded (Taipei), not the day it was played.
        val late = g.recordBattle(record("t5", playedAt = date(2026, 12, 6, hour = 23)), date(2026, 12, 7, hour = 0, minute = 5))
        assertEquals(1, late.training)
        assertNotNull(g.g.trainingLedger["train|battle|2026-12-07|t5"])
        assertEquals(4, g.g.trainingEarned)
    }

    @Test fun fivePaidWinsADay() {
        val g = MutGame()
        val coins = (1..6).map { g.recordBattle(record("w$it"), now).coins }
        assertEquals(listOf(10, 10, 10, 10, 10, 0), coins)
        assertEquals(50, g.g.coins)
        assertEquals(6, g.g.counter(CounterKey.BATTLE_WON), "Every win still counts toward the achievements")
        assertEquals(10, g.recordBattle(record("w7"), date(2026, 12, 7)).coins, "A new Taipei day")
        assertEquals(60, g.g.coins)
    }

    @Test fun historyKeepsTheNewestFifty() {
        val g = MutGame()
        val start = date(2026, 10, 1)
        for (i in 0 until 60) {
            g.recordBattle(record("b%02d".format(java.util.Locale.ROOT, i), playedAt = start.plusSeconds(i * 3600L)), now)
        }
        assertEquals(Battle.historyLimit, g.g.battleHistory.size)
        assertEquals("b59", g.g.battleHistory.first().id, "Newest first")
        assertEquals("b10", g.g.battleHistory.last().id)
        assertEquals(60, g.g.counter(CounterKey.BATTLE_PLAYED), "Counted even when the record is gone from the list")
        // A battle that left the list is still not paid again.
        assertFalse(g.recordBattle(record("b00", playedAt = start), now).new)
        assertEquals(Battle.historyLimit, g.g.battleHistory.size)
        // An older battle recorded late goes to its place, and the oldest one drops.
        g.recordBattle(record("old", playedAt = start.minusSeconds(3600)), now)
        assertNull(g.g.battleHistory.firstOrNull { it.id == "old" }, "Older than all fifty kept")
        g.recordBattle(record("mid", playedAt = start.plusSeconds(30 * 3600L + 60)), now)
        assertNotNull(g.g.battleHistory.firstOrNull { it.id == "mid" })
        assertEquals("b11", g.g.battleHistory.last().id)
        assertEquals(g.g.battleHistory.map { it.playedAt }.sortedDescending(), g.g.battleHistory.map { it.playedAt })
    }

    @Test fun winsWithThreeCardsOfASeriesCount() {
        val g = MutGame()
        g.recordBattle(record("s1", deck = deck(3, DexSeries.BOND)), now)
        assertEquals(setOf("bond"), g.g.battleWonSeries)
        g.recordBattle(record("s2", deck = deck(2, DexSeries.HIGH_DIVIDEND)), now)
        assertEquals(setOf("bond"), g.g.battleWonSeries, "Two cards are not enough")
        g.recordBattle(record("s3", won = false, deck = deck(5, DexSeries.HIGH_DIVIDEND)), now)
        assertEquals(setOf("bond"), g.g.battleWonSeries, "Only a win")
        // My deck is the side I played.
        g.recordBattle(record("s4", mySide = BattleSide.B, deck = deck(4, DexSeries.THEME)), now)
        assertEquals(setOf("bond", "theme"), g.g.battleWonSeries)
        g.recordBattle(record("s5", deck = deck(3, DexSeries.HIGH_DIVIDEND)), now)
        g.recordBattle(record("s6", deck = deck(3, DexSeries.MARKET_CAP)), now)
        assertEquals(DexSeries.entries.map { it.key }.toSet(), g.g.battleWonSeries)
        assertTrue(g.refreshAchievements(Portfolio(), now).contains("battleAllSeries"))
    }

    @Test fun battleAchievementsFollowTheCounters() {
        val g = MutGame()
        g.recordBattle(record("l1", won = false), now)
        var fresh = g.refreshAchievements(Portfolio(), now)
        assertTrue(fresh.contains("battleFirst"))
        assertFalse(fresh.contains("battleFirstWin"))
        for (i in 1..10) g.recordBattle(record("w$i"), date(2026, 12, i))
        fresh = g.refreshAchievements(Portfolio(), now)
        assertTrue(fresh.contains("battleFirstWin"))
        assertTrue(fresh.contains("battleWins10"))
    }

    @Test fun unseenBattlesAndMarkingThemSeen() {
        val g = MutGame()
        g.recordBattle(record("a1"), now)
        g.recordBattle(record("a2", playedAt = date(2026, 12, 6, hour = 13)), now)
        val seenAlready = record("a3", playedAt = date(2026, 12, 6, hour = 14)).copy(seen = true)
        g.recordBattle(seenAlready, now)
        assertEquals(2, g.g.unseenBattles)
        g.markBattleSeen("a1")
        assertEquals(1, g.g.unseenBattles)
        g.markBattleSeen("a1")
        g.markBattleSeen("missing")
        assertEquals(1, g.g.unseenBattles)
        assertEquals(listOf("a2"), g.g.battleHistory.filter { !it.seen }.map { it.id })
    }

    @Test fun recordHelpers() {
        val mine = record("x", won = true, mySide = BattleSide.B, deck = deck(3, DexSeries.BOND))
        assertTrue(mine.won)
        assertEquals(deck(3, DexSeries.BOND), mine.myDeck)
        assertFalse(record("y", won = false).won)
        assertEquals(Battle.demoDeckA, record("z").myDeck)
    }

    @Test fun demoBattleIsReferenceBattleOne() {
        val demo = Battle.demoRecord(now)
        assertEquals("demo-battle", demo.id)
        assertEquals("小存", demo.opponent)
        assertEquals(BattleSide.A, demo.mySide)
        assertEquals(now, demo.playedAt)
        assertEquals(Battle.demoSeed, demo.seed)
        assertEquals(Battle.demoDeckA, demo.deckA)
        assertEquals(Battle.demoDeckB, demo.deckB)
        assertEquals(BattleSide.A, demo.winner)
        assertEquals(3, demo.winsA)
        assertEquals(2, demo.winsB)
        assertFalse(demo.seen)
        assertTrue(demo.won)
        assertTrue(Battle.isValid(demo.deckA))
        assertTrue(Battle.isValid(demo.deckB))
        // The stored result is what the decks and seed replay to.
        val seed = assertNotNull(Battle.seed(demo.seed))
        val replay = assertNotNull(Battle.simulate(demo.deckA, demo.deckB, seed))
        assertEquals(demo.winner, replay.winner)
        assertEquals(demo.winsA, replay.winsA)
        assertEquals(demo.winsB, replay.winsB)
    }

    @Test fun battleStateSurvivesASaveAndOlderSaves() {
        val g = MutGame()
        g.recordBattle(record("r1"), now)
        val back = MutGame(CoreJson.decode(GameState.serializer(), CoreJson.json.encodeToString(GameState.serializer(), g.g)))
        assertEquals(g.g.battleHistory, back.g.battleHistory)
        assertEquals(g.g.battleWonSeries, back.g.battleWonSeries)
        assertEquals(g.g.trainingLedger, back.g.trainingLedger)
        assertFalse(back.recordBattle(record("r1"), now).new)
        val old = CoreJson.decode(GameState.serializer(), """{"xp":40}""")
        assertTrue(old.battleHistory.isEmpty())
        assertTrue(old.battleWonSeries.isEmpty())
        assertEquals(0, old.unseenBattles)
    }

    @Test fun oldRecordReadsAsCloud() {
        val json = """{"id":"b1","playedAt":0,"mySide":"a","opponent":"對手","deckA":[],"deckB":[],"seed":"0123456789abcdef","winner":"a","winsA":3,"winsB":1}"""
        val r = CoreJson.decode(BattleRecord.serializer(), json)
        assertEquals(BattleKind.CLOUD, r.kind)
    }

    @Test fun unknownKindReadsAsCloud() {
        val json = """{"id":"b1","playedAt":0,"mySide":"a","opponent":"對手","deckA":[],"deckB":[],"seed":"0123456789abcdef","winner":"a","winsA":3,"winsB":1,"kind":"teleport"}"""
        val r = CoreJson.decode(BattleRecord.serializer(), json)
        assertEquals(BattleKind.CLOUD, r.kind)
    }

    @Test fun faceToFaceKindRoundTrips() {
        val r = record("f1", kind = BattleKind.FACE_TO_FACE)
        val back = CoreJson.decode(BattleRecord.serializer(), CoreJson.json.encodeToString(BattleRecord.serializer(), r))
        assertEquals(BattleKind.FACE_TO_FACE, back.kind)
    }

    @Test fun faceToFaceSharesTheDailyTrainingCap() {
        val g = MutGame()
        for (i in 0 until Battle.trainedBattlesPerDay) g.recordBattle(record("c$i"), now)
        val reward = g.recordBattle(record("f1", kind = BattleKind.FACE_TO_FACE), now)
        assertTrue(reward.new)
        assertEquals(0, reward.training)
    }

    @Test fun faceToFaceSharesTheDailyCoinCap() {
        val g = MutGame()
        for (i in 0 until Battle.paidWinsPerDay) g.recordBattle(record("c$i"), now)
        val reward = g.recordBattle(record("f1", kind = BattleKind.FACE_TO_FACE), now)
        assertTrue(reward.new)
        assertEquals(0, reward.coins)
    }
}
