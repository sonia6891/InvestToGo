import XCTest
import UIKit
import PDFKit
@testable import ETFToGo

/// 集保 PDF 匯入's rules (App/AI/PDFHoldingsImport.swift) on statement text as PDFKit gives it, the drafts they make for
/// the broker import's preview, the PDF text reader (App/AI/PDFText.swift), and 說明書重點's local steps
/// (App/AI/ProspectusSummaryView.swift).
final class PDFHoldingsParseTests: XCTestCase {
    /// The ETF list the import checks codes against (store.funds in the app). 2330 is a stock: never in it.
    private let listing = ScreenshotImport.Listing([
        (code: "0050", name: "元大台灣50"),
        (code: "00878", name: "國泰永續高股息"),
        (code: "006208", name: "富邦台50"),
        (code: "0056", name: "元大高股息"),
        (code: "00679B", name: "元大美債20年"),
    ])

    private func parse(_ lines: [String]) -> [String: Double] {
        var result: [String: Double] = [:]
        for row in TDCCStatement.parse(lines, in: listing) { result[row.symbol] = row.shares }
        return result
    }

    // MARK: - The rules

    func testATableTakesTheBalanceColumnAndSkipsStocksAndTotals() {
        let lines = [
            "集保結算所 客戶存券異動明細對帳單",
            "證券代號 證券名稱 上月餘額 本月增加 本月減少 本月餘額",
            "0050 元大台灣50 1,000 0 0 1,000",
            "00878 國泰永續高股息 2,000 1,000 0 3,000",
            "2330 台積電 100 0 0 100",
            "006208 富邦台50 0 300 0 300",
            "合計 3,100 1,300 0 4,400",
        ]
        let rows = TDCCStatement.parse(lines, in: listing)
        XCTAssertEqual(rows.map(\.symbol), ["0050", "00878", "006208"], "In the statement's order; the stock is not imported")
        XCTAssertEqual(parse(lines), ["0050": 1000, "00878": 3000, "006208": 300], "The balance, not the movements")
        XCTAssertTrue(rows.allSatisfy { $0.cost == nil }, "A statement has no cost")
    }

    func testLabelledLinesTakeTheFigureAfterTheBalanceTitle() {
        let lines = [
            "證券代號：00878 證券名稱：國泰永續高股息",
            "集保庫存股數：2,000",
            "證券代號：0056 證券名稱：元大高股息",
            "餘額 5張",
        ]
        XCTAssertEqual(parse(lines), ["00878": 2000, "0056": 5000], "5 張 is 5,000 shares")
    }

    func testALedgerKeepsTheLastBalance() {
        let coded = [
            "日期 證券代號 證券名稱 異動股數 餘額",
            "113/10/05 0050 元大台灣50 500 1,000",
            "113/11/05 0050 元大台灣50 500 1,500",
        ]
        XCTAssertEqual(parse(coded), ["0050": 1500])
        // The code once above its dated rows; a page number under them is no balance.
        let block = [
            "證券代號 0056 證券名稱 元大高股息",
            "日期 摘要 存入 領出 餘額",
            "113/09/10 買進 1,000 0 1,000",
            "113/10/10 買進 2,000 0 3,000",
            "第 2 頁",
        ]
        XCTAssertEqual(parse(block), ["0056": 3000])
    }

    func testAZeroBalanceIsDroppedAndSubtotalsBelongToNoCode() {
        let lines = [
            "證券代號 證券名稱 本月餘額",
            "0050 元大台灣50 0",
            "00679B 元大美債20年 2,000",
            "小計 2,000",
        ]
        XCTAssertEqual(parse(lines), ["00679B": 2000])
    }

    func testFullWidthAndGluedTextIsSplit() {
        XCTAssertEqual(parse(["００５０元大台灣50　１，０００股"]), ["0050": 1000])
        XCTAssertEqual(parse(["元大台灣50(0050) 庫存股數 3,000"]), ["0050": 3000])
        XCTAssertEqual(parse(["證券代號 0056 餘額3,000"]), ["0056": 3000])
        XCTAssertEqual(TDCCStatement.tokens("證券代號：0050"), ["證券代號", "0050"])
    }

    func testANameAloneFindsItsCode() {
        XCTAssertEqual(parse(["國泰永續高股息 2,000股"]), ["00878": 2000])
    }

    func testNothingIsGuessed() {
        XCTAssertEqual(parse(["列印日期 113/11/30", "第 1 頁 共 2 頁", "本對帳單僅供參考"]), [:])
        XCTAssertEqual(parse(["2330 台積電 餘額 1,000"]), [:], "A stock's balance never lands on an ETF")
        XCTAssertEqual(parse(["0050 元大台灣50 參考市價 150.5"]), [:], "A price is not a share count")
        XCTAssertTrue(TDCCStatement.isDate("113/11/05"))
        XCTAssertTrue(TDCCStatement.isDate("2024-11-05"))
        XCTAssertFalse(TDCCStatement.isDate("1,000"))
    }

    func testTheLineByLineTextIsTriedWhenThePlainTextFindsNothing() {
        let plain = "證券代號\n0050\n證券名稱\n元大台灣50\n本月餘額\n1,000"
        let byLine = "證券代號 證券名稱 本月餘額\n0050 元大台灣50 1,000"
        let rows = PDFHoldings.found([plain, byLine], in: listing)
        XCTAssertEqual(rows.map(\.symbol), ["0050"])
        XCTAssertEqual(rows.first?.shares, 1000)
        XCTAssertTrue(PDFHoldings.found(["沒有持股"], in: listing).isEmpty)
    }

    // MARK: - Drafts for the preview

    func testDraftsWaitForACostBeforeThePreview() {
        var drafts = PDFHoldings.drafts([ScreenshotImport.Row(symbol: "0050", shares: 1000)])
        XCTAssertEqual(drafts.first?.symbol, "0050")
        XCTAssertEqual(drafts.first?.shares, "1000")
        XCTAssertEqual(drafts.first?.cost, "")
        let message = PDFHoldings.problem(drafts)
        XCTAssertTrue(message?.contains("成本") == true, message ?? "")
        drafts[0].cost = "150000"
        XCTAssertNil(PDFHoldings.problem(drafts))
        drafts[0].shares = ""
        XCTAssertTrue(PDFHoldings.problem(drafts)?.contains("股數") == true)
        drafts[0].symbol = ""
        XCTAssertTrue(PDFHoldings.problem(drafts)?.contains("代號") == true)
        XCTAssertNotNil(PDFHoldings.problem([]))
    }

    func testTheAIReadingKeepsListedCodesOnly() {
        let lots = [
            AIHoldingLots.Lot(code: "0050", name: "元大台灣50", shares: 1000, unitCost: 0, date: ""),
            AIHoldingLots.Lot(code: "2330", name: "台積電", shares: 100, unitCost: 500, date: ""),
            AIHoldingLots.Lot(code: " 00878 ", name: "", shares: 2000, unitCost: 18.5, date: "2026-11-02"),
            AIHoldingLots.Lot(code: "0056", name: "", shares: 0, unitCost: 0, date: ""),
        ]
        let result = PDFHoldings.drafts(lots, knows: { self.listing.knows($0) })
        XCTAssertEqual(result.left, 2, "The stock and the lot without shares")
        XCTAssertEqual(result.drafts.map(\.symbol), ["0050", "00878"])
        XCTAssertEqual(result.drafts[0].cost, "")
        XCTAssertFalse(result.drafts[0].perShare)
        XCTAssertEqual(result.drafts[1].shares, "2000")
        XCTAssertEqual(result.drafts[1].cost, "18.5")
        XCTAssertTrue(result.drafts[1].perShare, "A cost the text gave is a price per share")
        XCTAssertEqual(result.drafts[1].totalCost, 37000)
    }

    func testWhatTheAIReadingSends() {
        let lines = PDFHoldings.lines(file: "對帳單.pdf", characters: 1234)
        XCTAssertTrue(lines[0].contains("對帳單.pdf") && lines[0].contains("1234"))
        XCTAssertTrue(lines.contains { $0.contains("PDF 密碼") }, "Says the password is not sent")
        XCTAssertFalse(lines.contains { $0.contains("只送前") }, "All of it is sent")
        let cut = PDFHoldings.lines(file: "對帳單.pdf", characters: 12_345, sent: 9_990)
        XCTAssertTrue(cut.contains("對帳單很長，只送前 9990 字；後面的內容不會讀到"))
        XCTAssertEqual(PDFHoldings.plain(1000), "1000")
        XCTAssertEqual(PDFHoldings.plain(18.5), "18.5")
    }

    func testALongStatementIsSentInWholeLinesUpToTheServersLimit() {
        XCTAssertEqual(PDFHoldings.textLimit, 10_000, "The Edge Function's LIMITS.pdfText")
        XCTAssertEqual(ProspectusInput.textLimit, 24_000, "The Edge Function's LIMITS.prospectusText")
        let short = "0050 元大台灣50 1,000\n0056 元大高股息 2,000"
        XCTAssertEqual(PDFHoldings.aiText(short).text, short)
        XCTAssertFalse(PDFHoldings.aiText(short).clipped)

        let row = "0050 元大台灣50 1,000 股"
        let long = Array(repeating: row, count: 1_000).joined(separator: "\n")
        let sent = PDFHoldings.aiText(long)
        XCTAssertTrue(sent.clipped)
        XCTAssertLessThanOrEqual(sent.text.utf16.count, PDFHoldings.textLimit)
        XCTAssertGreaterThan(sent.text.utf16.count, PDFHoldings.textLimit - row.utf16.count - 1, "As many lines as fit")
        XCTAssertTrue(sent.text.components(separatedBy: "\n").allSatisfy { $0 == row }, "No line is cut in half")

        // One line longer than the limit is cut to it, between characters.
        let one = PDFHoldings.aiText(String(repeating: "😀", count: 6_000))
        XCTAssertEqual(one.text, String(repeating: "😀", count: 5_000))
        XCTAssertTrue(one.clipped)
    }

    // MARK: - The PDF text

    func testTidyAndClip() {
        XCTAssertEqual(PDFText.tidy("  a   b \n\n  c  \n"), "a b\nc")
        XCTAssertEqual(PDFText.clip(pages: ["abc", "", "defg"], limit: 100, pageCount: 3),
                       PDFText.Extract(text: "abc\ndefg", pages: 3, readPages: 3, clipped: false), "A page without text adds nothing")
        XCTAssertEqual(PDFText.clip(pages: ["aaaa", "bbbb"], limit: 6, pageCount: 5),
                       PDFText.Extract(text: "aaaa", pages: 5, readPages: 1, clipped: true), "Whole pages only")
        XCTAssertEqual(PDFText.clip(pages: ["abcdefghij"], limit: 4, pageCount: 1),
                       PDFText.Extract(text: "abcd", pages: 1, readPages: 1, clipped: true), "A first page too long is cut")
        XCTAssertEqual(PDFText.clip(pages: [], limit: 10, pageCount: 2).text, "")
        // Counted in UTF-16 units, as the Edge Function counts: an emoji is two.
        XCTAssertEqual(PDFText.clip(pages: ["😀😀", "說"], limit: 5, pageCount: 2),
                       PDFText.Extract(text: "😀😀", pages: 2, readPages: 1, clipped: true))
        XCTAssertEqual(PDFText.clip(pages: ["😀😀😀"], limit: 5, pageCount: 1).text, "😀😀", "Never half a character")
    }

    func testAFileThatIsNoPDFIsRefused() {
        XCTAssertThrowsError(try PDFText.read(Data("這不是 PDF".utf8), limit: 1000)) { error in
            let problem = error as? PDFText.Problem
            XCTAssertTrue(problem == .unreadable || problem == .noText, "\(error)")
        }
    }

    /// A one-page PDF drawn here, optionally with a password.
    private func pdf(_ text: String, password: String? = nil) -> Data {
        let format = UIGraphicsPDFRendererFormat()
        if let password {
            format.documentInfo = [kCGPDFContextUserPassword as String: password, kCGPDFContextOwnerPassword as String: password]
        }
        let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 595, height: 842), format: format)
        return renderer.pdfData { context in
            context.beginPage()
            let font = UIFont(name: "Helvetica", size: 14) ?? UIFont.systemFont(ofSize: 14)
            (text as NSString).draw(at: CGPoint(x: 40, y: 60), withAttributes: [.font: font])
        }
    }

    func testAPDFIsReadOnThePhone() throws {
        let data = pdf("Holdings 0050 1000")
        let extract = try PDFText.read(data, limit: 10_000)
        XCTAssertEqual(extract.pages, 1)
        XCTAssertEqual(extract.readPages, 1)
        XCTAssertFalse(extract.clipped)
        XCTAssertTrue(extract.text.contains("0050"), extract.text)
        let lines = try PDFText.read(data, limit: 10_000, byLine: true)
        XCTAssertTrue(lines.text.contains("0050"), lines.text)
    }

    func testALockedPDFNeedsItsPassword() throws {
        let data = pdf("Holdings 0050 1000", password: "1234")
        guard PDFDocument(data: data)?.isLocked == true else { throw XCTSkip("This system wrote the PDF without encryption") }
        XCTAssertThrowsError(try PDFText.read(data, limit: 10_000)) { XCTAssertEqual($0 as? PDFText.Problem, .locked) }
        XCTAssertThrowsError(try PDFText.read(data, password: "0000", limit: 10_000)) { XCTAssertEqual($0 as? PDFText.Problem, .wrongPassword) }
        XCTAssertTrue(try PDFText.read(data, password: "1234", limit: 10_000).text.contains("0050"))
    }

    // MARK: - 說明書重點

    func testTheProspectusCodeIsTheListedOneNamedMost() {
        let known: Set<String> = ["0050", "006208"]
        XCTAssertEqual(ProspectusInput.guessCode(in: "元大台灣卓越50證券投資信託基金 0050 本基金 0050 參考 006208 2330", known: known), "0050")
        XCTAssertEqual(ProspectusInput.guessCode(in: "006208 與 0050", known: known), "006208", "A tie goes to the first named")
        XCTAssertNil(ProspectusInput.guessCode(in: "00500 2330 1234567", known: known))
    }

    func testTheProspectusRequestSaysWhatIsSent() {
        let extract = PDFText.Extract(text: String(repeating: "字", count: 120), pages: 80, readPages: 30, clipped: true)
        let lines = ProspectusInput.lines(file: "說明書.pdf", code: "0050", name: "元大台灣50", extract: extract)
        XCTAssertTrue(lines[0].contains("說明書.pdf") && lines[0].contains("120"))
        XCTAssertTrue(lines.contains { $0.contains("80") }, "A clipped file says how much was left out")
        XCTAssertTrue(lines.contains { $0.contains("0050 元大台灣50") })
        XCTAssertEqual(ProspectusInput.peek("短"), "短")
        XCTAssertEqual(ProspectusInput.peek(String(repeating: "a", count: 2001)).count, 2001, "2,000 characters and an ellipsis")
    }

    func testTheSummarySitsUnderTheFiveHeadings() {
        let summary = AIProspectusSummary(
            summary: "追蹤台灣大型股的 ETF。",
            sections: [
                .init(title: "投資目標", body: "追蹤台灣50指數的表現"),
                .init(title: "選股方式", body: "市值前 50 大"),
                .init(title: "收益分配", body: "每年配息兩次"),
                .init(title: "空白", body: ""),
            ],
            fees: [.init(item: "經理費", value: "0.32%")],
            risks: ["市場風險", "追蹤誤差"])
        let blocks = ProspectusLayout.blocks(summary)
        XCTAssertEqual(blocks.map(\.title), ["投資目標", "追蹤指數", "費用", "配息政策", "主要風險", "選股方式"])
        XCTAssertEqual(blocks[0].lines, ["追蹤台灣50指數的表現"])
        XCTAssertEqual(blocks[1], ProspectusLayout.Block(title: "追蹤指數", lines: [ProspectusLayout.missing], found: false))
        XCTAssertEqual(blocks[2].lines, ["經理費：0.32%"])
        XCTAssertEqual(blocks[3].lines, ["每年配息兩次"])
        XCTAssertEqual(blocks[4].lines, ["市場風險", "追蹤誤差"])
        XCTAssertTrue(blocks[4].found)
        XCTAssertEqual(ProspectusLayout.slot(of: "費用結構"), .fees)
        XCTAssertEqual(ProspectusLayout.slot(of: "主要風險"), .risks)
        XCTAssertNil(ProspectusLayout.slot(of: "基金規模"))
    }
}
