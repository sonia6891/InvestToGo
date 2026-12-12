package com.sonia.etftogo.ui.game

import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.MemoryKeyValueStore
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The achievements wall's grouping and texts (iPhone AchievementsView / AchievementDetailSheet / AchievementSeen). */
class AchievementsModelTest {
    private val now = Instant.parse("2026-12-06T04:00:00Z")

    @Test
    fun wallIsGroupedIntoHabitsDexAndBattlesInCatalogOrder() {
        val wall = Achievements.shown()
        val groups = AchievementGroup.of(wall)
        assertEquals(listOf("存股習慣", "圖鑑", "對戰"), groups.map { it.title })
        assertEquals(wall.size, groups.sumOf { it.items.size }, "Every badge on the wall is in one group")
        assertEquals(wall.map { it.id }.filter { it in groups[0].items.map { i -> i.id } }, groups[0].items.map { it.id }, "Catalog order")
        assertTrue(groups[1].items.all { it.id == "dexCollector" || it.id.startsWith("dexSeries") })
        assertEquals(Achievements.battleIDs, groups[2].items.map { it.id })
        assertTrue(groups[0].items.none { it.id in Achievements.battleIDs || it.id.startsWith("dex") })
    }

    @Test
    fun anEmptyGroupIsLeftOut() {
        val habits = Achievements.shown().filter { !it.id.startsWith("dex") && it.id !in Achievements.battleIDs }
        assertEquals(listOf("存股習慣"), AchievementGroup.of(habits).map { it.title })
        assertTrue(AchievementGroup.of(emptyList()).isEmpty())
    }

    @Test
    fun progressIsKeptWithinTheGoalAndTheDayIsShownOnceUnlocked() {
        val collector = Achievements.all.first { it.id == "dexCollector" }
        val many = GameState(collected = (1..500).associate { "C$it" to now })
        val full = AchievementProgress.of(collector, many, Portfolio(), now)
        assertEquals(full.goal, full.progress, "Never over the goal")
        val none = AchievementProgress.of(collector, GameState(), Portfolio(), now)
        assertEquals(0, none.progress)
        assertNull(none.unlockedAt)
        assertEquals("0 / ${none.goal}", AchievementText.value(collector, none))
        val unlocked = AchievementProgress.of(collector, GameState(unlocked = mapOf("dexCollector" to now)), Portfolio(), now)
        assertEquals("已解鎖 2026.12.06", AchievementText.value(collector, unlocked))
    }

    @Test
    fun textsMatchTheIPhone() {
        assertEquals("BADGE×003", AchievementText.badgeCount(3))
        assertEquals("已解鎖 3 / 22", AchievementText.count(3, 22))
        assertEquals("2 / 5", AchievementText.progressText(2, 5))
        assertEquals("還差 3", AchievementText.remaining(2, 5))
        assertEquals("已達標，下次打開成就就會解鎖。", AchievementText.remaining(5, 5))
        assertEquals("2026.12.07", AchievementText.day(Instant.parse("2026-12-06T16:30:00Z")), "The day is Taipei's")
        assertEquals(SkinArtName.FIND, AchievementText.art("dexCollector"))
        assertEquals(SkinArtName.BADGE, AchievementText.art("unknown"))
        assertEquals(SkinArtName.POCKET_ICON, AchievementText.art("dexSeriesMarketCap"))
        assertEquals("即將推出", AchievementText.comingSoon)
    }

    @Test
    fun theWallClearsTheLobbyDot() {
        val store = MemoryKeyValueStore()
        assertEquals(now, AchievementSeen.seenAt(store, now), "The first read starts from now")
        val game = GameState(unlocked = mapOf("dexCollector" to now.plusSeconds(60), "battleFirst" to now.minusSeconds(60)))
        assertEquals(1, AchievementSeen.unseen(game, AchievementSeen.seenAt(store, now.plusSeconds(999))))
        AchievementSeen.visited(store, now.plusSeconds(120))
        assertEquals(0, AchievementSeen.unseen(game, AchievementSeen.seenAt(store)))
    }
}
