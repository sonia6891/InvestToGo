package com.sonia.etftogo.ui.backup

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonia.etftogo.core.importing.BrokerPreview
import com.sonia.etftogo.core.importing.ScreenshotImport
import com.sonia.etftogo.core.models.Fund
import com.sonia.etftogo.core.support.decimal
import com.sonia.etftogo.core.support.money
import com.sonia.etftogo.core.support.priceText
import com.sonia.etftogo.ui.design.FixedColors
import com.sonia.etftogo.ui.design.LocalSkin
import com.sonia.etftogo.ui.design.SkinButton
import com.sonia.etftogo.ui.design.SkinDivider
import com.sonia.etftogo.ui.design.SkinFont
import com.sonia.etftogo.ui.design.SkinFormRow
import com.sonia.etftogo.ui.design.SkinSection
import com.sonia.etftogo.ui.design.SkinSegmented
import com.sonia.etftogo.ui.design.palette
import com.sonia.etftogo.ui.design.skinText
import com.sonia.etftogo.ui.records.RecordField

/**
 * The words the screenshot and 集保 PDF imports write from what was read (iPhone `BrokerView` and `PDFDraftRow`), kept
 * apart from the screens for the tests.
 */
object ImportDraftText {
    fun listedName(symbol: String, funds: List<Fund>): String {
        val code = symbol.trim().uppercase()
        return funds.firstOrNull { it.id == code }?.name ?: "（不在 ETF 名單）"
    }

    /** iPhone BrokerView `title(_:)`. */
    fun title(draft: ScreenshotImport.Draft, funds: List<Fund>): String {
        val code = draft.symbol.trim().uppercase()
        if (code.isNotEmpty()) return "$code ${listedName(code, funds)}"
        return if (draft.seen.isEmpty()) "新的一筆" else "「${draft.seen}」"
    }

    /** iPhone PDFDraftRow `title`. */
    fun pdfTitle(draft: ScreenshotImport.Draft, funds: List<Fund>): String {
        val code = draft.symbol.trim().uppercase()
        return if (code.isEmpty()) "新的一筆" else "$code ${listedName(code, funds)}"
    }

    /** Shares, cost per share, total and, with a price, market value and gain (iPhone BrokerView `figures`). */
    fun figures(typed: ScreenshotImport.Draft, price: Double?): String? {
        // What was typed, read with the phone region's decimal separator.
        val draft = typed.canonical()
        val shares = draft.shareCount ?: return null
        val total = draft.totalCost ?: return null
        val average = draft.averageCost ?: return null
        val parts = mutableListOf("${decimal(shares)} 股", "每股成本 ${priceText(average)} 元", "總成本 ${money(total)} 元")
        if (price != null) {
            val value = price * shares
            val gain = value - total
            parts += listOf("現價 ${priceText(price)} 元", "市值約 ${money(value)} 元", "損益約 " + (if (gain >= 0) "+" else "") + money(gain) + " 元")
        }
        return parts.joinToString(" · ")
    }

    /** The red line over a lot whose name fits no single code. */
    fun unresolved(draft: ScreenshotImport.Draft): String? {
        if (draft.symbol.isNotEmpty() || draft.seen.isEmpty()) return null
        return if (draft.choices.isEmpty()) "截圖上的「${draft.seen}」對不到 ETF 名單，請填代號。"
        else "截圖上的「${draft.seen}」有 ${draft.choices.size} 個可能，請選擇代號。"
    }

    /** A 融券 lot listed as not imported (iPhone `describe`). */
    fun describe(row: ScreenshotImport.Row, funds: List<Fund>): String {
        val parts = mutableListOf(if (row.symbol.isEmpty()) "「${row.name ?: ""}」" else "${row.symbol} ${listedName(row.symbol, funds)}")
        row.shares?.let { parts.add("${decimal(it)} 股") }
        row.cost?.let { parts.add("總成本 ${money(it)}") }
        return parts.joinToString(" · ")
    }

    /** What reading the screenshots came to (iPhone BrokerView `read(_:)`'s notes); null when there is nothing to say. */
    fun readNotes(pages: Int, drafts: List<ScreenshotImport.Draft>, skipped: Int, failed: Int): String? {
        val notes = mutableListOf<String>()
        if (drafts.isNotEmpty()) notes.add("已從 $pages 張截圖讀出 ${drafts.size} 批，請在上方逐筆對照確認。同一檔分批買進的會分列，匯入時再依現股／融資合併。")
        val unsure = drafts.count { it.costNote != null }
        if (unsure > 0) notes.add("其中 $unsure 批的成本看不出是每股價格還是總金額，已留空待確認。")
        val unresolved = drafts.count { it.symbol.isEmpty() }
        if (unresolved > 0) notes.add("其中 $unresolved 批只辨識出名稱，請選擇或填入代號。")
        if (skipped > 0) notes.add("另有 $skipped 筆融券不匯入。")
        if (failed > 0) notes.add("有 $failed 張圖片無法辨識。")
        if (drafts.isEmpty() && skipped == 0 && pages > 0) notes.add("截圖裡沒有找到 ETF 名單中的代號或名稱。請確認截圖有顯示庫存清單，或到「持有 › 新增持有」逐筆輸入。")
        return if (notes.isEmpty()) null else notes.joinToString("\n")
    }
}

/** 「成本全部當作每股價格」 and 「成本全部當作總金額」. */
@Composable
fun CostBasisButtons(drafts: List<ScreenshotImport.Draft>, onDrafts: (List<ScreenshotImport.Draft>) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SkinButton("成本全部當作每股價格", onClick = { onDrafts(drafts.map { it.copy(perShare = true) }) }, primary = false, stretch = true)
        SkinButton("成本全部當作總金額", onClick = { onDrafts(drafts.map { it.copy(perShare = false) }) }, primary = false, stretch = true)
    }
}

/**
 * One lot read from a screenshot (iPhone BrokerView `draftSection`): its code (picked from the names it could be, or
 * typed), 現股 or 融資, shares and cost, with the figures they make and any doubt about the cost.
 */
@Composable
fun ScreenshotDraftSection(number: Int, draft: ScreenshotImport.Draft, funds: List<Fund>, price: (String) -> Double?,
                           onChange: (ScreenshotImport.Draft) -> Unit, onRemove: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinSection("第 $number 筆 · ${ImportDraftText.title(draft, funds)} · ${draft.kind.rawValue}") {
        ImportDraftText.unresolved(draft)?.let {
            Text(it, style = skinText(SkinFont.Body(11f), FixedColors.red), modifier = Modifier.padding(vertical = 6.dp))
        }
        if (draft.choices.isNotEmpty() && (draft.symbol.isEmpty() || draft.symbol in draft.choices)) {
            SkinFormRow("選擇代號") { ChoiceMenu(draft, funds) { onChange(draft.copy(symbol = it)) } }
            SkinDivider(seed = 31u)
        }
        SkinFormRow("代號") { RecordField(draft.symbol, { onChange(draft.copy(symbol = it)) }, "例如 0050 或 00878", tag = "broker-draft-symbol-$number") }
        SkinDivider(seed = 32u)
        SkinFormRow("類別") {
            SkinSegmented(listOf(ScreenshotImport.Kind.CASH, ScreenshotImport.Kind.MARGIN), draft.kind, { onChange(draft.copy(kind = it)) }, { it.rawValue })
        }
        SkinDivider(seed = 33u)
        SkinFormRow("股數") { RecordField(draft.shares, { onChange(draft.copy(shares = it)) }, "未辨識，請填寫", unit = "股", number = true, tag = "broker-draft-shares-$number") }
        SkinDivider(seed = 34u)
        SkinFormRow("成本是") { SkinSegmented(listOf(false, true), draft.perShare, { onChange(draft.copy(perShare = it)) }, { if (it) "每股價格" else "總金額" }) }
        SkinDivider(seed = 35u)
        SkinFormRow(if (draft.perShare) "每股成本" else "總成本") {
            RecordField(draft.cost, { onChange(draft.copy(cost = it)) }, if (draft.costNote == null) "未辨識，請填寫" else "成本待確認", unit = "元",
                number = true, tag = "broker-draft-cost-$number")
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val style = SkinFont.Body(11f)
            if (draft.costNote != null && draft.cost.isEmpty()) Text("成本待確認：${draft.costNote}", style = skinText(style, FixedColors.red))
            val latest = price(draft.symbol)
            ImportDraftText.figures(draft, latest)?.let { Text(it, style = skinText(style, p.sub)) }
            draft.canonical().averageCost?.let { BrokerPreview.costWarning(it, latest) }?.let { Text(it, style = skinText(style, FixedColors.red)) }
            draft.note?.let { Text(it, style = skinText(style, FixedColors.red)) }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterEnd) {
            SkinButton("刪除這一筆", onClick = onRemove, primary = false, horizontal = 16.dp, modifier = Modifier.wrapContentWidth())
        }
    }
}

/**
 * One row of 集保 PDF 匯入 (iPhone `PDFDraftRow`): code, shares and the cost the person gives, with the figures they make
 * and a cost far from the price.
 */
@Composable
fun PdfDraftSection(number: Int, draft: ScreenshotImport.Draft, funds: List<Fund>, price: (String) -> Double?,
                    onChange: (ScreenshotImport.Draft) -> Unit, onRemove: () -> Unit) {
    val p = LocalSkin.current.palette
    SkinSection("第 $number 筆 · ${ImportDraftText.pdfTitle(draft, funds)}") {
        SkinFormRow("代號") { RecordField(draft.symbol, { onChange(draft.copy(symbol = it.uppercase())) }, "例如 0050 或 00878", tag = "pdf-draft-symbol-$number") }
        SkinDivider(seed = 81u)
        SkinFormRow("股數") { RecordField(draft.shares, { onChange(draft.copy(shares = it)) }, "請填寫", unit = "股", number = true, tag = "pdf-draft-shares-$number") }
        SkinDivider(seed = 82u)
        SkinFormRow("成本是") { SkinSegmented(listOf(false, true), draft.perShare, { onChange(draft.copy(perShare = it)) }, { if (it) "每股價格" else "總金額" }) }
        SkinDivider(seed = 83u)
        SkinFormRow(if (draft.perShare) "每股成本" else "總成本") {
            RecordField(draft.cost, { onChange(draft.copy(cost = it)) }, "對帳單沒有，請填寫", unit = "元", number = true, tag = "pdf-draft-cost-$number")
        }
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val typed = draft.canonical()
            val shares = typed.shareCount
            val total = typed.totalCost
            val average = typed.averageCost
            if (shares != null && total != null && average != null) {
                Text("${decimal(shares)} 股 · 每股成本 ${priceText(average)} 元 · 總成本 ${money(total)} 元", style = skinText(SkinFont.Body(11f), p.sub))
                val code = draft.symbol.trim().uppercase()
                BrokerPreview.costWarning(average, if (code.isEmpty()) null else price(code))?.let {
                    Text(it, style = skinText(SkinFont.Body(11f), FixedColors.red))
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.CenterEnd) {
            SkinButton("刪除這一筆", onClick = onRemove, primary = false, horizontal = 16.dp, modifier = Modifier.wrapContentWidth())
        }
    }
}

/** The codes a name read from the screenshot could be (iPhone `choiceMenu`). */
@Composable
private fun ChoiceMenu(draft: ScreenshotImport.Draft, funds: List<Fund>, onPick: (String) -> Unit) {
    val p = LocalSkin.current.palette
    var open by remember { mutableStateOf(false) }
    val picked = draft.symbol
    val shown = if (picked.isEmpty()) "未選擇" else "$picked ${ImportDraftText.listedName(picked, funds)}"
    Box {
        Row(Modifier.defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button) { open = true }
            .semantics { contentDescription = "選擇代號：${if (picked.isEmpty()) "未選擇" else picked}" },
            verticalAlignment = Alignment.CenterVertically) {
            Text(shown, style = skinText(SkinFont.Title(13f), p.ink), maxLines = 1)
            Text(" ▾", style = skinText(SkinFont.Title(13f), p.ink))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("未選擇") }, { onPick(""); open = false })
            draft.choices.forEach { code ->
                DropdownMenuItem({ Text("$code ${ImportDraftText.listedName(code, funds)}") }, { onPick(code); open = false })
            }
        }
    }
}
