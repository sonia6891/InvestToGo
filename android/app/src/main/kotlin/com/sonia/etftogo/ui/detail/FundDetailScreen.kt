package com.sonia.etftogo.ui.detail

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.DividendMetrics
import com.sonia.etftogo.core.game.DexSeries
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.sources.DividendEvent
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.DexRevealItem
import com.sonia.etftogo.data.market.ChartRange
import com.sonia.etftogo.data.market.DividendRecordLoader
import com.sonia.etftogo.data.market.OfficialPriceHistory
import com.sonia.etftogo.data.market.OfflineText
import com.sonia.etftogo.data.market.PriceHistoryLoader
import com.sonia.etftogo.data.market.TrendMath
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalGameBarSpace
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.dex.DexRevealDialog
import com.sonia.etftogo.ui.market.LoadFailed
import com.sonia.etftogo.ui.market.SkinChange
import com.sonia.etftogo.ui.market.SkinTrendLine
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/**
 * ETF 詳情 (iPhone `FundDetail`, spec 5.5): the big code, name, series tag, price and move; tabs 走勢／持股／配息／價值／資訊;
 * 「加入怪獸」 and 「用 0050 試算定期定額」 kept above the game bar. The first visit collects the fund's dex card and plays
 * the card reveal once. The shell has no toolbar, so 看即時價, 自選 and 分享 sit at the top of the page.
 */
@Composable
fun FundDetailScreen(symbol: String) = FundDetailPage(symbol, 0)

/** 價值分析 → a fund: its 詳情 opened on the 價值 tab (iPhone `AppRoute.fundValue`). */
@Composable
fun FundValueScreen(symbol: String) = FundDetailPage(symbol, FundDetailText.VALUE_TAB)

@Composable
private fun FundDetailPage(symbol: String, initialTab: Int) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val catalog by store.market.catalog.collectAsStateWithLifecycle()
    val fund = remember(symbol, catalog) { store.market.dexFund(symbol) }
    var section by rememberSaveable(symbol) { mutableStateOf(initialTab) }
    var reveal by remember { mutableStateOf<DexRevealItem?>(null) }
    val failure by store.market.quoteFailure.collectAsStateWithLifecycle()
    val offline by store.market.offline.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    store.market.daily.collectAsStateWithLifecycle().value // a new day's closes redraw the price
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val quote = portfolio.let { store.market.quote(symbol) }
    // The page on screen is streamed first (iPhone `store.liveFocus`).
    DisposableEffect(symbol) {
        store.market.live?.focus(symbol)
        onDispose { if (store.market.live?.focus?.value == symbol) store.market.live?.focus(null) }
    }
    val barSpace = LocalGameBarSpace.current

    LaunchedEffect(symbol) { store.market.clearQuoteFailure(); store.market.refreshDaily() }
    LaunchedEffect(symbol) {
        // A later visit finds the card already collected: no second reveal, unless the card has since been lit or turned
        // foil (`dexRevealOnOpen`). The demo screenshots (--quiet-toasts) collect the card but skip the reveal.
        val item = store.data.dexRevealOnOpen(symbol)
        if (reveal == null && item != null && !store.args.has("--quiet-toasts")) reveal = item
    }

    Column(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalGameBarSpace provides 0.dp) {
            SkinPage(Modifier.weight(1f)) {
                TopActions(fund)
                if (failure != null || offline) {
                    // The price below is still the last one that came through (spec 9 讀取失敗).
                    LoadFailed(FundDetailText.failure(offline, failure), retry = { scope.launch { store.market.refresh(listOf(symbol), inline = true) } },
                        lastUpdated = OfflineText.stamp(quote?.fetchedAt, quote?.date))
                }
                Header(fund)
                // Scrolls sideways at large font sizes, as 找 ETF's chips do: the last tab is never squeezed off.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FundDetailText.tabs.forEachIndexed { i, name -> SkinChip(name, selected = section == i, onClick = { section = i }) }
                }
                when (section) {
                    1 -> FundHoldingsContent(fund)
                    2 -> FundDividends(fund)
                    FundDetailText.VALUE_TAB -> FundValueSection(fund)
                    4 -> FundInfo(fund)
                    else -> FundTrend(fund)
                }
            }
        }
        // The main button and the DCA link, kept above the game bar.
        Column(Modifier.fillMaxWidth().drawBehind { drawRect(p.page) }.padding(top = 8.dp, bottom = barSpace), horizontalAlignment = Alignment.CenterHorizontally) {
            SkinButton("加入怪獸", onClick = { nav.push(AppRoute.HoldingForm(symbol = symbol)) })
            Box(Modifier.defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { nav.push(AppRoute.ComboAdding(symbol)) }
                .clearAndSetSemantics { contentDescription = FundDetailText.dcaSpoken(symbol) }, contentAlignment = Alignment.Center) {
                Text(FundDetailText.dcaLink(symbol), style = skinText(SkinFont.Mono(11f), p.sub))
            }
        }
    }
    reveal?.let { item ->
        DexRevealDialog(item, onDone = { reveal = null }, onOpenCard = { reveal = null; nav.push(AppRoute.DexCard(symbol)) })
    }
}

/** 看即時價, ☆ 自選 and 分享 (the iPhone's toolbar items). */
@Composable
private fun TopActions(fund: Fund) {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val on = fund.id in portfolio.favorites
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        if (FundDetailText.showsLiveQuote(keySaved, fund.id)) {
            TopAction("看即時價", "看即時價", bold = true) { openInAppBrowser(context, FundDetailText.liveQuoteURL(fund.id, fund.market)) }
        }
        TopAction(FundDetailText.favorite(on), FundDetailText.favoriteSpoken(on)) { store.data.toggleFavorite(fund.id) }
        TopAction("分享", "分享") { shareText(context, FundDetailText.shareText(fund)) }
    }
}

@Composable
private fun TopAction(text: String, spoken: String, bold: Boolean = false, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics { contentDescription = spoken }, contentAlignment = Alignment.Center) {
        Text(text, style = skinText(if (bold) SkinFont.Title(12f) else SkinFont.Mono(12f), if (bold) p.ink else p.sub))
    }
}

@Composable
private fun Header(fund: Fund) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val refreshing by store.market.refreshing.collectAsStateWithLifecycle()
    store.data.portfolio.collectAsStateWithLifecycle().value
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val quote = store.market.quote(fund.id)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(FundDetailText.codeLine(fund.id), style = skinText(SkinFont.Mono(11f), p.sub).copy(letterSpacing = 1.5.sp))
                val big = skinText(SkinFont.Big(84f), p.ink)
                BasicText(fund.id, style = big, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = big.fontSize * 0.5f, maxFontSize = big.fontSize),
                    modifier = Modifier.testTag("detail-code"))
            }
            SkinButton("圖鑑卡", onClick = { nav.push(AppRoute.DexCard(fund.id)) }, primary = false, horizontal = 16.dp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(fund.name, style = skinText(SkinFont.Title(18f), p.ink), maxLines = 2, modifier = Modifier.weight(1f, fill = false))
            SkinTag(DexSeries.of(fund).rawValue)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(quote?.let { priceText(it.price) } ?: "—", style = skinText(SkinFont.Mono(24f), p.ink))
            SkinChange(quote, size = 12f, withAmount = true, modifier = Modifier.padding(bottom = 3.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(FundDetailText.updated(quote), style = skinText(SkinFont.Mono(10f), p.sub), modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            // 怪獸會員's 到價提醒 with this code filled in; anyone else lands on its lock.
            Box(Modifier.defaultMinSize(minHeight = 48.dp).clickable(role = Role.Button) { nav.push(AppRoute.PriceAlert(fund.id)) }
                .padding(end = 8.dp).testTag("detail-price-alert"), contentAlignment = Alignment.Center) {
                Text("設到價提醒", style = skinText(SkinFont.Mono(11f), p.ink))
            }
            Box(Modifier.defaultMinSize(minHeight = 48.dp).clickable(enabled = !refreshing, role = Role.Button) {
                scope.launch { store.market.refresh(listOf(fund.id), inline = true) }
            }, contentAlignment = Alignment.Center) {
                Text(FundDetailText.refreshButton(refreshing), style = skinText(SkinFont.Mono(11f), if (refreshing) p.sub else p.ink))
            }
        }
    }
}

// MARK: - 走勢

/**
 * 走勢 (iPhone `FundTrend`): the line over the chosen range, the six facts, then 歷史績效. With no history saved and no
 * 富果 key, a year of the exchanges' adjusted closes is read once by itself and kept for this run only.
 */
@Composable
private fun FundTrend(fund: Fund) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val loader = remember(fund.id) { PriceHistoryLoader(store.history, scope) }
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val loaded by loader.history.collectAsStateWithLifecycle()
    val running by loader.running.collectAsStateWithLifecycle()
    val progress by loader.progress.collectAsStateWithLifecycle()
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableStateOf(ChartRange.YEAR) }
    val current = portfolio.histories?.get(fund.id) ?: loaded ?: PriceHistoryLoader.cached(fund.id)
    val visible = TrendMath.slice(current?.let(TrendMath::points) ?: emptyList(), range)

    LaunchedEffect(fund.id) {
        // A year without a key: paced requests the first time, from the phone's cache afterwards. With a key the person
        // asks (「更新歷史績效」), so a browse never spends their 富果 quota.
        if (store.automatic && !store.history.usesFugle && DataChecks.code(fund.id) && store.data.portfolio.value.histories?.get(fund.id) == null &&
            PriceHistoryLoader.cached(fund.id) == null && !loader.running.value && fund.id !in RunTried.trend) {
            RunTried.trend += fund.id
            loader.start(fund.id, fund, 1)
        }
    }
    DisposableEffect(loader) {
        onDispose {
            // Left part-way: the months already read stay cached, so the next visit finishes the year.
            if (loader.running.value) RunTried.trend.remove(fund.id)
            loader.cancel()
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FundFactsText.ranges.forEach { option -> SkinChip(option.label, selected = range == option, onClick = { range = option }) }
        }
        if (current != null && visible.size >= 2) {
            SkinTrendLine(visible, height = 150.dp)
            Text(FundFactsText.sourceLine(current), style = skinText(SkinFont.Mono(10f), p.sub))
        } else {
            Column(Modifier.fillMaxWidth().heightIn(min = 120.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                Text("尚無歷史資料", style = skinText(SkinFont.Title(15f), p.ink))
                if (running) SkinBar(progress, Modifier.widthIn(max = 220.dp), height = 8.dp, label = "下載進度")
                Text(FundFactsText.placeholder(running, keySaved), style = skinText(SkinFont.Body(12f), p.sub), textAlign = TextAlign.Center)
            }
        }
        FundFacts(fund)
        HistoryContent(fund.id, fund, loader)
    }
}

/** 走勢's six facts with where each comes from (iPhone `FundFacts`). */
@Composable
private fun FundFacts(fund: Fund) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val splits by store.market.splits.events.collectAsStateWithLifecycle()
    val fee = store.market.annualFees?.records?.get(fund.id)
    val snapshot = DexSnapshot.bundled
    // This phone's own figure when it has the dividends and a quote, else the bundled 圖鑑 snapshot's. Amounts announced
    // before a split are per old unit: divided by the ratios since.
    val own = portfolio.quotes[fund.id]?.price?.takeIf { it > 0 }?.let { price -> official.trailingAmount(fund.id, splits = splits)?.let { it / price * 100 } }
    val facts = FundFactsText.facts(fee, snapshot?.funds?.get(fund.id), own, official.frequency(fund.id), portfolio.components?.get(fund.id)?.components?.size)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        facts.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                pair.forEach { (value, label) ->
                    Column(Modifier.weight(1f).drawBehind { drawLine(p.line, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
                        .padding(vertical = 10.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(value, style = skinText(SkinFont.Mono(16f), p.ink))
                        Text(label, style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
            }
        }
        Text(FundFactsText.footnote(fund, fee, snapshot, own != null), style = skinText(SkinFont.Body(10f), p.sub))
    }
}

// MARK: - 持股

/** 持股 tab (iPhone `FundHoldingsContent`): the holdings, then the fund's facts. */
@Composable
private fun FundHoldingsContent(fund: Fund) {
    val store = LocalAppStore.current
    val official by store.market.official.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ComponentsContent(fund.id)
        SkinSection("基金資訊", footer = HoldingsInfoText.FOOTER) {
            DetailRows(HoldingsInfoText.rows(fund, store.market.annualFees?.records?.get(fund.id), DexSnapshot.bundled?.funds?.get(fund.id)?.aum,
                FundSizeText.source(fund), official.frequency(fund.id)))
        }
    }
}

// MARK: - 配息

/**
 * 配息 tab (iPhone `FundDividends`): 近 12 個月配息率 with how often it pays, the ex-dates with 填息 (from a year of the
 * exchanges' own closes and results, read by themselves and kept for this run), and the person's own records.
 */
@Composable
private fun FundDividends(fund: Fund) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val record = remember(fund.id) { DividendRecordLoader(store.history, scope) }
    val history by record.record.collectAsStateWithLifecycle()
    val running by record.running.collectAsStateWithLifecycle()
    val progress by record.progress.collectAsStateWithLifecycle()
    val error by record.error.collectAsStateWithLifecycle()
    val estimate by record.estimate.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    val hidden = remember { store.data.settings.getBool(AppSettings.Keys.hideAmounts) }
    val items = portfolio.dividends.filter { it.symbol == fund.id }.sortedByDescending { it.date }
    val coversYear = official.coversYear()
    val today = DataChecks.day()

    LaunchedEffect(fund.id) {
        record.show(fund.id, 1)
        record.refreshEstimate(fund.id, fund, 1)
        if (store.automatic && DataChecks.code(fund.id)) record.start(fund.id, fund, 1)
    }
    DisposableEffect(record) { onDispose { record.cancel() } }

    // Cash per unit by ex-date: the notices with an amount, then the results (which win on the same day).
    val events = official.list(fund.id).mapNotNull { n -> n.amount?.let { DividendEvent(fund.id, n.ex, it) } } + (history?.dividends ?: emptyList())
    store.market.liveQuotes.collectAsStateWithLifecycle().value // 盤中即時 prices redraw it
    val quote = store.market.quote(fund.id)
    val price: Pair<Double, String>? = if (quote != null && quote.isTWD && quote.price > 0) quote.price to quote.date
        else history?.bars?.maxByOrNull { it.date }?.takeIf { it.close > 0 }?.let { it.close to it.date }
    val listed = DividendText.listed(fund)
    // Splits: the ones read with the year's record, and the phone's list of the recent ones (amounts before a split are
    // per old unit).
    val recentSplits by store.market.splits.events.collectAsStateWithLifecycle()
    val splits = (history?.splits ?: emptyList()) + recentSplits
    val rate = if (price != null && (history != null || coversYear)) DividendMetrics.payoutRate(events, price.first, price.second, today, listed, splits) else null
    val young = DividendText.young(listed, today)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val paid = items.filter { it.status == DividendStatus.PAID }.fold(0.0) { a, d -> a + d.amount }
        SkinSection {
            SkinFormRow("官方配息頻率") { Text(DividendText.officialFrequency(official.frequency(fund.id), coversYear), style = skinText(SkinFont.Title(16f), p.ink)) }
            SkinDivider(seed = 3uL)
            SkinFormRow("你記錄的已入帳") { Text(shown(money(paid), hidden), style = skinText(SkinFont.Mono(15f), p.ink)) }
        }
        SkinSection("近 12 個月配息率", footer = DividendText.payoutNote(rate)) {
            Lines {
                when {
                    rate != null -> {
                        Text(DividendText.rateText(rate), style = skinText(SkinFont.Big(32f), p.ink))
                        Text(DividendText.frequencyLine(rate), style = skinText(SkinFont.Body(13f), p.ink))
                    }
                    running -> {
                        SkinBar(progress, height = 8.dp, label = "下載進度")
                        SubText(DividendText.LOADING)
                        OfficialPriceHistory.waitText(estimate)?.let { SubText(it, 11f) }
                    }
                    young || history != null || coversYear ->
                        Text(DividendText.noRate(young, price != null), style = skinText(SkinFont.Body(13f), p.sub))
                    else -> {
                        error?.let { ErrorText(it) }
                        Text(DividendText.NEEDS_RECORD, style = skinText(SkinFont.Body(13f), p.sub))
                        OfficialPriceHistory.waitText(estimate)?.let { SubText(it, 11f) }
                        SkinButton("讀取近一年配息", onClick = { record.start(fund.id, fund, 1) }, primary = false)
                    }
                }
            }
        }
        val lines = com.sonia.etftogo.core.analytics.DividendLine.merge(official.list(fund.id), history?.dividends ?: emptyList()).take(12)
        SkinSection("除息紀錄", footer = DividendText.TABLE_FOOTER) {
            if (lines.isEmpty()) {
                Text(DividendText.emptyTable(coversYear, official.since), style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val head = skinText(SkinFont.Mono(10f), p.sub)
                    Text("除息日", style = head, modifier = Modifier.weight(1f))
                    Text("每單位", style = head, modifier = Modifier.width(80.dp), textAlign = TextAlign.End)
                    Text("填息", style = head, modifier = Modifier.width(76.dp), textAlign = TextAlign.End)
                }
                lines.forEach { line ->
                    SkinDivider(seed = seed(line.ex))
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(line.ex.replace("-", "/"), style = skinText(SkinFont.Mono(12f), p.ink))
                            DividendText.pay(line.pay)?.let { Text(it, style = skinText(SkinFont.Body(10f), p.sub)) }
                        }
                        Text(DividendText.amount(line.amount), style = skinText(SkinFont.Mono(12f), p.ink), modifier = Modifier.width(80.dp), textAlign = TextAlign.End)
                        Text(DividendText.fill(line.ex, today, history, running), style = skinText(SkinFont.Mono(12f), p.sub), modifier = Modifier.width(76.dp), textAlign = TextAlign.End)
                    }
                }
            }
        }
        SkinButton("記錄這檔配息", onClick = { nav.push(AppRoute.DividendForm(symbol = fund.id)) }, stretch = true)
        if (access.showsAIPlan && official.list(fund.id).isNotEmpty()) {
            // The exchanges' notices listed above, explained in plain words (配息白話解讀, 會員＋AI).
            SkinButton("白話解讀", onClick = { nav.push(AppRoute.DividendExplain(fund.id)) }, primary = false, stretch = true,
                modifier = Modifier.testTag("fund-dividend-explain"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEach { item ->
                Row(Modifier.fillMaxWidth().skinCardSurface().clickable(role = Role.Button) { nav.push(AppRoute.DividendDetail(item.id.toString().uppercase())) }
                    .defaultMinSize(minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                            Text(store.market.name(item.symbol), style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1)
                        }
                        Text("${ymdText(item.date)} ${DividendText.verb(item.status)}", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                    SkinTag(item.status.rawValue, tint = when (item.status) { DividendStatus.PAID -> p.accent; DividendStatus.ANNOUNCED -> p.ink; DividendStatus.ESTIMATED -> p.sub })
                    Text("${shown(money(item.amount), hidden)} 元", style = skinText(SkinFont.Mono(13f), p.ink), maxLines = 1)
                    Text("›", style = skinText(SkinFont.Mono(14f), p.sub), modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
    }
}

// MARK: - 資訊

/** 資訊 tab (iPhone `FundInfo`): the official facts, the fund's series and risk label, and its fees. */
@Composable
private fun FundInfo(fund: Fund) {
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SkinSection("基本資料") { DetailRows(FundInfoText.basics(fund)) }
        SkinSection("系列") {
            Lines {
                Text(FundInfoText.seriesTitle(fund), style = skinText(SkinFont.Title(16f), p.ink))
                Text(FundInfoText.seriesText(fund), style = skinText(SkinFont.Body(13f), p.sub))
                MonoLink(FundInfoText.BASIS_LINK) { nav.push(AppRoute.Basis(fund.id)) }
                Text(FundInfoText.SERIES_NOTE, style = skinText(SkinFont.Body(11f), p.sub))
            }
        }
        FeesContent(fund)
    }
}
