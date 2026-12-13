import XCTest
@testable import PocketCore

final class ValueMetricsTests: XCTestCase {
    private func snapshot(_ rows: [(String, Double)]) -> ComponentSnapshot {
        ComponentSnapshot(symbol: "0050", date: "2026-12-04",
                          components: rows.map { FundComponent(symbol: $0.0, name: nil, weight: $0.1) }, source: "測試")
    }

    func testKeyFindsTheTaiwanCode() {
        XCTAssertEqual(ValueMetrics.key("2330"), "2330")
        XCTAssertEqual(ValueMetrics.key(" 2330 TT"), "2330")
        XCTAssertEqual(ValueMetrics.key("2330.TW"), "2330")
        XCTAssertEqual(ValueMetrics.key("00679b"), "00679B")
        XCTAssertNil(ValueMetrics.key("AAPL US"))
        XCTAssertNil(ValueMetrics.key("123"))
        XCTAssertNil(ValueMetrics.key(""))
    }

    func testWeightedFiguresAndCoverage() throws {
        let table: [String: StockValuation] = [
            "2330": StockValuation(pe: 20, pb: 5, yield: 2),
            "2317": StockValuation(pe: 10, pb: 1, yield: 4),
            // A loss: no 本益比, but a 0% yield is real.
            "2409": StockValuation(pe: nil, pb: 0.8, yield: 0),
        ]
        let value = ValueMetrics.fund(snapshot([("2330", 40), ("2317 TT", 40), ("2409", 10), ("AAPL US", 10)]), table: table)
        XCTAssertEqual(value.disclosed, 100, accuracy: 1e-9)
        XCTAssertEqual(value.matched, 90, accuracy: 1e-9)
        let pe = try XCTUnwrap(value.pe)
        // Harmonic: 80 ÷ (40/20 + 40/10) = 13.33…
        XCTAssertEqual(pe.value, 80.0 / 6.0, accuracy: 1e-9)
        XCTAssertEqual(pe.covered, 80, accuracy: 1e-9)
        XCTAssertEqual(pe.count, 2)
        let pb = try XCTUnwrap(value.pb)
        // Typed parts: a long mixed-literal sum is too slow for the Linux type checker.
        let pbWeights: Double = 40.0 / 5.0 + 40.0 / 1.0 + 10.0 / 0.8
        XCTAssertEqual(pb.value, 90.0 / pbWeights, accuracy: 1e-9)
        let yield = try XCTUnwrap(value.yield)
        let yieldSum: Double = 40.0 * 2.0 + 40.0 * 4.0 + 10.0 * 0.0
        XCTAssertEqual(yield.value, yieldSum / 90.0, accuracy: 1e-9)
        XCTAssertEqual(yield.count, 3)
    }

    func testFiguresBelowHalfTheDisclosedWeightAreNotShown() {
        let table = ["2330": StockValuation(pe: 20, pb: 5, yield: 2)]
        let value = ValueMetrics.fund(snapshot([("2330", 40), ("AAPL US", 60)]), table: table)
        XCTAssertNil(value.pe)
        XCTAssertNil(value.pb)
        XCTAssertNil(value.yield)
        XCTAssertEqual(value.matched, 40, accuracy: 1e-9)
        XCTAssertNotNil(ValueMetrics.fund(snapshot([("2330", 50), ("AAPL US", 50)]), table: table).pe, "Exactly half is enough")
    }

    func testPercentileNeedsEnoughHistory() throws {
        let history = (1...24).map(Double.init)
        XCTAssertEqual(try XCTUnwrap(ValueMetrics.percentile(12, among: history)), 50, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(ValueMetrics.percentile(30, among: history)), 100, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(ValueMetrics.percentile(0, among: history)), 0, accuracy: 1e-9)
        XCTAssertNil(ValueMetrics.percentile(12, among: Array(history.prefix(23))))
    }

    func testMonthlyYieldsStartOnceAYearIsCovered() {
        var bars: [DailyBar] = []
        for year in [2024, 2025] {
            for month in 1...12 { bars.append(DailyBar(date: String(format: "%04d-%02d-28", year, month), close: 50)) }
        }
        let dividends = [DividendEvent(symbol: "0056", exDate: "2024-07-15", cash: 1),
                         DividendEvent(symbol: "0056", exDate: "2025-07-15", cash: 2)]
        let yields = ValueMetrics.monthlyYields(bars: bars, dividends: dividends)
        // The first month whose whole year is inside the bars is 2025-01 (year after 2024-01-28).
        XCTAssertEqual(yields.first?.month, "2025-01")
        XCTAssertEqual(yields.count, 12)
        XCTAssertEqual(yields.first?.yield ?? 0, 2, accuracy: 1e-9)
        XCTAssertEqual(yields.last?.yield ?? 0, 4, accuracy: 1e-9)
        // A split inside the year mixes two units: that month is left out.
        let split = [SplitEvent(symbol: "0056", resumeDate: "2025-11-10", ratio: 2)]
        XCTAssertFalse(ValueMetrics.monthlyYields(bars: bars, dividends: dividends, splits: split).contains { $0.month == "2025-12" })
    }
}
