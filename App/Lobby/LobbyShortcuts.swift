import SwiftUI

/// The round objects on both sides of the lobby's stage (使用者 2026-12-05: 圖鑑 and the tools were buried under 找 ETF and
/// 工具; nobody found them). Each opens its screen straight from the lobby, on its own with the lobby one step back
/// (`LobbyNavigation.openFromLobby`). 使用者 2026-12-07 (the lobby redesign, 「基本上都可以」): two a side, their names as
/// plain text under the rings: 圖鑑 over 成就 on the left (成就 is the fifth feature, drawn by the lobby itself), 通知 over
/// 會員 on the right. 提醒 and 月報 left the lobby: 提醒中心 is in 口袋's list and in 工具, 口袋月報 in 工具 (and the lobby's
/// own 「月報出爐了」 card). 對戰 (spec 5.3「入口：大廳加一個「對戰」入口」) stays in the lobby, on the 每日 card, beside the
/// training points it spends.
enum LobbyShortcut: String, CaseIterable, Hashable {
    case dex, notices, member, battle

    /// Top to bottom. 成就 stands under 圖鑑 in the left column, so each side shows two.
    static let left: [LobbyShortcut] = [.dex]
    static let right: [LobbyShortcut] = [.notices, .member]
    /// On the 每日 card under the quests, not in a column.
    static let onDailyCard: [LobbyShortcut] = [.battle]
    /// The width each side column takes from the stage's zone.
    static let column: CGFloat = 58
    /// The ring's size.
    static let ring: CGFloat = 54
    /// One object: its ring and its name under it.
    static let objectHeight: CGFloat = 76
    /// The gap between the two objects of a column.
    static let spacing: CGFloat = 16
    /// How far below the top of the stage's zone the columns start: beside the mascot's body, below the line over its
    /// head.
    static let top: CGFloat = 40
    /// How far down the stage's zone the columns reach.
    static var columnBottom: CGFloat { top + 2 * objectHeight + spacing }

    var title: String {
        switch self {
        case .dex: return "圖鑑"
        case .notices: return "通知"
        case .member: return "會員"
        case .battle: return "對戰"
        }
    }

    /// VoiceOver hears the full name of where it goes.
    var label: String {
        switch self {
        case .dex: return "我的圖鑑"
        case .notices: return "通知中心"
        case .member: return "會員・外觀主題"
        case .battle: return "卡牌對戰"
        }
    }

    /// The picture inside its round frame: the skin's own object where the skin has one, or the app's plain artwork
    /// (the bulb). 對戰 takes the skin's target (`goal`): the contract's 「tool-compare」 art now draws the skin's 找
    /// picture, the same as 通知's bulb.
    var icon: Icon {
        switch self {
        case .dex: return .skin(.badge)
        case .notices: return .art("misc-bulb")
        case .member: return .skin(.crown)
        case .battle: return .skin(.goal)
        }
    }

    enum Icon: Hashable {
        case skin(SkinArtName), art(String)
    }

    var route: AppRoute {
        switch self {
        case .dex: return .dexBook
        case .notices: return .notices
        case .member: return .member
        case .battle: return .battleHome
        }
    }

    /// What VoiceOver hears: the name, and how many new things wait (unread notices, battles not looked at yet).
    static func spoken(_ item: LobbyShortcut, count: Int) -> String {
        guard count > 0 else { return item.label }
        switch item {
        case .notices: return "\(item.label)，\(count) 則未讀"
        case .battle: return "\(item.label)，\(count) 場新對戰"
        case .dex, .member: return "\(item.label)，\(count) 個新項目"
        }
    }

    /// What the red dot on an object says for `count` new things: nothing for none, 「9+」 past nine.
    static func badgeText(_ count: Int) -> String? {
        count <= 0 ? nil : (count > 9 ? "9+" : "\(count)")
    }

    /// The feature it belongs to (圖鑑 and 對戰 to 找 ETF, the rest to 工具): where its screen is also reached by hand.
    var parent: Feature { self == .dex || self == .battle ? .find : .tools }

    /// When the first of the round objects, 圖鑑 at the top of the left column, pops in during the opening: after the
    /// four big ones.
    static let firstDelay = 0.24
    /// The gap between two round objects popping in.
    static let popStep = 0.04
    /// When 成就, under 圖鑑 in the left column (drawn by the lobby itself), pops in: right after the left column's own.
    static var achievementsDelay: Double { firstDelay + Double(left.count) * popStep }
    /// When this one pops in: top to bottom, 0.04 s apart, the left column (圖鑑, then 成就) before the right (通知, then
    /// 會員). 對戰 is on the 每日 card and has no pop.
    var openingDelay: Double {
        if let index = Self.left.firstIndex(of: self) { return Self.firstDelay + Double(index) * Self.popStep }
        let index = Self.right.firstIndex(of: self) ?? 0
        return Self.achievementsDelay + Double(index + 1) * Self.popStep
    }
}

/// The lobby's big 記一筆 button, the line under it and the line over the mascot's head (使用者 2026-12-07, the lobby
/// redesign): all read from the records and the game's own rules, never made up.
struct LobbyDCACall: Equatable {
    /// This month's DCA is on record (`Portfolio.dcaLogged(in:)`, as 記一筆's reminder route reads it): the calm done
    /// state, and nothing over the mascot's head.
    var logged: Bool
    /// The experience logging this month's DCA today would earn (`GameState.logBuy`): the month's DCA, its quest when
    /// it is one of this month's, and a newbie's 設定第一筆定投. Nothing for a month already paid.
    var reward: Int
    /// The streak once this month is on record.
    var next: Int
    /// The streak as the records stand.
    var streak: Int
    /// The DCA is this player's to keep (使用者 2026-12-07, 「全部吧」 on the review): 本月定投 is one of this month's quests
    /// (always so for the 定期定額 habit), or a streak is running that a month without a buy would break. Someone who
    /// picked 存配息 or a saving goal, with no streak and no 定投 quest this month, is not nagged by the bubble.
    var asks: Bool

    /// The line over the mascot's head while this month's DCA is not on record.
    static let reminder = "這個月還沒定投喔！"
    /// The line under the button while the records are still locked: they read as empty until then, so the reward and
    /// the streak would be a newbie's, not this player's.
    static let reading = "讀取紀錄中…"

    static func of(_ game: GameState, records: Portfolio, now: Date) -> LobbyDCACall {
        let month = YearMonth(now)
        // The rules run on a copy: exactly what 「記好了」 would add today, and nothing is saved.
        var after = game
        _ = after.logBuy(on: now, now: now)
        let standing = game.standingMonths(records: records, now: now)
        let streak = GameState.streak(months: standing, now: now)
        let quest = Quests.forMonth(month, habit: game.habit ?? .dca, isNewbie: game.isNewbie).contains { $0.trigger == .dcaLogged }
        return LobbyDCACall(logged: records.dcaLogged(in: month), reward: max(0, after.xp - game.xp),
                            next: GameState.streak(months: standing.union([month]), now: now),
                            streak: streak, asks: quest || streak > 0)
    }

    /// The button's words.
    var title: String { logged ? "本月已定投 ✓" : "＋ 記一筆本月定投" }

    /// The small grey line under the button.
    var note: String {
        if logged { return "連續 \(max(streak, 1)) 個月・加碼也能再記一筆" }
        return reward > 0 ? "完成後 +\(reward) XP・連續第 \(next) 個月" : "完成後連續第 \(next) 個月"
    }

    /// The small grey line as the lobby shows it: 「讀取紀錄中…」 while the records are still locked (they would read as
    /// empty, so the numbers would be a newbie's), `note` otherwise.
    func noteShown(locked: Bool) -> String { locked ? Self.reading : note }

    /// What the mascot says over its head: only while this month's DCA is not on record and is this player's to keep
    /// (`asks`), and never while the records are still locked (they would read as empty).
    func bubble(locked: Bool) -> String? { logged || locked || !asks ? nil : Self.reminder }
}

/// A quest's short name on its chip (使用者 2026-12-07, the lobby redesign): the card shows three small chips; VoiceOver
/// still hears the quest's full title.
enum QuestChip {
    static func title(_ quest: Quest) -> String {
        switch quest.trigger {
        case .dcaLogged: return "定投"
        case .dividendsViewed: return "看配息"
        case .newETFResearched: return "研究新 ETF"
        case .reminderSet: return "除息提醒"
        case .reconciled: return "對帳"
        case .firstPlanSet: return "第一筆定投"
        case .firstDexCard: return "第 1 張卡"
        }
    }
}

/// The name beside the level medal: it changes as the level grows, so there is always a next one to reach.
enum LevelTitle {
    static let steps: [(from: Int, title: String)] = [(1, "存股新手"), (5, "存股學員"), (10, "存股好手"), (20, "存股達人"), (30, "存股大師")]

    static func of(_ level: Int) -> String {
        steps.last { level >= $0.from }?.title ?? steps[0].title
    }
}
