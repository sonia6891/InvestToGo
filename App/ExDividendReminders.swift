import Foundation
import UserNotifications

/// One official ex-dividend day of a fund the user holds or watches (自選), as `ExDividendReminders` plans it.
struct ExDividendEvent: Equatable {
    var symbol: String
    /// The ex-dividend day, "yyyy-MM-dd" (Taipei), as the official record writes it.
    var ex: String
    /// Cash per unit, when the notice gave it.
    var amount: Double?
}

/// One pending notification: every fund going ex on the same day shares one, so a busy week does not flood the
/// lock screen and the 64-request budget lasts longer.
struct ExDividendReminderRequest: Equatable {
    var id: String
    var ex: String
    var symbols: [String]
    /// The day before the ex-dividend day at 09:00, in the calendar the plan was made with.
    var fire: DateComponents
    var title: String
    var body: String
}

/// 除息提醒 (提醒中心): a 09:00 note the day before an official ex-dividend day of a fund the user holds or watches.
/// It is separate from the payment-day reminder (`DividendReminders`, prefix "dividend-"), whose `clear()` must never
/// remove these, so the prefix does not start with "dividend-". An ex-day the user has already recorded is skipped:
/// that distribution is already in the records and its payment day has its own reminder.
/// What the lock screen shows follows 「通知顯示金額」 and App 上鎖: with the lock on, neither codes nor amounts.
enum ExDividendReminders {
    static let key = "exDividendReminders"
    static let prefix = "exdiv-"
    /// Its share of the dividend reminders' 39 (`DividendReminders.limit`); the payment-day reminders take the rest
    /// while this one is on, so both together stay under iOS's 64 with the DCA reminders' 24 and 年繳續訂提醒.
    static let limit = 16
    static let hour = 9
    /// What a tapped 除息提醒 carries: `NotificationRouter.route` reads it and the root view opens 配息行事曆 under 配息,
    /// where the day the note is about can be seen.
    static let userInfo: [String: String] = ["route": "dividendCalendar"]

    // MARK: Planning (pure, unit-tested)

    /// Upcoming official ex-days (after `today`) of `symbols`, oldest first, without ex-days already recorded for that
    /// code and without repeats.
    static func events(official: OfficialDividends, symbols: Set<String>, recorded: [Dividend], today: String) -> [ExDividendEvent] {
        var seen = Set<String>()
        var result: [ExDividendEvent] = []
        for symbol in symbols.sorted() {
            for event in official.list(symbol) where event.ex > today {
                let key = symbol + "|" + event.ex
                guard !seen.contains(key) else { continue }
                seen.insert(key)
                let known = recorded.contains { $0.symbol == symbol && $0.exDate.map(DataChecks.day) == event.ex }
                if !known { result.append(ExDividendEvent(symbol: symbol, ex: event.ex, amount: event.amount)) }
            }
        }
        return result.sorted { ($0.ex, $0.symbol) < ($1.ex, $1.symbol) }
    }

    /// The funds the reminder is for: every holding's code and every 自選 code.
    static func symbols(_ portfolio: Portfolio) -> Set<String> {
        Set(portfolio.holdings.map(\.symbol)).union(portfolio.favorites)
    }

    /// One request per ex-day, fired the day before at 09:00; days whose time has passed are left out, and at most
    /// `limit` are planned (the nearest first).
    static func plan(_ events: [ExDividendEvent], now: Date, calendar: Calendar = .phone, showAmount: Bool, locked: Bool,
                     limit: Int = ExDividendReminders.limit) -> [ExDividendReminderRequest] {
        let days = Dictionary(grouping: events, by: \.ex)
        var result: [ExDividendReminderRequest] = []
        for ex in days.keys.sorted() where result.count < limit {
            guard let group = days[ex], !group.isEmpty, let fire = fireParts(ex: ex, calendar: calendar),
                  let at = calendar.date(from: fire), at > now else { continue }
            let text = content(group, ex: ex, showAmount: showAmount, locked: locked)
            result.append(ExDividendReminderRequest(id: prefix + ex, ex: ex, symbols: group.map(\.symbol), fire: fire,
                                                    title: text.title, body: text.body))
        }
        return result
    }

    /// The day before `ex` at 09:00, as calendar parts; nil for a day that does not parse.
    static func fireParts(ex: String, calendar: Calendar = .phone) -> DateComponents? {
        let parts = ex.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        guard let day = calendar.date(from: DateComponents(year: parts[0], month: parts[1], day: parts[2])),
              let before = calendar.date(byAdding: .day, value: -1, to: day) else { return nil }
        var fire = calendar.dateComponents([.year, .month, .day], from: before)
        fire.hour = hour
        fire.minute = 0
        return fire
    }

    /// The lock-screen text. Locked: no codes and no amounts. Otherwise the codes, and the per-unit amounts only
    /// when 「通知顯示金額」 is on. Facts only: nothing here says to buy, sell or prefer a fund.
    static func content(_ group: [ExDividendEvent], ex: String, showAmount: Bool, locked: Bool) -> (title: String, body: String) {
        let day = shortDay(ex)
        if locked {
            return ("明天有 ETF 除息", "你持有或自選的 ETF \(day) 除息，打開存股獸看看。")
        }
        let codes = group.map(\.symbol).joined(separator: "、")
        let priced: [String] = group.compactMap { item in
            guard let amount = item.amount, amount > 0 else { return nil }
            return "\(item.symbol) \(decimal(amount)) 元"
        }
        if showAmount, !priced.isEmpty {
            return ("\(codes) 明天除息", "\(day) 除息，已公告每單位配息：\(priced.joined(separator: "、"))。")
        }
        return ("\(codes) 明天除息", "\(day) 除息，配息內容可在存股獸查看。")
    }

    /// "12/18" from "2026-12-18".
    static func shortDay(_ ex: String) -> String {
        let parts = ex.split(separator: "-").compactMap { Int($0) }
        return parts.count == 3 ? "\(parts[1])/\(parts[2])" : ex
    }

    /// 「通知顯示金額」 (on unless turned off) and App 上鎖, as the notifications read them.
    static func privacy(_ defaults: UserDefaults = .standard) -> (showAmount: Bool, locked: Bool) {
        let show = defaults.object(forKey: DCAReminders.showAmountKey) == nil ? true : defaults.bool(forKey: DCAReminders.showAmountKey)
        return (show, defaults.bool(forKey: AppLock.onKey))
    }

    /// What the schedule depends on, for a `.task(id:)`: on or off, the privacy switches, and every upcoming ex-day.
    static func signature(official: OfficialDividends, portfolio: Portfolio, defaults: UserDefaults = .standard) -> String {
        let flags = privacy(defaults)
        let head = "\(defaults.bool(forKey: key))|\(flags.showAmount)|\(flags.locked)"
        let list = events(official: official, symbols: symbols(portfolio), recorded: portfolio.dividends, today: DataChecks.day())
        // In typed steps: `+` on an array literal with a map whose interpolation holds `??` is slow to type-check.
        let entries: [String] = list.map { (event: ExDividendEvent) -> String in
            let amount: String = event.amount.map(decimal) ?? "-"
            return "\(event.symbol)@\(event.ex)=\(amount)"
        }
        let parts: [String] = [head] + entries
        return parts.joined(separator: ";")
    }

    // MARK: Scheduling

    static func enabled(_ defaults: UserDefaults = .standard) -> Bool { defaults.bool(forKey: key) }

    static func syncIfEnabled(official: OfficialDividends, portfolio: Portfolio) async {
        guard enabled() else { return }
        await sync(official: official, portfolio: portfolio)
    }

    /// Makes the pending ex-day reminders match the plan: stale ones are removed and the planned ones (re)added under
    /// ids fixed by the day, so two overlapping runs end with the same set. Off: just removes them. Nothing happens in
    /// UI tests, which never meet the system's notifications.
    @discardableResult
    static func sync(official: OfficialDividends, portfolio: Portfolio, now: Date = Date()) async -> Int {
        guard !ProcessInfo.processInfo.arguments.contains("--ui-testing") else { return 0 }
        let defaults = UserDefaults.standard
        let flags = privacy(defaults)
        let planned: [ExDividendReminderRequest]
        if enabled(defaults) {
            let list = events(official: official, symbols: symbols(portfolio), recorded: portfolio.dividends, today: DataChecks.day(now))
            planned = plan(list, now: now, showAmount: flags.showAmount, locked: flags.locked)
        } else {
            planned = []
        }
        let center = UNUserNotificationCenter.current()
        let keep = Set(planned.map(\.id))
        let stale = await center.pendingNotificationRequests().map(\.identifier).filter { $0.hasPrefix(prefix) && !keep.contains($0) }
        if !stale.isEmpty { center.removePendingNotificationRequests(withIdentifiers: stale) }
        var added = 0
        for item in planned {
            let content = UNMutableNotificationContent()
            content.title = item.title
            content.body = item.body
            content.sound = .default
            content.userInfo = userInfo
            let request = UNNotificationRequest(identifier: item.id, content: content,
                                                trigger: UNCalendarNotificationTrigger(dateMatching: item.fire.reading(in: .phone), repeats: false))
            do { try await center.add(request); added += 1 } catch { continue }
        }
        return added
    }

    /// Removes every pending ex-day reminder (turned off, signed out, data cleared).
    static func clear() async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        let mine = pending.map(\.identifier).filter { $0.hasPrefix(prefix) }
        if !mine.isEmpty { center.removePendingNotificationRequests(withIdentifiers: mine) }
    }
}
