package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import java.time.Instant

/** What the lobby last showed: experience, coins and this month's ticked quests. Saved, so the next visit replays only what grew. */
@Serializable
data class LobbySnapshot(
    @Required val xp: Int,
    @Required val coins: Int,
    /** `YearMonth.key` of the month `quests` belong to. */
    @Required val month: String,
    @Required val quests: Set<String>,
    /** `GameState.trainingEarned`. Null in snapshots saved before training existed: that visit replays no points. */
    val training: Int? = null,
) {
    companion object {
        /**
         * The lobby's quests that are done this Taipei month, by the same list the quest card shows. A DCA whose buy was
         * deleted does not count (`records`).
         */
        fun of(game: GameState, records: Portfolio, now: Instant): LobbySnapshot {
            val month = YearMonth.of(now)
            val done = Quests.forMonth(month, game.habit ?: Habit.DCA, game.isNewbie).filter { game.isDone(it, month, records) }.map { it.id }
            return LobbySnapshot(game.xp, game.coins, month.key, done.toSet(), game.trainingEarned)
        }
    }
}

/** The difference between what the lobby showed last time and what is true now. */
data class LobbyReplay(
    val newQuests: List<String>,
    val coinsFrom: Int,
    val coinsTo: Int,
    val xpFrom: Int,
    val xpTo: Int,
    val levelFrom: Int,
    val levelTo: Int,
    /** Training points earned (`GameState.trainingEarned`) then and now; 0 and 0 when there is nothing to replay. */
    val trainingFrom: Int = 0,
    val trainingTo: Int = 0,
) {
    val crossesLevel: Boolean get() = levelTo > levelFrom
    val trainingGained: Int get() = maxOf(0, trainingTo - trainingFrom)

    companion object {
        /**
         * null when there is nothing to replay: nothing shown before, numbers that went down (an older backup was
         * restored), or nothing that grew. Quest ticks are only compared inside the same month.
         */
        fun between(shown: LobbySnapshot?, now: LobbySnapshot, questOrder: List<String> = emptyList()): LobbyReplay? {
            if (shown == null || now.xp < shown.xp || now.coins < shown.coins) return null
            // A snapshot from before training existed has no count: start from today's, so nothing is replayed.
            val trainingFrom = shown.training ?: now.training ?: 0
            val trainingTo = now.training ?: trainingFrom
            // Fewer points than shown: an older backup was restored, like experience or coins going down.
            if (trainingTo < trainingFrom) return null
            var fresh: List<String> = emptyList()
            if (shown.month == now.month) {
                val added = now.quests - shown.quests
                fresh = questOrder.filter { it in added } + (added - questOrder.toSet()).sorted()
            }
            if (!(now.xp > shown.xp || now.coins > shown.coins || fresh.isNotEmpty() || trainingTo > trainingFrom)) return null
            return LobbyReplay(fresh, shown.coins, now.coins, shown.xp, now.xp, GameRules.level(shown.xp), GameRules.level(now.xp),
                trainingFrom, trainingTo)
        }

        /**
         * What the lobby plays on arriving: the difference since `shown`, plus a LEVEL×UP still due from an earlier
         * visit (the bar fills to full again first). Not on a first launch or after a restore (nothing `shown`).
         * null: nothing to play.
         */
        fun arrival(shown: LobbySnapshot?, now: LobbySnapshot, questOrder: List<String>, levelUpDue: Int?, celebratedLevel: Int): LobbyReplay? {
            val replay = between(shown, now, questOrder)
            if (shown == null || levelUpDue == null) return replay
            return replay?.copy(levelFrom = minOf(replay.levelFrom, celebratedLevel))
                ?: LobbyReplay(emptyList(), now.coins, now.coins, now.xp, now.xp, celebratedLevel, GameRules.level(now.xp))
        }
    }
}
