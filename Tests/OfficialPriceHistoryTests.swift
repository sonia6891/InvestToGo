import XCTest
@testable import ETFToGo

/// FREE-HISTORY: the adjusted history built from the exchanges' own closes and dividends, the window it asks for, and
/// the words around a download.
final class OfficialPriceHistoryTests: XCTestCase {
    private let bars = [DailyBar(date: "2025-06-02", close: 100), DailyBar(date: "2025-06-03", close: 99),
                        DailyBar(date: "2025-06-04", close: 99.5)]
    private let cash = [DividendEvent(symbol: "0056", exDate: "2025-06-03", cash: 1)]

    /// The exchanges' closes are put back by the dividend; the source says so.
    func testExchangeClosesAreAdjustedByTheirDividends() throws {
        let raw = SymbolHistory(bars: bars, dividends: cash, splits: [], suspect: false)
        let history = try OfficialPriceHistory.make(symbol: "0056", from: raw, today: "2025-12-31")
        XCTAssertTrue(history.adjusted)
        XCTAssertEqual(history.source, OfficialPriceHistory.source)
        XCTAssertEqual(history.fetchedDay, "2025-12-31")
        XCTAssertEqual(history.points.map(\.date), ["2025-06-02", "2025-06-03", "2025-06-04"])
        // The close before the ex-date (100) loses the 1 dollar paid out: 100 × (100 − 1) ÷ 100.
        XCTAssertEqual(history.points[0].close, 99, accuracy: 1e-9)
        XCTAssertEqual(history.points[1].close, 99, accuracy: 1e-9)
        XCTAssertEqual(history.points[2].close, 99.5, accuracy: 1e-9)
    }

    /// 富果's closes are adjusted already: nothing is taken off them a second time, and the source names 富果.
    func testFugleClosesAreKeptAsTheyCame() throws {
        let raw = SymbolHistory(bars: bars, dividends: cash, splits: [], suspect: true, fromFugle: true)
        let history = try OfficialPriceHistory.make(symbol: "0056", from: raw, today: "2025-12-31")
        XCTAssertEqual(history.points.map(\.close), [100, 99, 99.5])
        XCTAssertEqual(history.source, OfficialPriceHistory.fugleSource)
    }

    /// A jump no dividend or split explains is named in the source rather than hidden.
    func testSuspectSeriesCarriesANote() throws {
        let raw = SymbolHistory(bars: bars, dividends: [], splits: [], suspect: true)
        let history = try OfficialPriceHistory.make(symbol: "0056", from: raw, today: "2025-12-31")
        XCTAssertTrue(history.source.hasPrefix(OfficialPriceHistory.source))
        XCTAssertTrue(history.source.contains(OfficialPriceHistory.suspectNote))
    }

    /// Bars after `today` are left out, and fewer than two closes is not a history.
    func testFutureBarsAreDroppedAndOneCloseIsNotAHistory() throws {
        let later = bars + [DailyBar(date: "2026-01-05", close: 101)]
        let history = try OfficialPriceHistory.make(symbol: "0056", from: SymbolHistory(bars: later, dividends: [], splits: [], suspect: false),
                                                    today: "2025-12-31")
        XCTAssertEqual(history.points.last?.date, "2025-06-04")
        let single = SymbolHistory(bars: [DailyBar(date: "2025-06-02", close: 100)], dividends: [], splits: [], suspect: false)
        XCTAssertThrowsError(try OfficialPriceHistory.make(symbol: "0056", from: single, today: "2025-12-31"))
    }

    /// From the same month `years` back to the current Taipei month; zero years still asks for one.
    func testWindowRunsBackWholeYears() throws {
        let now = try XCTUnwrap(DataChecks.date("2026-12-06"))
        let one = OfficialPriceHistory.window(years: 1, now: now)
        XCTAssertEqual(one.to, YearMonth(year: 2026, month: 12))
        XCTAssertEqual(one.from, YearMonth(year: 2025, month: 12))
        XCTAssertEqual(OfficialPriceHistory.window(years: 3, now: now).from, YearMonth(year: 2023, month: 12))
        XCTAssertEqual(OfficialPriceHistory.window(years: 0, now: now).from, one.from)
    }

    /// The listing month comes from the catalogue's listing date; without one nothing is assumed.
    func testListingMonth() {
        let listed = Fund(id: "0056", name: "元大高股息", strategy: .income, listingDate: "2007-12-26")
        XCTAssertEqual(OfficialPriceHistory.listed(listed), YearMonth(year: 2007, month: 12))
        XCTAssertNil(OfficialPriceHistory.listed(Fund(id: "0056", name: "元大高股息", strategy: .income)))
        XCTAssertNil(OfficialPriceHistory.listed(nil))
    }

    func testWaitWords() {
        XCTAssertNil(OfficialPriceHistory.waitText(nil))
        XCTAssertEqual(OfficialPriceHistory.waitText(0), "資料已經在手機裡。")
        XCTAssertEqual(OfficialPriceHistory.waitText(30), "第一次下載不到 1 分鐘。")
        XCTAssertEqual(OfficialPriceHistory.waitText(125), "第一次下載大約 3 分鐘，之後會快很多。")
    }

    func testFailureWords() {
        XCTAssertEqual(OfficialPriceHistory.message(AppDataError(OfficialHistoryClient.notFound)), "找不到這檔的歷史資料。")
        XCTAssertEqual(OfficialPriceHistory.message(URLError(.notConnectedToInternet)), "目前取不到官方資料，稍後再試。")
    }
}
