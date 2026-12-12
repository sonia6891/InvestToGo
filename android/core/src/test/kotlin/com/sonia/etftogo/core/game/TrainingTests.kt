package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Card training (contract §A.10–A.12): costs, caps, the ledger that never pays twice, the monthly respec, the level 5
 * and 10 milestones, the daily check-in, and that no amount of money makes a card stronger (port of TrainingTests.swift).
 */
class TrainingTests {
    private fun date(y: Int, m: Int, d: Int, hour: Int = 12, minute: Int = 0): Instant = taipei(y, m, d, hour, minute)
    private val now: Instant get() = date(2026, 12, 6)

    /** A player who has collected `codes` and earned `points` training points. */
    private fun player(collected: List<String> = listOf("0050"), points: Int = 0): MutGame {
        val g = MutGame()
        for (code in collected) g.collectAt(code, date(2026, 11, 1))
        if (points > 0) g.ledger("train|demo", points)
        return g
    }

    private fun decodeTraining(text: String) = CoreJson.decode(CardTraining.serializer(), text)

    // Costs and keys

    @Test fun levelCostIsFiveTimesTheLevel() {
        assertEquals(listOf(5, 10, 15, 20, 25, 30, 35, 40, 45), (1..9).map { Training.cost(it) })
        assertEquals(0, Training.totalCost(1))
        assertEquals(5, Training.totalCost(2))
        assertEquals(50, Training.totalCost(5))
        assertEquals(225, Training.totalCost(10))
        assertEquals(225, Training.totalCost(11), "Kept to 1…10")
        assertEquals(0, Training.totalCost(0))
        assertEquals((1..9).sumOf { Training.cost(it) }, Training.totalCost(10))
    }

    @Test fun weekKeysAreISOWeeksInTaipeiTime() {
        assertEquals("2026-W49", Training.weekKey(date(2026, 12, 6)), "A Sunday ends its week")
        assertEquals("2026-W50", Training.weekKey(date(2026, 12, 7)), "Weeks start on Monday")
        assertEquals("2026-W53", Training.weekKey(date(2026, 12, 31)))
        assertEquals("2026-W53", Training.weekKey(date(2027, 1, 1)), "The new year's first days can be last year's week")
        assertEquals("2027-W01", Training.weekKey(date(2027, 1, 4)))
        assertEquals("2026-W01", Training.weekKey(date(2026, 1, 1)))
        // Taipei midnight, not UTC: Monday 00:30 in Taipei is still Sunday in UTC.
        assertEquals("2026-W49", Training.weekKey(date(2026, 12, 6, hour = 23, minute = 30)))
        assertEquals("2026-W50", Training.weekKey(date(2026, 12, 7, hour = 0, minute = 30)))
    }

    @Test fun ledgerKeysAndSources() {
        assertEquals("train|checkin|2026-12-06", Training.key(Training.Source.CHECKIN, "2026-12-06"))
        assertEquals("train|quest|2026-11|dcaLogged", Training.key(Training.Source.QUEST, "2026-11", "dcaLogged"))
        assertEquals("train|battle|2026-12-06|abc", Training.key(Training.Source.BATTLE, "2026-12-06", "abc"))
        for (source in Training.Source.entries) {
            assertEquals(source, Training.source(Training.key(source, "2026-12")))
            assertFalse(source.label.isEmpty())
            assertFalse(source.cadence.isEmpty())
        }
        assertNull(Training.source("train|demo"))
        assertNull(Training.source("train|unknown|2026-12"))
        assertNull(Training.source("battle|abc"))
        assertNull(Training.source(""))
        assertEquals(listOf(1, 1, 1, 5, 2, 10, 3, 3, 3), Training.Source.entries.map { it.points })
    }

    @Test fun streakDots() {
        assertEquals(listOf(0, 0, 1, 2, 6, 7, 1, 6, 7, 1), listOf(-3, 0, 1, 2, 6, 7, 8, 13, 14, 15).map(Training::streakDots))
    }

    // Levels

    @Test fun levelUpCostsPointsAndStopsAtTen() {
        val g = player(points = 225)
        assertEquals(225, g.g.trainingBalance)
        for (level in 1 until 10) {
            assertEquals(level, g.g.training("0050").level)
            assertNull(g.levelUp("0050"))
            assertEquals(Training.totalCost(level + 1), g.g.trainingSpent)
        }
        assertEquals(10, g.g.training("0050").level)
        assertEquals(0, g.g.trainingBalance)
        g.ledger("train|more", 100)
        assertEquals(TrainingError.MaxLevel, g.levelUp("0050"), "Never past 10, whatever the points")
        assertEquals(10, g.g.training("0050").level)
        assertEquals(100, g.g.trainingBalance, "Nothing spent on a refused level")
    }

    @Test fun levelUpNeedsEnoughPoints() {
        val g = player(points = 4)
        assertEquals(TrainingError.NotEnoughPoints(5, 4), g.levelUp("0050"))
        assertEquals(1, g.g.training("0050").level)
        g.ledger("train|more", 1)
        assertNull(g.levelUp("0050"))
        assertEquals(TrainingError.NotEnoughPoints(10, 0), g.levelUp("0050"))
        assertEquals("訓練點不夠：要 10 點，現在有 0 點。", TrainingError.NotEnoughPoints(10, 0).message)
    }

    @Test fun anyCollectedCardCanBeTrainedHeldOrNot() {
        // The game state knows nothing of holdings: a card collected and never bought (or sold since) trains the same.
        val g = player(collected = listOf("0050", "00878"), points = 20)
        assertNull(g.levelUp("00878"))
        assertEquals(2, g.g.training("00878").level)
        // A card not collected yet can not, even with points to spare; that check comes first.
        assertEquals(TrainingError.NotCollected, g.levelUp("0056"))
        assertNull(g.g.cardTraining["0056"])
        val broke = player(collected = emptyList(), points = 0)
        assertEquals(TrainingError.NotCollected, broke.levelUp("0050"))
    }

    @Test fun balanceIsNeverNegative() {
        val g = player(points = 10)
        g.setTraining("0050", CardTraining(level = 10))
        assertEquals(225, g.g.trainingSpent)
        assertEquals(0, g.g.trainingBalance, "A damaged file spends more than it earned: 0, not negative")
        assertEquals(TrainingError.MaxLevel, g.levelUp("0050"))
        g.collectAt("00878", now)
        assertEquals(TrainingError.NotEnoughPoints(5, 0), g.levelUp("00878"))
    }

    // Stat points

    @Test fun allocationNeedsAFreePoint() {
        val g = player(points = 15)
        assertEquals(0, g.g.freePoints("0050"))
        assertEquals(TrainingError.NoFreePoint, g.allocate("0050", BattleStat.ATK))
        assertNull(g.levelUp("0050"))
        assertNull(g.levelUp("0050"))
        assertEquals(2, g.g.freePoints("0050"), "One a level above 1")
        assertNull(g.allocate("0050", BattleStat.ATK))
        assertNull(g.allocate("0050", BattleStat.HP))
        assertEquals(TrainingError.NoFreePoint, g.allocate("0050", BattleStat.SPD))
        assertEquals(StatAllocation(atk = 1, def = 0, hp = 1, spd = 0), g.g.training("0050").alloc)
        assertEquals(12, g.g.training("0050").alloc.value(BattleStat.ATK))
        assertEquals(36, g.g.training("0050").alloc.value(BattleStat.HP))
        assertEquals(0, g.g.trainingBalance, "Handing out stat points costs no training points")
    }

    @Test fun respecOnceAMonthHandsThePointsBack() {
        val g = player(points = 225)
        repeat(9) { assertNull(g.levelUp("0050")) }
        for (stat in listOf(BattleStat.ATK, BattleStat.ATK, BattleStat.DEF, BattleStat.HP)) assertNull(g.allocate("0050", stat))
        assertNull(g.chooseLv10("0050", Lv10Choice.BOOST))
        assertTrue(g.g.canRespec("0050", now))
        assertNull(g.respec("0050", now))
        var t = g.g.training("0050")
        assertEquals(10, t.level, "The level stays")
        assertEquals(StatAllocation(), t.alloc)
        assertNull(t.lv10, "The level-10 choice is chosen again")
        assertEquals("2026-12", t.respecMonth)
        assertEquals(9, g.g.freePoints("0050"))
        assertEquals(0, g.g.trainingBalance, "No training point comes back")
        // Once a Taipei month per card.
        assertFalse(g.g.canRespec("0050", date(2026, 12, 31, hour = 23)))
        assertEquals(TrainingError.RespecUsed, g.respec("0050", date(2026, 12, 31, hour = 23)))
        assertNull(g.respec("0050", date(2027, 1, 1, hour = 0, minute = 30)), "A new month in Taipei")
        t = g.g.training("0050")
        assertEquals("2027-01", t.respecMonth)
        // Another card has its own month.
        g.collectAt("00878", now)
        assertNull(g.respec("00878", now))
    }

    // Milestones

    @Test fun levelFiveEnhancesTheMove() {
        val g = player(points = 50)
        repeat(3) { assertNull(g.levelUp("0050")) }
        val opponent = DeckCard("2004", 1, DexSeries.BOND)
        assertFalse(BattleFighter.make(g.g.deckCard("0050", 1, DexSeries.MARKET_CAP), BattleSide.A, opponent).enhanced)
        assertNull(g.levelUp("0050"))
        assertEquals(Training.enhanceLevel, g.g.training("0050").level)
        assertTrue(BattleFighter.make(g.g.deckCard("0050", 1, DexSeries.MARKET_CAP), BattleSide.A, opponent).enhanced)
    }

    @Test fun levelTenOffersOneChoice() {
        val g = player(points = 225)
        assertEquals(TrainingError.NotLevel10, g.chooseLv10("0050", Lv10Choice.MOVE))
        repeat(8) { assertNull(g.levelUp("0050")) }
        assertEquals(TrainingError.NotLevel10, g.chooseLv10("0050", Lv10Choice.MOVE), "Level 9")
        assertNull(g.levelUp("0050"))
        assertNull(g.chooseLv10("0050", Lv10Choice.MOVE))
        assertEquals(TrainingError.Lv10Chosen, g.chooseLv10("0050", Lv10Choice.BOOST))
        val card = g.g.deckCard("0050", 1, DexSeries.MARKET_CAP)
        assertEquals(Lv10Choice.MOVE, card.lv10)
        assertEquals(listOf(BattleMove.LAST_STAND, BattleMove.INSIGHT), BattleMoves.moves(card))
        // A respec clears it, so the other one can be chosen.
        assertNull(g.respec("0050", now))
        assertNull(g.chooseLv10("0050", Lv10Choice.BOOST))
        assertEquals(Lv10Choice.BOOST, g.g.deckCard("0050", 1, DexSeries.MARKET_CAP).lv10)
        assertEquals(listOf(BattleMove.LAST_STAND), BattleMoves.moves(g.g.deckCard("0050", 1, DexSeries.MARKET_CAP)))
    }

    @Test fun deckCardIsAlwaysValid() {
        val g = player(collected = listOf("0050", "00878", "006208", "00679B", "00713"))
        // A damaged file: a level past 10, stat points that do not fit, a level-10 choice below level 10.
        g.setTraining("0050", CardTraining(level = 15, alloc = StatAllocation(atk = 50), lv10 = Lv10Choice.BOOST))
        g.setTraining("00878", CardTraining(level = 9, alloc = StatAllocation(atk = 2), lv10 = Lv10Choice.MOVE))
        g.setTraining("006208", CardTraining(level = -2, alloc = StatAllocation(atk = -1, def = 1)))
        val deck = Battle.demoDeckA.map { g.g.deckCard(it.code, it.order, it.series) }
        assertTrue(Battle.isValid(deck))
        assertEquals(10, deck[0].level)
        assertEquals(StatAllocation(), deck[0].alloc, "50 points do not fit level 10")
        assertEquals(Lv10Choice.BOOST, deck[0].lv10)
        assertEquals(9, deck[1].level)
        assertEquals(StatAllocation(atk = 2), deck[1].alloc)
        assertNull(deck[1].lv10)
        assertEquals(1, deck[2].level)
        assertEquals(StatAllocation(), deck[2].alloc)
        assertEquals(9, g.g.freePoints("0050"))
        // Training a damaged card works from the cleaned-up values.
        g.ledger("train|demo", 1_000)
        assertEquals(TrainingError.MaxLevel, g.levelUp("0050"))
        assertNull(g.allocate("0050", BattleStat.DEF))
        assertEquals(StatAllocation(atk = 0, def = 1, hp = 0, spd = 0), g.g.training("0050").alloc)
    }

    @Test fun cardTrainingReadsOlderAndDamagedFiles() {
        assertEquals(CardTraining(), decodeTraining("{}"))
        val damaged = decodeTraining("""{"level":99,"lv10":"both"}""")
        assertEquals(10, damaged.level)
        assertNull(damaged.lv10, "A choice this build does not know reads as none")
        assertEquals(1, decodeTraining("""{"level":-5}""").level)
        val full = CardTraining(10, StatAllocation(3, 2, 2, 2), Lv10Choice.MOVE, "2026-12")
        assertEquals(full, decodeTraining(CoreJson.json.encodeToString(CardTraining.serializer(), full)))
    }

    // The ledger

    @Test fun ledgerPaysEachKeyOnce() {
        val g = MutGame()
        assertEquals(3, g.earnTraining("train|dividend|2026-12", 3))
        assertEquals(0, g.earnTraining("train|dividend|2026-12", 3), "Deleting the record and adding it again pays nothing")
        assertEquals(0, g.earnTraining("train|dividend|2026-12", 30))
        assertEquals(0, g.earnTraining("train|zero", 0))
        assertEquals(0, g.earnTraining("train|negative", -5))
        assertEquals(mapOf("train|dividend|2026-12" to 3), g.g.trainingLedger)
        assertEquals(3, g.g.trainingEarned)
    }

    @Test fun dcaTrainingIgnoresTheAmount() {
        // Two players, one buying a single share and one buying a fortune, the same month.
        val small = Holding(symbol = "0050", name = "元大台灣50", shares = 1.0, unitCost = 50.0, broker = "", strategy = Strategy.SAVING)
        val large = Holding(symbol = "0050", name = "元大台灣50", shares = 100_000.0, unitCost = 200.0, broker = "", strategy = Strategy.SAVING)
        val modest = Portfolio().log(TradeAction.BUY, small, date(2026, 12, 3), 50.0)
        val wealthy = Portfolio().log(TradeAction.BUY, large, date(2026, 12, 3), 20_000_000.0)
            .log(TradeAction.BUY, large, date(2026, 12, 4), 20_000_000.0)
        val a = MutGame()
        val b = MutGame()
        for (trade in modest.trades.orEmpty().filter { it.action == TradeAction.BUY }) a.logBuy(trade.date, now)
        for (trade in wealthy.trades.orEmpty().filter { it.action == TradeAction.BUY }) b.logBuy(trade.date, now)
        assertEquals(Training.Source.DCA.points, a.g.trainingLedger["train|dca|2026-12"])
        assertEquals(a.g.trainingLedger, b.g.trainingLedger, "The same points, whatever the amount or the number of buys")
        assertEquals(a.g.trainingEarned, b.g.trainingEarned)
        // The same card trains to the same level either way.
        a.collectAt("0050", now)
        b.collectAt("0050", now)
        while (a.levelUp("0050") == null) { }
        while (b.levelUp("0050") == null) { }
        assertEquals(a.g.training("0050"), b.g.training("0050"))
        // Deleting the buy and typing it in again pays nothing more.
        val before = a.g.trainingLedger
        a.logBuy(date(2026, 12, 3), now)
        assertEquals(before, a.g.trainingLedger)
    }

    @Test fun newCardPointsOnceAWeek() {
        val g = MutGame()
        g.collect("0050", date(2026, 12, 7))
        g.collect("00878", date(2026, 12, 9))
        g.collect("0056", date(2026, 12, 13, hour = 23))
        assertEquals(mapOf("train|newcard|2026-W50" to 2), g.g.trainingLedger, "One week, one payment")
        g.collect("00919", date(2026, 12, 14))
        assertEquals(2, g.g.trainingLedger["train|newcard|2026-W51"])
        // A card already collected pays nothing, even in a new week.
        g.collect("0050", date(2026, 12, 21))
        assertNull(g.g.trainingLedger["train|newcard|2026-W52"])
        // Paid even when the month's card experience is used up.
        val full = MutGame()
        for ((i, code) in listOf("1001", "1002", "1003").withIndex()) full.collect(code, date(2026, 12, 1 + i))
        assertEquals(emptyList(), full.collect("1004", date(2026, 12, 8)), "No more card experience this month")
        assertEquals(2, full.g.trainingLedger["train|newcard|2026-W50"])
    }

    // Daily check-in (§A.12)

    @Test fun checkInOnceADayWithABonusEverySevenDays() {
        val g = MutGame()
        assertEquals(0, g.g.checkInStreak(date(2026, 12, 1)))
        val earned = (1..14).map { g.checkIn(date(2026, 12, it, hour = 8)) }
        assertEquals(listOf(1, 1, 1, 1, 1, 1, 6, 1, 1, 1, 1, 1, 1, 6), earned)
        assertEquals(0, g.checkIn(date(2026, 12, 14, hour = 22)), "Once a Taipei day")
        assertEquals(14, g.g.checkInStreak(date(2026, 12, 14)))
        assertEquals(24, g.g.trainingEarned)
        assertEquals(5, g.g.trainingLedger["train|streak7|2026-12-07"])
        assertEquals(5, g.g.trainingLedger["train|streak7|2026-12-14"])
        assertTrue(g.g.checkedIn("2026-12-14"))
        assertFalse(g.g.checkedIn("2026-12-15"))
    }

    @Test fun aMissedDayStartsTheStreakAgain() {
        val g = MutGame()
        for (day in 1..5) g.checkIn(date(2026, 12, day))
        // Not checked in yet today is not a break.
        assertEquals(5, g.g.checkInStreak(date(2026, 12, 6)))
        // A whole day missed is.
        assertEquals(0, g.g.checkInStreak(date(2026, 12, 7)))
        val earned = (7..13).map { g.checkIn(date(2026, 12, it)) }
        assertEquals(listOf(1, 1, 1, 1, 1, 1, 6), earned, "The bonus comes on the new streak's seventh day")
        assertEquals(7, g.g.checkInStreak(date(2026, 12, 13)))
        assertEquals(7, Training.streakDots(g.g.checkInStreak(date(2026, 12, 13))))
    }

    @Test fun checkInFollowsTaipeiMidnight() {
        val g = MutGame()
        assertEquals(1, g.checkIn(date(2026, 12, 6, hour = 23, minute = 59)))
        assertEquals(1, g.checkIn(date(2026, 12, 7, hour = 0, minute = 1)), "Two minutes later is another Taipei day")
        assertEquals(2, g.g.checkInStreak(date(2026, 12, 7)))
    }
}
