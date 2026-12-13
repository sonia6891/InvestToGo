package com.sonia.etftogo.ui.dividends

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.EmptyCard
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 配息行事曆 (iPhone `DividendCalendarView`): a month on one page. Each day carries marks (the viewer's records, announced
 * ex-dividend days, announced payment days) for held and watched codes; tapping a day lists them below. A record opens
 * 配息明細, a held code's announcement opens 記一筆配息 filled from it, a watched code's is there to read.
 */
@Composable
fun DividendCalendarScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    val current = YearMonth.of(store.data.now())
    var month by remember { mutableStateOf(current) }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(month) { selected = null }
    val held = portfolio.holdings.map { it.symbol }.toSet()
    val marks = DividendCalendar.items(month, portfolio.dividends, official.events, held, portfolio.favorites - held)
    val today = DataChecks.day(store.data.now())
    val day = selected ?: DividendCalendar.defaultDay(marks, today, month)
    SkinPage(testTag = "dividend-calendar") {
        SkinPageTitle("配息行事曆")
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Arrow("‹", "上個月", "calendar-previous") { month = month.previous() }
                Text("${month.year} 年 ${month.month} 月", style = skinText(SkinFont.Title(17f), p.ink),
                    modifier = Modifier.weight(1f).testTag("calendar-month"), textAlign = TextAlign.Center)
                Arrow("›", "下個月", "calendar-next") { month = month.next() }
            }
            if (month != current) SkinChip("回到本月", selected = false, onClick = { month = current }, modifier = Modifier.testTag("calendar-this-month"))
        }
        SkinCard { Grid(month, marks, day, today) { selected = it } }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Legend(Modifier.background(p.accent, CircleShape), "我的紀錄")
            Legend(Modifier.background(p.ink, CircleShape), "除息")
            Legend(Modifier.border(1.5.dp, p.ink, CircleShape), "發放")
        }
        if (day != null) {
            val items = marks[day] ?: emptyList()
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeading(DividendCalendar.dayTitle(day))
                if (items.isEmpty()) {
                    EmptyCard("這天沒有配息事項", "有標記的日子點一下，就會列出當天的除息、發放與你的紀錄。")
                } else {
                    SkinCard {
                        items.forEachIndexed { index, item ->
                            if (index > 0) SkinDivider(seed = (30 + index).toULong())
                            CalendarRow(item, hidden) { route -> nav.push(route) }
                        }
                    }
                }
            }
        }
        Text("除息與發放日來自交易所公告；發放日與金額以投信公告為準。自選的 ETF 只列出日期，記錄配息請先放進怪獸。", style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun Legend(mark: Modifier, title: String) {
    val p = LocalSkin.current.palette
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).then(mark))
        Text(title, style = skinText(SkinFont.Body(11f), p.sub))
    }
}

@Composable
private fun Grid(month: YearMonth, marks: Map<String, List<DividendCalendarItem>>, selected: String?, today: String, onSelect: (String) -> Unit) {
    val p = LocalSkin.current.palette
    val (leading, days) = DividendCalendar.grid(month)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            DividendCalendar.weekdays.forEach { Text(it, style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center) }
        }
        val cells = leading + days
        for (row in 0 until (cells + 6) / 7) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (col in 0 until 7) {
                    val index = row * 7 + col
                    if (index < leading || index >= cells) {
                        Spacer(Modifier.weight(1f).height(44.dp))
                    } else {
                        val number = index - leading + 1
                        val key = DividendCalendar.key(month, number)
                        Cell(month, number, key, marks[key] ?: emptyList(), key == selected, key == today, Modifier.weight(1f)) { onSelect(key) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(month: YearMonth, number: Int, key: String, items: List<DividendCalendarItem>, isSelected: Boolean, isToday: Boolean,
                 modifier: Modifier, onClick: () -> Unit) {
    val p = LocalSkin.current.palette
    val shape = RoundedCornerShape(8.dp)
    val chosen = if (isSelected) Modifier.background(p.accent.copy(alpha = 0.18f), shape).border(1.5.dp, p.accent, shape) else Modifier
    Column(modifier.defaultMinSize(minHeight = 44.dp).then(chosen).clickable(role = Role.Button, onClick = onClick)
        .clearAndSetSemantics {
            contentDescription = DividendCalendar.spoken(month, number, items, isToday)
            this.selected = isSelected
        }.testTag("calendar-day-$key"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
        Text("$number", style = skinText(SkinFont.Mono(13f), if (items.isEmpty()) p.sub else p.ink)
            .copy(textDecoration = if (isToday) TextDecoration.Underline else null))
        Row(Modifier.height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            if (items.any { it.isRecord }) Box(Modifier.size(6.dp).background(p.accent, CircleShape))
            if (items.any { it.kind == DividendCalendarItem.Kind.ExDay }) Box(Modifier.size(6.dp).background(p.ink, CircleShape))
            if (items.any { it.kind == DividendCalendarItem.Kind.PayDay }) Box(Modifier.size(6.dp).border(1.5.dp, p.ink, CircleShape))
        }
    }
}

@Composable
private fun CalendarRow(item: DividendCalendarItem, hidden: Boolean, open: (AppRoute) -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    when (val kind = item.kind) {
        is DividendCalendarItem.Kind.Record -> CalendarLine(item, kind.status.rawValue, p.status(kind.status),
            "${DividendCalendar.verb(kind.status)} ${shown(money(item.amount ?: 0.0), hidden)} 元", "›") {
            open(AppRoute.DividendDetail(kind.id.routeID()))
        }
        else -> {
            val tag = if (kind == DividendCalendarItem.Kind.ExDay) "除息" else "發放"
            val ex = item.ex
            if (item.held && ex != null) {
                CalendarLine(item, tag, p.ink, DividendCalendar.announcement(item), "記一筆 ›", "記下這筆配息") {
                    open(AppRoute.DividendForm(symbol = item.symbol, officialEx = ex,
                        holding = DividendCalendar.onlyHolding(store.data.portfolio.value.holdings, item.symbol)?.routeID()))
                }
            } else {
                CalendarLine(item, tag, p.sub, DividendCalendar.announcement(item) + " · 自選", null, onClick = null)
            }
        }
    }
}

@Composable
private fun CalendarLine(item: DividendCalendarItem, tag: String, tone: Color, detail: String, action: String?, hint: String? = null, onClick: (() -> Unit)?) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    val tap = if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = hint, onClick = onClick) else Modifier
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).then(tap).padding(vertical = 8.dp).semantics(mergeDescendants = true) {}
        .testTag("calendar-item-${item.id}"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SkinTag(tag, tint = tone)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                Text(store.data.name(item.symbol), style = skinText(SkinFont.Body(12f), p.ink), maxLines = 1)
            }
            Text(detail, style = skinText(SkinFont.Body(11f), p.sub), maxLines = 2)
        }
        if (action != null) Text(action, style = skinText(SkinFont.Title(12f), p.ink))
    }
}

/**
 * 配息紀錄 of one holding (iPhone `HoldingDividendsView`, 持有明細's 「查看全部」): every record of it, newest first, by year
 * with the year's received total, each opening 配息明細.
 */
@Composable
fun HoldingDividendsScreen(id: String) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    val holding = routeUUID(id)?.let { uuid -> portfolio.holdings.firstOrNull { it.id == uuid } }
    SkinPage(testTag = "holding-dividends") {
        SkinPageTitle("配息紀錄")
        if (holding == null) {
            EmptyCard("找不到這筆持有", "可能已被刪除。")
            return@SkinPage
        }
        val records = HoldingDividends.records(holding, portfolio.dividends)
        val received = records.filter { it.status == com.sonia.etftogo.core.models.DividendStatus.PAID }.sumOf { it.amount }
        SkinCard {
            Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinImage(SkinArtName.DIVIDENDS, Modifier.size(44.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("${holding.symbol} ${holding.name}", style = skinText(SkinFont.Title(15f), p.ink), maxLines = 1)
                    Text(holding.broker.ifEmpty { "未填券商" }, style = skinText(SkinFont.Body(11f), p.sub))
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("累計已領", style = skinText(SkinFont.Body(11f), p.sub))
                    Text("${shown(money(received), hidden)} 元", style = skinText(SkinFont.Mono(14f), p.ink), maxLines = 1)
                }
            }
        }
        if (records.isEmpty()) EmptyCard("還沒有這檔的配息紀錄", "領到配息時記一筆，就會依年份整理在這裡。")
        HoldingDividends.byYear(records).forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeading("${group.year} 年", subtitle = "${group.items.size} 筆 · 已入帳 ${shown(money(group.received), hidden)} 元")
                group.items.forEach { item -> DividendAccentRow(item, hidden) { nav.push(AppRoute.DividendDetail(item.id.routeID())) } }
            }
        }
        SkinButton("＋ 記錄這檔配息", onClick = { nav.push(AppRoute.DividendForm(symbol = holding.symbol, holding = holding.id.routeID())) },
            primary = false, stretch = true, modifier = Modifier.fillMaxWidth().testTag("holding-dividends-add"))
    }
}

