import SwiftUI

/// The five places the lobby and the quick pick open (spec 4.1). Each one is the first screen above the lobby.
enum Feature: String, CaseIterable, Hashable {
    case find, dividends, pocket, tools, achievements

    var title: String {
        switch self {
        case .find: return "找 ETF"
        case .dividends: return "配息"
        case .pocket: return "怪獸"
        case .tools: return "工具"
        case .achievements: return "成就"
        }
    }

    /// The object that stands for the feature in the lobby and on the quick-pick discs.
    var art: SkinArtName {
        switch self {
        case .find: return .find
        case .dividends: return .dividends
        case .pocket: return .pocketIcon
        case .tools: return .tools
        case .achievements: return .achievements
        }
    }

    /// `--open <feature>` at launch (UI tests and the CI screenshots). `lobby`, `skinKit` or nothing opens the lobby.
    static func launch(_ arguments: [String]) -> Feature? {
        guard let i = arguments.firstIndex(of: "--open"), arguments.indices.contains(i + 1) else { return nil }
        return Feature(rawValue: arguments[i + 1])
    }
}

extension AppRoute {
    /// `--open member` and `--open skins` (UI tests, screenshots): 工具 with 會員, and 換膚 above it. With
    /// `--ui-testing` only, `--open detail --symbol <code>` and `--open dex --symbol <code>`: 找 ETF with that fund's
    /// 詳情, or its 圖鑑卡, above it (the CI four-skin screenshot matrix). The code defaults to 0050.
    static func launchStack(_ arguments: [String]) -> [AppRoute]? {
        guard let i = arguments.firstIndex(of: "--open"), arguments.indices.contains(i + 1) else { return nil }
        let testing = arguments.contains("--ui-testing")
        let symbol = arguments.firstIndex(of: "--symbol").flatMap { arguments.indices.contains($0 + 1) ? arguments[$0 + 1] : nil } ?? "0050"
        switch arguments[i + 1] {
        case "member": return [.feature(.tools), .member]
        case "skins": return [.feature(.tools), .member, .skins]
        case "detail" where testing: return [.feature(.find), .fundDetail(symbol)]
        case "dex" where testing: return [.feature(.find), .dexCard(symbol)]
        case "dexBook" where testing: return [.feature(.find), .dexBook]
        case "reminders" where testing: return [.feature(.tools), .reminders]
        case "goalPlanner" where testing: return [.feature(.tools), .goalPlanner]
        case "backtest" where testing: return [.feature(.tools), .backtest]
        case "activeTracking" where testing: return [.feature(.tools), .activeTracking]
        case "priceAlerts" where testing: return [.feature(.tools), .priceAlerts]
        case "report" where testing: return [.feature(.tools), .report]
        case "exposure" where testing: return [.feature(.tools), .exposure]
        case "backup" where testing: return [.feature(.tools), .backup]
        case "sources" where testing: return [.feature(.tools), .sources]
        // 設定 › 隱私與安全, as 怪獸's 設定 opens it (App 上鎖).
        case "privacy" where testing: return [.feature(.pocket), .settings, .privacy]
        // 設定 › 快速登入.
        case "quickLogin" where testing: return [.feature(.pocket), .settings, .quickLogin]
        // 設定 › 帳號與雲端備份.
        case "account" where testing: return [.feature(.pocket), .settings, .account]
        // 設定 and 通知中心 as the lobby opens them (LOBBY-BAR-TITLE): on their own, the lobby one step back.
        case "settings" where testing: return [.settings]
        case "notices" where testing: return [.notices]
        // 對戰 (contract 2026-12-06 §D.8): the lobby's 對戰 object opens 對戰 on its own; the screens above it.
        case "battle" where testing: return [.battleHome]
        case "deckBuilder" where testing: return [.battleHome, .deckBuilder(preselect: symbol, challenge: nil)]
        case "battleReplay" where testing: return [.battleHome, .battleReplay(id: "demo-battle")]
        case "training" where testing: return [.feature(.find), .dexCard(symbol), .cardTraining(code: symbol)]
        // 訓練 as 對戰首頁's 「訓練卡片」 opens it (使用者 2026-12-13): the cards to pick from.
        case "trainingPicker" where testing: return [.battleHome, .trainingPicker]
        case "challenge" where testing: return [.battleHome, .challenge(code: "123456")]
        // 面對面對戰 (design 2026-12-08): with `--demo-nearby` 小存 is on the other end.
        case "faceToFace" where testing: return [.battleHome, .faceToFace]
        // 配息行事曆 and 交易紀錄 (screenshots and UI tests).
        case "dividend-calendar" where testing: return [.feature(.dividends), .dividendCalendar]
        case "trades" where testing: return [.feature(.tools), .trades]
        // The screens added for the 2026-12 release, each as the app reaches it (UI tests and screenshots).
        case "comparison" where testing: return [.feature(.tools), .comparison]
        case "coinShop" where testing: return [.feature(.tools), .coinShop]
        case "stockLookup" where testing: return [.feature(.tools), .member, .stockLookup]
        case "industry" where testing: return [.feature(.tools), .member, .industry]
        case "valueAnalysis" where testing: return [.feature(.tools), .member, .valueAnalysis]
        case "fundValue" where testing: return [.feature(.find), .fundValue(symbol)]
        case "dcaHistory" where testing: return [.dcaHistory]
        case "tradesMonth" where testing: return [.dcaHistory, .tradesMonth(YearMonth(Date()))]
        // 會員＋AI (with `--demo-ai` for the tools themselves; without it, their lock cards).
        case "askPocket" where testing: return [.feature(.tools), .askPocket]
        case "checkup" where testing: return [.feature(.tools), .checkup]
        case "pocketNarrative" where testing: return [.feature(.tools), .pocketNarrative(YearMonth(Date()).previous())]
        case "memberAI" where testing: return [.feature(.tools), .memberAI]
        case "dividendExplain" where testing: return [.feature(.find), .fundDetail(symbol), .dividendExplain(symbol)]
        case "prospectus" where testing: return [.feature(.tools), .prospectus]
        case "voiceEntry" where testing: return [.feature(.tools), .voiceEntry]
        case "holdingsPDF" where testing: return [.feature(.tools), .backup, .holdingsPDF]
        // A holding's 配息紀錄, as 持有明細's 「查看全部」 opens it; with `--demo-held`, whose holding has a fixed id.
        case "holdingDividends" where testing:
            return [.feature(.pocket), .holdingDetail(DemoArguments.heldID), .holdingDividends(DemoArguments.heldID)]
        default: return nil
        }
    }

    /// The bottom bar's page name for a screen the lobby opened on its own (no feature under it): the screen's own
    /// name, so 圖鑑 never reads 「找 ETF」 and 通知 never 「工具」 (LOBBY-BAR-TITLE).
    var barTitle: String {
        switch self {
        case .feature(let feature): return feature.title
        case .dexBook: return "圖鑑"
        case .battleHome, .deckBuilder, .battleReplay, .challenge, .faceToFace: return "對戰"
        case .cardTraining, .trainingPicker: return "訓練"
        case .reminders: return "提醒中心"
        case .notices: return "通知中心"
        case .report: return "怪獸月報"
        case .member: return "訂閱方案"
        case .skins: return "外觀主題"
        case .settings: return "設定"
        case .dcaHistory: return "定投紀錄"
        case .account: return "帳號"
        default: return "大廳"
        }
    }

    /// The feature a screen asked for from outside the app (a tapped notification) opens inside, so the bottom bar
    /// and one step back read as if the viewer had gone there by hand: 配息行事曆 lives under 配息, the rest under 工具.
    var notificationFeature: Feature {
        switch self {
        case .dividendCalendar: return .dividends
        default: return .tools
        }
    }

    /// Form screens: the bottom bar steps aside while one is on top (`AppRouter.formsOnTop`), so leaving is the form's
    /// own back button, never a tap that drops what was typed (FORM-DISCARD).
    var hidesGameBar: Bool {
        switch self {
        case .holdingForm, .dividendForm, .tradeForm, .comboSettings: return true
        default: return false
        }
    }
}

/// How screens move around the lobby. Set by the root view; the defaults do nothing (previews, renderers).
struct LobbyNavigation {
    /// Back to the lobby from any depth.
    var toLobby: () -> Void = {}
    /// Straight to a feature's first screen, replacing whatever was open (lobby objects, quick pick).
    var open: (Feature) -> Void = { _ in }
    /// Pushes a screen on top of the current one.
    var push: (AppRoute) -> Void = { _ in }
    /// Straight to a screen inside a feature, with the feature's first screen under it: the bottom bar and one step
    /// back work as if the viewer had gone there by hand (a tapped notification, a challenge link).
    var openIn: (Feature, AppRoute) -> Void = { _, _ in }
    /// A screen opened from the lobby itself (its small objects, the notice card, the streak plate): it stands on the
    /// lobby with nothing under it, the bottom bar names the screen (`AppRoute.barTitle`), and one step back is the
    /// lobby (LOBBY-BAR-TITLE).
    var openFromLobby: (AppRoute) -> Void = { _ in }
}

private struct LobbyNavigationKey: EnvironmentKey { static let defaultValue = LobbyNavigation() }
private struct LobbyNamespaceKey: EnvironmentKey { static let defaultValue: Namespace.ID? = nil }
private struct CelebrateIfDueKey: EnvironmentKey { static let defaultValue: () -> Void = {} }
private struct ReturningFromKey: EnvironmentKey { static let defaultValue: Feature? = nil }
private struct LobbyCoveredKey: EnvironmentKey { static let defaultValue = false }
private struct LobbyModalPendingKey: EnvironmentKey { static let defaultValue = false }

extension EnvironmentValues {
    /// Shows LEVEL×UP when one is due and the lobby is the screen in front (spec 5.4). Set by the root view; the lobby
    /// calls it once its experience bar has filled, or at once when there is nothing to replay.
    var celebrateIfDue: () -> Void {
        get { self[CelebrateIfDueKey.self] }
        set { self[CelebrateIfDueKey.self] = newValue }
    }
    /// The feature the viewer last left to come back to the lobby (nil at launch, or after a page pushed from the
    /// lobby itself): the lobby's replay flies its coins from that object.
    var returningFrom: Feature? {
        get { self[ReturningFromKey.self] }
        set { self[ReturningFromKey.self] = newValue }
    }
    /// A full-screen cover (LEVEL×UP) is over the lobby, which gets no `onDisappear` for it: its ambient motion pauses.
    var lobbyCovered: Bool {
        get { self[LobbyCoveredKey.self] }
        set { self[LobbyCoveredKey.self] = newValue }
    }
    /// A prompt from the root view is up or about to come up over the lobby (LEVEL×UP, or its wait for a toast): 記一筆
    /// waits for it and a waiting request opens once it clears. The member-open notes, which the lobby itself presents
    /// (`AppRouter.memberNoteShowing`), and the app lock screen and its privacy cover (`AppLock.locked`, `covered`)
    /// join the same predicate, `QuickDCARoute.lobbyFree`.
    var lobbyModalPending: Bool {
        get { self[LobbyModalPendingKey.self] }
        set { self[LobbyModalPendingKey.self] = newValue }
    }
    var lobbyNavigation: LobbyNavigation {
        get { self[LobbyNavigationKey.self] }
        set { self[LobbyNavigationKey.self] = newValue }
    }
    /// Shared by the lobby's objects and the feature screens they zoom into.
    var lobbyNamespace: Namespace.ID? {
        get { self[LobbyNamespaceKey.self] }
        set { self[LobbyNamespaceKey.self] = newValue }
    }
}

/// A feature's first screen. Pulling down from its top third returns to the lobby (spec 4.3), but only while its
/// list is scrolled to the top (ruling R21), so scrolling back up never leaves the page; 怪獸 pulls to refresh
/// instead and has no pull-to-lobby. It zooms out of the lobby object that opened it, or fades with Reduce Motion.
struct FeatureScreen: View {
    let feature: Feature
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.lobbyNamespace) private var namespace
    @State private var height: CGFloat = 0
    /// Whether this screen's own list is at the top. Only its root scroller reports here: pushed pages and sheets
    /// get a silent `scrollAtTop`, and reports that arrive while the screen is covered are ignored, so the value is
    /// still the root list's own when the screen comes back.
    @State private var atTop = true
    @State private var visible = false
    /// The drag being tracked, keyed by where it started, with whether the list was at the top when it began. A new
    /// start location latches afresh, so a drag the scroll view cancelled (no `onEnded`) never leaves a stale value.
    @State private var drag: (start: CGPoint, atTop: Bool)?

    var body: some View {
        content
            .environment(\.scrollAtTop) { value in if visible, atTop != value { atTop = value } }
            .simultaneousGesture(DragGesture(minimumDistance: 24)
                .onChanged { value in if drag?.start != value.startLocation { drag = (start: value.startLocation, atTop: atTop) } }
                .onEnded { value in
                    let wasAtTop = drag?.start == value.startLocation ? drag?.atTop ?? atTop : atTop
                    drag = nil
                    guard feature.pullsToLobby, wasAtTop else { return }
                    if Self.isPullToLobby(start: value.startLocation, translation: value.translation, height: height) { navigation.toLobby() }
                })
            .onAppear { visible = true; drag = nil }
            .onDisappear { visible = false; drag = nil }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            .modifier(ZoomFromLobby(feature: feature, namespace: namespace))
    }

    @ViewBuilder private var content: some View {
        switch feature {
        case .find: DiscoverView()
        case .dividends: DividendsView()
        case .pocket: HomeView()
        case .tools: ToolsView()
        case .achievements: AchievementsView()
        }
    }

    /// A downward drag of more than 120pt that starts in the top third of the screen and is mostly vertical.
    static func isPullToLobby(start: CGPoint, translation: CGSize, height: CGFloat) -> Bool {
        height > 0 && start.y < height / 3 && translation.height > 120 && abs(translation.width) < translation.height
    }
}

extension Feature {
    /// 怪獸 pulls down to refresh prices, so pulling down there never leaves for the lobby (ruling R21).
    var pullsToLobby: Bool { self != .pocket }
}

/// The lobby object grows to fill the screen and fades into the feature (about 350ms, the system zoom). With Reduce
/// Motion on there is no zoom: the root view pushes without animation and the screen fades in.
private struct ZoomFromLobby: ViewModifier {
    let feature: Feature
    let namespace: Namespace.ID?
    @Environment(\.motionReduced) private var reduceMotion
    @ViewBuilder func body(content: Content) -> some View {
        if let namespace, !reduceMotion { content.navigationTransition(.zoom(sourceID: feature, in: namespace)) } else { content.modifier(FadeInWithReducedMotion()) }
    }
}

/// With Reduce Motion, screens the root view switches without animation fade in instead (spec 3.5). Only the first
/// appearance fades: coming back from a pushed page or a sheet shows the screen at once.
struct FadeInWithReducedMotion: ViewModifier {
    @Environment(\.motionReduced) private var reduceMotion
    @State private var shown = false
    func body(content: Content) -> some View {
        content
            .opacity(reduceMotion && !shown ? 0 : 1)
            .onAppear { if !shown { withAnimation(.easeOut(duration: 0.25)) { shown = true } } }
    }
}

/// Feature screens' scroll views report whether they are at the top (`Page` and the achievement wall do).
private struct ScrollAtTopKey: EnvironmentKey { static let defaultValue: (Bool) -> Void = { _ in } }

extension EnvironmentValues {
    var scrollAtTop: (Bool) -> Void {
        get { self[ScrollAtTopKey.self] }
        set { self[ScrollAtTopKey.self] = newValue }
    }
}

extension View {
    /// Pushed pages and sheets keep their scroll position to themselves; only a feature's root list reports.
    func silencesScrollTop() -> some View { environment(\.scrollAtTop) { _ in } }
}

/// Reports to `scrollAtTop` whether the scroll view's content is at (or pulled past) its top.
struct ReportsScrollTop: ViewModifier {
    @Environment(\.scrollAtTop) private var report
    func body(content: Content) -> some View {
        content.onScrollGeometryChange(for: Bool.self, of: { $0.contentOffset.y + $0.contentInsets.top <= 1 }) { _, value in report(value) }
    }
}
