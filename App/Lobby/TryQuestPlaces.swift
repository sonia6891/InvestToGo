import SwiftUI

// 本月任務's 試試○○ (nav redesign 2026-12-13, `TryFeature` in PocketCore): where each feature opens from the lobby,
// and which screens count as having opened it. Every screen above the lobby goes through `appRoutes()`, which notes
// the feature as soon as its screen appears, whichever way it was reached (the quest's chip, 工具, the bottom bar).

extension QuestPlace {
    /// Where the 試試 quest for `feature` opens: inside 工具 or 配息 as they are reached by hand, or on its own above the
    /// lobby for 圖鑑 and 對戰, as the lobby's own buttons open them.
    static func of(_ feature: TryFeature) -> QuestPlace {
        switch feature {
        case .calculator: return .screen(.tools, .calculator)
        case .battle: return .lobbyScreen(.battleHome)
        case .comparison: return .screen(.tools, .comparison)
        case .dividendCalendar: return .screen(.dividends, .dividendCalendar)
        case .coinShop: return .screen(.tools, .coinShop)
        case .combo: return .screen(.tools, .combo)
        case .watchlist: return .screen(.tools, .watchlist)
        case .dexBook: return .lobbyScreen(.dexBook)
        case .goal: return .screen(.tools, .goal)
        case .exposure: return .screen(.tools, .exposure)
        case .achievements: return .feature(.achievements)
        case .compound: return .screen(.tools, .plan)
        }
    }
}

extension TryFeature {
    /// The feature a screen belongs to, or nil for a screen that is not one of them. 怪獸會員's 產業分布 tab of 持股透視
    /// (`industry`) is a member route of its own and does not count.
    static func of(_ route: AppRoute) -> TryFeature? {
        switch route {
        case .calculator: return .calculator
        case .battleHome: return .battle
        case .comparison: return .comparison
        case .dividendCalendar: return .dividendCalendar
        case .coinShop: return .coinShop
        case .combo, .comboAdding(_): return .combo
        case .watchlist: return .watchlist
        case .dexBook: return .dexBook
        case .goal: return .goal
        case .exposure: return .exposure
        case .feature(let feature): return feature == .achievements ? .achievements : nil
        case .plan: return .compound
        default: return nil
        }
    }
}

/// Notes the 試試 feature a screen belongs to when it appears (`GameState.noteTried`): the first month it was opened
/// is kept, and this month's 試試 quest is finished when it is that feature. Nothing is saved when nothing changes
/// (`PortfolioStore.updateGame` compares), so opening a screen again costs no write.
struct TriedFeatureNote: ViewModifier {
    let route: AppRoute
    @EnvironmentObject private var store: PortfolioStore

    func body(content: Content) -> some View {
        content.onAppear {
            guard let feature = TryFeature.of(route) else { return }
            try? store.updateGame { _ = $0.noteTried(feature, now: Date()) }
        }
    }
}
