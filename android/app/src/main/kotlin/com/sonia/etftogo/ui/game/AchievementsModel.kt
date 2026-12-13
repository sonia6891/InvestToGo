package com.sonia.etftogo.ui.game

import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.Achievement
import com.sonia.etftogo.core.game.Achievements
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.GameRules
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.ui.dex.dexArt
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

// The achievements wall's view state, kept apart from the screen so it is tested without Compose (iPhone
// App/Game/AchievementsView.swift AchievementGroup and the static helpers, AchievementDetailSheet.swift, and
// AchievementUnlockView.swift AchievementSeen).

/** One of the wall's groups, in catalog order: the saving habits, the dex, the battles. */
data class AchievementGroup(val title: String, val items: List<Achievement>) {
    companion object {
        /** A group with nothing on the wall is left out. */
        fun of(wall: List<Achievement>): List<AchievementGroup> {
            val battle = Achievements.battleIDs.toSet()
            val dex = (listOf("dexCollector") + DexSeries.entries.map { Achievements.seriesId(it) }).toSet()
            return listOf(
                AchievementGroup("存股習慣", wall.filter { it.id !in battle && it.id !in dex }),
                AchievementGroup("圖鑑", wall.filter { it.id in dex }),
                AchievementGroup("對戰", wall.filter { it.id in battle }),
            ).filter { it.items.isNotEmpty() }
        }
    }
}

/** One badge's numbers: the goal (at least 1) and the progress kept within 0…goal. */
data class AchievementProgress(val progress: Int, val goal: Int, val unlockedAt: Instant?) {
    companion object {
        fun of(item: Achievement, game: GameState, records: Portfolio, now: Instant): AchievementProgress {
            val goal = maxOf(item.goal(game), 1)
            return AchievementProgress(item.progress(game, records, now).coerceIn(0, goal), goal, game.unlocked[item.id])
        }
    }
}

object AchievementText {
    const val comingSoon = "即將推出"

    /** 「BADGE×003」 over the title. */
    fun badgeCount(unlocked: Int): String = "BADGE×" + String.format(Locale.ROOT, "%03d", unlocked)

    fun count(unlocked: Int, total: Int): String = "已解鎖 $unlocked / $total"

    fun progressText(progress: Int, goal: Int): String = "$progress / $goal"

    /** What TalkBack reads after the title: the day, 即將推出, or how far along it is. */
    fun value(item: Achievement, p: AchievementProgress): String =
        p.unlockedAt?.let { "已解鎖 ${day(it)}" } ?: if (item.comingSoon) comingSoon else progressText(p.progress, p.goal)

    /** The line under the detail sheet's bar: what is left, as a count. */
    fun remaining(progress: Int, goal: Int): String {
        val left = maxOf(goal - progress, 0)
        return if (left == 0) "已達標，下次打開成就就會解鎖。" else "還差 $left"
    }

    private val dayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT).withZone(GameRules.taipei)

    /** 「2026.12.06」 in Taipei time. */
    fun day(date: Instant): String = dayFormat.format(date)

    /** The object on an unlocked badge, from the skin's own art. */
    fun art(id: String): SkinArtName = when (id) {
        "dividendStreak" -> SkinArtName.DIVIDENDS
        "holdingAnniversary" -> SkinArtName.CROWN
        "dcaPunchCard" -> SkinArtName.HERO_DOLLAR
        "steadyYear" -> SkinArtName.POCKET_ICON
        "reconcileMaster" -> SkinArtName.TOOLS
        "feeSaver" -> SkinArtName.FEES
        "checkupDone" -> SkinArtName.GOAL
        "dexCollector" -> SkinArtName.FIND
        "exDividendSkin" -> SkinArtName.BADGE
        "yearReport" -> SkinArtName.CALC
        "dividendMilestone" -> SkinArtName.CROWN
        "dexSeriesMarketCap" -> dexArt(DexSeries.MARKET_CAP)
        "dexSeriesHighDividend" -> dexArt(DexSeries.HIGH_DIVIDEND)
        "dexSeriesBond" -> dexArt(DexSeries.BOND)
        "dexSeriesTheme" -> dexArt(DexSeries.THEME)
        "battleFirst" -> SkinArtName.GOAL
        "battleFirstWin" -> SkinArtName.BADGE
        "battleAllSeries" -> SkinArtName.ACHIEVEMENTS
        "battleWins10" -> SkinArtName.CROWN
        else -> SkinArtName.BADGE
    }
}

/**
 * When the wall was last looked at (iPhone `AchievementSeen`, key `pocket.achievementsSeenAt`, this phone only), so the
 * lobby's 成就 object can show a red dot with how many were unlocked since. Visiting the wall clears it. Stored as an
 * ISO-8601 instant.
 */
object AchievementSeen {
    const val key = "pocket.achievementsSeenAt"

    /** The first read starts from [now]: achievements unlocked before the dot existed are not new. */
    fun seenAt(store: KeyValueStore, now: Instant = Instant.now()): Instant {
        store.getString(key)?.let { runCatching { Instant.parse(it) }.getOrNull() }?.let { return it }
        store.putString(key, now.toString())
        return now
    }

    /** The wall was on screen: everything unlocked up to [now] has been seen. */
    fun visited(store: KeyValueStore, now: Instant = Instant.now()) = store.putString(key, now.toString())

    /** Achievements on the wall unlocked after [seenAt]: the lobby dot's count. */
    fun unseen(game: GameState, seenAt: Instant): Int =
        Achievements.shown().count { item -> game.unlocked[item.id]?.let { it > seenAt } ?: false }
}
