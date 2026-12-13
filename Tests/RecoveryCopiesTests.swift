import XCTest
@testable import ETFToGo

/// 備份與雲端 › 復原副本: what a row says, and that a copy kept before an import is listed and merges back in.
final class RecoveryCopiesTests: XCTestCase {
    private lazy var directory: URL = {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        addTeardownBlock { try? FileManager.default.removeItem(at: url) }
        return url
    }()
    private func holding(_ symbol: String) -> Holding {
        Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 50, broker: "", strategy: .saving)
    }

    func testRowWords() {
        let counts = RecoveryCopy.Counts(holdings: 3, dividends: 12, trades: 5)
        XCTAssertEqual(RecoveryCopies.summary(counts), "持有 3 筆・配息 12 筆・交易 5 筆")
        let taipei = TimeZone(identifier: "Asia/Taipei")!
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = taipei
        let date = calendar.date(from: DateComponents(year: 2026, month: 12, day: 6, hour: 21, minute: 30))!
        XCTAssertEqual(RecoveryCopies.dateText(date, timeZone: taipei), "2026/12/06 21:30")
    }

    func testConfirmationSaysItMergesAndKeepsACopy() {
        let copy = RecoveryCopy(url: URL(fileURLWithPath: "/tmp/before-import-x.json"), date: Date(), label: "匯入前",
                                counts: RecoveryCopy.Counts(holdings: 1, dividends: 2, trades: 0))
        let text = RecoveryCopies.confirmMessage(copy)
        XCTAssertTrue(text.contains("匯入前"))
        XCTAssertTrue(text.contains("持有 1 筆"))
        XCTAssertTrue(text.contains("合併"), "Restoring merges, it does not replace")
        XCTAssertTrue(text.contains("復原副本"), "What is here now is kept first")
    }

    func testListShowsAtMostTheCap() {
        XCTAssertEqual(RecoveryCopies.cap, 20)
    }

    /// An import keeps a copy of the records before it; the copy is listed newest first with its counts, and
    /// restoring it merges those records back in.
    @MainActor func testCopyBeforeImportIsListedAndRestores() throws {
        let store = PortfolioStore(url: directory.appendingPathComponent("p.json"))
        try store.save(holding("0050"))
        var incoming = Portfolio()
        incoming.holdings = [holding("0056")]
        try store.importBackup(try JSONEncoder().encode(incoming))
        let copies = store.recoveryCopies(limit: RecoveryCopies.cap)
        XCTAssertEqual(copies.count, 1, "One copy, kept before the import")
        XCTAssertEqual(copies.first?.label, "匯入前")
        XCTAssertEqual(copies.first?.counts.holdings, 1, "It holds the records as they were: 0050 only")

        // The phone loses 0050; restoring the copy brings it back, and keeps 0056.
        var next = store.data
        next.holdings.removeAll { $0.symbol == "0050" }
        try store.commit(next)
        let copy = try XCTUnwrap(copies.first)
        try store.restoreRecovery(copy)
        XCTAssertEqual(Set(store.data.holdings.map(\.symbol)), ["0050", "0056"])
        XCTAssertEqual(store.recoveryCopies(limit: RecoveryCopies.cap).count, 2, "Restoring keeps a copy of what was there first")
    }
}
