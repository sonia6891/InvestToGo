import XCTest
@testable import PocketCore

final class SplitAdjustTests: XCTestCase {
    private let today = "2026-12-17"
    private let split0053 = SplitEvent(symbol: "0053", resumeDate: "2026-12-08", ratio: 8)
    private let reverse00674R = SplitEvent(symbol: "00674R", resumeDate: "2026-04-22", ratio: 0.2)
    private var splits: [SplitEvent] { [SplitEvent(symbol: "0050", resumeDate: "2025-06-18", ratio: 4), split0053, reverse00674R] }

    private func day(_ text: String) -> Date { DataChecks.date(text)!.addingTimeInterval(10 * 3600) }
    private func holding(_ symbol: String = "0053", shares: Double = 1000, unitCost: Double = 214.75, broker: String = "元大",
                         bought: String? = "2025-03-03") -> Holding {
        Holding(symbol: symbol, name: symbol, shares: shares, unitCost: unitCost, broker: broker, strategy: .saving,
                purchaseDate: bought.map { day($0) })
    }

    // MARK: Detection

    func testAsksAboutAHoldingStillInTheOldUnit() throws {
        let q = try XCTUnwrap(SplitAdjust.question(holding(), splits: splits, price: 26.84, priceDay: today, today: today))
        XCTAssertEqual(q.split, split0053)
        XCTAssertEqual(q.shares, 8000)
        XCTAssertEqual(q.unitCost, 26.84375, accuracy: 1e-12)
        XCTAssertEqual(q.title, "0053 分割")
        // The numbers are written in the phone's locale; the words around them are fixed.
        XCTAssertTrue(q.message.hasPrefix("0053 在 12/8 分割（1 股變 8 股）。你記的 "), q.message)
        XCTAssertTrue(q.message.hasSuffix(" 元嗎？總成本不變。"), q.message)
        XCTAssertEqual(q.keepTitle, "我記的已經是分割後的股數")
        // No purchase date: asked too.
        XCTAssertNotNil(SplitAdjust.question(holding(bought: nil), splits: splits, price: 26.84, priceDay: today, today: today))
    }

    func testAHoldingInTheNewUnitIsNotAsked() {
        XCTAssertNil(SplitAdjust.question(holding(unitCost: 26), splits: splits, price: 26.84, priceDay: today, today: today))
        // Even after the price doubled or halved since.
        XCTAssertNil(SplitAdjust.question(holding(unitCost: 26), splits: splits, price: 13, priceDay: today, today: today))
        XCTAssertNil(SplitAdjust.question(holding(unitCost: 26), splits: splits, price: 60, priceDay: today, today: today))
    }

    func testBoughtOnOrAfterTheResumeDayIsNotAsked() {
        XCTAssertNil(SplitAdjust.question(holding(bought: "2026-12-08"), splits: splits, price: 26.84, priceDay: today, today: today))
        XCTAssertNil(SplitAdjust.question(holding(bought: "2026-12-10"), splits: splits, price: 26.84, priceDay: today, today: today))
        XCTAssertNotNil(SplitAdjust.question(holding(bought: "2026-12-05"), splits: splits, price: 26.84, priceDay: today, today: today))
    }

    func testNeedsAPriceFromTheResumeDayOn() {
        XCTAssertNil(SplitAdjust.question(holding(), splits: splits, price: nil, priceDay: nil, today: today))
        XCTAssertNil(SplitAdjust.question(holding(), splits: splits, price: 0, priceDay: today, today: today))
        // A close from before the split is still in the old unit.
        XCTAssertNil(SplitAdjust.question(holding(), splits: splits, price: 26.84, priceDay: "2026-12-05", today: today))
        XCTAssertNotNil(SplitAdjust.question(holding(), splits: splits, price: 26.84, priceDay: nil, today: today))
    }

    func testADismissedQuestionStaysAway() {
        let h = holding()
        let key = SplitAdjust.dismissKey(holdingID: h.id.uuidString, symbol: "0053", resumeDate: "2026-12-08")
        XCTAssertEqual(SplitAdjust.question(h, splits: splits, price: 26.84, priceDay: today, today: today)?.dismissKey, key)
        XCTAssertNil(SplitAdjust.question(h, splits: splits, price: 26.84, priceDay: today, today: today, dismissed: [key]))
        // Another holding of the same code is still asked.
        XCTAssertNotNil(SplitAdjust.question(holding(), splits: splits, price: 26.84, priceDay: today, today: today, dismissed: [key]))
        XCTAssertEqual(SplitAdjust.keys(SplitAdjust.adding(SplitAdjust.adding(nil, "a"), "b", "a")), ["a", "b"])
    }

    func testReverseSplitRoundsDownAndMentionsCash() throws {
        let h = holding("00674R", shares: 1003, unitCost: 10, bought: "2025-11-03")
        let q = try XCTUnwrap(SplitAdjust.question(h, splits: splits, price: 52, priceDay: today, today: today))
        XCTAssertEqual(q.shares, 200)
        XCTAssertEqual(q.unitCost, 50, accuracy: 1e-9)
        XCTAssertEqual(q.title, "00674R 反分割")
        XCTAssertTrue(q.message.hasPrefix("00674R 在 4/22 反分割（5 股併成 1 股）。你記的 "), q.message)
        XCTAssertTrue(q.message.hasSuffix(" 元嗎？不足 1 股的部分會以現金退還。"), q.message)
        XCTAssertEqual(q.keepTitle, "我記的已經是反分割後的股數")
        var even = h; even.shares = 1000
        let whole = try XCTUnwrap(SplitAdjust.question(even, splits: splits, price: 52, priceDay: today, today: today))
        XCTAssertTrue(whole.message.hasSuffix(" 元嗎？總成本不變。不足 1 股的部分會以現金退還。"), whole.message)
        // Converted already: the cost is above √0.2 of the price.
        var done = h; done.shares = 200; done.unitCost = 50
        XCTAssertNil(SplitAdjust.question(done, splits: splits, price: 52, priceDay: today, today: today))
        // Under one new unit: nothing would be left to keep, so nothing is asked.
        var few = h; few.shares = 3
        XCTAssertNil(SplitAdjust.question(few, splits: splits, price: 52, priceDay: today, today: today))
    }

    func testOnlyTheLatestSplitOfTheLastYearCounts() {
        // 0050's split was more than 365 days ago.
        let old = holding("0050", unitCost: 180, bought: "2024-01-02")
        XCTAssertNil(SplitAdjust.question(old, splits: splits, price: 60, priceDay: "2026-06-01", today: today))
        XCTAssertNotNil(SplitAdjust.question(old, splits: splits, price: 60, priceDay: "2026-06-01", today: "2026-06-01"))
        XCTAssertNil(SplitAdjust.recent("0053", splits: splits, today: "2026-12-07"), "Before the resume day")
        XCTAssertEqual(SplitAdjust.recent("0053", splits: splits + [split0053], today: today), split0053)
        XCTAssertNil(SplitAdjust.recent("0053", splits: [SplitEvent(symbol: "0053", resumeDate: "2026-12-08", ratio: 1)], today: today))
    }

    func testFirstGoesThroughTheHoldingsInOrder() {
        let done = holding(unitCost: 26), other = holding("0056", unitCost: 30), waiting = holding(broker: "富邦")
        let prices: [String: (price: Double, day: String)] = ["0053": (26.84, today), "0056": (36, today)]
        let q = SplitAdjust.first([done, other, waiting], splits: splits, today: today, dismissed: []) { prices[$0] }
        XCTAssertEqual(q?.holding.id, waiting.id)
        XCTAssertNil(SplitAdjust.first([done, other], splits: splits, today: today, dismissed: []) { prices[$0] })
    }

    // MARK: Converting

    func testApplyConvertsTheHoldingAndItsBrokersEarlierTrades() throws {
        let h = holding(), elsewhere = holding(broker: "富邦")
        let before = Trade(date: day("2025-03-03"), action: .buy, symbol: "0053", name: "0053", shares: 1000, amount: 215_056, broker: "元大")
        let sold = Trade(date: day("2026-11-20"), action: .sell, symbol: "0053", name: "0053", shares: 100, amount: 21_950, broker: "元大", realized: 450)
        let after = Trade(date: day("2026-12-10"), action: .buy, symbol: "0053", name: "0053", shares: 1000, amount: 27_038, broker: "元大")
        let otherBroker = Trade(date: day("2025-03-03"), action: .buy, symbol: "0053", name: "0053", shares: 1000, amount: 215_056, broker: "富邦")
        let otherCode = Trade(date: day("2025-03-03"), action: .buy, symbol: "0056", name: "0056", shares: 1000, amount: 36_000, broker: "元大")
        let dividend = Dividend(symbol: "0053", date: day("2026-09-01"), amount: 1000, status: .paid, shares: 1000, perShare: 1)
        var records = Portfolio()
        records.holdings = [h, elsewhere]
        records.dividends = [dividend]
        records.trades = [before, sold, after, otherBroker, otherCode]
        let q = try XCTUnwrap(SplitAdjust.question(h, splits: splits, price: 26.84, priceDay: today, today: today))
        let next = SplitAdjust.apply(records, q, price: 26.84)

        let converted = try XCTUnwrap(next.holdings.first { $0.id == h.id })
        XCTAssertEqual(converted.shares, 8000)
        XCTAssertEqual(converted.unitCost, 26.84375, accuracy: 1e-12)
        XCTAssertEqual(converted.cost, h.cost, accuracy: 1e-6)
        let untouched = try XCTUnwrap(next.holdings.first { $0.id == elsewhere.id })
        XCTAssertEqual(untouched.shares, 1000)
        XCTAssertEqual(untouched.unitCost, 214.75)
        let log = Dictionary(uniqueKeysWithValues: (next.trades ?? []).map { ($0.id, $0) })
        XCTAssertEqual(log[before.id]?.shares, 8000)
        XCTAssertEqual(log[before.id]?.unitCost ?? 0, before.unitCost / 8, accuracy: 1e-12)
        XCTAssertEqual(log[before.id]?.amount, 215_056)
        XCTAssertEqual(log[sold.id]?.shares, 800)
        XCTAssertEqual(log[sold.id]?.unitCost ?? 0, sold.unitCost / 8, accuracy: 1e-12)
        XCTAssertEqual(log[sold.id]?.amount, 21_950)
        XCTAssertEqual(log[sold.id]?.realized, 450)
        XCTAssertEqual(log[after.id]?.shares, 1000)
        XCTAssertEqual(log[after.id]?.unitCost, after.unitCost)
        XCTAssertEqual(log[otherBroker.id]?.shares, 1000)
        XCTAssertEqual(log[otherCode.id]?.shares, 1000)
        XCTAssertEqual(next.dividends.map(\.id), [dividend.id])
        XCTAssertEqual(next.dividends.first?.shares, 1000)
        XCTAssertEqual(next.dividends.first?.perShare, 1)

        // Converting again changes nothing: the cost is in the new unit now.
        let again = SplitAdjust.apply(next, q, price: 26.84)
        XCTAssertEqual(again.holdings.first { $0.id == h.id }?.shares, 8000)
        XCTAssertEqual(again.trades?.first { $0.id == before.id }?.shares, 8000)
        XCTAssertNil(SplitAdjust.question(converted, splits: splits, price: 26.84, priceDay: today, today: today))
        // Without the trades (already converted for another holding at that broker).
        let holdingOnly = SplitAdjust.apply(records, q, price: 26.84, trades: false)
        XCTAssertEqual(holdingOnly.holdings.first { $0.id == h.id }?.shares, 8000)
        XCTAssertEqual(holdingOnly.trades?.first { $0.id == before.id }?.shares, 1000)
        XCTAssertEqual(q.tradesKey, SplitAdjust.tradesKey(symbol: "0053", broker: "元大", resumeDate: "2026-12-08"))
    }

    func testApplyAfterAReverseSplitRoundsTheHoldingDown() throws {
        let h = holding("00674R", shares: 1003, unitCost: 10, bought: "2025-11-03")
        let q = try XCTUnwrap(SplitAdjust.question(h, splits: splits, price: 52, priceDay: today, today: today))
        var records = Portfolio(); records.holdings = [h]
        let next = SplitAdjust.apply(records, q, price: 52)
        XCTAssertEqual(next.holdings[0].shares, 200)
        XCTAssertEqual(next.holdings[0].unitCost, 50, accuracy: 1e-9)
    }

    // MARK: Yields over today's unit

    func testPayoutRateDividesAmountsPaidBeforeASplit() throws {
        // 006208 paid 4.75 and 3.88 per old unit, then (as an example) split 1 into 8.
        let events = [DividendEvent(symbol: "006208", exDate: "2026-07-16", cash: 4.75), DividendEvent(symbol: "006208", exDate: "2026-11-17", cash: 3.88)]
        let split = [SplitEvent(symbol: "006208", resumeDate: "2027-01-20", ratio: 8), SplitEvent(symbol: "0050", resumeDate: "2026-08-01", ratio: 4)]
        let rate = try XCTUnwrap(DividendMetrics.payoutRate(events, price: 20, priceDate: "2027-02-01", today: "2027-02-01", splits: split))
        XCTAssertEqual(rate.total, (4.75 + 3.88) / 8, accuracy: 1e-12)
        XCTAssertEqual(rate.count, 2)
        // A split after today changes nothing yet.
        XCTAssertEqual(try XCTUnwrap(DividendMetrics.payoutRate(events, price: 150, priceDate: "2026-12-17", today: "2026-12-17", splits: split)).total, 8.63, accuracy: 1e-12)
        // 0050: 2.7 per old unit on 2025-01-17, split 1 into 4 on 2025-06-18.
        let old = [DividendEvent(symbol: "0050", exDate: "2025-01-17", cash: 2.7)]
        XCTAssertEqual(try XCTUnwrap(DividendMetrics.payoutRate(old, price: 50, priceDate: "2025-12-31", today: "2025-12-31", splits: splits)).total, 0.675, accuracy: 1e-12)
        // An ex-date on the resume day is already per new unit.
        let onTheDay = [DividendEvent(symbol: "0050", exDate: "2025-06-18", cash: 1)]
        XCTAssertEqual(try XCTUnwrap(DividendMetrics.payoutRate(onTheDay, price: 50, priceDate: "2025-12-31", today: "2025-12-31", splits: splits)).total, 1, accuracy: 1e-12)
        XCTAssertEqual(SplitAdjust.units("0050", after: "2025-06-18", splits: splits, today: "2025-12-31"), 1)
        XCTAssertEqual(SplitAdjust.units("0050", after: "2025-06-17", splits: splits + splits, today: "2025-12-31"), 4, "The same split twice counts once")
    }

    func testTrailingAmountDividesAmountsAnnouncedBeforeASplit() throws {
        let record = OfficialDividends(sources: ["since": "2025-06-01"],
                                       events: ["006208": [OfficialDistribution(ex: "2026-11-17", pay: "", amount: 3.88),
                                                           OfficialDistribution(ex: "2026-07-16", pay: "", amount: 4.75)]])
        let split = [SplitEvent(symbol: "006208", resumeDate: "2027-01-20", ratio: 8)]
        let later = Date(timeIntervalSince1970: 1_801_454_400) // 2027-02-01 12:00 in Taipei
        let now = Date(timeIntervalSince1970: 1_797_480_000) // 2026-12-17 12:00 in Taipei
        XCTAssertEqual(DataChecks.day(later), "2027-02-01")
        XCTAssertEqual(DataChecks.day(now), "2026-12-17")
        XCTAssertEqual(try XCTUnwrap(record.trailingAmount("006208", now: later, splits: split)), (3.88 + 4.75) / 8, accuracy: 1e-12)
        XCTAssertEqual(try XCTUnwrap(record.trailingAmount("006208", now: now, splits: split)), 8.63, accuracy: 1e-12)
        XCTAssertEqual(try XCTUnwrap(record.trailingAmount("006208", now: later)), 8.63, accuracy: 1e-12)
    }
}
