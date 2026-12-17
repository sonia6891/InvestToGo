package com.sonia.etftogo.ui.pocket

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.theme
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.wanText
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.HoldingForm
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.detail.marketValue
import com.sonia.etftogo.ui.dividends.FundPickerField
import com.sonia.etftogo.ui.dividends.HoldingDividends
import com.sonia.etftogo.ui.dividends.SectionHeading
import com.sonia.etftogo.ui.dividends.SmallLink
import com.sonia.etftogo.ui.dividends.amountsHidden
import com.sonia.etftogo.ui.dividends.routeID
import com.sonia.etftogo.ui.dividends.routeUUID
import com.sonia.etftogo.ui.dividends.status
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.records.BrokerFeeRows
import com.sonia.etftogo.ui.records.EmptyCard
import com.sonia.etftogo.ui.records.RecordDateRow
import com.sonia.etftogo.ui.records.RecordError
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.records.RecordNote
import com.sonia.etftogo.ui.research.exposures
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.LocalDate
import java.time.ZoneId

/**
 * 持有明細 (iPhone `HoldingDetailView`): the holding's figures, 編輯持有 / 刪除持有, and its five latest dividend records
 * with 「查看全部」 (every record of it, by year).
 */
@Composable
fun HoldingDetailScreen(id: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val h = routeUUID(id)?.let { uuid -> portfolio.holdings.firstOrNull { it.id == uuid } }
    SkinPage(testTag = "holding-detail") {
        SkinPageTitle("持有明細")
        if (h == null) {
            EmptyCard("找不到這筆持有", "可能已被刪除。")
            return@SkinPage
        }
        val divs = HoldingDividends.records(h, portfolio.dividends)
        Summary(h, divs.filter { it.status == DividendStatus.PAID }.sumOf { it.amount }, hidden)
        error?.let { RecordError(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("編輯持有", onClick = { nav.push(AppRoute.HoldingForm(id = h.id.routeID())) }, stretch = true,
                modifier = Modifier.weight(1f).testTag("holding-edit"))
            SkinButton("刪除持有", onClick = { deleting = true }, primary = false, stretch = true, modifier = Modifier.weight(1f).testTag("holding-delete"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionHeading("配息紀錄", Modifier.weight(1f))
                if (divs.isNotEmpty()) SmallLink("查看全部 ›", { nav.push(AppRoute.HoldingDividends(h.id.routeID())) }, Modifier.testTag("holding-dividends-all"))
            }
            SkinCard {
                if (divs.isEmpty()) Text("還沒有這檔的配息紀錄。", style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
                divs.take(5).forEachIndexed { index, item ->
                    if (index > 0) SkinDivider(seed = (20 + index).toULong())
                    DividendLine(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) }
                }
            }
            SkinButton("＋ 記錄這檔配息", onClick = { nav.push(AppRoute.DividendForm(symbol = h.symbol, holding = h.id.routeID())) }, primary = false,
                stretch = true, modifier = Modifier.fillMaxWidth().testTag("holding-dividend-add"))
        }
    }
    if (deleting && h != null) {
        AlertDialog(onDismissRequest = { deleting = false },
            title = { Text("刪除這筆持有？配息紀錄會保留。") },
            confirmButton = {
                TextButton({
                    deleting = false
                    val result = store.data.removeHolding(h)
                    if (result == null) nav.back() else error = result
                }, Modifier.testTag("holding-delete-confirm")) { Text("確認刪除", color = FixedColors.red) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    }
}

@Composable
private fun Summary(h: Holding, received: Double, hidden: Boolean) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val fund = Allocation.fund(h, store.data.funds)
    val value = store.marketValue(h)
    val gain = value?.let { it - h.cost }
    val pct = gain?.let { if (h.cost > 0 && it.isFinite()) it / h.cost * 100 else null }
    SkinCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(h.symbol, style = skinText(SkinFont.Big(24f), p.ink), maxLines = 1)
                    Text(h.name, style = skinText(SkinFont.Title(14f), p.ink), maxLines = 1)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        fund.market?.let { SkinTag(if (it == "TPEx") "台灣上櫃" else "台灣上市") }
                        SkinTag(if (store.market.isETF(h.symbol)) fund.theme else "非 ETF（舊紀錄）")
                    }
                    if (h.broker.isNotEmpty()) Text(h.broker, style = skinText(SkinFont.Body(11f), p.sub))
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(value?.let { shown(money(it), hidden) } ?: "—", style = skinText(SkinFont.Big(22f), p.ink), maxLines = 1)
                    if (gain != null && pct != null) Column(Modifier.testTag("holding-gain")) { TrendLabel(pct, gain, hidden, 12f) }
                }
            }
            SkinDivider(seed = 11uL)
            Row {
                Stat("持有股數", "${decimal(h.shares)} 股", null, Modifier.weight(1f))
                Stat("平均成本", priceText(h.unitCost), "(含手續費)", Modifier.weight(1f))
                Stat("市值", value?.let { shown(money(it), hidden) } ?: "—", store.market.quote(h.symbol)?.let { "(${priceText(it.price)}/股)" }, Modifier.weight(1f))
            }
            SkinDivider(seed = 12uL)
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("未實現損益", style = skinText(SkinFont.Body(11f), p.sub))
                    if (gain != null && pct != null) Column(Modifier.testTag("holding-unrealized")) { TrendLabel(pct, gain, hidden, 14f) }
                    else Text(if (gain == null) "尚缺報價" else "—", style = skinText(SkinFont.Mono(14f), p.sub))
                }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinImage(SkinArtName.DIVIDENDS, Modifier.size(34.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("已領配息", style = skinText(SkinFont.Body(11f), p.sub))
                        Text(shown(money(received), hidden), style = skinText(SkinFont.Mono(14f), p.ink))
                    }
                }
            }
            h.purchaseDate?.let { Text("購入日期 ${ymdText(it)}", style = skinText(SkinFont.Body(11f), p.sub)) }
        }
    }
}

@Composable
private fun Stat(title: String, value: String, detail: String?, modifier: Modifier) {
    val p = LocalSkin.current.palette
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = skinText(SkinFont.Body(11f), p.sub))
        Text(value, style = skinText(SkinFont.Mono(14f), p.ink), maxLines = 1)
        if (detail != null) Text(detail, style = skinText(SkinFont.Body(10f), p.sub))
    }
}

/** A record in 持有明細: 「2026/11」, 現金股利, its status, the amount and the amount per unit. */
@Composable
private fun DividendLine(item: Dividend, hidden: Boolean, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    val day = item.date.atZone(ZoneId.systemDefault())
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp)
        .semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("%d/%02d".format(day.year, day.monthValue), style = skinText(SkinFont.Mono(13f), p.ink), modifier = Modifier.width(72.dp))
        Text("現金股利", style = skinText(SkinFont.Body(13f), p.ink))
        SkinTag(item.status.rawValue, tint = p.status(item.status))
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(shown(money(item.amount), hidden), style = skinText(SkinFont.Mono(13f), p.ink))
            item.perShare?.let { Text("(${decimal(it)}/股)", style = skinText(SkinFont.Body(10f), p.sub)) }
        }
        Text("›", style = skinText(SkinFont.Mono(14f), p.sub), modifier = Modifier.clearAndSetSemantics {})
    }
}

/**
 * 新增持有 / 編輯持有 (iPhone `HoldingFormView`): the fund (code or name), the name when the list has none, shares, the total
 * cost, the purchase day and the broker with its fee. A holding kept from before the app was ETF-only can still be saved
 * under its own code. Deleting goes back to 怪獸, since the detail page under the form has nothing left to show.
 */
@Composable
fun HoldingFormScreen(route: AppRoute.HoldingForm) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val confirm = rememberConfirm()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val existing = routeUUID(route.id)?.let { uuid -> store.data.portfolio.value.holdings.firstOrNull { it.id == uuid } }
    val start = remember {
        existing?.let { HoldingForm.of(it) }
            ?: HoldingForm(route.symbol ?: "", store.data.funds.firstOrNull { it.id == route.symbol }?.name ?: "", "", "", "")
    }
    var symbol by remember { mutableStateOf(start.symbol) }
    var name by remember { mutableStateOf(start.name) }
    var shares by remember { mutableStateOf(start.shares) }
    var total by remember { mutableStateOf(start.total) }
    var broker by remember { mutableStateOf(start.broker) }
    val openedDate = remember { existing?.purchaseDate ?: store.data.now() }
    var date by remember { mutableStateOf(openedDate) }
    var rate by remember { mutableStateOf(SellCosts.rate(start.broker, store.data.settings)) }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val form = HoldingForm(symbol, name, shares, total, broker, existing)
    fun save() {
        when (val result = form.build(store.data.funds, date, openedDate)) {
            is HoldingForm.Result.Error -> error = result.text
            is HoldingForm.Result.Ok -> {
                SellCosts.remember(rate, broker, store.data.settings)
                val failure = store.data.saveHolding(result.holding, logBuy = existing == null)
                if (failure == null) { confirm(null); nav.back() } else error = failure
            }
        }
    }
    SkinPage(testTag = "holding-form") {
        SkinPageTitle(if (existing == null) "新增持有" else "編輯持有")
        SkinSection("搜尋 ETF 代號、名稱") {
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FundPickerField(symbol, { value ->
                    symbol = value
                    store.data.funds.firstOrNull { it.id == value.trim().uppercase() }?.let { name = it.name }
                }, "holding-symbol")
                RecordField(name, { name = it }, "名稱（清單沒有時填寫）", Modifier.fillMaxWidth(), tag = "holding-name")
            }
        }
        SkinSection {
            SkinFormRow("持有股數") { RecordField(shares, { shares = it }, "1,000 股 = 1 張", unit = "股", number = true, tag = "holding-shares") }
            SkinDivider(seed = 1uL)
            SkinFormRow("總成本（含手續費）") { RecordField(total, { total = it }, "實際付出金額", unit = "元", number = true, tag = "holding-cost") }
            SkinDivider(seed = 2uL)
            RecordDateRow("購入日期", date, { date = it }, "holding-date", latest = LocalDate.now(ZoneId.systemDefault()))
            SkinDivider(seed = 3uL)
            BrokerFeeRows(broker, { broker = it }, rate, { rate = it }, store.data.settings, portfolio.holdings.map { it.broker }, "holding-broker")
        }
        form.averageText?.let { Text(it, style = skinText(SkinFont.Body(12f), p.sub)) }
        error?.let { RecordError(it, "holding-error") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("取消", onClick = { nav.back() }, primary = false, stretch = true, modifier = Modifier.weight(1f))
            SkinButton(if (existing == null) "儲存" else "儲存更新", onClick = ::save, stretch = true, modifier = Modifier.weight(1f).testTag("save-holding"))
        }
        if (existing != null) {
            SkinButton("刪除持有", onClick = { deleting = true }, primary = false, stretch = true, modifier = Modifier.fillMaxWidth().testTag("holding-form-delete"))
        }
        RecordNote("輸入 1,000 股代表 1 張。總成本請填實際付出的台幣金額（含手續費），會換算成平均成本。")
    }
    if (deleting && existing != null) {
        AlertDialog(onDismissRequest = { deleting = false },
            title = { Text("刪除這筆持有？配息紀錄會保留。") },
            confirmButton = {
                TextButton({
                    deleting = false
                    val result = store.data.removeHolding(existing)
                    if (result == null) nav.open(Feature.POCKET) else error = result
                }, Modifier.testTag("holding-form-delete-confirm")) { Text("確認刪除", color = FixedColors.red) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    }
}

/**
 * 資產配置 (iPhone `AllocationSection` on its page): 類型分類, 產業分佈 or 持股透視, a reminder when two codes make most of
 * the pocket (not a judgement of either fund), and 券商帳戶.
 */
@Composable
fun AllocationScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var tab by remember { mutableIntStateOf(0) }
    val holdings = portfolio.holdings
    val useValue = PortfolioSummary.of(holdings, portfolio.dividends) { store.marketValue(it) }.marketValue != null
    fun value(h: Holding): Double = if (useValue) store.marketValue(h) ?: 0.0 else h.cost
    fun fund(h: Holding) = Allocation.fund(h, store.data.funds)
    val total = holdings.sumOf { value(it) }
    val bySymbol = makeSlices(holdings, { it.symbol }, { value(it) })
    val center = (if (useValue) "總市值" else "總成本") to shown(wanText(total), hidden)
    SkinPage(testTag = "allocation") {
        SkinPageTitle("資產配置")
        SkinSegmented((0..2).toList(), tab, { tab = it }, { Allocation.tabs[it] }, tag = { "allocation-tab-$it" })
        SkinCard {
            when (tab) {
                0 -> {
                    val rows = makeSlices(holdings, { fund(it).theme }, { value(it) })
                    if (rows.isEmpty()) EmptyLine() else DonutChart(rows, center, hidden) { themeColor(it.label) }
                }
                1 -> {
                    val rows = makeSlices(holdings, { Allocation.industryKey(fund(it)) }, { value(it) })
                    if (rows.isEmpty()) EmptyLine() else DonutChart(rows, center, hidden)
                }
                else -> {
                    val rows = store.exposures()
                    if (rows.isEmpty()) {
                        Text("需要持有 ETF 的成分股資料。到 ETF 詳情 › 持股 更新成分股後，這裡會合併計算。", style = skinText(SkinFont.Body(13f), p.sub))
                    } else {
                        BarList(rows.take(8).mapIndexed { i, row -> Slice(row.name, row.value, i) })
                    }
                    SmallLink("查看持股透視 ›", { nav.push(AppRoute.Exposure) }, Modifier.padding(top = 4.dp).testTag("allocation-exposure"))
                }
            }
            Text(Allocation.note(useValue, tab), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(top = 10.dp))
        }
        if (Allocation.concentrated(bySymbol, total)) {
            SkinCard(Modifier.clickable(role = Role.Button) { nav.push(AppRoute.Overview) }.testTag("allocation-concentration")) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SkinTag("提醒")
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("前二大持股占比 ${decimal(Allocation.topTwo(bySymbol, total))}%", style = skinText(SkinFont.Title(14f), p.ink))
                        Text("各檔占比可在資產總覽查看", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                    Text("›", style = skinText(SkinFont.Mono(16f), p.sub), modifier = Modifier.clearAndSetSemantics {})
                }
            }
        }
        val brokers = Allocation.brokers(holdings)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeading("券商帳戶", subtitle = "依券商整理持有")
            if (brokers.isEmpty()) EmptyCard("還沒有券商帳戶", "新增持有時填入券商，或匯入券商庫存 CSV。")
            brokers.forEach { b ->
                SkinCard {
                    Row(Modifier.defaultMinSize(minHeight = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(b.name, style = skinText(SkinFont.Title(14f), p.ink), maxLines = 1, modifier = Modifier.weight(1f))
                        Text("${b.count} 筆 · 成本 ${shown(money(b.cost), hidden)}", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
            }
            SkinCard {
                SkinLinkRow("匯入券商庫存", "所有券商 CSV 欄位對應與預覽", { nav.push(AppRoute.Broker) }, Modifier.testTag("allocation-broker"))
            }
        }
    }
}

@Composable
private fun EmptyLine() {
    val p = LocalSkin.current.palette
    Text("還沒有持有紀錄。", style = skinText(SkinFont.Body(13f), p.sub))
}

