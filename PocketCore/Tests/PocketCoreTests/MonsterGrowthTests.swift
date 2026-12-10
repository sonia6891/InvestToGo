import XCTest
@testable import PocketCore

final class MonsterGrowthTests: XCTestCase {
    private func summary(shares: Double = 0, value: Double = 0, dividends: Double = 0) -> MonsterHoldingSummary {
        MonsterHoldingSummary(shares: shares, marketValue: value, totalDividendsReceived: dividends)
    }

    // MARK: Stage boundaries

    func testNothingHeldIsUnheld() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary()), .unheld)
        let p = MonsterGrowth.progress(for: summary())
        XCTAssertEqual(p.stage, .unheld)
        XCTAssertEqual(p.next, .seedling)
        XCTAssertEqual(p.fraction, 0)
        XCTAssertEqual(p.sharesShortfall, 1)
    }

    func testSoldOutIsUnheldEvenWithDividends() {
        // 賣光了就沉睡：領息是過去的成就，不留住已經不在口袋裡的怪獸。
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 0, value: 0, dividends: 50_000)), .unheld)
    }

    func testFirstShareWakesSeedling() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 1)), .seedling)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 0.4)), .seedling)
    }

    func testOneLotIsGrowing() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 999)), .seedling)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 1_000)), .growing)
    }

    func testValuePathToGrowing() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 10, value: 49_999)), .seedling)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 10, value: 50_000)), .growing)
    }

    func testMatureByValue() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 199_999)), .growing)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 200_000)), .mature)
    }

    func testMatureByDividendsOnlyNoMarketValue() {
        // 沒有報價、市值為 0 時，領息路線獨立成立。
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 0, dividends: 9_999)), .seedling)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 0, dividends: 10_000)), .mature)
    }

    func testUltimateByValueOrDividends() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 499_999, dividends: 29_999)), .mature)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 500_000)), .ultimate)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: 100, value: 0, dividends: 30_000)), .ultimate)
    }

    func testDirtyInputsCountAsZero() {
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: .nan, value: -5, dividends: .infinity)), .unheld)
        XCTAssertEqual(MonsterGrowth.stage(for: summary(shares: -100, value: 900_000)), .unheld)
    }

    // MARK: Progress

    func testProgressToGrowingUsesCloserPath() {
        let p = MonsterGrowth.progress(for: summary(shares: 400, value: 20_000))
        XCTAssertEqual(p.stage, .seedling)
        XCTAssertEqual(p.next, .growing)
        XCTAssertEqual(p.sharesShortfall, 600)
        XCTAssertEqual(p.valueShortfall, 30_000)
        XCTAssertEqual(p.fraction, 0.4, accuracy: 1e-9)
        // 市值跑得比股數快時，比例跟市值走。
        let q = MonsterGrowth.progress(for: summary(shares: 100, value: 40_000))
        XCTAssertEqual(q.fraction, 0.8, accuracy: 1e-9)
    }

    func testProgressToMatureShortfalls() {
        let p = MonsterGrowth.progress(for: summary(shares: 2_000, value: 150_000, dividends: 4_000))
        XCTAssertEqual(p.stage, .growing)
        XCTAssertEqual(p.next, .mature)
        XCTAssertEqual(p.valueShortfall, 50_000)
        XCTAssertEqual(p.dividendsShortfall, 6_000)
        XCTAssertEqual(p.fraction, 0.75, accuracy: 1e-9)
    }

    func testProgressToUltimateShortfalls() {
        let p = MonsterGrowth.progress(for: summary(shares: 2_000, value: 250_000, dividends: 15_000))
        XCTAssertEqual(p.stage, .mature)
        XCTAssertEqual(p.next, .ultimate)
        XCTAssertEqual(p.valueShortfall, 250_000)
        XCTAssertEqual(p.dividendsShortfall, 15_000)
        XCTAssertEqual(p.fraction, 0.5, accuracy: 1e-9)
    }

    func testUltimateProgressIsComplete() {
        let p = MonsterGrowth.progress(for: summary(shares: 2_000, value: 600_000))
        XCTAssertEqual(p.stage, .ultimate)
        XCTAssertNil(p.next)
        XCTAssertEqual(p.fraction, 1)
        XCTAssertEqual(p.valueShortfall, 0)
        XCTAssertEqual(p.sharesShortfall, 0)
        XCTAssertEqual(p.dividendsShortfall, 0)
    }

    // MARK: Stage itself

    func testStageOrderAndLabels() {
        XCTAssertLessThan(MonsterStage.unheld, MonsterStage.seedling)
        XCTAssertLessThan(MonsterStage.seedling, MonsterStage.growing)
        XCTAssertLessThan(MonsterStage.growing, MonsterStage.mature)
        XCTAssertLessThan(MonsterStage.mature, MonsterStage.ultimate)
        XCTAssertEqual(MonsterStage.allCases.map(\.label), ["未持有", "幼苗", "成長", "成熟", "完全體"])
        XCTAssertEqual(MonsterStage.seedling.next, .growing)
        XCTAssertNil(MonsterStage.ultimate.next)
    }
}
