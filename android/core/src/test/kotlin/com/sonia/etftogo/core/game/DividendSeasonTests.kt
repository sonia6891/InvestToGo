package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Portfolio
import java.time.Instant
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 除息季: a dividend paid in July to September (Taipei time) counts once and unlocks 收成 for good.
 *
 * Swift's `testAchievementDecodesAndUnlocks` (the skins file's `achievement` unlock) belongs to Design/Skins, not
 * ported here.
 */
class DividendSeasonTests {
    /** 2026-11-21 12:00 Taipei. */
    private val now = Instant.parse("2026-11-21T04:00:00Z")

    private fun dividend(iso: String, status: DividendStatus = DividendStatus.PAID, id: UUID = UUID.randomUUID()) =
        Dividend(id = id, symbol = "0056", date = Instant.parse(iso), amount = 1000.0, status = status)

    private fun portfolio(dividends: List<Dividend>) = Portfolio(dividends = dividends)

    @Test fun paymentInSeasonUnlocks() {
        val (g, counted) = GameState().recordDividendSeason(portfolio(listOf(dividend("2026-08-15T02:00:00Z"))), now)
        assertTrue(counted)
        assertEquals(1, g.counter(CounterKey.EX_DIVIDEND_SEASON)); assertEquals(now, g.unlocked["exDividendSkin"])
    }

    @Test fun outsideSeasonDoesNot() {
        for (iso in listOf("2026-06-15T02:00:00Z", "2026-10-02T02:00:00Z", "2026-12-25T02:00:00Z")) {
            val (g, counted) = GameState().recordDividendSeason(portfolio(listOf(dividend(iso))), now)
            assertFalse(counted, iso)
            assertEquals(0, g.counter(CounterKey.EX_DIVIDEND_SEASON), iso); assertNull(g.unlocked["exDividendSkin"], iso)
        }
    }

    @Test fun seasonUsesTaipeiMonths() {
        assertTrue(GameState().recordDividendSeason(portfolio(listOf(dividend("2026-06-30T16:30:00Z"))), now).second, "7/1 00:30 in Taipei")
        assertFalse(GameState().recordDividendSeason(portfolio(listOf(dividend("2026-09-30T16:30:00Z"))), now).second, "10/1 00:30 in Taipei")
    }

    @Test fun anyYearAndAnyStatusCount() {
        assertTrue(GameState().recordDividendSeason(portfolio(listOf(dividend("2023-09-10T02:00:00Z", DividendStatus.PAID))), now).second)
        assertTrue(GameState().recordDividendSeason(portfolio(listOf(dividend("2027-07-20T02:00:00Z", DividendStatus.ESTIMATED))), now).second)
    }

    @Test fun onlyOnce() {
        val p = portfolio(listOf(dividend("2026-08-15T02:00:00Z")))
        val (first, counted) = GameState().recordDividendSeason(p, now)
        assertTrue(counted)
        val (g, again) = first.recordDividendSeason(p, now.plusSeconds(86_400))
        assertFalse(again)
        assertEquals(1, g.counter(CounterKey.EX_DIVIDEND_SEASON)); assertEquals(now, g.unlocked["exDividendSkin"])
    }

    @Test fun paysNoExperience() {
        val before = GameState()
        val (g, counted) = before.recordDividendSeason(portfolio(listOf(dividend("2026-08-15T02:00:00Z"))), now)
        assertTrue(counted)
        assertEquals(before.xp, g.xp); assertEquals(before.coins, g.coins); assertEquals(before.xpByMonth, g.xpByMonth)
    }

    @Test fun editedDateCounts() {
        val id = UUID.randomUUID()
        val (g, first) = GameState().recordDividendSeason(portfolio(listOf(dividend("2026-06-10T02:00:00Z", id = id))), now)
        assertFalse(first)
        assertTrue(g.recordDividendSeason(portfolio(listOf(dividend("2026-07-10T02:00:00Z", id = id))), now).second)
    }

    @Test fun migrateCountsOldRecords() {
        val g = GameState(migration = GameMigration.current) // already migrated before this version
            .migrate(portfolio(listOf(dividend("2025-08-05T02:00:00Z"))), now)
        assertNotNull(g.unlocked["exDividendSkin"])
    }

    @Test fun migrateTwiceIsStable() {
        val p = portfolio(listOf(dividend("2025-08-05T02:00:00Z")))
        val first = GameState().migrate(p, now)
        assertEquals(first, first.migrate(p, now.plusSeconds(86_400)))
    }
}
