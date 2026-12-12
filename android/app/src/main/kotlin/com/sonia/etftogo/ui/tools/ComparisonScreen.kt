package com.sonia.etftogo.ui.tools

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.AppStore
import com.sonia.etftogo.core.analytics.FeeSavings
import com.sonia.etftogo.core.game.DexSnapshot
import com.sonia.etftogo.core.game.GameState
import com.sonia.etftogo.core.game.compareFees
import com.sonia.etftogo.core.game.gameDay
import com.sonia.etftogo.core.models.ComponentSnapshot
import com.sonia.etftogo.core.models.PerformanceStats
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.ResearchMath
import com.sonia.etftogo.core.sources.AnnualFeeCatalog
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.KeyValueStore
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.data.market.OfficialPriceHistory
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinCardSurface
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.detail.ComponentsContent
import com.sonia.etftogo.ui.detail.DetailRow
import com.sonia.etftogo.ui.detail.DetailRows
import com.sonia.etftogo.ui.find.FundPickerSheet
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Base64

/** 三檔比較's codes (iPhone `ComparisonDefaults`): the saved ones, padded to at least two. */
object ComparisonDefaults {
    /** The user chose two or more funds themselves; the padded defaults do not count. */
    fun picked(saved: List<String>?): Boolean = saved.orEmpty().filter { DataChecks.code(it) }.toSet().size >= 2

    fun symbols(saved: List<String>?): List<String> {
        val result = mutableListOf<String>()
        for (code in saved.orEmpty()) if (result.size < 3 && code !in result) result += code
        if (result.size >= 2) return result
        for (code in listOf("0050", "00878", "00919", "0056", "006208")) if (result.size < 3 && code !in result) result += code
        return result
    }

    /** The pairs shown under the table (iPhone `[(0, 1), (0, 2), (1, 2)].filter { $0.1 < symbols.count }`). */
    fun pairs(count: Int): List<Pair<Int, Int>> = listOf(0 to 1, 0 to 2, 1 to 2).filter { it.second < count }

    /** The list after picking [code] for slot [index]: placed, duplicates dropped keeping the first, at most three. */
    fun set(symbols: List<String>, index: Int, code: String): List<String> {
        val list = symbols.toMutableList()
        if (index < list.size) list[index] = code else list += code
        return list.distinct().take(3)
    }

    fun loadTitle(busy: Boolean, missing: List<String>): String = if (busy) "取得中…" else "取得 ${missing.joinToString("、")} 的一年績效資料"

    const val FOOTNOTE = "總報酬率與波動度依還原日收盤價；內扣費用率為公布的年度實際總費用率；殖利率＝近一年官方每單位配息合計 ÷ 最新價。無歷史資料時用圖鑑資料。"
}

/** Total change and annualised volatility over the past year of the saved history (iPhone `PortfolioStore.yearStats`). */
object YearStats {
    data class Value(val change: Double, val volatility: Double?)

    fun of(portfolio: Portfolio, symbol: String, now: ZonedDateTime = ZonedDateTime.now(ZoneId.systemDefault())): Value? {
        val history = portfolio.histories?.get(symbol) ?: return null
        val from = DataChecks.day(now.minusYears(1).toInstant())
        val first = history.points.firstOrNull() ?: return null
        if (first.date > from) return null
        val sliced = history.copy(points = history.points.filter { it.date >= from })
        if (sliced.points.size < 20) return null
        val stats = runCatching { PerformanceStats(sliced) }.getOrNull() ?: return null
        return Value(stats.change, stats.volatility)
    }
}

/** The table's cells (iPhone `ComparisonView.table`'s value closures). */
object ComparisonCells {
    fun price(price: Double?): String = price?.let(::priceText) ?: "—"
    fun change(stats: YearStats.Value?): String = stats?.let { ChangeText.text(it.change * 100, null, ::money) } ?: "—"
    fun fee(total: Double?): String = total?.let { "${decimal(it)}%" } ?: "未收錄"
    /** The year's volatility from the saved history, else the bundled 圖鑑 figure (already in %), else 「—」. */
    fun volatility(stats: YearStats.Value?, dex: Double?): String =
        stats?.volatility?.let { "${decimal(it * 100)}%" } ?: dex?.let { "${decimal(it)}%" } ?: "—"
    /** The past year's official distributions over the latest price, else the bundled 圖鑑 figure, else 「—」. */
    fun yieldText(trailing: Double?, dex: Double?): String = (trailing ?: dex)?.let { "${decimal(it)}%" } ?: "—"
}

/**
 * 怪獸月報's 費用比較 estimate (iPhone `FeeSavingsLog`, App/Member/PocketReportView.swift): kept under
 * [FeeSavings.key] as base64 (how Android keeps a synced Data setting, see core `SyncSettings`).
 */
object FeeSavingsLog {
    fun record(portfolio: Portfolio, quote: (String) -> com.sonia.etftogo.core.models.Quote?, fees: Map<String, Double>,
               settings: KeyValueStore, now: Instant) {
        val saved = portfolio.comparison
        if (!ComparisonDefaults.picked(saved)) return
        val compared = ComparisonDefaults.symbols(saved)
        val held = mutableMapOf<String, Double>()
        for (holding in portfolio.holdings) {
            if (holding.symbol !in compared) continue
            val q = quote(holding.symbol) ?: continue
            if (!q.isTWD || !q.price.isFinite() || q.price <= 0) continue
            held[holding.symbol] = (held[holding.symbol] ?: 0.0) + holding.shares * q.price
        }
        if (held.isEmpty()) return
        val found = FeeSavings.estimate(compared, held, compared.mapNotNull { c -> fees[c]?.let { c to it } }.toMap(), gameDay(now))
        if (found.isEmpty()) return
        val old = settings.getString(FeeSavings.key)?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        val kept = FeeSavings.adding(found, FeeSavings.decode(old))
        settings.putString(FeeSavings.key, Base64.getEncoder().encodeToString(FeeSavings.encode(kept)))
    }
}

/** 三檔比較 with two funds the user picked counts toward 省費達人 (once a day) and adds the 費用比較 estimate. */
internal fun AppStore.countComparison() {
    val portfolio = data.portfolio.value
    if (!ComparisonDefaults.picked(portfolio.comparison)) return
    val now = data.now()
    data.updateGame { it.compareFees(now).first }
    val fees = AnnualFeeCatalog.bundled?.records?.mapValues { it.value.total } ?: emptyMap()
    FeeSavingsLog.record(data.portfolio.value, { market.quote(it) }, fees, data.settings, now)
}

@Composable
fun ComparisonScreen() {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val message = rememberToolMessage()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    store.market.liveQuotes.collectAsStateWithLifecycle().value
    var pair by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<Int?>(null) }
    var components by remember { mutableStateOf<String?>(null) }
    val symbols = ComparisonDefaults.symbols(portfolio.comparison)
    val pairs = ComparisonDefaults.pairs(symbols.size)
    val stats = symbols.associateWith { YearStats.of(portfolio, it) }
    val missing = symbols.filter { stats[it] == null }
    val dex = DexSnapshot.bundled?.funds

    LaunchedEffect(Unit) { store.countComparison() }

    fun save(list: List<String>) {
        val failure = store.data.update { it.copy(comparison = list.take(3)) }
        if (failure == null) store.countComparison() else message(failure)
    }

    SkinPage(testTag = "comparison") {
        ToolPageHeader("COMPARE", "三檔比較", "選最多三檔 ETF，費用與指標並排看")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (0 until 3).forEach { index ->
                Slot(index, symbols.getOrNull(index), symbols.size > 2, Modifier.weight(1f), onPick = { picking = index },
                    onRemove = { pair = 0; save(symbols.filterIndexed { i, _ -> i != index }) })
            }
        }
        SkinCard {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Spacer(Modifier.width(84.dp))
                symbols.forEach { Text(it, style = skinText(SkinFont.Title(15f), p.ink), textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp)) }
            }
            Metric("最新價", symbols) { ComparisonCells.price(store.market.quote(it)?.price) }
            Metric("總報酬率\n(1年)", symbols, color = { s -> stats[s]?.let { p.trend(ChangeText.rounded(it.change * 100)) } ?: p.dim }) {
                ComparisonCells.change(stats[it])
            }
            Metric("內扣費用率", symbols) { ComparisonCells.fee(AnnualFeeCatalog.bundled?.records?.get(it)?.total) }
            Metric("風險指標\n(年化波動度)", symbols) { ComparisonCells.volatility(stats[it], dex?.get(it)?.volatility) }
            Metric("殖利率\n(近1年)", symbols) { ComparisonCells.yieldText(store.trailingYield(it), dex?.get(it)?.yield) }
            Metric("配息頻率", symbols) { official.frequency(it) ?: "—" }
        }
        if (missing.isNotEmpty()) {
            SkinButton(ComparisonDefaults.loadTitle(busy, missing), onClick = {
                scope.launch {
                    busy = true; error = null
                    try {
                        for (code in missing) {
                            try {
                                val history = OfficialPriceHistory.load(code, store.market.fund(code), 1, store.history)
                                store.data.saveHistory(history)?.let { throw com.sonia.etftogo.core.support.AppDataError(it) }
                            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                error = "$code：${OfficialPriceHistory.message(e)}"; break
                            }
                        }
                    } finally { busy = false }
                }
            }, primary = false, stretch = true, enabled = !busy)
            error?.let { Text(it, style = skinText(SkinFont.Body(12f), FixedColors.red)) }
        }
        if (pairs.isNotEmpty()) {
            val current = pairs[minOf(pair, pairs.size - 1)]
            SkinSegmented(pairs.indices.toList(), minOf(pair, pairs.size - 1), { pair = it },
                title = { "${symbols[pairs[it].first]} × ${symbols[pairs[it].second]}" })
            OverlapPanel(symbols[current.first], symbols[current.second], portfolio.components, onComponents = { components = it })
        }
        Text(ComparisonDefaults.FOOTNOTE, style = skinText(SkinFont.Body(11f), p.sub))
    }

    picking?.let { index ->
        FundPickerSheet("選一檔 ETF", onDismiss = { picking = null }, onPick = { code ->
            picking = null
            save(ComparisonDefaults.set(symbols, index, code))
        }, excluded = symbols.toSet())
    }
    components?.let { code -> ComponentsPage(code) { components = null } }
}

@Composable
private fun Slot(index: Int, code: String?, removable: Boolean, modifier: Modifier, onPick: () -> Unit, onRemove: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    Box(modifier) {
        Column(Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).skinCardSurface()
            .clickable(role = Role.Button, onClick = onPick).semantics { contentDescription = (code?.let { "$it，" } ?: "") + "選一檔 ETF" }
            .testTag("compare-slot-$index").padding(10.dp).padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (code != null) {
                Text(code, style = skinText(SkinFont.Title(15f), p.ink))
                Text(store.market.name(code), style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1)
            } else {
                Text("＋ 加入", style = skinText(SkinFont.Title(15f), p.ink), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        if (code != null && removable) {
            Text("✕", style = skinText(SkinFont.Title(11f), p.sub), modifier = Modifier.align(Alignment.TopEnd)
                .clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = "移除 $code" }.padding(8.dp))
        }
    }
}

@Composable
private fun Metric(title: String, symbols: List<String>, color: ((String) -> Color)? = null, value: (String) -> String) {
    val p = LocalSkin.current.palette
    Column {
        SkinDivider(seed = SkinSeed.of(title))
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.width(84.dp))
            symbols.forEach { s ->
                Text(value(s), style = skinText(SkinFont.Title(14f), color?.invoke(s) ?: p.ink), textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 三檔比較's overlap between two chosen ETFs, with each one's holdings a tap away (iPhone `OverlapPanel`). */
@Composable
fun OverlapPanel(left: String, right: String, components: Map<String, ComponentSnapshot>?, onComponents: (String) -> Unit) {
    val p = LocalSkin.current.palette
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("成分股重疊 · $left × $right", style = skinText(SkinFont.Title(16f), p.ink))
            val a = components?.get(left)
            val b = components?.get(right)
            when {
                left == right -> Text("請選擇兩檔不同 ETF。", style = skinText(SkinFont.Body(13f), p.sub))
                a != null && b != null -> OverlapDetail(left, right, a, b)
                else -> Text("尚缺成分資料，無法計算重疊。點下面的成分股，可以先取得各檔的持股。", style = skinText(SkinFont.Body(13f), p.sub))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinkText("$left 成分股 ›") { onComponents(left) }
                Spacer(Modifier.weight(1f))
                LinkText("$right 成分股 ›") { onComponents(right) }
            }
        }
    }
}

/** The words of an overlap (iPhone `OverlapDetail`). */
object OverlapText {
    fun shared(a: ComponentSnapshot, b: ComponentSnapshot): Double = ResearchMath.overlap(a, b).sumOf { minOf(it.left, it.right) }
    fun rows(a: ComponentSnapshot, b: ComponentSnapshot): List<DetailRow> =
        listOf(DetailRow("共同股票", "${ResearchMath.overlap(a, b).size} 檔"), DetailRow("共同權重下限", "${decimal(shared(a, b))}%"))
    fun dates(left: String, right: String, a: ComponentSnapshot, b: ComponentSnapshot): String =
        "$left：${a.date}（揭露 ${decimal(a.totalWeight)}%）\n$right：${b.date}（揭露 ${decimal(b.totalWeight)}%）"
    const val DIFFERENT_DAYS = "公告日期不同，結果並非同日比較。"
    const val NOTE = "共同權重為各共同股票兩邊較小權重的加總，未揭露部位不推估。沒有共同股票也不表示整體風險沒有重疊。"
}

@Composable
private fun OverlapDetail(left: String, right: String, a: ComponentSnapshot, b: ComponentSnapshot) {
    val p = LocalSkin.current.palette
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DetailRows(OverlapText.rows(a, b))
        Text(OverlapText.dates(left, right, a, b), style = skinText(SkinFont.Mono(10f), p.sub))
        if (a.date != b.date) Text(OverlapText.DIFFERENT_DAYS, style = skinText(SkinFont.Body(11f), FixedColors.orange))
        Text(OverlapText.NOTE, style = skinText(SkinFont.Body(11f), p.sub))
        ResearchMath.overlap(a, b).forEach { row ->
            Row(Modifier.padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text(row.name, style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1, modifier = Modifier.weight(1f))
                Text("${decimal(row.left)}% / ${decimal(row.right)}%", style = skinText(SkinFont.Mono(11f), p.sub))
            }
        }
    }
}

@Composable
internal fun LinkText(text: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
        Text(text, style = skinText(SkinFont.Mono(12f), p.ink))
    }
}

/**
 * One ETF's holdings on a page of their own (iPhone `ComponentsView`, pushed from the overlap panel). The iPhone pushes a
 * view that is not an `AppRoute`; Android shows it over the screen with a back link, so the route list stays the iPhone's.
 */
@Composable
private fun ComponentsPage(symbol: String, onClose: () -> Unit) {
    val p = LocalSkin.current.palette
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(p.page).testTag("components-$symbol")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkText("‹ 返回", onClose)
                Text("$symbol 成分股", style = skinText(SkinFont.Title(17f), p.ink), textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(56.dp))
            }
            SkinPage { ComponentsContent(symbol) }
        }
    }
}
