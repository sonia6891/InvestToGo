import Foundation

// 前 7 天全開，到期鎖住 (docs/superpowers/specs/2026-12-08-three-days-then-paywall-design.md, which replaced the free
// version of 2026-11-22-member-open-7-days-design.md; the owner, 2026-12-17: 7 days again instead of its 3, the rest as
// it is), after the meow-work app's hard paywall: every feature, every 怪獸會員 tool and every 外觀主題 is open for
// 7 × 24 h from the first open of the app on this phone; after them a non-member sees the plans and nothing else
// (`MembershipStore.paywalled`). The days are the app's own: no card, no store offer, nothing renews and nothing counts
// down by the second. This file holds the days and the notes; `MembershipStore` opens its one gate and locks the app
// with them, and the lobby shows them.

/// What is kept about the 7 days, in one Keychain item on this device only (never restored to another device, never
/// in an export): a reinstall reads the same start, so it never starts a new 7 days, and each note stays shown once.
/// The optional fields came later: a record kept without them decodes as before.
struct MemberOpenRecord: Codable, Equatable {
    /// The first open of the app on this phone: day 1.
    var start: Date
    /// When each note was shown, by `MemberOpenNote.rawValue`.
    var seen: [String: Date] = [:]
    /// The member tools opened during the 7 days, by `MemberFeature.rawValue` (`MemberOpenDays.noteUse`).
    var used: [String: Int] = [:]
    /// The latest moment the phone's clock has shown (written at most once an hour, and when the 7 days end): the days
    /// are judged at `max(now, latest)`, so a clock put back never opens them again.
    var latest: Date?
    /// This person has been a member on this phone (`quietForMember`).
    var wasMember: Bool?
    /// When the 外觀主題 worn at the end went back to 黑金 (`takeSkinBackAtEnd`): that take-off, and only that one, gets
    /// the 7 days' own notice.
    var skinBack: Date?
}

enum MemberOpenRead: Equatable {
    case found(MemberOpenRecord)
    case missing
    /// The Keychain cannot be read yet (a launch in the background before the phone's first unlock).
    case unreadable
}

/// Where the record is kept: the Keychain in the app, memory in tests.
protocol MemberOpenVault: AnyObject {
    func read() -> MemberOpenRead
    func save(_ record: MemberOpenRecord) throws
}

/// UI tests and unit tests: nothing is written to the simulator's Keychain. `record` survives as long as the object,
/// which is how a test stands in for a reinstall.
final class MemoryMemberOpenVault: MemberOpenVault {
    var record: MemberOpenRecord?
    /// Reads as `.unreadable` while true (a phone not yet unlocked since it started).
    var unreadable = false
    init(_ record: MemberOpenRecord? = nil) { self.record = record }
    func read() -> MemberOpenRead {
        if unreadable { return .unreadable }
        return record.map { .found($0) } ?? .missing
    }
    func save(_ record: MemberOpenRecord) throws { self.record = record }
}

/// The two notes, each shown once. After the 7 days there is no note: the app is behind the paywall.
enum MemberOpenNote: String, CaseIterable, Identifiable {
    /// The 7 days have started: when they end, that no card is bound and nothing is charged, that a plan is needed
    /// afterwards, and that every record stays.
    case day1
    /// The last day (`MemberOpenInfo.days`): from its end on, a plan is needed to go on. Its raw value is the old day-5
    /// note's, so a phone that has already seen that note is not shown this one again.
    case lastDay = "day5"
    var id: String { rawValue }
}

/// Where the 7 days stand at a moment.
struct MemberOpenInfo: Equatable {
    static let days = 7
    static let dayLength: TimeInterval = 86_400
    static let length: TimeInterval = Double(days) * dayLength
    /// How far the phone's clock may be behind the kept start and still count as day 1.
    static let clockSlack: TimeInterval = dayLength

    var start: Date?
    var active: Bool
    var ended: Bool
    /// Day 1 to `days` while active, else 0.
    var day: Int
    /// `days` on day 1 down to 1 on the last day (never 0 while active), else 0.
    var daysLeft: Int
    /// The phone's clock is more than a day behind the kept start: nothing is open and nothing is said until it is
    /// right again (the start itself is never moved).
    var clockBehind = false

    var end: Date? { start.map { $0.addingTimeInterval(Self.length) } }

    static let off = MemberOpenInfo(start: nil, active: false, ended: false, day: 0, daysLeft: 0)

    static func of(start: Date?, now: Date) -> MemberOpenInfo {
        guard let start else { return .off }
        var elapsed = now.timeIntervalSince(start)
        if elapsed < -clockSlack {
            return MemberOpenInfo(start: start, active: false, ended: false, day: 0, daysLeft: 0, clockBehind: true)
        }
        elapsed = max(0, elapsed)
        guard elapsed < length else { return MemberOpenInfo(start: start, active: false, ended: true, day: 0, daysLeft: 0) }
        return MemberOpenInfo(start: start, active: true, ended: false, day: Int(elapsed / dayLength) + 1,
                              daysLeft: max(1, Int(((length - elapsed) / dayLength).rounded(.up))))
    }
}

/// The 7 days on this phone: read (or started) from the vault, by an injected clock.
final class MemberOpenDays {
    private let vault: MemberOpenVault
    private let now: () -> Date
    /// A first read with nothing kept starts the 7 days (a real launch). False keeps them off: UI tests without
    /// `--member-open`, and the unit-test host.
    let starts: Bool
    /// A note missed on its own day still shows later (day 1's note until the day before the last). UI tests, which set
    /// the day themselves, see a note only on its own day, so one never sits over a test that is about something else.
    let catchUp: Bool
    /// The record once read or started.
    private var memo: MemberOpenRecord?
    /// The start could not be kept (the vault refused it): the 7 days are off for this launch, and the next launch,
    /// which cannot keep it either, does not start them again. Off is not the paywall: the member tools stay closed
    /// and the rest of the app works (`MembershipStore.paywalled` needs a start).
    private var closed = false
    /// How far the clock moves on before `latest` is written again.
    static let latestStep: TimeInterval = 3_600

    init(vault: MemberOpenVault, now: @escaping () -> Date = Date.init, starts: Bool = true, catchUp: Bool = true) {
        self.vault = vault
        self.now = now
        self.starts = starts
        self.catchUp = catchUp
    }

    /// The kept record, started at the first read when none is kept. nil while the vault cannot be read, and when
    /// nothing is kept and `starts` is false.
    func record() -> MemberOpenRecord? {
        if let memo { return memo }
        guard !closed else { return nil }
        switch vault.read() {
        case .found(let record):
            memo = record
            return record
        case .unreadable:
            return nil
        case .missing:
            guard starts else { return nil }
            let at = now()
            let record = MemberOpenRecord(start: at, latest: at)
            do {
                try vault.save(record)
            } catch {
                // Not kept, it would start again at every cold launch: off instead.
                closed = true
                return nil
            }
            memo = record
            return record
        }
    }

    /// Where the 7 days stand, judged at `date`. Moves `latest` on as the clock does.
    func info() -> MemberOpenInfo {
        guard let record = record() else { return .off }
        let at = judged(record)
        advanceLatest(record, judged: at)
        return MemberOpenInfo.of(start: record.start, now: at)
    }

    /// The moment the 7 days are judged at: the clock, never earlier than the latest moment it has already shown.
    var date: Date { judged(record()) }

    /// This person has been a member on this phone.
    var wasMember: Bool { record()?.wasMember == true }

    private func judged(_ record: MemberOpenRecord?) -> Date {
        let clock = now()
        guard let latest = record?.latest else { return clock }
        return max(clock, latest)
    }

    /// Keeps the latest moment seen: once the clock has moved on an hour, and the first time it is past the end.
    private func advanceLatest(_ record: MemberOpenRecord, judged at: Date) {
        let kept = record.latest ?? record.start
        let end = record.start.addingTimeInterval(MemberOpenInfo.length)
        guard at > kept, at.timeIntervalSince(kept) >= Self.latestStep || (at >= end && kept < end) else { return }
        update { $0.latest = at }
    }

    /// The note to show now, if any, only while the 7 days run. `member`: this Apple ID holds a plan (never a note for
    /// a member). The last day's note is due on the last day; day 1's before it (with `catchUp`, a day 1's note missed
    /// on day 1 still shows on a later day before the last, and never once the last day's has).
    func due(member: Bool) -> MemberOpenNote? {
        guard !member, let record = record() else { return nil }
        let info = MemberOpenInfo.of(start: record.start, now: judged(record))
        guard info.active else { return nil }
        func seen(_ note: MemberOpenNote) -> Bool { record.seen[note.rawValue] != nil }
        let last = MemberOpenInfo.days
        if !seen(.lastDay), (catchUp ? info.day >= last : info.day == last) { return .lastDay }
        if !seen(.day1), !seen(.lastDay), (catchUp ? info.day < last : info.day == 1) { return .day1 }
        return nil
    }

    /// The note is on screen: it is never shown again.
    func markSeen(_ note: MemberOpenNote) {
        guard let record = record(), record.seen[note.rawValue] == nil else { return }
        let at = judged(record)
        update { $0.seen[note.rawValue] = at }
    }

    /// A member (subscribed during the 7 days or before): kept, so a 外觀主題 taken off when a subscription lapses later
    /// gets the lapse's notice, not the 7 days' (`takeSkinBackAtEnd`).
    func quietForMember() {
        guard let record = record(), record.wasMember != true else { return }
        update { $0.wasMember = true }
    }

    /// A member tool opened during the 7 days, kept on the device. Nothing outside them, and nothing written again once
    /// that tool is kept (only which were used is kept).
    func noteUse(_ feature: MemberFeature) {
        guard (record()?.used[feature.rawValue] ?? 0) == 0, info().active else { return }
        update { $0.used[feature.rawValue] = 1 }
    }

    /// The server's word on this account's 7 days (etftogo-member "open", `MemberOpenServer`): an earlier start moves
    /// the kept start back, never forward, and the server's clock moves `latest` on, never back. So a new or erased
    /// phone, or a clock put back, never gives new days to an account that has had them. True when the record changed.
    @discardableResult
    func adopt(serverStart: Date, serverNow: Date) -> Bool {
        guard let record = record() else { return false }
        let start = min(record.start, serverStart)
        let latest = max(record.latest ?? record.start, serverNow)
        guard start != record.start || latest != record.latest else { return false }
        update {
            $0.start = start
            $0.latest = latest
        }
        return true
    }

    /// The member tools opened during the 7 days, in `MemberFeature` order.
    func usedFeatures() -> [MemberFeature] {
        let used = record()?.used ?? [:]
        return MemberFeature.allCases.filter { (used[$0.rawValue] ?? 0) > 0 }
    }

    private func update(_ change: (inout MemberOpenRecord) -> Void) {
        guard var record = record() else { return }
        change(&record)
        memo = record
        try? vault.save(record)
    }

    /// The worn 外觀主題 is being taken off for want of a membership, after the 7 days ended, for someone who has
    /// never been a member: true the first time only, so this take-off, the one the end caused, gets the 7 days' own
    /// notice and any later one the usual wording.
    func takeSkinBackAtEnd() -> Bool {
        guard let record = record(), record.wasMember != true, record.skinBack == nil, info().ended else { return false }
        let at = judged(record)
        update { $0.skinBack = at }
        return true
    }

    // MARK: `--member-open <day>`

    /// `--ui-testing --member-open <day>` (1–10): which day of the 7 days a UI test or screenshot is on (8 and later:
    /// they have ended, so the paywall). Without it, UI tests have the 7 days off.
    static func uiTestDay(_ arguments: [String]) -> Int? {
        guard arguments.contains("--ui-testing"), let i = arguments.firstIndex(of: "--member-open"), arguments.indices.contains(i + 1),
              let day = Int(arguments[i + 1]), (1...10).contains(day) else { return nil }
        return day
    }

    /// The start that makes `now` an hour into `day`.
    static func uiTestStart(day: Int, now: Date) -> Date {
        now.addingTimeInterval(-Double(day - 1) * MemberOpenInfo.dayLength - 3_600)
    }
}

/// What the 7 days say, in Traditional Chinese (台灣用語).
enum MemberOpenCopy {
    private static let weekdays = Array("日一二三四五六")

    /// When the 7 days end, with its time (they are 7 × 24 h: a date alone reads as the whole day): 「11/25（三）14:30」,
    /// a Gregorian date in POSIX digits and the weekday in Chinese.
    static func endText(_ end: Date, timeZone: TimeZone = .current) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let c = calendar.dateComponents([.month, .day, .weekday, .hour, .minute], from: end)
        let weekday = weekdays[((c.weekday ?? 1) - 1 + 7) % 7]
        return "\(c.month ?? 0)/\(c.day ?? 0)（\(weekday)）" + String(format: "%02d:%02d", c.hour ?? 0, c.minute ?? 0)
    }

    /// The lobby's line on every day of the 7: 「怪獸會員全開中・11/29（日）14:30 結束・還剩 6 天」. nil outside them.
    static func banner(_ info: MemberOpenInfo, timeZone: TimeZone = .current) -> String? {
        guard info.active, let end = info.end else { return nil }
        return "我還能免費全開陪你 \(info.daysLeft) 天・\(endText(end, timeZone: timeZone)) 結束・點我看方案"
    }

    // Day 1's note.
    static let day1Title = "前 \(MemberOpenInfo.days) 天，我全部打開給你用！"
    static func day1Ends(_ end: String) -> String { "可以用到 \(end)" }
    static let noPayment = "不用綁卡，時間到也不會自動扣錢喔。"
    static let day1Lead = "這 \(MemberOpenInfo.days) 天，所有工具和外觀主題隨你玩，AI 工具也能免費試 10 次。"
    static let day1After = "\(MemberOpenInfo.days) 天後，會員工具和外觀主題要訂閱才能用；記帳、持股、配息和提醒可以一直免費用。你記的東西一筆都不會少。"
    // The last day's note.
    static let lastDayTitle = "今天是免費全開的最後一天喔！"
    static func lastDayEnds(_ end: String) -> String { "\(end) 之後，會員工具和外觀主題要訂閱才能用，記帳可以繼續免費用。" }
    static let lastDayKept = "沒綁卡就不會扣錢。你記的東西都還在，基本版可以一直用。"
    // The paywall's card (`MemberView(lockedOut: true)`).
    static let paywallTitle = "嗚…免費 \(MemberOpenInfo.days) 天結束了"
    /// The title for someone who was a member on this phone and whose subscription lapsed (`MemberOpenDays.wasMember`).
    static let paywallLapsedTitle = "嗚…會員到期了"
    /// 會員＋AI is named only while it is on the page (`MembershipStore.showsAIPlan`).
    static func paywallLead(ai: Bool) -> String {
        "訂閱\(ai ? "怪獸會員或會員＋AI" : "怪獸會員")，全部工具和外觀主題就回來！不訂也沒關係，基本版可以繼續記帳、看持股、記配息。"
    }
    /// Under the paywall's card (owner, 2026-12-19: the app is not locked after the 7 days; a basic version stays).
    static let basic = "先用基本版"
    static let basicNote = "基本版免費：記帳、看持股、記配息、提醒都能繼續用。"
    static let renews = "訂閱會自動續訂，不想用了隨時到 App Store 的訂閱設定取消。價格以 App Store 顯示的為準。"
    static let look = "看看怪獸會員"
    static let plans = "看看方案"
    static let start = "好，開始！"
    static let gotIt = "知道了"
    static let close = "關閉"
    /// The notice when a 外觀主題 worn during the 7 days goes back to 黑金 at their end.
    static let skinNotice = "免費 \(MemberOpenInfo.days) 天結束了，我先把外觀換回黑金囉"

    static var everything: [String] {
        [day1Title, day1Ends("11/25（三）14:30"), noPayment, day1Lead, day1After, lastDayTitle, lastDayEnds("11/25（三）14:30"),
         lastDayKept, paywallTitle, paywallLapsedTitle, paywallLead(ai: true), paywallLead(ai: false), renews, look, plans, start, gotIt, close, skinNotice]
    }
}
