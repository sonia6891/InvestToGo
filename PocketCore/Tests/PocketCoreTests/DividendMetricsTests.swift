import XCTest
@testable import PocketCore

final class DividendMetricsTests: XCTestCase {
    private func cash(_ day: String, _ amount: Double) -> DividendEvent { DividendEvent(symbol: "0056", exDate: day, cash: amount) }

    func testPayoutRateUsesTheYearUpToToday() throws {
        let events = [cash("2025-12-05", 9), cash("2025-12-06", 1), cash("2026-03-20", 1), cash("2026-06-19", 1),
                      cash("2026-09-18", 1), cash("2026-12-07", 5)]
        let rate = try XCTUnwrap(DividendMetrics.payoutRate(events, price: 40, priceDate: "2026-12-04", today: "2026-12-06"))
        // The year starts after 2025-12-06, so that day is out; 2026-12-07 has not come yet.
        XCTAssertEqual(rate.from, "2025-12-06")
        XCTAssertEqual(rate.to, "2026-12-06")
        XCTAssertEqual(rate.count, 3)
        XCTAssertEqual(rate.total, 3, accuracy: 1e-9)
        XCTAssertEqual(rate.rate, 7.5, accuracy: 1e-9)
        XCTAssertEqual(DividendMetrics.frequency(count: rate.count), "季配")
    }

    func testPayoutRateCountsADayOnceAndNeedsAWholeYear() {
        let twice = [cash("2026-06-19", 1), cash("2026-06-19", 1)]
        XCTAssertEqual(DividendMetrics.payoutRate(twice, price: 20, priceDate: "2026-12-04", today: "2026-12-06")?.total, 1)
        XCTAssertNil(DividendMetrics.payoutRate(twice, price: 20, priceDate: "2026-12-04", today: "2026-12-06", listed: "2026-01-02"),
                     "Listed under a year ago: no whole year yet")
        XCTAssertNil(DividendMetrics.payoutRate([], price: 20, priceDate: "2026-12-04", today: "2026-12-06"))
        XCTAssertNil(DividendMetrics.payoutRate(twice, price: 0, priceDate: "2026-12-04", today: "2026-12-06"))
    }

    func testFrequencyLabels() {
        XCTAssertEqual(DividendMetrics.frequency(count: 12), "月配")
        XCTAssertEqual(DividendMetrics.frequency(count: 6), "雙月配")
        XCTAssertEqual(DividendMetrics.frequency(count: 2), "半年配")
        XCTAssertEqual(DividendMetrics.frequency(count: 1), "年配")
        XCTAssertNil(DividendMetrics.frequency(count: 0))
    }

    func testFillGapCountsTradingDaysFromTheExDate() {
        let bars = [DailyBar(date: "2026-06-17", close: 40), DailyBar(date: "2026-06-18", close: 38.5),
                    DailyBar(date: "2026-06-19", close: 37.0), DailyBar(date: "2026-06-22", close: 37.8),
                    DailyBar(date: "2026-06-23", close: 38.5), DailyBar(date: "2026-06-24", close: 38.6)]
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2026-06-19", bars: bars), .filled(days: 3, on: "2026-06-23"))
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2026-06-18", bars: bars), .notYet(days: 5))
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2026-06-25", bars: bars), .notYet(days: 0))
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2026-06-17", bars: bars), .noData)
        // Back at the old close on the ex-date itself: day 1.
        let same = [DailyBar(date: "2026-06-18", close: 10), DailyBar(date: "2026-06-19", close: 10)]
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2026-06-19", bars: same), .filled(days: 1, on: "2026-06-19"))
    }

    func testFillGapPutsClosesAfterASplitBackInTheOldUnit() {
        let bars = [DailyBar(date: "2025-06-10", close: 188), DailyBar(date: "2025-06-11", close: 185),
                    DailyBar(date: "2025-06-18", close: 47.5)]
        let splits = [SplitEvent(symbol: "0050", resumeDate: "2025-06-18", ratio: 4)]
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2025-06-11", bars: bars, splits: splits), .filled(days: 2, on: "2025-06-18"))
        XCTAssertEqual(DividendMetrics.fillGap(exDate: "2025-06-11", bars: bars), .notYet(days: 2), "Without the split it looks unfilled")
    }

    func testYearBefore() {
        XCTAssertEqual(DividendMetrics.yearBefore("2026-12-06"), "2025-12-06")
        XCTAssertEqual(DividendMetrics.yearBefore("2024-02-29"), "2023-02-28")
        XCTAssertNil(DividendMetrics.yearBefore("bad"))
    }

    func testFillGapWords() {
        XCTAssertEqual(FillGap.filled(days: 3, on: "2026-06-23").text, "填 3 天")
        XCTAssertEqual(FillGap.notYet(days: 5).text, "尚未填息")
        XCTAssertEqual(FillGap.notYet(days: 0).text, "尚未填息")
        XCTAssertEqual(FillGap.noData.text, "—")
    }

    func testDividendLinesMergeNoticesAndResults() {
        let notices = [OfficialDistribution(ex: "2026-10-21", pay: "2026-11-13", amount: 0.866),
                       OfficialDistribution(ex: "2027-01-20", pay: "", amount: nil),
                       OfficialDistribution(ex: "2026-07-17", pay: "", amount: nil)]
        let results = [cash("2026-07-17", 0.82), cash("2026-04-22", 0.78), cash("2026-10-21", 0.9), cash("2026-01-20", 0)]
        let lines = DividendLine.merge(notices, results)
        XCTAssertEqual(lines.map(\.ex), ["2027-01-20", "2026-10-21", "2026-07-17", "2026-04-22"], "Newest first; a zero result is no row")
        XCTAssertNil(lines[0].amount, "An announced day without an amount stays 待公布")
        XCTAssertEqual(lines[1], DividendLine(ex: "2026-10-21", pay: "2026-11-13", amount: 0.866), "The notice keeps its own amount")
        XCTAssertEqual(lines[2].amount, 0.82, "A result fills in a notice without an amount")
        XCTAssertEqual(lines[3], DividendLine(ex: "2026-04-22", pay: "", amount: 0.78), "A result without a notice gets its own row")
        XCTAssertTrue(DividendLine.merge([], []).isEmpty)
    }
}
