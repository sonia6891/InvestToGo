import XCTest
@testable import PocketCore

/// 符合資格股數: the shares held at the close before the ex-date (Android EligibleSharesTests).
final class EligibleSharesTests: XCTestCase {
    private func holding(_ shares: Double, broker: String = "", symbol: String = "0056") -> Holding {
        Holding(symbol: symbol, name: symbol, shares: shares, unitCost: 30, broker: broker, strategy: .income)
    }
    /// Noon in Taipei on `day`.
    private func noon(_ day: String) -> Date { DataChecks.date(day)!.addingTimeInterval(12 * 3600) }
    private func trade(_ action: TradeAction, _ shares: Double, at date: Date, broker: String = "", symbol: String = "0056") -> Trade {
        Trade(date: date, action: action, symbol: symbol, name: symbol, shares: shares, amount: shares * 30, broker: broker)
    }
    private func portfolio(_ holdings: [Holding], _ trades: [Trade] = []) -> Portfolio {
        var p = Portfolio()
        p.holdings = holdings
        p.trades = trades
        return p
    }
    private func held(_ p: Portfolio, holding: UUID? = nil, splits: [SplitEvent] = []) -> Double {
        EligibleShares.beforeExDate(p, symbol: "0056", exDate: "2026-06-18", today: "2026-07-01", holding: holding, splits: splits)
    }

    func testWithoutTradesTheyAreTheSharesHeldNow() {
        let a = holding(1000, broker: "元大"), b = holding(500, broker: "國泰")
        let p = portfolio([a, b, holding(70, symbol: "0050")])
        XCTAssertEqual(held(p), 1500)
        XCTAssertEqual(held(p, holding: a.id), 1000)
        XCTAssertEqual(held(p, holding: b.id), 500)
    }

    func testABuyOnTheExDateHasNoRightToItButTheDayBeforeHas() {
        let p = portfolio([holding(1700)], [
            trade(.buy, 1000, at: noon("2026-06-10")),
            trade(.buy, 200, at: noon("2026-06-17")),
            trade(.buy, 500, at: noon("2026-06-18")),
        ])
        XCTAssertEqual(held(p), 1200)
    }

    func testASaleOnTheExDateStillKeepsIt() {
        let p = portfolio([holding(400)], [
            trade(.sell, 100, at: noon("2026-06-17")),
            trade(.sell, 500, at: noon("2026-06-18")),
            trade(.buy, 300, at: noon("2026-06-25")),
        ])
        // Held 600 at the close of 06-17 (after its own sale): 400 now − 300 bought + 500 sold on the ex-date.
        XCTAssertEqual(held(p), 600)
    }

    func testTheDayIsTaipeis() {
        // 2026-06-17 23:59 and 2026-06-18 00:30 in Taipei.
        let before = DataChecks.date("2026-06-18")!.addingTimeInterval(-60)
        let after = DataChecks.date("2026-06-18")!.addingTimeInterval(30 * 60)
        let p = portfolio([holding(300)], [trade(.buy, 100, at: before), trade(.buy, 200, at: after)])
        XCTAssertEqual(held(p), 100)
    }

    func testAChosenHoldingCountsOnlyItsBrokersTrades() {
        let a = holding(1000, broker: "元大"), b = holding(800, broker: "國泰")
        let p = portfolio([a, b], [
            trade(.buy, 300, at: noon("2026-06-20"), broker: "國泰"),
            trade(.sell, 200, at: noon("2026-06-19"), broker: "元大"),
        ])
        XCTAssertEqual(held(p, holding: a.id), 1200)
        XCTAssertEqual(held(p, holding: b.id), 500)
        XCTAssertEqual(held(p), 1700)
    }

    func testAHoldingSoldOffAfterTheExDateStillCounts() {
        let gone = holding(1000)
        let p = portfolio([], [trade(.buy, 1000, at: noon("2026-05-02")), trade(.sell, 1000, at: noon("2026-06-22"))])
        XCTAssertEqual(held(p), 1000)
        XCTAssertEqual(held(p, holding: gone.id), 1000, "A holding no longer here: every holding of the code")
        XCTAssertEqual(held(portfolio([holding(500)], [trade(.buy, 500, at: noon("2026-06-18"))])), 0, "Bought only on the ex-date: nothing")
    }

    func testOtherKindsAndOtherCodesChangeNothing() {
        let now = holding(1000)
        let p = portfolio([now], [
            Trade(date: noon("2026-06-20"), action: .adjust, holding: now),
            Trade(date: noon("2026-06-21"), action: .brokerImport, holding: now),
            trade(.buy, 999, at: noon("2026-06-20"), symbol: "0050"),
        ])
        XCTAssertEqual(held(p), 1000)
    }

    func testNeverBelowZero() {
        XCTAssertEqual(held(portfolio([holding(100)], [trade(.buy, 500, at: noon("2026-06-20"))])), 0)
    }

    func testASplitAfterTheExDateIsUndone() {
        // 0050 went 1 → 4 on 2025-06-18; an ex-date in January, today in July.
        let split = SplitEvent(symbol: "0050", resumeDate: "2025-06-18", ratio: 4)
        func of(_ p: Portfolio) -> Double {
            EligibleShares.beforeExDate(p, symbol: "0050", exDate: "2025-01-17", today: "2025-07-01", splits: [split])
        }
        XCTAssertEqual(of(portfolio([holding(4000, symbol: "0050")])), 1000)
        // 100 bought before the split (old units), 400 on its resume day and 400 later (new units).
        let p = portfolio([holding(4400 + 400 + 400, symbol: "0050")], [
            trade(.buy, 100, at: noon("2025-03-03"), symbol: "0050"),
            trade(.buy, 400, at: noon("2025-06-18"), symbol: "0050"),
            trade(.buy, 400, at: noon("2025-06-20"), symbol: "0050"),
        ])
        XCTAssertEqual(of(p), 1000)
        // Not yet resumed by today, resumed before the ex-date, another code's, or no ratio: nothing undone.
        let now = portfolio([holding(4000, symbol: "0050")])
        XCTAssertEqual(EligibleShares.beforeExDate(now, symbol: "0050", exDate: "2025-01-17", today: "2025-06-17", splits: [split]), 4000)
        let others = [split, SplitEvent(symbol: "0056", resumeDate: "2025-07-20", ratio: 2), SplitEvent(symbol: "0050", resumeDate: "2025-07-20", ratio: 0)]
        XCTAssertEqual(EligibleShares.beforeExDate(now, symbol: "0050", exDate: "2025-07-17", today: "2025-08-01", splits: others), 4000)
    }

    func testAReverseSplitComesBackToWholeShares() {
        // 7 → 1: 100 units now were 700 before.
        XCTAssertEqual(held(portfolio([holding(100)]), splits: [SplitEvent(symbol: "0056", resumeDate: "2026-06-25", ratio: 1.0 / 7)]), 700)
    }
}
