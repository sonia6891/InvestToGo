package com.sonia.etftogo.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SymbolHistory
import com.sonia.etftogo.core.analytics.ValueMetrics
import com.sonia.etftogo.core.analytics.WeightedFigure
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.sources.IssuerDirectory
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.market.DividendRecordLoader
import com.sonia.etftogo.data.market.OfficialPriceHistory
import com.sonia.etftogo.data.market.ValuationClient
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSearchField
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.SkinChange
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 價值 on a fund's 詳情 (iPhone `FundValueSection`, 怪獸會員): its holdings-weighted 本益比、股價淨值比、殖利率 from the
 * exchanges' tables, and where its own 近 12 個月殖利率 sits in its past. It describes this one fund; it never ranks funds.
 */
@Composable
fun ColumnScope.FundValueSection(fund: Fund) {
    MemberLock(MemberFeature.VALUE_ANALYSIS, preview = { ValuePreview() }) { FundValueContent(fund) }
}

/** What a non-member sees under the lock: a fixed sample, never a real fund's figures (iPhone `ValuePreview`). */
@Composable
private fun ValuePreview() {
    val p = LocalSkin.current.palette
    SkinSection("成分股加權", subtitle = "示意") {
        ValueText.PREVIEW.forEachIndexed { index, (title, value) ->
            if (index > 0) SkinDivider(seed = index.toULong())
            SkinFormRow(title) { Text(value, style = skinText(SkinFont.Title(18f), p.ink)) }
        }
    }
}

@Composable
private fun FundValueContent(fund: Fund) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val record = remember(fund.id) { DividendRecordLoader(store.history, scope) }
    val history by record.record.collectAsStateWithLifecycle()
    val running by record.running.collectAsStateWithLifecycle()
    val progress by record.progress.collectAsStateWithLifecycle()
    val recordError by record.error.collectAsStateWithLifecycle()
    val estimate by record.estimate.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    var tables by remember { mutableStateOf<ValuationClient.Tables?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var fetchingHoldings by remember { mutableStateOf(false) }
    val snapshot = portfolio.components?.get(fund.id)

    LaunchedEffect(fund.id) {
        record.show(fund.id, ValueText.HISTORY_YEARS)
        record.refreshEstimate(fund.id, fund, ValueText.HISTORY_YEARS)
        if (tables == null && !loading) {
            loading = true
            try { tables = store.valuation.tables() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = failureText(e) } finally { loading = false }
        }
    }
    DisposableEffect(record) { onDispose { record.cancel() } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (snapshot != null) {
            Weighted(snapshot, tables, loading)
        } else {
            val supported = IssuerDirectory.issuer(store.market.name(fund.id)) != null || keySaved
            SkinCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("價值分析要用這檔的成分股", style = skinText(SkinFont.Title(16f), p.ink))
                    when {
                        store.isBondFund(fund.id) -> Text(ValueText.bondNote(), style = skinText(SkinFont.Body(13f), p.sub))
                        supported -> {
                            Text("先取得投信公開的持股，再用證交所、櫃買中心的個股資料加權。", style = skinText(SkinFont.Body(13f), p.sub))
                            SkinButton(if (fetchingHoldings) "取得中…" else "取得成分股", enabled = !fetchingHoldings, onClick = {
                                scope.launch {
                                    fetchingHoldings = true; error = null
                                    try { store.refreshComponents(fund.id) } catch (e: CancellationException) { throw e } catch (e: Exception) { error = failureText(e) } finally { fetchingHoldings = false }
                                }
                            })
                        }
                        else -> {
                            Text("這家投信的持股要用富果金鑰取得。", style = skinText(SkinFont.Body(13f), p.sub))
                            SkinButton("前往行情連線", onClick = { nav.push(AppRoute.Connection) }, primary = false)
                        }
                    }
                }
            }
        }
        error?.let { ErrorText(it) }
        SkinSection("殖利率歷史位置", subtitle = ValueText.POSITION_SUBTITLE) {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val current = history
                when {
                    current != null -> PositionResult(current)
                    running -> {
                        SkinBar(progress, height = 10.dp, label = "下載進度")
                        SubText(ValueText.POSITION_LOADING)
                    }
                    else -> {
                        Text(ValueText.POSITION_INTRO, style = skinText(SkinFont.Body(13f), p.sub))
                        OfficialPriceHistory.waitText(estimate)?.let { SubText(it, 11f) }
                        SkinButton("計算殖利率歷史位置", onClick = { record.start(fund.id, fund, ValueText.HISTORY_YEARS) }, primary = false)
                        recordError?.let { ErrorText(it) }
                    }
                }
            }
        }
        SkinSection("沒有顯示的項目") {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ValueText.NOT_SHOWN.forEach { SubText(it) }
            }
        }
    }
}

@Composable
private fun Weighted(snapshot: ComponentSnapshot, tables: ValuationClient.Tables?, loading: Boolean) {
    val value = tables?.let { ValueMetrics.fund(snapshot, it.stocks) }
    val disclosed = maxOf(snapshot.totalWeight, 0.000001)
    SkinSection("成分股加權", subtitle = ValueText.weightedSubtitle(snapshot),
        footer = ValueText.footnote(snapshot, tables?.twseDate, tables?.tpexDate, tables?.missing, tables != null)) {
        FigureRow("本益比", value?.pe, " 倍", disclosed, tables != null, loading)
        SkinDivider(seed = 1uL)
        FigureRow("股價淨值比", value?.pb, " 倍", disclosed, tables != null, loading)
        SkinDivider(seed = 2uL)
        FigureRow("殖利率", value?.yield, "%", disclosed, tables != null, loading)
    }
}

@Composable
private fun FigureRow(title: String, figure: WeightedFigure?, unit: String, disclosed: Double, loaded: Boolean, loading: Boolean) {
    val p = LocalSkin.current.palette
    SkinFormRow(title, subtitle = ValueText.figureNote(figure, disclosed, loaded, loading)) {
        Text(ValueText.figureValue(figure, unit), style = skinText(SkinFont.Title(18f), p.ink))
    }
}

@Composable
private fun PositionResult(history: SymbolHistory) {
    val p = LocalSkin.current.palette
    val yields = ValueMetrics.monthlyYields(history.bars, history.dividends, history.splits)
    val past = yields.dropLast(1).map { it.yield }
    val current = yields.lastOrNull()
    val rank = current?.let { ValueMetrics.percentile(it.yield, past) }
    val first = yields.firstOrNull()
    if (current != null && rank != null && first != null) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${com.sonia.etftogo.core.support.decimal(current.yield)}%", style = skinText(SkinFont.Big(30f), p.ink))
            Text(ValueText.yieldLabel(current), style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(bottom = 4.dp))
        }
        SkinBar(rank / 100, height = 10.dp, label = "殖利率歷史位置")
        Text(ValueText.rankLine(past.size, rank), style = skinText(SkinFont.Body(13f), p.ink))
        SubText(ValueText.positionNote(first, current), 11f)
    } else {
        Text(ValueText.POSITION_SHORT, style = skinText(SkinFont.Body(13f), p.sub))
    }
}

// MARK: - 價值分析 (會員's tool list)

/**
 * 價值分析 (iPhone `ValueAnalysisPicker`): the analysis lives on each fund's 詳情, so this page lists the funds held and in
 * 自選, by code, and 「找其他 ETF」 opens the whole list; each opens the fund's 詳情 on its 價值 tab, where 怪獸會員's lock
 * stands. No fund is put forward over another.
 */
@Composable
fun ValueAnalysisScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf(false) }
    val codes = ValueText.pickerCodes(portfolio.holdings.map { it.symbol }, portfolio.favorites)
    SkinPage {
        Text(ValueText.PICKER_INTRO, style = skinText(SkinFont.Body(13f), p.sub))
        if (codes.isNotEmpty()) {
            SkinSection("持有與自選") {
                codes.forEachIndexed { index, code ->
                    if (index > 0) SkinDivider(seed = (40 + index).toULong())
                    FundRow(store.market.dexFund(code), Modifier.testTag("value-pick-$code")) { nav.push(AppRoute.FundValue(code)) }
                }
            }
        }
        SkinButton("找其他 ETF", onClick = { picking = true }, primary = codes.isEmpty(), stretch = true, modifier = Modifier.testTag("value-pick-other"))
    }
    if (picking) FundPickerDialog("選一檔 ETF", onClose = { picking = false }) { code -> picking = false; nav.push(AppRoute.FundValue(code)) }
}

/** A fund in a list (iPhone `FundRow`): code in the big face, name, price and the day's move. */
@Composable
private fun FundRow(fund: Fund, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    store.data.portfolio.collectAsStateWithLifecycle().value
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val quote = store.market.quote(fund.id)
    Row(modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fund.id, style = skinText(SkinFont.Big(22f), p.ink), maxLines = 1)
            Text(fund.name, style = skinText(SkinFont.Body(12f), p.sub), maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(quote?.let { priceText(it.price) } ?: "—", style = skinText(SkinFont.Mono(14f), p.ink))
            SkinChange(quote, size = 11f, modifier = Modifier.testTag("fund-change-${fund.id}"))
        }
    }
}

/** 選一檔 ETF (iPhone `FundPickerSheet`): search by code or name, tap to pick. */
@Composable
private fun FundPickerDialog(title: String, onClose: () -> Unit, pick: (String) -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    var query by remember { mutableStateOf("") }
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val found = remember(query, catalog) { FundPickerText.matches(query, store.market.funds) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(p.page)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(64.dp))
                Text(title, style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f).semantics { heading() })
                Row(Modifier.width(64.dp), horizontalArrangement = Arrangement.End) { MonoLink("取消", size = 13f, onClick = onClose) }
            }
            SkinSearchField(query, { query = it }, "輸入代號或名稱", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp), testTag = "fund-picker-search")
            LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                if (found.isEmpty()) item {
                    Text(FundPickerText.notFound(query), style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.padding(vertical = 24.dp))
                }
                items(found, key = { it.id }) { fund ->
                    FundRow(fund, Modifier.testTag("fund-picker-${fund.id}")) { pick(fund.id) }
                    Spacer(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                }
            }
        }
    }
}
