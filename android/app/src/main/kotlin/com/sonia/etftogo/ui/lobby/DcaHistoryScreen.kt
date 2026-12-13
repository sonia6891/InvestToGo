package com.sonia.etftogo.ui.lobby

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.game.YearMonth
import com.sonia.etftogo.core.game.dcaLogged
import com.sonia.etftogo.data.dcaStreak
import com.sonia.etftogo.data.markDCABackfill
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.AppSheet
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.nav.routeText
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinCheck
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore

/**
 * 定投紀錄 (iPhone `DCAHistoryView`, `AppRoute.dcaHistory`): the streak tags, 記一筆 while this month is not on record,
 * 回補 for the month that broke the run, and a card per year with a check per month (「補」 on a back-filled one); a
 * month with a buy opens its trades.
 */
@Composable
fun DcaHistoryScreen() {
    val store = LocalAppStore.current
    val data = store.data
    val navigator = LocalNavigator.current
    val p = LocalSkin.current.palette
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    val now = data.now()
    val report = remember(portfolio) { data.dcaStreak() }
    val months = report.coveredMonths
    val current = YearMonth.of(now)
    SkinPage(testTag = "dca-history") {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("DCA×%03d".format(months.size), style = skinText(SkinFont.Mono(11f), p.sub))
            Text("定投紀錄", style = skinText(SkinFont.Title(30f), p.ink), modifier = Modifier.semantics { heading() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinTag("目前連續 ${report.currentStreak} 個月")
            SkinTag("最長紀錄 ${report.longestStreak} 個月")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SkinTag(if (report.investedThisMonth) "本月已投入" else "本月還沒投入")
            if (report.currentStreakBackfills > 0) SkinTag("含回補 ${report.currentStreakBackfills} 次")
        }
        if (dcaCanLog(portfolio.dcaLogged(current), data.readFailure)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("這個月還沒記到定期定額。", style = skinText(SkinFont.Body(13f), p.sub))
                SkinButton("記一筆", onClick = { navigator.toLobby(); navigator.showSheet(AppSheet.QUICK_DCA) },
                    modifier = Modifier.testTag("dca-history-log").semantics { contentDescription = "記一筆，回到大廳記下這個月的定期定額" })
            }
        }
        report.backfillCandidate?.let { month ->
            SkinCard(Modifier.fillMaxWidth().testTag("dca-backfill")) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("回補漏掉的月份", style = skinText(SkinFont.Title(14f), p.ink))
                    Text(backfillText(month), style = skinText(SkinFont.Body(13f), p.sub))
                    SkinButton("記為回補", onClick = { data.markDCABackfill(month) })
                }
            }
        }
        dcaYears(months, now).forEach { year ->
            SkinCard(Modifier.fillMaxWidth()) {
                Text("$year", style = skinText(SkinFont.Big(22f), p.ink))
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    (1..12).chunked(6).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { m ->
                                val ym = YearMonth(year, m)
                                MonthCell(ym, ym in months, ym in report.backfilledMonths, ym > current, Modifier.weight(1f)) {
                                    navigator.push(AppRoute.TradesMonth(ym.routeText()))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!report.hasHistory) Text("記下第一筆定期定額，這裡就會打上第一個勾。", style = skinText(SkinFont.Body(13f), p.sub))
    }
}

@Composable
private fun MonthCell(ym: YearMonth, done: Boolean, backfilled: Boolean, future: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val p = LocalSkin.current.palette
    val label = "${ym.year} 年 ${ym.month} 月，${if (done) (if (backfilled) "已回補" else "已定投") else "未定投"}"
    val base = modifier.defaultMinSize(minHeight = 44.dp).alpha(if (future) 0.35f else 1f)
    val tapped = if (done) base.clickable(role = Role.Button, onClick = onOpen).testTag("dca-month-${ym.key}") else base
    Column(tapped.clearAndSetSemantics { contentDescription = label }, horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            SkinCheck(done = done, size = 24.dp)
            if (done && backfilled) Text("補", style = skinText(SkinFont.Mono(9f), p.accent), modifier = Modifier.align(Alignment.TopEnd).offset(7.dp, (-5).dp))
        }
        Text("${ym.month}月", style = skinText(SkinFont.Mono(11f), p.sub))
    }
}

/** 記一筆 shows while this month is not on record and the records can be written (iPhone `DCAHistoryView.canLog`). */
fun dcaCanLog(loggedThisMonth: Boolean, locked: Boolean): Boolean = !locked && !loggedThisMonth

/** The 回補 card's explanation (iPhone `backfillCard`). */
fun backfillText(month: YearMonth): String =
    "${month.year} 年 ${month.month} 月沒有買入紀錄，連勝從那裡斷開。若那個月其實有買、只是忘了記，可以把之後的一筆買入記為回補那個月，連勝就會接回來。"
