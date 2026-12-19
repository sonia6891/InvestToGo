import SwiftUI
import Charts

/// Every pushed screen above the lobby: a feature's first screen, then everything opened from it.
enum AppRoute: Hashable {
    case feature(Feature), dcaHistory
    case overview, monthDividends(next: Bool), notices, settings, sources, privacy, about
    /// 設定 › 帳號與雲端備份 (2026-12-04 design).
    case account
    /// 設定 › 快速登入: App 上鎖, Face ID and 圖案密碼 (owner 2026-12-17).
    case quickLogin
    case recentDividends, yearDividends, dividendDetail(UUID), dividendForm(id: UUID?, symbol: String?, officialEx: String?, holding: UUID? = nil), dividendDone(UUID)
    case holdingDetail(UUID), holdingForm(id: UUID?, symbol: String?), tradeForm
    case watchlist, basis(String), dexCard(String)
    /// 圖鑑收藏冊: every card slot by series.
    case dexBook
    /// A fund's 詳情 by code. The app pushes `Fund` values; this route is only for `--open detail` (UI tests).
    case fundDetail(String)
    case plan, goal, calculator, comparison, exposure, backup, broker, connection, reminders
    /// 會員 and 換膚, opened from 工具 (spec 5.10, 5.13).
    case member, skins, goalPlanner, backtest, activeTracking
    /// 怪獸月報／年報, from 工具 and from the lobby's notice at the start of a month.
    case report
    /// 到價提醒; `priceAlert` opens it with the form filled in for a code (「設到價提醒」 on a fund's 詳情).
    case priceAlerts, priceAlert(String)
    #if DEBUG
    /// Every skin-kit component for the current skin (debug builds only; UI tests open it with `--open skinKit`).
    case skinKitPreview
    /// The 連續定投 widget's states drawn in the current skin (debug builds only; `--open widgetPreview`).
    case widgetPreview
    #endif
    /// 對戰、訓練 and a challenge's accept screen (contract 2026-12-06 §D.1).
    case battleHome, deckBuilder(preselect: String?, challenge: String?), battleReplay(id: String), cardTraining(code: String), challenge(code: String)
    /// 面對面對戰 (design 2026-12-08 §5.1): 開房間, 加入, 跟小存練習 and the room, from 對戰首頁.
    case faceToFace
    /// 訓練 from 對戰首頁 (使用者 2026-12-13, the nav redesign): pick one of the collected cards, then its `cardTraining`.
    case trainingPicker
    /// 配息行事曆, one holding's 配息紀錄, and one Taipei month's trades (定投紀錄's ticked month).
    case dividendCalendar, holdingDividends(UUID), tradesMonth(YearMonth)
    case combo, comboAdding(String), comboSettings, comboResult, trades, allocation
    /// 會員＋AI's screens: 問怪獸, 組合體檢, a fund's 配息白話解讀, one month's 怪獸戰報, and 會員 opened on the 會員＋AI plan.
    case askPocket, checkup, dividendExplain(String), pocketNarrative(YearMonth), memberAI
    /// 說明書重點 and 語音記帳 (會員＋AI, App/AI), and 集保 PDF 匯入 from 備份與雲端 (its rules work for everyone; only
    /// its fallback asks the AI).
    case prospectus, holdingsPDF, voiceEntry
    /// 金幣商店 from 工具箱 (the lobby's coin sheet opens the same screen inside the sheet).
    case coinShop
    /// 怪獸會員's research tools as 會員's tool list opens them: 成分股反查 on a page of its own, 持股透視 on its
    /// 產業分布 tab, and 價值分析's page to choose a fund, whose 詳情 then opens on its 價值 tab (`fundValue`).
    case stockLookup, industry, valueAnalysis, fundValue(String)
}
struct RouteView: View {
    let route: AppRoute
    var body: some View {
        switch route {
        case .feature(let feature): FeatureScreen(feature: feature)
        case .dcaHistory: DCAHistoryView()
        case .overview: OverviewView()
        case .monthDividends(let next): MonthDividendsView(startNextMonth: next)
        case .notices: NoticesView()
        case .settings: SettingsView()
        case .sources: SourcesView()
        case .privacy: PrivacyView()
        case .quickLogin: QuickLoginView()
        case .account: AccountView()
        case .about: AboutView()
        case .recentDividends: RecentDividendsView()
        case .yearDividends: YearDividendsView()
        case .dividendDetail(let id): DividendDetailView(id: id)
        case .dividendForm(let id, let symbol, let ex, let holding): DividendFormView(id: id, symbol: symbol, officialEx: ex, holding: holding)
        case .dividendDone(let id): DividendDoneView(id: id)
        case .holdingDetail(let id): HoldingDetailView(id: id)
        case .holdingForm(let id, let symbol): HoldingFormView(id: id, symbol: symbol)
        case .tradeForm: TradeFormView()
        case .watchlist: WatchlistView()
        case .basis(let symbol): BasisView(symbol: symbol)
        case .dexCard(let symbol): DexCardView(symbol: symbol)
        case .dexBook: DexBookView()
        case .fundDetail(let symbol): FundDetailBySymbol(symbol: symbol)
        case .plan: PlanView()
        case .goal: GoalView()
        case .calculator: CalculatorView()
        case .comparison: ComparisonView()
        case .exposure: ExposureView()
        case .backup: BackupView()
        case .broker: BrokerView()
        case .connection: ConnectionView()
        case .reminders: ReminderCenterView()
        case .member: MemberView()
        case .skins: SkinsView()
        case .goalPlanner: GoalPlannerView()
        case .backtest: BacktestView()
        case .activeTracking: ActiveTrackingView()
        case .report: PocketReportView()
        case .priceAlerts: PriceAlertsView()
        case .priceAlert(let symbol): PriceAlertsView(symbol: symbol)
        case .combo: ComboView()
        case .comboAdding(let symbol): ComboView(addSymbol: symbol)
        case .comboSettings: ComboSettingsView()
        case .comboResult: ComboResultView()
        case .trades: TradesView()
        case .tradesMonth(let month): TradesView(month: month)
        case .allocation: Page { AllocationSection() }.navigationTitle("資產配置").navigationBarTitleDisplayMode(.inline)
        case .battleHome: BattleHomeView()
        case .deckBuilder(let preselect, let challenge): DeckBuilderView(preselect: preselect, challenge: challenge)
        case .battleReplay(let id): BattleReplayView(id: id)
        case .cardTraining(let code): CardTrainingView(code: code)
        case .challenge(let code): ChallengeAcceptView(code: code)
        case .faceToFace: FaceToFaceHomeView()
        case .trainingPicker: TrainingPickerView()
        case .dividendCalendar: DividendCalendarView()
        case .holdingDividends(let id): HoldingDividendsView(id: id)
        case .askPocket: AskPocketView()
        case .checkup: CheckupView()
        case .dividendExplain(let code): DividendExplainView(code: code)
        case .pocketNarrative(let month): PocketNarrativeView(month: month)
        case .memberAI: MemberView(initialPlan: .ai, lockedOut: MembershipStore.shared.paywalled)
        case .prospectus: ProspectusSummaryView()
        case .holdingsPDF: HoldingsPDFImportView()
        case .voiceEntry: VoiceEntryView()
        case .coinShop: CoinShopView()
        case .stockLookup: Page { StockLookupContent() }.navigationTitle("成分股反查").navigationBarTitleDisplayMode(.inline)
        case .industry: ExposureView(tab: ExposureView.industryTab)
        case .valueAnalysis: ValueAnalysisPicker()
        case .fundValue(let symbol): FundDetailBySymbol(symbol: symbol, section: FundDetail.valueTab)
        #if DEBUG
        case .skinKitPreview: SkinKitPreview()
        case .widgetPreview: WidgetPreview()
        #endif
        }
    }
}
/// 詳情 for a fund code, looked up in the catalogue when the screen is built (`AppRoute.fundDetail` for UI tests, and
/// `AppRoute.fundValue`, which opens it on the 價值 tab).
private struct FundDetailBySymbol: View {
    let symbol: String
    var section = 0
    @EnvironmentObject private var store: PortfolioStore
    var body: some View { FundDetail(fund: store.dexFund(symbol), section: section) }
}
extension View {
    func appRoutes() -> some View {
        navigationDestination(for: AppRoute.self) {
            RouteView(route: $0).modifier(GameBarRoom(form: $0.hidesGameBar)).silencesScrollTop().modifier(TriedFeatureNote(route: $0))
        }
            .navigationDestination(for: Fund.self) { FundDetail(fund: $0).gameBarSpace().silencesScrollTop() }
    }
}
/// Room for the game bar under every pushed screen. A form (持有、配息、交易、組合試算's 設定) instead counts itself
/// on screen, and the bar steps aside while it is up (FORM-DISCARD): 「大廳」 and the quick pick would throw away what
/// is half typed, and the form has its own back button. No room is kept where no bar is drawn.
private struct GameBarRoom: ViewModifier {
    let form: Bool
    @ViewBuilder func body(content: Content) -> some View {
        if form {
            content
                .onAppear { AppRouter.shared.formAppeared() }
                .onDisappear { AppRouter.shared.formGone() }
        } else {
            content.gameBarSpace()
        }
    }
}

/// A row that opens another screen, in the skin's fonts and colours (SKIN-SHELL): an SF Symbol in the skin's accent
/// (no coloured square), the title, a note under it and a chevron, at least 44pt tall. `tint` colours the note and puts
/// a dot before it, for a state that wants attention (同步失敗).
struct SkinLinkLabel: View {
    let icon: String
    let title: String
    let subtitle: String
    var tint: Color? = nil
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon).font(.body.weight(.semibold)).skinForeground(\.accent).frame(width: 28)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).skinFont(.title(15)).skinForeground(\.ink)
                note
            }
            Spacer(minLength: 6)
            Image(systemName: "chevron.right").font(.caption.weight(.semibold)).skinForeground(\.dim)
                .accessibilityHidden(true)
        }
        .padding(.vertical, 4)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
    @ViewBuilder private var note: some View {
        if let tint {
            HStack(spacing: 5) {
                Circle().fill(tint).frame(width: 7, height: 7).accessibilityHidden(true)
                Text(subtitle).skinFont(.body(12)).foregroundStyle(tint)
            }
        } else {
            Text(subtitle).skinFont(.body(12)).skinForeground(\.sub)
        }
    }
}

/* ---------- notices ---------- */
struct AppNotice: Identifiable {
    let id: String
    let kind: String
    /// The skin's picture for the kind (SKIN-SHELL): every skin draws its own.
    let art: SkinArtName
    let text: String
    let day: String
    let route: AppRoute?
    /// The read ids as stored: every notice still showing (`live`) stays, so a read one never turns unread again;
    /// older ids fill what is left of `limit`.
    static func stored(_ ids: Set<String>, live: [String], limit: Int = 300) -> String {
        let kept = ids.intersection(live).sorted()
        let rest = ids.subtracting(live).sorted().suffix(max(0, limit - kept.count))
        return (kept + rest).joined(separator: ",")
    }
    /// The read ids out of `readNotices` as stored.
    static func readIDs(_ stored: String) -> Set<String> { Set(stored.split(separator: ",").map(String.init)) }
    /// The day this phone finished onboarding ("2026-12-06"), or nil before then (and for phones onboarded before the
    /// day was kept).
    static func startedDay(_ defaults: UserDefaults = .standard) -> String? { defaults.string(forKey: Onboarding.startedDayKey) }
    /// Unread: not marked read, and not app news from before this person started (STALE-NOTICES): a fresh install
    /// does not open on a red count for news it never missed.
    static func isUnread(_ notice: AppNotice, read: Set<String>, startedDay: String?) -> Bool {
        if read.contains(notice.id) { return false }
        if notice.id.hasPrefix("app-"), let startedDay, notice.day < startedDay { return false }
        return true
    }
    /// The count on the lobby's 通知 object and 怪獸's bell.
    @MainActor static func unreadCount(_ store: PortfolioStore, readNotices: String, defaults: UserDefaults = .standard) -> Int {
        let read = readIDs(readNotices), started = startedDay(defaults)
        return all(store).filter { isUnread($0, read: read, startedDay: started) }.count
    }
    /// The app's own news, newest first. Dated, so a later install does not count it as unread (`isUnread`).
    static let appNews: [AppNotice] = [
        AppNotice(id: "app-2026-12-06-welcome", kind: "App 重要通知", art: .pocketIcon,
                  text: "存股獸準備好了：大廳、圖鑑與雲端備份都在這裡，先去圖鑑看看吧！", day: "2026-12-06", route: .dexBook),
    ]

    /// Built from the user's dividend records, official announcements for held ETFs and app news.
    @MainActor static func all(_ store: PortfolioStore) -> [AppNotice] {
        let calendar = Calendar.phone, today = calendar.startOfDay(for: Date()), todayText = DataChecks.day()
        let past = calendar.date(byAdding: .day, value: -60, to: today) ?? today, soon = calendar.date(byAdding: .day, value: 14, to: today) ?? today
        var items: [AppNotice] = []
        for x in store.data.dividends where x.status == .paid && x.date >= past && x.date <= Date() {
            items.append(AppNotice(id: "paid-\(x.id.uuidString)", kind: "配息入帳通知", art: .dividends, text: "\(x.symbol) 已入帳股息 \(money(x.amount)) 元", day: DataChecks.day(x.date), route: .dividendDetail(x.id)))
        }
        for x in store.data.dividends where x.status != .paid && x.date >= today && x.date <= soon {
            items.append(AppNotice(id: "due-\(x.id.uuidString)-\(DataChecks.day(x.date))", kind: "配息提醒", art: .reminder, text: "\(x.symbol) 預計 \(monthDay(x.date)) 入帳 \(money(x.amount)) 元", day: todayText, route: .dividendDetail(x.id)))
        }
        let horizon = DataChecks.day(calendar.date(byAdding: .day, value: 30, to: today) ?? today)
        var announced = Set<String>()  // one notice per code and ex-date, however many holdings it has
        for entry in store.officialForHoldings() where entry.event.ex >= todayText && entry.event.ex <= horizon {
            guard announced.insert(entry.symbol + entry.event.ex).inserted else { continue }
            let ex = entry.event.ex.suffix(5).replacingOccurrences(of: "-", with: "/")
            items.append(AppNotice(id: "ex-\(entry.symbol)-\(entry.event.ex)", kind: "除息公告", art: .pocket, text: "\(entry.symbol) 將於 \(ex) 除息\(entry.event.amount.map { "，每單位 \(decimal($0)) 元" } ?? "，金額待公布")", day: todayText, route: .dividendForm(id: nil, symbol: entry.symbol, officialEx: entry.event.ex)))
        }
        // 到價提醒 that fired (spec 5.7: the notification, and a line kept here).
        for alert in store.alerts {
            guard let fired = alert.firedAt, fired >= past else { continue }
            items.append(AppNotice(id: "alert-\(alert.id.uuidString)-\(Int(fired.timeIntervalSince1970))", kind: "到價提醒", art: .goal, text: "\(alert.symbol) 已到你設定的價格（\(alert.condition)）", day: DataChecks.day(fired), route: .priceAlerts))
        }
        // 年底限定｜新訂戶首月半價 (使用者 2026-12-13): to the end of 12/31, only for someone the App Store says can take
        // the offer, with its own prices (`HolidayIntroNotice`). The lobby card's ✕ does not take it off this list.
        if let holiday = HolidayIntroNotice.current(MembershipStore.shared, now: Date(), dismissed: "") {
            items.append(AppNotice(id: HolidayIntroNotice.noticeID, kind: holiday.title, art: .crown, text: holiday.line,
                                   day: HolidayIntroNotice.noticeDay, route: .member))
        }
        items += appNews
        return items.sorted { $0.day > $1.day }
    }
}
struct NoticesView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @AppStorage("readNotices") private var readNotices = ""
    @State private var tab = 0
    var body: some View {
        let all = AppNotice.all(store), read = AppNotice.readIDs(readNotices), started = AppNotice.startedDay()
        let unread = all.filter { AppNotice.isUnread($0, read: read, startedDay: started) }
        let seen = all.filter { !AppNotice.isUnread($0, read: read, startedDay: started) }
        let list = [all, unread, seen][tab]
        let unreadIDs = Set(unread.map(\.id))
        Page {
            SegmentBar(items: ["全部 (\(all.count))", "未讀 (\(unread.count))", "已讀 (\(seen.count))"], selection: $tab, pill: true, filled: true)
            SkinCard {
                VStack(alignment: .leading, spacing: 0) {
                    if list.isEmpty { empty }
                    ForEach(list) { notice in
                        item(notice, unread: unreadIDs.contains(notice.id))
                        if notice.id != list.last?.id { SkinDivider(seed: SkinSeed.of(notice.id)) }
                    }
                }
            }
            NavigationLink(value: AppRoute.reminders) {
                SkinCard { SkinLinkLabel(icon: "bell.badge.fill", title: "提醒中心", subtitle: "除息、入帳、扣款日通知你") }
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("notices-reminders")
            Text("通知依你的配息紀錄、持有 ETF 的官方除息公告與 App 消息整理。").skinFont(.body(11)).skinForeground(\.sub)
        }
        .navigationTitle("通知中心").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !unread.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("全部已讀") { readNotices = AppNotice.stored(read.union(all.map(\.id)), live: all.map(\.id)) }
                        .tint(skin.color(\.accent))
                }
            }
        }
    }
    private var empty: some View {
        VStack(spacing: 8) {
            SkinImage(.reminder).frame(width: 64, height: 64).accessibilityHidden(true)
            Text("沒有通知").skinFont(.title(15)).skinForeground(\.ink)
            Text("配息入帳、除息公告與資料更新會出現在這裡。").skinFont(.body(12)).skinForeground(\.sub)
                .multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 16)
    }
    @ViewBuilder private func item(_ notice: AppNotice, unread: Bool) -> some View {
        if let route = notice.route {
            NavigationLink(value: route) { row(notice, unread: unread) }.buttonStyle(.plain)
                .simultaneousGesture(TapGesture().onEnded { markRead(notice.id) })
        } else {
            Button { markRead(notice.id) } label: { row(notice, unread: unread) }.buttonStyle(.plain)
        }
    }
    @MainActor private func markRead(_ id: String) {
        var ids = AppNotice.readIDs(readNotices); ids.insert(id)
        readNotices = AppNotice.stored(ids, live: AppNotice.all(store).map(\.id))
    }
    private func row(_ notice: AppNotice, unread: Bool) -> some View {
        HStack(spacing: 12) {
            SkinImage(notice.art).frame(width: 34, height: 34).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(notice.kind).skinFont(.title(14)).skinForeground(\.ink)
                    Spacer()
                    Text(DataChecks.date(notice.day).map { monthDay($0, in: GameRules.taipei) } ?? "").skinFont(.mono(11)).monospacedDigit().skinForeground(\.sub)
                }
                Text(notice.text).skinFont(.body(12)).skinForeground(\.sub).multilineTextAlignment(.leading)
            }
            if unread { Circle().fill(skin.color(\.accent)).frame(width: 8, height: 8).accessibilityLabel("未讀") }
        }
        .padding(.vertical, 8)
        .contentShape(Rectangle())
    }
}

/* ---------- asset overview ---------- */
/// What 資產總覽's chart still waits for (OVERVIEW-PAGE).
enum OverviewTrend {
    /// Held codes without a 台幣 quote or a saved history: `TrendMath.portfolio` draws nothing until every one has both.
    static func missing(_ data: Portfolio) -> [String] {
        Array(Set(data.holdings.map(\.symbol))).sorted().filter { data.quotes[$0]?.isTWD != true || data.histories?[$0] == nil }
    }
}
struct OverviewView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var range = ChartRange.year
    @State private var spread = 0
    /// 取得走勢 is fetching, and whether it has tried this visit (then the codes it could not get are named).
    @State private var fetching = false
    @State private var tried = false
    @AppStorage("hideAmounts") private var hidden = false
    private func fund(_ h: Holding) -> Fund { store.funds.first { $0.id == h.symbol } ?? Fund(id: h.symbol, name: h.name, strategy: h.strategy) }
    private func spreadKey(_ h: Holding) -> String {
        switch spread {
        case 0: return fund(h).industry ?? fund(h).assetKind
        case 1: return fund(h).region
        default: return store.data.quotes[h.symbol]?.isTWD == false ? "外幣" : "新台幣"
        }
    }
    var body: some View {
        let summary = store.summary
        let series = TrendMath.portfolio(store.effectiveData)
        Page {
            summaryCard(summary)
            // The range only means something once there is a line to cut (the chips did nothing before).
            if series.count >= 2 {
                SkinSegmented([ChartRange.week, .month, .quarter, .year, .all], selection: $range, look: .plain, identifier: "overview-range")
            }
            trendCard(TrendMath.slice(series, range))
            structureCard(useValue: summary.marketValue != nil)
            spreadCard(useValue: summary.marketValue != nil)
        }
        .navigationTitle("資產總覽").navigationBarTitleDisplayMode(.inline)
        .task { await fetchHistories() }
    }
    private func value(_ h: Holding, useValue: Bool) -> Double { useValue ? (store.marketValue(of: h) ?? 0) : h.cost }

    /// 報酬與配息 at a glance (the promise on 怪獸's link): cost, value, the unrealized and realized results and the total
    /// return with dividends.
    private func summaryCard(_ summary: PortfolioSummary) -> some View {
        SkinSection("報酬與配息") {
            SkinFormRow("投入成本") { amount(summary.cost) }
            SkinDivider(seed: 21)
            SkinFormRow("市值") {
                if let value = summary.marketValue { amount(value) } else { Text("尚缺報價").skinFont(.body(13)).skinForeground(\.sub) }
            }
            SkinDivider(seed: 22)
            SkinFormRow("未實現損益") { change(summary.unrealized, percent: summary.unrealizedPercent) }
            // Only once something was sold: a newcomer sees no 0.
            if summary.sells > 0 {
                SkinDivider(seed: 25)
                SkinFormRow("已實現損益") { change(summary.realized, percent: summary.realizedPercent) }
                    .accessibilityIdentifier("overview-realized")
            }
            SkinDivider(seed: 23)
            SkinFormRow("累計已領配息") { amount(summary.paidTotal) }
            SkinDivider(seed: 24)
            SkinFormRow("含息總報酬", subtitle: "未實現＋已實現＋已領配息") { change(summary.totalReturn, percent: summary.totalReturnPercent) }
        }
        .accessibilityIdentifier("overview-summary")
    }
    private func amount(_ value: Double) -> some View {
        Text(shown(money(value), hidden: hidden)).skinFont(.mono(15)).monospacedDigit().skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.7)
    }
    @ViewBuilder private func change(_ value: Double?, percent: Double?) -> some View {
        if let value, let percent {
            TrendText(percent: percent, amount: value, font: .subheadline.bold(), hidden: hidden)
        } else if let value {
            Text(shown(TrendText.arrowed(value), hidden: hidden)).skinFont(.mono(15)).monospacedDigit().skinForeground(\.ink)
        } else {
            Text("尚缺報價").skinFont(.body(13)).skinForeground(\.sub)
        }
    }

    private func trendCard(_ points: [ValuePoint]) -> some View {
        Card {
            HStack {
                SectionHeading(title: "資產歷史走勢")
                if points.count >= 2, let first = points.first, let last = points.last {
                    let change: Double = (last.value / max(first.value, 0.000001) - 1.0) * 100.0
                    TrendText(percent: change)
                }
            }
            if points.count >= 2 { ValueChart(points: points, showAxes: true, height: 160, tint: skin.color(\.accent)).padding(.top, 12) }
            else { noChart }
        }
    }
    /// No line yet: why, and 取得走勢 for the codes still missing (official closes, no 富果 key needed).
    @ViewBuilder private var noChart: some View {
        let missing = OverviewTrend.missing(store.effectiveData)
        VStack(alignment: .leading, spacing: 10) {
            if store.data.holdings.isEmpty {
                Text("還沒有持有紀錄。").skinFont(.body(13)).skinForeground(\.sub)
            } else {
                Text("每檔持有都取得報價與歷史走勢後才會顯示，不用試算資料代替。").skinFont(.body(12)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                if !missing.isEmpty {
                    HStack(spacing: 12) {
                        Button { Task { await fetchHistories() } } label: { Text(fetching ? "取得中…" : "取得走勢") }
                            .buttonStyle(SkinButtonStyle(primary: true, seed: 7))
                            .disabled(fetching)
                            .accessibilityIdentifier("overview-fetch-history")
                        Text("還差 \(missing.count) 檔").skinFont(.body(13)).skinForeground(\.sub)
                    }
                    if tried && !fetching {
                        Text("這幾檔暫時取不到台幣報價或官方歷史價：\(missing.joined(separator: "、"))").skinFont(.body(11)).skinForeground(\.sub)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
        }
        .padding(.top, 8)
    }
    @MainActor private func fetchHistories() async {
        guard !fetching else { return }
        fetching = true
        await store.fillHeldHistories()
        fetching = false
        tried = true
    }

    private func structureCard(useValue: Bool) -> some View {
        let total = store.data.holdings.reduce(0.0) { $0 + value($1, useValue: useValue) }
        let structure = makeSlices(store.data.holdings, key: { fund($0).assetKind }, value: { value($0, useValue: useValue) })
        return Card {
            SectionHeading(title: "資產結構 (TWD)")
            if structure.isEmpty { Text("還沒有持有紀錄。").skinFont(.body(13)).skinForeground(\.sub).padding(.top, 8) }
            else { DonutChart(slices: structure, center: ("總資產", shown(wanText(total), hidden: hidden)), showAmounts: true, hidden: hidden).padding(.top, 12) }
            Text("\(useValue ? "依持有市值" : "尚缺報價，暫依投入成本")・依 ETF 類型分為股票、債券、商品；不含未記錄的現金。").skinFont(.body(11)).skinForeground(\.sub).padding(.top, 10)
        }
    }
    private func spreadCard(useValue: Bool) -> some View {
        let rows = makeSlices(store.data.holdings, key: { spreadKey($0) }, value: { value($0, useValue: useValue) })
        return Card {
            SectionHeading(title: "持有標的分布")
            SegmentBar(items: ["產業", "國家", "幣別"], selection: $spread, pill: true).padding(.vertical, 12)
            if rows.isEmpty { Text("還沒有持有紀錄。").skinFont(.body(13)).skinForeground(\.sub) } else { BarList(slices: rows) }
            Text(["依 ETF 名稱歸類的主題，債券與商品另列；不是成分股的產業權重（成分股請看持股透視）。", "依基金類型與名稱判斷投資地區。", "依報價的交易幣別；外幣級別不計入台幣市值。"][spread]).skinFont(.body(11)).skinForeground(\.sub).padding(.top, 10)
        }
    }
}

/* ---------- this month's dividends ---------- */
struct MonthDividendsView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var month: Date
    @State private var tab: Int
    @AppStorage("hideAmounts") private var hidden = false
    init(startNextMonth: Bool) {
        let calendar = Calendar.phone, start = calendar.date(from: calendar.dateComponents([.year, .month], from: Date())) ?? Date()
        _month = State(initialValue: startNextMonth ? (calendar.date(byAdding: .month, value: 1, to: start) ?? start) : start)
        _tab = State(initialValue: startNextMonth ? 1 : 0)
    }
    var body: some View {
        let calendar = Calendar.phone
        let entries = store.data.dividends.filter { calendar.isDate($0.date, equalTo: month, toGranularity: .month) }.sorted { $0.date < $1.date }
        let paid = entries.filter { $0.status == .paid }, pending = entries.filter { $0.status != .paid }
        let history = store.data.dividends.filter { $0.status == .paid && $0.date < month }.sorted { $0.date > $1.date }.prefix(3)
        Page {
            MonthSwitcher(month: $month)
            HStack(spacing: 10) {
                bigTile("已領配息", amount: paid.reduce(0) { $0 + $1.amount }, note: "\(paid.count) 筆已入帳", art: .dividends, strong: false)
                bigTile("待領配息", amount: pending.reduce(0) { $0 + $1.amount }, note: "\(pending.count) 筆預估入帳", art: .reminder, strong: true)
            }
            SegmentBar(items: ["已領配息 (\(paid.count))", "待領配息 (\(pending.count))"], selection: $tab, pill: true, filled: true)
            Card(padding: 12) {
                let list = tab == 0 ? paid : pending
                if list.isEmpty { Text("這個月沒有紀錄。").skinFont(.body(13)).skinForeground(\.sub).padding(4) }
                ForEach(list) { item in NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendDateRow(item: item, hidden: hidden) }.buttonStyle(.plain) }
            }
            HStack {
                SectionHeading(title: "歷史紀錄")
                NavigationLink(value: AppRoute.yearDividends) {
                    HStack(spacing: 2) { Text("查看全部"); Image(systemName: "chevron.right") }.skinFont(.title(12)).skinForeground(\.accent)
                        .frame(minHeight: 44).contentShape(Rectangle())
                }
            }
            Card(padding: 12) {
                if history.isEmpty { Text("還沒有更早的已入帳紀錄。").skinFont(.body(13)).skinForeground(\.sub).padding(4) }
                ForEach(Array(history)) { item in NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendDateRow(item: item, hidden: hidden) }.buttonStyle(.plain) }
            }
        }
        .navigationTitle("本月股息").navigationBarTitleDisplayMode(.inline)
    }
    /// One month total on the skin's card with the skin's picture; the pending one in the skin's strong colour.
    private func bigTile(_ title: String, amount: Double, note: String, art: SkinArtName, strong: Bool) -> some View {
        HStack(spacing: 6) {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).skinFont(.title(12)).skinForeground(\.ink)
                Text(shown(money(amount), hidden: hidden)).skinFont(.big(22)).monospacedDigit()
                    .foregroundStyle(strong ? skin.color(\.accent) : skin.color(\.ink)).minimumScaleFactor(0.6).lineLimit(1)
                Text(note).skinFont(.body(11)).skinForeground(\.sub)
            }
            Spacer(minLength: 0)
            SkinImage(art).frame(width: 50, height: 50).accessibilityHidden(true)
        }
        .padding(12)
        .skinCardSurface()
    }
}
struct MonthSwitcher: View {
    @Binding var month: Date
    var body: some View {
        HStack(spacing: 18) {
            Button { change(-1) } label: { Image(systemName: "chevron.left").padding(8).frame(minWidth: 44, minHeight: 44) }.accessibilityLabel("上一個月")
            Text("\(String(Calendar.phone.component(.year, from: month)))年 \(Calendar.phone.component(.month, from: month))月").skinFont(.title(18)).monospacedDigit().skinForeground(\.ink).frame(minWidth: 130)
            Button { change(1) } label: { Image(systemName: "chevron.right").padding(8).frame(minWidth: 44, minHeight: 44) }.accessibilityLabel("下一個月")
        }
        .skinForeground(\.accent)
        .frame(maxWidth: .infinity)
    }
    private func change(_ amount: Int) { month = Calendar.phone.date(byAdding: .month, value: amount, to: month) ?? month }
}
/// Date box, ETF, status and amount: the design's dividend list row.
struct DividendDateRow: View {
    @EnvironmentObject var store: PortfolioStore
    let item: Dividend
    var hidden = false
    var body: some View {
        HStack(spacing: 10) {
            DateBox(date: item.date)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) { Text(item.symbol).skinFont(.title(14)); Text(store.name(for: item.symbol)).skinFont(.body(13)).lineLimit(1) }.skinForeground(\.ink)
                StatusPill(status: item.status)
            }
            Spacer(minLength: 6)
            Text(shown(money(item.amount), hidden: hidden)).skinFont(.mono(14)).monospacedDigit().skinForeground(\.ink)
            Image(systemName: "chevron.right").font(.caption).skinForeground(\.dim)
        }
        .padding(.vertical, 6)
        .contentShape(Rectangle())
    }
}

/* ---------- settings ---------- */
/// 設定's account row: who is signed in and whether the cloud has every change (SYNC-STATUS-ROW).
struct SyncRow: Equatable {
    enum Tone: Equatable { case normal, waiting, failed }
    let text: String
    let tone: Tone
    /// `synced`: the cloud has answered at least once this launch (`CloudSync.lastSynced`).
    static func of(provider: String?, status: CloudSync.Status, pending: Bool, synced: Bool) -> SyncRow {
        guard let provider else { return SyncRow(text: "未登入", tone: .normal) }
        let state: String, tone: Tone
        switch status {
        case .syncing: state = "同步中…"; tone = .normal
        case .failed: state = "同步失敗"; tone = .failed
        case .waiting: state = "有變更尚未同步"; tone = .waiting
        case .idle, .synced:
            if pending { state = "有變更尚未同步"; tone = .waiting }
            else if synced || status == .synced { state = "已同步"; tone = .normal }
            else { state = "自動同步"; tone = .normal }
        }
        return SyncRow(text: "已用 \(provider) 登入・\(state)", tone: tone)
    }
}
struct SettingsView: View {
    @EnvironmentObject var store: PortfolioStore
    @AppStorage("hideAmounts") private var hidden = false
    @AppStorage(SellCosts.netKey) private var netValue = true
    /// 音效 (`pocket.sound`): the skins' confirm sounds and the carousel tick; and the worn skin's name.
    @ObservedObject private var skins = SkinStore.shared
    @ObservedObject private var account = AccountStore.shared
    @ObservedObject private var sync = CloudSync.shared
    @ObservedObject private var appLock = AppLock.shared
    @State private var feeRates: [String: FeeRate] = [:]
    /// The broker app the lobby's 「打開我的券商」 opens, and its picker (a long press on the button changes it too).
    @AppStorage(BrokerApps.chosenKey) private var brokerKey = ""
    @State private var pickingBroker = false
    var body: some View {
        Page {
            // 訂閱方案 first: the owner (2026-12-18) could not find where to buy (「找不到去哪裡購買」); it is the same page
            // as 工具 › 訂閱方案・外觀主題.
            SkinSection {
                link("crown.fill", "訂閱方案", "看方案、訂閱或管理訂閱", .member).accessibilityIdentifier("settings-plans")
            }
            // 外觀主題 replaces the 淺色／深色 picker, which nothing read: the skin decides light or dark (APPEARANCE-PICKER).
            SkinSection {
                link("paintpalette.fill", "外觀主題", "目前：\(skins.skin.name)", .skins).accessibilityIdentifier("settings-skins")
                SkinDivider(seed: 3)
                SkinFormRow("隱藏金額") { Toggle("隱藏金額", isOn: $hidden).toggleStyle(SkinToggleStyle(showsLabel: false)).accessibilityIdentifier("settings-hide-amounts") }
                SkinDivider(seed: 5)
                SkinFormRow("音效") { Toggle("音效", isOn: $skins.soundOn).toggleStyle(SkinToggleStyle(showsLabel: false)).accessibilityIdentifier("settings-sound") }
            }
            feeSection
            brokerSection
            SkinSection { accountLink }
                .accessibilityIdentifier("settings-account")
            SkinSection {
                link("cylinder.split.1x2.fill", "資料更新", "報價、配息與 ETF 名單的更新狀態", .sources)
                SkinDivider(seed: 11)
                link("icloud.and.arrow.up.fill", "備份與雲端", "雲端同步、備份檔與復原副本", .backup)
                SkinDivider(seed: 12)
                link("key.fill", "富果行情連線", "使用你自己的 API Key", .connection)
                SkinDivider(seed: 13)
                link("faceid", "快速登入", quickLoginSubtitle, .quickLogin).accessibilityIdentifier("settings-quick-login")
                SkinDivider(seed: 15)
                link("checkmark.shield.fill", "隱私與安全", "App 上鎖・資料存放與金鑰保存", .privacy)
                SkinDivider(seed: 14)
                link("info.circle.fill", "關於存股獸", "版本・使用說明", .about)
            }
        }
        .navigationTitle("設定").navigationBarTitleDisplayMode(.inline)
        // Here a pick is only remembered, not opened: the lobby's button opens it (see App/Lobby/BrokerLink.swift).
        .sheet(isPresented: $pickingBroker) { BrokerPickerSheet { _ in } }
    }
    /// 我的券商 App: which broker 「打開我的券商」 opens, and a way to change it (其他 there changes nothing).
    private var brokerSection: some View {
        let broker = BrokerApps.broker(brokerKey)
        return SkinSection(footer: BrokerApps.settingsNote) {
            Button { pickingBroker = true } label: {
                SkinLinkLabel(icon: "arrow.up.forward.app", title: BrokerApps.settingsTitle,
                              subtitle: broker.map { "\($0.name)・\($0.app)" } ?? "還沒選，第一次按「打開我的券商」時會問你")
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(BrokerApps.settingsTitle)：\(broker?.name ?? "還沒選")")
            .accessibilityHint(BrokerApps.changeTitle)
            .accessibilityIdentifier("settings-broker-app")
        }
    }
    private var accountLink: some View {
        let row = SyncRow.of(provider: account.session?.providerName, status: sync.status, pending: sync.pending, synced: sync.lastSynced != nil)
        let tint: Color? = row.tone == .failed ? Palette.red : (row.tone == .waiting ? Palette.orange : nil)
        return NavigationLink(value: AppRoute.account) {
            SkinLinkLabel(icon: "person.crop.circle.fill", title: "帳號與雲端備份", subtitle: row.text, tint: tint)
        }
        .buttonStyle(.plain)
    }
    private var feeSection: some View {
        // The brokers in the holdings, then a default for any other.
        let keys: [String] = Set(store.data.holdings.map { SellCosts.brokerKey($0.broker) }).filter { !$0.isEmpty }.sorted()
        let brokers: [String] = keys + [""]
        return SkinSection(footer: netValue ? "市值＝股數 × 收盤價 − 預估賣出手續費（0.1425% × 折扣，無條件捨去，不低於最低手續費）− 證交稅（ETF 0.1%；被動式債券 ETF 2026 年底前免稅，主動式、槓桿、反向型除外）。國泰、永豐金、元大、富邦、凱基、群益先帶入常見的電子下單優惠，其他券商用原價（不打折、最低 20 元）；每個帳戶的優惠不同，請改成你自己的折扣。融資部位用同一家券商的折扣。"
                           : "市值＝股數 × 收盤價，不扣賣出手續費與證交稅。") {
            SkinFormRow("市值扣除預估賣出費用") {
                Toggle("市值扣除預估賣出費用", isOn: $netValue).toggleStyle(SkinToggleStyle(showsLabel: false)).accessibilityIdentifier("settings-net-value")
            }
            if netValue {
                ForEach(brokers, id: \.self) { broker in
                    SkinDivider(seed: SkinSeed.of(broker))
                    SettingsFeeRow(broker: broker, rates: $feeRates)
                }
            }
        }
        .onChange(of: netValue) { _, _ in store.objectWillChange.send() }
        .onAppear { feeRates = SellCosts.rates() }
    }
    private func link(_ icon: String, _ title: String, _ subtitle: String, _ route: AppRoute) -> some View {
        NavigationLink(value: route) { SkinLinkLabel(icon: icon, title: title, subtitle: subtitle) }.buttonStyle(.plain)
    }
    /// What 快速登入 has on: 「Face ID・圖案密碼」, or how to start.
    private var quickLoginSubtitle: String {
        guard appLock.isOn else { return "用 Face ID 或圖案密碼解鎖 App" }
        let on = [appLock.faceIDOn && appLock.biometry != .none ? appLock.biometry.name : nil, appLock.patternOn ? "圖案密碼" : nil].compactMap { $0 }
        return on.isEmpty ? "已上鎖・用 6 位數密碼解鎖" : "已開啟：\(on.joined(separator: "・"))"
    }
}

/// 設定 › 快速登入 (owner 2026-12-17): App 上鎖 first (the passcode every quicker way falls back to), then Face ID and
/// 圖案密碼.
struct QuickLoginView: View {
    var body: some View {
        Page {
            AppLockSettingsCard()
            QuickLoginCard()
        }
        .navigationTitle("快速登入").navigationBarTitleDisplayMode(.inline)
    }
}
/// One broker's discount and minimum fee in the skin's fields (with the keyboard's 「完成」); editing either stores the
/// broker's own rate. What is typed stays as typed while it reads as the rate ("2." on the way to 2.8).
private struct SettingsFeeRow: View {
    @EnvironmentObject var store: PortfolioStore
    let broker: String
    @Binding var rates: [String: FeeRate]
    @State private var discountText = ""
    @State private var minimumText = ""
    private var current: FeeRate { rates[broker] ?? (broker.isEmpty ? SellCosts.standard : SellCosts.preset(for: broker) ?? rates[""] ?? SellCosts.standard) }
    private var name: String { broker.isEmpty ? "其他券商（預設）" : broker }
    private var key: String { broker.isEmpty ? "default" : broker }
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Text(name).skinFont(.title(14)).skinForeground(\.ink)
                if rates[broker] == nil {
                    if SellCosts.preset(for: broker) != nil { Text("常見優惠").skinFont(.title(11)).skinForeground(\.accent) }
                    else { Text(broker.isEmpty || rates[""] == nil ? "未設定・原價" : "未設定・用預設").skinFont(.title(11)).foregroundStyle(Palette.orange) }
                }
            }
            HStack(spacing: 8) {
                SkinField("10", text: $discountText, unit: "折", keyboard: .decimalPad, identifier: "settings-fee-discount-\(key)")
                SkinField("20", text: $minimumText, unit: "元", keyboard: .decimalPad, identifier: "settings-fee-minimum-\(key)")
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel("\(name) 手續費折扣（折）與最低手續費（元）")
        }
        .padding(.vertical, 6)
        .onAppear { syncTexts() }
        .onChange(of: current) { _, _ in syncTexts() }
        .onChange(of: discountText) { _, value in if let number = BrokerFeeRows.number(value), number != current.discount { save(\.discount, number) } }
        .onChange(of: minimumText) { _, value in if let number = BrokerFeeRows.number(value), number != current.minimum { save(\.minimum, number) } }
    }
    private func syncTexts() {
        if BrokerFeeRows.number(discountText) != current.discount { discountText = BrokerFeeRows.plain(current.discount) }
        if BrokerFeeRows.number(minimumText) != current.minimum { minimumText = BrokerFeeRows.plain(current.minimum) }
    }
    private func save(_ path: WritableKeyPath<FeeRate, Double>, _ value: Double) {
        var rate = current; rate[keyPath: path] = value
        rates[broker] = rate.valid
        SellCosts.save(rates)
        store.objectWillChange.send()
    }
}

/// 資料更新's 市場報價 row, from what the live feed reports (LIVE-STATUS): a saved key is not 盤中即時 by itself.
struct QuoteFeedRow: Equatable {
    enum Tone: Equatable { case ok, info, waiting, alert }
    let status: String
    let tone: Tone
    /// The feed's own words (key rejected, rate limit, key in use elsewhere), shown under the row.
    let note: String?
    static func of(hasKey: Bool, status: LiveStatus) -> QuoteFeedRow {
        guard hasKey else { return QuoteFeedRow(status: "每日收盤", tone: .info, note: nil) }
        if !status.note.isEmpty { return QuoteFeedRow(status: "連線提醒", tone: .alert, note: status.note) }
        if status.running { return QuoteFeedRow(status: "盤中即時", tone: .ok, note: nil) }
        if !status.marketOpen { return QuoteFeedRow(status: "收盤後", tone: .info, note: nil) }
        if status.connecting || status.reconnecting { return QuoteFeedRow(status: "連線中", tone: .waiting, note: nil) }
        return QuoteFeedRow(status: "未連線", tone: .waiting, note: nil)
    }
}
struct SourcesView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var hasKey = false
    var body: some View {
        let lastTrade = (store.data.trades ?? []).max { $0.date < $1.date }
        Page {
            Card(padding: 12) {
                quoteRow
                SkinDivider(seed: 31)
                row("bag.fill", "我的持有", status: "已儲存", tint: Palette.green, lines: ["最後異動：\(lastTrade.map { ymdText($0.date) } ?? "—")"]) {
                    NavigationLink("匯入／更新", value: AppRoute.broker)
                }
                SkinDivider(seed: 32)
                row("calendar", "配息資料", status: "官方公告", tint: Palette.green, lines: ["更新：上市 \(store.official.sources["twse"] ?? "—")・上櫃 \(store.official.sources["tpex"] ?? "—")"]) {
                    Button(store.officialRefreshing ? "更新中…" : "立即更新") { Task { await store.refreshOfficial() } }.disabled(store.officialRefreshing)
                }
                SkinDivider(seed: 33)
                row("list.bullet.rectangle", "ETF 名單", status: "官方名單", tint: Palette.green, lines: ["上市資料日 \(store.catalog?.listedDate ?? "—")・上櫃取得日 \(store.catalog?.fetchedDay ?? "—")", "共 \(store.catalog?.funds.count ?? 0) 個代號"]) {
                    Button(store.catalogRefreshing ? "更新中…" : "立即更新") { Task { await store.refreshCatalog() } }.disabled(store.catalogRefreshing)
                }
                SkinDivider(seed: 34)
                row("clock.arrow.circlepath", "回測歷史資料", status: "官方資料", tint: Palette.green, lines: ["證交所：個股日成交資訊、除權除息計算結果表、ETF 分割", "櫃買中心：個股日成交資訊、除權除息計算結果表", "按下開始回測才下載，存在手機裡"]) { EmptyView() }
                SkinDivider(seed: 35)
                row("square.grid.2x2", "ETF 成分股", status: "投信官網", tint: Palette.green, lines: ["投信官網公開的持股：元大、國泰、富邦、群益、復華、中國信託", "其他投信：存了富果金鑰時向富果查詢", "按下更新成分股才下載，每檔一天一次"]) { EmptyView() }
                // 外部整合 does nothing yet (a button that cannot be pressed): out of sight until it does (`Upcoming`).
                if Upcoming.visible {
                    SkinDivider(seed: 36)
                    row("powerplug.fill", "外部整合", status: "未連線", tint: Palette.red, lines: ["第三方券商整合（開發中）"]) { Button("連結帳戶") {}.disabled(true) }
                }
            }
            if let message = store.officialMessage ?? store.catalogMessage { Text(message).skinFont(.body(11)).skinForeground(\.sub) }
            Text("你自己的配息紀錄仍以券商入帳為準；官方資料用來帶入每單位金額與日期、推算配息頻率。上櫃 ETF 只有近期除權息預告，沒有歷史紀錄與發放日。").skinFont(.body(11)).skinForeground(\.sub)
        }
        .navigationTitle("資料更新").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button { Task { await store.refreshOfficial(); if !store.data.holdings.isEmpty { await store.refresh() } } } label: { Image(systemName: "arrow.clockwise") }
                    .tint(skin.color(\.accent)).accessibilityLabel("全部更新")
            }
        }
        .onAppear { hasKey = !((try? SecureKey.read()) ?? "").isEmpty }
    }
    /// 市場報價: the feed's own state with a key (盤中即時 only while it runs), else each day's close.
    private var quoteRow: some View {
        let feed = QuoteFeedRow.of(hasKey: hasKey, status: store.liveStatus)
        let latest = store.liveStatus.lastUpdate ?? store.data.quotes.values.map(\.fetchedAt).max()
        var lines: [String] = hasKey ? ["最後更新：\(latest.map { $0.formatted(date: .numeric, time: .shortened) } ?? "—")"]
                           : ["收盤資料日：\(store.daily?.day.replacingOccurrences(of: "-", with: "/") ?? "—")", "看盤中即時價：在「行情連線」貼上自己的金鑰"]
        if let note = feed.note { lines.append(note) }
        return row("chart.bar.fill", "市場報價（台股）", status: feed.status, tint: tint(feed.tone), lines: lines, alertLine: feed.note) {
            Button(store.refreshing ? "更新中…" : "立即更新") { Task { await store.refresh() } }.disabled(store.refreshing)
        }
        .accessibilityIdentifier("sources-quotes")
    }
    private func tint(_ tone: QuoteFeedRow.Tone) -> Color {
        switch tone {
        case .ok: return Palette.green
        case .info: return skin.color(\.accent)
        case .waiting: return Palette.orange
        case .alert: return Palette.red
        }
    }
    private func row<Action: View>(_ icon: String, _ title: String, status: String, tint: Color, lines: [String], alertLine: String? = nil,
                                   @ViewBuilder action: () -> Action) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: icon).font(.title3.weight(.semibold)).skinForeground(\.accent).frame(width: 32, height: 32).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                HStack(spacing: 6) { Text(title).skinFont(.title(14)).skinForeground(\.ink); SkinTag("● \(status)", tint: tint) }
                ForEach(lines, id: \.self) { line in
                    if line == alertLine { Text(line).skinFont(.body(11)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
                    else { Text(line).skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true) }
                }
            }
            Spacer(minLength: 4)
            action().buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(title)))
        }.padding(.vertical, 8)
    }
}
struct PrivacyView: View {
    @ObservedObject private var membership = MembershipStore.shared
    var body: some View {
        Page {
            Card {
                heading("資料存放")
                paragraph("持有、配息與交易紀錄存在這支 iPhone，並備份到你登入的帳號（雲端備份，存放在 Supabase 的伺服器，傳輸全程加密），換手機登入同一個帳號就會回來；也可在「備份與雲端」另外匯出。富果金鑰與 App 上鎖密碼不會離開這支手機。下方的當機回報不含這些紀錄。")
                NavigationLink("帳號與雲端備份", value: AppRoute.account).skinFont(.title(14)).skinForeground(\.accent)
                    .frame(minHeight: 44).padding(.top, 2)
            }
            // Release builds report crashes and load failures to Sentry (Task 14); the privacy manifest declares
            // CrashData and OtherDiagnosticData, and this card says the same in words (final review I4).
            Card {
                heading("當機回報")
                VStack(alignment: .leading, spacing: 6) {
                    Text("App 當機、卡住或資料載入失敗時，會把診斷資料傳到 Sentry（當機回報服務），幫我們找出問題。")
                    Text("會傳送：當機時的程式堆疊、裝置型號、iOS 版本、App 版本，以及哪一種資料載入失敗。")
                    Text("不會傳送：持股、金額、名稱、配息與交易紀錄，也不傳送你的帳號或可識別你本人的資料；訊息裡的數字會先遮掉。")
                    Text("這些資料不和你的身分連結，也不用來追蹤或投放廣告。")
                }.skinFont(.body(13)).skinForeground(\.sub).padding(.top, 6)
            }
            .accessibilityIdentifier("privacy-crash-reports")
            // Meta App Events (App/Telemetry/MetaEvents.swift, on in release builds): said here in words, as Sentry is.
            Card {
                heading("廣告成效（Meta）")
                VStack(alignment: .leading, spacing: 6) {
                    Text("為了知道廣告帶來多少下載，App 會用 Meta（Facebook）的工具回報：安裝、開啟 App、第一次記下一筆紀錄（只回報有記，不含內容），以及購買會員時的方案、價格與幣別，連同工具運作所需的裝置基本資訊。")
                    Text("不會傳送：持股、投資金額、配息與交易紀錄，也不傳送你的帳號、電子郵件或姓名。")
                    Text("不收集廣告識別碼，所以不會跳出「允許追蹤」的詢問。")
                }.skinFont(.body(13)).skinForeground(\.sub).padding(.top, 6)
            }
            .accessibilityIdentifier("privacy-meta")
            // Battles keep a nickname and the five cards in the cloud (backend package B): said here in words.
            Card {
                heading("對戰與暱稱")
                paragraph("發出或接受挑戰時，你的暱稱和出戰的 5 張卡（含訓練等級）會存在雲端，只有對戰雙方看得到；對手看不到你的持股、金額和電子郵件。等待中的挑戰 7 天後失效，完成的對戰保留 1 年；刪除帳號時會一併刪除。")
            }
            .accessibilityIdentifier("privacy-battle")
            // 會員＋AI (packages I1, I2): what reaches the AI service, said as the privacy policy says it. Shown where
            // the plan is offered or its tools are open, like every other 會員＋AI word in the app.
            if membership.showsAIPlan || membership.showsAITools || membership.hasAI || membership.aiTrial {
                AskVoicePrivacy()
                aiCard
            }
            Card { heading("富果金鑰"); paragraph("使用 iOS Keychain 保存，只傳給富果官方 API，不寫入備份。") }
            // App 上鎖 (2026-11-22 design): the passcode and 變更密碼; Face ID and 圖案密碼 in 快速登入 under it.
            AppLockSettingsCard()
            QuickLoginCard()
            // 產品工作站 (2026-11-22 design): the anonymous daily open, on by default.
            UsageStatsSettingsCard()
            Link("隱私權政策", destination: MemberView.privacy).skinFont(.title(14)).skinForeground(\.accent)
                .frame(minHeight: 44).accessibilityIdentifier("privacy-policy")
        }
        .navigationTitle("隱私與安全").navigationBarTitleDisplayMode(.inline)
    }
    private var aiCard: some View {
        Card {
            heading("AI 助手（會員＋AI）")
            paragraph("其他 AI 功能會透過我們的伺服器，把你送出的內容交給 Anthropic 的 Claude 處理。我們不會另外提供你的帳號、電子郵件或姓名，也不會保存內容或拿去訓練 AI。伺服器只記每月用了幾次。回答僅供參考，不構成投資建議。")
            paragraph("說明書重點與集保 PDF 匯入在手機上讀取 PDF，只有按下按鈕時才送出其中的文字。")
            paragraph("語音記帳只在你點一下之後才聽，聲音交給 Apple 的語音辨識，不會錄下來，也不會傳到我們的伺服器。說完後，辨識出的文字會連同你持有的 ETF 代號與名稱，經由我們的伺服器交給 AI 整理成一筆，你確認後才會記下。App 不會在背景聆聽。")
        }
        .accessibilityIdentifier("privacy-ai")
    }
    private func heading(_ text: String) -> some View { Text(text).skinFont(.title(16)).skinForeground(\.ink) }
    private func paragraph(_ text: String) -> some View {
        Text(text).skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true).padding(.top, 6)
    }
}
/// 「傳送匿名使用統計」: turned off, nothing is sent and the waiting events are cleared (`UsageReporter`).
struct UsageStatsSettingsCard: View {
    @AppStorage(UsageReporter.enabledKey) private var on = true

    var body: some View {
        Card {
            HStack(spacing: 12) {
                Text("傳送匿名使用統計").skinFont(.title(16)).skinForeground(\.ink)
                Spacer(minLength: 8)
                Toggle("傳送匿名使用統計", isOn: Binding(get: { on }, set: { value in
                    on = value
                    UsageStats.switched(on: value)
                }))
                .toggleStyle(SkinToggleStyle(showsLabel: false))
                .accessibilityIdentifier("usage-stats-toggle")
            }
            Text("只傳匿名安裝碼、平台、App 版本、地區與開啟時間，每天最多一次；持股、金額與交易紀錄不會放進使用統計，也不會和你的帳號連結。")
                .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true).padding(.top, 6)
        }
    }
}
struct AboutView: View {
    @EnvironmentObject var store: PortfolioStore
    var body: some View {
        Page {
            Card {
                VStack(spacing: 8) {
                    // The mascot, as on the lock screen: the old 投資袋著走 pocket logo is gone (ABOUT-RENAME).
                    SkinStage(size: 84) { Image("Mascot").resizable().interpolation(.high).scaledToFit().padding(6) }
                        .accessibilityHidden(true)
                    Text("存股獸").skinFont(.title(20)).skinForeground(\.ink)
                    Text("版本 \(Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "")").skinFont(.mono(11)).skinForeground(\.sub)
                }.frame(maxWidth: .infinity)
            }
            Card {
                heading("使用說明")
                VStack(alignment: .leading, spacing: 6) {
                    Text("登入後備份到雲端；未登入時只存在這支手機。")
                    Text("策略分類依 ETF 名稱規則整理，不是投資建議或收益保證。沒有可靠資料的欄位不顯示估計值；試算結果是情境假設。")
                }
                .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true).padding(.top, 6)
            }
            Card {
                heading("資料來源與授權")
                VStack(alignment: .leading, spacing: 8) {
                    Text("每日開盤、收盤價與指數衍生自臺灣證券交易所「上市個股日成交資訊」「每日收盤行情－大盤統計資訊」及證券櫃檯買賣中心「上櫃股票收盤行情」「櫃買指數歷史資料」，該資料係依據政府資料開放授權條款（Open Government Data License）進行公眾釋出，使用者於遵守本條款各項規定之前提下，得利用之。")
                    Link("政府資料開放授權條款：data.gov.tw/license", destination: URL(string: "https://data.gov.tw/license")!).skinFont(.title(13)).skinForeground(\.accent)
                    Text("ETF 名單（臺灣證券交易所「基金基本資料彙總表」）與配息公告（「上市股票除權除息預告表」「上櫃股票除權除息預告表」）同樣取自兩所的開放資料。使用你自己的富果金鑰時，盤中行情由富果提供；資訊來源：臺灣證券交易所、證券櫃檯買賣中心。")
                    Text("本 App 與上述機構沒有合作或背書關係；資料僅供參考，交易請以券商與交易所公告為準。")
                }.skinFont(.body(13)).skinForeground(\.sub).padding(.top, 6)
            }
        }
        .navigationTitle("關於存股獸").navigationBarTitleDisplayMode(.inline)
    }
    private func heading(_ text: String) -> some View { Text(text).skinFont(.title(16)).skinForeground(\.ink) }
}
