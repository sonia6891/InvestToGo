package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.Upcoming
import java.time.Instant

// Goals are counts, never money (spec 6.5: no "存到 50 萬"). Source for all: spec 6.5 / 2026-11-11 doc section 8.
/** Consecutive months with a paid dividend. */
const val dividendStreakGoal = 6
/** A holding kept this many days counts as an anniversary. */
const val anniversaryDays = 365L
const val holdingAnniversaryGoal = 1
/** Months with a recorded DCA. */
const val dcaPunchCardGoal = 12
/** Held a year with no sells in that year. */
const val steadyYearGoal = 1
/** Reconciliations completed. */
const val reconcileMasterGoal = 5
/** Fee comparisons made. */
const val feeSaverGoal = 3
/** Checkups finished. */
const val checkupDoneGoal = 1
/** Dex cards collected. */
const val dexCollectorGoal = 10
/** Ex-dividend season theme unlocked. */
const val exDividendSkinGoal = 1
/** Year reports opened. */
const val yearReportGoal = 1
/** Number of paid dividend records (a count, not an amount). */
const val dividendMilestoneGoal = 12

/**
 * One wall entry. `comingSoon`: the feature that would count toward it is not in the app yet, so the wall shows
 * 「即將推出」 and it never unlocks (ruling R31). `progress` is the current value toward the goal, evaluated at `now`.
 * `goal` is the goal as it stands without a player; a series' real goal moves with the catalogue: read `goal(game)`.
 */
class Achievement(
    val id: String,
    val title: String,
    val goal: Int,
    val comingSoon: Boolean = false,
    /** How to earn it, in one short line for the wall's detail sheet. */
    val detail: String = "",
    private val moving: ((GameState) -> Int)? = null,
    val progress: (GameState, Portfolio, Instant) -> Int,
) {
    /** The same achievement with a goal read from the state. */
    fun movingGoal(compute: (GameState) -> Int): Achievement = Achievement(id, title, goal, comingSoon, detail, compute, progress)

    /** The goal for `game`: what unlocking and the wall's 「x / goal」 use. */
    fun goal(game: GameState): Int = moving?.invoke(game) ?: goal
}

object Achievements {
    /** The id of 除息季限定外觀主題, spelled once for skins.json and the code. */
    const val exDividendSkinID = "exDividendSkin"

    /** Longest run of consecutive months that have at least one paid dividend. */
    fun longestDividendRun(p: Portfolio): Int {
        val months = p.dividends.filter { it.status == DividendStatus.PAID }.map { YearMonth.of(it.date) }.toSet()
        var best = 0
        for (m in months) {
            if (m.previous() in months) continue
            var n = 0
            var x = m
            while (x in months) { n += 1; x = x.next() }
            best = maxOf(best, n)
        }
        return best
    }

    private fun cutoff(now: Instant): Instant = now.atZone(GameRules.taipei).minusDays(anniversaryDays).toInstant()

    fun hasAnniversary(p: Portfolio, now: Instant): Boolean {
        val c = cutoff(now)
        return p.holdings.any { h -> h.purchaseDate?.let { it <= c } ?: false }
    }

    fun steady(p: Portfolio, now: Instant): Boolean {
        val c = cutoff(now)
        return hasAnniversary(p, now) && (p.trades ?: emptyList()).none { it.action == TradeAction.SELL && it.date > c }
    }

    private val base: List<Achievement> = listOf(
        Achievement("dividendStreak", "連續領息", dividendStreakGoal,
            detail = "連續 $dividendStreakGoal 個月，每個月都有一筆已入帳的配息。") { _, p, _ -> longestDividendRun(p) },
        Achievement("holdingAnniversary", "持有週年紀念", holdingAnniversaryGoal,
            detail = "任一檔持有滿 $anniversaryDays 天。") { _, p, now -> if (hasAnniversary(p, now)) 1 else 0 },
        Achievement("dcaPunchCard", "定期定額打卡", dcaPunchCardGoal,
            detail = "累計 $dcaPunchCardGoal 個月記到定期定額。") { g, _, _ -> g.dcaMonths.size },
        Achievement("steadyYear", "一年不亂動", steadyYearGoal,
            detail = "持有一檔滿 $anniversaryDays 天，而且這一年沒有賣出。") { _, p, now -> if (steady(p, now)) 1 else 0 },
        Achievement("reconcileMaster", "對帳達人", reconcileMasterGoal,
            detail = "匯入券商對帳單完成對帳，累計 $reconcileMasterGoal 個月。") { g, _, _ -> g.counter(CounterKey.RECONCILED) },
        Achievement("feeSaver", "省費達人", feeSaverGoal,
            detail = "用「費用比較」比較至少兩檔，累計 $feeSaverGoal 天。") { g, _, _ -> g.counter(CounterKey.FEE_COMPARED) },
        Achievement("checkupDone", "體檢完成", checkupDoneGoal,
            detail = "用「組合體檢」完成一次體檢（會員＋AI）。") { g, _, _ -> g.counter(CounterKey.CHECKUP) },
        Achievement("dexCollector", "ETF 圖鑑", dexCollectorGoal,
            detail = "在圖鑑收集 $dexCollectorGoal 張卡。") { g, _, _ -> g.collected.size },
        Achievement("exDividendSkin", "除息季限定外觀主題", exDividendSkinGoal,
            detail = "記一筆 7–9 月發放的配息。") { g, _, _ -> g.counter(CounterKey.EX_DIVIDEND_SEASON) },
        // 年報 is in the app (怪獸月報's 年報 tab): opening a finished year's report counts (`recordYearReport`).
        Achievement("yearReport", "怪獸年報", yearReportGoal,
            detail = "打開一份已經過完那一年的怪獸年報。") { g, _, _ -> g.counter(CounterKey.YEAR_REPORT) },
        Achievement("dividendMilestone", "累計領息里程碑", dividendMilestoneGoal,
            detail = "累計記到 $dividendMilestoneGoal 筆已入帳的配息。") { _, p, _ -> p.dividends.count { it.status == DividendStatus.PAID } },
    )

    /** 「對戰」 (contract §A.16). Counted from battles recorded on this phone; coins and training are paid by `recordBattle`. */
    private val battle: List<Achievement> = listOf(
        Achievement("battleFirst", "第一場對戰", 1, detail = "打完第一場對戰。") { g, _, _ -> g.counter(CounterKey.BATTLE_PLAYED) },
        Achievement("battleFirstWin", "第一次獲勝", 1, detail = "贏得第一場對戰。") { g, _, _ -> g.counter(CounterKey.BATTLE_WON) },
        Achievement("battleAllSeries", "四個系列都贏過", 4,
            detail = "牌組裡同一系列有 3 張以上並且獲勝，四個系列各一次。") { g, _, _ ->
            g.battleWonSeries.count { DexSeries.fromKey(it) != null }
        },
        Achievement("battleWins10", "贏 10 場", 10, detail = "累計贏 10 場對戰。") { g, _, _ -> g.counter(CounterKey.BATTLE_WON) },
    )

    /** The 「對戰」 group's ids, for the wall's grouping. */
    val battleIDs: List<String> get() = battle.map { it.id }

    /** 收齊一個系列 (spec 6.4): its id. */
    fun seriesId(s: DexSeries): String = when (s) {
        DexSeries.MARKET_CAP -> "dexSeriesMarketCap"
        DexSeries.HIGH_DIVIDEND -> "dexSeriesHighDividend"
        DexSeries.BOND -> "dexSeriesBond"
        DexSeries.THEME -> "dexSeriesTheme"
    }

    /**
     * 收齊一個系列: every card the series holds for this player (`GameState.seriesMembers`). `goal` is the bundled
     * catalogue's count; the moving goal is the one that unlocks. Without the catalogue it never unlocks.
     */
    private fun seriesComplete(s: DexSeries): Achievement {
        val total = DexSeries.bundledCodes[s]?.size ?: 0
        return Achievement(seriesId(s), "${s.rawValue}系列收齊", maxOf(total, 1), comingSoon = total == 0,
            detail = "收集${s.rawValue}系列的每一張卡。") { g, _, _ -> g.seriesCollected(s) }
            .movingGoal { g -> maxOf(g.seriesMembers(s).size, 1) }
    }

    val all: List<Achievement> by lazy { base + DexSeries.entries.map(::seriesComplete) + battle }

    /**
     * The achievements on the wall and in its count. One whose feature is not in the app yet (`comingSoon`) can
     * never be reached, so it is left off while `Upcoming.visible` is false.
     */
    fun shown(upcoming: Boolean = Upcoming.visible): List<Achievement> = if (upcoming) all else all.filter { !it.comingSoon }
}

/** Achievements unlocked since the last LEVEL×UP was accepted, in catalog order. */
val GameState.achievementsSinceCelebration: List<String>
    get() = Achievements.all.map { it.id }.filter { it in unlocked && it !in celebratedAchievements }

/** Unlocks every achievement whose goal is met and returns the newly unlocked ids (catalog order). */
fun GameState.refreshAchievements(p: Portfolio, now: Instant): Pair<GameState, List<String>> {
    var game = this
    val fresh = mutableListOf<String>()
    for (a in Achievements.all) {
        // Each check sees the unlocks made earlier in this pass, as Swift's mutating loop does.
        if (a.comingSoon || a.id in game.unlocked || a.progress(game, p, now) < a.goal(game)) continue
        game = game.copy(unlocked = game.unlocked + (a.id to now))
        fresh += a.id
    }
    return game to fresh
}

/**
 * A member opened the 年報 of `year`, a year already over: counts toward 怪獸年報 once per year. True only the first
 * time for that year.
 */
fun GameState.recordYearReport(year: Int): Pair<GameState, Boolean> {
    val key = "yearReport|$year"
    if (key in rewardKeys) return this to false
    return copy(rewardKeys = rewardKeys + key).count(CounterKey.YEAR_REPORT) to true
}
