package com.sonia.etftogo.ui.records

import com.sonia.etftogo.lock.launchExpecting
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.game.QuestTrigger
import com.sonia.etftogo.core.game.complete
import com.sonia.etftogo.core.models.Dividend
import com.sonia.etftogo.core.models.DividendStatus
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.shown
import com.sonia.etftogo.core.support.ymdText
import com.sonia.etftogo.data.AppSettings
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.reminders.DCAReminders
import com.sonia.etftogo.reminders.DividendReminders
import com.sonia.etftogo.reminders.ExDividendReminders
import com.sonia.etftogo.reminders.ReminderSync
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinLinkRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSectionHeading
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.SkinTag
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.lobby.rememberConfirm
import com.sonia.etftogo.ui.member.memberHas
import com.sonia.etftogo.ui.shell.LocalAppStore
import java.time.LocalDate
import java.time.ZoneId

/** Words of 提醒中心 that do not depend on Compose (iPhone `ReminderCenterView`). */
object ReminderCenterText {
    /** The iPhone says 「iPhone 設定 › 通知」; on Android the same place is the phone's 設定 for the app. */
    const val denied = "未取得通知權限，可到手機的「設定」開啟存股獸的通知。"
    fun exScheduled(count: Int): String = if (count > 0) "已排程 $count 天的除息提醒；官方資料更新時會自動重排。" else "目前沒有即將除息的持有或自選 ETF；有新的公告時會自動排程。"
    fun paymentScheduled(count: Int): String = "已排程 $count 則提醒。新增或刪除配息紀錄時會自動更新。"
    fun priceLine(member: Boolean, active: Int): String {
        val line = if (active > 0) "$active 個提醒開著" else "價格到了你設定的數字就通知"
        return if (member) line else "怪獸會員專屬・$line"
    }
    /** Unpaid records from today on, soonest first (iPhone `upcoming`). */
    fun upcoming(dividends: List<Dividend>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Dividend> =
        dividends.filter { it.status != DividendStatus.PAID && !it.date.atZone(zone).toLocalDate().isBefore(today) }.sortedBy { it.date }
}

/**
 * 提醒中心 (iPhone `ReminderCenterView`, `AppRoute.reminders`): 除息提醒, 配息入帳提醒, the debit-day reminder, what the
 * notifications show, a way to 到價提醒 and the payments on their way. Turning a reminder on asks for notification
 * permission (Android 13+) only then; any reminder on finishes 設定除息提醒 when it is this month's quest.
 */
@Composable
fun RemindersScreen() {
    val store = LocalAppStore.current
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val confirm = rememberConfirm()
    val testing = LocalUiTesting.current
    val data = store.data
    val s = data.settings
    val portfolio by data.portfolio.collectAsStateWithLifecycle()
    val alerts by data.alerts.collectAsStateWithLifecycle()
    var exOn by remember { mutableStateOf(s.getBool(ExDividendReminders.key)) }
    var payOn by remember { mutableStateOf(s.getBool(DividendReminders.key)) }
    var dcaOn by remember { mutableStateOf(s.getBool(AppSettings.Keys.remind)) }
    var dcaDay by remember { mutableIntStateOf(DCAReminders.shownDay(s.getString(AppSettings.Keys.debitDay)?.toIntOrNull())) }
    var dcaMinutes by remember { mutableIntStateOf(DCAReminders.minutes(s)) }
    var dcaEve by remember { mutableStateOf(s.getBool(AppSettings.Keys.remindEve)) }
    var showAmount by remember { mutableStateOf(s.getString(AppSettings.Keys.remindShowAmount)?.let { it == "true" } ?: true) }
    var exNote by remember { mutableStateOf<String?>(null) }
    var payNote by remember { mutableStateOf<String?>(null) }
    var dcaNote by remember { mutableStateOf<String?>(null) }
    var denied by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }

    fun readPermission() {
        denied = !testing && !androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    fun questDone(firstPlan: Boolean = false) {
        data.updateGame { g ->
            var next = g.complete(QuestTrigger.REMINDER_SET, data.now()).first
            if (firstPlan) next = next.complete(QuestTrigger.FIRST_PLAN_SET, data.now()).first
            next
        }
    }
    fun turnOn(which: String) {
        when (which) {
            "ex" -> {
                exOn = true; s.putBool(ExDividendReminders.key, true)
                val count = ReminderSync.exDividends(); if (payOn) ReminderSync.dividends()
                exNote = ReminderCenterText.exScheduled(count); questDone()
            }
            "pay" -> {
                payOn = true; s.putBool(DividendReminders.key, true)
                payNote = ReminderCenterText.paymentScheduled(ReminderSync.dividends()); questDone()
            }
            "dca" -> {
                s.putString(AppSettings.Keys.debitDay, dcaDay.toString()); dcaOn = true; s.putBool(AppSettings.Keys.remind, true)
                dcaNote = null; questDone(firstPlan = true); ReminderSync.dca()
            }
        }
        confirm(null)
    }
    fun refused(which: String) {
        when (which) { "ex" -> exNote = ReminderCenterText.denied; "pay" -> payNote = ReminderCenterText.denied; "dca" -> dcaNote = ReminderCenterText.denied }
        readPermission()
    }
    // POST_NOTIFICATIONS is a runtime permission from Android 13 (API 33), asked with RequestPermission (checked 2026-12-12:
    // https://developer.android.com/develop/ui/views/notifications/notification-permission). Asked only when a reminder is turned on.
    val permissionLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val which = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (granted) turnOn(which) else refused(which)
    }
    /** Asks for POST_NOTIFICATIONS (Android 13+, API 33) only when a reminder is turned on, as the iPhone asks then. */
    fun request(which: String) {
        val needs = !testing && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needs) { pending = which; permission.launchExpecting(permissionLock, Manifest.permission.POST_NOTIFICATIONS) } else turnOn(which)
    }

    LaunchedEffect(Unit) { if (exOn || payOn || dcaOn) questDone() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { readPermission() }

    SkinPage(testTag = "reminders") {
        ToolPageHeader("REMINDERS", "提醒中心", "除息、入帳、扣款日通知你")
        if (denied) {
            SkinCard(Modifier.testTag("reminder-denied")) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("通知已在手機設定關閉", style = skinText(SkinFont.Title(16f), p.ink))
                    Text("下面開著的提醒都不會出現。到手機的「設定」› 通知 › 存股獸 打開就好。", style = skinText(SkinFont.Body(13f), p.sub))
                    SkinButton("打開手機設定", onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
                    }, modifier = Modifier.testTag("reminder-open-settings"))
                }
            }
        }
        SkinSection("除息與入帳", subtitle = "依官方除息資料與你的配息紀錄") {
            RecordToggleRow("除息提醒", exOn, { on ->
                if (on) request("ex") else {
                    exOn = false; s.putBool(ExDividendReminders.key, false); ReminderSync.exDividends()
                    if (payOn) ReminderSync.dividends(); exNote = "已關閉除息提醒。"
                }
            }, subtitle = "持有或自選的 ETF 除息日前一天早上 9 點", tag = "reminder-exdiv-toggle")
            exNote?.let { RecordNote(it, Modifier.padding(bottom = 6.dp)) }
            SkinDivider(seed = 2uL)
            RecordToggleRow("配息入帳提醒", payOn, { on ->
                if (on) request("pay") else {
                    payOn = false; s.putBool(DividendReminders.key, false); ReminderSync.dividends(); payNote = "已關閉並清除排程提醒。"
                }
            }, subtitle = "已公告／預估配息的預計入帳日早上 9 點", tag = "reminder-dividend-toggle")
            payNote?.let { RecordNote(it, Modifier.padding(bottom = 6.dp)) }
            SkinDivider(seed = 6uL)
            SkinLinkRow("配息行事曆", "除息、發放與你的紀錄，一個月一頁", { nav.push(AppRoute.DividendCalendar) }, Modifier.testTag("reminder-calendar"))
        }
        SkinSection("定期定額", footer = dcaNote) {
            RecordToggleRow("扣款日提醒", dcaOn, { on ->
                if (on) request("dca") else {
                    dcaOn = false; s.putBool(AppSettings.Keys.remind, false); ReminderSync.dca(); dcaNote = "已關閉扣款日提醒。"
                }
            }, subtitle = DCAReminders.summary(dcaOn, dcaDay, dcaMinutes, dcaEve), tag = "reminder-dca-toggle")
            SkinDivider(seed = 3uL)
            Column(Modifier.padding(vertical = 6.dp).alpha(if (dcaOn) 1f else 0.5f).testTag("reminder-dca-day"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("扣款日：每月 $dcaDay 日", style = skinText(SkinFont.Body(15f), p.ink))
                SkinSegmented(DCAReminders.days, dcaDay, { if (dcaOn) { dcaDay = it; s.putString(AppSettings.Keys.debitDay, it.toString()); ReminderSync.dca() } },
                    { "$it" }, tag = { "reminder-dca-day-$it" })
            }
            SkinDivider(seed = 4uL)
            RecordTimeRow("提醒時間", dcaMinutes, { dcaMinutes = it; s.putString(AppSettings.Keys.remindMinutes, it.toString()); ReminderSync.dca() },
                "reminder-dca-time", enabled = dcaOn)
            SkinDivider(seed = 5uL)
            RecordToggleRow("前一天也提醒", dcaEve, { dcaEve = it; s.putBool(AppSettings.Keys.remindEve, it); ReminderSync.dca() }, enabled = dcaOn, tag = "reminder-dca-eve")
        }
        SkinSection("通知內容", footer = "開啟 App 上鎖時，除息與入帳提醒不寫出代號與金額。") {
            RecordToggleRow("通知顯示金額", showAmount, {
                showAmount = it; s.putBool(AppSettings.Keys.remindShowAmount, it)
                // What the lock screen shows changed: every reminder is written again.
                ReminderSync.resyncAll()
            }, subtitle = "扣款與配息金額寫在鎖定畫面上", tag = "reminder-dca-show-amount")
        }
        SkinSection("到價提醒") {
            val member = memberHas(MemberFeature.PRICE_ALERTS)
            Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { nav.push(AppRoute.PriceAlerts) }
                .padding(vertical = 8.dp).testTag("reminder-price-alerts"), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("到價提醒", style = skinText(SkinFont.Title(15f), p.ink))
                        if (!member) SkinImage(SkinArtName.CROWN, Modifier.size(18.dp), description = "怪獸會員")
                    }
                    Text(ReminderCenterText.priceLine(member, alerts.count { it.enabled }), style = skinText(SkinFont.Body(12f), p.sub))
                }
                Text("›", style = skinText(SkinFont.Title(18f), p.sub))
            }
        }
        SkinSectionHeading("即將入帳")
        Text("依你的配息紀錄", style = skinText(SkinFont.Body(12f), p.sub))
        val upcoming = ReminderCenterText.upcoming(portfolio.dividends, LocalDate.now(ZoneId.systemDefault()))
        if (upcoming.isEmpty()) {
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("目前沒有待入帳配息", style = skinText(SkinFont.Title(15f), p.ink))
                    Text("到「配息」記一筆已公告或預估的配息，入帳日就會提醒你。", style = skinText(SkinFont.Body(13f), p.sub))
                    SkinButton("記一筆配息", onClick = { nav.push(AppRoute.DividendForm()) }, primary = false, modifier = Modifier.testTag("reminder-log-dividend"))
                }
            }
        } else {
            SkinCard {
                upcoming.forEach { item -> DividendDateRow(item, data.settings.getBool(AppSettings.Keys.hideAmounts)) { nav.push(AppRoute.DividendDetail(item.id.toString().uppercase())) } }
            }
        }
    }
}

/** One record on its day (iPhone `DividendDateRow`): the day, code and name with its status, and the amount. */
@Composable
fun DividendDateRow(item: Dividend, hidden: Boolean, onClick: () -> Unit) {
    val store = LocalAppStore.current
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(ymdText(item.date).substring(5), style = skinText(SkinFont.Mono(13f), p.accent))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(item.symbol, style = skinText(SkinFont.Title(14f), p.ink))
                Text(store.data.name(item.symbol), style = skinText(SkinFont.Body(13f), p.ink), maxLines = 1)
            }
            SkinTag(item.status.rawValue)
        }
        Text(shown(money(item.amount), hidden), style = skinText(SkinFont.Mono(14f), p.ink))
        Text("›", style = skinText(SkinFont.Title(16f), p.dim))
    }
}
