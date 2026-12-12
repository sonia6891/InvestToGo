package com.sonia.etftogo.ui.skins

import com.sonia.etftogo.core.design.SkinUnlock
import com.sonia.etftogo.ui.design.AppSkins
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 外觀主題's statuses, tags and buttons as on the iPhone (`SkinStatus`, `SkinsView.applyButton`). */
class SkinStatusTest {
    private val blackgold = AppSkins.named("blackgold")
    private val level = AppSkins.all.first { it.unlock is SkinUnlock.Level }
    private val needed = (level.unlock as SkinUnlock.Level).level
    private val harvest = AppSkins.named("harvest")

    @Test fun statuses() {
        assertEquals(SkinStatus.Wearing, SkinStatus.of(blackgold, "blackgold", 1, false, emptySet()))
        assertEquals(SkinStatus.Unlocked, SkinStatus.of(blackgold, level.id, 1, false, emptySet()))
        assertEquals(SkinStatus.NeedsLevel(needed), SkinStatus.of(level, "blackgold", needed - 1, false, emptySet()))
        assertEquals(SkinStatus.Unlocked, SkinStatus.of(level, "blackgold", needed, false, emptySet()))
        assertEquals(SkinStatus.Unlocked, SkinStatus.of(level, "blackgold", 1, true, emptySet()), "members wear every skin")
        assertEquals(SkinStatus.NeedsAchievement, SkinStatus.of(harvest, "blackgold", 99, false, emptySet()))
        val id = (harvest.unlock as SkinUnlock.Achievement).id
        assertEquals(SkinStatus.Unlocked, SkinStatus.of(harvest, "blackgold", 1, false, setOf(id)))
        AppSkins.all.filter { it.unlock == SkinUnlock.Member }.forEach { assertEquals(SkinStatus.NeedsMember, SkinStatus.of(it, "blackgold", 99, false, emptySet())) }
    }

    @Test fun tagsCaptionsAndButtons() {
        assertEquals("預設外觀主題 · 使用中", SkinStatus.Wearing.tag(blackgold, 3, false))
        assertEquals("使用中", SkinStatus.Wearing.tag(level, 3, false))
        assertEquals("預設外觀主題 · 已解鎖", SkinStatus.Unlocked.tag(blackgold, 3, false))
        assertEquals("LV.$needed 已解鎖 · 你是 LV.${needed + 2}", SkinStatus.Unlocked.tag(level, needed + 2, false))
        assertEquals("會員 · 已解鎖", SkinStatus.Unlocked.tag(level, 1, true))
        assertEquals("LV.$needed 解鎖 · 你是 LV.1", SkinStatus.NeedsLevel(needed).tag(level, 1, false))
        assertEquals("除息季成就 · 已解鎖", SkinStatus.Unlocked.tag(harvest, 1, false, setOf((harvest.unlock as SkinUnlock.Achievement).id)))
        assertEquals("會員 · 已解鎖", SkinStatus.Unlocked.tag(harvest, 1, true))
        assertEquals("會員專屬", SkinStatus.NeedsMember.tag(level, 1, false))
        assertEquals("7–9 月記一筆配息解鎖", SkinStatus.NeedsAchievement.tag(harvest, 1, false))
        assertEquals(listOf("使用中", "已解鎖", "LV.5", "會員", "除息季"),
            listOf(SkinStatus.Wearing, SkinStatus.Unlocked, SkinStatus.NeedsLevel(5), SkinStatus.NeedsMember, SkinStatus.NeedsAchievement).map { it.caption })
        assertEquals(listOf("← 滑動試穿 →", "換上這套", "去升級", "看會員", "看成就"),
            listOf(SkinStatus.Wearing, SkinStatus.Unlocked, SkinStatus.NeedsLevel(5), SkinStatus.NeedsMember, SkinStatus.NeedsAchievement).map { it.button })
    }

    @Test fun everySkinHasASentenceAndTheCarouselHasThemAll() {
        assertEquals(listOf("voxel", "blackgold", "stitch", "sketch", "harvest"), AppSkins.carouselOrder)
        AppSkins.carouselOrder.forEach { assertTrue(SkinStatus.pitch(it).endsWith("。"), it) }
        assertEquals("啞光黑黏土配漆金，金幣掉進寶箱。", SkinStatus.pitch("blackgold"))
    }
}
