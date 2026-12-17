import XCTest
@testable import ETFToGo

/// 資產總覽's 報酬與配息 with 已實現損益 (Android PocketLogicTest `theTotalReturnCountsWhatWasSold`).
final class PortfolioSummaryTests: XCTestCase {
    private func holding(_ symbol: String, _ shares: Double, _ unitCost: Double, broker: String = "") -> Holding {
        Holding(symbol: symbol, name: symbol, shares: shares, unitCost: unitCost, broker: broker, strategy: .saving)
    }
    private func portfolio(_ trades: [Trade]?) -> Portfolio {
        var p = Portfolio()
        p.holdings = [holding("0050", 100, 100), holding("0056", 100, 30, broker: "元大")]
        p.dividends = [Dividend(symbol: "0050", date: Date(timeIntervalSince1970: 0), amount: 500, status: .paid),
                       Dividend(symbol: "0050", date: Date(timeIntervalSince1970: 0), amount: 999, status: .estimated)]
        p.trades = trades
        return p
    }

    func testNothingSoldKeepsTheHoldingsOwnFigures() throws {
        let buys = [Trade(date: Date(timeIntervalSince1970: 0), action: .buy, symbol: "0050", name: "0050", shares: 100, amount: 10_000, broker: "")]
        for trades in [nil, buys] {
            let s = PortfolioSummary(portfolio(trades), marketValue: 16_000)
            XCTAssertEqual(s.sells, 0)
            XCTAssertNil(s.realizedPercent)
            XCTAssertEqual(s.investedCost, 13_000)
            XCTAssertEqual(try XCTUnwrap(s.totalReturn), 3_500, accuracy: 1e-9)
            XCTAssertEqual(try XCTUnwrap(s.totalReturnPercent), 3_500.0 / 13_000 * 100, accuracy: 1e-9)
        }
    }

    func testTheTotalReturnCountsWhatWasSold() throws {
        let start = Date(timeIntervalSince1970: 0)
        let s = PortfolioSummary(portfolio([
            // 100 shares of 0050 sold for 15,000 that had cost 10,000.
            Trade(date: start, action: .sell, symbol: "0050", name: "0050", shares: 100, amount: 15_000, broker: "", realized: 5_000),
            // An older sale without its result: at 0056's average cost now (50 × 30 = 1,500), sold for 1,200.
            Trade(date: start, action: .sell, symbol: "0056", name: "0056", shares: 50, amount: 1_200, broker: "元大"),
        ]), marketValue: 16_000)
        XCTAssertEqual(try XCTUnwrap(s.unrealized), 3_000, accuracy: 1e-9)
        XCTAssertEqual(s.sells, 2)
        XCTAssertEqual(s.realized, 4_700, accuracy: 1e-9)
        XCTAssertEqual(s.soldCost, 11_500, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(s.realizedPercent), 4_700.0 / 11_500 * 100, accuracy: 1e-9)
        XCTAssertEqual(s.investedCost, 24_500, accuracy: 1e-9)
        // 未實現 3,000 + 已實現 4,700 + 已領配息 500, on 累計投入成本 13,000 + 11,500.
        XCTAssertEqual(try XCTUnwrap(s.totalReturn), 8_200, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(s.totalReturnPercent), 8_200.0 / 24_500 * 100, accuracy: 1e-9)
        XCTAssertNil(PortfolioSummary(portfolio([]), marketValue: nil).totalReturn, "No market value: no total to show")
    }
}
