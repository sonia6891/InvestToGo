import SwiftUI
import UIKit
import Charts

/// "10/22 除息・11/11 發放・每單位 1.35 元" for an official distribution.
func officialSummary(_ event: OfficialDistribution, separator: String = "・") -> String {
    let ex = event.ex.suffix(5).replacingOccurrences(of: "-", with: "/")
    let pay: String = event.pay.isEmpty ? "" : "\(separator)\(event.pay.suffix(5).replacingOccurrences(of: "-", with: "/")) 發放"
    let amount: String = event.amount.map { "每單位 \(decimal($0)) 元" } ?? "金額待公布"
    return "\(ex) 除息\(pay)\(separator)\(amount)"
}
private func verb(_ item: Dividend) -> String { item.status == .paid ? "入帳" : (item.status == .announced ? "發放" : "預估") }
/// The skin colour a dividend status is tagged in: received in the accent, announced in ink, estimated quieter. Never
/// the up / down colours, which mean gains and losses.
func dividendStatusTone(_ status: DividendStatus) -> KeyPath<SkinColors, UInt32> {
    switch status {
    case .paid: return \SkinColors.accent
    case .announced: return \SkinColors.ink
    case .estimated: return \SkinColors.sub
    }
}
/// "2026年11月配息".
private func dividendMonthTitle(_ date: Date) -> String {
    "\(String(Calendar.phone.component(.year, from: date)))年\(Calendar.phone.component(.month, from: date))月配息"
}
/// A dividend record as a row of the lists (配息紀錄, 近期配息, 年度配息統計): code and name, the day and what
/// happened, its status as the skin's tag and the amount, on the skin's card.
struct DividendAccentRow: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    let item: Dividend
    var hidden = false
    var body: some View {
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(item.symbol).skinFont(.title(14))
                    Text(store.name(for: item.symbol)).skinFont(.body(13)).lineLimit(1)
                }
                .skinForeground(\.ink)
                Text("\(ymdText(item.date)) \(verb(item))").skinFont(.body(11)).skinForeground(\.sub)
            }
            Spacer(minLength: 4)
            SkinTag(item.status.rawValue, tint: skin.color(dividendStatusTone(item.status)))
            Text("\(shown(money(item.amount), hidden: hidden)) 元").skinFont(.mono(13)).skinForeground(\.ink).lineLimit(1)
            Text("›").skinFont(.mono(14)).skinForeground(\.sub).accessibilityHidden(true)
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .frame(minHeight: 44)
        .skinCardSurface()
        .contentShape(Rectangle())
    }
}

/// 配息's figures for the current year (spec 5.8): what was received so far, in how many payments, the months that
/// had one, and the same period of last year to compare with. Only received (paid) records count.
struct DividendYear: Equatable {
    var total: Double = 0
    var count = 0
    var months: Set<Int> = []
    /// Received from 1 January to this day, a year ago.
    var previous: Double = 0

    static func of(_ dividends: [Dividend], now: Date, calendar: Calendar = .phone) -> DividendYear {
        let year = calendar.component(.year, from: now)
        let paid = dividends.filter { $0.status == .paid }
        let thisYear = paid.filter { calendar.component(.year, from: $0.date) == year }
        let cutoff = calendar.date(byAdding: .year, value: -1, to: now) ?? now
        let lastYear = paid.filter { calendar.component(.year, from: $0.date) == year - 1 && $0.date <= cutoff }
        return DividendYear(total: thisYear.reduce(0) { $0 + $1.amount }, count: thisYear.count,
                            months: Set(thisYear.map { calendar.component(.month, from: $0.date) }),
                            previous: lastYear.reduce(0) { $0 + $1.amount })
    }

    /// 「領了 7 次 · 比去年多 1,920」; just the count when last year's same period had nothing to compare with.
    func tag(hidden: Bool) -> String {
        let times = "領了 \(count) 次"
        guard previous > 0 else { return times }
        let difference = (total - previous).rounded()
        if difference == 0 { return "\(times) · 和去年同期一樣" }
        return "\(times) · 比去年\(difference > 0 ? "多" : "少") \(shown(money(abs(difference)), hidden: hidden))"
    }
}

/// What a newcomer's 配息 (no records, nothing held) shows below 「記一筆配息」 (2026-12-13 redesign): the four sections a
/// filled page links to, always in this order, each saying what will appear there and offering one next step. No
/// figures at all, so never an NT$ 0 (ruling R15).
struct DividendStarter: Identifiable, Equatable {
    enum Kind: String, CaseIterable {
        case calendar, recent, month, year
    }
    enum Step: Equatable {
        /// 配息行事曆, which already marks the announced days of 自選 codes.
        case openCalendar
        /// 找 ETF, to pick something to watch or hold.
        case findETF
        /// 新增持有 (「＋ 加一檔」).
        case addHolding
        /// 記一筆配息's form.
        case logDividend
    }
    let kind: Kind
    let title: String
    let detail: String
    let step: Step
    let stepTitle: String
    var id: String { kind.rawValue }

    /// `watching`: whether 自選 has any code, whose ex-dividend and payment days the calendar can show before anything
    /// is held or logged; without one the calendar would be empty, so its step is 找 ETF instead.
    static func sections(watching: Bool) -> [DividendStarter] {
        Kind.allCases.map { (kind: Kind) -> DividendStarter in
            switch kind {
            case .calendar:
                return watching
                    ? DividendStarter(kind: kind, title: "配息行事曆", detail: "你自選的 ETF，除息日與發放日會標在月曆上，一個月一頁。",
                                      step: .openCalendar, stepTitle: "打開行事曆")
                    : DividendStarter(kind: kind, title: "配息行事曆", detail: "自選或放進怪獸的 ETF，除息日與發放日會標在月曆上，一個月一頁。",
                                      step: .findETF, stepTitle: "去找 ETF")
            case .recent:
                return DividendStarter(kind: kind, title: "近期配息",
                                       detail: "記下的配息會依已入帳、已公告、預估分好；怪獸裡的 ETF 有新的官方公告，也會列在這裡一鍵加入。",
                                       step: .addHolding, stepTitle: "＋ 加一檔")
            case .month:
                return DividendStarter(kind: kind, title: "本月股息", detail: "這個月已領與待領的配息，會分開加總。",
                                       step: .logDividend, stepTitle: "記這個月的配息")
            case .year:
                return DividendStarter(kind: kind, title: "年度配息統計",
                                       detail: "每個月領到的配息會畫成長條圖，也能匯出 CSV；以前領過的配息也可以補記。",
                                       step: .logDividend, stepTitle: "補記以前的配息")
            }
        }
    }
}

/// A coming ex-dividend of a held ETF from the official announcements: the day, the amount per unit and an estimate
/// for the shares held. One per code and ex-date, whatever the number of brokers holding it.
struct UpcomingDividend: Identifiable, Equatable {
    let symbol: String
    /// The ex-date, "2026-11-18".
    let ex: String
    let perShare: Double?
    let shares: Double
    /// The holding to record against when only one holds the code.
    let holding: UUID?
    var id: String { "\(symbol)-\(ex)" }
    /// Before tax and fees, so the page marks it 「≈」.
    var estimate: Double? { perShare.map { ($0 * shares).rounded() } }

    /// Announced ex-dates from `today` on, one row per code and ex-date. One the viewer has already logged drops out:
    /// a record of the code with that ex-date, or an announced or estimated record (not yet received) dated on or after
    /// the ex-date, which is the payment that ex-date leads to.
    static func from(_ entries: [(symbol: String, event: OfficialDistribution, shares: Double, holding: Holding)], today: String,
                     logged: [Dividend] = []) -> [UpcomingDividend] {
        func isLogged(_ symbol: String, _ ex: String) -> Bool {
            logged.contains { $0.symbol == symbol && ($0.exDate.map { DataChecks.day($0) } == ex || ($0.status != .paid && DataChecks.day($0.date) >= ex)) }
        }
        var result: [UpcomingDividend] = []
        for entry in entries where entry.event.ex >= today && !isLogged(entry.symbol, entry.event.ex) {
            if let i = result.firstIndex(where: { $0.symbol == entry.symbol && $0.ex == entry.event.ex }) {
                let old = result[i]
                result[i] = UpcomingDividend(symbol: old.symbol, ex: old.ex, perShare: old.perShare, shares: old.shares + entry.shares, holding: nil)
            } else {
                result.append(UpcomingDividend(symbol: entry.symbol, ex: entry.event.ex, perShare: entry.event.amount, shares: entry.shares, holding: entry.holding.id))
            }
        }
        return result.sorted { ($0.ex, $0.symbol) < ($1.ex, $1.symbol) }
    }
}

/// 配息 (spec 5.8): the skin's coin pile, this year's received total in the big face with a tag (how many times, and
/// against last year), twelve month checks (this month underlined), the coming ex-dividends of held ETFs with 「全部」
/// (配息行事曆), and 「記一筆配息」. Logging one earns a flat +20, shown by the root-level `RewardToast` wherever the
/// viewer returns to. A newcomer sees the pile, one sentence and the button — never an NT$ 0 (ruling R15) — and then
/// the same four sections a filled page links to (配息行事曆、近期配息、本月股息、年度配息統計), each saying what will
/// appear there with one next step (`DividendStarter`, 2026-12-13 redesign).
struct DividendsView: View {
    @EnvironmentObject var store: PortfolioStore
    @ObservedObject private var membership = MembershipStore.shared
    @ObservedObject private var connectivity = Connectivity.shared
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    @AppStorage("hideAmounts") private var hidden = false
    /// 配息行事曆, pushed from here until it has a route of its own.
    @State private var showCalendar = false

    var body: some View {
        let now = Date()
        let year = DividendYear.of(store.data.dividends, now: now)
        let newbie = store.data.dividends.isEmpty && store.data.holdings.isEmpty
        Page {
            Text("\(String(Calendar.phone.component(.year, from: now))) 年").skinFont(.body(12)).skinForeground(\.sub)
                .enterStagger(0)
            hero(year, newbie: newbie).enterStagger(1)
            if store.officialFailed || connectivity.offline {
                // Newcomer or not, what is below is the last data that came through (spec 9 讀取失敗).
                LoadFailed(message: connectivity.offline ? "目前沒有網路，先顯示上次的配息公告。" : "配息公告這次沒有更新成功，先顯示上次的公告。",
                           retry: { Task { await store.refreshOfficial() } },
                           lastUpdated: LoadFailed.stamp(store.official.fetchedAt, day: store.official.sources["twse"]))
            }
            if newbie {
                VStack(spacing: 18) {
                    Text("每記下一筆配息，就有一枚金幣掉進這裡。")
                        .skinFont(.body(15)).skinForeground(\.ink).multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("dividends-newbie")
                    logButton(primary: true)
                }
                .frame(maxWidth: .infinity)
                .enterStagger(2)
                starters.enterStagger(3)
            } else {
                received(year).enterStagger(2)
                months(year, now: now).enterStagger(3)
                HarvestSection().enterStagger(4)
                upcoming.enterStagger(5)
                logButton(primary: false).frame(maxWidth: .infinity).enterStagger(6)
                aiEntry
                more
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        // Ticks 看一次配息 when it is one of this month's quests.
        .onAppear { try? store.updateGame { _ = $0.complete(.dividendsViewed, now: Date()) } }
        .navigationDestination(isPresented: $showCalendar) { DividendCalendarView().gameBarSpace().silencesScrollTop() }
    }

    // MARK: Hero

    private func hero(_ year: DividendYear, newbie: Bool) -> some View {
        // UX review #21: a big pile for a newcomer; with records, a smaller one so 今年已領 and 即將除息 reach the first screen.
        let side: CGFloat = newbie ? 200 : 112
        // The coin pile is read as what it stands for.
        return SkinImage(.dividends)
            .accessibilityElement()
            .accessibilityLabel(year.total > 0 ? "金幣堆，今年已領股息 NT$ \(shown(money(year.total), hidden: hidden))" : "金幣堆，今年還沒有領到股息")
            .frame(width: side, height: side)
            .frame(maxWidth: .infinity)
    }

    /// This year's total, or one sentence while nothing has come in yet this year.
    @ViewBuilder private func received(_ year: DividendYear) -> some View {
        VStack(spacing: 8) {
            if year.total > 0 {
                Text("今年已領股息").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                Text("NT$ \(shown(money(year.total), hidden: hidden))")
                    .skinFont(.big(44)).skinForeground(\.ink)
                    .lineLimit(1).minimumScaleFactor(0.4)
                    .accessibilityIdentifier("dividends-total")
                SkinTag(year.tag(hidden: hidden))
            } else {
                Text("今年還沒有入帳的股息，記下第一筆就會出現在這裡。")
                    .skinFont(.body(14)).skinForeground(\.sub).multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: Months

    /// Twelve checks: a month with a received dividend is ticked; this month's number is underlined.
    private func months(_ year: DividendYear, now: Date) -> some View {
        let current = Calendar.phone.component(.month, from: now)
        return HStack(spacing: 0) {
            ForEach(1...12, id: \.self) { month in
                let done = year.months.contains(month), isNow = month == current
                VStack(spacing: 5) {
                    SkinCheck(done: done, size: 18)
                    Text("\(month)").underline(isNow).skinFont(.mono(11))
                        .foregroundStyle(skin.color(isNow ? \SkinColors.ink : \SkinColors.dim))
                }
                .frame(maxWidth: .infinity)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(month) 月，\(done ? "已領" : "未領")\(isNow ? "，本月" : "")")
                .accessibilityIdentifier("dividend-month-\(month)")
            }
        }
    }

    // MARK: Coming ex-dividends

    private var upcoming: some View {
        let items = Array(UpcomingDividend.from(store.officialForHoldings(), today: DataChecks.day(), logged: store.data.dividends).prefix(5))
        return VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("即將除息")
                Spacer()
                if !items.isEmpty { Text("預估入帳") }
            }
            .skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
            .padding(.bottom, 4)
            if items.isEmpty {
                Text(store.data.holdings.isEmpty ? "怪獸裡有 ETF 後，這裡會列出它的除息日。" : "怪獸裡的 ETF 目前沒有已公告的除息。")
                    .skinFont(.body(12)).skinForeground(\.sub)
                    .padding(.vertical, 10)
            }
            ForEach(items) { item in
                NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: item.symbol, officialEx: item.ex, holding: item.holding)) {
                    upcomingRow(item)
                }
                .buttonStyle(.plain)
                .accessibilityHint("記下這筆配息")
                Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
            }
            // Every ex-dividend and payment day, past and coming, of held and watched ETFs, a month at a time.
            Button { showCalendar = true } label: {
                Text("全部 ›").skinFont(.title(12)).skinForeground(\.ink)
                    .frame(minWidth: 44, minHeight: 44, alignment: .trailing).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .frame(maxWidth: .infinity, alignment: .trailing)
            .accessibilityLabel("全部除息與發放日")
            .accessibilityIdentifier("dividends-upcoming-all")
        }
    }

    private func upcomingRow(_ item: UpcomingDividend) -> some View {
        let day = item.ex.suffix(5).replacingOccurrences(of: "-", with: "/")
        let dayColor = skin.color(skin.lightText ? \SkinColors.accent : \SkinColors.sub)
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                (Text(item.symbol) + Text(" · \(day)").foregroundStyle(dayColor))
                    .skinFont(.big(17)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.6)
                Text("\(store.name(for: item.symbol)) · \(item.perShare.map { "每股 \(decimal($0)) 元" } ?? "金額待公布")")
                    .skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
            }
            Spacer(minLength: 8)
            Text(item.estimate.map { "≈ \(shown(money($0), hidden: hidden))" } ?? "—").skinFont(.mono(13)).skinForeground(\.sub)
        }
        .padding(.vertical, 10)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    // MARK: Newcomer's sections

    /// The four sections for a newcomer, one card each: what will appear there and one next step.
    private var starters: some View {
        VStack(spacing: 12) {
            ForEach(DividendStarter.sections(watching: !store.data.favorites.isEmpty)) { item in
                starterCard(item)
            }
        }
        .padding(.top, 8)
    }

    private func starterCard(_ item: DividendStarter) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                Text(item.title).skinFont(.title(15)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("dividends-starter-\(item.kind.rawValue)")
                Text(item.detail).skinFont(.body(12)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                starterStep(item)
                    .accessibilityIdentifier("dividends-starter-\(item.kind.rawValue)-step")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    @ViewBuilder private func starterStep(_ item: DividendStarter) -> some View {
        let style = SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of(item.stepTitle))
        switch item.step {
        case .openCalendar:
            Button { showCalendar = true } label: { Text(item.stepTitle) }.buttonStyle(style)
        case .findETF:
            Button { navigation.open(.find) } label: { Text(item.stepTitle) }.buttonStyle(style)
        case .addHolding:
            NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: nil)) { Text(item.stepTitle) }.buttonStyle(style)
        case .logDividend:
            NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: nil, officialEx: nil)) { Text(item.stepTitle) }.buttonStyle(style)
        }
    }

    // MARK: Actions

    private func logButton(primary: Bool) -> some View {
        NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: nil, officialEx: nil)) { Text("記一筆配息") }
            .buttonStyle(PressableOver(base: SkinButtonStyle(primary: primary, seed: SkinSeed.of("記一筆配息"))))
            .accessibilityIdentifier("dividends-log")
    }

    /// 問怪獸, where the dividends are looked at (owner, 2026-12-19); only when the AI tools lead somewhere.
    @ViewBuilder private var aiEntry: some View {
        if membership.showsAITools {
            SkinCard {
                NavigationLink(value: AppRoute.askPocket) { SkinLinkRow(title: AITool.ask.title, subtitle: "配息看不懂的地方，直接問我") }
                    .buttonStyle(.plain).accessibilityIdentifier("dividends-ai-ask")
            }
        }
    }

    /// The record lists, the calendar and statistics, below the page.
    private var more: some View {
        SkinCard {
            VStack(spacing: 0) {
                NavigationLink(value: AppRoute.recentDividends) { SkinLinkRow(title: "近期配息", subtitle: "每筆狀態與官方公告一鍵加入") }
                    .buttonStyle(.plain).accessibilityIdentifier("dividends-recent")
                Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
                Button { showCalendar = true } label: { SkinLinkRow(title: "配息行事曆", subtitle: "除息、發放與你的紀錄，一個月一頁") }
                    .buttonStyle(.plain).accessibilityIdentifier("dividends-calendar")
                Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
                NavigationLink(value: AppRoute.monthDividends(next: false)) { SkinLinkRow(title: "本月股息", subtitle: "已領與待領一次看") }
                    .buttonStyle(.plain).accessibilityIdentifier("dividends-month")
                Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
                NavigationLink(value: AppRoute.yearDividends) { SkinLinkRow(title: "年度配息統計", subtitle: "每月長條圖與紀錄匯出") }
                    .buttonStyle(.plain).accessibilityIdentifier("dividends-year")
            }
        }
        .padding(.top, 8)
    }
}

/// The root toast region (ruling R25), mounted once above the navigation stack, at the top of the screen in the
/// navigation bar's row, so it never covers a page's title or hero. It shows two things:
/// - 記一筆配息: when the store reports experience earned by a new dividend record, it waits for the form to close,
///   then drops a coin and shows 「記一筆配息 +20 經驗」 on whatever page the viewer is on. Rewards that arrive together
///   are shown as one sum; one arriving while the toast is up replaces it and restarts its timer.
/// - one-line notices from `store.pendingNotice` (such as a membership lapse), without a coin.
/// With Reduce Motion the toast and coin only fade.
struct RewardToast: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    /// The text on screen and whether it is the dividend reward (its accessibility identifier).
    @State private var current: (text: String, reward: Bool)?
    @State private var drops = 0
    @State private var hide: Task<Void, Never>?

    static func text(_ xp: Int) -> String { "記一筆配息 +\(xp) 經驗" }

    var body: some View {
        VStack(spacing: 0) {
            if let current {
                Text(current.text)
                    .skinFont(.title(14))
                    .foregroundStyle(skin.onFill(skin.colors.accent))
                    .padding(.horizontal, 18).padding(.vertical, 10)
                    .background(Capsule().fill(skin.color(\.accent)))
                    .padding(.top, 2)
                    .transition(reduceMotion ? .opacity : .move(edge: .top).combined(with: .opacity))
                    .accessibilityIdentifier(current.reward ? "dividend-xp-toast" : "notice-toast")
            }
            CoinDrop(trigger: drops).frame(width: 200, height: 160)
        }
        .frame(maxWidth: .infinity)
        .allowsHitTesting(false)
        .task(id: store.pendingReward) { await consume() }
        .task(id: store.pendingNotice) { consumeNotice() }
    }

    private func consume() async {
        guard store.pendingReward > 0 else { return }
        // The form dismisses itself right after saving; the reward lands on the page underneath.
        try? await Task.sleep(for: .milliseconds(600))
        guard !Task.isCancelled, store.pendingReward > 0 else { return }
        let earned = store.pendingReward
        store.pendingReward = 0
        drops += 1
        // A slow test machine can take longer than the toast stays just to look for it, so it stays longer there.
        show(Self.text(earned), reward: true, seconds: AmbientMotion.uiTesting ? 15 : 5)
    }

    private func consumeNotice() {
        guard let notice = store.pendingNotice else { return }
        store.pendingNotice = nil
        show(notice, reward: false, seconds: 3)
    }

    private func show(_ text: String, reward: Bool, seconds: Double) {
        let animation: Animation = reduceMotion ? .easeInOut(duration: 0.2) : .snappy
        hide?.cancel()
        withAnimation(animation) { current = (text, reward) }
        AccessibilityNotification.Announcement(text).post()
        hide = Task {
            try? await Task.sleep(for: .seconds(seconds))
            guard !Task.isCancelled else { return }
            withAnimation(animation) { current = nil }
        }
    }
}

/// 近期配息: the last 45 days' records by status, and the held ETFs' official announcements not yet logged, each
/// with 「加入」 (記一筆配息 filled from it).
struct RecentDividendsView: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var tab = 0
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        let from = Calendar.phone.date(byAdding: .day, value: -45, to: Calendar.phone.startOfDay(for: Date())) ?? Date()
        let all = store.data.dividends.filter { $0.date >= from }.sorted { $0.date < $1.date }
        let groups: [[Dividend]] = [all, all.filter { $0.status == .paid }, all.filter { $0.status == .announced }, all.filter { $0.status == .estimated }]
        let official = store.officialForHoldings()
        Page {
            SegmentBar(items: ["全部 (\(groups[0].count))", "已入帳 (\(groups[1].count))", "已公告 (\(groups[2].count))", "預估 (\(groups[3].count))"], selection: $tab, pill: true, filled: true)
            if groups[tab].isEmpty { PocketEmptyCard(title: "近期沒有紀錄", detail: "新增配息紀錄，或從下面的官方公告加入。") }
            VStack(spacing: 10) { ForEach(groups[tab]) { item in NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendAccentRow(item: item, hidden: hidden) }.buttonStyle(.plain) } }
            SectionHeading(title: "官方公告・你持有的 ETF")
            SkinCard {
                VStack(spacing: 0) {
                    if official.isEmpty {
                        Text(store.data.holdings.isEmpty ? "新增持有後，這裡會列出該 ETF 的官方配息公告。" : "你持有的 ETF 目前沒有尚未記錄的公告。")
                            .skinFont(.body(13)).skinForeground(\.sub).padding(.vertical, 6)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                    ForEach(Array(official.enumerated()), id: \.offset) { index, entry in
                        if index > 0 { SkinDivider(seed: UInt64(50 + index)) }
                        officialRow(symbol: entry.symbol, event: entry.event, shares: entry.shares, holding: entry.holding)
                    }
                }
            }
            Text("官方公告資料日 \(store.official.sources["twse"] ?? "內建")，可到「設定 › 資料更新」立即更新。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("近期配息").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: nil, officialEx: nil)) { Image(systemName: "plus") }.accessibilityLabel("新增配息紀錄") } }
    }
    private func officialRow(symbol: String, event: OfficialDistribution, shares: Double, holding: Holding) -> some View {
        let date = DataChecks.date(event.pay.isEmpty ? event.ex : event.pay) ?? Date()
        return HStack(spacing: 10) {
            VStack(spacing: 1) {
                // An announced day is a Taiwan date: read in Taipei time, it is the same day abroad.
                Text(monthDay(date, in: GameRules.taipei)).skinFont(.mono(14)).skinForeground(\.ink)
                Text(weekdayText(date, in: GameRules.taipei)).skinFont(.body(10)).skinForeground(\.sub)
            }
            .frame(width: 48)
            .accessibilityElement(children: .combine)
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(symbol).skinFont(.title(14))
                    Text(store.name(for: symbol)).skinFont(.body(13)).lineLimit(1)
                }
                .skinForeground(\.ink)
                Text(officialSummary(event)).skinFont(.body(11)).skinForeground(\.sub)
                if store.data.holdings.filter({ $0.symbol == symbol }).count > 1 {
                    Text("\(holding.broker.isEmpty ? "未填券商" : holding.broker)・\(decimal(shares)) 股").skinFont(.body(11)).skinForeground(\.sub)
                }
            }
            Spacer(minLength: 4)
            if event.amount != nil {
                NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: symbol, officialEx: event.ex, holding: holding.id)) { Text("加入") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("加入\(symbol)")))
                    .accessibilityLabel("加入 \(symbol) 的配息")
            }
        }
        .padding(.vertical, 6)
    }
}

/// 配息明細: the record's figures on the skin's cards, 「我已確認入帳」 for one not yet received (which also earns the
/// +20 of 記一筆配息, once per code and month), 編輯 and 刪除.
struct DividendDetailView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    let id: UUID
    @State private var doneID: UUID?
    @State private var deleting = false
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        Page {
            if let item = store.data.dividends.first(where: { $0.id == id }) {
                summary(item)
                amounts(item)
                if item.status != .paid {
                    Button("我已確認入帳") { confirm(item) }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("我已確認入帳"), stretch: true))
                        .accessibilityIdentifier("dividend-confirm-paid")
                }
                HStack(spacing: 12) {
                    NavigationLink(value: AppRoute.dividendForm(id: item.id, symbol: nil, officialEx: nil)) { Text("編輯") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("編輯配息"), stretch: true))
                        .accessibilityIdentifier("dividend-edit")
                    Button("刪除") { deleting = true }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("刪除配息"), stretch: true))
                        .accessibilityIdentifier("dividend-delete")
                }
                Text("扣繳費用可填二代健保補充保費、匯費等實際扣除的金額；實際入帳金額以券商帳務為準。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                    .confirmationDialog("刪除這筆配息紀錄？", isPresented: $deleting, titleVisibility: .visible) {
                        Button("確認刪除", role: .destructive) { do { try store.removeDividend(item); dismiss() } catch { store.message = error.localizedDescription } }
                    }
            } else {
                PocketEmptyCard(title: "找不到這筆紀錄", detail: "可能已被刪除。")
            }
        }
        .navigationTitle("配息明細").navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $doneID) { DividendDoneView(id: $0).gameBarSpace().silencesScrollTop() }
    }
    private func summary(_ item: Dividend) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 10) {
                    SkinImage(.dividends).frame(width: 54, height: 54).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("\(item.symbol) \(store.name(for: item.symbol))").skinFont(.title(16)).skinForeground(\.ink)
                        Text(dividendMonthTitle(item.date)).skinFont(.body(11)).skinForeground(\.sub)
                    }
                    Spacer(minLength: 4)
                    SkinTag(item.status.rawValue, tint: skin.color(dividendStatusTone(item.status)))
                }
                .padding(.bottom, 6)
                PocketValueLine(title: "配息金額（每股）", value: item.perShare.map { "\(decimal($0)) 元" } ?? "—")
                SkinDivider(seed: 1)
                PocketValueLine(title: "符合資格股數", value: item.shares.map { "\(decimal($0)) 股" } ?? "—")
                SkinDivider(seed: 2)
                PocketValueLine(title: "除息日", value: item.exDate.map(ymdText) ?? "—")
                SkinDivider(seed: 3)
                PocketValueLine(title: "發放日", value: ymdText(item.date))
            }
        }
    }
    private func amounts(_ item: Dividend) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                if let gross = item.gross {
                    PocketValueLine(title: "應得股息（稅前）", value: "\(shown(money(gross), hidden: hidden)) 元")
                    SkinDivider(seed: 4)
                    PocketValueLine(title: "扣繳費用", value: "− \(shown(money(item.deduction ?? 0), hidden: hidden)) 元")
                    SkinDivider(seed: 5)
                }
                HStack(spacing: 8) {
                    Text(item.status == .paid ? "實際入帳金額" : "預計入帳金額").skinFont(.title(14)).skinForeground(\.ink)
                    Spacer(minLength: 8)
                    Text("\(shown(money(item.amount), hidden: hidden)) 元").skinFont(.big(22)).skinForeground(\.ink)
                        .lineLimit(1).minimumScaleFactor(0.6)
                }
                .frame(minHeight: 52)
                .accessibilityElement(children: .combine)
                if let source = item.source {
                    SkinDivider(seed: 6)
                    PocketValueLine(title: "紀錄類型", value: source)
                }
                if let note = item.note, !note.isEmpty {
                    SkinDivider(seed: 7)
                    PocketValueLine(title: "備註", value: note)
                }
            }
        }
    }
    private func confirm(_ item: Dividend) {
        do { doneID = try store.confirmPaid(item).id } catch { store.message = error.localizedDescription }
    }
}

/// 確認入帳 done: the record as received, 「完成」 back to 配息明細.
struct DividendDoneView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    let id: UUID
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        Page {
            if let item = store.data.dividends.first(where: { $0.id == id }) {
                VStack(spacing: 8) {
                    SkinImage(.dividends).frame(width: 128, height: 128).accessibilityHidden(true)
                    Text("配息已入帳！").skinFont(.big(26)).skinForeground(\.ink)
                    Text("這筆配息已依實際入帳金額記好了").skinFont(.body(13)).skinForeground(\.sub)
                }
                .frame(maxWidth: .infinity)
                SkinCard {
                    VStack(alignment: .leading, spacing: 0) {
                        Text("\(item.symbol) \(store.name(for: item.symbol))").skinFont(.title(16)).skinForeground(\.ink)
                        Text(dividendMonthTitle(item.date)).skinFont(.body(11)).skinForeground(\.sub).padding(.bottom, 6)
                        PocketValueLine(title: "實際入帳金額", value: "\(shown(money(item.amount), hidden: hidden)) 元")
                        SkinDivider(seed: 1)
                        PocketValueLine(title: "入帳日期", value: ymdText(item.date))
                        SkinDivider(seed: 2)
                        PocketValueLine(title: "備註", value: item.note ?? "從\(item.source ?? "證券帳務")確認")
                    }
                }
                Button("完成") { dismiss() }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("完成"), stretch: true))
                    .accessibilityIdentifier("dividend-done")
                Text("金額不對？回到配息明細按「編輯」修改實際入帳金額或扣繳費用。")
                    .skinFont(.body(11)).skinForeground(\.sub).multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
            } else {
                PocketEmptyCard(title: "找不到這筆紀錄", detail: "可能已被刪除。")
            }
        }
        .navigationTitle("確認入帳").navigationBarTitleDisplayMode(.inline)
    }
}

/// 新增配息紀錄 / 編輯配息紀錄 on the skin's form: the fund from the shared FundPickerField (code or name), the latest
/// official announcement with 「帶入」, shares and amount per unit, the payment day, an optional ex-date, deductions, the
/// record type (which sets the status) and a note. A new record earns the +20 of 記一筆配息.
struct DividendFormView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    let id: UUID?
    @State private var symbol: String
    @State private var shares = ""
    @State private var perShare = ""
    @State private var date = Date()
    @State private var hasExDate = false
    @State private var exDate = Date()
    @State private var deduction = ""
    @State private var source = DividendSource.broker
    @State private var note = ""
    @State private var total = ""
    @State private var legacy = false
    @State private var error: String?
    @State private var loaded = false
    /// 帶入 of an announcement without a payment day (the open data has none): the date is the viewer's to set.
    @State private var needsPayDate = false
    /// The shares text the form filled in from the holdings (not typed): a later ex-date may fill it again.
    @State private var filledShares: String?
    /// Whether `filledShares` was counted back to the day before the ex-date and differs from the shares held now.
    @State private var countedBack = false
    private let officialEx: String?
    /// Recorded from one holding: its shares, not every holding of the code.
    private let holdingID: UUID?
    init(id: UUID?, symbol: String?, officialEx: String?, holding: UUID? = nil) {
        self.id = id; self.officialEx = officialEx; self.holdingID = holding
        _symbol = State(initialValue: symbol ?? "")
    }
    private var code: String { symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() }
    private var latestOfficial: OfficialDistribution? { store.official.list(code).first { $0.amount != nil } }
    var body: some View {
        Page {
            SkinSection("ETF 代號／名稱") {
                VStack(alignment: .leading, spacing: 8) {
                    FundPickerField(text: $symbol, prompt: "例如 0050 或 00878", identifier: "dividend-symbol")
                    if let fund = store.funds.first(where: { $0.id == code }) { Text(fund.name).skinFont(.body(12)).skinForeground(\.sub) }
                    if let event = latestOfficial { announcement(event) }
                }
                .padding(.vertical, 4)
            }
            SkinSection {
                SkinFormRow("符合資格股數") { SkinField("股數", text: $shares, unit: "股", keyboard: .decimalPad, identifier: "dividend-shares") }
                if countedBack, shares == filledShares {
                    Text("以除息日前一天持有的股數計算").skinFont(.body(11)).skinForeground(\.sub)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 4)
                        .accessibilityIdentifier("dividend-shares-note")
                }
                if let one = holdingID.flatMap({ id in store.data.holdings.first { $0.id == id } }) {
                    Text("這筆持有：\(one.broker.isEmpty ? "未填券商" : one.broker) \(decimal(one.shares)) 股").skinFont(.body(11)).skinForeground(\.sub)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 4)
                }
                SkinDivider(seed: 1)
                SkinFormRow("每股配息金額") { SkinField("每股", text: $perShare, unit: "元", keyboard: .decimalPad, identifier: "dividend-per-share") }
                SkinDivider(seed: 2)
                SkinDateRow("發放日期", selection: $date, identifier: "dividend-date")
                SkinDivider(seed: 3)
                Toggle("有除息日", isOn: Binding(get: { hasExDate }, set: { hasExDate = $0; exDateChanged() }))
                    .toggleStyle(.skin).accessibilityIdentifier("dividend-has-ex")
                if hasExDate {
                    SkinDateRow("除息日", selection: Binding(get: { exDate }, set: { exDate = $0; exDateChanged() }), identifier: "dividend-ex-date")
                }
                SkinDivider(seed: 4)
                SkinFormRow("扣繳費用（可選）") { SkinField("0", text: $deduction, unit: "元", keyboard: .decimalPad, identifier: "dividend-deduction") }
                if legacy {
                    SkinDivider(seed: 5)
                    SkinFormRow("入帳總額") { SkinField("總額", text: $total, unit: "元", keyboard: .decimalPad, identifier: "dividend-legacy-total") }
                }
            }
            SkinSection("紀錄類型", footer: "證券帳務＝已入帳、投信公告＝已公告、自行預估＝預估。公告與預估不計入已入帳股息。") {
                SkinSegmented(DividendSource.allCases, selection: $source, identifier: "dividend-source")
                    .padding(.vertical, 6)
            }
            SkinSection {
                SkinFormRow("備註（可選）") { SkinField("例如：玉山證券", text: $note, identifier: "dividend-note") }
            }
            if let preview { Text(preview).skinFont(.body(12)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true) }
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
            HStack(spacing: 12) {
                Button("取消") { dismiss() }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("取消"), stretch: true))
                Button("儲存紀錄") { save() }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("儲存配息"), stretch: true))
                    .accessibilityIdentifier("save-dividend")
            }
        }
        .navigationTitle(id == nil ? "新增配息紀錄" : "編輯配息紀錄").navigationBarTitleDisplayMode(.inline)
        .onChange(of: date) { _, _ in needsPayDate = false }
        .onAppear(perform: load)
    }
    /// The code's latest announced distribution with 「帶入」, which fills the amount, the days and the type.
    private func announcement(_ event: OfficialDistribution) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                SkinTag("官方公告")
                Text(officialSummary(event, separator: "、")).skinFont(.body(11)).skinForeground(\.ink)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 4)
                Button("帶入") { apply(event) }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("帶入")))
                    .accessibilityIdentifier("dividend-apply-official")
            }
            if event.pay.isEmpty {
                Text("公告沒有發放日：帶入後請依投信公告填寫發放日期。").skinFont(.body(11)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
    private var preview: String? {
        guard let s = typedNumber(shares), let p = typedNumber(perShare), s > 0, p > 0 else { return nil }
        let gross = (s * p).rounded(), ded = typedNumber(deduction) ?? 0
        return "應得股息 \(money(gross)) 元\(ded > 0 ? " − 扣繳 \(money(ded)) 元" : "") ＝ \(source == .broker ? "實際入帳" : "預計入帳") \(money(gross - ded)) 元"
    }
    private func load() {
        guard !loaded else { return }; loaded = true
        if let id, let item = store.data.dividends.first(where: { $0.id == id }) {
            symbol = item.symbol; date = item.date; note = item.note ?? ""
            source = DividendSource(rawValue: item.source ?? "") ?? (item.status == .paid ? .broker : (item.status == .announced ? .announcement : .estimate))
            if let ex = item.exDate { hasExDate = true; exDate = ex }
            // Plain numbers in the region's decimal mark, never display text: decimal(1500) is "1.500" in de-DE.
            if let s = item.shares, let p = item.perShare { shares = plainNumber(s); perShare = plainNumber(p); deduction = item.deduction.map { plainNumber($0) } ?? "" }
            else { legacy = true; total = plainNumber(item.amount) }
            return
        }
        if let officialEx, let event = store.official.list(code).first(where: { $0.ex == officialEx }) { apply(event) }
        else if shares.isEmpty { fillShares() }
    }
    /// The shares are still the form's own (empty, or as it filled them in), not the viewer's: they may be filled again.
    private var sharesUntouched: Bool { shares.isEmpty || shares == filledShares }
    /// The shares from the holdings (whole shares): counted back to the day before the ex-date when the form has one,
    /// else those held now. Empty when neither has any (what the form filled in before is taken out); 0 when the shares
    /// held now were all bought on or after the ex-date.
    private func fillShares() {
        let current = store.dividendShares(code, holding: holdingID)
        let held = store.eligibleShares(code, holding: holdingID, exDay: hasExDate ? DataChecks.day(exDate) : nil,
                                        splits: RecentSplits.shared.of(code))
        guard held > 0 || current > 0 else {
            if filledShares != nil, shares == filledShares { shares = ""; filledShares = nil; countedBack = false }
            return
        }
        shares = String(Int(held))
        filledShares = shares
        countedBack = Int(held) != Int(current)
    }
    /// A new record's shares follow its ex-date while they are still the ones the form filled in.
    private func exDateChanged() {
        if id == nil, sharesUntouched { fillShares() }
    }
    private func apply(_ event: OfficialDistribution) {
        if let amount = event.amount { perShare = plainNumber(amount) }
        hasExDate = true; exDate = DividendDay.shown(DataChecks.date(event.ex)) ?? exDate
        // Without a payment day (the open data has none) the date stays for the viewer, and it is an announcement.
        if let pay = DividendDay.shown(DataChecks.date(event.pay)) { date = pay; source = event.pay > DataChecks.day() ? .announcement : .broker } else { source = .announcement; needsPayDate = true }
        // The shares held the day before the announced ex-date, unless the viewer typed their own.
        if sharesUntouched { fillShares() }
    }
    private func save() {
        error = nil
        guard DataChecks.code(code) else { error = "請輸入正確的 ETF 代號。"; return }
        // Asked once: the day shown may already be the right one (today is the form's default), so a second 儲存 keeps it.
        guard !needsPayDate else {
            needsPayDate = false
            error = "公告沒有發放日，請確認上面的發放日期；日期正確的話，再按一次「儲存紀錄」。"; return
        }
        // 證券帳務 is money already received: not on a day still to come (that is 投信公告 or 自行預估).
        if source == .broker, Calendar.phone.startOfDay(for: date) > Calendar.phone.startOfDay(for: Date()) {
            error = "證券帳務是已入帳的配息，發放日期要是今天或之前；還沒發放的請選「投信公告」或「自行預估」。"; return
        }
        let ded = typedNumber(deduction) ?? 0
        var item = store.data.dividends.first { $0.id == id } ?? Dividend(symbol: code, date: date, amount: 0, status: source.status)
        item.symbol = code; item.date = date; item.status = source.status; item.source = source.rawValue
        // Recorded from one holding: filed under it only while the code is still that holding's.
        if let holdingID, store.data.holdings.first(where: { $0.id == holdingID })?.symbol == code { item.holdingID = holdingID }
        item.exDate = hasExDate ? exDate : nil; item.note = note.isEmpty ? nil : String(note.prefix(80))
        if let s = typedNumber(shares), let p = typedNumber(perShare), s > 0, p > 0 {
            item.shares = s; item.perShare = p; item.deduction = ded; item.amount = (s * p).rounded() - ded
        } else if legacy, let value = typedNumber(total), value > 0 {
            item.amount = value
        } else { error = "請填寫符合資格股數與每股配息金額。"; return }
        // 「記一筆配息」: a new record earns the flat +20 in the same write (once per code and payment month), and so does
        // an edit that turns an announced or estimated record into a received one; the root toast (`RewardToast`)
        // then plays the coin drop on whatever page the form closes onto.
        do {
            let rewarded = store.pendingReward
            try store.saveDividend(item, rewardNew: id == nil)
            // A rewarded log confirms through the root toast's coin drop; anything else confirms here, so never twice.
            if store.pendingReward == rewarded { ConfirmFeedback.confirm(SkinStore.shared.skin) }
            dismiss()
        } catch { self.error = error.localizedDescription }
    }
}

/// 年度配息統計: a year's received total against the same period of last year, a bar per month in the skin's accent
/// (this month, or the year's biggest, marked), the year's records and a CSV export.
struct YearDividendsView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var year = Calendar.phone.component(.year, from: Date())
    @State private var exportURL: URL?
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        let calendar = Calendar.phone, now = Date()
        let paid = store.data.dividends.filter { $0.status == .paid }
        let inYear = paid.filter { calendar.component(.year, from: $0.date) == year }.sorted { $0.date > $1.date }
        let total = inYear.reduce(0) { $0 + $1.amount }
        let cutoff = calendar.date(byAdding: .year, value: -1, to: year == calendar.component(.year, from: now) ? now : (calendar.date(from: DateComponents(year: year, month: 12, day: 31)) ?? now)) ?? now
        let previous = paid.filter { calendar.component(.year, from: $0.date) == year - 1 && $0.date <= cutoff }.reduce(0) { $0 + $1.amount }
        let months = (1...12).map { m in inYear.filter { calendar.component(.month, from: $0.date) == m }.reduce(0) { $0 + $1.amount } }
        let highlight = year == calendar.component(.year, from: now) ? calendar.component(.month, from: now) : (months.firstIndex(of: months.max() ?? 0) ?? 0) + 1
        Page {
            HStack(spacing: 18) {
                Button { year -= 1; exportURL = nil } label: { arrow("‹") }.buttonStyle(.plain).accessibilityLabel("上一年")
                Text("\(String(year)) 年").skinFont(.title(18)).skinForeground(\.ink)
                Button { year += 1; exportURL = nil } label: { arrow("›") }.buttonStyle(.plain).accessibilityLabel("下一年")
            }
            .frame(maxWidth: .infinity)
            SkinCard {
                VStack(alignment: .leading, spacing: 0) {
                    totals(total: total, previous: previous)
                    chart(months, highlight: highlight)
                }
            }
            HStack {
                SectionHeading(title: "年度配息紀錄 (\(inYear.count)筆)")
                exportControl(inYear)
            }
            if inYear.isEmpty { PocketEmptyCard(title: "這一年沒有已入帳紀錄", detail: "入帳後的配息會依年度整理在這裡。") }
            VStack(spacing: 10) { ForEach(inYear) { item in NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendAccentRow(item: item, hidden: hidden) }.buttonStyle(.plain) } }
        }
        .navigationTitle("年度配息統計").navigationBarTitleDisplayMode(.inline)
    }
    private func arrow(_ glyph: String) -> some View {
        Text(glyph).skinFont(.title(22)).skinForeground(\.ink).frame(width: 44, height: 44).contentShape(Rectangle())
    }
    private func totals(total: Double, previous: Double) -> some View {
        HStack(spacing: 10) {
            SkinImage(.dividends).frame(width: 44, height: 44).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text("本年已入帳總金額").skinFont(.body(11)).skinForeground(\.sub)
                Text("\(shown(money(total), hidden: hidden)) 元").skinFont(.big(24)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.5)
            }
            Spacer(minLength: 6)
            if previous > 0 {
                VStack(alignment: .trailing, spacing: 2) {
                    TrendText(percent: (total / previous - 1) * 100, font: SkinFont.mono(13).font(skin))
                    Text("較去年同期").skinFont(.body(10)).skinForeground(\.sub)
                }
            }
        }
    }
    private func chart(_ months: [Double], highlight: Int) -> some View {
        let accent = skin.color(\.accent)
        return Chart(Array(months.enumerated()), id: \.offset) { index, value in
            BarMark(x: .value("月份", "\(index + 1)月"), y: .value("金額", value))
                .foregroundStyle(index + 1 == highlight ? accent : accent.opacity(0.4))
                .cornerRadius(4)
                .annotation(position: .top) {
                    if index + 1 == highlight && value > 0 {
                        Text(shown(money(value), hidden: hidden)).skinFont(.mono(10)).foregroundStyle(skin.onFill(skin.colors.accent))
                            .padding(.horizontal, 5).padding(.vertical, 2).background(accent, in: Capsule())
                    }
                }
        }
        .chartYAxis(.hidden)
        .frame(height: 150).padding(.top, 14)
    }
    @ViewBuilder private func exportControl(_ items: [Dividend]) -> some View {
        if let exportURL {
            ShareLink(item: exportURL) {
                Text("分享").skinFont(.title(12)).skinForeground(\.ink).frame(minWidth: 44, minHeight: 44)
            }
        } else if !items.isEmpty {
            Button { exportURL = export(items) } label: {
                Text("匯出 CSV").skinFont(.title(12)).skinForeground(\.ink).frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.plain)
        }
    }
    private func export(_ items: [Dividend]) -> URL? {
        let quote: (String) -> String = { "\"\($0.replacingOccurrences(of: "\"", with: "\"\""))\"" }
        var lines = [["入帳日期", "代號", "名稱", "除息日", "每單位配息", "股數", "扣繳費用", "入帳金額", "紀錄類型", "備註"].joined(separator: ",")]
        for x in items.sorted(by: { $0.date < $1.date }) {
            let exDay: String = x.exDate.map { DataChecks.day($0) } ?? ""
            let perShare: String = x.perShare.map { String($0) } ?? ""
            let shares: String = x.shares.map { String($0) } ?? ""
            let cells: [String] = [DataChecks.day(x.date), x.symbol, store.name(for: x.symbol), exDay, perShare, shares, String(x.deduction ?? 0), String(x.amount), x.source ?? "", x.note ?? ""]
            lines.append(cells.map(quote).joined(separator: ","))
        }
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("配息紀錄-\(year).csv")
        do { try ("\u{FEFF}" + lines.joined(separator: "\r\n")).write(to: url, atomically: true, encoding: .utf8); return url } catch { store.message = error.localizedDescription; return nil }
    }
}

/// A day from the open data (`yyyy-MM-dd`, read at Taipei midnight) as the form shows and saves it: an instant on that
/// same calendar day both on this phone's clock (what the date picker and the lists show) and in Taipei (what 配息行事曆
/// keys by), so a phone outside Taiwan never shows 12/17 for an announced 12/18.
enum DividendDay {
    static func shown(_ taipeiMidnight: Date?) -> Date? {
        guard let taipeiMidnight else { return nil }
        var taipei = Calendar(identifier: .gregorian)
        taipei.timeZone = TimeZone(identifier: "Asia/Taipei") ?? .current
        let parts = taipei.dateComponents([.year, .month, .day], from: taipeiMidnight)
        var local = Calendar(identifier: .gregorian)
        local.timeZone = .current
        guard let localStart = local.date(from: parts), let localEnd = local.date(byAdding: .day, value: 1, to: localStart),
              let taipeiEnd = taipei.date(byAdding: .day, value: 1, to: taipeiMidnight) else { return taipeiMidnight }
        let start = max(localStart, taipeiMidnight), end = min(localEnd, taipeiEnd)
        guard start < end else { return taipeiMidnight }
        return start.addingTimeInterval(end.timeIntervalSince(start) / 2)
    }
}
