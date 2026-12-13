package com.sonia.etftogo.ui.battle

import com.sonia.etftogo.LaunchArgs
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.barTitle
import com.sonia.etftogo.nav.title
import kotlin.test.Test
import kotlin.test.assertEquals

/** 對戰首頁「訓練卡片」打開的挑卡頁（iPhone ShellHelpersTests 的 trainingPicker 部分，使用者 2026-12-13）。 */
class TrainingPickerTest {
    @Test fun theTestOnlyStackOpensThePickerAboveTheBattlePage() {
        assertEquals(listOf(AppRoute.BattleHome, AppRoute.TrainingPicker),
            LaunchArgs(listOf("--ui-testing", "--open", "trainingPicker")).openStack())
        assertEquals(emptyList(), LaunchArgs(listOf("--open", "trainingPicker")).openStack(), "Test-only stacks need --ui-testing")
        assertEquals("訓練", AppRoute.TrainingPicker.barTitle)
        assertEquals("訓練", AppRoute.TrainingPicker.title)
    }

    /** 一排三張；大字級時一排兩張。 */
    @Test fun threeCardsARowTwoAtLargeTextSizes() {
        assertEquals(3, TrainingPicker.columns(1f))
        assertEquals(3, TrainingPicker.columns(1.3f))
        assertEquals(2, TrainingPicker.columns(TrainingPicker.LARGE_TEXT_SCALE))
        assertEquals(2, TrainingPicker.columns(2f))
    }
}
