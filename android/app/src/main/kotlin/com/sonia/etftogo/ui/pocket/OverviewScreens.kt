package com.sonia.etftogo.ui.pocket

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Quote
import com.sonia.etftogo.core.models.assetKind
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.wanText
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.data.market.ChartRange
import com.sonia.etftogo.data.market.OfficialPriceHistory
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.dividends.Arrow
import com.sonia.etftogo.ui.dividends.MonthDividends
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.dividends.SmallLink
import com.sonia.etftogo.ui.dividends.amountsHidden
import com.sonia.etftogo.ui.dividends.routeID
import com.sonia.etftogo.ui.records.DividendDateRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The holdings' quotes with the market's latest in place (iPhone `effectiveData.quotes`). */
internal fun AppStore.effectiveQuotes(holdings: List<Holding>, saved: Map<String, Quote>): Map<String, Quote> =
    saved + holdings.map { it.symbol }.toSet().mapNotNull { s -> market.quote(s)?.let { s to it } }

/** A year of official closes for each held ETF without a saved history, skipping the ones that fail (iPhone `fillHeldHistories`). */
internal suspend fun AppStore.fillHeldHistories(years: Int = 1) {
    if (market.testing) return
    val p = data.portfolio.value
    val held = p.holdings.map { it.symbol }.toSet().sorted().filter { market.isETF(it) && p.histories?.get(it) == null }
    for (symbol in held) {
        try {
            data.saveHistory(OfficialPriceHistory.load(symbol, market.fund(symbol), years, history))
        } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
    }
}

/**
 * 資產總覽 (iPhone `OverviewView`): 報酬與配息, the pocket's value over time (only when every holding has a 台幣 quote and a
 * history; never made up), 資產結構 by asset type and 持有標的分布 by theme, region or currency.
 */
@Composable
fun OverviewScreen() {
    val store = LocalAppStore()
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var range by remember { mutableStateOf(ChartRange.YEAR) }
    var spread by remember { mutableIntStateOf(0) }
    var fetching by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    fun fetch() {
        if (fetching) return
        scope.launch { fetching = true; try { store.fillHeldHistories() } finally { fetching = false; tried = true } }
    }
    LaunchedEffect(Unit) { fetch() }
    val holdings = portfolio.holdings
    val summary = PortfolioSummary.of(holdings, portfolio.dividends, portfolio.trades.orEmpty()) { store.marketValue(it) }
    val quotes = store.effectiveQuotes(holdings, portfolio.quotes)
    val series = OverviewTrend.portfolio(holdings, quotes, portfolio.histories)
    val useValue = summary.marketValue != null
    fun value(h: Holding): Double = if (useValue) store.marketValue(h) ?: 0.0 else h.cost
    fun fund(h: Holding) = Allocation.fund(h, store.data.funds)
    SkinPage(testTag = "overview") {
        SkinPageTitle("資產總覽")
        SkinSection("報酬與配息", modifier = Modifier.testTag("overview-summary")) {
            SkinFormRow("投入成本") { Amount(summary.cost, hidden) }
            SkinDivider(seed = 21uL)
            SkinFormRow("市值") {
                summary.marketValue?.let { Amount(it, hidden) } ?: Text("尚缺報價", style = skinText(SkinFont.Body(13f), p.sub))
            }
            SkinDivider(seed = 22uL)
            SkinFormRow("未實現損益") { Change(summary.unrealized, summary.unrealizedPercent, hidden) }
            // Only once something was sold: a newcomer sees no 0 (iPhone).
            if (summary.sells > 0) {
                SkinDivider(seed = 25uL)
                SkinFormRow("已實現損益", modifier = Modifier.testTag("overview-realized")) { Change(summary.realized, summary.realizedPercent, hidden) }
            }
            SkinDivider(seed = 23uL)
            SkinFormRow("累計已領配息") { Amount(summary.paidTotal, hidden) }
            SkinDivider(seed = 24uL)
            SkinFormRow("含息總報酬", subtitle = "未實現＋已實現＋已領配息") { Change(summary.totalReturn, summary.totalReturnPercent, hidden) }
        }
        if (series.size >= 2) {
            SkinSegmented(listOf(ChartRange.WEEK, ChartRange.MONTH, ChartRange.QUARTER, ChartRange.YEAR, ChartRange.ALL), range, { range = it },
                { it.label }, tag = { "overview-range-${it.name.lowercase()}" })
        }
        val points = com.sonia.etftogo.data.market.TrendMath.slice(series, range)
        SkinCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeading("資產歷史走勢", Modifier.weight(1f))
                if (points.size >= 2) {
                    val change = (points.last().value / maxOf(points.first().value, 0.000001) - 1.0) * 100.0
                    TrendLabel(change, null, hidden = false)
                }
            }
            if (points.size >= 2) {
                ValueChart(points, p.accent, Modifier.padding(top = 12.dp))
            } else {
                val missing = OverviewTrend.missing(holdings, quotes, portfolio.histories)
                Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (holdings.isEmpty()) {
                        Text("還沒有持有紀錄。", style = skinText(SkinFont.Body(13f), p.sub))
                    } else {
                        Text("每檔持有都取得報價與歷史走勢後才會顯示，不用試算資料代替。", style = skinText(SkinFont.Body(12f), p.sub))
                        if (missing.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SkinButton(if (fetching) "取得中…" else "取得走勢", onClick = ::fetch, enabled = !fetching,
                                    modifier = Modifier.testTag("overview-fetch-history"))
                                Text("還差 ${missing.size} 檔", style = skinText(SkinFont.Body(13f), p.sub))
                            }
                            if (tried && !fetching) {
                                Text("這幾檔暫時取不到台幣報價或官方歷史價：${missing.joinToString("、")}", style = skinText(SkinFont.Body(11f), p.sub))
                            }
                        }
                    }
                }
            }
        }
        val total = holdings.sumOf { value(it) }
        val structure = makeSlices(holdings, { fund(it).assetKind }, { value(it) })
        SkinCard {
            SectionHeading("資產結構 (TWD)")
            if (structure.isEmpty()) Text("還沒有持有紀錄。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(top = 8.dp))
            else Column(Modifier.padding(top = 12.dp)) { DonutChart(structure, "總資產" to shown(wanText(total), hidden), hidden) }
            Text(Allocation.structureNote(useValue), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(top = 10.dp))
        }
        val rows = makeSlices(holdings, { Allocation.spreadKey(spread, fund(it), portfolio.quotes[it.symbol]) }, { value(it) })
        SkinCard {
            SectionHeading("持有標的分布")
            SkinSegmented((0..2).toList(), spread, { spread = it }, { Allocation.spreadTabs[it] }, Modifier.padding(vertical = 12.dp),
                tag = { "overview-spread-$it" })
            if (rows.isEmpty()) Text("還沒有持有紀錄。", style = skinText(SkinFont.Body(13f), p.sub)) else BarList(rows)
            Text(Allocation.spreadNotes[spread], style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun LocalAppStore(): AppStore = com.sonia.etftogo.ui.shell.LocalAppStore.current

@Composable
private fun Amount(value: Double, hidden: Boolean) {
    val p = LocalSkin.current.palette
    Text(shown(money(value), hidden), style = skinText(SkinFont.Mono(15f), p.ink), maxLines = 1)
}

/** A gain or loss with its arrow in the 紅漲綠跌 colours, never colour alone (iPhone `TrendText`). */
@Composable
internal fun TrendLabel(percent: Double, amount: Double?, hidden: Boolean, size: Float = 13f) {
    val p = LocalSkin.current.palette
    Text(shown(ChangeText.text(percent, amount, ::money), hidden), style = skinText(SkinFont.Mono(size), if (hidden) p.sub else p.trend(ChangeText.rounded(percent))),
        maxLines = 1, modifier = Modifier.clearAndSetSemantics {
            contentDescription = if (hidden) "已隱藏" else ChangeText.spoken(percent, amount, ::money)
        })
}

/** 「▲ 1,200」: an amount with no cost to compare with (iPhone `TrendText.arrowed`). */
internal fun arrowed(amount: Double): String = "${if (amount > 0) "▲" else if (amount < 0) "▼" else "－"} ${money(Math.abs(amount))}"

@Composable
private fun Change(value: Double?, percent: Double?, hidden: Boolean) {
    val p = LocalSkin.current.palette
    when {
        value != null && percent != null -> TrendLabel(percent, value, hidden, 14f)
        value != null -> Text(shown(arrowed(value), hidden), style = skinText(SkinFont.Mono(15f), p.ink))
        else -> Text("尚缺報價", style = skinText(SkinFont.Body(13f), p.sub))
    }
}

/**
 * 本月股息 (iPhone `MonthDividendsView`): the month's received and coming totals, its records in two tabs, and the three
 * latest received before it with 「查看全部」 (年度配息統計). With [next] it opens on next month's coming payments.
 */
@Composable
fun MonthDividendsScreen(next: Boolean) {
    val store = LocalAppStore()
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var month by remember { YearMonth.of(store.data.now()).let { mutableStateOf(if (next) it.next() else it) } }
    var tab by remember { mutableIntStateOf(if (next) 1 else 0) }
    val lists = MonthDividends.of(portfolio.dividends, month)
    SkinPage(testTag = "month-dividends") {
        SkinPageTitle("本月股息")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Arrow("‹", "上一個月", "month-previous") { month = month.previous() }
            Text(MonthDividends.title(month), style = skinText(SkinFont.Title(18f), p.ink), modifier = Modifier.testTag("month-title"))
            Arrow("›", "下一個月", "month-next") { month = month.next() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("已領配息", lists.paid.sumOf { it.amount }, "${lists.paid.size} 筆已入帳", SkinArtName.DIVIDENDS, p.ink, hidden, Modifier.weight(1f))
            Tile("待領配息", lists.pending.sumOf { it.amount }, "${lists.pending.size} 筆預估入帳", SkinArtName.REMINDER, p.accent, hidden, Modifier.weight(1f))
        }
        SkinSegmented(listOf(0, 1), tab, { tab = it }, { if (it == 0) "已領配息 (${lists.paid.size})" else "待領配息 (${lists.pending.size})" },
            tag = { "month-tab-$it" })
        SkinCard {
            val list = if (tab == 0) lists.paid else lists.pending
            if (list.isEmpty()) Text("這個月沒有紀錄。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(4.dp))
            list.forEach { item -> DividendDateRow(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) } }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("歷史紀錄", Modifier.weight(1f))
            SmallLink("查看全部 ›", { nav.push(AppRoute.YearDividends) }, Modifier.testTag("month-history-all"), color = p.accent)
        }
        SkinCard {
            if (lists.history.isEmpty()) Text("還沒有更早的已入帳紀錄。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(4.dp))
            lists.history.forEach { item -> DividendDateRow(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) } }
        }
    }
}

@Composable
private fun Tile(title: String, amount: Double, note: String, art: SkinArtName, tone: Color, hidden: Boolean, modifier: Modifier) {
    val p = LocalSkin.current.palette
    Row(modifier.skinCardSurface().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = skinText(SkinFont.Title(12f), p.ink))
            Text(shown(money(amount), hidden), style = skinText(SkinFont.Big(22f), tone), maxLines = 1)
            Text(note, style = skinText(SkinFont.Body(11f), p.sub))
        }
        SkinImage(art, Modifier.size(50.dp))
    }
}
