package com.sonia.etftogo.ui.backup

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonia.etftogo.ai.AIClient
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIHoldingsSource
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIProof
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.importing.BrokerPreview
import com.sonia.etftogo.core.importing.PDFHoldings
import com.sonia.etftogo.core.importing.PDFText
import com.sonia.etftogo.core.importing.ScreenshotImport
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.data.importBroker
import com.sonia.etftogo.nav.AppRoute
import com.sonia.etftogo.nav.LocalNavigator
import com.sonia.etftogo.net.HttpClient
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LoadingFloat
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinCard
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinImage
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.RecordField
import com.sonia.etftogo.ui.records.RecordToggleRow
import com.sonia.etftogo.ui.records.ValueLine
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** iPhone `AICopy`: written by the app, never by the model. */
object AICopy {
    const val disclaimer = "內容僅供參考，不構成投資建議"
    const val privacy = "按下送出後，上面列出的資料會經由我們的伺服器交給 AI 服務產生回覆；回覆不會被保存，也不會拿去訓練模型。"
}

/** 集保 PDF 匯入's words that depend on what was read (iPhone `HoldingsPDFImportView`), kept apart for the tests. */
object HoldingsPdfText {
    fun read(found: Int): String = if (found == 0)
        "對帳單裡沒有讀到 ETF 名單中的代號與股數。可以請 AI 幫忙讀（會員＋AI），或按「新增一筆」自己填。"
    else "已從對帳單讀出 $found 檔 ETF 的股數，請逐筆對照確認。集保對帳單不會寫成本，請填入每一筆的總成本或每股價格。"

    fun ai(made: PDFHoldings.Picked, notes: List<String>): String {
        val lines = mutableListOf(if (made.drafts.isEmpty()) "AI 也沒有找到 ETF 的代號與股數，可以按「新增一筆」自己填。"
            else "AI 讀出 ${made.drafts.size} 筆，請逐筆對照對帳單確認，並填入成本。")
        if (made.left > 0) lines.add("另有 ${made.left} 筆不在 ETF 名單，沒有列出。")
        lines += notes.map { "AI 的提醒：$it" }
        return lines.joinToString("\n")
    }

    fun replaceNote(replace: Boolean) = if (replace)
        "對帳單列出的是這個帳戶的全部庫存：會移除這個帳戶先前匯入、但這次沒有的部位。其他帳戶與手動紀錄保留。"
    else "只新增或更新這次的部位；沒列出的舊部位保留。"
}

/**
 * 集保 PDF 匯入 (iPhone `HoldingsPDFImportView`): a 集保 statement PDF the person picks is read on this phone
 * ([PdfTextReader]), its ETF codes and balances found by rules (core `TDCCStatement`), and listed for the person to check
 * and give each a cost (a statement has none). Only when the rules find nothing can a 會員＋AI subscriber send the text
 * (never the file) to the AI reading (`etftogo-ai`, kind `pdf_holdings`). The rows then go the broker import's way:
 * `BrokerPreview.make(drafts)`, its warnings, 「確認匯入」 and its dialog, and `importBroker`, which keeps a recovery copy
 * first. Nothing is written before that confirmation.
 */
@Composable
fun HoldingsPdfScreen() {
    val store = LocalAppStore.current
    val data = store.data
    val context = LocalContext.current
    val nav = LocalNavigator.current
    val p = LocalSkin.current.palette
    val access by store.membership.access.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val funds = store.market.funds

    var broker by remember { mutableStateOf("") }
    var account by remember { mutableStateOf("集保帳戶") }
    var fileName by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var wrongPassword by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var drafts by remember { mutableStateOf<List<ScreenshotImport.Draft>>(emptyList()) }
    var preview by remember { mutableStateOf<BrokerPreview?>(null) }
    var replace by remember { mutableStateOf(true) }
    var confirmation by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }
    var unread by remember { mutableStateOf(false) }

    val client = remember {
        AIClient({ store.account.accessToken() }, { AIProof.of(store.entitlement.value, store.developer.value) },
            HttpClient(readTimeoutMs = 90_000))
    }
    fun price(symbol: String): Double? = symbol.trim().uppercase().takeIf { it.isNotEmpty() }?.let { store.market.quote(it)?.price }
    fun setDrafts(next: List<ScreenshotImport.Draft>) { drafts = next; preview = null }

    // Reads the text off the main thread, plain first and line by line when the plain text gives nothing.
    fun read(bytes: ByteArray, key: String?) {
        reading = true
        val listing = ScreenshotImport.Listing(funds.map { it.id to it.name })
        scope.launch {
            try {
                val (plain, rows) = withContext(Dispatchers.IO) {
                    val plain = PdfTextReader.read(context, bytes, key, PDFHoldings.readLimit)
                    var rows = PDFHoldings.found(listOf(plain.text), listing)
                    if (rows.isEmpty()) {
                        runCatching { PdfTextReader.read(context, bytes, key, PDFHoldings.readLimit, byLine = true) }.getOrNull()
                            ?.let { rows = PDFHoldings.found(listOf(it.text), listing) }
                    }
                    plain.text to rows
                }
                locked = null; password = ""; wrongPassword = false
                text = plain
                drafts = PDFHoldings.drafts(rows)
                unread = drafts.isEmpty()
                message = HoldingsPdfText.read(drafts.size)
            } catch (e: PDFText.Failure) {
                when (e.problem) {
                    PDFText.Problem.LOCKED -> { locked = bytes; wrongPassword = false }
                    PDFText.Problem.WRONG_PASSWORD -> { locked = bytes; wrongPassword = true }
                    else -> message = e.message
                }
            } catch (e: Exception) {
                message = e.message
            }
            reading = false
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        preview = null; drafts = emptyList(); message = null; failure = null; unread = false; text = ""
        locked = null; password = ""; wrongPassword = false; replace = true
        try {
            fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: (uri.lastPathSegment ?: "")
            val size = context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
            if (size != null && size > PDFText.fileLimit) throw PDFText.Failure(PDFText.Problem.UNREADABLE)
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            if (bytes.size > PDFText.fileLimit) throw PDFText.Failure(PDFText.Problem.UNREADABLE)
            read(bytes, null)
        } catch (e: Exception) { message = e.message }
    }

    fun askAI() {
        if (working || text.isEmpty()) return
        working = true
        failure = null
        scope.launch {
            try {
                val answer = client.pdfHoldings(PDFHoldings.aiText(text).text, AIHoldingsSource.PDF)
                answer.usage?.let { usage = it }
                val made = PDFHoldings.drafts(answer.output.lots) { code -> funds.any { it.id == code } }
                drafts = made.drafts
                preview = null
                message = HoldingsPdfText.ai(made, answer.output.notes)
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    SkinPage(testTag = "holdings-pdf") {
        ToolPageHeader("TDCC", "集保 PDF 匯入", "讀出集保對帳單上的 ETF 股數，逐筆確認後匯入")
        SkinSection("集保對帳單", footer = "同券商同暱稱會更新同一組庫存；請勿輸入完整帳號或密碼。") {
            Text("選集保的電子對帳單 PDF，存股獸會在手機上讀出 ETF 代號與股數。對帳單不會寫買進成本，讀出後請逐筆填入。",
                style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.padding(vertical = 8.dp))
            SkinDivider(seed = 1u)
            SkinFormRow("券商名稱") { RecordField(broker, { broker = it; preview = null }, "例如 國泰證券", tag = "pdf-import-broker") }
            SkinDivider(seed = 2u)
            SkinFormRow("帳戶暱稱") { RecordField(account, { account = it; preview = null }, "例如 集保帳戶", tag = "pdf-import-account") }
        }
        SkinButton("選擇集保對帳單 PDF", onClick = { pick.launch(arrayOf("application/pdf")) }, stretch = true, enabled = !reading,
            modifier = Modifier.testTag("pdf-import-pick"))
        Text("檔案只在這支手機上讀取，不會上傳。", style = skinText(SkinFont.Body(11f), p.sub))
        if (reading) LoadingFloat(Modifier.fillMaxWidth(), text = "讀取中・正在讀 PDF 的文字", art = SkinArtName.TOOLS)

        if (locked != null) {
            PdfPasswordCard(password, { password = it }, wrongPassword,
                unlock = { locked?.takeIf { password.isNotEmpty() }?.let { read(it, password) } },
                cancel = { locked = null; password = ""; wrongPassword = false })
        }

        if (unread && drafts.isEmpty()) {
            if (access.hasAI) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (working) AIWorkingRow()
                    failure?.let { AIErrorCard(it, retry = ::askAI) }
                    SkinButton("請 AI 幫忙讀", onClick = ::askAI, stretch = true, enabled = !working, modifier = Modifier.testTag("pdf-import-ai"))
                    AISendPreview(PDFHoldings.lines(fileName, PDFHoldings.characters(text), PDFHoldings.characters(PDFHoldings.aiText(text).text)))
                    AIUsageLine(usage, AIKind.PDF_HOLDINGS, client)
                }
            } else if (access.aiOnSale) {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            SkinImage(SkinArtName.CROWN, Modifier.size(18.dp))
                            Text("格式認不出來的對帳單，會員＋AI 可以幫你讀。", style = skinText(SkinFont.Body(13f), p.ink))
                        }
                        SkinButton("看看會員＋AI", onClick = { nav.push(AppRoute.MemberAI) }, primary = false)
                    }
                }
            }
        }

        if (unread || drafts.isNotEmpty()) {
            if (drafts.isNotEmpty()) {
                SkinSection("對照對帳單確認 · ${drafts.size} 筆",
                    footer = "股數以股為單位（1 張 = 1,000 股）。成本填含手續費的台幣金額；同一檔的多筆會合併，平均成本＝總成本÷總股數。") {
                    CostBasisButtons(drafts, ::setDrafts)
                }
            }
            drafts.forEachIndexed { i, draft ->
                PdfDraftSection(i + 1, draft, funds, ::price,
                    onChange = { next -> setDrafts(drafts.map { if (it.id == draft.id) next else it }) },
                    onRemove = { setDrafts(drafts.filter { it.id != draft.id }) })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SkinButton("新增一筆", onClick = { setDrafts(drafts + ScreenshotImport.Draft()) }, primary = false, stretch = true,
                    modifier = Modifier.weight(1f).testTag("pdf-import-add"))
                SkinButton("驗證並預覽", onClick = {
                    val problem = PDFHoldings.problem(drafts)
                    if (problem != null) { preview = null; message = problem }
                    else try {
                        preview = BrokerPreview.make(drafts, broker, account, funds); message = null
                    } catch (e: Exception) { preview = null; message = e.message }
                }, stretch = true, enabled = drafts.isNotEmpty(), modifier = Modifier.weight(1f).testTag("pdf-import-check"))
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
                        Text("${h.symbol} ${h.name}", style = skinText(SkinFont.Title(13f), p.ink))
                        Text("${decimal(h.shares)} 股 · 總成本 ${money(h.cost)} · 平均 ${priceText(h.unitCost)} 元", style = skinText(SkinFont.Body(11f), p.sub))
                    }
                }
            }
            val warnings = made.warnings(::price)
            if (warnings.isNotEmpty()) {
                SkinCard {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        warnings.forEach { Text(it, style = skinText(SkinFont.Body(11f), FixedColors.red)) }
                    }
                }
            }
            SkinCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RecordToggleRow("替換此帳戶先前匯入的庫存", replace, { replace = it }, tag = "pdf-import-replace")
                    Text(HoldingsPdfText.replaceNote(replace), style = skinText(SkinFont.Body(11f), p.sub))
                }
            }
            SkinButton("確認匯入 ${made.holdings.size} 筆", onClick = { confirmation = true }, stretch = true, modifier = Modifier.testTag("pdf-import-confirm"))
        }
        message?.let { SkinCard { Text(it, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.testTag("pdf-import-message")) } }
        Text(AICopy.disclaimer, style = skinText(SkinFont.Mono(11f), p.sub), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("ai-disclaimer"))
    }

    if (confirmation) {
        AlertDialog(onDismissRequest = { confirmation = false }, title = { Text("將匯入庫存，並先保存一份復原備份。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmation = false
                    val made = preview ?: return@TextButton
                    try {
                        data.importBroker(made, replace)
                        message = "已匯入 ${made.holdings.size} 筆。"
                        preview = null; drafts = emptyList(); unread = false; text = ""
                    } catch (e: Exception) { message = e.message }
                }, modifier = Modifier.testTag("pdf-import-now")) { Text("匯入") }
            },
            dismissButton = { TextButton(onClick = { confirmation = false }) { Text("取消") } })
    }
}

/**
 * Asks for the password of an encrypted PDF (iPhone `PDFPasswordCard`). The password is used once to open the file on
 * this phone and is never kept or sent.
 */
@Composable
private fun PdfPasswordCard(password: String, onPassword: (String) -> Unit, failed: Boolean, unlock: () -> Unit, cancel: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinSection("這份 PDF 有密碼", footer = "密碼只用來在這支手機上打開檔案，不會存下，也不會送出。") {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (failed) Text(PDFText.Problem.WRONG_PASSWORD.message, style = skinText(SkinFont.Body(12f), FixedColors.red))
            OutlinedTextField(password, onPassword, Modifier.fillMaxWidth().testTag("pdf-password"),
                placeholder = { Text("PDF 密碼", style = skinText(SkinFont.Body(15f), p.dim)) },
                singleLine = true, textStyle = skinText(SkinFont.Body(15f), p.ink),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = p.accent, unfocusedBorderColor = p.line, cursorColor = p.accent))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SkinButton("取消", onClick = cancel, primary = false, stretch = true, modifier = Modifier.weight(1f))
                SkinButton("打開", onClick = unlock, stretch = true, enabled = password.isNotEmpty(), modifier = Modifier.weight(1f).testTag("pdf-unlock"))
            }
        }
    }
}

/** While the model writes (iPhone `AIWorking`). */
@Composable
private fun AIWorkingRow() {
    val p = LocalSkin.current.palette
    Row(Modifier.fillMaxWidth().testTag("ai-working"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(18.dp), color = p.accent, strokeWidth = 2.dp)
        Text("存股獸想一想…", style = skinText(SkinFont.Body(13f), p.sub))
    }
}

/** What went wrong, and the one thing to do about it: the plan, the account, or 「再試一次」 (iPhone `AIErrorCard`). */
@Composable
private fun AIErrorCard(error: AIError, retry: () -> Unit) {
    val p = LocalSkin.current.palette
    val nav = LocalNavigator.current
    val access by LocalAppStore.current.membership.access.collectAsStateWithLifecycle()
    SkinCard(Modifier.testTag("ai-error")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(error.message ?: "", style = skinText(SkinFont.Body(13f), p.ink))
            when {
                error == AIError.NotMember -> if (access.aiOnSale) SkinButton("看看會員＋AI", onClick = { nav.push(AppRoute.MemberAI) })
                error == AIError.NotSignedIn -> SkinButton("前往帳號", onClick = { nav.push(AppRoute.Account) })
                error.retries -> SkinButton("再試一次", onClick = retry, primary = false)
            }
        }
    }
}

/** 「會送出的資料」: every line the request will carry, shown before the person sends it (iPhone `AISendPreview`). */
@Composable
private fun AISendPreview(lines: List<String>) {
    val p = LocalSkin.current.palette
    SkinSection("會送出的資料", subtitle = "只有這些，按送出才會傳", footer = AICopy.privacy, modifier = Modifier.testTag("ai-send-preview")) {
        Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            lines.forEach { Text("・$it", style = skinText(SkinFont.Body(12f), p.ink)) }
        }
    }
}

/**
 * 「本月已用 3／20 次」: the count an answer came back with, or, before any answer, this month's count asked for once when
 * the screen shows it (nothing when signed out or the service can not be reached). iPhone `AIUsageLine`.
 */
@Composable
private fun AIUsageLine(usage: AIUsageCount?, kind: AIKind, client: AIClient) {
    val p = LocalSkin.current.palette
    var opened by remember { mutableStateOf<AIUsageCount?>(null) }
    LaunchedEffect(kind) {
        if (usage == null && opened == null) opened = runCatching { client.usage(kind) }.getOrNull()
    }
    (usage ?: opened)?.let { shown ->
        Text("本月已用 ${shown.used}／${shown.cap} 次", style = skinText(SkinFont.Mono(11f), p.sub), modifier = Modifier.testTag("ai-usage"))
    }
}
