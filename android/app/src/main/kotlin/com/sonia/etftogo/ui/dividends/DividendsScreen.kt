package com.sonia.etftogo.ui.dividends

import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.complete
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.data.market.OfflineText
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.Feature
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinCheck
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.market.LoadFailed
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/**
 * 配息 (iPhone `DividendsView`, spec 5.8): the skin's coin pile, this year's received total with a tag, twelve month
 * checks, 股息收成, the coming ex-dividends of held ETFs with 「全部」 (配息行事曆) and 「記一筆配息」. A newcomer sees the pile,
 * one sentence and the button — never an NT$ 0 — and then the same four sections a filled page links to (配息行事曆、近期配息、
 * 本月股息、年度配息統計), each saying what will appear there with one next step ([DividendStarter], 2026-12-13 改版).
 * Opening it ticks 看一次配息 when that is one of this month's quests.
 */
@Composable
fun DividendsScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val scope = rememberCoroutineScope()
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    val failed by store.market.officialFailed.collectAsStateWithLifecycle()
    val offline by store.market.offline.collectAsStateWithLifecycle()
    val hidden = store.amountsHidden()
    val now = store.data.now()
    val year = DividendYear.of(portfolio.dividends, now)
    val newbie = portfolio.dividends.isEmpty() && portfolio.holdings.isEmpty()
    LaunchedEffect(Unit) { store.data.updateGame { it.complete(QuestTrigger.DIVIDENDS_VIEWED, store.data.now()).first } }
    SkinPage(testTag = "dividends") {
        Text("${now.atZone(java.time.ZoneId.systemDefault()).year} 年", style = skinText(SkinFont.Body(12f), p.sub))
        val side = if (newbie) 200.dp else 112.dp
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SkinImage(SkinArtName.DIVIDENDS, Modifier.size(side).clearAndSetSemantics {
                contentDescription = if (year.total > 0) "金幣堆，今年已領股息 NT$ ${shown(money(year.total), hidden)}" else "金幣堆，今年還沒有領到股息"
            })
        }
        if (failed || offline) {
            LoadFailed(if (offline) "目前沒有網路，先顯示上次的配息公告。" else "配息公告這次沒有更新成功，先顯示上次的公告。",
                retry = { scope.launch { store.market.refreshOfficial() } },
                lastUpdated = OfflineText.stamp(official.fetchedAt, official.sources["twse"]))
        }
        if (newbie) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Text("每記下一筆配息，就有一枚金幣掉進這裡。", style = skinText(SkinFont.Body(15f), p.ink), textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("dividends-newbie"))
                SkinButton("記一筆配息", onClick = { nav.push(AppRoute.DividendForm()) }, modifier = Modifier.testTag("dividends-log"))
            }
            Starters(DividendStarter.sections(watching = portfolio.favorites.isNotEmpty()))
        } else {
            Received(year, hidden)
            Months(year, now.atZone(java.time.ZoneId.systemDefault()).monthValue)
            HarvestSection(portfolio.dividends, hidden)
            Upcoming(heldOfficial(portfolio, official, now), portfolio.dividends, portfolio.holdings.isEmpty(), hidden)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SkinButton("記一筆配息", onClick = { nav.push(AppRoute.DividendForm()) }, primary = false, modifier = Modifier.testTag("dividends-log"))
            }
            // 問怪獸, where the dividends are looked at (使用者 2026-12-19); only when the AI tools lead somewhere.
            if (access.aiOnSale || access.hasAI) SkinCard(Modifier.padding(top = 8.dp).testTag("dividends-ai")) {
                SkinLinkRow("問怪獸", "配息看不懂的地方，直接問我", { nav.push(AppRoute.AskPocket) }, Modifier.testTag("dividends-ai-ask"))
            }
            SkinCard(Modifier.padding(top = 8.dp)) {
                SkinLinkRow("近期配息", "每筆狀態與官方公告一鍵加入", { nav.push(AppRoute.RecentDividends) }, Modifier.testTag("dividends-recent"))
                Line()
                SkinLinkRow("配息行事曆", "除息、發放與你的紀錄，一個月一頁", { nav.push(AppRoute.DividendCalendar) }, Modifier.testTag("dividends-calendar"))
                Line()
                SkinLinkRow("本月股息", "已領與待領一次看", { nav.push(AppRoute.MonthDividends(false)) }, Modifier.testTag("dividends-month"))
                Line()
                SkinLinkRow("年度配息統計", "每月長條圖與紀錄匯出", { nav.push(AppRoute.YearDividends) }, Modifier.testTag("dividends-year"))
            }
        }
    }
}

/** 新手的四區，一區一張卡：說明之後這裡會出現什麼，加一個下一步（iPhone `starters` / `starterCard`）。 */
@Composable
private fun Starters(sections: List<DividendStarter>) {
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        sections.forEach { item ->
            SkinCard {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.title, style = skinText(SkinFont.Title(15f), p.ink),
                        modifier = Modifier.testTag("dividends-starter-${item.id}").semantics { heading() })
                    Text(item.detail, style = skinText(SkinFont.Body(12f), p.sub))
                    SkinButton(item.stepTitle, onClick = {
                        when (item.step) {
                            DividendStarter.Step.OPEN_CALENDAR -> nav.push(AppRoute.DividendCalendar)
                            DividendStarter.Step.FIND_ETF -> nav.open(Feature.FIND)
                            DividendStarter.Step.ADD_HOLDING -> nav.push(AppRoute.HoldingForm())
                            DividendStarter.Step.LOG_DIVIDEND -> nav.push(AppRoute.DividendForm())
                        }
                    }, primary = false, horizontal = 14.dp, modifier = Modifier.testTag("dividends-starter-${item.id}-step"))
                }
            }
        }
    }
}

@Composable
internal fun Line() {
    val p = LocalSkin.current.palette
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.line).clearAndSetSemantics {})
}

/** This year's total, or one sentence while nothing has come in yet this year. */
@Composable
private fun Received(year: DividendYear, hidden: Boolean) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (year.total > 0) {
            Text("今年已領股息", style = skinText(SkinFont.Mono(11f), p.sub))
            Text("NT$ ${shown(money(year.total), hidden)}", style = skinText(SkinFont.Big(44f), p.ink), maxLines = 1, modifier = Modifier.testTag("dividends-total"))
            SkinTag(year.tag(hidden))
        } else {
            Text("今年還沒有入帳的股息，記下第一筆就會出現在這裡。", style = skinText(SkinFont.Body(14f), p.sub), textAlign = TextAlign.Center)
        }
    }
}

/** Twelve checks: a month with a received dividend is ticked; this month's number is underlined. */
@Composable
private fun Months(year: DividendYear, current: Int) {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth()) {
        for (month in 1..12) {
            val done = month in year.months
            val isNow = month == current
            Column(Modifier.weight(1f).testTag("dividend-month-$month").clearAndSetSemantics {
                contentDescription = "$month 月，${if (done) "已領" else "未領"}${if (isNow) "，本月" else ""}"
            }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                SkinCheck(done, 18.dp)
                Text("$month", style = skinText(SkinFont.Mono(11f), if (isNow) p.ink else p.dim).copy(textDecoration = if (isNow) TextDecoration.Underline else null))
            }
        }
    }
}

/** 即將除息: at most five coming ex-dividends of held ETFs, each opening 記一筆配息 filled from the announcement. */
@Composable
private fun Upcoming(entries: List<Pair<com.sonia.etftogo.core.models.Holding, com.sonia.etftogo.core.sources.OfficialDistribution>>,
                     logged: List<com.sonia.etftogo.core.models.Dividend>, noHoldings: Boolean, hidden: Boolean) {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val skin = LocalSkin.current
    val p = skin.palette
    val items = UpcomingDividend.from(entries, DataChecks.day(store.data.now()), logged).take(5)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            Text("即將除息", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.weight(1f))
            if (items.isNotEmpty()) Text("預估入帳", style = skinText(SkinFont.Mono(11f), p.sub))
        }
        if (items.isEmpty()) {
            Text(if (noHoldings) "怪獸裡有 ETF 後，這裡會列出它的除息日。" else "怪獸裡的 ETF 目前沒有已公告的除息。",
                style = skinText(SkinFont.Body(12f), p.sub), modifier = Modifier.padding(vertical = 10.dp))
        }
        items.forEach { item ->
            val day = item.ex.takeLast(5).replace("-", "/")
            val dayColor = if (skin.lightText) p.accent else p.sub
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                .clickable(role = Role.Button, onClickLabel = "記下這筆配息") { nav.push(AppRoute.DividendForm(symbol = item.symbol, officialEx = item.ex, holding = item.holding?.routeID())) }
                .padding(vertical = 10.dp).testTag("dividends-upcoming-${item.id}")
                .semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(buildAnnotatedString {
                        append(item.symbol)
                        withStyle(SpanStyle(color = dayColor)) { append(" · $day") }
                    }, style = skinText(SkinFont.Big(17f), p.ink), maxLines = 1)
                    Text("${store.data.name(item.symbol)} · ${item.perShare?.let { "每股 ${decimal(it)} 元" } ?: "金額待公布"}",
                        style = skinText(SkinFont.Body(11f), p.sub), maxLines = 1)
                }
                Text(item.estimate?.let { "≈ ${shown(money(it), hidden)}" } ?: "—", style = skinText(SkinFont.Mono(13f), p.sub))
            }
            Line()
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            SmallLink("全部 ›", { nav.push(AppRoute.DividendCalendar) }, Modifier.testTag("dividends-upcoming-all"), description = "全部除息與發放日")
        }
    }
}
