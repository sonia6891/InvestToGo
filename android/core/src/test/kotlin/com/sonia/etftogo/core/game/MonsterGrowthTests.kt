package com.sonia.etftogo.core.game

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MonsterGrowthTests {
    private fun summary(shares: Double = 0.0, value: Double = 0.0, dividends: Double = 0.0) =
        MonsterHoldingSummary(shares = shares, marketValue = value, totalDividendsReceived = dividends)
    private fun assertNear(expected: Double, actual: Double) = assertTrue(abs(expected - actual) <= 1e-9, "expected $expected, got $actual")

    // Stage boundaries

    @Test fun nothingHeldIsUnheld() {
        assertEquals(MonsterStage.UNHELD, MonsterGrowth.stage(summary()))
        val p = MonsterGrowth.progress(summary())
        assertEquals(MonsterStage.UNHELD, p.stage)
        assertEquals(MonsterStage.SEEDLING, p.next)
        assertEquals(0.0, p.fraction)
        assertEquals(1.0, p.sharesShortfall)
    }

    @Test fun soldOutIsUnheldEvenWithDividends() {
        // 賣光了就沉睡：領息是過去的成就，不留住已經不在口袋裡的怪獸。
        assertEquals(MonsterStage.UNHELD, MonsterGrowth.stage(summary(shares = 0.0, value = 0.0, dividends = 50_000.0)))
    }

    @Test fun firstShareWakesSeedling() {
        assertEquals(MonsterStage.SEEDLING, MonsterGrowth.stage(summary(shares = 1.0)))
        assertEquals(MonsterStage.SEEDLING, MonsterGrowth.stage(summary(shares = 0.4)))
    }

    @Test fun oneLotIsGrowing() {
        assertEquals(MonsterStage.SEEDLING, MonsterGrowth.stage(summary(shares = 999.0)))
        assertEquals(MonsterStage.GROWING, MonsterGrowth.stage(summary(shares = 1_000.0)))
    }

    @Test fun valuePathToGrowing() {
        assertEquals(MonsterStage.SEEDLING, MonsterGrowth.stage(summary(shares = 10.0, value = 49_999.0)))
        assertEquals(MonsterStage.GROWING, MonsterGrowth.stage(summary(shares = 10.0, value = 50_000.0)))
    }

    @Test fun matureByValue() {
        assertEquals(MonsterStage.GROWING, MonsterGrowth.stage(summary(shares = 100.0, value = 199_999.0)))
        assertEquals(MonsterStage.MATURE, MonsterGrowth.stage(summary(shares = 100.0, value = 200_000.0)))
    }

    @Test fun matureByDividendsOnlyNoMarketValue() {
        // 沒有報價、市值為 0 時，領息路線獨立成立。
        assertEquals(MonsterStage.SEEDLING, MonsterGrowth.stage(summary(shares = 100.0, value = 0.0, dividends = 9_999.0)))
        assertEquals(MonsterStage.MATURE, MonsterGrowth.stage(summary(shares = 100.0, value = 0.0, dividends = 10_000.0)))
    }

    @Test fun ultimateByValueOrDividends() {
        assertEquals(MonsterStage.MATURE, MonsterGrowth.stage(summary(shares = 100.0, value = 499_999.0, dividends = 29_999.0)))
        assertEquals(MonsterStage.ULTIMATE, MonsterGrowth.stage(summary(shares = 100.0, value = 500_000.0)))
        assertEquals(MonsterStage.ULTIMATE, MonsterGrowth.stage(summary(shares = 100.0, value = 0.0, dividends = 30_000.0)))
    }

    @Test fun dirtyInputsCountAsZero() {
        assertEquals(MonsterStage.UNHELD, MonsterGrowth.stage(summary(shares = Double.NaN, value = -5.0, dividends = Double.POSITIVE_INFINITY)))
        assertEquals(MonsterStage.UNHELD, MonsterGrowth.stage(summary(shares = -100.0, value = 900_000.0)))
    }

    // Progress

    @Test fun progressToGrowingUsesCloserPath() {
        val p = MonsterGrowth.progress(summary(shares = 400.0, value = 20_000.0))
        assertEquals(MonsterStage.SEEDLING, p.stage)
        assertEquals(MonsterStage.GROWING, p.next)
        assertEquals(600.0, p.sharesShortfall)
        assertEquals(30_000.0, p.valueShortfall)
        assertNear(0.4, p.fraction)
        // 市值跑得比股數快時，比例跟市值走。
        val q = MonsterGrowth.progress(summary(shares = 100.0, value = 40_000.0))
        assertNear(0.8, q.fraction)
    }

    @Test fun progressToMatureShortfalls() {
        val p = MonsterGrowth.progress(summary(shares = 2_000.0, value = 150_000.0, dividends = 4_000.0))
        assertEquals(MonsterStage.GROWING, p.stage)
        assertEquals(MonsterStage.MATURE, p.next)
        assertEquals(50_000.0, p.valueShortfall)
        assertEquals(6_000.0, p.dividendsShortfall)
        assertNear(0.75, p.fraction)
    }

    @Test fun progressToUltimateShortfalls() {
        val p = MonsterGrowth.progress(summary(shares = 2_000.0, value = 250_000.0, dividends = 15_000.0))
        assertEquals(MonsterStage.MATURE, p.stage)
        assertEquals(MonsterStage.ULTIMATE, p.next)
        assertEquals(250_000.0, p.valueShortfall)
        assertEquals(15_000.0, p.dividendsShortfall)
        assertNear(0.5, p.fraction)
    }

    @Test fun ultimateProgressIsComplete() {
        val p = MonsterGrowth.progress(summary(shares = 2_000.0, value = 600_000.0))
        assertEquals(MonsterStage.ULTIMATE, p.stage)
        assertNull(p.next)
        assertEquals(1.0, p.fraction)
        assertEquals(0.0, p.valueShortfall)
        assertEquals(0.0, p.sharesShortfall)
        assertEquals(0.0, p.dividendsShortfall)
    }

    // Stage itself

    @Test fun stageOrderAndLabels() {
        assertTrue(MonsterStage.UNHELD < MonsterStage.SEEDLING)
        assertTrue(MonsterStage.SEEDLING < MonsterStage.GROWING)
        assertTrue(MonsterStage.GROWING < MonsterStage.MATURE)
        assertTrue(MonsterStage.MATURE < MonsterStage.ULTIMATE)
        assertEquals(listOf("未持有", "幼苗", "成長", "成熟", "完全體"), MonsterStage.entries.map { it.label })
        assertEquals(MonsterStage.GROWING, MonsterStage.SEEDLING.next)
        assertNull(MonsterStage.ULTIMATE.next)
    }
}
