package com.sonia.etftogo.core.importing

import com.sonia.etftogo.core.importing.ScreenshotImport.Row
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * iPhone Tests/PDFHoldingsParseTests.swift, the parts that run without PDFKit: 集保 PDF 匯入's rules on statement text, the
 * drafts they make for the broker import's preview, what the AI reading sends, and PDFText's pure steps. (Reading an
 * actual PDF is the app's PdfTextReader, tested in the app module.)
 */
class PDFHoldingsParseTests {
    /** The ETF list the import checks codes against. 2330 is a stock: never in it. */
    private val listing = ScreenshotImport.Listing(listOf(
        "0050" to "元大台灣50",
        "00878" to "國泰永續高股息",
        "006208" to "富邦台50",
        "0056" to "元大高股息",
        "00679B" to "元大美債20年",
    ))

    private fun parse(lines: List<String>): Map<String, Double> =
        TDCCStatement.parse(lines, listing).associate { it.symbol to it.shares!! }

    // The rules

    @Test fun aTableTakesTheBalanceColumnAndSkipsStocksAndTotals() {
        val lines = listOf(
            "集保結算所 客戶存券異動明細對帳單",
            "證券代號 證券名稱 上月餘額 本月增加 本月減少 本月餘額",
            "0050 元大台灣50 1,000 0 0 1,000",
            "00878 國泰永續高股息 2,000 1,000 0 3,000",
            "2330 台積電 100 0 0 100",
            "006208 富邦台50 0 300 0 300",
            "合計 3,100 1,300 0 4,400",
        )
        val rows = TDCCStatement.parse(lines, listing)
        assertEquals(listOf("0050", "00878", "006208"), rows.map { it.symbol }, "In the statement's order; the stock is not imported")
        assertEquals(mapOf("0050" to 1000.0, "00878" to 3000.0, "006208" to 300.0), parse(lines), "The balance, not the movements")
        assertTrue(rows.all { it.cost == null }, "A statement has no cost")
    }

    @Test fun labelledLinesTakeTheFigureAfterTheBalanceTitle() {
        val lines = listOf("證券代號：00878 證券名稱：國泰永續高股息", "集保庫存股數：2,000", "證券代號：0056 證券名稱：元大高股息", "餘額 5張")
        assertEquals(mapOf("00878" to 2000.0, "0056" to 5000.0), parse(lines), "5 張 is 5,000 shares")
    }

    @Test fun aLedgerKeepsTheLastBalance() {
        val coded = listOf("日期 證券代號 證券名稱 異動股數 餘額", "113/10/05 0050 元大台灣50 500 1,000", "113/11/05 0050 元大台灣50 500 1,500")
        assertEquals(mapOf("0050" to 1500.0), parse(coded))
        // The code once above its dated rows; a page number under them is no balance.
        val block = listOf("證券代號 0056 證券名稱 元大高股息", "日期 摘要 存入 領出 餘額", "113/09/10 買進 1,000 0 1,000", "113/10/10 買進 2,000 0 3,000", "第 2 頁")
        assertEquals(mapOf("0056" to 3000.0), parse(block))
    }

    @Test fun aZeroBalanceIsDroppedAndSubtotalsBelongToNoCode() {
        val lines = listOf("證券代號 證券名稱 本月餘額", "0050 元大台灣50 0", "00679B 元大美債20年 2,000", "小計 2,000")
        assertEquals(mapOf("00679B" to 2000.0), parse(lines))
    }

    @Test fun fullWidthAndGluedTextIsSplit() {
        assertEquals(mapOf("0050" to 1000.0), parse(listOf("００５０元大台灣50　１，０００股")))
        assertEquals(mapOf("0050" to 3000.0), parse(listOf("元大台灣50(0050) 庫存股數 3,000")))
        assertEquals(mapOf("0056" to 3000.0), parse(listOf("證券代號 0056 餘額3,000")))
        assertEquals(listOf("證券代號", "0050"), TDCCStatement.tokens("證券代號：0050"))
    }

    @Test fun aNameAloneFindsItsCode() {
        assertEquals(mapOf("00878" to 2000.0), parse(listOf("國泰永續高股息 2,000股")))
    }

    @Test fun nothingIsGuessed() {
        assertEquals(emptyMap(), parse(listOf("列印日期 113/11/30", "第 1 頁 共 2 頁", "本對帳單僅供參考")))
        assertEquals(emptyMap(), parse(listOf("2330 台積電 餘額 1,000")), "A stock's balance never lands on an ETF")
        assertEquals(emptyMap(), parse(listOf("0050 元大台灣50 參考市價 150.5")), "A price is not a share count")
        assertTrue(TDCCStatement.isDate("113/11/05"))
        assertTrue(TDCCStatement.isDate("2024-11-05"))
        assertFalse(TDCCStatement.isDate("1,000"))
    }

    @Test fun theLineByLineTextIsTriedWhenThePlainTextFindsNothing() {
        val plain = "證券代號\n0050\n證券名稱\n元大台灣50\n本月餘額\n1,000"
        val byLine = "證券代號 證券名稱 本月餘額\n0050 元大台灣50 1,000"
        val rows = PDFHoldings.found(listOf(plain, byLine), listing)
        assertEquals(listOf("0050"), rows.map { it.symbol })
        assertEquals(1000.0, rows.first().shares)
        assertTrue(PDFHoldings.found(listOf("沒有持股"), listing).isEmpty())
    }

    // Drafts for the preview

    @Test fun draftsWaitForACostBeforeThePreview() {
        val drafts = PDFHoldings.drafts(listOf(Row(symbol = "0050", shares = 1000.0))).toMutableList()
        assertEquals("0050", drafts.first().symbol)
        assertEquals("1000", drafts.first().shares)
        assertEquals("", drafts.first().cost)
        val message = PDFHoldings.problem(drafts)
        assertTrue(message?.contains("成本") == true, message ?: "")
        drafts[0] = drafts[0].copy(cost = "150000")
        assertNull(PDFHoldings.problem(drafts))
        drafts[0] = drafts[0].copy(shares = "")
        assertTrue(PDFHoldings.problem(drafts)?.contains("股數") == true)
        drafts[0] = drafts[0].copy(symbol = "")
        assertTrue(PDFHoldings.problem(drafts)?.contains("代號") == true)
        assertNotNull(PDFHoldings.problem(emptyList()))
    }

    @Test fun theAIReadingKeepsListedCodesOnly() {
        val lots = listOf(
            AIHoldingLots.Lot("0050", "元大台灣50", 1000.0, 0.0, ""),
            AIHoldingLots.Lot("2330", "台積電", 100.0, 500.0, ""),
            AIHoldingLots.Lot(" 00878 ", "", 2000.0, 18.5, "2026-11-02"),
            AIHoldingLots.Lot("0056", "", 0.0, 0.0, ""),
        )
        val result = PDFHoldings.drafts(lots) { listing.knows(it) }
        assertEquals(2, result.left, "The stock and the lot without shares")
        assertEquals(listOf("0050", "00878"), result.drafts.map { it.symbol })
        assertEquals("", result.drafts[0].cost)
        assertFalse(result.drafts[0].perShare)
        assertEquals("2000", result.drafts[1].shares)
        assertEquals("18.5", result.drafts[1].cost)
        assertTrue(result.drafts[1].perShare, "A cost the text gave is a price per share")
        assertEquals(37000.0, result.drafts[1].totalCost)
    }

    @Test fun whatTheAIReadingSends() {
        val lines = PDFHoldings.lines("對帳單.pdf", 1234)
        assertTrue(lines[0].contains("對帳單.pdf") && lines[0].contains("1234"))
        assertTrue(lines.any { it.contains("PDF 密碼") }, "Says the password is not sent")
        assertFalse(lines.any { it.contains("只送前") }, "All of it is sent")
        val cut = PDFHoldings.lines("對帳單.pdf", 12_345, sent = 9_990)
        assertTrue(cut.contains("對帳單很長，只送前 9990 字；後面的內容不會讀到"))
        assertEquals("1000", PDFHoldings.plain(1000.0))
        assertEquals("18.5", PDFHoldings.plain(18.5))
    }

    @Test fun aLongStatementIsSentInWholeLinesUpToTheServersLimit() {
        assertEquals(10_000, PDFHoldings.textLimit, "The Edge Function's LIMITS.pdfText")
        val short = "0050 元大台灣50 1,000\n0056 元大高股息 2,000"
        assertEquals(short, PDFHoldings.aiText(short).text)
        assertFalse(PDFHoldings.aiText(short).clipped)

        val row = "0050 元大台灣50 1,000 股"
        val long = List(1_000) { row }.joinToString("\n")
        val sent = PDFHoldings.aiText(long)
        assertTrue(sent.clipped)
        assertTrue(sent.text.length <= PDFHoldings.textLimit)
        assertTrue(sent.text.length > PDFHoldings.textLimit - row.length - 1, "As many lines as fit")
        assertTrue(sent.text.split("\n").all { it == row }, "No line is cut in half")

        // One line longer than the limit is cut to it, between characters.
        val one = PDFHoldings.aiText("😀".repeat(6_000))
        assertEquals("😀".repeat(5_000), one.text)
        assertTrue(one.clipped)
        assertEquals(3, PDFHoldings.characters("😀說a"), "Characters as a person counts them")
    }

    // The PDF text

    @Test fun tidyAndClip() {
        assertEquals("a b\nc", PDFText.tidy("  a   b \n\n  c  \n"))
        assertEquals(PDFText.Extract("abc\ndefg", 3, 3, false), PDFText.clip(listOf("abc", "", "defg"), 100, 3), "A page without text adds nothing")
        assertEquals(PDFText.Extract("aaaa", 5, 1, true), PDFText.clip(listOf("aaaa", "bbbb"), 6, 5), "Whole pages only")
        assertEquals(PDFText.Extract("abcd", 1, 1, true), PDFText.clip(listOf("abcdefghij"), 4, 1), "A first page too long is cut")
        assertEquals("", PDFText.clip(emptyList(), 10, 2).text)
        // Counted in UTF-16 units, as the Edge Function counts: an emoji is two.
        assertEquals(PDFText.Extract("😀😀", 2, 1, true), PDFText.clip(listOf("😀😀", "說"), 5, 2))
        assertEquals("😀😀", PDFText.clip(listOf("😀😀😀"), 5, 1).text, "Never half a character")
    }
}
