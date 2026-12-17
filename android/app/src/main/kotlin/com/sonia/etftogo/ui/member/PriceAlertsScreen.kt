package com.sonia.etftogo.ui.member

import com.sonia.etftogo.lock.launchExpecting
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.models.AlertEngine
import com.sonia.etftogo.core.models.MemberFeature
import com.sonia.etftogo.core.models.Portfolio
import com.sonia.etftogo.core.models.PriceAlert
import com.sonia.etftogo.core.models.addAlert
import com.sonia.etftogo.core.support.AppDataError
import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.monthDay
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.core.support.regionDecimalSeparator
import com.sonia.etftogo.core.support.typedNumber
import com.sonia.etftogo.reminders.LocalReminders
import com.sonia.etftogo.reminders.PriceAlertMonitor
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LocalUiTesting
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.launch

/** 到價提醒's words and checks (iPhone `PriceAlertsView`'s statics). */
object PriceAlertText {
    /** Android's wording of iPhone's 「未取得通知權限，可到 iPhone 設定 › 通知 開啟。」. */
    const val notificationsOff = "未取得通知權限，可到手機的「設定」開啟存股獸的通知。"
    /** iPhone's sentence, its 「iPhone」 said as 「手機」: the background check is PriceAlertWork (about hourly, WorkManager). */
    const val note = "沒有富果金鑰時，以每日收盤價判斷；手機會在背景不定時檢查，不保證即時。"

    /** 「監看中」, 「11/14 已到價，提醒已停用」 or 「已停用」. */
    fun status(alert: PriceAlert): String {
        val fired = alert.firedAt
        if (alert.enabled) return fired?.let { "監看中・上次到價 ${monthDay(it)}" } ?: "監看中"
        if (fired != null) return "${monthDay(fired)} 已到價，提醒已停用"
        return "已停用"
    }

    /** The price typed into the form, read with the phone region's decimal separator, or what is wrong with it. */
    fun price(text: String, decimalSeparator: Char = regionDecimalSeparator()): Double {
        val price = typedNumber(text, decimalSeparator)
        if (price == null || !(price > 0)) throw AppDataError("請輸入大於 0 的價格。")
        if (price > AlertEngine.maxPrice) throw AppDataError("價格太大了，請確認後再試。")
        return price
    }

    fun full() = "已經有 ${AlertEngine.limit} 個提醒（上限）。先刪除不用的，才能再加。"
}

/**
 * 到價提醒 (iPhone `PriceAlertsView`, 怪獸會員): one price per alert, 高於 or 低於; an alert fires once and is switched off.
 * `symbol` is the code the form starts with (「設到價提醒」 on a fund's 詳情, AppRoute.PriceAlert).
 */
@Composable
fun PriceAlertsScreen(symbol: String? = null) {
    val store = LocalAppStore.current
    val data = store.data
    val context = LocalContext.current
    val testing = LocalUiTesting.current
    val scope = rememberCoroutineScope()
    val p = LocalSkin.current.palette
    val alerts by data.alerts.collectAsStateWithLifecycle()
    val access by store.membership.access.collectAsStateWithLifecycle()

    var symbolText by remember { mutableStateOf(symbol ?: "") }
    var above by remember { mutableStateOf(true) }
    var targetText by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }
    var notificationsOff by remember { mutableStateOf(false) }
    val code = symbolText.trim().uppercase()
    val full = alerts.size >= AlertEngine.limit

    // POST_NOTIFICATIONS (API 33+), asked with the first alert or when alerts are here from a backup, never in UI tests
    // (https://developer.android.com/develop/ui/views/notifications/notification-permission, checked 2026-12-12).
    val askLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> notificationsOff = !granted }
    fun askIfNeeded() {
        if (testing) return
        if (Build.VERSION.SDK_INT >= 33 && !LocalReminders.allowed(context)) ask.launchExpecting(askLock, Manifest.permission.POST_NOTIFICATIONS)
        else notificationsOff = !LocalReminders.allowed(context)
    }
    LaunchedEffect(access.has(MemberFeature.PRICE_ALERTS)) {
        if (access.has(MemberFeature.PRICE_ALERTS) && alerts.isNotEmpty()) askIfNeeded()
    }

    fun change(action: () -> String?) { formError = action() }
    fun add() {
        formError = null
        if (!DataChecks.code(code) || (store.market.funds.none { it.id == code } && store.market.quote(code) == null)) {
            formError = "找不到這個代號，請確認後再試。"; return
        }
        val price = try { PriceAlertText.price(targetText) } catch (e: Exception) { formError = e.message; return }
        val next = try { Portfolio(alerts = alerts).addAlert(code, above, price).first } catch (e: Exception) { formError = e.message; return }
        data.saveAlerts(next.alerts.orEmpty())?.let { formError = it; return }
        targetText = ""
        if (testing) return
        askIfNeeded()
        scope.launch { PriceAlertMonitor.check(context, data, store.market, store.membership) }
    }

    SkinPage(testTag = "price-alerts") {
        ToolPageHeader("ALERTS", "到價提醒", "價格到了你設定的數字就通知")
        MemberLock(MemberFeature.PRICE_ALERTS, preview = { Preview() }) {
            SkinSection("新增提醒") {
                val known = if (DataChecks.code(code)) store.market.quote(code)?.let { "${store.market.name(code)}・目前 ${priceText(it.price)}（${it.date.replace("-", "/")}）" } else null
                SkinFormRow("代號", subtitle = known) { RecordField(symbolText, { symbolText = it }, "例如 0050", tag = "price-alert-symbol") }
                SkinDivider(seed = 1uL)
                SkinFormRow("條件") {
                    SkinSegmented(listOf(true, false), above, { above = it }, title = { if (it) "高於" else "低於" })
                }
                SkinDivider(seed = 2uL)
                SkinFormRow("價格") { RecordField(targetText, { targetText = it }, "價格", unit = "元", number = true, tag = "price-alert-price") }
                formError?.let { Text(it, style = skinText(SkinFont.Body(12f), p.up), modifier = Modifier.padding(top = 6.dp).testTag("price-alert-error")) }
                if (full) Text(PriceAlertText.full(), style = skinText(SkinFont.Body(12f), p.up), modifier = Modifier.padding(vertical = 10.dp).testTag("price-alert-full"))
                else SkinButton("加入提醒", onClick = { add() }, stretch = true, modifier = Modifier.padding(vertical = 10.dp).testTag("price-alert-add"))
                if (notificationsOff) Text(PriceAlertText.notificationsOff, style = skinText(SkinFont.Body(12f), p.up), modifier = Modifier.padding(bottom = 8.dp))
            }
            SkinSection("我的提醒") {
                Text("我的提醒 ${alerts.size}／${AlertEngine.limit}", style = skinText(SkinFont.Mono(12f), p.sub),
                    modifier = Modifier.padding(vertical = 6.dp).testTag("price-alert-count"))
                if (alerts.isEmpty()) Text("還沒有提醒。", style = skinText(SkinFont.Body(14f), p.sub), modifier = Modifier.padding(bottom = 6.dp))
                alerts.forEach { alert ->
                    SkinDivider(seed = 3uL)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(alert.symbol, style = skinText(SkinFont.Mono(14f), p.ink))
                                Text(store.market.name(alert.symbol), style = skinText(SkinFont.Body(12f), p.sub), maxLines = 1)
                            }
                            Text(alert.condition, style = skinText(SkinFont.Title(17f), p.ink), modifier = Modifier.testTag("price-alert-condition-${alert.symbol}"))
                            Text(PriceAlertText.status(alert), style = skinText(SkinFont.Body(12f), p.sub))
                        }
                        Switch(alert.enabled, { on -> change { data.saveAlerts(alerts.map { if (it.id == alert.id) it.copy(enabled = on) else it }) } },
                            modifier = Modifier.testTag("price-alert-switch-${alert.symbol}").semantics { contentDescription = "${alert.symbol} ${alert.condition} 提醒" },
                            colors = SwitchDefaults.colors(checkedTrackColor = p.accent))
                        Text("🗑", style = skinText(SkinFont.Body(16f), p.sub),
                            modifier = Modifier.defaultMinSize(44.dp, 44.dp).clickable { change { data.saveAlerts(alerts.filter { it.id != alert.id }) } }
                                .padding(12.dp).semantics { contentDescription = "刪除 ${alert.symbol} ${alert.condition}" })
                    }
                }
                Text("每個提醒到價一次後自動停用，打開開關可以再提醒一次。", style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.padding(vertical = 8.dp))
            }
        }
        Text(PriceAlertText.note, style = skinText(SkinFont.Body(11f), p.sub), modifier = Modifier.testTag("price-alerts-note"))
    }
}

/** Made-up alerts behind the lock: what the screen looks like, never anyone's own. */
@Composable
private fun Preview() {
    val p = LocalSkin.current.palette
    SkinCard {
        Text("我的提醒", style = skinText(SkinFont.Body(12f), p.sub))
        listOf(Triple("範例 ETF A", "高於 200", "監看中") to true, Triple("範例 ETF B", "低於 18.5", "11/13 已到價，提醒已停用") to false).forEach { (item, on) ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.first, style = skinText(SkinFont.Title(14f), p.ink))
                    Text(item.second, style = skinText(SkinFont.Title(17f), p.ink))
                    Text(item.third, style = skinText(SkinFont.Body(12f), p.sub))
                }
                Switch(on, null)
            }
        }
    }
}
