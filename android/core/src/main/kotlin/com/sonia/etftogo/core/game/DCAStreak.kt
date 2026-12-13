package com.sonia.etftogo.core.game

import java.time.Instant

/**
 * 定期定額連勝與回補（企劃 2：堅持機制）。只做計算、不碰資料：輸入是「有買入紀錄的月份」與「已標記回補的月份」，月份一律台北
 * 時間曆月（`YearMonth`）。規則與 iPhone 的 `DCAStreak` 一字不差：
 *
 * - 一個月有買入紀錄，或被標記回補，就算「有投入」（covered）。
 * - 目前連勝：連續有投入的月份，數到本月；本月還沒投入不算中斷，改數到上個月為止的那一段。
 * - 回補只影響連勝的顯示，而且連勝會如實標示含幾次回補。
 * - 一個回補月份要成立，之後必須真的有一筆買入紀錄；本月不能回補；未來的買入紀錄不算數。
 * - 回補候選：目前連勝段起點的上一個月，它之前還有更早的投入、之後有真實買入。連勝已結束（0）時不提示。
 */
object DCAStreak {
    data class Report(
        /** 有沒有任何真實買入紀錄。false 時 UI 顯示空狀態，不顯示連勝與回補提示。 */
        val hasHistory: Boolean,
        /** 目前連勝月數，含回補。 */
        val currentStreak: Int,
        /** 目前連勝段裡，有幾個月是靠回補補上的。 */
        val currentStreakBackfills: Int,
        /** 最長連勝月數，含回補。 */
        val longestStreak: Int,
        /** 本月有沒有買入紀錄。 */
        val investedThisMonth: Boolean,
        /** 有投入的月份（買入 ∪ 成立的回補），給 UI 畫月份格用。 */
        val coveredMonths: Set<YearMonth>,
        /** 成立的回補月份（`coveredMonths` 的子集），給 UI 標示用。 */
        val backfilledMonths: Set<YearMonth>,
        /** 現在可以回補的那一個月；不符合條件時為 null，UI 不顯示提示卡。 */
        val backfillCandidate: YearMonth?,
    )

    fun report(buyMonths: Set<YearMonth>, backfilledMonths: Set<YearMonth>, now: Instant): Report {
        val thisMonth = YearMonth.of(now)
        // 未來的買入紀錄不算數：可能只是日期打錯，先不讓它拉高連勝。
        val bought = buyMonths.filter { it <= thisMonth }.toSet()
        // 回補要成立：月份已完全過去，而且之後真的有一筆買入可以認給它。
        val backfilled = backfilledMonths.filter { month -> month < thisMonth && bought.any { it > month } }.toSet()
        val covered = bought + backfilled
        if (bought.isEmpty()) return Report(false, 0, 0, 0, false, emptySet(), emptySet(), null)
        // 目前連勝段：本月有投入就從本月往回數；本月還沒投入，就從上個月往回數（本月不算中斷）。
        var current = 0
        var currentBackfills = 0
        var runStart: YearMonth? = null
        var cursor = if (thisMonth in covered) thisMonth else thisMonth.previous()
        while (cursor in covered) {
            current += 1
            if (cursor in backfilled) currentBackfills += 1
            runStart = cursor
            cursor = cursor.previous()
        }
        // 最長連勝：把有投入的月份從頭數一次。
        var longest = 0
        var run = 0
        var month = covered.minOrNull() ?: thisMonth
        while (month <= thisMonth) {
            if (month in covered) { run += 1; longest = maxOf(longest, run) } else run = 0
            month = month.next()
        }
        // 回補候選：目前連勝段起點的上一個月，它之前還有更早的投入、之後有真實買入。
        var candidate: YearMonth? = null
        runStart?.let { start ->
            val gap = start.previous()
            if (covered.any { it < gap } && bought.any { it > gap }) candidate = gap
        }
        return Report(true, current, currentBackfills, longest, thisMonth in bought, covered, backfilled, candidate)
    }
}
