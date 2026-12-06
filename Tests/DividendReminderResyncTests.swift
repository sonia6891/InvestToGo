import XCTest
@testable import ETFToGo

/// DIV-REMINDER-RESYNC: the root view schedules 配息入帳提醒 and 除息提醒 again whenever what they depend on changes
/// (`.task(id:)` over these signatures). An edit that moves a payment day, changes a status or an amount, or a new or
/// moved announcement must change the signature, or the phone keeps reminding of the old day; nothing changed must
/// keep it, so the schedule is not rebuilt on every redraw.
final class DividendReminderResyncTests: XCTestCase {
    private var suite = ""
    private var defaults: UserDefaults!

    override func setUp() {
        suite = "dividend-resync-\(UUID().uuidString)"
        defaults = UserDefaults(suiteName: suite)
    }

    override func tearDown() {
        defaults.removePersistentDomain(forName: suite)
    }

    private func day(_ offset: Int) -> Date { Date().addingTimeInterval(Double(offset) * 86_400) }

    func testPaymentSignatureFollowsTheDayStatusAndAmount() {
        let base = Dividend(symbol: "00878", date: day(10), amount: 1500, status: .announced)
        let before = DividendReminders.signature([base], defaults: defaults)
        XCTAssertEqual(DividendReminders.signature([base], defaults: defaults), before, "Nothing changed: the same schedule")
        var moved = base
        moved.date = day(12)
        var estimated = base
        estimated.status = .estimated
        var bigger = base
        bigger.amount = 1600
        for changed in [moved, estimated, bigger] {
            XCTAssertNotEqual(DividendReminders.signature([changed], defaults: defaults), before)
        }
        var paid = base
        paid.status = .paid
        XCTAssertEqual(DividendReminders.signature([paid], defaults: defaults), DividendReminders.signature([], defaults: defaults),
                       "A record marked received leaves the schedule")
        XCTAssertNotEqual(DividendReminders.signature([paid], defaults: defaults), before)
    }

    func testPaymentSignatureFollowsTheSwitches() {
        let records = [Dividend(symbol: "0050", date: day(5), amount: 800, status: .announced)]
        let off = DividendReminders.signature(records, defaults: defaults)
        defaults.set(true, forKey: DividendReminders.key)
        let on = DividendReminders.signature(records, defaults: defaults)
        XCTAssertNotEqual(on, off, "Turning 配息入帳提醒 on schedules them")
        defaults.set(true, forKey: ExDividendReminders.key)
        XCTAssertNotEqual(DividendReminders.signature(records, defaults: defaults), on, "除息提醒 takes a share of the reminders")
    }

    func testExDaySignatureFollowsTheAnnouncements() {
        var portfolio = Portfolio()
        portfolio.holdings = [Holding(symbol: "00878", name: "國泰永續高股息", shares: 1000, unitCost: 20, broker: "", strategy: .income)]
        var official = OfficialDividends()
        let ex = DataChecks.day(day(9))
        official.events["00878"] = [OfficialDistribution(ex: ex, pay: "", amount: nil)]
        let pending = ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults)
        XCTAssertEqual(ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults), pending)

        official.events["00878"] = [OfficialDistribution(ex: ex, pay: "", amount: 0.5)]
        let priced = ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults)
        XCTAssertNotEqual(priced, pending, "An amount announced later changes the reminder's words")

        official.events["00878"] = [OfficialDistribution(ex: DataChecks.day(day(11)), pay: "", amount: 0.5)]
        let moved = ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults)
        XCTAssertNotEqual(moved, priced, "A moved ex-day")

        defaults.set(true, forKey: ExDividendReminders.key)
        XCTAssertNotEqual(ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults), moved,
                          "Turning 除息提醒 on schedules them")
    }

    func testExDaySignatureFollowsTheHeldCodes() {
        var official = OfficialDividends()
        official.events["0056"] = [OfficialDistribution(ex: DataChecks.day(day(7)), pay: "", amount: 0.8)]
        var portfolio = Portfolio()
        let none = ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults)
        portfolio.holdings = [Holding(symbol: "0056", name: "元大高股息", shares: 1000, unitCost: 30, broker: "", strategy: .income)]
        XCTAssertNotEqual(ExDividendReminders.signature(official: official, portfolio: portfolio, defaults: defaults), none,
                          "A newly held code's ex-day joins the schedule")
    }
}
