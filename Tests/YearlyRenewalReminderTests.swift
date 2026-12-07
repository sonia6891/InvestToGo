import XCTest
@testable import ETFToGo

/// 年繳續訂提醒: 09:00 seven days before a plan renews into a yearly one (docs/2026-12-07-membership-pricing.md).
final class YearlyRenewalReminderTests: XCTestCase {
    private var calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Taipei")!
        return calendar
    }()

    private func date(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 0, _ minute: Int = 0) -> Date {
        calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))!
    }

    func testSevenDaysBeforeAtNine() throws {
        let renewal = YearlyRenewalReminder.Renewal(product: MembershipProducts.pocketYearly, date: date(2027, 12, 15, 20, 30))
        let request = try XCTUnwrap(YearlyRenewalReminder.plan(renewal, now: date(2026, 12, 15), calendar: calendar))
        XCTAssertEqual(request.fire.year, 2027)
        XCTAssertEqual(request.fire.month, 12)
        XCTAssertEqual(request.fire.day, 8)
        XCTAssertEqual(request.fire.hour, 9)
        XCTAssertEqual(request.fire.minute, 0)
        XCTAssertEqual(request.title, "年繳方案 7 天後自動續訂")
        XCTAssertEqual(request.body, "你的怪獸會員年繳會在 12/15 自動續訂一年。不想續訂的話，請在 12/14 前到「會員」按「管理訂閱」取消；要繼續用就不用做任何事。")
    }

    func testTheAIPlanIsNamed() throws {
        let renewal = YearlyRenewalReminder.Renewal(product: MembershipProducts.aiYearly, date: date(2027, 3, 2, 10))
        let request = try XCTUnwrap(YearlyRenewalReminder.plan(renewal, now: date(2026, 12, 15), calendar: calendar))
        XCTAssertEqual(request.fire.month, 2)
        XCTAssertEqual(request.fire.day, 23)
        XCTAssertTrue(request.body.hasPrefix("你的會員＋AI年繳會在 3/2 "), request.body)
        XCTAssertTrue(request.body.contains("請在 3/1 前"), "The day before: the App Store charges within the last 24 hours")
    }

    func testNothingForAMonthlyRenewal() {
        for product in [MembershipProducts.pocketMonthly, MembershipProducts.aiMonthly] {
            let renewal = YearlyRenewalReminder.Renewal(product: product, date: date(2027, 1, 15))
            XCTAssertNil(YearlyRenewalReminder.plan(renewal, now: date(2026, 12, 15), calendar: calendar), product)
        }
        XCTAssertNil(YearlyRenewalReminder.plan(nil, now: date(2026, 12, 15), calendar: calendar))
    }

    /// Less than 7 days to go, the time has passed: no late note.
    func testNothingOnceTheDayHasPassed() {
        let renewal = YearlyRenewalReminder.Renewal(product: MembershipProducts.pocketYearly, date: date(2026, 12, 20, 12))
        XCTAssertNil(YearlyRenewalReminder.plan(renewal, now: date(2026, 12, 13, 9, 1), calendar: calendar))
        XCTAssertNotNil(YearlyRenewalReminder.plan(renewal, now: date(2026, 12, 13, 8, 59), calendar: calendar))
    }

    func testPickTakesTheSoonestYearlyRenewal() {
        let monthly = YearlyRenewalReminder.Renewal(product: MembershipProducts.pocketMonthly, date: date(2027, 1, 1))
        let later = YearlyRenewalReminder.Renewal(product: MembershipProducts.aiYearly, date: date(2027, 6, 1))
        let sooner = YearlyRenewalReminder.Renewal(product: MembershipProducts.pocketYearly, date: date(2027, 3, 1))
        XCTAssertEqual(YearlyRenewalReminder.pick([monthly, later, sooner]), sooner)
        XCTAssertNil(YearlyRenewalReminder.pick([monthly]))
        XCTAssertNil(YearlyRenewalReminder.pick([]))
    }
}
