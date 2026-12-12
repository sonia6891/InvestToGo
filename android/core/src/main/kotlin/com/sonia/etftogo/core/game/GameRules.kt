package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Portfolio
import java.time.Instant

/** `GameRules.progress`: experience into the current level, and the experience the level spans. */
typealias LevelProgress = GameRules.Progress

/**
 * Consecutive recorded months ending this month, or last month when this month's debit hasn't happened yet
 * (a missing current month is not a break). Neither recorded -> 0.
 */
fun GameState.streak(now: Instant): Int = GameStreak.streak(dcaMonths, now)

/**
 * `streak(now)` over the months as the records stand (`standingMonths`): what the lobby, 定投紀錄 and the widget show,
 * so deleting this month's only buy takes the month off the streak as it takes the tick off the quest.
 */
fun GameState.streak(now: Instant, records: Portfolio): Int = GameStreak.streak(standingMonths(records, now), now)

object GameStreak {
    /** The run of `months` ending this month, or last month when this month is not in it yet. None -> 0. */
    fun streak(months: Set<YearMonth>, now: Instant): Int {
        val thisMonth = YearMonth.of(now)
        var m = if (thisMonth in months) thisMonth else thisMonth.previous()
        var n = 0
        while (m in months) {
            n += 1
            m = m.previous()
        }
        return n
    }
}

/**
 * The DCA months that still stand (ruling §10.4): every recorded month, except the current Taipei month while no buy
 * dated in it is left in the trade log (its only buy was deleted). Only what is shown changes: `dcaMonths`, the
 * experience and `longestStreak` stay. Earlier months are history and stay as recorded.
 */
fun GameState.standingMonths(records: Portfolio, now: Instant): Set<YearMonth> {
    val current = YearMonth.of(now)
    if (current !in dcaMonths || records.hasBuy(current)) return dcaMonths
    return dcaMonths - current
}

/**
 * One monthly DCA per calendar month; a repeat in the same month earns nothing. The experience is earned
 * `now`, the day the debit was typed in (the debit's own day when not given).
 */
fun GameState.recordDCA(on: Instant, now: Instant? = null): Pair<GameState, List<XPEvent>> {
    val (game, inserted) = insertMonth(YearMonth.of(on))
    if (!inserted) return game to emptyList()
    // The month's training points, for the debit's month and whatever its amount (§A.11).
    val paid = game.award(XPEvent.MONTHLY_DCA, now ?: on).earnTraining(Training.key(Training.Source.DCA, YearMonth.of(on).key), Training.Source.DCA.points).first
    return paid to listOf(XPEvent.MONTHLY_DCA)
}

/**
 * 把一個漏掉的月份標記為回補（企劃 2，規則見 `DCAStreak`）：那個月必須已經完全過去、而且遊戲層沒有它自己的定投紀錄。只記在
 * `dcaBackfills`，不給經驗；回傳有沒有真的新增，重複標記或不符合條件時為 false。
 */
fun GameState.markBackfill(month: YearMonth, now: Instant): Pair<GameState, Boolean> {
    if (month >= YearMonth.of(now) || month in dcaMonths || month in dcaBackfills) return this to false
    return copy(dcaBackfills = dcaBackfills + month) to true
}

/** Adds a DCA month without any reward and keeps `longestStreak` up to date; false when it was already there. */
fun GameState.insertMonth(month: YearMonth): Pair<GameState, Boolean> {
    if (month in dcaMonths) return this to false
    val months = dcaMonths + month
    // The run that contains this month (a backfilled month can join two runs).
    var run = 1
    var m = month.previous()
    while (m in months) { run += 1; m = m.previous() }
    m = month.next()
    while (m in months) { run += 1; m = m.next() }
    return copy(dcaMonths = months, longestStreak = maxOf(longestStreak, run)) to true
}

/**
 * One coin per XP point; coins only accumulate for now. The one place experience is added: the points also
 * go into `xpByMonth` under the Taipei month of `at`, the moment they were earned.
 */
fun GameState.award(event: XPEvent, at: Instant = Instant.now()): GameState {
    val gain = GameRules.xp[event] ?: 0
    var byMonth = xpByMonth
    if (gain > 0) {
        val key = YearMonth.of(at).key
        byMonth = byMonth + (key to (byMonth[key] ?: 0) + gain)
    }
    return copy(xp = xp + gain, coins = coins + gain, xpByMonth = byMonth, lastAward = event).count(event.counterKey)
}

/**
 * The level to celebrate with LEVEL×UP, or null: the current level once experience has crossed a whole level
 * above the last one celebrated. Several levels crossed at once are celebrated together, as the highest.
 */
val GameState.levelUpDue: Int? get() {
    val level = GameRules.level(xp)
    return if (level > celebratedLevel) level else null
}

/**
 * Coins earned since the last LEVEL×UP was accepted. A damaged save whose numbers are too far apart to subtract reads
 * as the most there can be (or none), rather than overflowing.
 */
val GameState.coinsSinceCelebration: Int get() {
    val difference = coins.toLong() - celebratedCoins.toLong()
    if (difference > Int.MAX_VALUE) return Int.MAX_VALUE
    return maxOf(0L, difference).toInt()
}

/**
 * Records that LEVEL×UP for `level` was accepted (the level never goes back down), with the coins and
 * achievements it showed.
 */
fun GameState.celebrate(level: Int): GameState =
    copy(celebratedLevel = maxOf(celebratedLevel, level), celebratedCoins = coins, celebratedAchievements = unlocked.keys.toSet())
