package com.sonia.etftogo.ui.backup

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.core.analytics.SellCosts
import com.sonia.etftogo.core.importing.BrokerMapping
import com.sonia.etftogo.core.importing.BrokerPreview
import com.sonia.etftogo.core.importing.CSVTable
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.importBroker
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinPageTitle
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.BrokerFeeRows
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.records.ValueLine
import com.sonia.etftogo.ui.shell.LocalAppStore

/** 券商持有資料's words that depend on choices (iPhone BrokerView), kept apart for the tests. */
object BrokerText {
    fun columnsFooter(totalCost: Boolean) = if (totalCost) "總成本會除以股數，轉成每股成本。" else "成本欄會直接當成每股台幣成本。"
    fun replaceNote(replace: Boolean, skippedCodes: Boolean) =
        (if (replace) "會移除這個帳戶先前匯入、但本次檔案已沒有的部位。其他帳戶與手動紀錄保留。" else "只新增或更新本檔部位；檔案未列出的舊部位保留。") +
            (if (replace && skippedCodes) "略過列上的代號保留上次匯入的庫存。" else "")
    fun otherCost(totalCost: Boolean) =
        if (totalCost) "成本欄看起來是每股價格：請關閉「成本欄是總成本」再預覽。" else "成本欄看起來是總成本：請打開「成本欄是總成本」再預覽。"
    fun column(headers: List<String>, i: Int) = if (i in headers.indices) "${i + 1}. ${headers[i]}" else "未選擇"
}

/**
 * 券商持有資料 (iPhone `BrokerView`): a broker's inventory from its CSV, columns matched by hand, previewed and imported.
 * The file comes in through the Storage Access Framework's `OpenDocument`
 * (https://developer.android.com/training/data-storage/shared/documents-files).
 *
 * Not on Android yet: 從截圖匯入. iPhone reads screenshots on the phone with Apple's Vision text recognition; Android has
 * no built-in equivalent, and an on-device reader (such as ML Kit's Chinese text recognition) is a new dependency the
 * owner has not approved, so the button is left out rather than shown doing nothing.
 */
@Composable
fun BrokerScreen() {
    val store = LocalAppStore.current
    val data = store.data
    val nav = LocalNavigator.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val portfolio by data.portfolio.collectAsStateWithLifecycle()

    var broker by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("") }
    var feeRate by remember { mutableStateOf(SellCosts.standard) }
    var table by remember { mutableStateOf<CSVTable?>(null) }
    var mapping by remember { mutableStateOf(BrokerMapping(-1, -1, -1, -1)) }
    var preview by remember { mutableStateOf<BrokerPreview?>(null) }
    var costHint by remember { mutableStateOf<String?>(null) }
    var replace by remember { mutableStateOf(false) }
    var confirmation by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    fun price(symbol: String): Double? = symbol.trim().uppercase().takeIf { it.isNotEmpty() }?.let { store.market.quote(it)?.price }
    fun setMapping(next: BrokerMapping) { mapping = next; preview = null }

    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        preview = null; table = null; message = null; replace = false
        try {
            val value = CSVTable.parse(context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            table = value; mapping = BrokerMapping.guessing(value)
        } catch (e: Exception) { message = e.message }
    }

    SkinPage(testTag = "broker") {
        SkinPageTitle("券商持有資料")
        SkinSection("所有券商：持有對帳單匯入", footer = "同券商同暱稱會更新同一組庫存；請勿輸入完整帳號或密碼。成本請先換算為台幣。") {
            Text("可匯入券商匯出的 CSV，再選擇對應欄位；不能匯出 CSV 的券商（例如國泰證券），可改用庫存畫面截圖。這是檔案匯入，尚未連接券商帳戶自動同步。",
                style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.padding(vertical = 8.dp))
            SkinDivider(seed = 1u)
            BrokerFeeRows(broker, { broker = it; preview = null }, feeRate, { feeRate = it }, data.settings, portfolio.holdings.map { it.broker },
                "broker-import-name", placeholder = "券商名稱", inForm = true)
            SkinDivider(seed = 2u)
            SkinFormRow("帳戶暱稱") { RecordField(account, { account = it; preview = null }, "例如主要帳戶", tag = "broker-import-account") }
        }
        SkinButton("選擇庫存 CSV", onClick = { open.launch(arrayOf("text/comma-separated-values", "text/csv", "text/plain", "application/octet-stream")) },
            stretch = true, modifier = Modifier.testTag("broker-import-csv"))
        SkinButton("從集保 PDF 匯入", onClick = { nav.push(AppRoute.HoldingsPDF) }, primary = false, stretch = true,
            modifier = Modifier.testTag("broker-import-pdf"))

        table?.let { t ->
            SkinSection("對應欄位 · ${t.rows.size} 筆", footer = BrokerText.columnsFooter(mapping.totalCost)) {
                ColumnRow("ETF 代號", mapping.symbol, t.headers) { setMapping(mapping.copy(symbol = it)) }
                SkinDivider(seed = 11u)
                ColumnRow("名稱（選填）", mapping.name, t.headers) { setMapping(mapping.copy(name = it)) }
                SkinDivider(seed = 12u)
                ColumnRow("持有數量", mapping.shares, t.headers) { setMapping(mapping.copy(shares = it)) }
                SkinDivider(seed = 13u)
                ColumnRow("成本", mapping.cost, t.headers) { setMapping(mapping.copy(cost = it)) }
                SkinDivider(seed = 14u)
                RecordToggleRow("數量以張為單位（1 張 = 1,000 股）", mapping.lots, { setMapping(mapping.copy(lots = it)) })
                SkinDivider(seed = 15u)
                RecordToggleRow("成本欄是總成本", mapping.totalCost, { setMapping(mapping.copy(totalCost = it)) })
            }
            SkinButton("驗證並預覽", onClick = {
                try {
                    val made = BrokerPreview.make(t, mapping, broker, account, store.market.funds)
                    preview = made; message = null
                    // When the costs look wrong, whether reading the cost column the other way fits the prices better.
                    val now = made.warnings(::price).size
                    costHint = if (now == 0) null else runCatching {
                        BrokerPreview.make(t, mapping.copy(totalCost = !mapping.totalCost), broker, account, store.market.funds)
                    }.getOrNull()?.takeIf { it.warnings(::price).size < now }?.let { BrokerText.otherCost(mapping.totalCost) }
                } catch (e: Exception) { preview = null; message = e.message }
            }, stretch = true, modifier = Modifier.testTag("broker-preview"))
        }

        preview?.let { made ->
            SkinSection("確認匯入內容") {
                ValueLine("券商", made.broker)
                SkinDivider(seed = 51u)
                ValueLine("筆數", "${made.holdings.size}")
                SkinDivider(seed = 52u)
                ValueLine("總成本（台幣）", money(made.totalCost))
                made.holdings.take(20).forEach { h ->
                    SkinDivider()
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text("${h.symbol} ${h.name}" + (if (h.broker.endsWith("（融資）")) " · 融資" else ""), style = skinText(SkinFont.Title(13f), p.ink))
                        Text("${decimal(h.shares)} 股 · 總成本 ${money(h.cost)} · 平均 ${priceText(h.unitCost)} 元", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
            }
            val warnings = made.warnings(::price)
            if (warnings.isNotEmpty() || costHint != null || made.skipped.isNotEmpty()) {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        warnings.forEach { Text(it, style = skinText(SkinFont.Body(11f), FixedColors.red)) }
                        costHint?.let { Text(it, style = skinText(SkinFont.Body(11f), FixedColors.red)) }
                        if (made.skipped.isNotEmpty()) {
                            Text("略過 ${made.skipped.size} 列，不會匯入：", style = skinText(SkinFont.Body(11f), FixedColors.red))
                            made.skipped.take(20).forEach { Text(it, style = skinText(SkinFont.Body(11f), p.ink)) }
                            if (made.skipped.size > 20) Text("另有 ${made.skipped.size - 20} 列略過。", style = skinText(SkinFont.Body(11f), p.sub))
                        }
                    }
                }
            }
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecordToggleRow("替換此帳戶先前匯入的庫存", replace, { replace = it }, tag = "broker-replace")
                    Text(BrokerText.replaceNote(replace, made.skippedCodes.isNotEmpty()), style = skinText(SkinFont.Body(11f), p.sub))
                }
            }
            SkinButton("確認匯入 ${made.holdings.size} 筆", onClick = { confirmation = true }, stretch = true, modifier = Modifier.testTag("broker-confirm"))
        }
        message?.let { SkinCard { Text(it, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.testTag("broker-message")) } }
    }

    if (confirmation) {
        AlertDialog(onDismissRequest = { confirmation = false }, title = { Text("將匯入庫存，並先保存一份復原備份。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = false
                    val made = preview ?: return@TextButton
                    try {
                        SellCosts.remember(feeRate, broker, data.settings)
                        data.importBroker(made, replace)
                        message = "已匯入 ${made.holdings.size} 筆。"
                        preview = null; table = null
                    } catch (e: Exception) { message = e.message }
                }, modifier = Modifier.testTag("broker-import-now")) { Text("匯入") }
            },
            dismissButton = { TextButton(onClick = { confirmation = false }) { Text("取消") } })
    }
}

/** A column picked from the file's titles (iPhone `column(_:selection:table:)`). */
@Composable
private fun ColumnRow(title: String, selection: Int, headers: List<String>, onSelect: (Int) -> Unit) {
    val p = LocalSkin.current.palette
    var open by remember { mutableStateOf(false) }
    SkinFormRow(title) {
        Box {
            Row(Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { open = true }, verticalAlignment = Alignment.CenterVertically) {
                Text(BrokerText.column(headers, selection), style = skinText(SkinFont.Title(13f), p.ink), maxLines = 1)
                Text(" ▾", style = skinText(SkinFont.Title(13f), p.ink))
            }
            DropdownMenu(open, { open = false }) {
                DropdownMenuItem({ Text("未選擇") }, { onSelect(-1); open = false })
                headers.indices.forEach { i -> DropdownMenuItem({ Text("${i + 1}. ${headers[i]}") }, { onSelect(i); open = false }) }
            }
        }
    }
}

