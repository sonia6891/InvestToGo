import XCTest
@testable import PocketCore

final class QuickDCATests: XCTestCase {
    private func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
        GameRules.taipei.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }
    private func holding(_ symbol: String) -> Holding {
        Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 10, broker: "", strategy: .saving)
    }
    private func buy(_ symbol: String, _ on: Date) -> Trade { Trade(date: on, action: .buy, holding: holding(symbol)) }

    func testDefaultsOrder() {
        var p = Portfolio()
        let preset = QuickDCAPreset(symbol: "00878", amount: 3000, broker: "國泰")
        XCTAssertEqual(QuickDCA.defaults(preset: preset, onboardingSymbol: "0050", onboardingMonthly: 1, portfolio: p),
                       QuickDCADefaults(symbol: "00878", amount: 3000, broker: "國泰"))
        XCTAssertEqual(QuickDCA.defaults(preset: nil, onboardingSymbol: "006208", onboardingMonthly: 5000, portfolio: p),
                       QuickDCADefaults(symbol: "006208", amount: 5000, broker: ""))
        p.holdings = [holding("0050"), holding("00878")]
        p.trades = [buy("0050", date(2026, 10, 5)), buy("00878", date(2026, 11, 5))]
        XCTAssertEqual(QuickDCA.defaults(preset: nil, onboardingSymbol: nil, onboardingMonthly: nil, portfolio: p),
                       QuickDCADefaults(symbol: "00878", amount: nil, broker: ""))
        p.holdings = [holding("0050")]
        XCTAssertEqual(QuickDCA.defaults(preset: nil, onboardingSymbol: nil, onboardingMonthly: nil, portfolio: p).symbol, "0050")
        XCTAssertNil(QuickDCA.defaults(preset: nil, onboardingSymbol: nil, onboardingMonthly: 0, portfolio: p).amount)
    }

    private func held(_ symbol: String, at broker: String) -> Holding {
        Holding(symbol: symbol, name: "測試", shares: 100, unitCost: 10, broker: broker, strategy: .saving)
    }

    /// QUICKDCA M9: a code held at two brokers defaults to the broker of its latest buy, so an empty broker never
    /// opens a third holding.
    func testBrokerFollowsTheLatestBuy() {
        var p = Portfolio()
        XCTAssertNil(QuickDCA.broker(for: "0050", portfolio: p), "Nothing recorded: no broker to suggest")
        p.holdings = [held("0050", at: "國泰"), held("0050", at: "富邦")]
        XCTAssertNil(QuickDCA.broker(for: "0050", portfolio: p), "Held at two brokers and never bought here: no guess")
        p.trades = [Trade(date: date(2026, 10, 5), action: .buy, holding: held("0050", at: "國泰")),
                    Trade(date: date(2026, 11, 5), action: .buy, holding: held("0050", at: "富邦")),
                    Trade(date: date(2026, 11, 20), action: .buy, holding: held("0050", at: "  ")),
                    Trade(date: date(2026, 11, 25), action: .sell, holding: held("0050", at: "國泰")),
                    Trade(date: date(2026, 11, 28), action: .buy, holding: held("00878", at: "元大"))]
        XCTAssertEqual(QuickDCA.broker(for: "0050", portfolio: p), "富邦", "The latest buy that named a broker, not a sell or another code")
        p.trades = nil
        p.holdings = [held("0050", at: " 國泰 ")]
        XCTAssertEqual(QuickDCA.broker(for: "0050", portfolio: p), "國泰", "Held at one broker only")
        p.holdings = [held("0050", at: "")]
        XCTAssertNil(QuickDCA.broker(for: "0050", portfolio: p))
    }

    func testDefaultsUseTheBuyBrokerUnlessThePresetNamesOne() {
        var p = Portfolio()
        p.holdings = [held("0050", at: "國泰"), held("0050", at: "富邦")]
        p.trades = [Trade(date: date(2026, 11, 5), action: .buy, holding: held("0050", at: "富邦"))]
        XCTAssertEqual(QuickDCA.defaults(preset: nil, onboardingSymbol: nil, onboardingMonthly: nil, portfolio: p).broker, "富邦")
        let blank = QuickDCAPreset(symbol: "0050", amount: 3000, broker: "")
        XCTAssertEqual(QuickDCA.defaults(preset: blank, onboardingSymbol: nil, onboardingMonthly: nil, portfolio: p).broker, "富邦")
        let named = QuickDCAPreset(symbol: "0050", amount: 3000, broker: "國泰")
        XCTAssertEqual(QuickDCA.defaults(preset: named, onboardingSymbol: nil, onboardingMonthly: nil, portfolio: p).broker, "國泰")
        XCTAssertEqual(QuickDCA.defaults(preset: nil, onboardingSymbol: "00919", onboardingMonthly: 5000, portfolio: p).broker, "")
    }

    private let listPrice = SellCosts.standard
    private let cathay = FeeRate(discount: 2.8, minimum: 1)

    func testEstimatedShares() {
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 5000, close: 109, rate: listPrice), 45)
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 5000, close: 200, rate: listPrice), 24, "25 shares are 5,000 before the fee")
        XCTAssertNil(QuickDCA.estimatedShares(amount: 50, close: 109, rate: listPrice))
        XCTAssertNil(QuickDCA.estimatedShares(amount: 5000, close: nil, rate: listPrice))
        XCTAssertNil(QuickDCA.estimatedShares(amount: 5000, close: 0, rate: listPrice))
        XCTAssertNil(QuickDCA.estimatedShares(amount: nil, close: 109, rate: listPrice))
    }

    /// The broker's 定期定額 debit includes the fee: shares × close + fee stays within the budget.
    func testEstimatedSharesLeaveRoomForTheFee() {
        // 30 shares at 100 are the whole 3,000; the fee then needs 20 (the minimum) or 1 more.
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 3000, close: 100, rate: listPrice), 29)
        XCTAssertEqual(QuickDCA.debit(shares: 29, close: 100, rate: listPrice), 2920, "2,900 and the 20 minimum, not 0.1425% of it (4)")
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 3000, close: 100, rate: cathay), 29)
        XCTAssertEqual(QuickDCA.debit(shares: 29, close: 100, rate: cathay), 2901, "The discounted fee rounds down to 1, the minimum")
        // Past the minimum the 0.1425% decides: 9,985 shares cost 998,500 + 1,422.
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 1_000_000, close: 100, rate: listPrice), 9985)
        XCTAssertEqual(QuickDCA.debit(shares: 9985, close: 100, rate: listPrice), 999_922)
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 3000, close: 109.15, rate: FeeRate(discount: 6, minimum: 20)), 27)
        XCTAssertEqual(QuickDCA.debit(shares: 27, close: 109.15, rate: FeeRate(discount: 6, minimum: 20)), 2967, "2,947.05 + 20, to the dollar")
        XCTAssertEqual(QuickDCA.estimatedShares(amount: 5000, close: 100, rate: FeeRate(discount: 0, minimum: 0)), 50, "No fee: the whole budget")
        XCTAssertNil(QuickDCA.estimatedShares(amount: 105, close: 100, rate: listPrice), "One share and the minimum fee are more than the budget")
        XCTAssertNil(QuickDCA.debit(shares: nil, close: 100, rate: listPrice))
        XCTAssertNil(QuickDCA.debit(shares: 0, close: 100, rate: listPrice))
        XCTAssertNil(QuickDCA.debit(shares: 29, close: nil, rate: listPrice))
    }

    func testCloseNote() {
        XCTAssertEqual(QuickDCA.closeNote(day: "2026-11-20"), "以 11/20 收盤價估算，可改成實際成交股數")
        XCTAssertEqual(QuickDCA.closeNote(day: "2026-01-05"), "以 1/5 收盤價估算，可改成實際成交股數")
        XCTAssertNil(QuickDCA.closeNote(day: ""))
    }

    func testProblemOrder() {
        XCTAssertEqual(QuickDCA.problem(known: false, shares: 45, amount: 5000, debit: 4925), .unknownFund)
        XCTAssertEqual(QuickDCAProblem.unknownFund.message, "找不到這檔 ETF")
        XCTAssertEqual(QuickDCA.problem(known: true, shares: 45, amount: 0, debit: 4925), .invalidAmount)
        XCTAssertEqual(QuickDCA.problem(known: true, shares: nil, amount: 5000, debit: 4925), .invalidShares)
        XCTAssertEqual(QuickDCA.problem(known: true, shares: 0, amount: 5000, debit: 4925), .invalidShares)
        XCTAssertEqual(QuickDCA.problem(known: true, shares: 45, amount: 5000, debit: nil), .invalidDebit)
        XCTAssertEqual(QuickDCA.problem(known: true, shares: 45, amount: 5000, debit: 0), .invalidDebit)
        XCTAssertNil(QuickDCA.problem(known: true, shares: 45, amount: 5000, debit: 4925))
        XCTAssertNil(QuickDCAProblem.invalidShares.message)
        XCTAssertNil(QuickDCAProblem.invalidDebit.message)
    }

    func testAmountText() {
        XCTAssertEqual(QuickDCA.amountText(5000), "5,000"); XCTAssertEqual(QuickDCA.amountText(12000), "12,000"); XCTAssertEqual(QuickDCA.amountText(800), "800")
    }

    func testDCALoggedNeedsABuyStillInTheRecords() {
        let nov = YearMonth(year: 2026, month: 11)
        var game = GameState()
        game.dcaMonths = [nov]
        game.questsDone["2026-11"] = ["dcaLogged"]
        var p = Portfolio()
        p.game = game
        p.trades = [buy("0050", date(2026, 11, 6))]
        XCTAssertTrue(p.dcaLogged(in: nov))
        XCTAssertTrue(game.isDone(Quests.dcaLogged, in: nov, records: p))
        p.trades = []
        XCTAssertFalse(p.dcaLogged(in: nov))
        XCTAssertFalse(game.isDone(Quests.dcaLogged, in: nov, records: p))
        XCTAssertTrue(game.isDone(Quests.dcaLogged, in: nov))
        var noMonth = Portfolio()
        noMonth.game = GameState()
        noMonth.trades = [buy("0050", date(2026, 11, 6))]
        XCTAssertFalse(noMonth.dcaLogged(in: nov)); XCTAssertTrue(noMonth.hasBuy(in: nov))
        var other = GameState()
        other.questsDone["2026-11"] = ["dividendsViewed"]
        XCTAssertTrue(other.isDone(Quests.dividendsViewed, in: nov, records: Portfolio()))
    }

    private func backupData(preset: Any?) throws -> Data {
        let base = try JSONEncoder().encode(Portfolio())
        var object = try XCTUnwrap(JSONSerialization.jsonObject(with: base) as? [String: Any])
        object["holdings"] = try JSONSerialization.jsonObject(with: JSONEncoder().encode([holding("0050")]))
        if let preset { object["quickDCA"] = preset } else { object.removeValue(forKey: "quickDCA") }
        return try JSONSerialization.data(withJSONObject: object)
    }

    func testOldBackupHasNoPreset() throws {
        let p = try Portfolio.decodeBackup(backupData(preset: nil))
        XCTAssertNil(p.quickDCA)
        XCTAssertEqual(p.holdings.count, 1)
    }

    func testInvalidPresetIsDroppedNotFatal() throws {
        let bad = try Portfolio.decodeBackup(backupData(preset: ["symbol": "bad code!", "amount": 5000, "broker": ""]))
        XCTAssertNil(bad.quickDCA)
        XCTAssertEqual(bad.holdings.count, 1)
        var p = Portfolio()
        p.quickDCA = QuickDCAPreset(symbol: "00878", amount: 3000, broker: "國泰")
        let back = try Portfolio.decodeBackup(JSONEncoder().encode(p))
        XCTAssertEqual(back.quickDCA, p.quickDCA)
    }
}
