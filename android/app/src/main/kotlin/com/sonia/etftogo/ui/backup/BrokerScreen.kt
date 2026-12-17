package com.sonia.etftogo.ui.backup

import com.sonia.etftogo.lock.launchExpecting
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.runtime.rememberCoroutineScope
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
import com.sonia.etftogo.core.importing.ScreenshotImport
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.importBroker
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.LoadingFloat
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
import kotlinx.coroutines.launch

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
 * 券商持有資料 (iPhone `BrokerView`): a broker's inventory from its CSV (columns matched by hand) or from screenshots read
 * on the phone, checked row by row, previewed and then imported. The CSV comes in through the Storage Access
 * Framework's `OpenDocument` (https://developer.android.com/training/data-storage/shared/documents-files); screenshots
 * through the photo picker (`PickMultipleVisualMedia`, no storage permission;
 * https://developer.android.com/training/data-storage/shared/photo-picker), read by [ScreenshotReader] (ML Kit, on the
 * phone) and parsed by core [ScreenshotImport] as on iPhone.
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
    var drafts by remember { mutableStateOf<List<ScreenshotImport.Draft>>(emptyList()) }
    var skipped by remember { mutableStateOf<List<ScreenshotImport.Row>>(emptyList()) }
    var reading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun price(symbol: String): Double? = symbol.trim().uppercase().takeIf { it.isNotEmpty() }?.let { store.market.quote(it)?.price }
    fun setMapping(next: BrokerMapping) { mapping = next; preview = null }
    fun setDrafts(next: List<ScreenshotImport.Draft>) { drafts = next; preview = null }

    // Reads the chosen screenshots one by one, then lists what was found for the user to check (iPhone `read(_:)`).
    val shotsLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val shots = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        reading = true; preview = null; table = null; drafts = emptyList(); skipped = emptyList(); message = null
        scope.launch {
            val listing = ScreenshotImport.Listing(store.market.funds.map { it.id to it.name })
            val pages = mutableListOf<List<ScreenshotImport.Row>>()
            var failed = 0
            for ((index, uri) in uris.withIndex()) {
                progress = "正在辨識第 ${index + 1}／${uris.size} 張截圖…"
                try { pages.add(ScreenshotImport.parse(ScreenshotReader.lines(context, uri), listing)) } catch (_: Exception) { failed += 1 }
            }
            val review = ScreenshotImport.review(pages)
            // The fields show the region's numbers; `canonical()` reads what is typed back for the import.
            drafts = review.rows.map { ScreenshotImport.Draft.of(it, price(it.symbol)).regional() }; skipped = review.short
            // Screenshots show the whole inventory, so importing them again replaces what this account imported before.
            replace = true
            message = ImportDraftText.readNotes(pages.size, drafts, skipped.size, failed)
            reading = false; progress = ""
        }
    }

    val openLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        preview = null; table = null; drafts = emptyList(); skipped = emptyList(); message = null; replace = false
        try {
            val value = CSVTable.parse((context.contentResolver.openInputStream(uri) ?: throw com.sonia.etftogo.core.support.AppDataError("無法讀取這個檔案，請重新選擇。")).use { it.readBytes() })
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
        SkinButton("選擇庫存 CSV", onClick = { open.launchExpecting(openLock, arrayOf("text/comma-separated-values", "text/csv", "text/plain", "application/octet-stream")) },
            stretch = true, modifier = Modifier.testTag("broker-import-csv"))
        SkinButton("從截圖匯入", onClick = { shots.launchExpecting(shotsLock, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            primary = false, stretch = true, enabled = !reading, modifier = Modifier.testTag("broker-import-screenshots"))
        Text("庫存很長時可捲動分段截圖，一次選多張（最多 20 張）；截圖重疊處完全相同的列只算一次，同一檔分批買進的會分列顯示。只有名稱沒有代號也可以。文字只在這支手機上辨識，不會上傳。",
            style = skinText(SkinFont.Body(11f), p.sub))
        // The third way in: a 集保 e-statement PDF, read on the phone.
        SkinButton("從集保 PDF 匯入", onClick = { nav.push(AppRoute.HoldingsPDF) }, primary = false, stretch = true,
            modifier = Modifier.testTag("broker-import-pdf"))
        if (reading) LoadingFloat(Modifier.fillMaxWidth(), text = if (progress.isEmpty()) "讀取中・正在辨識截圖文字" else "讀取中・$progress", art = SkinArtName.TOOLS)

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

        if (drafts.isNotEmpty()) {
            SkinSection("截圖辨識結果 · ${drafts.size} 批",
                footer = "匯入時，同一檔同類別的多批合併成一筆：總成本是每一批的總成本（或每股成本 × 股數）相加，平均成本＝總成本÷總股數。融資另存一筆，券商名稱標「（融資）」。") {
                Text("每一列是截圖上的一批。請逐筆對照截圖確認或修改；沒辨識到的欄位會留空，請自行填入。股數以股為單位（1 張 = 1,000 股），總成本填含手續費的台幣金額。",
                    style = skinText(SkinFont.Body(12f), p.ink), modifier = Modifier.padding(vertical = 8.dp))
                SkinDivider(seed = 21u)
                CostBasisButtons(drafts, ::setDrafts)
            }
            drafts.forEachIndexed { i, draft ->
                ScreenshotDraftSection(i + 1, draft, store.market.funds, ::price,
                    onChange = { next -> setDrafts(drafts.map { if (it.id == draft.id) next else it }) },
                    onRemove = { setDrafts(drafts.filter { it.id != draft.id }) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinButton("新增一筆", onClick = { setDrafts(drafts + ScreenshotImport.Draft()) }, primary = false, stretch = true,
                    modifier = Modifier.weight(1f).testTag("broker-draft-add"))
                SkinButton("驗證並預覽", onClick = {
                    try {
                        // What was typed is read with the phone region's decimal separator ("17,5" is 17.5 in de-DE).
                        preview = BrokerPreview.make(drafts.map { it.canonical() }, broker, account, store.market.funds); costHint = null; message = null
                    } catch (e: Exception) { preview = null; message = e.message }
                }, stretch = true, modifier = Modifier.weight(1f).testTag("broker-draft-preview"))
            }
        }
        if (skipped.isNotEmpty()) {
            SkinSection("不匯入：融券 ${skipped.size} 筆", footer = "融券是借券賣出的放空部位，不是持有的股票，所以不會匯入。") {
                skipped.forEachIndexed { i, row ->
                    if (i > 0) SkinDivider(seed = (40 + i).toULong())
                    Text(ImportDraftText.describe(row, store.market.funds), style = skinText(SkinFont.Body(12f), p.ink),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 36.dp).padding(vertical = 8.dp))
                }
            }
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
                        preview = null; table = null; drafts = emptyList(); skipped = emptyList()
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

