import Foundation
import UserNotifications

/// 年繳續訂提醒 (docs/2026-12-07-membership-pricing.md, 開始收費前:「保險起見，年費到期前 7 天在 App 裡提醒一次」;
/// 使用者 2026-12-08:「可以做」): one notification at 09:00, 7 days before a plan renews into a yearly one, saying when
/// it renews and where to cancel. None for a plan that will not renew (cancelled, lapsed, in billing retry) or that
/// renews into 月繳. It never asks for notification permission itself: with notifications off it simply is not added.
/// It takes one of iOS's 64 pending requests (`DividendReminders.limit` leaves room for it).
enum YearlyRenewalReminder {
    static let id = "membership-yearly-renewal"
    static let daysBefore = 7
    static let hour = 9
    /// A tapped reminder opens 會員, where 管理訂閱 is (`NotificationRouter.route`).
    static let userInfo: [String: String] = ["route": "member"]

    /// A renewal the App Store has scheduled: the product it renews into and when (the end of the current period).
    struct Renewal: Equatable {
        var product: String
        var date: Date
    }

    struct Request: Equatable {
        var fire: DateComponents
        var title: String
        var body: String
    }

    // MARK: Planning (pure, unit-tested)

    /// The renewal to remind of: the soonest of those into a yearly plan.
    static func pick(_ renewals: [Renewal]) -> Renewal? {
        renewals.filter { MembershipProducts.yearly.contains($0.product) }.min { $0.date < $1.date }
    }

    /// 09:00 on the day 7 days before the renewal, in `calendar`; nil when there is no yearly renewal or that time has
    /// passed (a renewal less than 7 days away gets no late note).
    static func plan(_ renewal: Renewal?, now: Date, calendar: Calendar = .phone) -> Request? {
        guard let renewal, MembershipProducts.yearly.contains(renewal.product),
              let day = calendar.date(byAdding: .day, value: -daysBefore, to: renewal.date) else { return nil }
        var fire = calendar.dateComponents([.year, .month, .day], from: day)
        fire.hour = hour
        fire.minute = 0
        guard let at = calendar.date(from: fire), at > now, at < renewal.date else { return nil }
        // The App Store charges within the 24 hours before the period ends, and turning renewal off only stops that
        // charge when done at least 24 hours before: so the last safe day to cancel is the day before.
        let renews = calendar.dateComponents([.month, .day], from: renewal.date)
        let cancelBy = calendar.dateComponents([.month, .day],
                                               from: calendar.date(byAdding: .day, value: -1, to: renewal.date) ?? renewal.date)
        let name = MembershipProducts.ai.contains(renewal.product) ? "會員＋AI" : "怪獸會員"
        return Request(fire: fire,
                       title: "年繳方案 \(daysBefore) 天後自動續訂",
                       body: "你的\(name)年繳會在 \(renews.month ?? 0)/\(renews.day ?? 0) 自動續訂一年。"
                           + "不想續訂的話，請在 \(cancelBy.month ?? 0)/\(cancelBy.day ?? 0) 前到「會員」按「管理訂閱」取消；"
                           + "要繼續用就不用做任何事。")
    }

    // MARK: Scheduling

    /// Puts the reminder in (replacing the one before), or takes it out when there is nothing to remind of or
    /// notifications are off. `current` says whether this run is still the newest read of the App Store's answer
    /// (`MembershipStore.readRenewals`): a run that waited while a newer one removed the reminder (a refund, a change
    /// to 月繳) must not put it back.
    @MainActor static func sync(_ renewal: Renewal?, now: Date = Date(), current: @MainActor () -> Bool = { true }) async {
        let center = UNUserNotificationCenter.current()
        guard let request = plan(renewal, now: now) else {
            center.removePendingNotificationRequests(withIdentifiers: [id])
            return
        }
        let status = await center.notificationSettings().authorizationStatus
        guard current() else { return }
        guard status == .authorized || status == .provisional || status == .ephemeral else {
            center.removePendingNotificationRequests(withIdentifiers: [id])
            return
        }
        let content = UNMutableNotificationContent()
        content.title = request.title
        content.body = request.body
        content.sound = .default
        content.userInfo = userInfo
        let trigger = UNCalendarNotificationTrigger(dateMatching: request.fire.reading(in: .phone), repeats: false)
        try? await center.add(UNNotificationRequest(identifier: id, content: content, trigger: trigger))
    }
}
