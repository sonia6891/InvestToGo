package com.sonia.etftogo.ui.research

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.ExposureRow
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.ResearchMath
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.data.market.failureText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinBar
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.IndustryBreakdown
import com.sonia.etftogo.ui.detail.automatic
import com.sonia.etftogo.ui.detail.holdingsSupported
import com.sonia.etftogo.ui.detail.isBondFund
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.detail.refreshComponents
import com.sonia.etftogo.ui.member.MemberLock
import com.sonia.etftogo.ui.shell.LocalAppStore
import com.sonia.etftogo.ui.tools.LinkText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** 持股透視's words and figures (iPhone `ExposureView`, App/ResearchViews.swift). */
object ExposureLogic {
    /** The 產業分布 tab, which 會員's tool list opens the page on (iPhone `ExposureView.industryTab`). */
    const val INDUSTRY_TAB = 2
    val tabs = listOf("持股集中度", "重疊成分", "產業分布")
    const val SUBTITLE = "持股集中度、重疊成分與產業分布"

    /** Two held ETFs and what they share: how many stocks, and the smaller weight of each added up (%). */
    data class OverlapPair(val left: String, val right: String, val count: Int, val weight: Double)

    fun pairs(holdings: List<Holding>, components: Map<String, ComponentSnapshot>?): List<OverlapPair> {
        val symbols = holdings.map { it.symbol }.toSet().sorted().filter { components?.get(it) != null }
        val result = mutableListOf<OverlapPair>()
        for (i in symbols.indices) for (j in symbols.indices) {
            if (j <= i) continue
            val a = components?.get(symbols[i]) ?: continue
            val b = components[symbols[j]] ?: continue
            val shared = ResearchMath.overlap(a, b)
            result += OverlapPair(symbols[i], symbols[j], shared.size, shared.sumOf { minOf(it.left, it.right) })
        }
        return result.sortedByDescending { it.weight }
    }

    /** One slice per code, its amount added up, zero left out, largest first (iPhone `makeSlices`). */
    fun slices(holdings: List<Holding>, value: (Holding) -> Double): List<Pair<String, Double>> {
        val totals = linkedMapOf<String, Double>()
        for (h in holdings) totals[h.symbol] = (totals[h.symbol] ?: 0.0) + value(h)
        return totals.filter { it.value > 0 }.toList().sortedByDescending { it.second }
    }

    /** Held ETFs still without holdings (iPhone `holdingsToFetch`). */
    fun toFetch(portfolio: Portfolio, isETF: (String) -> Boolean, isBond: (String) -> Boolean): List<String> =
        portfolio.holdings.map { it.symbol }.toSet().sorted().filter { portfolio.components?.get(it) == null && isETF(it) && !isBond(it) }

    fun loadTitle(busy: Boolean, count: Int): String = if (busy) "取得中…" else "取得 $count 檔持有 ETF 的成分股"

    fun topShareSubtitle(top: List<ExposureRow>, base: Double): String = "合計 ${decimal(top.sumOf { it.value } / base * 100)}%"

    fun topFooter(covered: Int, held: Int): String =
        "比重＝透過 ETF 間接持有加上直接持有的金額 ÷ 你的台幣持有市值；納入 $covered／$held 筆持有。不同 ETF 可能使用不同公告日期。"

    /** The line beside each held ETF in 各檔成分股 (iPhone `statusText`). */
    fun status(snapshot: ComponentSnapshot?, bond: Boolean, failure: String?, supported: Boolean, keySaved: Boolean): String = when {
        snapshot != null -> "已取得・資料日 ${snapshot.date}"
        bond -> "債券型，沒有股票成分"
        failure != null -> failure
        supported -> "可從投信官網取得"
        keySaved -> "用富果金鑰取得"
        else -> "需要富果金鑰"
    }

    fun share(value: Double): String = "${decimal(value * 100)}%"

    const val BY_FUND_FOOTER = "取得持有 ETF 的成分股後，會改為顯示背後的個股與前十大持股。"
    const val OVERLAP_FOOTER = "重疊權重下限＝共同成分在兩檔 ETF 權重的較小值加總。沒有共同股票也不表示整體風險沒有重疊。"
    const val OVERLAP_EMPTY = "至少需要兩檔持有 ETF 的成分資料才能比較重疊。"
    const val STATUS_FOOTER = "元大、國泰、富邦、群益、復華、中信的 ETF 直接讀投信官網；其他投信要用富果金鑰。債券型 ETF 沒有股票成分。"
    /** What a non-member sees behind the lock: a fixed sample, never the person's own holdings. */
    val OVERLAP_PREVIEW = listOf("台積電" to 2, "鴻海" to 2, "聯發科" to 2)
}

/** Whether this run already fetched the six companies' holdings by itself (iPhone `ExposureView.tried`). */
private object ExposureRun { var tried = false }

/** Look-through exposure with directly held stocks merged in, priced as the holdings' market value. */
internal fun AppStore.exposures(): List<ExposureRow> = ResearchMath.exposures(data.portfolio.value, emptySet()) { market.quote(it) }

/**
 * 持股透視 (iPhone `ExposureView`): 持股集中度 (free), 重疊成分 and 產業分布 (怪獸會員), and how far each held ETF's
 * holdings have come. [tab] picks the tab it opens on (0 持股集中度, [ExposureLogic.INDUSTRY_TAB] 產業分布).
 */
@Composable
fun ExposureScreen(tab: Int = 0) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val keySaved by store.market.keys.saved.collectAsStateWithLifecycle()
    store.market.liveQuotes.collectAsStateWithLifecycle().value
    store.market.catalog.collectAsStateWithLifecycle().value
    var selected by rememberSaveable { mutableStateOf(tab) }
    var busy by remember { mutableStateOf(false) }
    val failures = remember { mutableStateMapOf<String, String>() }
    val toFetch = ExposureLogic.toFetch(portfolio, { store.market.isETF(it) }, { store.isBondFund(it) })
    val missing = toFetch.filter { keySaved || store.holdingsSupported(it) }

    suspend fun load(symbols: List<String>) {
        busy = true
        try {
            for (symbol in symbols) {
                try { store.refreshComponents(symbol); failures.remove(symbol) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { failures[symbol] = failureText(e) }
            }
        } finally { busy = false }
    }

    // Once per run: the held ETFs of the six companies with nothing saved, without a tap (public pages, no key).
    LaunchedEffect(Unit) {
        if (!store.automatic || ExposureRun.tried || busy) return@LaunchedEffect
        val supported = toFetch.filter { store.holdingsSupported(it) }
        if (supported.isEmpty()) return@LaunchedEffect
        ExposureRun.tried = true
        load(supported)
    }

    SkinPage(testTag = "exposure") {
        Text(ExposureLogic.SUBTITLE, style = skinText(SkinFont.Body(10f), p.sub), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        SkinSegmented(ExposureLogic.tabs.indices.toList(), selected, { selected = it }, title = { ExposureLogic.tabs[it] },
            tag = { "exposure-tab-$it" })
        when (selected) {
            1 -> MemberLock(MemberFeature.OVERLAP, preview = { OverlapPreview() }) { Overlaps(portfolio) }
            ExposureLogic.INDUSTRY_TAB -> IndustryBreakdown()
            else -> Concentration(portfolio)
        }
        if (missing.isNotEmpty()) {
            SkinButton(ExposureLogic.loadTitle(busy, missing.size), onClick = { scope.launch { load(missing) } }, primary = false, stretch = true,
                enabled = !busy)
        }
        val held = portfolio.holdings.map { it.symbol }.toSet().sorted().filter { store.market.isETF(it) }
        if (held.isEmpty()) {
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("還沒有持有的 ETF", style = skinText(SkinFont.Title(16f), p.ink))
                    Text("新增持有後，這裡會依持有的 ETF 成分股，算出背後的個股集中度與重疊。", style = skinText(SkinFont.Body(12f), p.sub))
                    SkinButton("新增持有", onClick = { nav.push(AppRoute.HoldingForm()) }, horizontal = 24.dp)
                }
            }
        } else {
            SkinSection("各檔成分股", footer = ExposureLogic.STATUS_FOOTER) {
                held.forEachIndexed { index, code ->
                    if (index > 0) SkinDivider(seed = SkinSeed.of(code))
                    SkinFormRow(code, subtitle = store.market.name(code)) {
                        Text(ExposureLogic.status(portfolio.components?.get(code), store.isBondFund(code), failures[code], store.holdingsSupported(code), keySaved),
                            style = skinText(SkinFont.Body(12f), if (failures[code] == null) p.ink else FixedColors.red), textAlign = TextAlign.End)
                    }
                }
            }
            val needsKey = held.any { portfolio.components?.get(it) == null && !store.isBondFund(it) && !store.holdingsSupported(it) }
            if (!keySaved && needsKey) LinkText("前往行情連線，存富果金鑰 ›") { nav.push(AppRoute.Connection) }
            LinkText("新增持有 ›") { nav.push(AppRoute.HoldingForm()) }
        }
    }
}

@Composable
private fun Concentration(portfolio: Portfolio) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val rows = store.exposures()
    if (rows.isEmpty()) {
        val slices = ExposureLogic.slices(portfolio.holdings) { store.marketValue(it) ?: it.cost }
        val total = maxOf(slices.sumOf { it.second }, 0.000001)
        SkinSection("ETF 集中度", footer = ExposureLogic.BY_FUND_FOOTER) {
            if (slices.isEmpty()) Text("還沒有持有紀錄。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
            slices.forEachIndexed { index, (code, amount) ->
                if (index > 0) SkinDivider(seed = index.toULong())
                ShareRow(null, code, store.market.name(code), amount / total)
            }
        }
    } else {
        val total = portfolio.holdings.sumOf { store.marketValue(it) ?: 0.0 }
        val base = maxOf(total, 1.0)
        val top = rows.take(10)
        val covered = portfolio.holdings.count { store.market.quote(it.symbol)?.isTWD == true && portfolio.components?.get(it.symbol) != null }
        SkinSection("前十大持股", subtitle = ExposureLogic.topShareSubtitle(top, base), footer = ExposureLogic.topFooter(covered, portfolio.holdings.size)) {
            top.forEachIndexed { index, row ->
                if (index > 0) SkinDivider(seed = index.toULong())
                ShareRow(index + 1, row.name, row.funds.sorted().joinToString("、"), row.value / base)
            }
        }
    }
}

@Composable
private fun Overlaps(portfolio: Portfolio) {
    val p = LocalSkin.current.palette
    val list = ExposureLogic.pairs(portfolio.holdings, portfolio.components)
    SkinSection(footer = ExposureLogic.OVERLAP_FOOTER) {
        if (list.isEmpty()) Text(ExposureLogic.OVERLAP_EMPTY, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
        list.forEachIndexed { index, pair ->
            if (index > 0) SkinDivider(seed = (index + 1).toULong())
            Row(Modifier.defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${pair.left} × ${pair.right}", style = skinText(SkinFont.Title(15f), p.ink), modifier = Modifier.weight(1f))
                Text("共同 ${pair.count} 檔", style = skinText(SkinFont.Body(11f), p.sub))
                Text("${decimal(pair.weight)}%", style = skinText(SkinFont.Mono(14f), p.ink), textAlign = TextAlign.End, modifier = Modifier.width(64.dp))
            }
        }
    }
}

@Composable
private fun OverlapPreview() {
    val p = LocalSkin.current.palette
    SkinSection {
        ExposureLogic.OVERLAP_PREVIEW.forEach { (name, count) ->
            SkinFormRow(name) { Text("共同 $count 檔", style = skinText(SkinFont.Body(12f), p.sub)) }
        }
    }
}

/** A name, an optional line under it, its share as a percentage and a bar (iPhone `ShareRow`). */
@Composable
private fun ShareRow(rank: Int?, name: String, detail: String?, share: Double) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rank != null) Text("$rank", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.width(18.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = skinText(SkinFont.Body(14f), p.ink), maxLines = 1)
                if (!detail.isNullOrEmpty() && detail != name) Text(detail, style = skinText(SkinFont.Body(10f), p.sub), maxLines = 1)
            }
            Text(ExposureLogic.share(share), style = skinText(SkinFont.Mono(14f), p.ink))
        }
        SkinBar(share, height = 8.dp, label = name)
    }
}
