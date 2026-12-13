import Foundation

/// 本月任務's monthly 「試試○○」 slot (nav redesign draft 2026-12-13, 「多一格每月輪替的試試○○，帶人用一個還沒用過的功能」):
/// one feature this person has not opened yet, picked by the month, which opens that feature and is done once it has
/// been opened, for the same reward as any other quest (`GameRules.xp[.questDone]` and the quest's training points).
///
/// Only features everyone can use are listed: no 怪獸會員 tool and no 會員＋AI tool. So the pick never changes when a
/// membership starts or ends, or when the first 3 days end, and the quest never sends anyone to a lock as if it were
/// part of the game. The places the 3 regular quests already open (配息, 找 ETF, 提醒中心, 券商持有資料) are left out.
/// The order is the order of the rotation, mixed so that one month's pick is unlike the next.
enum TryFeature: String, CaseIterable, Codable {
    case calculator, battle, comparison, dividendCalendar, coinShop, combo, watchlist, dexBook, goal, exposure, achievements, compound

    /// The name on the feature's own screen (the same as on 工具 and the lobby).
    var title: String {
        switch self {
        case .calculator: return "定期定額試算"
        case .battle: return "對戰"
        case .comparison: return "三檔比較"
        case .dividendCalendar: return "配息行事曆"
        case .coinShop: return "金幣商店"
        case .combo: return "ETF 組合試算"
        case .watchlist: return "我的自選"
        case .dexBook: return "圖鑑"
        case .goal: return "領息目標試算"
        case .exposure: return "持股透視"
        case .achievements: return "成就"
        case .compound: return "股息複利試算"
        }
    }

    /// 「試試對戰」, 「試試 ETF 組合試算」: a space only before a name that starts with a Latin letter.
    var questTitle: String {
        let gap = title.first?.isASCII == true ? " " : ""
        return "試試" + gap + title
    }
}

extension Quests {
    /// The 試試 quest's id in `GameState.questsDone` (the lobby's `lobby-quest-try`). The same id every month, as the
    /// other monthly quests keep theirs, so a month holds at most one.
    static let tryID = "try"

    /// The 試試 quest for `feature`.
    static func trying(_ feature: TryFeature) -> Quest {
        Quest(id: tryID, title: feature.questTitle, trigger: .featureTried, feature: feature)
    }

    /// This month's 試試 feature: of the features not used before month `m` (`GameState.triedBefore`), the one the
    /// month's number lands on, so the same month always gives the same pick and the next month the next one. A
    /// feature first opened during `m` still counts as new for `m`, so the pick stays put all month, also once it is
    /// done. Nil for a newbie, whose card is the set-up quests, and nil once every feature has been used: there is
    /// nothing new left to show, so the slot goes away rather than send anyone back to a feature already known.
    static func tryFeature(_ m: YearMonth, game: GameState) -> TryFeature? {
        guard !game.isNewbie else { return nil }
        let fresh = TryFeature.allCases.filter { !game.triedBefore($0, m) }
        guard !fresh.isEmpty else { return nil }
        let seed = m.year * 12 + m.month
        return fresh[seed % fresh.count]
    }

    /// This month's 試試 quest, or nil when there is none (see `tryFeature`).
    static func tryQuest(_ m: YearMonth, game: GameState) -> Quest? {
        tryFeature(m, game: game).map { Quests.trying($0) }
    }

    /// Every quest on the lobby's card in month `m`: the month's 3 (`forMonth`), then the 試試 one when there is one.
    static func lobby(_ m: YearMonth, game: GameState) -> [Quest] {
        let regular = forMonth(m, habit: game.habit ?? .dca, isNewbie: game.isNewbie)
        guard let extra = tryQuest(m, game: game) else { return regular }
        return regular + [extra]
    }
}

extension GameState {
    /// Whether `feature` was used before month `m`: first opened in an earlier month (`featuresTried`; a month that
    /// can not be read counts as long ago), or, for 對戰 and 金幣商店, a battle played or a look bought in an earlier
    /// month, which also covers their use before opening was recorded.
    func triedBefore(_ feature: TryFeature, _ m: YearMonth) -> Bool {
        if let key = featuresTried[feature.rawValue] {
            guard let first = YearMonth(key: key) else { return true }
            if first < m { return true }
        }
        switch feature {
        case .battle: return battleHistory.contains { YearMonth($0.playedAt) < m }
        case .coinShop: return cosmetics.values.contains { YearMonth($0.at) < m }
        default: return false
        }
    }

    /// `feature` was opened `now`: the first month it was opened is kept, and when it is this month's 試試 feature the
    /// 試試 quest is finished, once a month, with `[.questDone]` and the quest's training points, as `complete` does
    /// for the other quests. Otherwise `[]`.
    mutating func noteTried(_ feature: TryFeature, now: Date) -> [XPEvent] {
        let m = YearMonth(now)
        let pick = Quests.tryFeature(m, game: self)
        if featuresTried[feature.rawValue] == nil { featuresTried[feature.rawValue] = m.key }
        guard pick == feature else { return [] }
        guard questsDone[m.key, default: []].insert(Quests.tryID).inserted else { return [] }
        award(.questDone, at: now)
        earnTraining(Training.key(.quest, m.key, Quests.tryID), Training.Source.quest.points)
        return [.questDone]
    }
}
