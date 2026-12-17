package com.sonia.etftogo.ui.tools

import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.ui.design.AppSkins
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 工具箱的圖示（iPhone `ToolCatalogTests`，2026-12-13 改版）：五個標題照順序、每個工具只出現一次、皇冠和設計一致、
 * 每套外觀都有圖，而且改版前 Android 工具頁能去的每個畫面都還在。
 */
class ToolCatalogTest {
    private val all: List<ToolEntry> get() = ToolCatalog.sections(showsAI = true).flatMap { it.entries }

    @Test fun theFiveHeadingsInOrder() {
        val shown = ToolCatalog.sections(showsAI = true)
        assertEquals(listOf("試算", "研究比較", "提醒與紀錄", "AI 助手", "資料與設定"), shown.map { it.title })
        assertEquals(ToolCatalog.order, shown.map { it.code })
        assertEquals("會員＋AI", shown.single { it.code == "AI" }.subtitle)
        assertTrue(shown.filter { it.code != "AI" }.all { it.subtitle == null })
    }

    /** AI 助手只在它的工具通往某處時出現（`access.aiOnSale || access.hasAI`）；其他區都在。 */
    @Test fun aiHeadingFollowsShowsAITools() {
        val without = ToolCatalog.sections(showsAI = false)
        assertEquals(listOf("試算", "研究比較", "提醒與紀錄", "資料與設定"), without.map { it.title })
        assertFalse(without.flatMap { it.entries }.any { it.plan == ToolPlan.AI })
        assertEquals(all.size, without.flatMap { it.entries }.size + ToolCatalog.ai.entries.size)
    }

    /** 每個工具一次，用原本的測試代號；共 30 個。 */
    @Test fun everyToolOnceWithItsOldId() {
        val ids = all.map { it.id }
        assertEquals(30, ids.size)
        assertEquals(ids.size, ids.toSet().size, "no id twice")
        val expected = setOf(
            "tool-dca", "tool-goal", "tool-combo", "tool-plan", "tool-goal-planner", "tool-backtest",
            "tool-fees", "tool-value", "tool-exposure", "tool-industry", "tool-stock-lookup", "tool-active-tracking", "tool-watchlist",
            "tool-reminders", "tool-price-alerts", "tool-report", "tool-broker", "tool-trades", "tool-notices", "tool-coin-shop",
            "tool-ai-ask", "tool-ai-checkup", "tool-ai-narrative", "tool-ai-prospectus", "tool-ai-voice",
            "tool-backup", "tool-holdings-pdf", "tool-connection", "tool-settings", "tool-member",
        )
        assertEquals(expected, ids.toSet())
        assertEquals(all.size, all.map { it.route }.toSet().size, "no screen twice")
        assertEquals(all.size, all.map { it.title }.toSet().size, "no name twice")
    }

    /** 改版前 Android 工具頁的每個代號都還打開同一個畫面（什麼都沒少）。 */
    @Test fun everyPreviousDestinationStillThere() {
        val before = mapOf(
            "tool-dca" to AppRoute.Calculator, "tool-fees" to AppRoute.Comparison, "tool-broker" to AppRoute.Broker,
            "tool-reminders" to AppRoute.Reminders, "tool-goal" to AppRoute.Goal, "tool-coin-shop" to AppRoute.CoinShop,
            "tool-member" to AppRoute.Member, "tool-combo" to AppRoute.Combo, "tool-plan" to AppRoute.Plan,
            "tool-exposure" to AppRoute.Exposure, "tool-watchlist" to AppRoute.Watchlist, "tool-value" to AppRoute.ValueAnalysis,
            "tool-stock-lookup" to AppRoute.StockLookup, "tool-industry" to AppRoute.Industry, "tool-trades" to AppRoute.Trades,
            "tool-notices" to AppRoute.Notices, "tool-goal-planner" to AppRoute.GoalPlanner, "tool-backtest" to AppRoute.Backtest,
            "tool-active-tracking" to AppRoute.ActiveTracking, "tool-price-alerts" to AppRoute.PriceAlerts, "tool-report" to AppRoute.Report,
            "tool-backup" to AppRoute.Backup, "tool-holdings-pdf" to AppRoute.HoldingsPDF, "tool-connection" to AppRoute.Connection,
            "tool-settings" to AppRoute.Settings, "tool-ai-ask" to AppRoute.AskPocket, "tool-ai-checkup" to AppRoute.Checkup,
            "tool-ai-prospectus" to AppRoute.Prospectus, "tool-ai-voice" to AppRoute.VoiceEntry,
        )
        val byId = all.associateBy { it.id }
        before.forEach { (id, route) -> assertEquals(route, byId[id]?.route, id) }
        assertTrue(byId["tool-ai-narrative"]?.route is AppRoute.PocketNarrative)
    }

    /** 配息白話解讀從 ETF 的配息頁打開：沒有自己的圖示。 */
    @Test fun aiToolsWithoutAScreenHaveNoIcon() {
        assertFalse(all.any { it.id == "tool-ai-explainDividend" })
        assertEquals(listOf("tool-ai-ask", "tool-ai-checkup", "tool-ai-narrative", "tool-ai-prospectus", "tool-ai-voice"),
            ToolCatalog.ai.entries.map { it.id })
        assertEquals(listOf("問怪獸", "組合體檢", "怪獸戰報", "說明書重點", "語音記帳"), ToolCatalog.ai.entries.map { it.title })
    }

    /** 改版清單的 👑：這些戴皇冠，會員＋AI 的也戴，其他都不戴（組合試算、持股透視只有部分給會員：不戴）。 */
    @Test fun crownsMatchTheDesign() {
        val member = setOf("tool-goal-planner", "tool-backtest", "tool-value", "tool-industry", "tool-stock-lookup",
            "tool-active-tracking", "tool-price-alerts", "tool-report")
        assertEquals(member, all.filter { it.plan == ToolPlan.MEMBER }.map { it.id }.toSet())
        assertTrue(ToolCatalog.ai.entries.all { it.plan == ToolPlan.AI && it.crowned })
        assertEquals(member + ToolCatalog.ai.entries.map { it.id }, all.filter { it.crowned }.map { it.id }.toSet())
        assertEquals(listOf("tool-member"), all.filter { it.highlight }.map { it.id }, "only 訂閱方案・外觀主題 in the main colour")
    }

    @Test fun eachToolIsUnderItsHeading() {
        val shown = ToolCatalog.sections(showsAI = true).associate { it.code to it.entries.map { e -> e.id } }
        assertEquals(listOf("tool-dca", "tool-goal", "tool-combo", "tool-plan", "tool-goal-planner", "tool-backtest"), shown["SIMULATE"])
        assertEquals(listOf("tool-fees", "tool-value", "tool-exposure", "tool-industry", "tool-stock-lookup", "tool-active-tracking", "tool-watchlist"), shown["RESEARCH"])
        assertEquals(listOf("tool-reminders", "tool-price-alerts", "tool-report", "tool-broker", "tool-trades", "tool-notices", "tool-coin-shop"), shown["RECORDS"])
        assertEquals(listOf("tool-backup", "tool-holdings-pdf", "tool-connection", "tool-settings", "tool-member"), shown["DATA"])
    }

    /** 名稱和 iPhone 一字不差；會員工具的名稱用 MemberFeature 的。 */
    @Test fun namesAsOnIPhone() {
        val titles = ToolCatalog.sections(showsAI = true).associate { it.code to it.entries.map { e -> e.title } }
        assertEquals(listOf("定期定額試算", "領息目標試算", "ETF 組合試算", "股息複利試算", "存錢目標反推", "回測"), titles["SIMULATE"])
        assertEquals(listOf("三檔比較", "ETF 價值分析", "持股透視", "產業分布", "成分股反查", "主動式追蹤", "我的自選"), titles["RESEARCH"])
        assertEquals(listOf("提醒中心", "到價提醒", "怪獸月報／年報", "券商持有資料", "交易紀錄", "通知中心", "金幣商店"), titles["RECORDS"])
        assertEquals(listOf("備份與雲端", "集保 PDF 匯入", "行情連線", "設定", "訂閱方案・外觀主題"), titles["DATA"])
        assertEquals(MemberFeature.VALUE_ANALYSIS.pitch, all.single { it.id == "tool-value" }.subtitle)
        assertEquals("五套世界任你換", ToolCatalog.themePhrase(5))
        assertEquals("12套世界任你換", ToolCatalog.themePhrase(12))
    }

    /** TalkBack 念的名稱帶方案，因為皇冠本身不念。 */
    @Test fun spokenNamesThePlan() {
        val entries = all.associateBy { it.id }
        assertEquals("定期定額試算", entries["tool-dca"]?.spoken)
        assertEquals("回測，怪獸會員", entries["tool-backtest"]?.spoken)
        assertEquals("問怪獸，會員＋AI", entries["tool-ai-ask"]?.spoken)
    }

    @Test fun threeToARowTwoAtLargeText() {
        assertEquals(3, ToolCatalog.columns(accessibility = false))
        assertEquals(2, ToolCatalog.columns(accessibility = true))
        assertEquals(3, ToolCatalog.columns(fontScale = 1f))
        assertEquals(3, ToolCatalog.columns(fontScale = 1.3f))
        assertEquals(2, ToolCatalog.columns(fontScale = 2f))
    }

    /** 黑金外觀的立體圖和每套外觀自己的物件都在共用圖庫裡（建置時從 App/Assets.xcassets 複製）。 */
    @Test fun everyPictureExists() {
        val assets = File("../../App/Assets.xcassets")
        for (entry in all) {
            assertTrue(entry.tile.startsWith("Dock/tile_"), entry.id)
            assertTrue(File(assets, "${entry.tile}.imageset").isDirectory, "${entry.id}: ${entry.tile}")
            for (skin in AppSkins.all) {
                val name = skin.art.image(entry.art)
                assertTrue(File(assets, "$name.imageset").isDirectory, "${entry.id} in ${skin.id}: $name")
            }
        }
    }
}
