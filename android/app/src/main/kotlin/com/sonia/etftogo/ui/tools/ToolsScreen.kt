package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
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
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinHeadingMark
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.sketchBoxShape
import com.sonia.etftogo.ui.design.skinShape
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.stitchSeam
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 工具箱 (iPhone `ToolsView`, spec 5.9): two columns of cards, each with the skin's own object; the last, 會員・外觀主題,
 * in the main colour. The other tools follow in groups (試算, 研究比較, 紀錄與通知, 會員工具, AI 助手, 資料與備份);
 * 怪獸會員's wear the crown. Every tool is in one place only.
 */
object ToolsModel {
    data class Tile(val art: SkinArtName, val title: String, val subtitle: String, val route: AppRoute, val id: String)
    /** One way into a tool: its name (the title of the screen it opens), a line under it, where it goes, its test id. */
    data class Link(val title: String, val subtitle: String, val route: AppRoute, val id: String, val member: Boolean = false)
    data class Group(val code: String, val title: String, val links: List<Link>)

    private val numerals = listOf("零", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十")

    /** 1…10 as 一…十; anything else in digits (iPhone `ThemeCount.chinese`). */
    fun chinese(n: Int): String = if (n in 1..10) numerals[n] else n.toString()

    /** 「五套世界任你換」 today, from the number of 外觀主題 (iPhone `ThemeCount.phrase`). */
    fun themePhrase(count: Int = AppSkins.all.size): String = "${chinese(count)}套世界任你換"

    val tiles: List<Tile> get() = listOf(
        Tile(SkinArtName.CALC, "定期定額試算", "每月投多少，十年後多少", AppRoute.Calculator, "tool-dca"),
        Tile(SkinArtName.FEES, "三檔比較", "費用、殖利率、重疊一次看", AppRoute.Comparison, "tool-fees"),
        Tile(SkinArtName.IMPORT_DOC, "券商持有資料", "匯入券商庫存 CSV", AppRoute.Broker, "tool-broker"),
        Tile(SkinArtName.REMINDER, "提醒中心", "除息、入帳、扣款日通知你", AppRoute.Reminders, "tool-reminders"),
        Tile(SkinArtName.GOAL, "領息目標試算", "每月想領多少，要準備多少", AppRoute.Goal, "tool-goal"),
        // The coin art the lobby's coin sheet uses (金幣商店).
        Tile(SkinArtName.DIVIDENDS, "金幣商店", "用遊戲金幣（不是錢）換卡框、卡背和大廳裝飾", AppRoute.CoinShop, "tool-coin-shop"),
        Tile(SkinArtName.CROWN, "會員・外觀主題", themePhrase(), AppRoute.Member, "tool-member"),
    )

    private fun feature(f: MemberFeature, route: AppRoute, id: String) = Link(f.title, f.pitch, route, id, member = true)

    val groups: List<Group> = listOf(
        Group("SIMULATE", "試算", listOf(
            Link("ETF 組合試算", "3、5、10 年資產預估", AppRoute.Combo, "tool-combo"),
            Link("股息複利試算", "配息再投入的長期試算", AppRoute.Plan, "tool-plan"),
        )),
        Group("RESEARCH", "研究比較", listOf(
            Link("持股透視", "成分與集中度", AppRoute.Exposure, "tool-exposure"),
            Link("我的自選", "收藏的 ETF 一次看", AppRoute.Watchlist, "tool-watchlist"),
            // 怪獸會員's research tools, two taps from the lobby like every other tool; 會員's list opens the same pages.
            feature(MemberFeature.VALUE_ANALYSIS, AppRoute.ValueAnalysis, "tool-value"),
            feature(MemberFeature.REVERSE_LOOKUP, AppRoute.StockLookup, "tool-stock-lookup"),
            feature(MemberFeature.INDUSTRY, AppRoute.Industry, "tool-industry"),
        )),
        Group("RECORDS", "紀錄與通知", listOf(
            Link("交易紀錄", "買進、賣出的每一筆", AppRoute.Trades, "tool-trades"),
            Link("通知中心", "配息、除息與 App 消息", AppRoute.Notices, "tool-notices"),
        )),
        Group("MEMBER", "會員工具", listOf(
            Link("存錢目標反推", "目標金額換算每月投入", AppRoute.GoalPlanner, "tool-goal-planner", member = true),
            Link("回測", "幾年前開始每月投，現在是多少", AppRoute.Backtest, "tool-backtest", member = true),
            Link("主動式追蹤", "主動式 ETF 新增、剔除了哪些持股", AppRoute.ActiveTracking, "tool-active-tracking", member = true),
            Link("到價提醒", "價格到了你設定的數字就通知", AppRoute.PriceAlerts, "tool-price-alerts", member = true),
            Link("怪獸月報／年報", "領息與習慣整理成一張可分享的卡", AppRoute.Report, "tool-report", member = true),
        )),
        Group("DATA", "資料與備份", listOf(
            Link("備份與雲端", "雲端同步、備份檔與復原副本", AppRoute.Backup, "tool-backup"),
            // The same screen as 備份與雲端's row: 集保 statements cover every broker's account.
            Link("集保 PDF 匯入", "從集保對帳單讀出 ETF 股數，逐筆確認後匯入持有", AppRoute.HoldingsPDF, "tool-holdings-pdf"),
            Link("行情連線", "富果金鑰與盤中報價", AppRoute.Connection, "tool-connection"),
            Link("設定", "帳號、App 上鎖與外觀", AppRoute.Settings, "tool-settings"),
        )),
    )

    /**
     * 會員＋AI's tools (iPhone `aiGroup`): every AI tool with a page of its own, crowned. 配息白話解讀 opens from a fund's
     * 配息 page, so it has no row.
     */
    val aiGroup: Group get() = Group("AI", "AI 助手",
        AITools.all.mapNotNull { tool -> tool.route?.let { Link(tool.title, tool.pitch, it, "tool-ai-${tool.id}", member = true) } })

    /** The groups shown: AI 助手 after 會員工具, only when it leads somewhere (on sale here, or the tools are open). */
    fun visibleGroups(showsAITools: Boolean): List<Group> {
        if (!showsAITools) return groups
        val list = groups.toMutableList()
        val index = (list.indexOfFirst { it.code == "MEMBER" }.takeIf { it >= 0 } ?: (list.size - 1)) + 1
        list.add(minOf(index, list.size), aiGroup)
        return list
    }

    const val FOOTNOTE = "試算都是情境假設，不是預測或保證；比較與透視使用你取得的實際資料。"
}

@Composable
fun ToolsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val access by store.membership.access.collectAsStateWithLifecycle()
    // iPhone `MembershipStore.showsAITools`: the plan is on sale here, or the tools are open.
    val groups = ToolsModel.visibleGroups(access.aiOnSale || access.hasAI)
    SkinPage(testTag = "tools") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("試算・研究・紀錄", style = skinText(SkinFont.Body(12f), p.sub))
            Text("工具箱", style = skinText(SkinFont.Title(34f), p.ink), modifier = Modifier.semantics { heading() })
        }
        TileGrid(ToolsModel.tiles) { nav.push(it) }
        groups.forEach { group -> GroupCard(group) { nav.push(it) } }
        Text(ToolsModel.FOOTNOTE, style = skinText(SkinFont.Body(12f), p.sub))
    }
}

/** The tiles two by two; the last (會員・外觀主題) spans the whole row when the count is odd, so no row is half empty. */
@Composable
private fun TileGrid(tiles: List<ToolsModel.Tile>, open: (AppRoute) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (start in tiles.indices step 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile(tiles[start], start == tiles.size - 1, Modifier.weight(1f), open)
                if (start + 1 < tiles.size) Tile(tiles[start + 1], start + 1 == tiles.size - 1, Modifier.weight(1f), open)
            }
        }
    }
}

/** The object, the name and the line under it, all centred on the tile. */
@Composable
private fun Tile(item: ToolsModel.Tile, highlight: Boolean, modifier: Modifier, open: (AppRoute) -> Unit) {
    val skin = LocalSkin.current
    val p = skin.palette
    val ink = if (highlight) skin.onFill(skin.colors.accent) else p.ink
    val fill = if (highlight) p.accent else p.card
    val shaped = when (skin.style.button) {
        ButtonKind.HEX -> Modifier.skinShape(RoundedCornerShape(22.dp), fill = fill)
        ButtonKind.PIXEL_BLOCK -> Modifier.skinShape(RectangleShape, fill = fill, shadow = p.extra(2, p.line))
        ButtonKind.PAPER_STITCH -> Modifier.skinShape(RoundedCornerShape(14.dp), fill = fill, shadow = PaperShadow, shadowOffset = Offset(2f, 3f))
            .stitchSeam(if (highlight) p.card else p.dim, 14.dp, 6.dp, 1.5.dp)
        ButtonKind.SKETCH_BOX -> Modifier.skinShape(sketchBoxShape(if (highlight) 5uL else 9uL), fill = if (highlight) p.accent else p.page, stroke = p.ink, strokeWidth = 2.dp)
    }
    Column(
        modifier.defaultMinSize(minHeight = 172.dp).then(shaped).clickable(role = Role.Button) { open(item.route) }
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 14.dp).testTag(item.id),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SkinImage(item.art, Modifier.size(88.dp))
        Text(item.title, style = skinText(SkinFont.Title(15f), ink), textAlign = TextAlign.Center, maxLines = 2)
        Text(item.subtitle, style = skinText(SkinFont.Body(11f), ink.copy(alpha = 0.8f)), textAlign = TextAlign.Center)
    }
}

@Composable
private fun GroupCard(group: ToolsModel.Group, open: (AppRoute) -> Unit) {
    val p = LocalSkin.current.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("tools-group-${group.code}")) {
        Row(Modifier.padding(top = 6.dp).semantics { heading() }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinHeadingMark()
            Text(group.title, style = skinText(SkinFont.Title(16f), p.ink))
        }
        SkinCard {
            group.links.forEachIndexed { i, link ->
                LinkRow(link, open)
                if (i < group.links.size - 1) SkinDivider(seed = (i + 1).toULong())
            }
        }
    }
}

@Composable
private fun LinkRow(link: ToolsModel.Link, open: (AppRoute) -> Unit) {
    val p = LocalSkin.current.palette
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { open(link.route) }
            .padding(vertical = 10.dp).testTag(link.id),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(link.title, style = skinText(SkinFont.Title(15f), p.ink))
                if (link.member) SkinImage(SkinArtName.CROWN, Modifier.size(18.dp).testTag("${link.id}-crown"), description = "怪獸會員")
            }
            Text(link.subtitle, style = skinText(SkinFont.Body(12f), p.sub))
        }
        Spacer(Modifier.height(0.dp))
        Text("›", style = skinText(SkinFont.Title(18f), p.sub))
    }
}
