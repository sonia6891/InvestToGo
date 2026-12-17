package com.sonia.etftogo.ui.ai

import com.sonia.etftogo.lock.launchExpecting
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.ai.AIError
import com.sonia.etftogo.ai.AIKind
import com.sonia.etftogo.ai.AIProspectusInput
import com.sonia.etftogo.ai.AIProspectusSummary
import com.sonia.etftogo.ai.AIUsageCount
import com.sonia.etftogo.ai.ProspectusInput
import com.sonia.etftogo.ai.ProspectusLayout
import com.sonia.etftogo.core.design.SkinArtName
import com.sonia.etftogo.core.importing.PDFHoldings
import com.sonia.etftogo.core.importing.PDFText
import com.sonia.etftogo.ui.backup.PdfPasswordCard
import com.sonia.etftogo.ui.backup.PdfTextReader
import com.sonia.etftogo.ui.design.LoadingFloat
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinChip
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinPage
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.ToolPageHeader
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.member.AILock
import com.sonia.etftogo.ui.member.AILockCopy
import com.sonia.etftogo.ui.member.AITools
import com.sonia.etftogo.ui.shell.LocalAppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** 說明書重點's line on its lock card (iPhone `AIDocTool.prospectus.pitch`); the page header has no subtitle. */
private val PITCH: String get() = AITools.pitch("prospectus")

/**
 * 說明書重點 (會員＋AI, iPhone `ProspectusSummaryView`): the person picks a prospectus PDF, the phone reads its text
 * ([PdfTextReader], whole pages from the first, at most 24,000 UTF-16 units), shows what will be sent and how many pages
 * that is, and the model sorts it under fixed headings: 投資目標, 追蹤指數, 費用, 配息政策, 主要風險. Nothing of the pocket is
 * sent, and the file itself never leaves the phone.
 */
@Composable
fun ProspectusScreen() {
    SkinPage(testTag = "prospectus") {
        ToolPageHeader("AI×DOC", "說明書重點")
        AILock("說明書重點", PITCH, "prospectus", AILockCopy.documents) { ProspectusContent() }
        AIDisclaimer()
    }
}

@Composable
private fun ProspectusContent() {
    val store = LocalAppStore.current
    val context = LocalContext.current
    val p = LocalSkin.current.palette
    val client = rememberAIClient()
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    var fileName by remember { mutableStateOf("") }
    var extract by remember { mutableStateOf<PDFText.Extract?>(null) }
    var locked by remember { mutableStateOf<ByteArray?>(null) }
    var password by remember { mutableStateOf("") }
    var wrongPassword by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var showText by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<AIProspectusSummary?>(null) }
    var resultFile by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AIError?>(null) }
    var usage by remember { mutableStateOf<AIUsageCount?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val cleanCode = code.trim().uppercase(Locale.ROOT)
    val name = store.market.funds.firstOrNull { it.id == cleanCode }?.name ?: ""

    // Reads the text off the main thread and guesses the fund from the codes it names most.
    fun read(bytes: ByteArray, key: String?) {
        reading = true
        val known = store.market.funds.map { it.id }.toSet()
        scope.launch {
            try {
                val found = withContext(Dispatchers.IO) { PdfTextReader.read(context, bytes, key, ProspectusInput.TEXT_LIMIT) }
                locked = null; password = ""; wrongPassword = false
                extract = found
                code = ProspectusInput.guessCode(found.text, known) ?: ""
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

    val pickLock = com.sonia.etftogo.ui.shell.LocalAppStore.current.lock
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        message = null; failure = null; locked = null; password = ""; wrongPassword = false
        try {
            val resolver = context.contentResolver
            val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
            }
            if (size != null && size > PDFText.fileLimit) throw PDFText.Failure(PDFText.Problem.UNREADABLE)
            val bytes = (resolver.openInputStream(uri) ?: throw com.sonia.etftogo.core.support.AppDataError("無法讀取這個檔案，請重新選擇。")).use { it.readBytes() }
            if (bytes.size > PDFText.fileLimit) throw PDFText.Failure(PDFText.Problem.UNREADABLE)
            extract = null; result = null; showText = false
            fileName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: (uri.lastPathSegment ?: "")
            read(bytes, null)
        } catch (e: Exception) { message = e.message }
    }

    fun run() {
        val current = extract ?: return
        if (working || PDFHoldings.characters(current.text) < ProspectusInput.MINIMUM) return
        working = true
        failure = null
        val input = AIProspectusInput(cleanCode, name, current.text)
        val file = fileName
        scope.launch {
            try {
                val answer = client.prospectus(input)
                result = answer.output
                resultFile = file
                answer.usage?.let { usage = it }
            } catch (e: AIError) {
                failure = e
            } catch (_: Exception) {
                failure = AIError.Failed
            }
            working = false
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SkinButton(if (extract == null) "選擇說明書 PDF" else "換一份 PDF", onClick = { pick.launchExpecting(pickLock, arrayOf("application/pdf")) },
                primary = extract == null, stretch = true, enabled = !reading && !working, modifier = Modifier.fillMaxWidth().testTag("prospectus-pick"))
            Text("公開說明書可到投信官網或公開資訊觀測站下載。", style = skinText(SkinFont.Body(11f), p.sub))
        }
        if (reading) LoadingFloat(Modifier.fillMaxWidth(), art = SkinArtName.TOOLS)
        if (locked != null) {
            PdfPasswordCard(password, { password = it }, wrongPassword,
                unlock = { locked?.takeIf { password.isNotEmpty() }?.let { read(it, password) } },
                cancel = { locked = null; password = ""; wrongPassword = false })
        }
        message?.let { Text(it, style = skinText(SkinFont.Body(13f), p.ink), modifier = Modifier.testTag("prospectus-message")) }
        result?.let { ProspectusResultView(it, resultFile) }
        if (working) AIWorking()
        failure?.let { AIErrorCard(it, retry = ::run) }
        extract?.let { found ->
            if (PDFHoldings.characters(found.text) < ProspectusInput.MINIMUM) {
                Text("這份 PDF 幾乎沒有文字，可能都是圖片，換一份試試。", style = skinText(SkinFont.Body(13f), p.sub))
            } else {
                SkinSection("這份說明書") {
                    SkinFormRow("ETF 代號", subtitle = name.ifEmpty { "選填" }) {
                        AIField(code, { code = it }, "例如 00878", "prospectus-code", characters = true)
                    }
                }
                SkinButton(if (result == null) "整理重點" else "再整理一次", onClick = ::run, stretch = true, enabled = !working,
                    modifier = Modifier.fillMaxWidth().testTag("prospectus-run"))
                AISendPreview(ProspectusInput.lines(fileName, cleanCode, name, found.text, found.pages, found.readPages, found.clipped)) {
                    SkinChip(if (showText) "收起文字" else "看要送出的文字", selected = showText, onClick = { showText = !showText })
                    if (showText) SelectionContainer { Text(ProspectusInput.peek(found.text), style = skinText(SkinFont.Mono(11f), p.sub)) }
                }
            }
        }
        AIUsageLine(usage, AIKind.PROSPECTUS, client)
    }
}

/** The file it comes from (根據「…」整理), the model's one-line summary, then the headings. */
@Composable
private fun ProspectusResultView(summary: AIProspectusSummary, file: String) {
    val p = LocalSkin.current.palette
    Column(Modifier.fillMaxWidth().testTag("prospectus-result"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("根據「$file」整理，以說明書原文為準。", style = skinText(SkinFont.Body(12f), p.sub))
        if (summary.summary.isNotEmpty()) Text(summary.summary, style = skinText(SkinFont.Body(14f), p.ink))
        ProspectusLayout.blocks(summary).forEach { block ->
            AIAnswerCard(block.title) {
                block.lines.forEach { line ->
                    // Bulleted when the card has more than one line, dimmed when nothing was found.
                    Text(if (block.lines.size > 1) "・$line" else line, style = skinText(SkinFont.Body(13f), if (block.found) p.ink else p.sub),
                        modifier = Modifier.padding(0.dp))
                }
            }
        }
    }
}
