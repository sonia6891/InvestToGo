import SwiftUI

/// The screens the lobby opens on their own, with the lobby one step back (`LobbyNavigation.openFromLobby`): their names,
/// what VoiceOver hears and the red dot's words. 使用者 2026-12-13 (the nav redesign): the round objects beside the mascot
/// are gone, so both its sides are clear; 圖鑑 and 會員 are in the bottom bar (`DockItem`) and can be dragged up to 「我的常用」,
/// 通知 is a small button in the top bar's corner, and 對戰 is in the bottom bar too, its page now topped by the 每日 card
/// (每日簽到 and 每日一題) that used to hold its button.
enum LobbyShortcut: String, CaseIterable, Hashable {
    case dex, notices, member, battle

    var title: String {
        switch self {
        case .dex: return "圖鑑"
        case .notices: return "通知"
        case .member: return "訂閱"
        case .battle: return "對戰"
        }
    }

    /// VoiceOver hears the full name of where it goes.
    var label: String {
        switch self {
        case .dex: return "我的圖鑑"
        case .notices: return "通知中心"
        case .member: return "訂閱方案・外觀主題"
        case .battle: return "卡牌對戰"
        }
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
        // 「試試對戰」: the feature's own name, so the chip says where it goes (on a row of its own, `questCard`).
        case .featureTried: return quest.title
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
