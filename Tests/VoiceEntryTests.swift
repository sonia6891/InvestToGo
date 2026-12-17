import XCTest
@testable import ETFToGo

/// 語音記帳 (App/AI/VoiceEntrySheet.swift): the model's answer as a draft the person checks, the records a confirmed
/// draft becomes (the same ones 記一筆 and the 配息 form save), and what the request sends.
final class VoiceEntryTests: XCTestCase {
    /// 2026-12-06 12:00 in Taiwan.
    private let now = ISO8601DateFormatter().date(from: "2026-12-06T04:00:00Z")!
    private func at(_ text: String) -> Date { ISO8601DateFormatter().date(from: text)! }

    private func entry(_ action: String, code: String = "0050", shares: Double = 0, price: Double = 0, amount: Double = 0,
                       date: String = "", note: String = "") -> AIVoiceEntry {
        AIVoiceEntry(action: action, code: code, name: "", shares: shares, price: price, amount: amount, date: date, note: note)
    }

    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()

    // MARK: - The answer as a draft

    func testABuyIsDatedTodayOrThatDaysNoonAndNeverLater() {
        var draft = VoiceDraft.make(entry("buy", code: "0050", shares: 100, price: 150.5, date: "2026-12-06", note: "請確認價格"), now: now)
        XCTAssertEqual(draft.kind, .buy)
        XCTAssertFalse(draft.sold)
        XCTAssertEqual(draft.symbol, "0050")
        XCTAssertEqual(draft.shares, "100")
        XCTAssertEqual(draft.price, "150.5")
        XCTAssertEqual(draft.amount, "", "Not said: left empty, not 0")
        XCTAssertEqual(draft.date, now, "Today is now")
        XCTAssertEqual(draft.note, "請確認價格")

        draft = VoiceDraft.make(entry("buy", date: "2026-12-05"), now: now)
        XCTAssertEqual(draft.date, at("2026-12-05T04:00:00Z"), "Yesterday at noon in Taiwan")
        draft = VoiceDraft.make(entry("buy", date: "2026-12-09"), now: now)
        XCTAssertEqual(draft.date, now, "A buy is never later than now")
        draft = VoiceDraft.make(entry("buy", date: ""), now: now)
        XCTAssertEqual(draft.date, now)
        draft = VoiceDraft.make(entry("buy", code: "00679b"), now: now)
        XCTAssertEqual(draft.symbol, "00679B")
    }

    func testADividendMayBeDatedAhead() {
        let draft = VoiceDraft.make(entry("dividend", code: "00878", amount: 850, date: "2026-12-20"), now: now)
        XCTAssertEqual(draft.kind, .dividend)
        XCTAssertEqual(draft.date, at("2026-12-20T04:00:00Z"))
        XCTAssertEqual(draft.amount, "850")
        let item = draft.dividend(now: now)
        XCTAssertEqual(item?.status, .announced, "A payment still ahead is an announcement")
        XCTAssertEqual(item?.source, DividendSource.announcement.rawValue)
    }

    func testASaleOrAnUnclearSentenceHasNoKind() {
        let sold = VoiceDraft.make(entry("sell", shares: 100), now: now)
        XCTAssertNil(sold.kind)
        XCTAssertTrue(sold.sold)
        XCTAssertEqual(sold.problem(knows: { _ in true }, now: now), "賣出不從這裡記，請到「新增交易紀錄」記。")
        let unclear = VoiceDraft.make(entry("whatever"), now: now)
        XCTAssertNil(unclear.kind)
        XCTAssertFalse(unclear.sold)
        XCTAssertEqual(unclear.problem(knows: { _ in true }, now: now), "看不出是買進還是配息，請選一個。")
    }

    // MARK: - The records

    func testABuyBecomesTheQuickDCADraft() {
        var draft = VoiceDraft(date: now)
        draft.kind = .buy
        draft.symbol = " 0050 "
        draft.shares = "100"
        draft.price = "150.5"
        XCTAssertEqual(draft.shareCount, 100)
        XCTAssertEqual(draft.buyAmount, 15050, "Shares × price when no amount was said")
        XCTAssertEqual(draft.quickDCA(broker: "元大"),
                       QuickDCADraft(symbol: "0050", amount: 15050, shares: 100, debit: 15050, date: now, broker: "元大", closeNote: nil))
        draft.amount = "15,070"
        XCTAssertEqual(draft.buyAmount, 15070, "The amount said wins")
        draft.shares = "10.5"
        XCTAssertNil(draft.shareCount, "記一筆 takes whole shares")
    }

    func testADividendKeepsSharesPerShareAndTheDeduction() throws {
        var draft = VoiceDraft(date: now.addingTimeInterval(-3600))
        draft.kind = .dividend
        draft.symbol = "0056"
        draft.shares = "1000"
        draft.price = "1.1"
        draft.amount = "1000"
        var item = try XCTUnwrap(draft.dividend(now: now))
        XCTAssertEqual(item.symbol, "0056")
        XCTAssertEqual(item.amount, 1000, "What was received")
        XCTAssertEqual(item.status, .paid)
        XCTAssertEqual(item.source, DividendSource.broker.rawValue)
        XCTAssertEqual(item.shares, 1000)
        XCTAssertEqual(item.perShare, 1.1)
        XCTAssertEqual(item.deduction, 100, "Gross 1,100 less the 1,000 received")

        draft.amount = ""
        item = try XCTUnwrap(draft.dividend(now: now))
        XCTAssertEqual(item.amount, 1100, "No amount said: shares × per share")
        XCTAssertEqual(item.deduction, 0)

        draft.shares = ""
        draft.price = ""
        draft.amount = "850"
        item = try XCTUnwrap(draft.dividend(now: now))
        XCTAssertEqual(item.amount, 850)
        XCTAssertNil(item.shares)
        XCTAssertNil(item.perShare)
        XCTAssertNil(item.deduction)

        draft.amount = ""
        XCTAssertNil(draft.dividend(now: now))
    }

    func testNothingIsSavedUntilTheDraftIsComplete() {
        let knows: (String) -> Bool = { ["0050", "0056"].contains($0) }
        var buy = VoiceDraft(date: now)
        buy.kind = .buy
        XCTAssertEqual(buy.problem(knows: knows, now: now), "還沒有 ETF 代號，請填入。")
        buy.symbol = "9999"
        XCTAssertEqual(buy.problem(knows: knows, now: now), "找不到 9999 這檔 ETF，請確認代號。")
        buy.symbol = "0050"
        XCTAssertEqual(buy.problem(knows: knows, now: now), "請填成交股數（整數）。")
        buy.shares = "100"
        XCTAssertEqual(buy.problem(knows: knows, now: now), "請填成交金額，或每股價格。")
        buy.amount = "15000"
        XCTAssertNil(buy.problem(knows: knows, now: now))
        buy.date = now.addingTimeInterval(86_400)
        XCTAssertEqual(buy.problem(knows: knows, now: now), "買進的日期不能在未來。")

        var dividend = VoiceDraft(date: now)
        dividend.kind = .dividend
        dividend.symbol = "0056"
        XCTAssertEqual(dividend.problem(knows: knows, now: now), "請填領到的金額，或股數與每股配息。")
        dividend.amount = "850"
        XCTAssertNil(dividend.problem(knows: knows, now: now))
    }

    // MARK: - The request

    func testTheRequestSendsTheWordsTodayAndTheFundsOnce() {
        var held: [(code: String, name: String)] = [(code: "0050", name: "元大台灣50"), (code: "0050", name: "元大台灣50"), (code: "", name: "沒有代號")]
        for n in 0..<60 { held.append((code: "\(1000 + n)", name: "測試\(n)")) }
        let input = VoiceEntry.input(transcript: "  今天買了一百股 0050  ", held: held, now: now)
        XCTAssertEqual(input.transcript, "今天買了一百股 0050")
        XCTAssertEqual(input.today, "2026-12-06")
        XCTAssertEqual(input.funds.count, VoiceEntry.fundLimit)
        XCTAssertEqual(input.funds.first, AIVoiceInput.FundRef(code: "0050", name: "元大台灣50"))
        XCTAssertEqual(input.funds.filter { $0.code == "0050" }.count, 1)
        XCTAssertFalse(input.funds.contains { $0.code.isEmpty })

        let long = VoiceEntry.input(transcript: String(repeating: "買", count: 600), held: [], now: now)
        XCTAssertEqual(VoiceEntry.transcriptLimit, 300, "The Edge Function's LIMITS.voiceTranscript")
        XCTAssertEqual(long.transcript.count, VoiceEntry.transcriptLimit)
        let emoji = VoiceEntry.input(transcript: String(repeating: "😀", count: 200), held: [], now: now)
        XCTAssertEqual(emoji.transcript.utf16.count, VoiceEntry.transcriptLimit, "Counted as JavaScript counts")
        let named = VoiceEntry.input(transcript: "買", held: [(code: "0050", name: String(repeating: "名", count: 60))], now: now)
        XCTAssertEqual(named.funds.first?.name.count, VoiceEntry.nameLimit, "A name is cut as the server cuts it")
        let lines = VoiceEntry.lines(long)
        XCTAssertTrue(lines.contains { $0.contains("2026-12-06") })
        XCTAssertTrue(lines.contains { $0.contains("錄音") }, "Says the audio is not sent")
    }

    func testTheRecognizerExpectsTheFundsNamesAndCodes() {
        let hints = VoiceEntry.hints([(code: "0050", name: "元大台灣50"), (code: "0050", name: "元大台灣50"), (code: "00878", name: "")])
        XCTAssertEqual(hints, ["元大台灣50", "0050", "00878"])
    }

    // MARK: - Saving through the store

    @MainActor func testAConfirmedDraftIsSavedAsTheFormsSaveIt() throws {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(Holding(symbol: "0050", name: "元大台灣50", shares: 1000, unitCost: 100, broker: "", strategy: .saving))
        let today = Date()
        var buy = VoiceDraft(date: today)
        buy.kind = .buy
        buy.symbol = "0050"
        buy.shares = "100"
        buy.price = "150"
        XCTAssertNil(buy.problem(knows: { $0 == "0050" }, now: today))
        try store.logQuickDCA(buy.quickDCA(broker: ""), now: today)
        XCTAssertEqual(store.data.holdings.count, 1)
        XCTAssertEqual(store.data.holdings.first?.shares, 1100)
        XCTAssertEqual(store.data.trades?.last?.action, .buy)

        var pay = VoiceDraft(date: today.addingTimeInterval(-60))
        pay.kind = .dividend
        pay.symbol = "0050"
        pay.amount = "850"
        let record = try XCTUnwrap(pay.dividend(now: today))
        try store.saveDividend(record, rewardNew: true, now: today)
        XCTAssertEqual(store.data.dividends.count, 1)
        XCTAssertEqual(store.data.dividends.first?.amount, 850)
        XCTAssertEqual(store.data.dividends.first?.status, .paid)
    }
}
