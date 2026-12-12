package com.sonia.etftogo.ui.tools

import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.nav.AppRoute
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 工具箱 as on the iPhone (`ToolsView`): the tiles, the six groups, the crowns, and each tool in one place only. */
class ToolsModelTest {
    @Test fun tilesInIPhoneOrderWithMemberLast() {
        assertEquals(listOf("tool-dca", "tool-fees", "tool-broker", "tool-reminders", "tool-goal", "tool-coin-shop", "tool-member"), ToolsModel.tiles.map { it.id })
        assertEquals(AppRoute.Member, ToolsModel.tiles.last().route)
        assertEquals("五套世界任你換", ToolsModel.themePhrase(5))
        assertEquals("12套世界任你換", ToolsModel.themePhrase(12))
    }

    @Test fun groupsAndCrowns() {
        assertEquals(listOf("試算", "研究比較", "紀錄與通知", "會員工具", "資料與備份"), ToolsModel.visibleGroups(false).map { it.title })
        assertEquals(listOf("試算", "研究比較", "紀錄與通知", "會員工具", "AI 助手", "資料與備份"), ToolsModel.visibleGroups(true).map { it.title },
            "AI 助手 comes after 會員工具, only when it leads somewhere")
        val links = ToolsModel.visibleGroups(true).flatMap { it.links }
        val crowned = links.filter { it.member }.map { it.id }.toSet()
        assertEquals(setOf("tool-value", "tool-stock-lookup", "tool-industry", "tool-goal-planner", "tool-backtest", "tool-active-tracking",
            "tool-price-alerts", "tool-report") + ToolsModel.aiGroup.links.map { it.id }, crowned)
        val value = links.single { it.id == "tool-value" }
        assertEquals(AppRoute.ValueAnalysis, value.route)
        assertEquals(MemberFeature.VALUE_ANALYSIS.title, value.title)
        assertTrue(ToolsModel.aiGroup.links.none { it.id == "tool-ai-explainDividend" }, "配息白話解讀 opens from a fund's 配息 page")
        val ids = links.map { it.id } + ToolsModel.tiles.map { it.id }
        assertEquals(ids.size, ids.toSet().size, "Each tool in one place only")
    }
}
