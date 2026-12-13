package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.support.CoreJson
import com.sonia.etftogo.core.support.SwiftDate
import kotlinx.serialization.Required
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate

/** One quest as the widget shows it: no amounts, only an id, a title and a tick. */
@Serializable
data class WidgetQuest(@Required val id: String, @Required val title: String, @Required val done: Boolean)

/**
 * What the 「連續定投」 home-screen widget reads: a small file the app writes, with no amount in it. `habit` and the quest
 * ids are kept so a new month's quests can be built without the app running.
 */
@Serializable
data class WidgetSnapshot(
    @Required val version: Int,
    @Required val writtenAt: SwiftDate,
    /** `YearMonth.key` of the month the quests belong to. */
    @Required val month: String,
    @Required val streak: Int,
    @Required val longestStreak: Int,
    @Required val isNewbie: Boolean,
    @Required val habit: Habit,
    /** The newest 24 DCA month keys, ascending. */
    @Required val dcaMonths: List<String>,
    @Required val quests: List<WidgetQuest>,
    @Required val skinID: String,
) {
    /**
     * The snapshot as the widget shows it at `date`. In the written month (or an earlier one, the clock having gone back)
     * it is itself; in a later month the quests reset and the streak is read again from the months.
     */
    fun display(date: Instant): WidgetSnapshot {
        val now = YearMonth.of(date)
        val written = YearMonth.fromKey(month)
        if (written == null || now <= written) return this
        val months = dcaMonths.mapNotNull { YearMonth.fromKey(it) }.toSet()
        val run = GameStreak.streak(months, date)
        // A run that reaches the oldest stored month may go on beyond the window: trust the stored count then.
        val reachesOldest = months.size >= monthWindow && run == months.size
        return copy(
            month = now.key,
            streak = if (reachesOldest) maxOf(run, streak) else run,
            quests = Quests.forMonth(now, habit, isNewbie).map { q ->
                val kept = q.trigger in Quests.newbieOnly && quests.any { it.id == q.id && it.done }
                WidgetQuest(q.id, q.title, kept)
            },
        )
    }

    /** A copy with `writtenAt` zeroed, so two writes can be compared without the time. */
    val unchanged: WidgetSnapshot get() = copy(writtenAt = Instant.EPOCH)

    val questLine: String get() = "本月任務 ${quests.count { it.done }}/${quests.size}"

    companion object {
        const val version = 1
        /** The newest months kept; the widget only needs the run that ends now. */
        const val monthWindow = 24

        fun of(p: Portfolio, skinID: String, now: Instant): WidgetSnapshot {
            val g = p.game ?: GameState()
            val habit = g.habit ?: Habit.DCA
            val month = YearMonth.of(now)
            val quests = Quests.forMonth(month, habit, g.isNewbie).map { WidgetQuest(it.id, it.title, g.isDone(it, month, p)) }
            // The months as the records stand: this month's tick goes when its only buy is deleted (STREAK-RECORDS).
            val keys = g.standingMonths(p, now).sorted().map { it.key }
            return WidgetSnapshot(version, now, month.key, g.streak(now, p), g.longestStreak, g.isNewbie, habit,
                keys.takeLast(monthWindow), quests, skinID)
        }

        /** Null when the data does not decode or comes from a newer app than this widget understands. */
        fun decode(data: ByteArray): WidgetSnapshot? {
            val s = try { CoreJson.decode(serializer(), data) } catch (_: Exception) { return null }
            return if (s.version <= version) s else null
        }

        /** The placeholder for a missing or unreadable file. */
        fun newbie(now: Instant): WidgetSnapshot {
            val month = YearMonth.of(now)
            val quests = Quests.forMonth(month, Habit.DCA, true).map { WidgetQuest(it.id, it.title, false) }
            return WidgetSnapshot(version, now, month.key, 0, 0, true, Habit.DCA, emptyList(), quests, "blackgold")
        }

        /**
         * A made-up snapshot for the gallery, the in-app preview and the tests (iPhone WidgetShared `WidgetSnapshot.sample`):
         * DCA quests of [now]'s month, the first [done] of them ticked.
         */
        fun sample(streak: Int, longest: Int? = null, done: Int, isNewbie: Boolean = false, skinID: String = "blackgold", now: Instant): WidgetSnapshot {
            val month = YearMonth.of(now)
            val quests = Quests.forMonth(month, Habit.DCA, isNewbie).mapIndexed { i, q -> WidgetQuest(q.id, q.title, i < done) }
            return WidgetSnapshot(version, now, month.key, streak, longest ?: streak, isNewbie, Habit.DCA, emptyList(), quests, skinID)
        }

        /** The first instant of the next Taipei month; when the widget's timeline moves on. */
        fun nextMonthStart(after: Instant): Instant {
            val n = YearMonth.of(after).next()
            return LocalDate.of(n.year, n.month, 1).atStartOfDay(GameRules.taipei).toInstant()
        }
    }
}

/**
 * The big number on the widget and the words around it; never a bare 0. A newbie, or anyone whose run broke, sees the
 * lobby's words: 「今天開始」 over the 1 and 「第 1 個月」 under it, and after a break both tiles also show their best run.
 */
data class WidgetHero(
    val top: String,
    val value: Int,
    val bottom: String,
    /** 「最長紀錄 5 個月」 after a break; drawn on both tiles. */
    val record: String? = null,
) {
    companion object {
        fun of(s: WidgetSnapshot): WidgetHero {
            if (s.streak > 0) return WidgetHero("連續定投", s.streak, "個月")
            val record = if (s.isNewbie) null else "最長紀錄 ${maxOf(s.longestStreak, 1)} 個月"
            return WidgetHero("今天開始", 1, "第 1 個月", record)
        }
    }
}
