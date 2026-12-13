package com.sonia.etftogo.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.Holding
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.sources.OfficialDistribution
import com.sonia.etftogo.core.sources.OfficialDividends
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.monthDay
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSeed
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.Instant
import java.time.ZoneId
import com.sonia.etftogo.ui.member.HolidayIntroNotice
import com.sonia.etftogo.ui.member.rememberHolidayNotice

/** One line of 通知中心 (iPhone `AppNotice`). */
data class AppNotice(val id: String, val kind: String, val art: SkinArtName, val text: String, val day: String, val route: AppRoute?) {
    companion object {
        /** The read ids as stored: every notice still showing stays, older ids fill what is left of [limit]. */
        fun stored(ids: Set<String>, live: List<String>, limit: Int = 300): String {
            val kept = ids.intersect(live.toSet()).sorted()
            val rest = (ids - live.toSet()).sorted().takeLast(maxOf(0, limit - kept.size))
            return (kept + rest).joinToString(",")
        }

        fun readIDs(stored: String?): Set<String> = (stored ?: "").split(",").filter { it.isNotEmpty() }.toSet()

        /** Unread: not marked read, and not app news from before this person started (STALE-NOTICES). */
        fun isUnread(notice: AppNotice, read: Set<String>, startedDay: String?): Boolean {
            if (notice.id in read) return false
            if (notice.id.startsWith("app-") && startedDay != null && notice.day < startedDay) return false
            return true
        }

        /** The app's own news, newest first. */
        val appNews = listOf(
            AppNotice("app-2026-12-06-welcome", "App 重要通知", SkinArtName.POCKET_ICON,
                "存股獸準備好了：大廳、圖鑑與雲端備份都在這裡，先去圖鑑看看吧！", "2026-12-06", AppRoute.DexBook),
        )

        /** Official ex-days of held codes from a week back, not yet in the records (iPhone `officialForHoldings`). */
        fun officialForHoldings(p: Portfolio, official: OfficialDividends, now: Instant): List<Pair<Holding, OfficialDistribution>> {
            val from = DataChecks.day(now.minusSeconds(7 * 86_400L))
            val out = mutableListOf<Pair<Holding, OfficialDistribution>>()
            for (holding in p.holdings.sortedWith(compareBy({ it.symbol }, { it.broker }))) {
                for (event in official.list(holding.symbol)) {
                    if (event.ex < from) continue
                    val recorded = p.dividends.any { it.symbol == holding.symbol && (it.holdingID == null || it.holdingID == holding.id) &&
                        (it.exDate?.let(DataChecks::day) == event.ex || (event.pay.isNotEmpty() && DataChecks.day(it.date) == event.pay)) }
                    if (!recorded) out += holding to event
                }
            }
            return out
        }

        /**
         * Built from the dividend records, official notices for held codes, fired 到價提醒, the 年底限定 offer while it
         * runs for this person ([holiday], `HolidayIntroNotice`) and app news; newest day first.
         */
        fun all(p: Portfolio, alerts: List<PriceAlert>, official: OfficialDividends, now: Instant, zone: ZoneId = ZoneId.systemDefault(),
                holiday: HolidayIntroNotice? = null): List<AppNotice> {
            val today = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
            val todayText = DataChecks.day(now)
            val past = today.atZone(zone).minusDays(60).toInstant()
            val soon = today.atZone(zone).plusDays(14).toInstant()
            val items = mutableListOf<AppNotice>()
            fun id(d: Dividend) = d.id.toString().uppercase()
            for (x in p.dividends) if (x.status == DividendStatus.PAID && !x.date.isBefore(past) && !x.date.isAfter(now)) {
                items += AppNotice("paid-${id(x)}", "配息入帳通知", SkinArtName.DIVIDENDS, "${x.symbol} 已入帳股息 ${money(x.amount)} 元",
                    DataChecks.day(x.date), AppRoute.DividendDetail(id(x)))
            }
            for (x in p.dividends) if (x.status != DividendStatus.PAID && !x.date.isBefore(today) && !x.date.isAfter(soon)) {
                items += AppNotice("due-${id(x)}-${DataChecks.day(x.date)}", "配息提醒", SkinArtName.REMINDER,
                    "${x.symbol} 預計 ${monthDay(x.date, zone)} 入帳 ${money(x.amount)} 元", todayText, AppRoute.DividendDetail(id(x)))
            }
            val horizon = DataChecks.day(today.atZone(zone).plusDays(30).toInstant())
            val announced = HashSet<String>()
            for ((holding, event) in officialForHoldings(p, official, now)) {
                if (event.ex < todayText || event.ex > horizon) continue
                if (!announced.add(holding.symbol + event.ex)) continue
                val ex = event.ex.takeLast(5).replace("-", "/")
                val amount = event.amount?.let { "，每單位 ${decimal(it)} 元" } ?: "，金額待公布"
                items += AppNotice("ex-${holding.symbol}-${event.ex}", "除息公告", SkinArtName.POCKET, "${holding.symbol} 將於 $ex 除息$amount", todayText,
                    AppRoute.DividendForm(symbol = holding.symbol, officialEx = event.ex))
            }
            for (alert in alerts) {
                val fired = alert.firedAt ?: continue
                if (fired.isBefore(past)) continue
                items += AppNotice("alert-${alert.id.toString().uppercase()}-${fired.epochSecond}", "到價提醒", SkinArtName.GOAL,
                    "${alert.symbol} 已到你設定的價格（${alert.condition}）", DataChecks.day(fired), AppRoute.PriceAlerts)
            }
            // 年底限定｜新訂戶首月半價 (使用者 2026-12-13): the lobby card's ✕ does not take it off this list (iPhone).
            if (holiday != null) items += AppNotice(HolidayIntroNotice.noticeID, holiday.title, SkinArtName.CROWN, holiday.line,
                HolidayIntroNotice.noticeDay, AppRoute.Member)
            items += appNews
            return items.sortedByDescending { it.day }
        }

        /** The count on the lobby's 通知 object and 怪獸's bell. */
        fun unreadCount(all: List<AppNotice>, readNotices: String?, startedDay: String?): Int {
            val read = readIDs(readNotices)
            return all.count { isUnread(it, read, startedDay) }
        }
    }
}

/**
 * 通知中心 (iPhone `NoticesView`, `AppRoute.notices`): 全部／未讀／已讀, one line per notice (opening its screen marks it
 * read), 全部已讀, and the way to 提醒中心.
 */
@Composable
fun NoticesScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val s = store.data.settings
    val portfolio by store.data.portfolio.collectAsStateWithLifecycle()
    val alerts by store.data.alerts.collectAsStateWithLifecycle()
    val official by store.market.official.collectAsStateWithLifecycle()
    var stored by remember { mutableStateOf(s.getString(AppSettings.Keys.readNotices) ?: "") }
    var tab by remember { mutableIntStateOf(0) }
    val all = AppNotice.all(portfolio, alerts, official, store.data.now(), holiday = rememberHolidayNotice(dismissed = ""))
    val read = AppNotice.readIDs(stored)
    val started = s.getString(AppSettings.Keys.startedDay)
    val unread = all.filter { AppNotice.isUnread(it, read, started) }
    val seen = all.filter { !AppNotice.isUnread(it, read, started) }
    val list = listOf(all, unread, seen)[tab]
    val unreadIDs = unread.map { it.id }.toSet()
    fun save(ids: Set<String>) { stored = AppNotice.stored(ids, all.map { it.id }); s.putString(AppSettings.Keys.readNotices, stored) }

    SkinPage(testTag = "notices") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkinPageTitle("通知中心", Modifier.weight(1f))
            if (unread.isNotEmpty()) {
                Text("全部已讀", style = skinText(SkinFont.Title(14f), p.accent), modifier = Modifier.defaultMinSize(minHeight = 44.dp)
                    .clickable(role = Role.Button) { save(read + all.map { it.id }) }.padding(top = 18.dp).testTag("notices-read-all"))
            }
        }
        SkinSegmented(listOf(0, 1, 2), tab, { tab = it }, { listOf("全部 (${all.size})", "未讀 (${unread.size})", "已讀 (${seen.size})")[it] },
            tag = { listOf("notices-all", "notices-unread", "notices-read")[it] })
        SkinCard {
            if (list.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkinImage(SkinArtName.REMINDER, Modifier.size(64.dp))
                    Text("沒有通知", style = skinText(SkinFont.Title(15f), p.ink))
                    Text("配息入帳、除息公告與資料更新會出現在這裡。", style = skinText(SkinFont.Body(12f), p.sub), textAlign = TextAlign.Center)
                }
            }
            list.forEachIndexed { i, notice ->
                Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) {
                    save(read + notice.id)
                    notice.route?.let(nav::push)
                }.padding(vertical = 8.dp).testTag("notice-${notice.id}"), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SkinImage(notice.art, Modifier.size(34.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row {
                            Text(notice.kind, style = skinText(SkinFont.Title(14f), p.ink))
                            Spacer(Modifier.weight(1f))
                            Text(DataChecks.date(notice.day)?.let { monthDay(it) } ?: "", style = skinText(SkinFont.Mono(11f), p.sub))
                        }
                        Text(notice.text, style = skinText(SkinFont.Body(12f), p.sub))
                    }
                    if (notice.id in unreadIDs) Box(Modifier.size(8.dp).background(p.accent, CircleShape).semantics { contentDescription = "未讀" })
                }
                if (i < list.size - 1) SkinDivider(seed = SkinSeed.of(notice.id))
            }
        }
        SkinCard {
            SkinLinkRow("提醒中心", "除息、入帳、扣款日通知你", { nav.push(AppRoute.Reminders) }, Modifier.testTag("notices-reminders"), art = SkinArtName.REMINDER)
        }
        Text("通知依你的配息紀錄、持有 ETF 的官方除息公告與 App 消息整理。", style = skinText(SkinFont.Body(11f), p.sub))
    }
}
