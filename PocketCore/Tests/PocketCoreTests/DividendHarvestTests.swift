import XCTest
@testable import PocketCore

final class DividendHarvestTests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }
    private func receipt(_ symbol: String, _ y: Int, _ m: Int, _ amount: Double) -> DividendReceipt {
        DividendReceipt(symbol: symbol, date: date(y, m, 15), amount: amount)
    }
    private var now: Date { date(2026, 8, 20) }

    func testNoReceiptsIsEmpty() {
        let r = DividendHarvest.report(receipts: [], now: now)
        XCTAssertFalse(r.hasHarvest)
        XCTAssertEqual(r.totalReceived, 0)
        XCTAssertEqual(r.thisYearReceived, 0)
        XCTAssertEqual(r.milestoneReached, 0)
        XCTAssertEqual(r.nextMilestone, DividendHarvest.milestoneStep)
        XCTAssertEqual(r.milestoneFraction, 0)
        XCTAssertTrue(r.contributions.isEmpty)
    }

    func testTotalsSumAllReceipts() {
        let r = DividendHarvest.report(receipts: [receipt("0056", 2025, 3, 800), receipt("0056", 2026, 6, 1_200),
                                                   receipt("00878", 2026, 7, 500)], now: now)
        XCTAssertTrue(r.hasHarvest)
        XCTAssertEqual(r.totalReceived, 2_500)
        XCTAssertEqual(r.thisYearReceived, 1_700)
    }

    func testThisYearUsesTaipeiYearBoundary() {
        // 台北時間 2025 年最後一天入帳的算去年，2026 年第一天入帳的算今年。
        let r = DividendHarvest.report(receipts: [receipt("0056", 2025, 12, 900), receipt("0056", 2026, 1, 100)], now: now)
        XCTAssertEqual(r.totalReceived, 1_000)
        XCTAssertEqual(r.thisYearReceived, 100)
    }

    func testFutureReceiptCountsInTotalButNotThisYear() {
        let r = DividendHarvest.report(receipts: [receipt("0056", 2027, 2, 700)], now: now)
        XCTAssertEqual(r.totalReceived, 700)
        XCTAssertEqual(r.thisYearReceived, 0)
    }

    // MARK: Milestones

    func testMilestoneBelowFirstStep() {
        let r = DividendHarvest.report(receipts: [receipt("0056", 2026, 5, 999)], now: now)
        XCTAssertEqual(r.milestoneReached, 0)
        XCTAssertEqual(r.nextMilestone, 1_000)
        XCTAssertEqual(r.milestoneFraction, 0.999, accuracy: 1e-9)
        XCTAssertEqual(r.milestoneShortfall, 1)
    }

    func testMilestoneExactlyOnStepStartsNextStep() {
        let r = DividendHarvest.report(receipts: [receipt("0056", 2026, 5, 1_000)], now: now)
        XCTAssertEqual(r.milestoneReached, 1_000)
        XCTAssertEqual(r.nextMilestone, 2_000)
        XCTAssertEqual(r.milestoneFraction, 0)
        XCTAssertEqual(r.milestoneShortfall, 1_000)
    }

    func testMilestoneMidStep() {
        let r = DividendHarvest.report(receipts: [receipt("0056", 2026, 5, 2_500)], now: now)
        XCTAssertEqual(r.milestoneReached, 2_000)
        XCTAssertEqual(r.nextMilestone, 3_000)
        XCTAssertEqual(r.milestoneFraction, 0.5, accuracy: 1e-9)
        XCTAssertEqual(r.milestoneShortfall, 500)
    }

    // MARK: Contributions

    func testContributionsSortedByAmountWithFractions() {
        let r = DividendHarvest.report(receipts: [receipt("00878", 2026, 4, 500), receipt("0056", 2026, 4, 1_500),
                                                   receipt("0056", 2026, 8, 500)], now: now)
        XCTAssertEqual(r.contributions.map(\.symbol), ["0056", "00878"])
        XCTAssertEqual(r.contributions[0].amount, 2_000)
        XCTAssertEqual(r.contributions[0].fraction, 0.8, accuracy: 1e-9)
        XCTAssertEqual(r.contributions[1].fraction, 0.2, accuracy: 1e-9)
        XCTAssertEqual(r.contributions.reduce(0) { $0 + $1.fraction }, 1, accuracy: 1e-9)
    }

    func testContributionTieBreaksBySymbol() {
        let r = DividendHarvest.report(receipts: [receipt("00919", 2026, 4, 300), receipt("0056", 2026, 4, 300)], now: now)
        XCTAssertEqual(r.contributions.map(\.symbol), ["0056", "00919"])
    }

    // MARK: Dirty data

    func testDirtyReceiptsAreIgnored() {
        let dirty = [DividendReceipt(symbol: "0056", date: date(2026, 5, 15), amount: -50),
                     DividendReceipt(symbol: "0056", date: date(2026, 5, 15), amount: .nan),
                     DividendReceipt(symbol: "0056", date: date(2026, 5, 15), amount: .infinity),
                     DividendReceipt(symbol: "", date: date(2026, 5, 15), amount: 400)]
        let r = DividendHarvest.report(receipts: dirty, now: now)
        XCTAssertFalse(r.hasHarvest)
        XCTAssertEqual(r.totalReceived, 0)
        XCTAssertTrue(r.contributions.isEmpty)
    }
}
