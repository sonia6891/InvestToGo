import UserNotifications
import XCTest
@testable import ETFToGo

final class NotificationRouterTests: XCTestCase {
    /// The app's own reminders show as a banner while the app is open: 到價提醒, 扣款日提醒, 配息入帳提醒 and 除息提醒.
    func testPresentation() {
        XCTAssertEqual(NotificationRouter.presentation(for: "price-alert-1"), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: "dca-reminder-2026-12"), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: "dca-reminder-eve-2026-12"), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: "dividend-ABC"), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: ExDividendReminders.prefix + "2026-12-18"), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: YearlyRenewalReminder.id), [.banner, .list, .sound])
        XCTAssertEqual(NotificationRouter.presentation(for: "someone-else"), [])
    }

    func testRoute() {
        XCTAssertTrue(NotificationRouter.wantsQuickDCA(["route": "quickDCA"]))
        XCTAssertFalse(NotificationRouter.wantsQuickDCA(["route": "other"]))
        XCTAssertFalse(NotificationRouter.wantsQuickDCA([:]))
    }

    /// PRICE-ALERT-TAP: a tapped 到價提醒 opens its list; other taps ask for no screen.
    func testScreenRoutes() {
        XCTAssertEqual(NotificationRouter.route(["route": "priceAlerts"]), .priceAlerts)
        XCTAssertEqual(NotificationRouter.route(["route": "dividendCalendar"]), .dividendCalendar)
        XCTAssertNil(NotificationRouter.route(["route": "quickDCA"]), "記一筆 is opened by the lobby itself")
        XCTAssertNil(NotificationRouter.route(["route": "elsewhere"]))
        XCTAssertNil(NotificationRouter.route([:]))
    }

    /// EXDATE-REMINDER: a tapped 除息提醒 opens 配息行事曆, under 配息 (not 工具) so one step back is 配息.
    func testExDividendReminderOpensTheCalendarUnderDividends() {
        XCTAssertEqual(ExDividendReminders.userInfo, ["route": "dividendCalendar"])
        XCTAssertEqual(NotificationRouter.route(ExDividendReminders.userInfo), .dividendCalendar, "What the note carries is what the tap reads")
        XCTAssertFalse(NotificationRouter.wantsQuickDCA(ExDividendReminders.userInfo))
        XCTAssertEqual(AppRoute.dividendCalendar.notificationFeature, .dividends)
        XCTAssertEqual(AppRoute.priceAlerts.notificationFeature, .tools)
    }

    /// A tapped 年繳續訂提醒 opens 會員, where 管理訂閱 is.
    func testYearlyRenewalReminderOpensMember() {
        XCTAssertEqual(NotificationRouter.route(YearlyRenewalReminder.userInfo), .member)
        XCTAssertFalse(NotificationRouter.wantsQuickDCA(YearlyRenewalReminder.userInfo))
        XCTAssertEqual(AppRoute.member.notificationFeature, .tools)
    }

    func testPriceAlertCarriesItsRoute() {
        let alert = PriceAlert(symbol: "0050", above: true, price: 200)
        let info = PriceAlertMonitor.userInfo(for: alert)
        XCTAssertEqual(info, ["route": "priceAlerts", "symbol": "0050"])
        XCTAssertEqual(NotificationRouter.route(info), .priceAlerts, "What the alert carries is what the tap reads")
        XCTAssertFalse(NotificationRouter.wantsQuickDCA(info))
    }

    /// A reminder tapped after the month was logged lands on the lobby without the sheet (QUICKDCA M1); 記一筆 tapped by
    /// hand always opens it.
    func testLoggedMonthDropsOnlyReminderRequests() {
        XCTAssertTrue(QuickDCARoute.skipsLogged(fromReminder: true, logged: true))
        XCTAssertFalse(QuickDCARoute.skipsLogged(fromReminder: true, logged: false))
        XCTAssertFalse(QuickDCARoute.skipsLogged(fromReminder: false, logged: true))
        XCTAssertFalse(QuickDCARoute.skipsLogged(fromReminder: false, logged: false))
    }
}
