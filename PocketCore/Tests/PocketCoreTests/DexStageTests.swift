import XCTest
@testable import PocketCore

/// The dex card's three stages (使用者 2026-12-09): shadow once collected, lit once held, foil once held 90 days.
final class DexStageTests: XCTestCase {
    private let now = ISO8601DateFormatter().date(from: "2026-12-09T04:00:00Z")!
    private func holding(_ symbol: String, bought: Date? = nil) -> Holding {
        var h = Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 10, broker: "", strategy: .saving)
        h.purchaseDate = bought
        return h
    }
    private func daysAgo(_ days: Int) -> Date { GameRules.taipei.date(byAdding: .day, value: -days, to: now)! }

    func testNotInTheBookHasNoStage() {
        var p = Portfolio(); p.holdings = [holding("0050", bought: daysAgo(200))]
        XCTAssertNil(DexStage.stage("0050", collected: [:], portfolio: p, now: now), "Held but never opened: not in the book yet")
    }

    func testCollectedButNeverHeldIsAShadow() {
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: Portfolio(), now: now), .shadow)
    }

    func testHeldIsLitAndHeldNinetyDaysIsFoil() {
        var p = Portfolio()
        p.holdings = [holding("0050", bought: daysAgo(89))]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .lit)
        p.holdings = [holding("0050", bought: daysAgo(90))]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .foil)
        p.holdings = [holding("0050")]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .lit, "No date known: lit, not foil")
    }

    func testTheEarliestLotCountsAndAnUndatedHoldingFallsBackToTheFirstBuy() {
        var p = Portfolio()
        p.holdings = [holding("0050", bought: daysAgo(10)), holding("0050", bought: daysAgo(120))]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .foil)
        p.holdings = [holding("0050")]
        p.trades = [Trade(date: daysAgo(100), action: .buy, holding: holding("0050"))]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .foil)
    }

    func testSellingNeverDarkensALitCardButEndsTheFoil() {
        var p = Portfolio()
        p.trades = [Trade(date: daysAgo(200), action: .buy, holding: holding("0050")),
                    Trade(date: daysAgo(5), action: .sell, holding: holding("0050"))]
        XCTAssertEqual(DexStage.stage("0050", collected: ["0050": now], portfolio: p, now: now), .lit)
    }

    func testOnlyAStageNotShownYetIsRevealed() {
        XCTAssertNil(DexStage.pendingReveal("0050", stage: nil, shown: [:]))
        XCTAssertNil(DexStage.pendingReveal("0050", stage: .shadow, shown: [:]), "Collected before stages: its shadow counts as shown")
        XCTAssertEqual(DexStage.pendingReveal("0050", stage: .lit, shown: [:]), .lit)
        XCTAssertEqual(DexStage.pendingReveal("0050", stage: .foil, shown: ["0050": 2]), .foil)
        XCTAssertNil(DexStage.pendingReveal("0050", stage: .lit, shown: ["0050": 3]), "Never goes back down")
    }

    func testShownStagesSurviveASaveAndAnOldSaveReadsAsNone() throws {
        var g = GameState(); g.dexShown = ["0050": 2]
        let data = try JSONEncoder().encode(g)
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: data).dexShown, ["0050": 2])
        XCTAssertEqual(try JSONDecoder().decode(GameState.self, from: Data("{}".utf8)).dexShown, [:])
    }
}
