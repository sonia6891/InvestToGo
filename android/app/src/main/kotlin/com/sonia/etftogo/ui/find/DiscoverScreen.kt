package com.sonia.etftogo.ui.find

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.data.market.OfflineText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LoadingFloat
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinSearchField
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.Spacing
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.LoadFailed
import com.sonia.etftogo.ui.member.memberHas
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/**
 * 找 ETF (iPhone `DiscoverView`, spec 5.4): title with the skin's magnifier and 「我的圖鑑」, then 找 ETF (the search box,
 * series chips 全部、市值型、高股息、債券、主題, the count with 更多條件, and the list: code in the big numeral font, name,
 * price and the day's move, and the 自選 star) or 反查股票 (怪獸會員: which ETFs hold a stock).
 */
@Composable
fun DiscoverScreen() {
    var mode by rememberSaveable { mutableStateOf(0) }
    // Kept for the whole run, as on iPhone: 反查股票, a fund's page and back (or a rotation) find the search, series and
    // filter as they were. A plain remember here was dropped each time a fund's page opened over this one.
    val state = FinderState.kept
    FindPage {
        DiscoverHeader()
        SkinSegmented(listOf(0, 1), mode, { mode = it }, { if (it == 0) "找 ETF" else "反查股票" }, tag = { "discover-mode-$it" })
        if (mode == 1) StockLookupContent() else Finder(state)
    }
}

/** 找 ETF's choices: the typed text, the series chip (null 全部), 更多條件, and whether its sheet is open. */
private class FinderState {
    companion object { val kept = FinderState() }
    var query by mutableStateOf("")
    var series by mutableStateOf<DexSeries?>(null)
    var filter by mutableStateOf(FundFilter())
    var showFilter by mutableStateOf(false)
}

@Composable
private fun DiscoverHeader() {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("FIND×ETF", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.clearAndSetSemantics {})
            Text("找 ETF", style = skinText(SkinFont.Title(34f), p.ink), modifier = Modifier.semantics { heading() })
            Text("台灣上市・上櫃 ETF", style = skinText(SkinFont.Body(12f), p.sub))
            DexBookLink()
        }
        SkinImage(SkinArtName.FIND, Modifier.size(104.dp))
    }
}

/** The published figures the filter reads: official frequency, bundled 圖鑑 yield, bundled annual fee. */
@Composable
private fun figures(): FundFigures {
    val market = LocalAppStore.current.market
    val official by market.official.collectAsStateWithLifecycle()
    return remember(official) {
        FundFigures(
            frequency = { official.frequency(it) },
            yield = { DexSnapshot.bundled?.funds?.get(it)?.yield },
            fee = { market.annualFees?.records?.get(it)?.total },
        )
    }
}

@Composable
private fun Finder(state: FinderState) {
    val store = LocalAppStore.current
    val market = store.market
    val nav = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val scope = rememberCoroutineScope()
    val catalog by market.catalog.collectAsStateWithLifecycle()
    val refreshing by market.catalogRefreshing.collectAsStateWithLifecycle()
    val failed by market.catalogFailed.collectAsStateWithLifecycle()
    val message by market.catalogMessage.collectAsStateWithLifecycle()
    val offline by market.offline.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val daily by market.daily.collectAsStateWithLifecycle()
    market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val query = state.query
    val series = state.series
    val filter = state.filter
    val figures = figures()
    val all = catalog?.funds ?: emptyList()
    val items = Discover.funds(all, series, filter, query, figures)

    SkinSearchField(query, { state.query = it }, Discover.searchPrompt, testTag = "fund-search")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SkinChip("全部", series == null, { state.series = null })
        DexSeries.entries.forEach { item ->
            SkinChip(item.rawValue, series == item, { state.series = if (series == item) null else item })
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(Discover.countText(series, items.size), style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.weight(1f))
        if (!filter.isEmpty) TextButton("清除條件", p.sub) { state.filter = FundFilter() }
        TextButton(Discover.moreTitle(filter), if (skin.lightText) p.accent else p.ink) { state.showFilter = true }
    }
    if (refreshing) {
        LoadingFloat(art = SkinArtName.FIND)
    } else if (failed || offline) {
        // The list below is still the last one that came through (spec 9 讀取失敗).
        LoadFailed(Discover.failedText(offline), retry = { scope.launch { market.refreshCatalog() } },
            lastUpdated = OfflineText.stamp(catalog?.fetchedAt, catalog?.fetchedDay))
    }
    if (items.isEmpty()) {
        Text(Discover.emptyText(query), style = skinText(SkinFont.Body(14f), p.sub), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp))
    }
    Column(Modifier.fillMaxWidth()) {
        // Read so a new close or saved quote redraws the rows.
        portfolio.quotes.size; daily?.fetchedAt
        items.forEach { fund -> ListRow(fund) { nav.push(AppRoute.FundDetail(fund.id)) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Discover.footer(all, catalog, message, failed).forEach { Text(it, style = skinText(SkinFont.Body(11f), p.sub)) }
    }
    TextButton(Discover.refreshTitle(refreshing), p.ink, enabled = !refreshing) { scope.launch { market.refreshCatalog() } }

    if (state.showFilter) {
        FilterSheet(filter, { state.filter = it }, series, figures, all, onDismiss = { state.showFilter = false },
            openMember = { state.showFilter = false; nav.push(AppRoute.Member) })
    }
}

@Composable
private fun ListRow(fund: Fund, onClick: () -> Unit) {
    val market = LocalAppStore.current.market
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        FundRow(fund, market.quote(fund.id), "fund-change-${fund.id}", onClick, Modifier.weight(1f))
        FavoriteStar(fund.id)
    }
    RowRule()
}

/** A plain text button in the mono face, at least the touch size tall. */
@Composable
internal fun TextButton(title: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Text(title, style = skinText(SkinFont.Mono(11f), color),
        modifier = modifier.defaultMinSize(minHeight = Spacing.touch).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp))
}

/**
 * 完整分類 (iPhone `FilterSheet`): every filter group from the design, and 怪獸會員's two bands (a lock line for anyone
 * else, with 「看看怪獸會員」). 「查看 n 檔結果」 counts what the list will show inside the chosen [series].
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    filter: FundFilter, onChange: (FundFilter) -> Unit, series: DexSeries?, figures: FundFigures, funds: List<Fund>,
    onDismiss: () -> Unit, openMember: () -> Unit,
) {
    val market = LocalAppStore.current.market
    val p = LocalSkin.current.palette
    val official by market.official.collectAsStateWithLifecycle()
    val member = memberHas(MemberFeature.VALUE_ANALYSIS)
    val count = Discover.count(funds, filter, series, figures)
    val dexAsOf = DexSnapshot.bundled?.asOf
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.page) {
        Column(Modifier.fillMaxSize()) {
            SkinSheetHeader("完整分類", trailing = "關閉", onTrailing = onDismiss)
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp)) {
                FilterGroup.shown(official.freq.isNotEmpty()).forEach { group ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FindHeading(group.title, group.note(dexAsOf), Modifier.weight(1f))
                            if (group.memberOnly) SkinImage(SkinArtName.CROWN, Modifier.size(22.dp))
                        }
                        if (group.memberOnly && !member) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(Discover.lockedText(group), style = skinText(SkinFont.Body(12f), p.sub))
                                SkinButton("看看怪獸會員", onClick = openMember, primary = false, horizontal = 16.dp)
                            }
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SkinChip("全部", group.isEmpty(filter), { onChange(group.clear(filter)) })
                                group.options.forEach { option ->
                                    SkinChip(option, group.isOn(filter, option), { onChange(group.toggle(filter, option)) })
                                }
                            }
                        }
                    }
                }
                Text(Discover.sheetNote, style = skinText(SkinFont.Body(11f), p.sub))
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinButton("清除條件", onClick = { onChange(FundFilter()) }, modifier = Modifier.weight(1f), primary = false, stretch = true)
                SkinButton(Discover.resultsTitle(count), onClick = onDismiss, modifier = Modifier.weight(1f), stretch = true)
            }
        }
    }
}
