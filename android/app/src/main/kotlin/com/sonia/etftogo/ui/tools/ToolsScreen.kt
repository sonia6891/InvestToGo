package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.design.SkinStyle.ButtonKind
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.AppSkins
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.PaperShadow
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinHeadingMark
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sharedImage
import com.sonia.etftogo.ui.design.sketchBoxShape
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import com.sonia.etftogo.ui.lobby.dockArt
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.shell.LocalAppStore

/** 工具需要的方案：不用、怪獸會員、會員＋AI（iPhone `ToolPlan`）。兩種付費方案都在圖示右上角戴皇冠。 */
enum class ToolPlan { OPEN, MEMBER, AI }

/**
 * 工具箱的一個圖示（iPhone `ToolEntry`）：名稱（與它打開的畫面標題相同）、TalkBack 名稱後面的一行說明、要去的畫面、
 * 測試代號、黑金外觀的立體圖（Assets.xcassets/Dock，與大廳底部列同一套）、其他外觀用的自家物件。
 */
data class ToolEntry(
    val title: String,
    val subtitle: String,
    val route: AppRoute,
    val id: String,
    val tile: String,
    val art: SkinArtName,
    val plan: ToolPlan = ToolPlan.OPEN,
    /** 會員・外觀主題 用主色。 */
    val highlight: Boolean = false,
) {
    val crowned: Boolean get() = plan != ToolPlan.OPEN

    /** TalkBack 念的：名稱，付費工具再加方案（皇冠本身不念）。 */
    val spoken: String get() = when (plan) {
        ToolPlan.OPEN -> title
        ToolPlan.MEMBER -> "$title，怪獸會員"
        ToolPlan.AI -> "$title，會員＋AI"
    }
}

/** 一個標題和它下面的工具，一排三個（iPhone `ToolSection`）。 */
data class ToolSection(val code: String, val title: String, val subtitle: String? = null, val entries: List<ToolEntry>)

/**
 * 工具箱上的每個工具，每個只出現一次（iPhone `ToolCatalog`，2026-12-13 改版：試算、研究比較、提醒與紀錄、AI 助手、
 * 資料與設定五區，一排三個圖示；怪獸會員與會員＋AI 的工具戴皇冠）。
 */
object ToolCatalog {
    /** 各區代號，照顯示順序。 */
    val order = listOf("SIMULATE", "RESEARCH", "RECORDS", "AI", "DATA")

    /**
     * 系統字級到這個倍數以上就算「大字體」，改成一排兩個（iPhone 用 `isAccessibilitySize`；Android 沒有同樣的分界，
     * 取 1.5 倍）。
     */
    const val LARGE_TEXT_SCALE = 1.5f

    /** 一排幾個：三個；大字體時兩個，名稱才放得下。 */
    fun columns(accessibility: Boolean): Int = if (accessibility) 2 else 3

    fun columns(fontScale: Float): Int = columns(fontScale >= LARGE_TEXT_SCALE)

    private val numerals = listOf("零", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十")

    /** 1…10 寫成 一…十，其他用數字（iPhone `ThemeCount.chinese`）。 */
    fun chinese(n: Int): String = if (n in 1..10) numerals[n] else n.toString()

    /** 現在是「五套世界任你換」，依外觀主題的數量（iPhone `ThemeCount.phrase`）。 */
    fun themePhrase(count: Int = AppSkins.all.size): String = "${chinese(count)}套世界任你換"

    /** 顯示的各區。AI 助手只在它的工具通往某處時才出現（iPhone `MembershipStore.showsAITools`）：這裡有賣，或工具已打開。 */
    fun sections(showsAI: Boolean): List<ToolSection> {
        val list = mutableListOf(simulate, research, records)
        if (showsAI) list.add(ai)
        list.add(data)
        return list
    }

    val simulate: ToolSection get() = ToolSection("SIMULATE", "試算", entries = listOf(
        ToolEntry("定期定額試算", "每月投多少，十年後多少", AppRoute.Calculator, "tool-dca", "Dock/tile_calc", SkinArtName.CALC),
        ToolEntry("領息目標試算", "每月想領多少，要準備多少", AppRoute.Goal, "tool-goal", "Dock/tile_goal", SkinArtName.GOAL),
        ToolEntry("ETF 組合試算", "3、5、10 年資產預估", AppRoute.Combo, "tool-combo", "Dock/tile_combo", SkinArtName.CALC),
        ToolEntry("股息複利試算", "配息再投入的長期試算", AppRoute.Plan, "tool-plan", "Dock/tile_dividends", SkinArtName.DIVIDENDS),
        ToolEntry(MemberFeature.GOAL_PLANNER.title, "目標金額換算每月投入", AppRoute.GoalPlanner, "tool-goal-planner",
            "Dock/tile_pocket", SkinArtName.POCKET, ToolPlan.MEMBER),
        ToolEntry(MemberFeature.BACKTEST.title, "幾年前開始每月投，現在是多少", AppRoute.Backtest, "tool-backtest",
            "Dock/tile_compare", SkinArtName.FEES, ToolPlan.MEMBER),
    ))

    val research: ToolSection get() = ToolSection("RESEARCH", "研究比較", entries = listOf(
        ToolEntry("三檔比較", "費用、殖利率、重疊一次看", AppRoute.Comparison, "tool-fees", "Dock/tile_compare", SkinArtName.FEES),
        ToolEntry(MemberFeature.VALUE_ANALYSIS.title, MemberFeature.VALUE_ANALYSIS.pitch, AppRoute.ValueAnalysis, "tool-value",
            "Dock/tile_dex", SkinArtName.BADGE, ToolPlan.MEMBER),
        ToolEntry("持股透視", "成分與集中度", AppRoute.Exposure, "tool-exposure", "Dock/tile_combo", SkinArtName.FIND),
        ToolEntry(MemberFeature.INDUSTRY.title, MemberFeature.INDUSTRY.pitch, AppRoute.Industry, "tool-industry",
            "Dock/tile_achievements", SkinArtName.ACHIEVEMENTS, ToolPlan.MEMBER),
        ToolEntry(MemberFeature.REVERSE_LOOKUP.title, MemberFeature.REVERSE_LOOKUP.pitch, AppRoute.StockLookup, "tool-stock-lookup",
            "Dock/tile_find", SkinArtName.FIND, ToolPlan.MEMBER),
        ToolEntry(MemberFeature.ACTIVE_TRACKING.title, "主動式 ETF 新增、剔除了哪些持股", AppRoute.ActiveTracking, "tool-active-tracking",
            "Dock/tile_import_doc", SkinArtName.IMPORT_DOC, ToolPlan.MEMBER),
        ToolEntry("我的自選", "收藏的 ETF 一次看", AppRoute.Watchlist, "tool-watchlist", "Dock/tile_pocket", SkinArtName.POCKET),
    ))

    val records: ToolSection get() = ToolSection("RECORDS", "提醒與紀錄", entries = listOf(
        ToolEntry("提醒中心", "除息、入帳、扣款日通知你", AppRoute.Reminders, "tool-reminders", "Dock/tile_reminder", SkinArtName.REMINDER),
        ToolEntry(MemberFeature.PRICE_ALERTS.title, "價格到了你設定的數字就通知", AppRoute.PriceAlerts, "tool-price-alerts",
            "Dock/tile_goal", SkinArtName.GOAL, ToolPlan.MEMBER),
        ToolEntry(MemberFeature.REPORT.title, "領息與習慣整理成一張可分享的卡", AppRoute.Report, "tool-report",
            "Dock/tile_divcal", SkinArtName.ACHIEVEMENTS, ToolPlan.MEMBER),
        ToolEntry("券商持有資料", "匯入券商庫存 CSV", AppRoute.Broker, "tool-broker", "Dock/tile_import_doc", SkinArtName.IMPORT_DOC),
        ToolEntry("交易紀錄", "買進、賣出的每一筆", AppRoute.Trades, "tool-trades", "Dock/tile_dividends", SkinArtName.DIVIDENDS),
        ToolEntry("通知中心", "配息、除息與 App 消息", AppRoute.Notices, "tool-notices", "Dock/tile_reminder", SkinArtName.REMINDER),
        // 大廳金幣面板用的金幣圖（金幣商店）。
        ToolEntry("金幣商店", "用遊戲金幣（不是錢）換卡框、卡背和大廳裝飾", AppRoute.CoinShop, "tool-coin-shop", "Dock/tile_shop", SkinArtName.DIVIDENDS),
    ))

    /**
     * 會員＋AI 的工具（iPhone `ToolCatalog.ai`）：有自己畫面的 AI 工具，含說明書重點與語音記帳。配息白話解讀從 ETF 的
     * 配息頁打開，這裡沒有圖示。
     */
    val ai: ToolSection get() = ToolSection("AI", "AI 助手", subtitle = "會員＋AI", entries = AITools.all.mapNotNull { tool ->
        val route = tool.route ?: return@mapNotNull null
        val (tile, art) = aiPicture(tool.id)
        ToolEntry(tool.title, tool.pitch, route, "tool-ai-${tool.id}", tile, art, ToolPlan.AI)
    })

    /** AI 工具的圖，五個才不會長得一樣（iPhone `aiPicture`）。 */
    private fun aiPicture(id: String): Pair<String, SkinArtName> = when (id) {
        "checkup" -> "Dock/tile_combo" to SkinArtName.FIND
        "narrative" -> "Dock/tile_divcal" to SkinArtName.ACHIEVEMENTS
        "prospectus" -> "Dock/tile_find" to SkinArtName.FIND
        "voice" -> "Dock/tile_import_doc" to SkinArtName.IMPORT_DOC
        else -> "Dock/tile_ai" to SkinArtName.HERO_DOLLAR
    }

    val data: ToolSection get() = ToolSection("DATA", "資料與設定", entries = listOf(
        ToolEntry("備份與雲端", "雲端同步、備份檔與復原副本", AppRoute.Backup, "tool-backup", "Dock/tile_backup", SkinArtName.IMPORT_DOC),
        // 與備份與雲端裡的同一個畫面：集保對帳單涵蓋每家券商的帳戶。
        ToolEntry("集保 PDF 匯入", "從集保對帳單讀出 ETF 股數，逐筆確認後匯入持有", AppRoute.HoldingsPDF, "tool-holdings-pdf",
            "Dock/tile_import_doc", SkinArtName.IMPORT_DOC),
        ToolEntry("行情連線", "富果金鑰與盤中報價", AppRoute.Connection, "tool-connection", "Dock/tile_compare", SkinArtName.FEES),
        ToolEntry("設定", "帳號、App 上鎖與外觀", AppRoute.Settings, "tool-settings", "Dock/tile_skin", SkinArtName.TOOLS),
        ToolEntry("會員・外觀主題", themePhrase(), AppRoute.Member, "tool-member", "Dock/tile_crown", SkinArtName.CROWN, highlight = true),
    ))

    const val FOOTNOTE = "試算都是情境假設，不是預測或保證；比較與透視使用你取得的實際資料。"
}

/**
 * 工具箱（iPhone `ToolsView`，2026-12-13 改版）：每個工具都是圖示，一排三個，分在五個標題下；怪獸會員與會員＋AI 的
 * 工具在圖示右上角戴小皇冠。最後一個「會員・外觀主題」用主色。
 */
@Composable
fun ToolsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val access by store.membership.access.collectAsStateWithLifecycle()
    // iPhone `MembershipStore.showsAITools`：這裡有賣這個方案，或工具已打開。
    val sections = ToolCatalog.sections(showsAI = access.aiOnSale || access.hasAI)
    val perRow = ToolCatalog.columns(LocalDensity.current.fontScale)
    SkinPage(testTag = "tools") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("試算・研究・紀錄", style = skinText(SkinFont.Body(12f), p.sub))
            Text("工具箱", style = skinText(SkinFont.Title(34f), p.ink), modifier = Modifier.semantics { heading() })
        }
        sections.forEach { section -> SectionView(section, perRow) { nav.push(it) } }
        Text(ToolCatalog.FOOTNOTE, style = skinText(SkinFont.Body(12f), p.sub))
    }
}

@Composable
private fun SectionView(section: ToolSection, perRow: Int, open: (AppRoute) -> Unit) {
    val p = LocalSkin.current.palette
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("tools-group-${section.code}")) {
        Row(Modifier.padding(top = 6.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinHeadingMark()
            Text(section.title, style = skinText(SkinFont.Title(16f), p.ink))
            section.subtitle?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub)) }
        }
        IconGrid(section.entries, perRow, open)
    }
}

/** 圖示一排排放好；同一排跟最高的名稱一樣高，卡片才對齊。不用 lazy：每個圖示都要存在，給 TalkBack 和 UI 測試。 */
@Composable
private fun IconGrid(entries: List<ToolEntry>, perRow: Int, open: (AppRoute) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (start in entries.indices step perRow) {
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                for (index in start until start + perRow) {
                    val cell = Modifier.weight(1f)
                    if (index < entries.size) ToolIcon(entries[index], cell, open) else Spacer(cell)
                }
            }
        }
    }
}

/** 一個工具：卡片上是圖、下面是名稱，付費工具在角落戴皇冠。名稱換行，不縮成「…」。 */
@Composable
private fun ToolIcon(entry: ToolEntry, modifier: Modifier, open: (AppRoute) -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val ink = if (entry.highlight) skin.onFill(skin.colors.accent) else p.ink
    val fill = if (entry.highlight) p.accent else p.card
    val shaped = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(RoundedCornerShape(18.dp), fill = fill)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = fill, shadow = p.extra(2, p.line))
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(14.dp), fill = fill, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(if (entry.highlight) p.card else p.dim, 14.dp, 5.dp, 1.5.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(if (entry.highlight) 5uL else 9uL),
            fill = if (entry.highlight) p.accent else p.page, stroke = p.ink, strokeWidth = 2.dp)
    }
    Box(modifier.defaultMinSize(minHeight = 96.dp).fillMaxHeight()) {
        Column(
            Modifier.fillMaxSize().then(shaped)
                .clickable(role = Role.Button) { open(entry.route) }
                .clearAndSetSemantics {
                    contentDescription = entry.spoken; role = Role.Button
                    onClick { open(entry.route); true }
                }.testTag(entry.id)
                .padding(start = 6.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ToolPicture(entry, Modifier.size(52.dp))
            Text(entry.title, style = skinText(SkinFont.Title(13f), ink), textAlign = TextAlign.Center)
        }
        // 皇冠不給 TalkBack 念（名稱已說方案），只留測試代號。
        if (entry.crowned) SkinImage(SkinArtName.CROWN, Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp).testTag("${entry.id}-crown"))
    }
}

/** 工具的圖：黑金外觀用立體物件，其他外觀用自家物件，與大廳底部列（`DockIcon`）的畫法相同。 */
@Composable
private fun ToolPicture(entry: ToolEntry, modifier: Modifier) {
    val skin = LocalSkin.current
    val tile = if (skin.dockArt()) sharedImage(entry.tile) else null
    if (tile != null) Image(painterResource(tile), null, modifier, contentScale = ContentScale.Fit)
    else SkinImage(entry.art, modifier.padding(2.dp))
}
