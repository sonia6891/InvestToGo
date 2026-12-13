import XCTest
@testable import ETFToGo

/// 年底限定｜新訂戶首月半價 (使用者 2026-12-13, `HolidayIntroNotice`): when the lobby card and the 通知中心 line show, and
/// what they say. `now` is always given, so the tests do not depend on today's date.
final class HolidayIntroNoticeTests: XCTestCase {
    private let regular = MemberPage.Quote(display: "NT$150", price: 150, currency: "TWD", period: "月")
    private let half = MemberPage.IntroOffer(display: "NT$75", mode: .payAsYouGo, months: 1, periodCount: 1, price: 75)

    private func taipei(_ year: Int, _ month: Int, _ day: Int, _ hour: Int = 0, _ minute: Int = 0, _ second: Int = 0) -> Date {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Taipei")!
        return calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute, second: second))!
    }

    private func notice(now: Date, dismissed: String = "", member: Bool = false, regular: MemberPage.Quote? = nil,
                        offer: MemberPage.IntroOffer?? = nil, eligible: Bool = true) -> HolidayIntroNotice? {
        // nil: the half-price offer; `.some(nil)`: no offer at all.
        let chosen: MemberPage.IntroOffer?
        if let offer { chosen = offer } else { chosen = half }
        return HolidayIntroNotice.of(now: now, dismissed: dismissed, member: member, regular: regular ?? self.regular,
                                     offer: chosen, eligible: eligible)
    }

    // MARK: Inside the window

    func testShowsInsideTheWindowWithTheAppStorePrices() {
        let shown = notice(now: taipei(2026, 12, 13, 10))
        XCTAssertEqual(shown?.title, "年底限定｜新訂戶首月半價")
        XCTAssertEqual(shown?.line, "怪獸會員第一個月 NT$75，之後每月 NT$150")
        XCTAssertNotNil(notice(now: taipei(2026, 12, 25, 20)), "Christmas Day")
        XCTAssertNotNil(notice(now: taipei(2026, 12, 31, 23, 59, 59)), "The last second of 12/31 in Taiwan")
    }

    /// The prices are the App Store's: other amounts are said as given, never the ones written in the app.
    func testUsesWhateverPricesTheAppStoreGives() {
        let dollars = MemberPage.Quote(display: "$4.99", price: Decimal(string: "4.99")!, currency: "USD", period: "月")
        let offer = MemberPage.IntroOffer(display: "$2.49", mode: .payAsYouGo, months: 1, periodCount: 1, price: Decimal(string: "2.49")!)
        let shown = notice(now: taipei(2026, 12, 20), regular: dollars, offer: offer)
        XCTAssertEqual(shown?.line, "怪獸會員第一個月 $2.49，之後每月 $4.99")
        XCTAssertEqual(shown?.title, "年底限定｜新訂戶首月優惠", "Not exactly half: no 「半價」")
    }

    func testAnOfferOverSeveralMonthsIsNotCalledHalfPrice() {
        let three = MemberPage.IntroOffer(display: "NT$75", mode: .payAsYouGo, months: 1, periodCount: 3, price: 75)
        let shown = notice(now: taipei(2026, 12, 20), offer: three)
        XCTAssertEqual(shown?.title, "年底限定｜新訂戶優惠")
        XCTAssertEqual(shown?.line, "怪獸會員前 3 個月每月 NT$75，之後每月 NT$150")
    }

    // MARK: After 12/31

    func testEndsAtTheEndOfDecember31InTaiwan() {
        XCTAssertEqual(HolidayIntroNotice.end, taipei(2027, 1, 1))
        XCTAssertNil(notice(now: taipei(2027, 1, 1)), "Midnight of 1/1 in Taiwan is past the end")
        XCTAssertNil(notice(now: taipei(2027, 1, 15)))
        XCTAssertNil(notice(now: taipei(2027, 12, 20)), "Not again next December")
        // 2026-12-31 16:30 UTC is already 2027-01-01 00:30 in Taiwan.
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        let lateUTC = utc.date(from: DateComponents(year: 2026, month: 12, day: 31, hour: 16, minute: 30))!
        XCTAssertNil(notice(now: lateUTC), "Judged in Taiwan time, not the phone's")
    }

    // MARK: Dismissed

    func testTheCloseButtonHidesItForThisCampaignOnly() {
        let now = taipei(2026, 12, 20)
        XCTAssertNil(notice(now: now, dismissed: HolidayIntroNotice.campaign))
        XCTAssertTrue(HolidayIntroNotice.dismissed(HolidayIntroNotice.campaign))
        XCTAssertFalse(HolidayIntroNotice.dismissed(""))
        XCTAssertNotNil(notice(now: now, dismissed: "xmas-2025"), "A dismissal from another campaign does not count")
    }

    // MARK: Member

    func testNeverForSomeoneWhoHoldsAPlan() {
        XCTAssertNil(notice(now: taipei(2026, 12, 20), member: true))
    }

    // MARK: Not eligible

    func testNeverWhenTheAppStoreSaysTheyCannotTakeIt() {
        XCTAssertNil(notice(now: taipei(2026, 12, 20), eligible: false))
    }

    // MARK: No offer

    func testNeverWithoutAnOfferThePlanPageWouldShow() {
        let now = taipei(2026, 12, 20)
        XCTAssertNil(notice(now: now, offer: .some(nil)), "No introductory offer")
        let trial = MemberPage.IntroOffer(display: "NT$0", mode: .freeTrial, months: 1, periodCount: 1, price: 0)
        XCTAssertNil(notice(now: now, offer: trial), "A free trial is not this campaign")
        let upFront = MemberPage.IntroOffer(display: "NT$200", mode: .payUpFront, months: 3, periodCount: 1, price: 200)
        XCTAssertNil(notice(now: now, offer: upFront), "Nor a price paid up front")
        XCTAssertNil(HolidayIntroNotice.of(now: now, dismissed: "", member: false, regular: nil, offer: half, eligible: true),
                     "No price from the App Store yet")
        let yearly = MemberPage.Quote(display: "NT$1,290", price: 1290, currency: "TWD", period: "年")
        XCTAssertNil(notice(now: now, regular: yearly), "Never on a yearly plan")
    }

    // MARK: The store pictures

    func testDemoOffersMatchTheStorePictures() {
        let id = HolidayIntroNotice.product
        let shown = HolidayIntroNotice.words(regular: MemberPage.demoQuotes[id], offer: MemberPage.demoIntros[id], eligible: true)
        XCTAssertEqual(shown?.title, "年底限定｜新訂戶首月半價")
        XCTAssertEqual(shown?.line, "怪獸會員第一個月 NT$75，之後每月 NT$150")
        XCTAssertTrue(HolidayIntroNotice.demo(from: ["--ui-testing", "--demo-xmas"]))
        XCTAssertFalse(HolidayIntroNotice.demo(from: ["--demo-xmas"]), "Never without --ui-testing")
    }

    /// `--ui-testing --reset` forgets a ✕ from an earlier UI test; nothing else does.
    func testUITestResetForgetsTheDismissal() {
        let defaults = UserDefaults(suiteName: "HolidayIntroNoticeTests")!
        defaults.removePersistentDomain(forName: "HolidayIntroNoticeTests")
        defaults.set(HolidayIntroNotice.campaign, forKey: HolidayIntroNotice.dismissedKey)
        HolidayIntroNotice.reset(["--reset"], defaults: defaults)
        XCTAssertEqual(defaults.string(forKey: HolidayIntroNotice.dismissedKey), HolidayIntroNotice.campaign, "Never on a real launch")
        HolidayIntroNotice.reset(["--ui-testing", "--reset"], defaults: defaults)
        XCTAssertNil(defaults.string(forKey: HolidayIntroNotice.dismissedKey))
    }

    /// A UI-test launch without `--demo-xmas` never shows it, whatever StoreKit says.
    @MainActor func testPlainLaunchesNeverShowIt() {
        let now = taipei(2026, 12, 20)
        XCTAssertNil(HolidayIntroNotice.current(MembershipStore.shared, now: now, dismissed: "", arguments: ["--ui-testing"]))
        XCTAssertNil(HolidayIntroNotice.current(MembershipStore.shared, now: now, dismissed: "",
                                                arguments: ["--ui-testing", "--demo-store", "--demo-intro"]))
    }
}
