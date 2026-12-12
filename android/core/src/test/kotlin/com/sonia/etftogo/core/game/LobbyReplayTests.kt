package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LobbyReplayTests {
    private fun snap(xp: Int, coins: Int? = null, month: String = "2026-11", quests: Set<String> = emptySet()) =
        LobbySnapshot(xp, coins ?: xp, month, quests)

    @Test fun noSnapshotNoReplay() {
        assertNull(LobbyReplay.between(null, snap(100)))
    }

    @Test fun equalSnapshotsHaveNoReplay() {
        assertNull(LobbyReplay.between(snap(100, quests = setOf("a")), snap(100, quests = setOf("a"))))
    }

    @Test fun gainReplays() {
        val r = assertNotNull(LobbyReplay.between(snap(260), snap(280)))
        assertEquals(260, r.xpFrom); assertEquals(280, r.xpTo)
        assertEquals(260, r.coinsFrom); assertEquals(280, r.coinsTo)
        assertEquals(3, r.levelFrom); assertEquals(3, r.levelTo)
        assertFalse(r.crossesLevel)
        assertEquals(emptyList(), r.newQuests)
    }

    @Test fun lowerNumbersNoReplay() {
        assertNull(LobbyReplay.between(snap(300), snap(200)))
        assertNull(LobbyReplay.between(snap(300, 300), snap(400, 200)))
    }

    @Test fun newQuestTicks() {
        val r = assertNotNull(LobbyReplay.between(snap(100, quests = setOf("a")), snap(100, quests = setOf("a", "b"))))
        assertEquals(listOf("b"), r.newQuests)
    }

    @Test fun questTicksFollowTheGivenOrder() {
        val r = assertNotNull(LobbyReplay.between(snap(100), snap(140, quests = setOf("a", "b", "c")), listOf("c", "a", "b")))
        assertEquals(listOf("c", "a", "b"), r.newQuests)
    }

    @Test fun replayAcrossMonthHasNoTicks() {
        val r = assertNotNull(LobbyReplay.between(snap(100, month = "2026-10", quests = setOf("a", "b", "c")), snap(200, month = "2026-11")))
        assertEquals(emptyList(), r.newQuests)
        // Quests done in the new month are not ticked either: the month changed under the card.
        val r2 = assertNotNull(LobbyReplay.between(snap(100, month = "2026-10"), snap(140, month = "2026-11", quests = setOf("a"))))
        assertEquals(emptyList(), r2.newQuests)
    }

    @Test fun replayCrossingTwoLevels() {
        val r = assertNotNull(LobbyReplay.between(snap(90), snap(300)))
        assertEquals(1, r.levelFrom); assertEquals(3, r.levelTo)
        assertTrue(r.crossesLevel)
    }

    @Test fun snapshotOfGame() {
        val now = taipei(2026, 11, 12)
        val month = YearMonth.of(now)
        val quests = Quests.forMonth(month, Habit.DCA, isNewbie = false)
        val done = quests.take(2).map { it.id }.toSet()
        val game = GameState(habit = Habit.DCA, dcaMonths = setOf(month.previous()), questsDone = mapOf(month.key to done), xp = 340, coins = 330)
        val records = Portfolio(game = game).log(TradeAction.BUY, testHolding, now)
        val s = LobbySnapshot.of(game, records, now)
        assertEquals(done, s.quests)
        assertEquals(340, s.xp); assertEquals(330, s.coins)
        assertEquals("2026-11", s.month)
    }

    private val testHolding = Holding(symbol = "0050", name = "測試", shares = 100.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING)

    @Test fun snapshotUnticksADeletedDCA() {
        val now = taipei(2026, 11, 12)
        val month = YearMonth.of(now)
        val game = GameState(habit = Habit.DCA, dcaMonths = setOf(month), questsDone = mapOf(month.key to setOf(Quests.dcaLogged.id)))
        var records = Portfolio(game = game)
        assertFalse(Quests.dcaLogged.id in LobbySnapshot.of(game, records, now).quests, "No buy this month: the tick is gone")
        records = records.log(TradeAction.BUY, testHolding, now)
        assertTrue(Quests.dcaLogged.id in LobbySnapshot.of(game, records, now).quests)
    }

    // arrival (what the lobby plays on arriving)

    @Test fun arrivalCrossingGivesCrossesLevel() {
        assertTrue(GameRules.level(100) < GameRules.level(5000))
        val r = assertNotNull(LobbyReplay.arrival(snap(100), snap(5000), emptyList(), null, 1))
        assertTrue(r.crossesLevel)
        assertEquals(GameRules.level(100), r.levelFrom); assertEquals(GameRules.level(5000), r.levelTo)
    }

    @Test fun arrivalWithNothingShownPlaysNothingEvenWhenALevelIsDue() {
        assertNull(LobbyReplay.arrival(null, snap(5000), emptyList(), 9, 1))
    }

    @Test fun arrivalWithALevelStillDueFillsAgainToFull() {
        val xp = 5000
        val level = GameRules.level(xp)
        assertTrue(level > 1)
        val r = assertNotNull(LobbyReplay.arrival(snap(xp), snap(xp), emptyList(), level, level - 1))
        assertEquals(level - 1, r.levelFrom); assertEquals(level, r.levelTo)
        assertTrue(r.crossesLevel)
        assertEquals(xp, r.xpFrom); assertEquals(xp, r.xpTo)
        assertEquals(emptyList(), r.newQuests)
    }

    @Test fun arrivalKeepsTheEarlierLevelWhenADueLevelIsAlsoCrossed() {
        val r = assertNotNull(LobbyReplay.arrival(snap(5000), snap(5100), emptyList(), 9, 2))
        assertEquals(minOf(GameRules.level(5000), 2), r.levelFrom)
    }

    @Test fun arrivalWithNoLevelDueIsJustTheDifference() {
        assertNull(LobbyReplay.arrival(snap(300), snap(300), emptyList(), null, 1))
    }

    // training points (contract §A.19)

    private fun trained(points: Int?, xp: Int = 100) = snap(xp).copy(training = points)

    @Test fun trainingAloneReplays() {
        val r = assertNotNull(LobbyReplay.between(trained(3), trained(5)))
        assertEquals(3, r.trainingFrom); assertEquals(5, r.trainingTo)
        assertEquals(2, r.trainingGained)
        assertEquals(r.xpFrom, r.xpTo)
        assertEquals(emptyList(), r.newQuests)
    }

    @Test fun trainingCarriedWithOtherGrowth() {
        val r = assertNotNull(LobbyReplay.between(trained(3, xp = 100), trained(3, xp = 140)))
        assertEquals(0, r.trainingGained)
        assertEquals(3, r.trainingFrom); assertEquals(3, r.trainingTo)
    }

    @Test fun fewerTrainingPointsIsARestoreAndNoReplay() {
        assertNull(LobbyReplay.between(trained(5), trained(3)))
        assertNull(LobbyReplay.between(trained(5, xp = 100), trained(3, xp = 200)))
    }

    @Test fun snapshotWithoutTrainingDoesNotCount() {
        // Saved by an older build: no count, so this visit replays no points and nothing else grew.
        assertNull(LobbyReplay.between(trained(null), trained(7)))
        val r = assertNotNull(LobbyReplay.between(trained(null, xp = 100), trained(7, xp = 120)))
        assertEquals(0, r.trainingGained)
        assertEquals(7, r.trainingTo)
        assertNull(LobbyReplay.between(trained(4), trained(null)))
    }

    @Test fun snapshotCarriesTrainingAndOldSnapshotsDecode() {
        val now = taipei(2026, 12, 6)
        val game = GameState().checkIn(now).first
        assertEquals(1, LobbySnapshot.of(game, Portfolio(), now).training)
        val old = CoreJson.json.decodeFromString(LobbySnapshot.serializer(), """{"xp":10,"coins":10,"month":"2026-11","quests":[]}""")
        assertNull(old.training)
        assertNull(LobbyReplay.arrival(old, snap(10), emptyList(), null, 1))
    }
}
