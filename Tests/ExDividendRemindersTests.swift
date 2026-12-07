import XCTest
@testable import ETFToGo

/// 除息提醒 and 配息入帳提醒: which ex-days are planned, when they fire, what the lock screen may show, and the
/// budget they share under iOS's 64 pending notifications.
final class ExDividendRemindersTests: XCTestCase {
    private let calendar = GameRules.taipei
    private var now: Date { calendar.date(from: DateComponents(year: 2026, month: 12, day: 6, hour: 12))! }
    private let suite = "ExDividendRemindersTests"
    private var defaults: UserDefaults!

    override func setUp() {
        super.setUp()
        UserDefaults().removePersistentDomain(forName: suite)
        defaults = UserDefaults(suiteName: suite)
    }
    override func tearDown() {
        UserDefaults().removePersistentDomain(forName: suite)
        super.tearDown()
    }

    private func official(_ events: [String: [OfficialDistribution]]) -> OfficialDividends {
        var record = OfficialDividends()
        record.events = events
        return record
    }

    // MARK: Which ex-days

    func testHeldAndWatchedFundsOnlyAndOnlyUpcoming() {
        let record = official([
            "0050": [OfficialDistribution(ex: "2026-12-01", pay: "", amount: 1), OfficialDistribution(ex: "2026-12-18", pay: "", amount: 1.5)],
            "0056": [OfficialDistribution(ex: "2026-12-20", pay: "", amount: 0.8)],
            "00878": [OfficialDistribution(ex: "2026-12-19", pay: "", amount: 0.5)],
        ])
        let events = ExDividendReminders.events(official: record, symbols: ["0050", "0056"], recorded: [], today: "2026-12-06")
        XCTAssertEqual(events, [ExDividendEvent(symbol: "0050", ex: "2026-12-18", amount: 1.5),
                                ExDividendEvent(symbol: "0056", ex: "2026-12-20", amount: 0.8)],
                       "Past ex-days and funds neither held nor watched are left out; nearest first")
    }

    func testRecordedExDayIsNotRemindedAgainAndRepeatsCollapse() {
        let ex = calendar.date(from: DateComponents(year: 2026, month: 12, day: 18))!
        let recorded = [Dividend(symbol: "0050", date: ex.addingTimeInterval(86_400 * 20), amount: 1000, status: .announced, exDate: ex)]
        let record = official([
            "0050": [OfficialDistribution(ex: "2026-12-18", pay: "", amount: 1.5)],
            "0056": [OfficialDistribution(ex: "2026-12-20", pay: "", amount: 0.8), OfficialDistribution(ex: "2026-12-20", pay: "2027-01-10", amount: 0.8)],
        ])
        let events = ExDividendReminders.events(official: record, symbols: ["0050", "0056"], recorded: recorded, today: "2026-12-06")
        XCTAssertEqual(events.map(\.symbol), ["0056"], "An ex-day already in the records has its payment-day reminder instead")
        XCTAssertEqual(events.count, 1, "The same ex-day listed twice is one reminder")
    }

    func testSymbolsAreHoldingsAndWatchlist() {
        var portfolio = Portfolio()
        portfolio.holdings = [Holding(symbol: "0050", name: "測試", shares: 100, unitCost: 10, broker: "", strategy: .saving)]
        portfolio.favorites = ["00878", "0050"]
        XCTAssertEqual(ExDividendReminders.symbols(portfolio), ["0050", "00878"])
    }

    // MARK: When

    func testFiresTheDayBeforeAtNine() {
        let parts = ExDividendReminders.fireParts(ex: "2026-12-01", calendar: calendar)
        XCTAssertEqual(parts?.year, 2026)
        XCTAssertEqual(parts?.month, 11)
        XCTAssertEqual(parts?.day, 30, "The day before, across a month's end")
        XCTAssertEqual(parts?.hour, 9)
        XCTAssertNil(ExDividendReminders.fireParts(ex: "not-a-day", calendar: calendar))
    }

    func testPlanGroupsADayLeavesOutPassedTimesAndKeepsTheCap() {
        let events = [
            ExDividendEvent(symbol: "0050", ex: "2026-12-06", amount: 1),   // fired yesterday: gone
            ExDividendEvent(symbol: "0050", ex: "2026-12-18", amount: 1.5),
            ExDividendEvent(symbol: "0056", ex: "2026-12-18", amount: 0.8),
            ExDividendEvent(symbol: "00878", ex: "2026-12-19", amount: nil),
        ]
        let plan = ExDividendReminders.plan(events, now: now, calendar: calendar, showAmount: true, locked: false)
        XCTAssertEqual(plan.map(\.id), ["exdiv-2026-12-18", "exdiv-2026-12-19"])
        XCTAssertEqual(plan.first?.symbols, ["0050", "0056"], "Two funds going ex on one day share one notification")
        XCTAssertEqual(plan.first?.fire.day, 17)
        let capped = ExDividendReminders.plan(events, now: now, calendar: calendar, showAmount: true, locked: false, limit: 1)
        XCTAssertEqual(capped.map(\.id), ["exdiv-2026-12-18"], "The nearest days first")
    }

    func testPrefixIsNotClearedByThePaymentReminders() {
        XCTAssertFalse(ExDividendReminders.prefix.hasPrefix("dividend-"), "DividendReminders.clear() removes every \"dividend-\" request")
        XCTAssertFalse(ExDividendReminders.prefix.hasPrefix("dca-reminder"))
    }

    // MARK: What the lock screen shows

    func testContentFollowsShowAmountAndAppLock() {
        let group = [ExDividendEvent(symbol: "0050", ex: "2026-12-18", amount: 1.5), ExDividendEvent(symbol: "0056", ex: "2026-12-18", amount: 0.8)]
        let shown = ExDividendReminders.content(group, ex: "2026-12-18", showAmount: true, locked: false)
        XCTAssertEqual(shown.title, "0050、0056 明天除息")
        XCTAssertTrue(shown.body.contains("12/18"))
        XCTAssertTrue(shown.body.contains("0050 \(decimal(1.5)) 元"), shown.body)

        let quiet = ExDividendReminders.content(group, ex: "2026-12-18", showAmount: false, locked: false)
        XCTAssertEqual(quiet.title, "0050、0056 明天除息")
        XCTAssertFalse(quiet.body.contains("元"), "No amounts with 「通知顯示金額」 off: \(quiet.body)")

        let locked = ExDividendReminders.content(group, ex: "2026-12-18", showAmount: true, locked: true)
        XCTAssertFalse(locked.title.contains("0050") || locked.body.contains("0050"), "App 上鎖: no codes")
        XCTAssertFalse(locked.body.contains("元"), "App 上鎖: no amounts")
        for text in [shown.body, quiet.body, locked.body] {
            XCTAssertFalse(text.contains("買") || text.contains("賣"), "Facts only, no buying or selling advice: \(text)")
        }
    }

    func testPrivacyReadsTheSwitches() {
        XCTAssertTrue(ExDividendReminders.privacy(defaults).showAmount, "「通知顯示金額」 is on until turned off")
        XCTAssertFalse(ExDividendReminders.privacy(defaults).locked)
        defaults.set(false, forKey: DCAReminders.showAmountKey)
        defaults.set(true, forKey: AppLock.onKey)
        XCTAssertFalse(ExDividendReminders.privacy(defaults).showAmount)
        XCTAssertTrue(ExDividendReminders.privacy(defaults).locked)
    }

    // MARK: 配息入帳提醒

    func testPaymentReminderBodyLeavesTheAmountOutUnlessAllowed() {
        let quiet = DividendReminders.content(symbol: "0050", status: .announced, amount: 1234, showAmount: false, locked: false)
        XCTAssertEqual(quiet.body, "0050 已公告配息預計今天入帳，確認後在配息明細按「我已確認入帳」。")
        let shown = DividendReminders.content(symbol: "0050", status: .announced, amount: 1234, showAmount: true, locked: false)
        XCTAssertTrue(shown.body.contains(money(1234)), shown.body)
        let locked = DividendReminders.content(symbol: "0050", status: .estimated, amount: 1234, showAmount: true, locked: true)
        XCTAssertFalse(locked.body.contains(money(1234)), "App 上鎖 hides the amount: \(locked.body)")
        XCTAssertFalse(locked.title.contains("0050") || locked.body.contains("0050"), "and the code")
    }

    func testSignatureChangesWithWhatTheScheduleDependsOn() {
        let day = calendar.date(from: DateComponents(year: 2026, month: 12, day: 20))!
        var item = Dividend(symbol: "0050", date: day, amount: 1000, status: .announced)
        let before = DividendReminders.signature([item], defaults: defaults)
        item.amount = 1200
        XCTAssertNotEqual(DividendReminders.signature([item], defaults: defaults), before, "A changed amount writes the reminder again")
        defaults.set(true, forKey: AppLock.onKey)
        XCTAssertNotEqual(DividendReminders.signature([item], defaults: defaults), DividendReminders.signature([item], defaults: UserDefaults(suiteName: suite + ".other")!))
        UserDefaults().removePersistentDomain(forName: suite + ".other")
    }

    // MARK: Budget

    func testBothDividendRemindersStayInsideTheSharedBudget() {
        XCTAssertEqual(DividendReminders.paymentLimit(exOn: false), DividendReminders.limit)
        XCTAssertEqual(DividendReminders.paymentLimit(exOn: true) + ExDividendReminders.limit, DividendReminders.limit)
        XCTAssertGreaterThan(DividendReminders.paymentLimit(exOn: true), 0)
        XCTAssertLessThanOrEqual(DividendReminders.limit + 24 + 1, 64,
                                 "With the debit-day reminders' 24 and 年繳續訂提醒, under iOS's 64")
    }
}
