package com.sonia.etftogo.core.game

import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.Strategy
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.CoreJson
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The dex card's three stages (使用者 2026-12-09): shadow once collected, lit once held, foil once held 90 days. */
class DexStageTests {
    private val now = Instant.parse("2026-12-09T04:00:00Z")
    private fun holding(symbol: String, bought: Instant? = null) =
        Holding(symbol = symbol, name = "測試", shares = 100.0, unitCost = 10.0, broker = "", strategy = Strategy.SAVING, purchaseDate = bought)
    private fun daysAgo(days: Long): Instant = now.atZone(GameRules.taipei).minusDays(days).toInstant()

    @Test fun notInTheBookHasNoStage() {
        val p = Portfolio(holdings = listOf(holding("0050", bought = daysAgo(200))))
        assertNull(DexStage.stage("0050", emptyMap(), p, now), "Held but never opened: not in the book yet")
    }

    @Test fun collectedButNeverHeldIsAShadow() {
        assertEquals(DexCardStage.SHADOW, DexStage.stage("0050", mapOf("0050" to now), Portfolio(), now))
    }

    @Test fun heldIsLitAndHeldNinetyDaysIsFoil() {
        var p = Portfolio(holdings = listOf(holding("0050", bought = daysAgo(89))))
        assertEquals(DexCardStage.LIT, DexStage.stage("0050", mapOf("0050" to now), p, now))
        p = p.copy(holdings = listOf(holding("0050", bought = daysAgo(90))))
        assertEquals(DexCardStage.FOIL, DexStage.stage("0050", mapOf("0050" to now), p, now))
        p = p.copy(holdings = listOf(holding("0050")))
        assertEquals(DexCardStage.LIT, DexStage.stage("0050", mapOf("0050" to now), p, now), "No date known: lit, not foil")
    }

    @Test fun theEarliestLotCountsAndAnUndatedHoldingFallsBackToTheFirstBuy() {
        var p = Portfolio(holdings = listOf(holding("0050", bought = daysAgo(10)), holding("0050", bought = daysAgo(120))))
        assertEquals(DexCardStage.FOIL, DexStage.stage("0050", mapOf("0050" to now), p, now))
        p = p.copy(holdings = listOf(holding("0050")), trades = listOf(Trade.of(TradeAction.BUY, holding("0050"), daysAgo(100))))
        assertEquals(DexCardStage.FOIL, DexStage.stage("0050", mapOf("0050" to now), p, now))
    }

    @Test fun sellingNeverDarkensALitCardButEndsTheFoil() {
        val p = Portfolio(trades = listOf(Trade.of(TradeAction.BUY, holding("0050"), daysAgo(200)),
            Trade.of(TradeAction.SELL, holding("0050"), daysAgo(5))))
        assertEquals(DexCardStage.LIT, DexStage.stage("0050", mapOf("0050" to now), p, now))
    }

    @Test fun onlyAStageNotShownYetIsRevealed() {
        assertNull(DexStage.pendingReveal("0050", null, emptyMap()))
        assertNull(DexStage.pendingReveal("0050", DexCardStage.SHADOW, emptyMap()), "Collected before stages: its shadow counts as shown")
        assertEquals(DexCardStage.LIT, DexStage.pendingReveal("0050", DexCardStage.LIT, emptyMap()))
        assertEquals(DexCardStage.FOIL, DexStage.pendingReveal("0050", DexCardStage.FOIL, mapOf("0050" to 2)))
        assertNull(DexStage.pendingReveal("0050", DexCardStage.LIT, mapOf("0050" to 3)), "Never goes back down")
    }

    @Test fun shownStagesSurviveASaveAndAnOldSaveReadsAsNone() {
        val g = GameState(dexShown = mapOf("0050" to 2))
        val data = CoreJson.json.encodeToString(GameState.serializer(), g)
        assertEquals(mapOf("0050" to 2), CoreJson.decode(GameState.serializer(), data).dexShown)
        assertEquals(emptyMap(), CoreJson.decode(GameState.serializer(), "{}").dexShown)
    }
}
