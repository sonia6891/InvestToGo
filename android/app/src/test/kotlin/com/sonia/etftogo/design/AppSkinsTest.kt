package com.sonia.etftogo.design

import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.ThemeUnlock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppSkinsTest {
    @Test
    fun allFiveSkinsReadFromTheSharedFile() {
        assertEquals(listOf("blackgold", "voxel", "stitch", "sketch", "harvest"), AppSkins.all.map { it.id })
        assertEquals(AppSkins.all.map { it.id }.toSet(), AppSkins.carouselOrder.toSet())
        assertEquals(com.sonia.etftogo.core.design.SkinUnlock.Achievement("exDividendSkin"), AppSkins.named("harvest").unlock)
        assertEquals("stalks", AppSkins.named("harvest").decor)
    }

    @Test
    fun unknownIdsFallBackToBlackGold() = assertEquals("blackgold", AppSkins.named("retired").id)

    @Test
    fun unlockRulesFollowTheIPhone() {
        val voxel = AppSkins.named("voxel"); val stitch = AppSkins.named("stitch"); val harvest = AppSkins.named("harvest")
        assertFalse(AppSkins.isUnlocked(voxel, level = 9, member = false, achievements = emptySet()))
        assertTrue(AppSkins.isUnlocked(voxel, level = 10, member = false, achievements = emptySet()))
        assertFalse(AppSkins.isUnlocked(stitch, level = 99, member = false, achievements = emptySet()))
        assertTrue(AppSkins.isUnlocked(stitch, level = 1, member = true, achievements = emptySet()))
        assertTrue(AppSkins.isUnlocked(harvest, level = 1, member = false, achievements = setOf("exDividendSkin")))
        assertTrue(AppSkins.isUnlocked(AppSkins.default, level = 1, member = false, achievements = emptySet()))
    }

    @Test
    fun darkSkinsHaveLightText() {
        assertTrue(AppSkins.named("blackgold").lightText)
        assertFalse(AppSkins.named("sketch").lightText)
    }
}
