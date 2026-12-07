import SwiftUI

extension PortfolioStore {
    /// The active ETFs among what is held or in the favourites, by code (主動式追蹤 follows these). Active bond ETFs
    /// (00980D…) are left out: they hold no stocks, so there is never a change of holdings to show.
    var trackedActiveFunds: [Fund] {
        Set(data.holdings.map(\.symbol)).union(data.favorites).sorted()
            .filter { isETF($0) && !isBondFund($0) }
            .map { dexFund($0) }
            .filter(\.isActive)
    }
}

/// What changed between two days of an ETF's holdings: the two days said plainly, then 新增, 剔除 and 權重變化.
struct HoldingChangeList: View {
    @Environment(\.skin) private var skin
    let change: SnapshotChange

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if change.mixedSources {
                // One line and no lists: a company's page and 富果 (or an imported file) do not list alike.
                Text(SnapshotDiff.mixedSources).skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("holding-changes-mixed")
            } else {
                Text(change.title).skinFont(.title(15)).foregroundStyle(skin.color(\.ink))
                if change.isEmpty {
                    Text("這兩次公布的持股沒有變化。").skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).padding(.top, 6)
                }
            }
            if !change.added.isEmpty {
                heading("新增 \(change.added.count) 檔")
                ForEach(change.added) { row($0, value: "\(decimal($0.weight))%", note: "目前權重") }
            }
            if !change.removed.isEmpty {
                heading("剔除 \(change.removed.count) 檔")
                ForEach(change.removed) { row($0, value: "\(decimal($0.weight))%", note: "原本權重") }
            }
            if !change.changed.isEmpty {
                heading(change.changedCut ? "權重變化（變動最大的前 \(SnapshotDiff.limit) 檔）" : "權重變化")
                ForEach(change.changed.indices, id: \.self) { i in
                    row(change.changed[i].component, value: "\(signed(change.changed[i].delta, decimal)) 個百分點",
                        note: "目前 \(decimal(change.changed[i].component.weight))%")
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func heading(_ text: String) -> some View {
        HStack(spacing: 6) {
            SkinHeadingMark()
            Text(text).skinFont(.title(13)).foregroundStyle(skin.color(\.accent))
        }
        .padding(.top, 14)
    }

    private func row(_ component: FundComponent, value: String, note: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(component.name ?? component.symbol).skinFont(.title(14)).foregroundStyle(skin.color(\.ink))
                Text(component.symbol).skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 2) {
                Text(value).skinFont(.mono(14)).foregroundStyle(skin.color(\.ink))
                Text(note).skinFont(.body(11)).monospacedDigit().foregroundStyle(skin.color(\.sub))
            }
        }
        .padding(.top, 8)
        .accessibilityElement(children: .combine)
    }
}

/// 主動式追蹤 (spec 5.3, 怪獸會員): the active ETFs that are held or in the favourites, each with what changed between
/// the two newest days of holdings kept on the phone. A member's list refreshes itself quietly when the screen opens
/// (`HoldingsClient` asks each company at most once a Taipei day).
struct ActiveTrackingView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.skin) private var skin
    @State private var busy = false
    /// What went wrong for an ETF in the last 更新, by code.
    @State private var errors: [String: String] = [:]
    @State private var task: Task<Void, Never>?

    /// The six companies whose pages `HoldingsClient` reads (`Issuer`); an active ETF from another one stays empty.
    static let supported = "目前支援元大、國泰、富邦、群益、復華、中信六家投信。"
    /// The companies with active ETFs whose pages are not read, and the way round it (ACTIVE-ISSUERS: none of their
    /// pages could be checked well enough to read them yet).
    static let unsupportedNote = "統一、野村、安聯、摩根、聯博、凱基、第一金、永豐、台新、兆豐等投信暫不支援；在設定的「富果行情連線」存自己的金鑰，就能讀到它們的成分股。"
    private static let testing = ProcessInfo.processInfo.arguments.contains("--ui-testing")

    /// Whether opening the screen refreshes the list by itself: for a member, online, and never in a UI test (whose
    /// holdings are seeded and must not be replaced by a download).
    static func refreshesOnAppear(member: Bool, testing: Bool, offline: Bool) -> Bool { member && !testing && !offline }

    var body: some View {
        Page {
            ToolPageHeader(code: "ACTIVE", title: "主動式追蹤", subtitle: "主動式 ETF 前後兩次持股的變化")
            MemberLock(.activeTracking) { tracking } preview: { preview }
            // Outside the lock: a member and someone looking at the preview both read which companies are covered.
            VStack(alignment: .leading, spacing: 4) {
                Text(Self.supported).accessibilityIdentifier("active-tracking-supported")
                Text(Self.unsupportedNote).fixedSize(horizontal: false, vertical: true)
                Text("資料來自各投信官網公開的持股，更新時間依投信而定。")
                Text("這裡只整理公開持股的變動，不是投資建議。")
            }
            .skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
        }
        .navigationTitle("主動式追蹤").navigationBarTitleDisplayMode(.inline)
        .task {
            let funds = store.trackedActiveFunds.map(\.id).filter { store.holdingsSupported($0) }
            guard !funds.isEmpty, task == nil,
                  Self.refreshesOnAppear(member: membership.has(.activeTracking), testing: Self.testing, offline: Connectivity.shared.offline)
            else { return }
            task = Task { await refresh(funds, quiet: true) }
        }
        .onDisappear { task?.cancel(); task = nil; busy = false }
    }

    // MARK: Member

    @ViewBuilder private var tracking: some View {
        let funds = store.trackedActiveFunds
        if funds.isEmpty {
            SkinCard {
                VStack(alignment: .leading, spacing: 8) {
                    Text("你持有或收藏的 ETF 裡還沒有主動式 ETF。").skinFont(.title(15)).foregroundStyle(skin.color(\.ink))
                        .accessibilityIdentifier("active-tracking-empty")
                    Text("把主動式 ETF 加進收藏或持有，就會出現在這裡。").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                    SkinButton("去找主動式 ETF", primary: false) { navigation.open(.find) }
                        .accessibilityIdentifier("active-tracking-find")
                }
            }
        } else {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    SkinButton(busy ? "更新中…" : "更新") { task?.cancel(); task = Task { await refresh(funds.map(\.id), quiet: false) } }
                        .disabled(busy)
                        .accessibilityIdentifier("active-tracking-refresh")
                    Text("每檔一天更新一次；變化是最新兩次持股的比較。").skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                }
            }
            ForEach(funds) { card($0) }
        }
    }

    @ViewBuilder private func card(_ fund: Fund) -> some View {
        let history = store.componentHistory(for: fund.id)
        // Holdings saved before the history was kept are still the latest day known.
        let latest = history.first ?? store.data.components?[fund.id]
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(fund.name).skinFont(.title(16)).foregroundStyle(skin.color(\.ink))
                        Text(fund.id).skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                    }
                    Spacer(minLength: 0)
                    if let latest {
                        Text("最新資料 \(SnapshotDiff.shortDay(latest.date))").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                    }
                }
                if let message = errors[fund.id] {
                    Text(message).skinFont(.body(12)).foregroundStyle(skin.color(\.up)).fixedSize(horizontal: false, vertical: true)
                        .padding(.top, 8)
                }
                cardBody(fund, history: history, hasLatest: latest != nil)
            }
        }
    }

    @ViewBuilder private func cardBody(_ fund: Fund, history: [ComponentSnapshot], hasLatest: Bool) -> some View {
        if let change = SnapshotDiff.latest(history) {
            HoldingChangeList(change: change).padding(.top, 12)
        } else if hasLatest {
            Text("下次更新後就能看到變化").skinFont(.body(14)).foregroundStyle(skin.color(\.sub)).padding(.top, 12)
        } else if errors[fund.id] == nil, !store.holdingsSupported(fund.id) {
            // Said before anyone taps 更新: this company's page is not read.
            Text(HoldingsClient.unsupportedMessage(fundName: fund.name)).skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
                .fixedSize(horizontal: false, vertical: true).padding(.top, 12)
        } else {
            Text("還沒有這檔的持股資料，按「更新」取得。").skinFont(.body(14)).foregroundStyle(skin.color(\.sub)).padding(.top, 12)
        }
    }

    /// One ETF after another (`HoldingsClient` spaces the requests and asks each company once a day). An ETF that
    /// fails keeps what was saved and says why on its own card; leaving the screen stops the rest.
    /// `quiet` (the refresh on opening): a failure says nothing, the saved holdings simply stay.
    private func refresh(_ symbols: [String], quiet: Bool) async {
        busy = true
        if !quiet { errors = [:] }
        for symbol in symbols {
            do {
                try await store.refreshComponents(symbol)
            } catch {
                if Task.isCancelled || error is CancellationError { return }
                if !quiet { errors[symbol] = error.localizedDescription }
            }
            if Task.isCancelled { return }
        }
        busy = false
    }

    // MARK: Preview behind the lock

    /// Made-up names and numbers: what the screen looks like, never anyone's holdings.
    private static let sample = SnapshotChange(
        from: "2026-11-11", to: "2026-11-13",
        added: [FundComponent(symbol: "1001", name: "範例股票 A", weight: 3.2)],
        removed: [FundComponent(symbol: "1002", name: "範例股票 B", weight: 1.8)],
        changed: [(component: FundComponent(symbol: "1003", name: "範例股票 C", weight: 12.4), delta: 2.1),
                  (component: FundComponent(symbol: "1004", name: "範例股票 D", weight: 4.6), delta: -1.2)])

    private var preview: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("範例主動式 ETF").skinFont(.title(16)).foregroundStyle(skin.color(\.ink))
                        Text("00000A").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                    }
                    Spacer(minLength: 0)
                    Text("最新資料 11/13").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                }
                HoldingChangeList(change: Self.sample).padding(.top, 12)
            }
        }
    }
}

/// 「持股變化」 on an active ETF's 成分 tab. A member sees what changed between the two newest days; anyone else sees
/// one line that opens 會員, and none of the data. The holdings themselves stay free above and below it.
struct HoldingChangesSection: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.skin) private var skin
    let symbol: String

    var body: some View {
        SkinPanel {
            SectionHeading(title: "持股變化")
            if membership.has(.activeTracking) {
                if let change = SnapshotDiff.latest(store.componentHistory(for: symbol)) {
                    HoldingChangeList(change: change).padding(.top, 12)
                } else {
                    Text("下次更新後就能看到變化").skinFont(.body(14)).foregroundStyle(skin.color(\.sub)).padding(.top, 12)
                }
            } else {
                Button { navigation.push(.member) } label: {
                    HStack(spacing: 8) {
                        MemberCrown().frame(width: 18, height: 18)
                        Text("怪獸會員可以看前後兩次持股的變化").skinFont(.body(14)).foregroundStyle(skin.color(\.ink))
                            .multilineTextAlignment(.leading)
                        Spacer(minLength: 0)
                        Text("›").skinFont(.title(17)).foregroundStyle(skin.color(\.sub)).accessibilityHidden(true)
                    }
                    .frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("holding-changes-lock")
                .padding(.top, 4)
            }
        }
    }
}
