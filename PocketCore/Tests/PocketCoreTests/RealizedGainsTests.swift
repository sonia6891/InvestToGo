import XCTest
@testable import PocketCore

/// 已實現損益 and the cost of the shares sold (Android RealizedGainsTests).
final class RealizedGainsTests: XCTestCase {
    private func holding(_ symbol: String, _ shares: Double, _ unitCost: Double, broker: String = "") -> Holding {
        Holding(symbol: symbol, name: symbol, shares: shares, unitCost: unitCost, broker: broker, strategy: .saving)
    }
    private func trade(_ action: TradeAction, _ symbol: String, _ shares: Double, _ amount: Double, broker: String = "", realized: Double? = nil) -> Trade {
        Trade(date: Date(timeIntervalSince1970: 0), action: action, symbol: symbol, name: symbol, shares: shares, amount: amount, broker: broker, realized: realized)
    }

    func testNothingSoldIsNothingRealized() {
        let buys = [trade(.buy, "0050", 1000, 50_000)]
        XCTAssertEqual(RealizedGains.of(holdings: [holding("0050", 1000, 50)], trades: buys), RealizedGains(realized: 0, soldCost: 0, sells: 0))
        XCTAssertEqual(RealizedGains.of(holdings: [], trades: []), RealizedGains())
    }

    func testEachSaleCountsItsResultAndTheCostOfWhatItSold() {
        let holdings = [holding("0056", 900, 35, broker: "元大"), holding("00878", 500, 20)]
        let trades = [
            // Logged with its result: 30,000 in, 25,000 of cost.
            trade(.sell, "0050", 500, 30_000, realized: 5_000),
            // A loss.
            trade(.sell, "0050", 100, 4_500, realized: -500),
            // Older, without a result: its holding's average cost now (100 × 35).
            trade(.sell, "0056", 100, 4_000, broker: "元大"),
            // Older, the broker left out, the only holding of the code (200 × 20).
            trade(.sell, "00878", 200, 4_400),
            // Older, its holding gone: at the price sold, nothing made.
            trade(.sell, "006208", 10, 1_200, broker: "國泰"),
            trade(.buy, "0056", 1000, 35_000, broker: "元大"),
        ]
        let gains = RealizedGains.of(holdings: holdings, trades: trades)
        XCTAssertEqual(gains.sells, 5)
        XCTAssertEqual(gains.realized, 5_000 - 500 + 500 + 400 + 0, accuracy: 1e-9)
        XCTAssertEqual(gains.soldCost, 25_000 + 5_000 + 3_500 + 4_000 + 1_200, accuracy: 1e-9)
        XCTAssertEqual(RealizedGains.basis(of: trades[2], holdings: holdings), 3_500)
        // Two holdings of the code and no broker on the sale: none is its own, so at the price sold.
        let two = holdings + [holding("0056", 100, 10, broker: "國泰")]
        XCTAssertEqual(RealizedGains.basis(of: trade(.sell, "0056", 100, 4_000), holdings: two), 4_000)
    }
}
