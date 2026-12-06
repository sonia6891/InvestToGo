import SwiftUI

/// The round objects on both sides of the lobby's stage, beside 成就 (使用者 2026-12-05: 圖鑑 and the tools were buried
/// under 找 ETF and 工具; nobody found them). Each opens its screen straight from the lobby, on its own with the lobby one
/// step back (`LobbyNavigation.openFromLobby`). 月報 is 口袋會員's; its own screen says so to everyone else, as it does
/// when opened from 工具. 對戰 (spec 5.3「入口：大廳加一個「對戰」入口」) joined the left column on 2026-12-06.
enum LobbyShortcut: String, CaseIterable, Hashable {
    case dex, battle, reminders, notices, report, member

    /// Top to bottom. 成就 stands above the left column, so the left shows four and the right three.
    static let left: [LobbyShortcut] = [.dex, .battle, .reminders]
    static let right: [LobbyShortcut] = [.notices, .report, .member]
    /// The width each side column takes from the stage's zone.
    static let column: CGFloat = 58
    /// One object with its name plate, and the gap to the next: four of them still stand inside the stage's height.
    static let objectHeight: CGFloat = 70
    static let spacing: CGFloat = 6

    var title: String {
        switch self {
        case .dex: return "圖鑑"
        case .battle: return "對戰"
        case .reminders: return "提醒"
        case .notices: return "通知"
        case .report: return "月報"
        case .member: return "會員"
        }
    }

    /// VoiceOver hears the full name of where it goes.
    var label: String {
        switch self {
        case .dex: return "我的圖鑑"
        case .battle: return "卡牌對戰"
        case .reminders: return "提醒中心"
        case .notices: return "通知中心"
        case .report: return "口袋月報"
        case .member: return "會員・外觀主題"
        }
    }

    /// The picture inside its round frame: the skin's own object where the skin has one, or the app's plain artwork
    /// (the bulb, the calendar). 對戰 takes the skin's target (`goal`): the contract's 「tool-compare」 art now draws the
    /// skin's 找 picture, the same as 通知's bulb.
    var icon: Icon {
        switch self {
        case .dex: return .skin(.badge)
        case .battle: return .skin(.goal)
        case .reminders: return .skin(.reminder)
        case .notices: return .art("misc-bulb")
        case .report: return .art("div-calendar")
        case .member: return .skin(.crown)
        }
    }

    enum Icon: Hashable {
        case skin(SkinArtName), art(String)
    }

    var route: AppRoute {
        switch self {
        case .dex: return .dexBook
        case .battle: return .battleHome
        case .reminders: return .reminders
        case .notices: return .notices
        case .report: return .report
        case .member: return .member
        }
    }

    /// What VoiceOver hears: the name, and how many new things wait (unread notices, battles not looked at yet).
    static func spoken(_ item: LobbyShortcut, count: Int) -> String {
        guard count > 0 else { return item.label }
        switch item {
        case .notices: return "\(item.label)，\(count) 則未讀"
        case .battle: return "\(item.label)，\(count) 場新對戰"
        case .dex, .reminders, .report, .member: return "\(item.label)，\(count) 個新項目"
        }
    }

    /// What the red dot on an object says for `count` new things: nothing for none, 「9+」 past nine.
    static func badgeText(_ count: Int) -> String? {
        count <= 0 ? nil : (count > 9 ? "9+" : "\(count)")
    }

    /// The feature it belongs to (圖鑑 and 對戰 to 找 ETF, the rest to 工具): where its screen is also reached by hand.
    var parent: Feature { self == .dex || self == .battle ? .find : .tools }

    /// When 成就, the first of the round objects, pops in during the opening: after the four big ones.
    static let firstDelay = 0.24
    /// When this one pops in: after 成就, 0.04 s apart, left column first.
    var openingDelay: Double {
        let order = Self.left + Self.right
        return Self.firstDelay + Double((order.firstIndex(of: self) ?? 0) + 1) * 0.04
    }
}

/// What the mascot says in the lobby: one short line that follows this month's quests, so there is a reason to look
/// each time the app is opened.
enum LobbyGreeting {
    static func line(done: Int, total: Int, newbie: Bool) -> String {
        if total > 0, done >= total { return "本月任務都完成了，真棒！" }
        if newbie, done == 0 { return "今天開始，一起存股吧！" }
        let left = max(total - done, 0)
        return left > 0 ? "本月還有 \(left) 個任務，一起完成吧！" : "今天也來看看口袋吧！"
    }
}

/// The name beside the level medal: it changes as the level grows, so there is always a next one to reach.
enum LevelTitle {
    static let steps: [(from: Int, title: String)] = [(1, "存股新手"), (5, "存股學員"), (10, "存股好手"), (20, "存股達人"), (30, "存股大師")]

    static func of(_ level: Int) -> String {
        steps.last { level >= $0.from }?.title ?? steps[0].title
    }
}
