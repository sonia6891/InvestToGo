import SwiftUI
import UniformTypeIdentifiers

/// One ETF's holdings on a page of their own (from 三檔比較's overlap panel).
struct ComponentsView: View {
    let symbol: String
    var body: some View { Page { ComponentsContent(symbol: symbol) }.navigationTitle("\(symbol) 成分股").navigationBarTitleDisplayMode(.inline) }
}

/// An ETF's holdings and weights. For a stock ETF of the six fund companies the app reads, the holdings are fetched by
/// themselves the first time the tab is opened on a run; other companies need a 富果 key, and a bond ETF has none.
/// Importing a holdings file of one's own stays available under 進階.
struct ComponentsContent: View {
    @EnvironmentObject var store: PortfolioStore
    let symbol: String
    @State private var busy = false
    @State private var importing = false
    @State private var showImport = false
    @State private var error: String?
    /// Codes fetched by themselves on this run, so a failure is not repeated on every visit.
    @MainActor private static var tried: Set<String> = []
    private var snapshot: ComponentSnapshot? { store.data.components?[symbol] }

    var body: some View {
        let keySaved = OfficialHistoryClient.shared.usesFugle
        VStack(alignment: .leading, spacing: 16) {
            header
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
            if let snapshot { details(snapshot) } else { empty(keySaved: keySaved) }
            importSection
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            do {
                let bytes = try DataChecks.readFile(result.get(), limit: 1_000_000)
                try store.saveComponents(ComponentSnapshot.imported(bytes, symbol: symbol))
                self.error = nil
            } catch { self.error = error.localizedDescription }
        }
        .task(id: symbol) { await autoload() }
    }

    private var header: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("\(symbol) 成分股").skinFont(.title(18)).skinForeground(\.ink)
                HStack(spacing: 12) {
                    // The label stays 「更新成分股」 while it works, so the button is always found by its name.
                    Button("更新成分股") { Task { await refresh() } }
                        .buttonStyle(SkinButtonStyle(primary: true, horizontal: 20, seed: SkinSeed.of("更新成分股")))
                        .disabled(busy)
                    if busy { Text("取得中…").skinFont(.mono(12)).skinForeground(\.sub) }
                }
                Text("元大、國泰、富邦、群益、復華、中信的 ETF 直接讀投信官網公開的持股；其他投信要在「行情連線」存富果金鑰。每檔一天更新一次。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    @ViewBuilder private func details(_ snapshot: ComponentSnapshot) -> some View {
        let sorted = snapshot.components.sorted { $0.weight > $1.weight }
        let topTen = sorted.prefix(10).reduce(0.0) { $0 + $1.weight }
        SkinSection(footer: detailsNote(snapshot)) {
            DetailRows(rows: [DetailRow("資料日期", snapshot.date), DetailRow("揭露股票權重", "\(decimal(snapshot.totalWeight))%"),
                              DetailRow("前十大合計", "\(decimal(topTen))%")])
        }
        // Active ETFs only: what changed between the two newest days (怪獸會員; the holdings themselves stay free).
        if store.isETF(symbol), store.dexFund(symbol).isActive { HoldingChangesSection(symbol: symbol) }
        SkinSection("全部持股", subtitle: "\(sorted.count) 檔，依權重排列") {
            LazyVStack(spacing: 0) {
                ForEach(sorted) { component in ComponentRow(component: component) }
            }
        }
    }
    private func detailsNote(_ snapshot: ComponentSnapshot) -> String {
        let source = snapshot.source.map { "來源：\($0)。" } ?? ""
        return "只包含已揭露股票部位，可能未含現金、債券與期貨；不是基金全部資產。" + source
    }

    private func empty(keySaved: Bool) -> some View {
        let bond = store.isBondFund(symbol)
        let supported = store.holdingsSupported(symbol)
        return SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                Text("尚無成分資料").skinFont(.title(16)).skinForeground(\.ink)
                Text(emptyReason(bond: bond, supported: supported, keySaved: keySaved))
                    .skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                if !bond && !supported && !keySaved {
                    NavigationLink(value: AppRoute.connection) {
                        Text("前往行情連線 ›").skinFont(.mono(12)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                Text("沒有資料不代表沒有重疊持股。").skinFont(.body(11)).skinForeground(\.sub)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
    private func emptyReason(bond: Bool, supported: Bool, keySaved: Bool) -> String {
        if bond { return IssuerDirectory.bondFund + "。" }
        if supported { return busy ? "正在從投信官網讀取公開的持股…" : "按「更新成分股」從投信官網讀取公開的持股。" }
        if keySaved { return "按「更新成分股」，用你存的富果金鑰讀取。" }
        return HoldingsClient.unsupportedMessage(fundName: store.name(for: symbol))
    }

    /// 進階: a holdings file of one's own (JSON with a date), for a fund the app cannot read.
    private var importSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button { showImport.toggle() } label: {
                HStack {
                    Text("進階：匯入成分檔")
                    Spacer(minLength: 8)
                    Text(showImport ? "收起" : "展開")
                }
                .skinFont(.mono(12)).skinForeground(\.sub)
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            if showImport {
                Text("自己整理的成分檔可以匯入：JSON 檔，含代號（symbol）、資料日期（date）和每檔股票的代號、名稱與權重（components）。代號要和這檔相同，匯入後會標示為使用者匯入。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                Button("選擇成分檔 JSON") { importing = true }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("選擇成分檔")))
            }
        }
    }

    private func refresh() async {
        busy = true; error = nil
        defer { busy = false }
        do { try await store.refreshComponents(symbol) } catch {
            if !(error is CancellationError) { self.error = error.localizedDescription }
        }
    }

    /// Once per run, a stock ETF from the six companies with nothing saved: fetched without asking (one public page,
    /// no key, no quota). Not under UI tests.
    private func autoload() async {
        guard OfficialPriceHistory.automatic, snapshot == nil, !busy, !Self.tried.contains(symbol),
              store.isETF(symbol), !store.isBondFund(symbol), store.holdingsSupported(symbol) else { return }
        Self.tried.insert(symbol)
        await refresh()
    }
}

/// One holding: name and code, weight, and a bar of it.
private struct ComponentRow: View {
    let component: FundComponent
    var body: some View {
        let name = component.name ?? component.symbol
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).skinFont(.body(14)).skinForeground(\.ink).lineLimit(1)
                    Text(component.symbol).skinFont(.mono(10)).skinForeground(\.sub)
                }
                Spacer(minLength: 8)
                Text("\(decimal(component.weight))%").skinFont(.mono(14)).skinForeground(\.ink)
            }
            SkinBar(value: min(max(component.weight, 0), 100) / 100, height: 8, label: name)
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
}

extension PortfolioStore {
    /// Look-through exposure with directly held stocks merged in, priced the same way as the holdings' market value.
    var exposures: [ExposureRow] { ResearchMath.exposures(data, stocks: [], quote: { self.quote($0) }) }
}

/// Two held ETFs and what they share.
private struct OverlapPair: Identifiable {
    let left: String
    let right: String
    let count: Int
    /// The smaller weight of each shared stock, added up (%).
    let weight: Double
    var id: String { "\(left)|\(right)" }
}

/// 持股透視: 持股集中度 (free), 重疊成分 and 產業分布 (怪獸會員), and how far each held ETF's holdings have come.
struct ExposureView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var tab: Int
    @State private var busy = false
    /// The last failure per code, shown in 各檔成分股 until it is fetched.
    @State private var failures: [String: String] = [:]
    /// Whether this run already fetched the six companies' holdings by itself.
    @MainActor private static var tried = false
    /// The 產業分布 tab, which 會員's tool list opens the page on.
    static let industryTab = 2
    /// `tab` picks the tab the page opens on (0 持股集中度, `industryTab` 產業分布).
    init(tab: Int = 0) { _tab = State(initialValue: tab) }
    private var rows: [ExposureRow] { store.exposures }
    private var covered: [Holding] { store.data.holdings.filter { store.quote($0.symbol)?.isTWD == true && store.data.components?[$0.symbol] != nil } }
    /// Held ETFs still without holdings that can be fetched now: the six companies, or any company with a 富果 key.
    private func fetchable(keySaved: Bool) -> [String] {
        store.holdingsToFetch.filter { keySaved || store.holdingsSupported($0) }
    }

    var body: some View {
        let keySaved = OfficialHistoryClient.shared.usesFugle
        let missing = fetchable(keySaved: keySaved)
        Page {
            SegmentBar(items: ["持股集中度", "重疊成分", "產業分布"], selection: $tab, pill: true, filled: true)
            switch tab {
            case 1: MemberLock(.overlap) { overlaps } preview: { overlapPreview }
            case Self.industryTab: IndustryBreakdown()
            default: concentration
            }
            if !missing.isEmpty {
                Button(busy ? "取得中…" : "取得 \(missing.count) 檔持有 ETF 的成分股") { Task { await load(missing) } }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("取得持有成分股"), stretch: true))
                    .disabled(busy)
            }
            status(keySaved: keySaved)
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                VStack(spacing: 0) {
                    Text("持股透視").skinFont(.title(16)).skinForeground(\.ink)
                    Text("持股集中度、重疊成分與產業分布").skinFont(.body(10)).skinForeground(\.sub)
                }
            }
        }
        .task { await autoload() }
    }

    // MARK: 持股集中度

    @ViewBuilder private var concentration: some View {
        if rows.isEmpty { byFund } else { topStocks }
    }
    private var byFund: some View {
        let slices = makeSlices(store.data.holdings, key: { $0.symbol }, value: { store.marketValue(of: $0) ?? $0.cost })
        let total = max(slices.reduce(0.0) { $0 + $1.amount }, 0.000001)
        return SkinSection("ETF 集中度", footer: "取得持有 ETF 的成分股後，會改為顯示背後的個股與前十大持股。") {
            if slices.isEmpty {
                Text("還沒有持有紀錄。").skinFont(.body(13)).skinForeground(\.sub).padding(.vertical, 8)
            }
            ForEach(Array(slices.enumerated()), id: \.element.id) { index, slice in
                if index > 0 { SkinDivider(seed: UInt64(index)) }
                ShareRow(name: slice.label, detail: store.name(for: slice.label), share: slice.amount / total)
            }
        }
    }
    private var topStocks: some View {
        let total = store.data.holdings.reduce(0.0) { $0 + (store.marketValue(of: $1) ?? 0) }
        let base = max(total, 1)
        let top = Array(rows.prefix(10))
        let topShare = top.reduce(0.0) { $0 + $1.value } / base * 100
        return SkinSection("前十大持股", subtitle: "合計 \(decimal(topShare))%",
                           footer: "比重＝透過 ETF 間接持有加上直接持有的金額 ÷ 你的台幣持有市值；納入 \(covered.count)／\(store.data.holdings.count) 筆持有。不同 ETF 可能使用不同公告日期。") {
            ForEach(Array(top.enumerated()), id: \.element.id) { index, row in
                if index > 0 { SkinDivider(seed: UInt64(index)) }
                ShareRow(rank: index + 1, name: row.name, detail: row.funds.sorted().joined(separator: "、"), share: row.value / base)
            }
        }
    }

    // MARK: 重疊成分

    private var pairs: [OverlapPair] {
        let symbols = Array(Set(store.data.holdings.map(\.symbol))).sorted().filter { store.data.components?[$0] != nil }
        var result: [OverlapPair] = []
        for i in symbols.indices {
            for j in symbols.indices where j > i {
                guard let a = store.data.components?[symbols[i]], let b = store.data.components?[symbols[j]] else { continue }
                let shared = ResearchMath.overlap(a, b)
                result.append(OverlapPair(left: symbols[i], right: symbols[j], count: shared.count,
                                          weight: shared.reduce(0.0) { $0 + min($1.left, $1.right) }))
            }
        }
        return result.sorted { $0.weight > $1.weight }
    }
    private var overlaps: some View {
        let list = pairs
        return SkinSection(footer: "重疊權重下限＝共同成分在兩檔 ETF 權重的較小值加總。沒有共同股票也不表示整體風險沒有重疊。") {
            if list.isEmpty {
                Text("至少需要兩檔持有 ETF 的成分資料才能比較重疊。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true).padding(.vertical, 8)
            }
            ForEach(Array(list.enumerated()), id: \.element.id) { index, pair in
                if index > 0 { SkinDivider(seed: UInt64(index + 1)) }
                HStack(spacing: 8) {
                    Text("\(pair.left) × \(pair.right)").skinFont(.title(15)).skinForeground(\.ink)
                    Spacer(minLength: 8)
                    Text("共同 \(pair.count) 檔").skinFont(.body(11)).skinForeground(\.sub)
                    Text("\(decimal(pair.weight))%").skinFont(.mono(14)).skinForeground(\.ink).frame(width: 64, alignment: .trailing)
                }
                .frame(minHeight: 44)
            }
        }
    }
    /// What a non-member sees behind the lock: a fixed sample, never the person's own holdings.
    private var overlapPreview: some View {
        SkinSection {
            ForEach([("台積電", 2), ("鴻海", 2), ("聯發科", 2)], id: \.0) { row in
                SkinFormRow(row.0) { Text("共同 \(row.1) 檔").skinFont(.body(12)).skinForeground(\.sub) }
            }
        }
    }

    // MARK: 各檔成分股

    @ViewBuilder private func status(keySaved: Bool) -> some View {
        let held = Array(Set(store.data.holdings.map(\.symbol))).sorted().filter { store.isETF($0) }
        if held.isEmpty {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    Text("還沒有持有的 ETF").skinFont(.title(16)).skinForeground(\.ink)
                    Text("新增持有後，這裡會依持有的 ETF 成分股，算出背後的個股集中度與重疊。").skinFont(.body(12)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                    NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: nil)) { Text("新增持有") }
                        .buttonStyle(SkinButtonStyle(primary: true, horizontal: 24, seed: SkinSeed.of("新增持有")))
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        } else {
            SkinSection("各檔成分股", footer: "元大、國泰、富邦、群益、復華、中信的 ETF 直接讀投信官網；其他投信要用富果金鑰。債券型 ETF 沒有股票成分。") {
                ForEach(Array(held.enumerated()), id: \.element) { index, code in
                    if index > 0 { SkinDivider(seed: SkinSeed.of(code)) }
                    SkinFormRow(code, subtitle: store.name(for: code)) {
                        Text(statusText(code, keySaved: keySaved)).skinFont(.body(12))
                            .foregroundStyle(failures[code] == nil ? skin.color(\.ink) : Palette.red)
                            .multilineTextAlignment(.trailing).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            if !keySaved && held.contains(where: { needsKey($0) }) {
                NavigationLink(value: AppRoute.connection) {
                    Text("前往行情連線，存富果金鑰 ›").skinFont(.mono(12)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
            NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: nil)) {
                Text("新增持有 ›").skinFont(.mono(12)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }
    private func needsKey(_ code: String) -> Bool {
        store.data.components?[code] == nil && !store.isBondFund(code) && !store.holdingsSupported(code)
    }
    private func statusText(_ code: String, keySaved: Bool) -> String {
        if let snapshot = store.data.components?[code] { return "已取得・資料日 \(snapshot.date)" }
        if store.isBondFund(code) { return "債券型，沒有股票成分" }
        if let failure = failures[code] { return failure }
        if store.holdingsSupported(code) { return "可從投信官網取得" }
        return keySaved ? "用富果金鑰取得" : "需要富果金鑰"
    }

    private func load(_ symbols: [String]) async {
        busy = true
        defer { busy = false }
        for symbol in symbols {
            if Task.isCancelled { return }
            do {
                try await store.refreshComponents(symbol)
                failures[symbol] = nil
            } catch {
                if error is CancellationError { return }
                failures[symbol] = error.localizedDescription
            }
        }
    }

    /// Once per run: the held ETFs of the six companies with nothing saved, without a tap (public pages, no key).
    private func autoload() async {
        guard OfficialPriceHistory.automatic, !Self.tried, !busy else { return }
        let supported = store.holdingsToFetch.filter { store.holdingsSupported($0) }
        guard !supported.isEmpty else { return }
        Self.tried = true
        await load(supported)
    }
}

/// A name, an optional line under it, its share as a percentage and a bar.
private struct ShareRow: View {
    var rank: Int? = nil
    let name: String
    var detail: String? = nil
    let share: Double
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                if let rank { Text("\(rank)").skinFont(.mono(11)).skinForeground(\.sub).frame(minWidth: 18, alignment: .leading) }
                VStack(alignment: .leading, spacing: 2) {
                    Text(name).skinFont(.body(14)).skinForeground(\.ink).lineLimit(1)
                    if let detail, !detail.isEmpty, detail != name {
                        Text(detail).skinFont(.body(10)).skinForeground(\.sub).lineLimit(1)
                    }
                }
                Spacer(minLength: 8)
                Text("\(decimal(share * 100))%").skinFont(.mono(14)).skinForeground(\.ink)
            }
            SkinBar(value: share, height: 8, label: name)
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
}

/// 三檔比較's overlap between two chosen ETFs, with each one's holdings a tap away.
struct OverlapPanel: View {
    @EnvironmentObject var store: PortfolioStore
    let left: String
    let right: String
    var body: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("成分股重疊 · \(left) × \(right)").skinFont(.title(16)).skinForeground(\.ink)
                content
                links
            }
        }
    }
    @ViewBuilder private var content: some View {
        if left == right {
            Text("請選擇兩檔不同 ETF。").skinFont(.body(13)).skinForeground(\.sub)
        } else if let a = store.data.components?[left], let b = store.data.components?[right] {
            OverlapDetail(left: left, right: right, a: a, b: b)
        } else {
            Text("尚缺成分資料，無法計算重疊。點下面的成分股，可以先取得各檔的持股。").skinFont(.body(13)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
    private var links: some View {
        HStack {
            NavigationLink(destination: ComponentsView(symbol: left).gameBarSpace().silencesScrollTop()) { linkLabel(left) }
                .buttonStyle(.plain)
            Spacer(minLength: 8)
            NavigationLink(destination: ComponentsView(symbol: right).gameBarSpace().silencesScrollTop()) { linkLabel(right) }
                .buttonStyle(.plain)
        }
    }
    private func linkLabel(_ code: String) -> some View {
        Text("\(code) 成分股 ›").skinFont(.mono(12)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
    }
}

/// The figures of one pair: how many stocks and how much weight they share, the two dates, and the shared stocks.
private struct OverlapDetail: View {
    let left: String
    let right: String
    let a: ComponentSnapshot
    let b: ComponentSnapshot
    var body: some View {
        let rows = ResearchMath.overlap(a, b)
        VStack(alignment: .leading, spacing: 8) {
            DetailRows(rows: [DetailRow("共同股票", "\(rows.count) 檔"),
                              DetailRow("共同權重下限", "\(decimal(rows.reduce(0.0) { $0 + min($1.left, $1.right) }))%")])
            Text("\(left)：\(a.date)（揭露 \(decimal(a.totalWeight))%）\n\(right)：\(b.date)（揭露 \(decimal(b.totalWeight))%）")
                .skinFont(.mono(10)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            if a.date != b.date { Text("公告日期不同，結果並非同日比較。").skinFont(.body(11)).foregroundStyle(Palette.orange) }
            Text("共同權重為各共同股票兩邊較小權重的加總，未揭露部位不推估。沒有共同股票也不表示整體風險沒有重疊。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            ForEach(rows) { row in
                HStack(spacing: 8) {
                    Text(row.name).skinFont(.body(13)).skinForeground(\.ink).lineLimit(1)
                    Spacer(minLength: 8)
                    Text("\(decimal(row.left))% / \(decimal(row.right))%").skinFont(.mono(11)).skinForeground(\.sub)
                }
                .padding(.vertical, 4)
                .accessibilityElement(children: .combine)
            }
        }
    }
}

/// 走勢's 歷史績效: the span, 「更新歷史績效」 (saved with the records), the download's progress and the statistics.
/// Without a 富果 key the closes come from the exchanges (`OfficialPriceHistory`); with one, from 富果 first.
struct HistoryContent: View {
    @EnvironmentObject var store: PortfolioStore
    let symbol: String
    let fund: Fund?
    @ObservedObject var loader: PriceHistoryLoader
    @State private var years = 3
    private var history: PriceHistory? { store.data.histories?[symbol] ?? loader.history ?? PriceHistoryLoader.cached(symbol) }

    var body: some View {
        let keySaved = OfficialHistoryClient.shared.usesFugle
        VStack(alignment: .leading, spacing: 14) {
            SkinSection("歷史績效", footer: note(keySaved: keySaved)) {
                VStack(alignment: .leading, spacing: 10) {
                    FlowChips {
                        ForEach(keySaved ? OfficialPriceHistory.fugleYears : OfficialPriceHistory.officialYears, id: \.self) { span in
                            SkinChip(span == 16 ? "最長 16 年" : "\(span) 年", selected: years == span) { years = span }
                        }
                    }
                    // The label stays 「更新歷史績效」 while it works; the bar below shows the progress.
                    Button("更新歷史績效") { loader.start(symbol: symbol, fund: fund, years: years, save: true, store: store) }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("更新歷史績效")))
                        .disabled(loader.running)
                    progress(keySaved: keySaved)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 8)
            }
            if let history, let stats = try? PerformanceStats(history) { statistics(history, stats) }
        }
        .task(id: years) { await loader.refreshEstimate(symbol: symbol, fund: fund, years: years) }
    }

    @ViewBuilder private func progress(keySaved: Bool) -> some View {
        if loader.running {
            SkinBar(value: loader.progress, height: 8, label: "下載進度")
            Text(keySaved ? "正在取得還原日收盤價…" : "正在讀取證交所／櫃買中心的日收盤與除權息資料…")
                .skinFont(.body(11)).skinForeground(\.sub)
        } else if !keySaved, let wait = OfficialPriceHistory.waitText(loader.estimate) {
            Text(wait).skinFont(.body(11)).skinForeground(\.sub)
        }
        if let error = loader.error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
        if !keySaved {
            NavigationLink(value: AppRoute.connection) {
                Text("前往行情連線，用富果金鑰取更長的區間 ›").skinFont(.mono(11)).skinForeground(\.ink)
                    .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
    }
    private func note(keySaved: Bool) -> String {
        if keySaved {
            return "用你存的富果金鑰取還原日收盤價，最早自 2010 年或基金上市日開始；富果沒有回應時，改用證交所、櫃買中心的資料。"
        }
        return "不需要金鑰：用證交所、櫃買中心的日收盤價，依官方除息與分割資料還原。資料一個月一個月讀（每次間隔 2 秒），讀過的會留在手機裡，最長 10 年。"
    }

    private func statistics(_ history: PriceHistory, _ stats: PerformanceStats) -> some View {
        let first = history.points.first?.date ?? ""
        let last = history.points.last?.date ?? ""
        return SkinSection("績效統計", footer: "資料取得日 \(history.fetchedDay)；\(history.source)。依還原價格計算，並非你的交易損益；未另計稅費、匯率或個人配息再投入。年化報酬至少需一年，波動率至少需 20 個報酬樣本。無資料期間不補造價格。") {
            stat("區間報酬", stats.change)
            SkinDivider(seed: 2)
            stat("年化報酬", stats.annualized)
            SkinDivider(seed: 3)
            stat("最大回撤", stats.drawdown)
            SkinDivider(seed: 4)
            stat("年化波動率", stats.volatility)
            SkinDivider(seed: 5)
            SkinFormRow("資料期間", subtitle: "\(history.points.count) 筆") {
                Text("\(first) ～ \(last)").skinFont(.mono(11)).skinForeground(\.ink).multilineTextAlignment(.trailing)
            }
        }
    }
    private func stat(_ title: String, _ value: Double?) -> some View {
        SkinFormRow(title) {
            Text(value.map { "\(decimal($0 * 100))%" } ?? "資料期間不足").skinFont(.mono(13)).skinForeground(\.ink)
        }
    }
}

/// 資訊's fees: the published annual expense (投信投顧公會), the contract fees the person recorded, and why they differ.
struct FeesContent: View {
    @EnvironmentObject var store: PortfolioStore
    let fund: Fund
    @State private var editing = false
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            annual
            recorded
            SkinSection("三種費用不能混用") {
                Text("經理費與保管費可能依基金規模分級距；年度總費用率還包含其他實際支出。不要把兩項契約費率相加，當成完整年度總費用率。")
                    .skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                    .padding(.vertical, 8)
            }
            if let url = officialURL {
                Link(destination: url) {
                    Text("前往官方 ETF 資料專區 ›").skinFont(.mono(12)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
                }
            }
        }
        .sheet(isPresented: $editing) { FeeEditor(symbol: fund.id).silencesScrollTop() }
    }
    private var officialURL: URL? {
        URL(string: fund.market == "TPEx" ? "https://info.tpex.org.tw/ETF/zh/" : "https://www.twse.com.tw/zh/ETFortune/etfInfo/\(fund.id)")
    }

    private var annual: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("已公布的年度實際費用").skinFont(.title(16)).skinForeground(\.ink).accessibilityIdentifier("annual-fee-heading")
            if let catalog = AnnualFeeCatalog.bundled, let fee = catalog.records[fund.id] {
                SkinCard {
                    VStack(alignment: .leading, spacing: 0) {
                        HStack(alignment: .firstTextBaseline) {
                            Text("\(String(fee.year)) 年總費用率").skinFont(.body(15)).skinForeground(\.ink)
                            Spacer(minLength: 8)
                            Text("\(decimal(fee.total))%").skinFont(.big(26)).skinForeground(\.ink)
                        }
                        .padding(.vertical, 8)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(String(fee.year)) 年總費用率")
                        .accessibilityValue("\(decimal(fee.total))%")
                        .accessibilityIdentifier("annual-fee-total")
                        SkinDivider(seed: 9)
                        DetailRows(rows: feeRows(fee))
                    }
                }
                Text("統計截至 \(String(fee.year))/12/31；取得日 \(catalog.fetchedDay)。基金統編 \(fee.fundID)。全年累計實際比率，並非現行契約費率；當年新成立基金可能未涵蓋完整一年。總費用率使用原始公布值，各項四捨五入後可能不完全相加一致。交易費用扣抵申購／買回交易費，不能全部相加。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            } else {
                SkinCard {
                    Text("這檔尚未配對到已核對的年度費用資料。新掛牌、主動式、期貨型或更名基金可能缺值；不顯示為 0%。")
                        .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
    private func feeRows(_ fee: AnnualExpense) -> [DetailRow] {
        [DetailRow("經理費", "\(decimal(fee.management))%"), DetailRow("保管費", "\(decimal(fee.custody))%"),
         DetailRow("交易手續費", "\(decimal(fee.commission))%"), DetailRow("交易稅", "\(decimal(fee.tax))%"),
         DetailRow("申購／買回交易費（扣抵）", "\(decimal(fee.subscriptionOffset))%"),
         DetailRow("保證費", "\(decimal(fee.guarantee))%"), DetailRow("其他費用", "\(decimal(fee.other))%")]
    }

    private var recorded: some View {
        VStack(alignment: .leading, spacing: 10) {
            SkinSection("費用率與級距", footer: store.data.fees?[fund.id] == nil ? nil : "使用者記錄，尚未由 App 核驗最新契約。") {
                if let fee = store.data.fees?[fund.id] {
                    DetailRows(rows: recordedRows(fee))
                } else {
                    Text("尚未收錄經核對的費用率，缺值不當成 0%。").skinFont(.body(13)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true).padding(.vertical, 8)
                }
            }
            Button("記錄／更新費用資料") { editing = true }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("記錄費用資料")))
        }
    }
    private func recordedRows(_ fee: FeeRecord) -> [DetailRow] {
        var rows = [DetailRow("經理費", fee.management.isEmpty ? "—" : fee.management),
                    DetailRow("保管費", fee.custody.isEmpty ? "—" : fee.custody)]
        if let rate = fee.annualExpensePercent, let year = fee.expenseYear {
            rows.append(DetailRow("\(String(year)) 年總費用率", "\(decimal(rate))%"))
        }
        rows.append(DetailRow("資料日期", fee.effectiveDate))
        if !fee.note.isEmpty { rows.append(DetailRow("備註", fee.note)) }
        return rows
    }
}

/// 記錄費用資料: the contract fees from the prospectus or the fund company's notice, in the skin's own fields.
struct FeeEditor: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) var dismiss
    @Environment(\.skin) private var skin
    let symbol: String
    @State private var date = Date()
    @State private var management = ""
    @State private var custody = ""
    @State private var expense = ""
    @State private var year = ""
    @State private var source = ""
    @State private var note = ""
    @State private var error: String?

    var body: some View {
        VStack(spacing: 0) {
            SkinSheetHeader("記錄費用資料", leading: "取消", leadingAction: { dismiss() }, trailing: "儲存", trailingAction: { save() })
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    SkinSection("依公開說明書或投信公告填寫") {
                        SkinDateRow("有效／查核日期", selection: $date, latest: Date())
                        SkinDivider(seed: 2)
                        NoteField(title: "經理費與完整級距", text: $management)
                        SkinDivider(seed: 3)
                        NoteField(title: "保管費與完整級距", text: $custody)
                    }
                    SkinSection("選填：已公布的年度實際費用") {
                        SkinField("總費用率", text: $expense, unit: "%", keyboard: .decimalPad).padding(.vertical, 6)
                        SkinField("西元統計年度", text: $year, keyboard: .numberPad).padding(.vertical, 6)
                        NoteField(title: "備註", text: $note)
                    }
                    if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
                }
                .padding(16)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background { skin.color(\.page).ignoresSafeArea() }
        .presentationDetents([.large])
        .onAppear(perform: fill)
    }

    private func save() {
        do {
            // Read with the phone region's decimal separator: "0,43" is 0.43 in de-DE.
            let expenseValue = typedNumber(expense), yearValue = typedWhole(year)
            if (!expense.isEmpty && expenseValue == nil) || (!year.isEmpty && yearValue == nil) { throw AppDataError("費用率及年度須為數字。") }
            try store.saveFee(FeeRecord(symbol: symbol, effectiveDate: DataChecks.day(date), management: management, custody: custody,
                                        annualExpensePercent: expenseValue, expenseYear: yearValue, sourceURL: source, note: note))
            dismiss()
        } catch { self.error = error.localizedDescription }
    }

    private func fill() {
        guard let value = store.data.fees?[symbol] else { return }
        date = DataChecks.date(value.effectiveDate) ?? Date()
        management = value.management; custody = value.custody
        expense = value.annualExpensePercent.map { plainNumber($0) } ?? ""
        year = value.expenseYear.map { String($0) } ?? ""
        source = value.sourceURL; note = value.note
    }
}

/// A titled text box that grows with its text, framed like the skin's other fields.
private struct NoteField: View {
    @Environment(\.skin) private var skin
    let title: String
    @Binding var text: String
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).skinFont(.body(13)).skinForeground(\.sub)
            TextField("", text: $text, axis: .vertical)
                .lineLimit(2...6)
                .skinFont(.body(15))
                .foregroundStyle(skin.color(\.ink))
                .padding(.horizontal, 12).padding(.vertical, 10)
                .skinSlotFrame(filled: false, seed: SkinSeed.of(title))
                .accessibilityLabel(title)
        }
        .padding(.vertical, 8)
    }
}
