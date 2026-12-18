package com.sonia.etftogo.ui.dividends

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendSource
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.monthDay
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.weekdayText
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.confirmPaid
import com.sonia.etftogo.data.market.ChangeText
import com.sonia.etftogo.data.saveDividend
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.share.ShareFiles
import com.sonia.etftogo.ui.design.FixedColors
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
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.onFill
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.records.EmptyCard
import com.sonia.etftogo.ui.records.RecordDateRow
import com.sonia.etftogo.ui.records.RecordError
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.records.ValueLine
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import java.time.ZoneId

/** A page title with an action at its right (the iPhone's inline title and toolbar item). */
@Composable
internal fun TitleRow(title: String, action: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SkinPageTitle(title, Modifier.weight(1f))
        action()
    }
}

/** The ETF field (iPhone `FundPickerField`): a code or a name, with up to five matches under it. */
@Composable
internal fun FundPickerField(text: String, onChange: (String) -> Unit, tag: String, onPick: (com.sonia.etftogo.core.models.Fund) -> Unit = {}) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val code = text.trim().uppercase()
    val known = store.data.funds.firstOrNull { it.id == code }
    val matches = if (code.isEmpty() || known != null) emptyList()
        else store.data.funds.filter { it.id.startsWith(code) || it.name.contains(text.trim()) }.take(5)
    RecordField(text, onChange, "例如 0050 或 00878", Modifier.fillMaxWidth(), tag = tag)
    matches.forEach { fund ->
        Text("${fund.id}  ${fund.name}", style = skinText(SkinFont.Body(14f), p.ink),
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable { onChange(fund.id); onPick(fund) }
                .padding(vertical = 10.dp).testTag("$tag-match-${fund.id}"))
    }
}

/** 近期配息 (iPhone `RecentDividendsView`): the last 45 days by status, then held ETFs' official announcements to add. */
@Composable
fun RecentDividendsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var tab by remember { mutableIntStateOf(0) }
    val groups = RecentDividends.groups(portfolio.dividends, store.data.now())
    val entries = heldOfficial(portfolio, official, store.data.now())
    SkinPage(testTag = "recent-dividends") {
        TitleRow("近期配息") {
            Box(Modifier.size(44.dp).clickable(role = Role.Button) { nav.push(AppRoute.DividendForm()) }
                .semantics { contentDescription = "新增配息紀錄" }.testTag("recent-dividends-add"), contentAlignment = Alignment.Center) {
                Text("＋", style = skinText(SkinFont.Title(22f), p.ink), modifier = Modifier.clearAndSetSemantics {})
            }
        }
        SkinSegmented((0..3).toList(), tab, { tab = it }, { "${RecentDividends.tabs[it]} (${groups[it].size})" }, tag = { "recent-dividends-tab-$it" })
        if (groups[tab].isEmpty()) EmptyCard("近期沒有紀錄", "新增配息紀錄，或從下面的官方公告加入。")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            groups[tab].forEach { item -> DividendAccentRow(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) } }
        }
        SectionHeading("官方公告・你持有的 ETF")
        SkinCard {
            if (entries.isEmpty()) {
                Text(if (portfolio.holdings.isEmpty()) "新增持有後，這裡會列出該 ETF 的官方配息公告。" else "你持有的 ETF 目前沒有尚未記錄的公告。",
                    style = skinText(SkinFont.Body(13f), p.sub), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
            }
            entries.forEachIndexed { index, (holding, event) ->
                if (index > 0) SkinDivider(seed = (50 + index).toULong())
                OfficialRow(holding, event, portfolio.holdings.count { it.symbol == holding.symbol } > 1)
            }
        }
        Text(RecentDividends.footer(official), style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun OfficialRow(holding: Holding, event: OfficialDistribution, several: Boolean) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val date = DataChecks.date(event.pay.ifEmpty { event.ex }) ?: Instant.now()
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.width(48.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(monthDay(date), style = skinText(SkinFont.Mono(14f), p.ink))
            Text(weekdayText(date), style = skinText(SkinFont.Body(10f), p.sub))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(holding.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                Text(store.data.name(holding.symbol), style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1)
            }
            Text(officialSummary(event), style = skinText(SkinFont.Body(11f), p.sub))
            if (several) Text("${holding.broker.ifEmpty { "未填券商" }}・${decimal(holding.shares)} 股", style = skinText(SkinFont.Body(11f), p.sub))
        }
        if (event.amount != null) {
            SkinButton("加入", onClick = { nav.push(AppRoute.DividendForm(symbol = holding.symbol, officialEx = event.ex, holding = holding.id.routeID())) },
                primary = false, horizontal = 14.dp,
                modifier = Modifier.semantics { contentDescription = "加入 ${holding.symbol} 的配息" }.testTag("recent-official-add-${holding.symbol}-${event.ex}"))
        }
    }
}

/**
 * 配息明細 (iPhone `DividendDetailView`): the record's figures on the skin's cards, 「我已確認入帳」 for one not yet
 * received, 編輯 and 刪除.
 */
@Composable
fun DividendDetailScreen(id: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val item = routeUUID(id)?.let { uuid -> portfolio.dividends.firstOrNull { it.id == uuid } }
    SkinPage(testTag = "dividend-detail") {
        SkinPageTitle("配息明細")
        if (item == null) {
            EmptyCard("找不到這筆紀錄", "可能已被刪除。")
            return@SkinPage
        }
        SkinCard {
            Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinImage(SkinArtName.DIVIDENDS, Modifier.size(54.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${item.symbol} ${store.data.name(item.symbol)}", style = skinText(SkinFont.Title(16f), p.ink))
                    Text(dividendMonthTitle(item.date), style = skinText(SkinFont.Body(11f), p.sub))
                }
                SkinTag(item.status.rawValue, tint = p.status(item.status))
            }
            ValueLine("配息金額（每股）", item.perShare?.let { "${decimal(it)} 元" } ?: "—")
            SkinDivider(seed = 1uL)
            ValueLine("符合資格股數", item.shares?.let { "${decimal(it)} 股" } ?: "—")
            SkinDivider(seed = 2uL)
            ValueLine("除息日", item.exDate?.let { ymdText(it) } ?: "—")
            SkinDivider(seed = 3uL)
            ValueLine("發放日", ymdText(item.date))
        }
        SkinCard {
            item.gross?.let { gross ->
                ValueLine("應得股息（稅前）", "${shown(money(gross), hidden)} 元")
                SkinDivider(seed = 4uL)
                ValueLine("扣繳費用", "− ${shown(money(item.deduction ?: 0.0), hidden)} 元")
                SkinDivider(seed = 5uL)
            }
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                Text(if (item.status == DividendStatus.PAID) "實際入帳金額" else "預計入帳金額", style = skinText(SkinFont.Title(14f), p.ink), modifier = Modifier.weight(1f))
                Text("${shown(money(item.amount), hidden)} 元", style = skinText(SkinFont.Big(22f), p.ink), maxLines = 1)
            }
            item.source?.let { SkinDivider(seed = 6uL); ValueLine("紀錄類型", it) }
            item.note?.takeIf { it.isNotEmpty() }?.let { SkinDivider(seed = 7uL); ValueLine("備註", it) }
        }
        error?.let { RecordError(it) }
        if (item.status != DividendStatus.PAID) {
            SkinButton("我已確認入帳", onClick = {
                val result = store.data.confirmPaid(item)
                if (result == null) nav.push(AppRoute.DividendDone(item.id.routeID())) else error = result
            }, stretch = true, modifier = Modifier.fillMaxWidth().testTag("dividend-confirm-paid"))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("編輯", onClick = { nav.push(AppRoute.DividendForm(id = item.id.routeID())) }, primary = false, stretch = true,
                modifier = Modifier.weight(1f).testTag("dividend-edit"))
            SkinButton("刪除", onClick = { deleting = true }, primary = false, stretch = true, modifier = Modifier.weight(1f).testTag("dividend-delete"))
        }
        Text("扣繳費用可填二代健保補充保費、匯費等實際扣除的金額；實際入帳金額以券商帳務為準。", style = skinText(SkinFont.Body(11f), p.sub))
    }
    if (deleting && item != null) {
        AlertDialog(onDismissRequest = { deleting = false },
            title = { Text("刪除這筆配息紀錄？") },
            confirmButton = {
                TextButton({
                    deleting = false
                    val result = store.data.removeDividend(item)
                    if (result == null) nav.back() else error = result
                }, Modifier.testTag("dividend-delete-confirm")) { Text("確認刪除", color = FixedColors.red) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("取消") } })
    }
}

/** 確認入帳 done (iPhone `DividendDoneView`): the record as received, 「完成」 back to 配息明細. */
@Composable
fun DividendDoneScreen(id: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    val item = routeUUID(id)?.let { uuid -> portfolio.dividends.firstOrNull { it.id == uuid } }
    SkinPage(testTag = "dividend-done-page") {
        SkinPageTitle("確認入帳")
        if (item == null) {
            EmptyCard("找不到這筆紀錄", "可能已被刪除。")
            return@SkinPage
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinImage(SkinArtName.DIVIDENDS, Modifier.size(128.dp))
            Text("配息已入帳！", style = skinText(SkinFont.Big(26f), p.ink))
            Text("這筆配息已依實際入帳金額記好了", style = skinText(SkinFont.Body(13f), p.sub))
        }
        SkinCard {
            Text("${item.symbol} ${store.data.name(item.symbol)}", style = skinText(SkinFont.Title(16f), p.ink))
            Text(dividendMonthTitle(item.date), style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(bottom = 6.dp))
            ValueLine("實際入帳金額", "${shown(money(item.amount), hidden)} 元")
            SkinDivider(seed = 1uL)
            ValueLine("入帳日期", ymdText(item.date))
            SkinDivider(seed = 2uL)
            ValueLine("備註", item.note ?: "從${item.source ?: "證券帳務"}確認")
        }
        SkinButton("完成", onClick = { nav.back() }, stretch = true, modifier = Modifier.fillMaxWidth().testTag("dividend-done"))
        Text("金額不對？回到配息明細按「編輯」修改實際入帳金額或扣繳費用。", style = skinText(SkinFont.Body(11f), p.sub),
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * 新增配息紀錄 / 編輯配息紀錄 (iPhone `DividendFormView`): the fund, the latest official announcement with 「帶入」, shares and
 * amount per unit, the payment day, an optional ex-date, deductions, the record type and a note. A new record earns the
 * +20 of 記一筆配息 (the root toast shows it).
 */
@Composable
fun DividendFormScreen(route: AppRoute.DividendForm) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val confirm = rememberConfirm()
    val official by store.market.official.collectAsStateWithLifecycle()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val id = routeUUID(route.id)
    val holdingID = routeUUID(route.holding)
    val existing = id?.let { uuid -> store.data.portfolio.value.dividends.firstOrNull { it.id == uuid } }
    var form by remember {
        val now = store.data.now()
        val today = DataChecks.day(now)
        val start = DividendFormState(symbol = route.symbol ?: "", date = now, exDate = now)
        val p0 = store.data.portfolio.value
        val held = dividendShares(p0, start.code, holdingID)
        val loaded = when {
            existing != null -> DividendFormState.of(existing)
            route.officialEx != null -> store.market.official.value.list(start.code).firstOrNull { it.ex == route.officialEx }
                ?.let { start.apply(it, today, eligibleShares(p0, start.code, holdingID, it.ex, today, store.market.splits.of(start.code), com.sonia.etftogo.ui.pocket.SplitQuestions.price(store, start.code)), held) }
                ?: start.fillShares(held)
            else -> start.fillShares(held)
        }
        mutableStateOf(loaded)
    }
    /** A new record's shares follow the ex-date while they are still the ones the form filled in (iPhone `exDateChanged`). */
    fun exDateChanged(next: DividendFormState): DividendFormState {
        if (existing != null) return next
        val today = DataChecks.day(store.data.now())
        return next.refill(eligibleShares(portfolio, next.code, holdingID, next.exDay, today, store.market.splits.of(next.code), com.sonia.etftogo.ui.pocket.SplitQuestions.price(store, next.code)), dividendShares(portfolio, next.code, holdingID))
    }
    var error by remember { mutableStateOf<String?>(null) }
    fun save() {
        error = null
        when (val result = form.build(existing, holdingID)) {
            is DividendFormState.Result.Error -> error = result.text
            is DividendFormState.Result.Ok -> {
                val rewarded = store.data.pendingReward.value
                val failure = store.data.saveDividend(result.dividend, rewardNew = id == null)
                if (failure != null) { error = failure; return }
                // A rewarded log confirms through the root toast's coin drop; anything else confirms here, so never twice.
                if (store.data.pendingReward.value == rewarded) confirm(null)
                nav.back()
            }
        }
    }
    val latest = DividendFormState.latestOfficial(official, form.code)
    SkinPage(testTag = "dividend-form") {
        SkinPageTitle(if (id == null) "新增配息紀錄" else "編輯配息紀錄")
        SkinSection("ETF 代號／名稱") {
            Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FundPickerField(form.symbol, { form = form.copy(symbol = it) }, "dividend-symbol")
                store.data.funds.firstOrNull { it.id == form.code }?.let { Text(it.name, style = skinText(SkinFont.Body(12f), p.sub)) }
                latest?.let { event ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkinTag("官方公告")
                            Text(officialSummary(event, separator = "、"), style = skinText(SkinFont.Body(11f), p.ink), modifier = Modifier.weight(1f))
                            SkinButton("帶入", onClick = {
                                val today = DataChecks.day(store.data.now())
                                form = form.apply(event, today, eligibleShares(portfolio, form.code, holdingID, event.ex, today, store.market.splits.of(form.code), com.sonia.etftogo.ui.pocket.SplitQuestions.price(store, form.code)),
                                    dividendShares(portfolio, form.code, holdingID))
                            }, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("dividend-apply-official"))
                        }
                        if (event.pay.isEmpty()) Text("公告沒有發放日：帶入後請依投信公告填寫發放日期。", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
            }
        }
        SkinSection {
            SkinFormRow("符合資格股數") { RecordField(form.shares, { form = form.copy(shares = it) }, "股數", unit = "股", number = true, tag = "dividend-shares") }
            if (form.showsCountedBack) {
                Text("以除息日前一天持有的股數計算", style = skinText(SkinFont.Body(11f), p.sub),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).testTag("dividend-shares-note"))
            }
            holdingID?.let { hid -> portfolio.holdings.firstOrNull { it.id == hid } }?.let { one ->
                Text("這筆持有：${one.broker.ifEmpty { "未填券商" }} ${decimal(one.shares)} 股", style = skinText(SkinFont.Body(11f), p.sub),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp))
            }
            SkinDivider(seed = 1uL)
            SkinFormRow("每股配息金額") { RecordField(form.perShare, { form = form.copy(perShare = it) }, "每股", unit = "元", number = true, tag = "dividend-per-share") }
            SkinDivider(seed = 2uL)
            RecordDateRow("發放日期", form.date, { form = form.copy(date = it, needsPayDate = false) }, "dividend-date")
            SkinDivider(seed = 3uL)
            RecordToggleRow("有除息日", form.hasExDate, { form = exDateChanged(form.copy(hasExDate = it)) }, tag = "dividend-has-ex")
            if (form.hasExDate) RecordDateRow("除息日", form.exDate, { form = exDateChanged(form.copy(exDate = it)) }, "dividend-ex-date")
            SkinDivider(seed = 4uL)
            SkinFormRow("扣繳費用（可選）") { RecordField(form.deduction, { form = form.copy(deduction = it) }, "0", unit = "元", number = true, tag = "dividend-deduction") }
            if (form.legacy) {
                SkinDivider(seed = 5uL)
                SkinFormRow("入帳總額") { RecordField(form.total, { form = form.copy(total = it) }, "總額", unit = "元", number = true, tag = "dividend-legacy-total") }
            }
        }
        SkinSection("紀錄類型", footer = "證券帳務＝已入帳、投信公告＝已公告、自行預估＝預估。公告與預估不計入已入帳股息。") {
            SkinSegmented(DividendSource.entries, form.source, { form = form.copy(source = it) }, { it.rawValue },
                Modifier.padding(vertical = 6.dp), tag = { "dividend-source-${it.name.lowercase()}" })
        }
        SkinSection {
            SkinFormRow("備註（可選）") { RecordField(form.note, { form = form.copy(note = it) }, "例如：玉山證券", tag = "dividend-note") }
        }
        form.preview?.let { Text(it, style = skinText(SkinFont.Body(12f), p.ink)) }
        error?.let { RecordError(it, "dividend-error") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SkinButton("取消", onClick = { nav.back() }, primary = false, stretch = true, modifier = Modifier.weight(1f))
            SkinButton("儲存紀錄", onClick = ::save, stretch = true, modifier = Modifier.weight(1f).testTag("save-dividend"))
        }
    }
}

/**
 * 年度配息統計 (iPhone `YearDividendsView`): a year's received total against the same period of last year, a bar per
 * month in the accent (this month, or the year's biggest, marked), the year's records and a CSV export.
 */
@Composable
fun YearDividendsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val context = LocalContext.current
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    val zone = ZoneId.systemDefault()
    var year by remember { mutableIntStateOf(store.data.now().atZone(zone).year) }
    var exported by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val stats = YearDividends.of(portfolio.dividends, year, store.data.now(), zone)
    SkinPage(testTag = "year-dividends") {
        SkinPageTitle("年度配息統計")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Arrow("‹", "上一年", "year-previous") { year -= 1; exported = null }
            Text("$year 年", style = skinText(SkinFont.Title(18f), p.ink), modifier = Modifier.testTag("year-title"))
            Arrow("›", "下一年", "year-next") { year += 1; exported = null }
        }
        SkinCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinImage(SkinArtName.DIVIDENDS, Modifier.size(44.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("本年已入帳總金額", style = skinText(SkinFont.Body(11f), p.sub))
                    Text("${shown(money(stats.total), hidden)} 元", style = skinText(SkinFont.Big(24f), p.ink), maxLines = 1, modifier = Modifier.testTag("year-total"))
                }
                stats.change?.let { change ->
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(ChangeText.text(change, null, ::money), style = skinText(SkinFont.Mono(13f), p.trend(ChangeText.rounded(change))),
                            modifier = Modifier.semantics { contentDescription = ChangeText.spoken(change, null, ::money) })
                        Text("較去年同期", style = skinText(SkinFont.Body(10f), p.sub))
                    }
                }
            }
            YearBars(stats.months, stats.highlight, hidden)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("年度配息紀錄 (${stats.items.size}筆)", Modifier.weight(1f))
            val csv = exported
            if (csv != null) {
                SmallLink("分享", { error = ShareFiles.share(context, YearDividends.fileName(year)) { it.write(csv.toByteArray(Charsets.UTF_8)) } },
                    Modifier.testTag("year-share"))
            } else if (stats.items.isNotEmpty()) {
                SmallLink("匯出 CSV", { exported = YearDividends.csv(stats.items) { store.data.name(it) } }, Modifier.testTag("year-export"))
            }
        }
        error?.let { RecordError(it) }
        if (stats.items.isEmpty()) EmptyCard("這一年沒有已入帳紀錄", "入帳後的配息會依年度整理在這裡。")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            stats.items.forEach { item -> DividendAccentRow(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) } }
        }
    }
}

@Composable
internal fun Arrow(glyph: String, label: String, tag: String, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    Box(Modifier.size(44.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label }.testTag(tag),
        contentAlignment = Alignment.Center) {
        Text(glyph, style = skinText(SkinFont.Title(22f), p.ink), modifier = Modifier.clearAndSetSemantics {})
    }
}

/** A bar per month in the skin's accent, the highlighted one solid with its amount above (iPhone's `BarMark` chart). */
@Composable
private fun YearBars(months: List<Double>, highlight: Int, hidden: Boolean) {
    val skin = LocalSkin.current
    val p = skin.palette
    val measurer = rememberTextMeasurer()
    val labelStyle = skinText(SkinFont.Mono(10f), p.sub)
    val tagStyle = skinText(SkinFont.Mono(10f), skin.onFill(skin.colors.accent))
    val spoken = months.mapIndexed { i, v -> "${i + 1}月 ${shown(money(v), hidden)} 元" }.joinToString("，")
    Canvas(Modifier.fillMaxWidth().height(164.dp).padding(top = 14.dp).semantics { contentDescription = spoken }) {
        val axis = 18.dp.toPx()
        val top = 20.dp.toPx()
        val chart = size.height - axis - top
        val slot = size.width / 12
        val bar = slot * 0.6f
        val high = maxOf(months.maxOrNull() ?: 0.0, 1.0)
        months.forEachIndexed { i, value ->
            val x = slot * i + (slot - bar) / 2
            val h = (value / high * chart).toFloat()
            val color = if (i + 1 == highlight) p.accent else p.accent.copy(alpha = 0.4f)
            if (h > 0) drawRoundRect(color, Offset(x, top + chart - h), Size(bar, h), CornerRadius(4.dp.toPx()))
            val label = measurer.measure("${i + 1}月", labelStyle)
            drawText(label, topLeft = Offset(slot * i + (slot - label.size.width) / 2, size.height - label.size.height))
            if (i + 1 == highlight && value > 0) {
                val text = measurer.measure(shown(money(value), hidden), tagStyle)
                val w = text.size.width + 10.dp.toPx()
                val th = text.size.height + 4.dp.toPx()
                val left = (slot * i + slot / 2 - w / 2).coerceIn(0f, size.width - w)
                val y = (top + chart - h - th - 2.dp.toPx()).coerceAtLeast(0f)
                drawRoundRect(p.accent, Offset(left, y), Size(w, th), CornerRadius(th / 2))
                drawText(text, topLeft = Offset(left + 5.dp.toPx(), y + 2.dp.toPx()))
            }
        }
    }
}

