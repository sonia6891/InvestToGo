package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.support.CoreJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DCAStreakTests {
    private fun date(y: Int, m: Int, d: Int) = taipei(y, m, d)
    private fun ym(y: Int, m: Int) = YearMonth(y, m)
    private fun months(vararg list: Pair<Int, Int>): Set<YearMonth> = list.map { ym(it.first, it.second) }.toSet()
    /** 2026 年 3 月中：1、2、3 月是今年的過去與本月。 */
    private val now = date(2026, 3, 15)

    @Test fun noHistoryShowsNothing() {
        val r = DCAStreak.report(emptySet(), emptySet(), now)
        assertFalse(r.hasHistory)
        assertEquals(0, r.currentStreak)
        assertEquals(0, r.longestStreak)
        assertFalse(r.investedThisMonth)
        assertNull(r.backfillCandidate)
        assertTrue(r.coveredMonths.isEmpty())
    }

    @Test fun singleBuyThisMonth() {
        val r = DCAStreak.report(months(2026 to 3), emptySet(), now)
        assertTrue(r.hasHistory)
        assertEquals(1, r.currentStreak)
        assertEquals(1, r.longestStreak)
        assertTrue(r.investedThisMonth)
        assertNull(r.backfillCandidate)
    }

    @Test fun consecutiveMonths() {
        val r = DCAStreak.report(months(2026 to 1, 2026 to 2, 2026 to 3), emptySet(), now)
        assertEquals(3, r.currentStreak)
        assertEquals(3, r.longestStreak)
        assertEquals(0, r.currentStreakBackfills)
    }

    @Test fun currentMonthPendingIsNotABreak() {
        // 本月還沒買不算中斷：連勝數到上個月為止的那一段。
        val r = DCAStreak.report(months(2026 to 1, 2026 to 2), emptySet(), now)
        assertEquals(2, r.currentStreak)
        assertFalse(r.investedThisMonth)
    }

    @Test fun gapBreaksStreakAndOffersThatMonthAsCandidate() {
        val r = DCAStreak.report(months(2026 to 1, 2026 to 3), emptySet(), now)
        assertEquals(1, r.currentStreak)
        assertEquals(1, r.longestStreak)
        assertEquals(ym(2026, 2), r.backfillCandidate)
    }

    @Test fun longestCanExceedCurrent() {
        val r = DCAStreak.report(months(2025 to 11, 2025 to 12, 2026 to 1, 2026 to 3), emptySet(), now)
        assertEquals(1, r.currentStreak)
        assertEquals(3, r.longestStreak)
    }

    @Test fun streakEndedTwoMonthsAgoIsZero() {
        val r = DCAStreak.report(months(2026 to 1), emptySet(), now)
        assertEquals(0, r.currentStreak)
        assertEquals(1, r.longestStreak)
        // 連勝已結束就不提示回補：先重新開始買，提示自然會回來。
        assertNull(r.backfillCandidate)
    }

    @Test fun futureBuysAreIgnored() {
        val r = DCAStreak.report(months(2026 to 7), emptySet(), now)
        assertFalse(r.hasHistory)
        assertTrue(r.coveredMonths.isEmpty())
    }

    // Backfill

    @Test fun backfillJoinsTwoRuns() {
        val r = DCAStreak.report(months(2025 to 12, 2026 to 1, 2026 to 3), months(2026 to 2), now)
        assertEquals(4, r.currentStreak)
        assertEquals(1, r.currentStreakBackfills)
        assertEquals(4, r.longestStreak)
        assertEquals(months(2026 to 2), r.backfilledMonths)
        // 補完之後，連勝段起點是 2025 年 12 月，它的上一個月之前沒有紀錄，不再提示。
        assertNull(r.backfillCandidate)
    }

    @Test fun backfillWithoutALaterBuyDoesNotCount() {
        // 2 月被標了回補，但之後沒有任何買入可以認給它：不成立。
        val r = DCAStreak.report(months(2026 to 1), months(2026 to 2), now)
        assertTrue(r.backfilledMonths.isEmpty())
        assertEquals(months(2026 to 1), r.coveredMonths)
        assertEquals(0, r.currentStreak)
    }

    @Test fun backfillOfCurrentMonthDoesNotCount() {
        // 本月還沒過完，不算漏，不能回補本月。
        val r = DCAStreak.report(months(2026 to 1, 2026 to 2), months(2026 to 3), now)
        assertTrue(r.backfilledMonths.isEmpty())
        assertEquals(2, r.currentStreak)
        assertFalse(r.investedThisMonth)
    }

    @Test fun noCandidateWhenRunReachesTheFirstRecord() {
        // 連勝段一路接到最早的紀錄：它之前沒有更早的投入，沒東西可以接回去。
        val r = DCAStreak.report(months(2026 to 2, 2026 to 3), emptySet(), now)
        assertEquals(2, r.currentStreak)
        assertNull(r.backfillCandidate)
    }

    @Test fun candidateAlsoOfferedWhileCurrentMonthPending() {
        // 本月還沒買，但連勝段（到上個月）之前有缺口，一樣提示那個缺口。
        val r = DCAStreak.report(months(2025 to 12, 2026 to 2), emptySet(), now)
        assertEquals(1, r.currentStreak)
        assertEquals(ym(2026, 1), r.backfillCandidate)
    }

    // GameState.markBackfill

    @Test fun markBackfillRules() {
        var game = GameState().recordDCA(date(2026, 1, 5)).first
        // 該月本來就有定投紀錄，不用補。
        assertFalse(game.markBackfill(ym(2026, 1), now).second)
        // 本月與未來月份不能補。
        assertFalse(game.markBackfill(ym(2026, 3), now).second)
        assertFalse(game.markBackfill(ym(2026, 5), now).second)
        // 漏掉的上個月可以補，而且只記一次。
        val (marked, ok) = game.markBackfill(ym(2026, 2), now); game = marked
        assertTrue(ok)
        val (again, okAgain) = game.markBackfill(ym(2026, 2), now); game = again
        assertFalse(okAgain)
        assertEquals(months(2026 to 2), game.dcaBackfills)
        // 回補不給經驗，也不進定投月份。
        assertEquals(GameRules.xp[XPEvent.MONTHLY_DCA] ?: 0, game.xp)
        assertEquals(months(2026 to 1), game.dcaMonths)
    }

    @Test fun oldSaveWithoutBackfillsDecodes() {
        val game = CoreJson.json.decodeFromString(GameState.serializer(), """{"xp":120}""")
        assertTrue(game.dcaBackfills.isEmpty())
    }
}
