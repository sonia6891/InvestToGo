package com.sonia.etftogo.ui.records

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.models.Trade
import com.sonia.etftogo.core.models.TradeAction
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.data.applyTrade
import com.sonia.etftogo.data.removeTrade
import com.sonia.etftogo.data.replaceTrade
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.data.undoable
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 交易紀錄 (iPhone `TradesView` + `TradeLogSection`, `AppRoute.trades` / `tradesMonth`): 新增紀錄, three filters and one
 * line per entry, newest first; a line opens 交易明細. With [month], only that Taipei month (定投紀錄 opens it).
 */
@Composable
fun TradesScreen(month: YearMonth? = null) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.data.settings.getBool(AppSettings.Keys.hideAmounts)
    var symbol by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("") }
    var broker by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Trade?>(null) }
    var editing by remember { mutableStateOf<Trade?>(null) }

    editing?.let { trade ->
        BackHandler { editing = null }
        TradeFormScreen(trade, onDone = { editing = null; selected = null })
        return
    }

    val all = TradeLog.inMonth(portfolio.trades ?: emptyList(), month)
    val items = TradeLog.filtered(all, symbol, action, broker)
    SkinPage(testTag = "trades") {
        SkinPageTitle(TradeLog.title(month))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            SkinButton("＋ 新增紀錄", onClick = { nav.push(AppRoute.TradeForm) }, modifier = Modifier.testTag("trades-add"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RecordFilterMenu("全部標的", symbol, TradeLog.symbols(all), { symbol = it }, Modifier.weight(1f), "trades-filter-symbol")
            RecordFilterMenu("全部類型", action, TradeLog.actions, { action = it }, Modifier.weight(1f), "trades-filter-action")
            RecordFilterMenu("全部券商", broker, TradeLog.brokers(all), { broker = it }, Modifier.weight(1f), "trades-filter-broker")
        }
        if (items.isEmpty()) {
            EmptyCard(TradeLog.emptyTitle(month), TradeLog.emptyDetail)
        } else {
            SkinCard {
                TradeLine("日期", "標的", "類型", "股數", "金額", header = true)
                items.forEach { trade ->
                    SkinDivider(seed = SkinSeed.of(trade.id.toString()))
                    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { selected = trade }
                        .testTag("trade-row").padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val tone = when (TradeLog.tone(trade.action)) {
                            TradeLog.Tone.ACCENT -> p.accent
                            TradeLog.Tone.INK -> p.ink
                            TradeLog.Tone.SUB -> p.sub
                        }
                        Text(ymdText(trade.date), style = skinText(SkinFont.Mono(11f), p.ink), modifier = Modifier.width(78.dp))
                        Text(trade.symbol, style = skinText(SkinFont.Title(12f), p.ink), modifier = Modifier.width(56.dp))
                        Text(trade.action.rawValue, style = skinText(SkinFont.Title(12f), tone), modifier = Modifier.width(34.dp))
                        Spacer(Modifier.weight(1f))
                        Text(decimal(trade.shares), style = skinText(SkinFont.Mono(11f), p.ink), textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
                        Text(shown(money(trade.total), hidden), style = skinText(SkinFont.Mono(12f), p.ink), textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
                    }
                }
            }
        }
        RecordNote(TradeLog.footnote)
    }
    selected?.let { trade -> TradeDetailSheet(trade, onClose = { selected = null }, onEdit = { editing = trade }) }
}

@Composable
private fun TradeLine(a: String, b: String, c: String, d: String, e: String, header: Boolean) {
    val p = LocalSkin.current.palette
    val style = skinText(SkinFont.Body(10f), p.sub)
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(a, style = style, modifier = Modifier.width(78.dp)); Text(b, style = style, modifier = Modifier.width(56.dp))
        Text(c, style = style, modifier = Modifier.width(34.dp)); Spacer(Modifier.weight(1f))
        Text(d, style = style, textAlign = TextAlign.End, modifier = Modifier.width(52.dp))
        Text(e, style = style, textAlign = TextAlign.End, modifier = Modifier.width(72.dp))
    }
}

/** A card saying there is nothing here yet (iPhone `PocketEmptyCard`). */
@Composable
fun EmptyCard(title: String, detail: String, modifier: Modifier = Modifier) {
    val p = LocalSkin.current.palette
    SkinCard(modifier) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = skinText(SkinFont.Title(15f), p.ink))
            Text(detail, style = skinText(SkinFont.Body(12f), p.sub), textAlign = TextAlign.Center)
        }
    }
}

/** A title and its value on one line (iPhone `PocketValueLine`). */
@Composable
fun ValueLine(title: String, value: String, valueColor: androidx.compose.ui.graphics.Color? = null) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.weight(1f))
        Text(value, style = skinText(SkinFont.Mono(13f), valueColor ?: p.ink), textAlign = TextAlign.End, maxLines = 2)
    }
}

/** 交易明細 (iPhone `TradeDetailSheet`): the entry's figures; 編輯 for a 買進 or 賣出; 刪除紀錄 (with 同時還原持有). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TradeDetailSheet(trade: Trade, onClose: () -> Unit, onEdit: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    var confirm by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canUndo = undoable(trade.action)
    fun delete(restore: Boolean) {
        confirm = false
        val result = store.data.removeTrade(trade, restoreHolding = restore)
        if (result == null) onClose() else error = result
    }
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.page) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp).testTag("trade-detail"),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("交易明細", style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.weight(1f))
                TextButton(onClose) { Text("完成", style = skinText(SkinFont.Title(15f), p.accent)) }
            }
            SkinSection {
                ValueLine("標的", "${trade.symbol} ${trade.name}")
                SkinDivider(seed = 1uL); ValueLine("類型", trade.action.rawValue)
                SkinDivider(seed = 2uL); ValueLine("日期", ymdText(trade.date))
                SkinDivider(seed = 3uL); ValueLine("股數", "${decimal(trade.shares)} 股")
                SkinDivider(seed = 4uL); ValueLine("金額", "${money(trade.total)} 元")
                if (trade.shares > 0) { SkinDivider(seed = 5uL); ValueLine("每股", priceText(trade.total / trade.shares)) }
                trade.realized?.let { realized ->
                    SkinDivider(seed = 6uL)
                    val cost = trade.total - realized
                    val text = if (cost > 0 && realized.isFinite()) ChangeText.text(realized / cost * 100, realized, ::money)
                        else "${if (realized > 0) "▲" else if (realized < 0) "▼" else "－"} ${money(Math.abs(realized))}"
                    SkinFormRow("已實現損益") { Text(text, style = skinText(SkinFont.Mono(13f), p.trend(realized))) }
                }
                if (trade.broker.isNotEmpty()) { SkinDivider(seed = 7uL); ValueLine("券商", trade.broker) }
            }
            error?.let { RecordError(it) }
            if (canUndo) SkinButton("編輯", onClick = onEdit, stretch = true, modifier = Modifier.testTag("trade-edit"))
            SkinButton("刪除紀錄", onClick = { confirm = true }, primary = false, stretch = true, modifier = Modifier.testTag("trade-delete"))
            RecordNote(TradeLog.detailNote(trade.action))
        }
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false },
            title = { Text(TradeLog.deleteTitle) },
            text = { Text(TradeLog.restoreNote(trade)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (canUndo) {
                        TextButton({ delete(true) }, Modifier.testTag("trade-delete-restore")) { Text("同時還原持有", color = com.sonia.etftogo.ui.design.FixedColors.red) }
                        TextButton({ delete(false) }, Modifier.testTag("trade-delete-only")) { Text("只刪除紀錄", color = com.sonia.etftogo.ui.design.FixedColors.red) }
                    } else {
                        TextButton({ delete(false) }, Modifier.testTag("trade-delete-confirm")) { Text("確認刪除", color = com.sonia.etftogo.ui.design.FixedColors.red) }
                    }
                }
            },
            dismissButton = { TextButton({ confirm = false }) { Text("取消") } })
    }
}

/**
 * 新增／編輯交易紀錄 (iPhone `TradeFormView`, `AppRoute.tradeForm`): 買進 or 賣出, the code, date, shares, amount and the
 * broker with its fee. Editing reverses the old entry and applies the new one in one write.
 */
@Composable
fun TradeFormScreen(editing: Trade? = null, onDone: (() -> Unit)? = null) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val confirm = rememberConfirm()
    val data = store.data
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    var sell by remember { mutableStateOf(editing?.action == TradeAction.SELL) }
    var symbol by remember { mutableStateOf(editing?.symbol ?: "") }
    var date by remember { mutableStateOf(editing?.date ?: Instant.now()) }
    var shares by remember { mutableStateOf(editing?.let { TradeLog.sharesText(it.shares) } ?: "") }
    var amount by remember { mutableStateOf(editing?.let { TradeLog.amountText(it.total) } ?: "") }
    var broker by remember { mutableStateOf(editing?.broker ?: "") }
    var rate by remember { mutableStateOf(SellCosts.rate(editing?.broker ?: "", data.settings)) }
    var error by remember { mutableStateOf<String?>(null) }
    fun close() { if (onDone != null) onDone() else nav.back() }
    fun save() {
        error = null
        val numbers = TradeLog.parse(shares, amount) ?: run { error = TradeLog.missingNumbers; return }
        SellCosts.remember(rate, broker, data.settings)
        val action = if (sell) TradeAction.SELL else TradeAction.BUY
        val code = symbol.trim().uppercase()
        val firm = broker.trim()
        val result = if (editing != null) data.replaceTrade(editing, action, code, date, numbers.first, numbers.second, firm)
            else data.applyTrade(action, code, date, numbers.first, numbers.second, firm, logBuy = true)
        if (result == null) { confirm(null); close() } else error = result
    }
    val code = symbol.trim().uppercase()
    val known = data.funds.firstOrNull { it.id == code }
    val matches = if (code.isEmpty() || known != null) emptyList()
        else data.funds.filter { it.id.startsWith(code) || it.name.contains(symbol.trim()) }.take(5)
    SkinPage(testTag = "trade-form") {
        SkinPageTitle(TradeLog.formTitle(editing != null))
        SkinSegmented(listOf(false, true), sell, { sell = it }, { if (it) "賣出" else "買進" }, tag = { if (it) "trade-kind-sell" else "trade-kind-buy" })
        SkinSection("ETF 代號") {
            RecordField(symbol, { symbol = it }, "例如 0050 或 00878", Modifier.fillMaxWidth(), tag = "trade-symbol")
            known?.let { Text(it.name, style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(top = 4.dp)) }
            matches.forEach { fund ->
                Text("${fund.id}  ${fund.name}", style = skinText(SkinFont.Body(14f), p.ink),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable { symbol = fund.id }
                        .padding(vertical = 10.dp).testTag("trade-match-${fund.id}"))
            }
        }
        SkinSection {
            RecordDateRow("交易日期", date, { date = it }, "trade-date", latest = LocalDate.now(ZoneId.systemDefault()))
            SkinDivider(seed = 1uL)
            SkinFormRow("股數") { RecordField(shares, { shares = it }, "股數", unit = "股", number = true, tag = "trade-shares") }
            SkinDivider(seed = 2uL)
            SkinFormRow(TradeLog.amountTitle(sell)) { RecordField(amount, { amount = it }, "金額", unit = "元", number = true, tag = "trade-amount") }
            SkinDivider(seed = 3uL)
            BrokerFeeRows(broker, { broker = it }, rate, { rate = it }, data.settings, portfolio.holdings.map { it.broker }, "trade-broker")
        }
        error?.let { RecordError(it, "trade-error") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("取消", onClick = ::close, primary = false, stretch = true, modifier = Modifier.weight(1f))
            SkinButton(TradeLog.saveTitle(editing != null), onClick = ::save, stretch = true, modifier = Modifier.weight(1f).testTag("save-trade"))
        }
        RecordNote(TradeLog.formNote(sell, editing != null))
    }
}
