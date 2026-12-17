package com.sonia.etftogo.core.importing

import com.sonia.etftogo.core.support.DataChecks
import com.sonia.etftogo.core.support.icuPattern
import com.sonia.etftogo.core.support.isUnicodeWhiteSpace
import com.sonia.etftogo.core.support.swiftDescription

/**
 * Port of iPhone App/AI/PDFHoldingsImport.swift `TDCCStatement`. Reads holdings from the text of a 集保 (TDCC) statement
 * PDF by rules, on the phone: each listed ETF code and the balance (餘額) beside it. A statement shows shares, never what
 * they cost, so every row comes back without a cost.
 *
 * The layouts handled, as the PDF's text gives them:
 * - a table: titles on one line (證券代號 證券名稱 上月餘額 本月增加 本月減少 本月餘額), a row per code; the balance is the
 *   figure under the balance title, counting the figures from the right;
 * - labelled lines: 證券代號 0050 … 餘額 1,000;
 * - a ledger: rows dated 113/11/05 under a code, each with the balance after it; the last row's balance counts.
 * A code missing from the ETF list (a stock, say) closes the row before it, so its figures never land on an ETF.
 * Total lines (合計、總計、小計) belong to no code. Nothing is guessed: a row whose balance cannot be told apart is
 * dropped, and the screen offers the AI reading or typing it in.
 */
object TDCCStatement {
    /** Titles of the balance column (shares held after the period). */
    val balanceTitles: Set<String> = setOf("餘額", "本月餘額", "本日餘額", "庫存餘額", "集保餘額", "期末餘額", "結存", "結存股數", "股數",
        "庫存股數", "持有股數", "集保股數", "集保庫存", "現股庫存", "庫存數量", "持有數量", "集保庫存股數")
    /** Titles of a balance counted in 張 (1,000 shares). */
    val lotTitles: Set<String> = setOf("張數", "庫存張數", "持有張數")
    /** Titles of other figures on the same row: movements, the previous balance, prices and values. */
    val figureTitles: Set<String> = setOf("上月餘額", "前月餘額", "前日餘額", "上期餘額", "期初餘額", "本月增加", "本月減少", "本日增加", "本日減少",
        "增加", "減少", "存入", "領出", "轉入", "轉出", "數量", "異動股數", "異動數量", "參考市價", "參考價",
        "市價", "收盤價", "參考市值", "市值", "金額")
    /** Titles of the code and the name columns. */
    val codeTitles: Set<String> = setOf("證券代號", "股票代號", "代號", "代碼", "證券代碼")
    val nameTitles: Set<String> = setOf("證券名稱", "股票名稱", "名稱", "有價證券名稱")

    private enum class Column { CODE, NAME, BALANCE, LOTS, FIGURE, TEXT }

    fun parse(lines: List<String>, listing: ScreenshotImport.Listing): List<ScreenshotImport.Row> {
        val order = mutableListOf<String>()
        val shares = mutableMapOf<String, Double>()
        var current: String? = null
        var header: List<Column>? = null
        for (line in lines) {
            val words = tokens(line)
            if (words.isEmpty()) continue
            if (words.any { "合計" in it || "總計" in it || "小計" in it }) { current = null; continue }
            val columns = headerColumns(words)
            if (columns != null) { header = columns; continue }
            val found = holding(words, listing)
            if (found != null) {
                current = found.code
                if (found.code !in order) order.add(found.code)
            } else if (unlisted(words)) {
                current = null
                continue
            }
            val code = current ?: continue
            // Figures after the code, or the whole line when it names no code (a ledger row or a labelled line). A later
            // balance of the same code replaces an earlier one: a ledger's last row is the balance now.
            val start = found?.let { it.index + 1 } ?: 0
            val rest = words.subList(start, words.size)
            val dated = rest.firstOrNull()?.let(::isDate) == true
            balance(rest, header, found != null, dated)?.let { shares[code] = it }
        }
        return order.mapNotNull { code ->
            val value = shares[code] ?: return@mapNotNull null
            if (value > 0) ScreenshotImport.Row(symbol = code, shares = value) else null
        }
    }

    /**
     * The balance a line gives: a balance title with its figure beside it; else, under a row of titles, the figure in the
     * balance column; else the one figure written in 股 or 張; else the line's only figure. A line that names no code
     * counts only when it is labelled, or dated (a ledger row) with at least two figures under the titles, so a page
     * number or a stray figure never becomes a balance.
     */
    private fun balance(words: List<String>, header: List<Column>?, named: Boolean, dated: Boolean): Double? {
        for (j in 0 until words.size - 1) {
            val title = words[j]
            if (title !in balanceTitles && title !in lotTitles) continue
            val figure = amount(words[j + 1]) ?: continue
            return heldShares(figure, title in lotTitles)
        }
        if (!named && !dated) return null
        val figures = words.mapNotNull(::amount)
        if (figures.isEmpty()) return null
        if (header != null) {
            val numeric = header.filter { it == Column.BALANCE || it == Column.LOTS || it == Column.FIGURE }
            val at = numeric.indexOfFirst { it == Column.BALANCE || it == Column.LOTS }
            if (at >= 0) {
                val lots = numeric[at] == Column.LOTS
                // Figures line up with the titles; a row with a blank cell still has its balance last when the balance
                // is the last column.
                if (figures.size == numeric.size) return heldShares(figures[at], lots)
                if (at == numeric.size - 1 && (named || figures.size >= 2)) return heldShares(figures.last(), lots)
                return null
            }
        }
        if (!named) return null
        val marked = figures.filter { it.unit }
        if (marked.size == 1) return heldShares(marked[0], false)
        if (figures.size == 1) return heldShares(figures[0], false)
        return null
    }

    /** The shares a figure stands for: counted in 張 (1,000 shares) when its column or its own unit says so. */
    private fun heldShares(figure: Figure, lots: Boolean): Double? = whole(figure.number * if (lots || figure.lots) 1000.0 else 1.0)

    /** A share count is a whole number; anything else (a price) is not a balance. */
    private fun whole(value: Double): Double? =
        if (value.isFinite() && value >= 0 && value == Math.rint(value) && value < 1e10) value else null

    /** A row of titles: two or more known titles and no figures. Words that are no known title are text columns. */
    private fun headerColumns(words: List<String>): List<Column>? {
        var known = 0
        val columns = mutableListOf<Column>()
        for (word in words) {
            if (amount(word) != null || DataChecks.code(word.uppercase())) return null
            val column = when (word) {
                in codeTitles -> Column.CODE
                in nameTitles -> Column.NAME
                in balanceTitles -> Column.BALANCE
                in lotTitles -> Column.LOTS
                in figureTitles -> Column.FIGURE
                else -> Column.TEXT
            }
            if (column != Column.TEXT) known += 1
            columns.add(column)
        }
        return if (known >= 2 && columns.any { it == Column.BALANCE || it == Column.LOTS }) columns else null
    }

    private class Found(val index: Int, val code: String)

    /** The ETF a line names: a listed code, else a word that is exactly one listed name. */
    private fun holding(words: List<String>, listing: ScreenshotImport.Listing): Found? {
        for ((i, word) in words.withIndex()) {
            val upper = word.uppercase()
            if (DataChecks.code(upper) && listing.knows(upper)) return Found(i, upper)
        }
        for ((i, word) in words.withIndex()) {
            if (ideographs(word) < 2) continue
            val codes = listing.exact(word)
            if (codes.size == 1) return Found(i, codes[0])
        }
        return null
    }

    /** A code missing from the ETF list beside a name: a holding this import does not take. */
    private fun unlisted(words: List<String>): Boolean = words.indices.any { i ->
        DataChecks.code(words[i].uppercase()) && listOf(i - 1, i + 1).any { j -> j in words.indices && ideographs(words[j]) >= 2 }
    }

    private val date = Regex("^[0-9]{2,4}[/.\\-][0-9]{1,2}([/.\\-][0-9]{1,2})?$")

    /** 113/11/05, 2024-11-05 or 11/05: a ledger row's date. */
    fun isDate(word: String): Boolean = date.matches(word)

    private class Figure(val number: Double, val lots: Boolean, val unit: Boolean)

    private val figure = Regex("^([0-9]{1,3}(,[0-9]{3})+|[0-9]+)(\\.[0-9]+)?$")

    /** A plain figure such as 1,000, 1000股 or 2張; dates, signed figures and percentages are not. */
    private fun amount(word: String): Figure? {
        var text = word
        var lots = false
        var unit = false
        if (text.endsWith("張")) { lots = true; unit = true; text = text.dropLast(1) } else if (text.endsWith("股")) { unit = true; text = text.dropLast(1) }
        if (!figure.matches(text)) return null
        val number = text.replace(",", "").toDoubleOrNull() ?: return null
        if (!number.isFinite()) return null
        return Figure(number, lots, unit)
    }

    private fun ideographs(text: String): Int = text.codePoints().filter { Character.isIdeographic(it) }.count().toInt()

    /** Every title, longest first, as one regular-expression alternation. */
    private val titleAlternation: String by lazy {
        (balanceTitles + lotTitles + figureTitles).sortedByDescending { it.length }.joinToString("|")
    }

    private val rewrites: List<Pair<Regex, String>> by lazy {
        listOf(
            icuPattern("[(（]([0-9]{4,6}[A-Z]?)[)）]").toRegex() to " $1 ", // 元大台灣50(0050)
            icuPattern("(?<![0-9,.])([0-9]{4,6}[A-Z]?)(?=\\p{Han})(?![股張])(?!元(?!大))").toRegex() to "$1 ", // 0050元大台灣50
            icuPattern("(?<=\\p{Han})(?=[0-9]{4,6}[A-Z]?(?![0-9,.]))").toRegex() to " ", // 元大台灣50 written before its code
            icuPattern("($titleAlternation)(?=[0-9])").toRegex() to "$1 ", // 餘額1,000
        )
    }

    /**
     * The words of a line: full-width digits, letters and punctuation made plain, colons made spaces, codes split from
     * names and titles from their figures.
     */
    fun tokens(line: String): List<String> {
        val plain = StringBuilder()
        line.codePoints().forEach { scalar ->
            when (scalar) {
                0xFF1A, 0x3A, 0x3000 -> plain.append(' ')
                in 0xFF01..0xFF5E -> plain.appendCodePoint(scalar - 0xFEE0)
                else -> plain.appendCodePoint(scalar)
            }
        }
        var text = plain.toString()
        for ((pattern, template) in rewrites) text = pattern.replace(text, template)
        val words = mutableListOf<String>()
        val word = StringBuilder()
        text.codePoints().forEach { scalar ->
            if (isUnicodeWhiteSpace(scalar)) {
                if (word.isNotEmpty()) { words.add(word.toString()); word.clear() }
            } else word.appendCodePoint(scalar)
        }
        if (word.isNotEmpty()) words.add(word.toString())
        return words
    }
}

/**
 * What the AI reading (`etftogo-ai` kind `pdf_holdings`) answers: iPhone App/AI/AIContracts.swift `AIHoldingLots`.
 * Read leniently there (a missing field is "" or 0, a bad lot is dropped); the app's client does the same.
 */
data class AIHoldingLots(val lots: List<Lot>, val notes: List<String>) {
    data class Lot(val code: String, val name: String, val shares: Double, val unitCost: Double, val date: String)
}

/**
 * Port of iPhone `PDFHoldings`: 集保 PDF 匯入's steps around the rules: the drafts the broker import checks, what is sent to
 * the AI when the rules find nothing, and what to fix before the preview.
 */
object PDFHoldings {
    /** What the rules read from the file (a statement is a few pages; more is not a statement). */
    const val readLimit = 200_000
    /**
     * What the AI reading is sent at most, in UTF-16 units: the Edge Function's LIMITS.pdfText, which keeps it all. A
     * statement's few pages fit; a longer text is cut at a line ([aiText]) and the screen says so.
     */
    const val textLimit = 10_000

    private val newlines = Regex("\r\n|[\n\r\u000B\u000C\u0085  ]")

    /** The rules' rows, from the plain page text or, when that finds nothing, the line-by-line text. */
    fun found(texts: List<String>, listing: ScreenshotImport.Listing): List<ScreenshotImport.Row> {
        for (text in texts) {
            val rows = TDCCStatement.parse(text.split(newlines), listing)
            if (rows.isNotEmpty()) return rows
        }
        return emptyList()
    }

    /** One draft per row: the code and the shares, the cost left for the person (a statement has none). */
    fun drafts(rows: List<ScreenshotImport.Row>): List<ScreenshotImport.Draft> = rows.map { ScreenshotImport.Draft.of(it) }

    /** The AI's lots as drafts, ETF codes only, and how many lots were left out ([Picked.left]). */
    data class Picked(val drafts: List<ScreenshotImport.Draft>, val left: Int)

    /**
     * The AI's lots as drafts, ETF codes only; `left` counts the lots dropped for a code missing from the list (or no
     * shares). A cost the text gave is a price per share.
     */
    fun drafts(lots: List<AIHoldingLots.Lot>, knows: (String) -> Boolean): Picked {
        val drafts = mutableListOf<ScreenshotImport.Draft>()
        var left = 0
        for (lot in lots) {
            val code = lot.code.trim().uppercase()
            if (!DataChecks.code(code) || !knows(code) || !(lot.shares > 0)) { left += 1; continue }
            var draft = ScreenshotImport.Draft(symbol = code, shares = plain(lot.shares))
            if (lot.unitCost > 0) draft = draft.copy(cost = plain(lot.unitCost), perShare = true)
            drafts.add(draft)
        }
        return Picked(drafts, left)
    }

    /**
     * What to fix before the preview, in a statement's words (the broker import's own messages speak of screenshots);
     * null when every draft is ready for `BrokerPreview.make`.
     */
    fun problem(drafts: List<ScreenshotImport.Draft>): String? {
        if (drafts.isEmpty()) return "沒有可以匯入的持股。"
        for ((offset, draft) in drafts.withIndex()) {
            val code = draft.symbol.trim().uppercase()
            val place = "第 ${offset + 1} 筆"
            if (code.isEmpty()) return "${place}還沒有代號，請填入或刪除這一筆。"
            val count = draft.shareCount
            if (count == null || !(count > 0)) return "$place $code 還沒有股數，請對照對帳單填入。"
            val cost = draft.costValue
            if (cost == null || !(cost >= 0)) {
                return "$place $code 還沒有成本。集保對帳單不會寫成本，請填入你買進的${if (draft.perShare) "每股價格" else "總成本"}。"
            }
        }
        return null
    }

    /** 「會送出的資料」 for the AI reading. */
    fun lines(file: String, characters: Int, sent: Int? = null): List<String> {
        val lines = mutableListOf("從「$file」讀出的文字，共 $characters 字（只有文字，不傳檔案本身）")
        if (sent != null && sent < characters) lines.add("對帳單很長，只送前 $sent 字；後面的內容不會讀到")
        lines.add("送出是為了找出 ETF 代號與股數，交給你逐筆確認")
        lines.add("不會送出：檔案、PDF 密碼、你的帳號名稱與 e-mail")
        return lines
    }

    /** The text sent and whether some stays on the phone. */
    data class Sent(val text: String, val clipped: Boolean)

    /**
     * The text the AI reading is sent: whole lines from the start while they fit [textLimit], so no row of the statement
     * is cut in half (a first line longer than that is cut to it); `clipped` when some stays on the phone.
     */
    fun aiText(text: String): Sent {
        if (text.length <= textLimit) return Sent(text, false)
        val kept = mutableListOf<String>()
        var total = 0
        for (line in text.split("\n")) {
            val extra = line.length + if (kept.isEmpty()) 0 else 1
            if (total + extra > textLimit) break
            kept.add(line)
            total += extra
        }
        val sent = if (kept.isEmpty()) prefixUtf16(text, textLimit) else kept.joinToString("\n")
        return Sent(sent, true)
    }

    /** iPhone `AIText.prefix(_:utf16:)`: the longest start of [text] within [limit] UTF-16 units, never half a character. */
    fun prefixUtf16(text: String, limit: Int): String {
        if (text.length <= limit) return text
        var end = 0
        val iterator = java.text.BreakIterator.getCharacterInstance()
        iterator.setText(text)
        var next = iterator.next()
        while (next != java.text.BreakIterator.DONE && next <= limit) { end = next; next = iterator.next() }
        return text.substring(0, end)
    }

    /** Swift `text.count`: the characters a person sees (grapheme clusters). */
    fun characters(text: String): Int {
        val iterator = java.text.BreakIterator.getCharacterInstance()
        iterator.setText(text)
        var count = 0
        while (iterator.next() != java.text.BreakIterator.DONE) count += 1
        return count
    }

    fun plain(value: Double): String =
        if (value == Math.rint(value) && Math.abs(value) < 1e15) value.toLong().toString() else swiftDescription(value)
}

/**
 * Port of iPhone App/AI/PDFText.swift's pure steps: what was read from a PDF, cut at a page boundary once `limit` UTF-16
 * units are in. Reading the PDF itself is the app's (`ui/backup/PdfTextReader`).
 */
object PDFText {
    data class Extract(val text: String, val pages: Int, val readPages: Int, val clipped: Boolean)

    /** iPhone `PDFText.Problem`, same words. */
    enum class Problem(val message: String) {
        UNREADABLE("這個檔案打不開，請確認是 PDF 檔。"),
        LOCKED("這份 PDF 有密碼，請輸入密碼再讀取。"),
        WRONG_PASSWORD("密碼不對，請再試一次。"),
        NO_TEXT("這份 PDF 讀不到文字，可能整份都是圖片，換一份試試。"),
    }

    class Failure(val problem: Problem) : Exception(problem.message)

    /** Bigger files are not opened: a prospectus or a statement is a few MB. */
    const val fileLimit = 50_000_000

    /**
     * Whole pages while they fit in `limit`; the first page with text is cut to the limit when even it is longer. Pages
     * without text (pictures) count as read but add nothing.
     */
    fun clip(pages: List<String>, limit: Int, pageCount: Int): Extract {
        val pieces = mutableListOf<String>()
        var read = 0
        var total = 0
        var cut = false
        for (page in pages) {
            val extra = if (page.isEmpty()) 0 else page.length + if (pieces.isEmpty()) 0 else 1
            if (total + extra > limit) {
                if (pieces.isEmpty()) {
                    pieces.add(PDFHoldings.prefixUtf16(page, limit))
                    read += 1
                }
                cut = true
                break
            }
            if (page.isNotEmpty()) pieces.add(page)
            read += 1
            total += extra
        }
        return Extract(pieces.joinToString("\n"), pageCount, read, cut || read < pageCount)
    }

    private val newlines = Regex("\r\n|[\n\r\u000B\u000C\u0085  ]")

    /** Each line with its runs of spaces made one space, and blank lines dropped. */
    fun tidy(text: String): String = text.split(newlines).map { line ->
        val words = mutableListOf<String>()
        val word = StringBuilder()
        line.codePoints().forEach { c ->
            if (isUnicodeWhiteSpace(c)) { if (word.isNotEmpty()) { words.add(word.toString()); word.clear() } } else word.appendCodePoint(c)
        }
        if (word.isNotEmpty()) words.add(word.toString())
        words.joinToString(" ")
    }.filter { it.isNotEmpty() }.joinToString("\n")
}
