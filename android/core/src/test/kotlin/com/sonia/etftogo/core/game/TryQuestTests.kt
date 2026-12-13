package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.sync.SyncMerge
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 本月任務每月輪替的「試試○○」（導覽改版 2026-12-13，照 iPhone PocketCore TryQuestTests.swift）：怎麼挑、整個月不換、
 * 什麼時候不顯示，以及任務的獎勵。
 */
class TryQuestTests {
    private fun date(y: Int, m: Int, d: Int = 15): Instant = taipei(y, m, d)
    private val december = YearMonth(2026, 12)
    private val questXP: Int get() = GameRules.xp[XPEvent.QUEST_DONE] ?: 0

    /** 已經過了新手卡的人：記過一個月的定期定額。 */
    private fun player(): GameState = GameState(dcaMonths = setOf(YearMonth(2026, 10)))

    @Test fun theSameMonthAlwaysGivesTheSamePick() {
        val game = player()
        val pick = Quests.tryFeature(december, game)
        assertNotNull(pick)
        repeat(5) { assertEquals(pick, Quests.tryFeature(december, game)) }
        assertEquals(pick, Quests.tryFeature(YearMonth(2026, 12), player()), "nothing but the month and the game")
    }

    @Test fun thePickRotatesMonthByMonth() {
        val game = player()
        var month = YearMonth(2026, 1)
        val picks = mutableListOf<TryFeature>()
        repeat(TryFeature.entries.size) {
            picks += assertNotNull(Quests.tryFeature(month, game))
            month = month.next()
        }
        // 什麼都還沒打開時，連續十二個月剛好把整份清單輪一次，跨年也一樣。
        assertEquals(TryFeature.entries.toSet(), picks.toSet())
        assertNotEquals(Quests.tryFeature(YearMonth(2026, 12), game), Quests.tryFeature(YearMonth(2027, 1), game))
    }

    @Test fun newbiesKeepTheSetUpCard() {
        val newbie = GameState()
        assertNull(Quests.tryFeature(december, newbie))
        assertEquals(Quests.forMonth(december, Habit.DCA, isNewbie = true), Quests.lobby(december, newbie))
    }

    @Test fun theLobbyListsTheThreeThenTheTryQuest() {
        val game = player().copy(habit = Habit.DIVIDENDS)
        val list = Quests.lobby(december, game)
        assertEquals(Quests.forMonth(december, Habit.DIVIDENDS, isNewbie = false), list.take(3))
        assertEquals(4, list.size)
        val extra = list.last()
        assertEquals("try", extra.id)
        assertEquals(QuestTrigger.FEATURE_TRIED, extra.trigger)
        assertEquals(Quests.tryFeature(december, game), extra.feature)
        assertEquals(extra.feature?.questTitle, extra.title)
        assertTrue(Quests.forMonth(december, Habit.DIVIDENDS, isNewbie = false).all { it.feature == null })
    }

    @Test fun openingThePickFinishesTheQuestOnceForTheUsualReward() {
        var game = player()
        val pick = assertNotNull(Quests.tryFeature(december, game))
        val quest = Quests.trying(pick)
        assertFalse(game.isDone(quest, december))
        val before = game.xp
        val training = game.trainingEarned

        val (opened, events) = game.noteTried(pick, date(2026, 12, 3))
        game = opened
        assertEquals(listOf(XPEvent.QUEST_DONE), events)
        assertTrue(game.isDone(quest, december))
        assertEquals(before + questXP, game.xp, "the same experience as any other quest")
        assertEquals(training + Training.Source.QUEST.points, game.trainingEarned, "and the same training points")
        assertEquals("2026-12", game.featuresTried[pick.rawValue])

        // 再打開一次：什麼都不多給，整個月仍是同一題，已打勾。
        val (again, more) = game.noteTried(pick, date(2026, 12, 20))
        game = again
        assertEquals(emptyList(), more)
        assertEquals(before + questXP, game.xp)
        assertEquals(pick, Quests.tryFeature(december, game))
        val shown = assertNotNull(Quests.tryQuest(december, game))
        assertTrue(game.isDone(shown, december))
        assertFalse(game.isDone(quest, december.next()), "a monthly quest counts only in its month")
    }

    @Test fun anotherFeatureIsRememberedButDoesNotFinishTheQuest() {
        var game = player()
        val pick = assertNotNull(Quests.tryFeature(december, game))
        val other = TryFeature.entries.first { it != pick }
        val before = game.xp
        val (next, events) = game.noteTried(other, date(2026, 12, 5))
        game = next
        assertEquals(emptyList(), events)
        assertEquals(before, game.xp)
        assertFalse(game.isDone(Quests.trying(pick), december))
        assertEquals(pick, Quests.tryFeature(december, game), "opening something else this month keeps the pick")
        assertEquals("2026-12", game.featuresTried[other.rawValue])
        // 下個月起就不算新的了。
        assertTrue(game.triedBefore(other, december.next()))
        assertFalse(game.triedBefore(other, december))
    }

    @Test fun theFirstMonthOpenedIsKept() {
        var game = player()
        game = game.noteTried(TryFeature.BATTLE, date(2026, 11)).first
        game = game.noteTried(TryFeature.BATTLE, date(2026, 12)).first
        assertEquals("2026-11", game.featuresTried[TryFeature.BATTLE.rawValue])
    }

    @Test fun featuresUsedBeforeAreSkipped() {
        val keep = TryFeature.COMPARISON
        val game = player().copy(featuresTried = TryFeature.entries.filter { it != keep }.associate { it.rawValue to "2026-11" })
        assertEquals(keep, Quests.tryFeature(december, game), "the one feature not opened yet")
        assertEquals(keep, Quests.tryFeature(december.next(), game))
        // 十一月本身：那些是十一月才第一次打開的，所以當時仍算新的。
        assertEquals(Quests.tryFeature(YearMonth(2026, 11), player()), Quests.tryFeature(YearMonth(2026, 11), game))
    }

    @Test fun onceEverythingHasBeenUsedTheSlotGoesAway() {
        val game = player().copy(featuresTried = TryFeature.entries.associate { it.rawValue to "2026-06" })
        assertNull(Quests.tryFeature(december, game))
        assertNull(Quests.tryQuest(december, game))
        assertEquals(3, Quests.lobby(december, game).size)
        val (after, events) = game.noteTried(TryFeature.CALCULATOR, date(2026, 12))
        assertEquals(emptyList(), events, "nothing to finish")
        assertEquals(game, after, "and nothing to write")
    }

    @Test fun aMonthThatCanNotBeReadCountsAsUsed() {
        var game = player().copy(featuresTried = mapOf(TryFeature.GOAL.rawValue to "someday"))
        assertTrue(game.triedBefore(TryFeature.GOAL, december))
        game = game.copy(featuresTried = game.featuresTried + ("a-feature-from-a-later-build" to "2026-01"))
        assertNotNull(Quests.tryFeature(december, game), "an unknown name changes nothing")
    }

    @Test fun aLookBoughtInAnEarlierMonthMeansTheShopIsKnown() {
        val game = player().copy(cosmetics = mapOf("frame-test" to CosmeticPurchase(price = 10, at = date(2026, 11))))
        assertTrue(game.triedBefore(TryFeature.COIN_SHOP, december))
        assertFalse(game.triedBefore(TryFeature.COIN_SHOP, YearMonth(2026, 11)), "bought that same month: still new then")
        assertFalse(game.triedBefore(TryFeature.CALCULATOR, december))
    }

    @Test fun namesAreDistinctAndReadWell() {
        val titles = TryFeature.entries.map { it.title }
        assertEquals(titles.size, titles.toSet().size)
        assertEquals("試試對戰", TryFeature.BATTLE.questTitle)
        assertEquals("試試 ETF 組合試算", TryFeature.COMBO.questTitle)
        assertTrue(TryFeature.entries.all { it.questTitle.startsWith("試試") && it.title.isNotEmpty() })
        assertFalse(titles.any { it.contains("免費") })
        // 輪替順序和 raw value 照 iPhone `TryFeature`（雲端同步的 featuresTried 用 raw value 當鍵）。
        assertEquals(
            listOf("calculator", "battle", "comparison", "dividendCalendar", "coinShop", "combo", "watchlist", "dexBook", "goal",
                "exposure", "achievements", "compound"),
            TryFeature.entries.map { it.rawValue },
        )
    }

    @Test fun triedFeaturesSurviveSavingAndOlderFilesReadAsNone() {
        val game = player().copy(featuresTried = mapOf("battle" to "2026-11"))
        val text = CoreJson.json.encodeToString(GameState.serializer(), game)
        assertEquals(mapOf("battle" to "2026-11"), CoreJson.json.decodeFromString(GameState.serializer(), text).featuresTried)
        assertEquals(emptyMap(), CoreJson.json.decodeFromString(GameState.serializer(), "{}").featuresTried)
    }

    @Test fun syncKeepsTheEarlierMonthFromEitherPhone() {
        val a = player().copy(featuresTried = mapOf("battle" to "2026-12", "goal" to "2026-10"))
        val b = player().copy(featuresTried = mapOf("battle" to "2026-09", "combo" to "2026-11"))
        val merged = assertNotNull(SyncMerge.game(a, b))
        assertEquals(mapOf("battle" to "2026-09", "goal" to "2026-10", "combo" to "2026-11"), merged.featuresTried)
    }

    @Test fun theLobbySnapshotCountsTheTryQuestOnceDone() {
        var game = player()
        val pick = assertNotNull(Quests.tryFeature(december, game))
        val now = date(2026, 12, 8)
        assertFalse("try" in LobbySnapshot.of(game, Portfolio(), now).quests)
        game = game.noteTried(pick, now).first
        assertTrue("try" in LobbySnapshot.of(game, Portfolio(), now).quests)
    }
}
