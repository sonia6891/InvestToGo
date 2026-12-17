import SwiftUI

/// Filters from the design: market, management, theme, industry, distribution frequency, asset class and structure,
/// and for 怪獸會員 two bands on published figures: 近一年殖利率 (the bundled 圖鑑 facts) and 年度總費用率 (the
/// bundled annual fees). A band only narrows the list; no band is put forward over another.
struct FundFilter: Equatable {
    var markets: Set<String> = []
    var management: String? = nil
    var themes: Set<String> = []
    var industries: Set<String> = []
    var frequencies: Set<String> = []
    var assets: Set<String> = []
    var structures: Set<String> = []
    var yieldBands: Set<String> = []
    var feeBands: Set<String> = []
    var isEmpty: Bool { self == FundFilter() }

    static let yieldOptions = ["未滿 2%", "2–4%", "4–6%", "6% 以上"]
    static let feeOptions = ["未滿 0.3%", "0.3–0.6%", "0.6–1%", "1% 以上"]

    /// The band of `value` between `edges` (each edge opens the next band); nil without a usable figure.
    static func band(_ value: Double?, edges: [Double], names: [String]) -> String? {
        guard let value, value.isFinite, value >= 0, names.count == edges.count + 1 else { return nil }
        let index = edges.firstIndex { value < $0 } ?? edges.count
        return names[index]
    }
    static func yieldBand(_ value: Double?) -> String? { band(value, edges: [2, 4, 6], names: yieldOptions) }
    static func feeBand(_ value: Double?) -> String? { band(value, edges: [0.3, 0.6, 1], names: feeOptions) }

    func matches(_ fund: Fund, frequency: String?) -> Bool {
        matches(fund, frequency: frequency, yield: DexSnapshot.bundled?.funds[fund.id]?.yield,
                fee: AnnualFeeCatalog.bundled?.records[fund.id]?.total)
    }
    /// `yield` and `fee` are the fund's published figures in %; a fund without one is left out once its band is chosen.
    func matches(_ fund: Fund, frequency: String?, yield: Double?, fee: Double?) -> Bool {
        if !markets.isEmpty && !markets.contains(fund.marketName) { return false }
        if let management, management != fund.managementType { return false }
        if !themes.isEmpty && !themes.contains(fund.theme) { return false }
        if !industries.isEmpty && !industries.contains(fund.industry ?? "") { return false }
        if !frequencies.isEmpty && !frequencies.contains(frequency ?? "") { return false }
        if !assets.isEmpty && !assets.contains(fund.assetKind) { return false }
        if !structures.isEmpty && !structures.contains(fund.structure) { return false }
        if !yieldBands.isEmpty && !yieldBands.contains(Self.yieldBand(yield) ?? "") { return false }
        if !feeBands.isEmpty && !feeBands.contains(Self.feeBand(fee) ?? "") { return false }
        return true
    }
    var chips: [String] {
        var result = markets.sorted()
        if let management { result.append(management) }
        result += themes.sorted()
        result += industries.sorted()
        result += frequencies.sorted()
        result += assets.sorted()
        result += structures.sorted()
        result += Self.yieldOptions.filter { yieldBands.contains($0) }
        result += Self.feeOptions.filter { feeBands.contains($0) }
        return result
    }
    mutating func remove(_ chip: String) {
        if management == chip { management = nil }
        markets.remove(chip); themes.remove(chip); industries.remove(chip); frequencies.remove(chip); assets.remove(chip)
        structures.remove(chip); yieldBands.remove(chip); feeBands.remove(chip)
    }
}
enum FilterGroup: CaseIterable {
    case market, management, theme, industry, frequency, asset, structure, yield, fee
    var title: String {
        switch self {
        case .market: return "交易市場"
        case .management: return "管理方式"
        case .theme: return "投資策略"
        case .industry: return "產業類別"
        case .frequency: return "配息頻率"
        case .asset: return "資產類別"
        case .structure: return "商品結構"
        case .yield: return "近一年殖利率"
        case .fee: return "年度總費用率"
        }
    }
    /// 怪獸會員's criteria.
    var memberOnly: Bool { self == .yield || self == .fee }
    /// Where a member criterion's figures come from.
    var note: String? {
        switch self {
        case .yield: return DexSnapshot.bundled.map { "內建官方資料，至 \($0.asOf)" }
        case .fee: return "投信投顧公會公布的年度實際比率"
        case .market, .management, .theme, .industry, .frequency, .asset, .structure: return nil
        }
    }
    var options: [String] {
        switch self {
        case .market: return ["上市", "上櫃"]
        case .management: return ["主動型", "被動型"]
        case .theme: return ["市值型", "高股息", "產業主題"]
        case .industry: return ["科技", "金融", "傳產", "跨產業"]
        case .frequency: return ["月配", "雙月配", "季配", "半年配", "年配", "不配息"]
        case .asset: return ["股票", "債券", "商品"]
        case .structure: return ["一般型", "槓桿型", "反向型"]
        case .yield: return FundFilter.yieldOptions
        case .fee: return FundFilter.feeOptions
        }
    }
    func isOn(_ filter: FundFilter, _ option: String) -> Bool {
        switch self {
        case .market: return filter.markets.contains(option)
        case .management: return filter.management == option
        case .theme: return filter.themes.contains(option)
        case .industry: return filter.industries.contains(option)
        case .frequency: return filter.frequencies.contains(option)
        case .asset: return filter.assets.contains(option)
        case .structure: return filter.structures.contains(option)
        case .yield: return filter.yieldBands.contains(option)
        case .fee: return filter.feeBands.contains(option)
        }
    }
    func isEmpty(_ filter: FundFilter) -> Bool { options.allSatisfy { !isOn(filter, $0) } }
    func toggle(_ filter: inout FundFilter, _ option: String?) {
        guard let option else { clear(&filter); return }
        func flip(_ set: inout Set<String>) { if set.contains(option) { set.remove(option) } else { set.insert(option) } }
        switch self {
        case .market: flip(&filter.markets)
        case .management: filter.management = filter.management == option ? nil : option
        case .theme: flip(&filter.themes)
        case .industry: flip(&filter.industries)
        case .frequency: flip(&filter.frequencies)
        case .asset: flip(&filter.assets)
        case .structure: flip(&filter.structures)
        case .yield: flip(&filter.yieldBands)
        case .fee: flip(&filter.feeBands)
        }
    }
    func clear(_ filter: inout FundFilter) {
        switch self {
        case .market: filter.markets = []
        case .management: filter.management = nil
        case .theme: filter.themes = []
        case .industry: filter.industries = []
        case .frequency: filter.frequencies = []
        case .asset: filter.assets = []
        case .structure: filter.structures = []
        case .yield: filter.yieldBands = []
        case .fee: filter.feeBands = []
        }
    }
}

/// A sheet's top line in the skin's fonts: the title, with a text button on either side (取消, 儲存, 關閉). Sheets
/// draw this instead of the system navigation bar.
struct SkinSheetHeader: View {
    private let title: String
    private let leading: String?
    private let leadingAction: () -> Void
    private let trailing: String?
    private let trailingAction: () -> Void

    init(_ title: String, leading: String? = nil, leadingAction: @escaping () -> Void = {},
         trailing: String? = nil, trailingAction: @escaping () -> Void = {}) {
        self.title = title; self.leading = leading; self.leadingAction = leadingAction
        self.trailing = trailing; self.trailingAction = trailingAction
    }

    var body: some View {
        HStack(spacing: 8) {
            side(leading, action: leadingAction).frame(minWidth: 64, alignment: .leading)
            Spacer(minLength: 4)
            Text(title).skinFont(.title(17)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.7)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 4)
            side(trailing, action: trailingAction).frame(minWidth: 64, alignment: .trailing)
        }
        .padding(.horizontal, 16).padding(.top, 12).padding(.bottom, 6)
    }

    @ViewBuilder private func side(_ text: String?, action: @escaping () -> Void) -> some View {
        if let text {
            Button(text, action: action)
                .buttonStyle(.plain)
                .skinFont(.mono(13)).skinForeground(\.ink)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
        } else {
            Color.clear.frame(width: 1, height: 44).accessibilityHidden(true)
        }
    }
}

/// 找 ETF (spec 5.4): title with the skin's magnifier, then 找 ETF (the search box, series chips 全部、市值型、高股息、
/// 債券、主題 and the list: code in the big numeral font, name, price and the day's move as ▲/▼ with a percentage, and
/// the 自選 star) or 反查股票 (怪獸會員: which ETFs hold a stock).
struct DiscoverView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    @ObservedObject private var connectivity = Connectivity.shared
    @State private var query = ""
    /// 0 找 ETF, 1 反查股票.
    @State private var mode = 0
    /// The series chip; nil is 全部.
    @State private var series: DexSeries?
    /// 更多條件: the full filter sheet, on top of the series.
    @State private var filter = FundFilter()
    @State private var showFilter = false
    /// 「看看怪獸會員」 was tapped on the filter sheet: 會員 opens once the sheet has gone.
    @State private var memberAfterFilter = false
    @FocusState private var searchFocused: Bool
    private var funds: [Fund] {
        let text = query.trimmingCharacters(in: .whitespaces)
        return store.funds.filter { fund in
            (series == nil || DexSeries.of(fund) == series)
                && filter.matches(fund, frequency: store.official.frequency(fund.id))
                && (text.isEmpty || fund.id.localizedCaseInsensitiveContains(text) || fund.name.localizedCaseInsensitiveContains(text))
        }
    }
    var body: some View {
        Page {
            header.enterStagger(0)
            SkinSegmented(["找 ETF", "反查股票"], selection: $mode, look: .tabs, identifier: "discover-mode")
            if mode == 1 {
                StockLookupContent()
            } else {
                finder
            }
        }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar {
            if mode == 0 {
                ToolbarItemGroup(placement: .keyboard) { Spacer(); Button("完成搜尋") { searchFocused = false } }
            }
        }
        .sheet(isPresented: $showFilter, onDismiss: openMemberAfterFilter) {
            FilterSheet(filter: $filter, series: series, openMember: { memberAfterFilter = true; showFilter = false })
                .silencesScrollTop()
        }
        .onAppear(perform: applyRequest)
        .onChange(of: store.discoverRequest) { _, _ in applyRequest() }
    }
    @ViewBuilder private var finder: some View {
        let items = funds
        SkinSearchField(text: $query, prompt: "輸入代號或名稱", focus: $searchFocused, identifier: "fund-search")
            .onSubmit { searchFocused = false }
            .enterStagger(1)
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                SkinChip("全部", selected: series == nil) { series = nil }
                ForEach(DexSeries.allCases, id: \.self) { item in
                    SkinChip(item.rawValue, selected: series == item) { series = series == item ? nil : item }
                }
            }
        }
        .enterStagger(2)
        countRow(items.count).enterStagger(3)
        if store.catalogRefreshing { LoadingFloat(art: .find) }
        else if store.catalogFailed || connectivity.offline {
            // The list below is still the last one that came through (spec 9 讀取失敗).
            LoadFailed(message: connectivity.offline ? "目前沒有網路，先顯示上次取得的 ETF 名單。" : "ETF 名單這次沒有更新成功，先顯示上次的名單。",
                       retry: { Task { await store.refreshCatalog() } },
                       lastUpdated: LoadFailed.stamp(store.catalog?.fetchedAt, day: store.catalog?.fetchedDay))
        }
        list(items)
        footer
    }
    private func applyRequest() {
        guard let request = store.discoverRequest else { return }
        store.discoverRequest = nil
        if request.search {
            // A search from the home page starts clean, so an earlier ETF filter cannot hide its results.
            filter = FundFilter(); series = nil; query = ""; mode = 0
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { searchFocused = true }
        }
    }
    private func openMemberAfterFilter() {
        guard memberAfterFilter else { return }
        memberAfterFilter = false
        navigation.push(.member)
    }
    private var header: some View {
        HStack(alignment: .top, spacing: 8) {
            VStack(alignment: .leading, spacing: 6) {
                Text("FIND×ETF").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                Text("找 ETF").skinFont(.title(34)).skinForeground(\.ink)
                Text("台灣上市・上櫃 ETF").skinFont(.body(12)).skinForeground(\.sub)
                DexBookLink()
            }
            Spacer(minLength: 8)
            // The skin's decoration stays inside the magnifier's own square, away from the title and the search box.
            SkinImage(.find).frame(width: 104, height: 104)
                .background(SkinDecor(page: .other))
                .accessibilityHidden(true)
        }
    }
    private func countRow(_ count: Int) -> some View {
        HStack(spacing: 12) {
            Text("\(series?.rawValue ?? "全部") · \(count) 檔").skinFont(.mono(11)).skinForeground(\.sub)
            Spacer(minLength: 8)
            if !filter.isEmpty {
                Button("清除條件") { filter = FundFilter() }.buttonStyle(.plain)
                    .skinFont(.mono(11)).skinForeground(\.sub).frame(minHeight: 44)
            }
            Button(filter.isEmpty ? "更多條件" : "更多條件（\(filter.chips.count)）") { showFilter = true }.buttonStyle(.plain)
                .skinFont(.mono(11)).foregroundStyle(skin.lightText ? skin.color(\.accent) : skin.color(\.ink)).frame(minHeight: 44)
        }
    }
    @ViewBuilder private func list(_ items: [Fund]) -> some View {
        if items.isEmpty {
            Text(query.isEmpty ? "沒有符合條件的 ETF" : "找不到「\(query)」").skinFont(.body(14)).skinForeground(\.sub)
                .frame(maxWidth: .infinity).padding(.vertical, 24)
        }
        LazyVStack(spacing: 0) {
            ForEach(items) { fund in
                HStack(spacing: 2) {
                    NavigationLink(value: fund) { FundRow(fund: fund) }.buttonStyle(.plain)
                    FavoriteStar(symbol: fund.id)
                }
                Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
            }
        }
    }
    @ViewBuilder private var footer: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("上市 \(store.funds.filter { $0.market == "TWSE" }.count) · 上櫃 \(store.funds.filter { $0.market == "TPEx" }.count) 個代號。系列依名稱與基金類型歸類；配息頻率依近一年除息次數推算。")
            if let catalog = store.catalog { Text("上市資料日 \(catalog.listedDate) · 上櫃取得日 \(catalog.fetchedDay)") }
            if let message = store.catalogMessage, !store.catalogFailed { Text(message) }
        }
        .skinFont(.body(11)).skinForeground(\.sub)
        Button(store.catalogRefreshing ? "更新中…" : "更新上市櫃名單") { Task { await store.refreshCatalog() } }
            .buttonStyle(.plain).skinFont(.mono(11)).skinForeground(\.ink).frame(minHeight: 44)
            .disabled(store.catalogRefreshing)
    }
}
/// One 找 ETF row: code (big numerals) and name, price and the day's move.
struct FundRow: View {
    @EnvironmentObject var store: PortfolioStore
    let fund: Fund
    var body: some View {
        let quote = store.quote(fund.id)
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 4) {
                Text(fund.id).skinFont(.big(22)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.6)
                Text(fund.name).skinFont(.body(12)).skinForeground(\.sub).lineLimit(1)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 4) {
                Text(quote.map { priceText($0.price) } ?? "—").skinFont(.mono(14)).skinForeground(\.ink)
                SkinChange(quote: quote, size: 11).accessibilityIdentifier("fund-change-\(fund.id)")
            }
        }
        .padding(.vertical, 10)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}
/// ☆ / ★ beside a fund: adds it to 自選 or takes it off, in place.
struct FavoriteStar: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    let symbol: String
    var body: some View {
        let on = store.data.favorites.contains(symbol)
        Button { store.favorite(symbol) } label: {
            Text(on ? "★" : "☆").skinFont(.title(20))
                .foregroundStyle(on ? skin.color(\.accent) : skin.color(\.dim))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(on ? "取消自選 \(symbol)" : "加入自選 \(symbol)")
    }
}
/// 完整分類: every filter group from the design, and 怪獸會員's two bands (a lock line for anyone else).
struct FilterSheet: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss
    @ObservedObject private var membership = MembershipStore.shared
    @Binding var filter: FundFilter
    /// The series chip chosen under the search field: 「查看 n 檔結果」 counts what the list will show, inside it.
    var series: DexSeries? = nil
    /// 「看看怪獸會員」 on a locked criterion: the caller closes the sheet and opens 會員.
    var openMember: () -> Void = {}
    static func count(_ funds: [Fund], filter: FundFilter, series: DexSeries?, frequency: (String) -> String?) -> Int {
        funds.filter { (series == nil || DexSeries.of($0) == series) && filter.matches($0, frequency: frequency($0.id)) }.count
    }
    private var groups: [FilterGroup] { FilterGroup.allCases.filter { $0 != .frequency || !store.official.freq.isEmpty } }
    var body: some View {
        let count = Self.count(store.funds, filter: filter, series: series) { store.official.frequency($0) }
        VStack(spacing: 0) {
            SkinSheetHeader("完整分類", trailing: "關閉", trailingAction: { dismiss() })
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    ForEach(groups, id: \.self) { group in section(group) }
                    Text("交易市場、資產類別依官方名單的基金類型；產業與商品結構依名稱歸類；配息頻率依近一年除息次數推算，需累積滿一年的官方公告（上櫃 ETF 不提供），在那之前不列入篩選。近一年殖利率與年度總費用率取自內建的官方資料，沒有數字的 ETF 選了這兩項就不列出。")
                        .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, 16).padding(.vertical, 12)
            }
            actions(count)
        }
        .background { skin.color(\.page).ignoresSafeArea() }
        .presentationDetents([.large])
    }
    private func section(_ group: FilterGroup) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 8) {
                SectionHeading(title: group.title, subtitle: group.note)
                if group.memberOnly { MemberCrown().frame(width: 22, height: 22) }
            }
            if group.memberOnly && !membership.has(.valueAnalysis) {
                locked(group)
            } else {
                FlowChips {
                    SkinChip("全部", selected: group.isEmpty(filter)) { group.clear(&filter) }
                    ForEach(group.options, id: \.self) { option in
                        SkinChip(option, selected: group.isOn(filter, option)) { group.toggle(&filter, option) }
                    }
                }
            }
        }
    }
    private func locked(_ group: FilterGroup) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("怪獸會員可以依\(group.title)篩選。").skinFont(.body(12)).skinForeground(\.sub)
            Button("看看怪獸會員") { openMember(); dismiss() }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("篩選看看怪獸會員")))
        }
    }
    private func actions(_ count: Int) -> some View {
        HStack(spacing: 12) {
            Button("清除條件") { filter = FundFilter() }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("清除條件"), stretch: true))
            Button("查看 \(count) 檔結果") { dismiss() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("查看結果"), stretch: true))
        }
        .padding(.horizontal, 16).padding(.vertical, 10)
        .background(skin.color(\.page).ignoresSafeArea(edges: .bottom))
    }
}
/// A searchable list of the ETF list in the skin, for choosing one fund (三檔比較's slots). Codes in `excluded` (those
/// already chosen) are left out. The order is the match's and the list's own: no fund is put forward over another.
struct FundPickerSheet: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss
    let title: String
    var excluded: Set<String> = []
    let pick: (String) -> Void
    @State private var query = ""
    @FocusState private var focused: Bool

    /// Spelled out because the private focus and search state would otherwise make the memberwise init private.
    init(title: String, excluded: Set<String> = [], pick: @escaping (String) -> Void) {
        self.title = title; self.excluded = excluded; self.pick = pick
    }

    /// Every fund once, without `excluded`; for a query, codes that start with it, then codes that contain it, then
    /// names that contain it.
    static func matches(_ query: String, in funds: [Fund], excluded: Set<String> = []) -> [Fund] {
        var seen = Set<String>()
        let unique = funds.filter { !excluded.contains($0.id) && seen.insert($0.id).inserted }
        let typed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !typed.isEmpty else { return unique }
        let code = typed.uppercased()
        let starts = unique.filter { $0.id.hasPrefix(code) }
        let inCode = unique.filter { !$0.id.hasPrefix(code) && $0.id.contains(code) }
        let inName = unique.filter { !$0.id.contains(code) && $0.name.localizedCaseInsensitiveContains(typed) }
        return starts + inCode + inName
    }

    var body: some View {
        let found = Self.matches(query, in: store.funds, excluded: excluded)
        VStack(spacing: 0) {
            SkinSheetHeader(title, trailing: "取消", trailingAction: { dismiss() })
            SkinSearchField(text: $query, prompt: "輸入代號或名稱", focus: $focused, identifier: "fund-picker-search")
                .onSubmit { focused = false }
                .padding(.horizontal, 16).padding(.bottom, 8)
            ScrollView {
                LazyVStack(spacing: 0) {
                    if found.isEmpty {
                        Text("找不到「\(query)」").skinFont(.body(14)).skinForeground(\.sub).padding(.vertical, 24)
                    }
                    ForEach(found) { fund in
                        Button { pick(fund.id); dismiss() } label: { FundRow(fund: fund) }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("fund-picker-\(fund.id)")
                        Rectangle().fill(skin.color(\.line)).frame(height: 1).accessibilityHidden(true)
                    }
                }
                .padding(.horizontal, 16)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .background { skin.color(\.page).ignoresSafeArea() }
        .presentationDetents([.large])
    }
}
/// Wrapping row of chips.
struct FlowChips<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View { FlowLayout(spacing: 8) { content } }
}
struct FlowLayout: Layout {
    var spacing: CGFloat = 8
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 320
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x + size.width > width, x > 0 { x = 0; y += row + spacing; row = 0 }
            x += size.width + spacing; row = max(row, size.height)
        }
        return CGSize(width: width, height: y + row)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, row: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x + size.width > bounds.maxX, x > bounds.minX { x = bounds.minX; y += row + spacing; row = 0 }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing; row = max(row, size.height)
        }
    }
}

/// 我的自選: the starred funds by market, each opening its 詳情; 編輯 picks up to three for 三檔比較.
struct WatchlistView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.lobbyNavigation) private var navigation
    @State private var tab = 0
    @State private var editing = false
    @State private var selection: [String] = []
    @State private var compare = false
    var body: some View {
        let favorites = store.data.favorites.sorted().map { store.dexFund($0) }
        let groups = [favorites, favorites.filter { $0.market == "TWSE" }, favorites.filter { $0.market == "TPEx" }]
        let chosen = selection.isEmpty ? Array(favorites.prefix(3).map(\.id)) : selection
        Page {
            if favorites.isEmpty {
                empty
            } else {
                SegmentBar(items: ["全部 (\(groups[0].count))", "台灣上市 (\(groups[1].count))", "台灣上櫃 (\(groups[2].count))"], selection: $tab, pill: true, filled: true)
                list(groups[min(max(tab, 0), 2)], chosen: chosen)
                if editing { Text("點選要比較的 ETF，最多 3 檔。").skinFont(.body(12)).skinForeground(\.sub) }
                Button("比較所選標的 (\(min(chosen.count, 3)))") { compareChosen(chosen) }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("比較所選標的"), stretch: true))
                    .disabled(chosen.count < 2)
            }
        }
        .navigationTitle("我的自選").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if !favorites.isEmpty {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(editing ? "完成" : "編輯") {
                        if !editing && selection.isEmpty { selection = Array(favorites.prefix(3).map(\.id)) }
                        editing.toggle()
                    }
                }
            }
        }
        .navigationDestination(isPresented: $compare) { ComparisonView().gameBarSpace().silencesScrollTop() }
    }
    private var empty: some View {
        SkinCard {
            VStack(spacing: 12) {
                SkinImage(.find).frame(width: 80, height: 80).accessibilityHidden(true)
                Text("還沒有自選").skinFont(.title(18)).skinForeground(\.ink)
                Text("在找 ETF 的清單或詳情頁點 ☆，就能把 ETF 加入自選。").skinFont(.body(13)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                Button("去找 ETF") { navigation.open(.find) }
                    .buttonStyle(SkinButtonStyle(primary: true, horizontal: 24, seed: SkinSeed.of("去找 ETF")))
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 8)
        }
    }
    private func list(_ funds: [Fund], chosen: [String]) -> some View {
        SkinCard {
            VStack(spacing: 0) {
                if funds.isEmpty {
                    Text("這一區還沒有自選的 ETF。").skinFont(.body(13)).skinForeground(\.sub)
                        .frame(maxWidth: .infinity).padding(.vertical, 16)
                }
                ForEach(Array(funds.enumerated()), id: \.element.id) { index, fund in
                    if index > 0 { SkinDivider(seed: SkinSeed.of(fund.id)) }
                    row(fund, picked: chosen.contains(fund.id), chosen: chosen)
                }
            }
        }
    }
    private func row(_ fund: Fund, picked: Bool, chosen: [String]) -> some View {
        let quote = store.quote(fund.id)
        return HStack(spacing: 6) {
            if editing {
                Button { toggle(fund.id, chosen: chosen) } label: { SkinCheck(done: picked, size: 22).frame(width: 44, height: 44) }
                    .buttonStyle(.plain)
                    .accessibilityLabel(picked ? "取消選取 \(fund.id)" : "選取 \(fund.id)")
            }
            SymbolLink(symbol: fund.id) {
                HStack(spacing: 8) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(fund.id).skinFont(.big(20)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.6)
                        Text(fund.name).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
                    }
                    Spacer(minLength: 4)
                    VStack(alignment: .trailing, spacing: 2) {
                        Text(quote.map { priceText($0.price) } ?? "—").skinFont(.mono(14)).skinForeground(\.ink)
                        SkinChange(quote: quote, size: 11).accessibilityIdentifier("watch-change-\(fund.id)")
                    }
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            FavoriteStar(symbol: fund.id)
        }
        .padding(.vertical, 6)
    }
    private func compareChosen(_ chosen: [String]) {
        var next = store.data; next.comparison = Array(chosen.prefix(3))
        do { try store.commit(next); editing = false; compare = true } catch { store.message = error.localizedDescription }
    }
    private func toggle(_ code: String, chosen: [String]) {
        var next = chosen
        if let i = next.firstIndex(of: code) { next.remove(at: i) } else if next.count < 3 { next.append(code) } else { store.message = "最多比較 3 檔。"; return }
        selection = next
    }
}

/// ETF 詳情 (spec 5.5): the big code, name, series tag, price and move; tabs 走勢／持股／配息／價值／資訊; the skin's
/// trend line with 1月／3月／1年／5年／全部 and six facts; 「加入怪獸」 and 「用 0050 試算定期定額」. The first visit
/// collects the fund's dex card (spec 6.4) and plays the card reveal once.
struct FundDetail: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.lobbyNavigation) private var navigation
    @ObservedObject private var connectivity = Connectivity.shared
    let fund: Fund
    /// The card reveal for this fund's first visit; presentation only (the card and its experience are already saved).
    @State private var reveal: DexRevealItem?
    @State private var section: Int
    private static let tabs = ["走勢", "持股", "配息", "價值", "資訊"]
    /// The 價值 tab, which 價值分析 (會員's tool list) opens the page on.
    static let valueTab = 3
    private var quote: Quote? { store.quote(fund.id) }
    /// `section` picks the tab the page opens on (0 走勢, `valueTab` 價值).
    init(fund: Fund, section: Int = 0) {
        self.fund = fund
        _section = State(initialValue: section)
    }
    var body: some View {
        Page {
            if store.quoteFailure != nil || connectivity.offline {
                // The price below is still the last one that came through (spec 9 讀取失敗).
                LoadFailed(message: connectivity.offline ? "目前沒有網路，先顯示上次的報價。" : "報價這次沒有更新成功：\(store.quoteFailure ?? "")",
                           retry: { Task { await store.refresh(symbols: [fund.id], inline: true) } },
                           lastUpdated: LoadFailed.stamp(quote?.fetchedAt, day: quote?.date))
            }
            header
            // Five tabs in one row: at the largest text sizes their names wrap inside the chips rather than run off.
            HStack(spacing: 6) {
                ForEach(Self.tabs.indices, id: \.self) { i in SkinChip(Self.tabs[i], selected: section == i) { section = i } }
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility2)
            switch section {
            case 1: FundHoldingsContent(fund: fund)
            case 2: FundDividends(fund: fund)
            case Self.valueTab: FundValueSection(fund: fund)
            case 4: FundInfo(fund: fund)
            default: FundTrend(fund: fund)
            }
        }
        .safeAreaInset(edge: .bottom) { actions }
        .task { await store.refreshDaily() }
        .onAppear {
            store.quoteFailure = nil
            store.liveFocus = fund.id; store.live.syncSoon()
            // A later appear (after the cover or the card screen) finds the card already collected: no second reveal,
            // unless the card has since been lit or turned foil (`dexRevealOnOpen`), as on coming back from 加入怪獸.
            showDexReveal()
        }
        .fullScreenCover(item: $reveal) { item in
            DexRevealView(item: item, onAccept: { setReveal(nil) })
                .environmentObject(store)
                .environment(\.skin, skin)
                .preferredColorScheme(SkinStore.shared.colorScheme)
        }
        .onDisappear { if store.liveFocus == fund.id { store.liveFocus = nil; store.live.syncSoon() } }
        .navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                LiveQuoteButton(symbol: fund.id, market: fund.market)
                favoriteButton
                ShareLink(item: "\(fund.id) \(fund.name)｜存股獸") { Image(systemName: "square.and.arrow.up") }.accessibilityLabel("分享")
            }
        }
    }
    private var favoriteButton: some View {
        let on = store.data.favorites.contains(fund.id)
        return Button { store.favorite(fund.id) } label: { Text(on ? "★ 自選" : "☆ 自選").skinFont(.mono(12)).skinForeground(\.sub) }
            .accessibilityLabel(on ? "取消自選" : "加入自選")
    }
    private var header: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("ETF×\(fund.id)").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                    Text(fund.id).skinFont(.big(84)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.5)
                        .accessibilityIdentifier("detail-code")
                }
                Spacer(minLength: 8)
                NavigationLink(value: AppRoute.dexCard(fund.id)) { Text("圖鑑卡") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("圖鑑卡")))
            }
            HStack(spacing: 10) {
                Text(fund.name).skinFont(.title(18)).skinForeground(\.ink).lineLimit(2)
                SkinTag(DexSeries.of(fund).rawValue)
            }
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text(quote.map { priceText($0.price) } ?? "—").skinFont(.mono(24)).skinForeground(\.ink)
                SkinChange(quote: quote, size: 12, withAmount: true)
            }
            HStack {
                Text(updatedText).skinFont(.mono(10)).skinForeground(\.sub)
                Spacer(minLength: 8)
                // 怪獸會員's 到價提醒 with this code filled in; anyone else lands on its lock.
                NavigationLink(value: AppRoute.priceAlert(fund.id)) {
                    Text("設到價提醒").skinFont(.mono(11)).skinForeground(\.ink).frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain).padding(.trailing, 8)
                .accessibilityIdentifier("detail-price-alert")
                Button(store.refreshing ? "更新中…" : "更新報價") { Task { await store.refresh(symbols: [fund.id], inline: true) } }
                    .buttonStyle(.plain).skinFont(.mono(11)).skinForeground(\.ink).frame(minHeight: 44).disabled(store.refreshing)
            }
        }
    }
    private var updatedText: String {
        guard let quote else { return "尚無報價・按「更新報價」取得" }
        if quote.isDailyClose { return "\(quote.date.replacingOccurrences(of: "-", with: "/")) 收盤價" }
        return "報價日期 \(quote.date) · 取得於 \(quote.fetchedAt.formatted(date: .abbreviated, time: .shortened))"
    }
    /// The main button and the DCA link, kept above the game bar.
    private var actions: some View {
        VStack(spacing: 0) {
            NavigationLink(value: AppRoute.holdingForm(id: nil, symbol: fund.id)) { Text("加入怪獸") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("加入怪獸")))
            NavigationLink(value: AppRoute.comboAdding(fund.id)) {
                Text("→ 用 \(fund.id) 試算定期定額 ←").skinFont(.mono(11)).skinForeground(\.sub)
                    .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("用 \(fund.id) 試算定期定額")
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 8)
        .background(skin.color(\.page).ignoresSafeArea(edges: .bottom))
    }
    /// Plays the card's reveal when there is one to play (`PortfolioStore.dexRevealOnOpen`); the demo screenshots skip it.
    private func showDexReveal() {
        guard reveal == nil, let item = store.dexRevealOnOpen(fund.id), !DemoArguments.quietToasts else { return }
        setReveal(item)
    }
    /// Presents or dismisses the reveal; with Reduce Motion the cover appears and goes without animation.
    private func setReveal(_ item: DexRevealItem?) {
        var transaction = Transaction()
        transaction.disablesAnimations = reduceMotion
        withTransaction(transaction) { reveal = item }
    }
}

/// 走勢: the line over the chosen range, the six facts, then 歷史績效. With no history saved and no 富果 key, a year
/// of the exchanges' adjusted closes is read once by itself (`PriceHistoryLoader`) and kept for this run only, so the
/// line is there without a key and without filling the records.
private struct FundTrend: View {
    @EnvironmentObject var store: PortfolioStore
    @StateObject private var loader = PriceHistoryLoader()
    let fund: Fund
    @State private var range = ChartRange.year
    /// Funds read by themselves on this run, so one whose data is not found is not asked again on every visit.
    @MainActor private static var tried: Set<String> = []

    var body: some View {
        let current = store.data.histories?[fund.id] ?? loader.history ?? PriceHistoryLoader.cached(fund.id)
        let visible = TrendMath.slice(current.map(TrendMath.points) ?? [], range)
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 4) {
                ForEach([ChartRange.month, .quarter, .year, .fiveYears, .all]) { option in
                    SkinChip(option.rawValue, selected: range == option) { range = option }
                }
            }
            if let current, visible.count >= 2 {
                SkinTrendLine(points: visible, height: 150)
                Text("\(current.source)・資料至 \(current.points.last?.date ?? "")").skinFont(.mono(10)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                placeholder
            }
            FundFacts(fund: fund)
            HistoryContent(symbol: fund.id, fund: fund, loader: loader)
        }
        .task(id: fund.id) { autoload() }
        .onDisappear {
            // Left part-way (another tab, another page): the months already read stay cached, so the next visit
            // finishes the year instead of giving up on it.
            if loader.running { Self.tried.remove(fund.id) }
            loader.cancel()
        }
    }

    @ViewBuilder private var placeholder: some View {
        VStack(spacing: 8) {
            Text("尚無歷史資料").skinFont(.title(15)).skinForeground(\.ink)
            if loader.running {
                SkinBar(value: loader.progress, height: 8, label: "下載進度").frame(maxWidth: 220)
                Text("正在讀取證交所／櫃買中心近一年的日收盤…").skinFont(.body(12)).skinForeground(\.sub)
            } else {
                Text(OfficialHistoryClient.shared.usesFugle
                     ? "按下面的「更新歷史績效」，用你的富果金鑰取得還原日收盤價。"
                     : "按下面的「更新歷史績效」，用證交所／櫃買中心的日收盤與除權息資料還原後再畫，不用試算資料代替。")
                    .skinFont(.body(12)).skinForeground(\.sub)
            }
        }
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity, minHeight: 120)
    }

    /// A year without a key: twelve paced requests the first time, from the phone's cache afterwards. With a key the
    /// person asks (「更新歷史績效」), so a browse never spends their 富果 quota.
    private func autoload() {
        guard OfficialPriceHistory.automatic, !OfficialHistoryClient.shared.usesFugle, DataChecks.code(fund.id),
              store.data.histories?[fund.id] == nil, PriceHistoryLoader.cached(fund.id) == nil,
              !loader.running, !Self.tried.contains(fund.id) else { return }
        Self.tried.insert(fund.id)
        loader.start(symbol: fund.id, fund: fund, years: 1, save: false, store: store)
    }
}

/// Where a fund's 基金規模 comes from: the bundled 圖鑑 facts (證交所's figure for a listed ETF, 櫃買中心's monthly
/// report for an OTC one).
enum FundSize {
    /// 億元.
    static func of(_ code: String) -> Double? { DexSnapshot.bundled?.funds[code]?.aum }
    static func source(_ fund: Fund) -> String? {
        guard let snapshot = DexSnapshot.bundled else { return nil }
        if fund.market == "TPEx" {
            let month = snapshot.sizeMonth
            let label = month.count == 6 ? "\(month.prefix(4))/\(month.suffix(2))" : month
            return "櫃買中心 \(label) 月報"
        }
        return "證交所 \(snapshot.asOf)"
    }
}

/// 走勢's six facts: 內扣費用、近一年殖利率、配息頻率、成分股、基金規模、年化波動; "—" when a fact is not known, and
/// a line saying where each comes from.
private struct FundFacts: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    let fund: Fund
    var body: some View {
        let items = facts
        VStack(alignment: .leading, spacing: 6) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 24, alignment: .leading), GridItem(.flexible(), alignment: .leading)], spacing: 0) {
                ForEach(items.indices, id: \.self) { i in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(items[i].0).skinFont(.mono(16)).skinForeground(\.ink)
                        Text(items[i].1).skinFont(.body(11)).skinForeground(\.sub)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, 10)
                    .overlay(alignment: .top) { Rectangle().fill(skin.color(\.line)).frame(height: 1) }
                    .accessibilityElement(children: .combine)
                }
            }
            Text(footnote).skinFont(.body(10)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
    }
    private var facts: [(String, String)] {
        let fee = AnnualFeeCatalog.bundled?.records[fund.id]
        let dex = DexSnapshot.bundled?.funds[fund.id]
        // Each figure typed on its own line, so the literal below is plain strings for the type checker.
        let feeText: String = fee.map { "\(decimal($0.total))%" } ?? "—"
        // This phone's own figure when it has the dividends and a quote, else the bundled 圖鑑 snapshot's.
        let yieldValue: Double? = store.trailingYield(fund.id) ?? dex?.yield
        let yieldText: String = yieldValue.map { "\(decimal($0))%" } ?? "—"
        let frequencyText: String = store.official.frequency(fund.id) ?? "—"
        let componentsText: String = store.data.components?[fund.id].map { "\($0.components.count) 檔" } ?? "—"
        let sizeText: String = dex?.aum.map(DexText.size) ?? "—"
        let volatilityText: String = dex?.volatility.map { "\(decimal($0))%" } ?? "—"
        return [
            (feeText, "內扣費用 / 年"),
            (yieldText, "近一年殖利率"),
            (frequencyText, "配息頻率"),
            (componentsText, "成分股"),
            (sizeText, "基金規模"),
            (volatilityText, "年化波動"),
        ]
    }
    private var footnote: String {
        var parts: [String] = []
        if let fee = AnnualFeeCatalog.bundled?.records[fund.id] { parts.append("內扣費用：\(String(fee.year)) 年實際比率。") }
        if let snapshot = DexSnapshot.bundled {
            if let source = FundSize.source(fund), FundSize.of(fund.id) != nil { parts.append("基金規模：\(source)。") }
            parts.append("年化波動：至 \(snapshot.asOf) 一年的日報酬（含配息）。")
            if store.trailingYield(fund.id) == nil { parts.append("殖利率：至 \(snapshot.asOf) 一年的配息 ÷ 當日收盤。") }
        }
        if store.trailingYield(fund.id) != nil { parts.append("殖利率：近一年官方配息 ÷ 最新報價。") }
        return parts.joined()
    }
}

/// A label and its value on a skinned card, for the fund pages' fact lists.
struct DetailRow: Identifiable {
    let title: String
    let value: String
    var note: String?
    var id: String { title }
    init(_ title: String, _ value: String, note: String? = nil) { self.title = title; self.value = value; self.note = note }
}
/// `DetailRow`s with the skin's divider between them; titles must differ.
struct DetailRows: View {
    let rows: [DetailRow]
    var body: some View {
        ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
            if index > 0 { SkinDivider(seed: UInt64(index)) }
            SkinFormRow(row.title, subtitle: row.note) {
                Text(row.value).skinFont(.body(14)).skinForeground(\.ink).multilineTextAlignment(.trailing)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// 持股 tab: the holdings (fetched by themselves where the fund company publishes them), then the fund's facts.
struct FundHoldingsContent: View {
    @EnvironmentObject var store: PortfolioStore
    let fund: Fund
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            ComponentsContent(symbol: fund.id)
            SkinSection("基金資訊", footer: "基金公司依基金名稱判斷；費用為公布的年度實際比率；基金規模為證交所、櫃買中心公布的數字。追蹤指數與保管銀行暫不顯示。") {
                DetailRows(rows: rows)
            }
        }
    }
    private var rows: [DetailRow] {
        var rows: [DetailRow] = []
        if let issuer = fund.issuer { rows.append(DetailRow("基金公司", issuer)) }
        if let full = fund.fullName { rows.append(DetailRow("基金全名", full)) }
        if let type = fund.fundType { rows.append(DetailRow("基金類型", type)) }
        if let size = FundSize.of(fund.id) { rows.append(DetailRow("基金規模", DexText.size(size), note: FundSize.source(fund))) }
        if let fee = AnnualFeeCatalog.bundled?.records[fund.id] {
            rows.append(DetailRow("經理費", "\(decimal(fee.management))%", note: "\(String(fee.year)) 年實際"))
            rows.append(DetailRow("年度總費用率", "\(decimal(fee.total))%"))
        }
        if let frequency = store.official.frequency(fund.id) { rows.append(DetailRow("配息頻率", frequency)) }
        if let listing = fund.listingDate { rows.append(DetailRow("掛牌日期", listing)) }
        if rows.isEmpty { rows.append(DetailRow("代號", fund.id)) }
        return rows
    }
}

/// 配息 tab: 近 12 個月配息率 with how often it pays, the ex-dates with 填息 (from a year of the exchanges' own closes
/// and results, read by themselves and kept for this run), and the person's own records of this fund.
struct FundDividends: View {
    @EnvironmentObject var store: PortfolioStore
    /// For 「白話解讀」 (會員＋AI), listed only when it leads to the tool or to a plan on sale.
    @ObservedObject private var membership = MembershipStore.shared
    @StateObject private var record = DividendRecordLoader()
    /// The phone's list of recent splits: amounts paid before one are per old unit (`rate`).
    @ObservedObject private var splits = RecentSplits.shared
    let fund: Fund
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        let items = store.data.dividends.filter { $0.symbol == fund.id }.sorted { $0.date > $1.date }
        VStack(alignment: .leading, spacing: 14) {
            summary(items)
            payout
            table
            NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: fund.id, officialEx: nil)) { Text("記錄這檔配息") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("記錄這檔配息"), stretch: true))
            if membership.showsAITools && !store.official.list(fund.id).isEmpty {
                // The exchanges' notices listed above, explained in plain words (配息白話解讀).
                NavigationLink(value: AppRoute.dividendExplain(fund.id)) { Text("白話解讀") }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("白話解讀"), stretch: true))
                    .accessibilityIdentifier("fund-dividend-explain")
            }
            VStack(spacing: 10) {
                ForEach(items) { item in
                    NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendAccentRow(item: item, hidden: hidden) }.buttonStyle(.plain)
                }
            }
        }
        .task(id: fund.id) {
            record.show(symbol: fund.id, years: 1)
            await record.refreshEstimate(symbol: fund.id, fund: fund, years: 1)
            if OfficialPriceHistory.automatic, DataChecks.code(fund.id) { record.start(symbol: fund.id, fund: fund, years: 1) }
        }
        .onDisappear { record.cancel() }
    }

    private func summary(_ items: [Dividend]) -> some View {
        let paid = items.filter { $0.status == .paid }.reduce(0.0) { $0 + $1.amount }
        return SkinSection {
            SkinFormRow("官方配息頻率") {
                Text(store.official.frequency(fund.id) ?? (store.official.coversYear ? "未收錄" : "累積中")).skinFont(.title(16)).skinForeground(\.ink)
            }
            SkinDivider(seed: 3)
            SkinFormRow("你記錄的已入帳") { Text(shown(money(paid), hidden: hidden)).skinFont(.mono(15)).skinForeground(\.ink) }
        }
    }

    // MARK: 近 12 個月配息率

    /// Cash per unit by ex-date: the notices with an amount, then the results (which win on the same day).
    private var events: [DividendEvent] {
        let notices = store.official.list(fund.id).compactMap { notice in
            notice.amount.map { DividendEvent(symbol: fund.id, exDate: notice.ex, cash: $0) }
        }
        return notices + (record.record?.dividends ?? [])
    }
    /// The latest TWD quote, else the record's last close.
    private var price: (value: Double, day: String)? {
        if let quote = store.quote(fund.id), quote.isTWD, quote.price > 0 { return (quote.price, quote.date) }
        if let bar = record.record?.bars.max(by: { $0.date < $1.date }), bar.close > 0 { return (bar.close, bar.date) }
        return nil
    }
    private var listed: String? { fund.listingDate.flatMap { DataChecks.date($0) }.map { DataChecks.day($0) } }
    private var rate: PayoutRate? {
        guard let price, record.record != nil || store.official.coversYear else { return nil }
        return DividendMetrics.payoutRate(events, price: price.value, priceDate: price.day, today: DataChecks.day(), listed: listed,
                                          splits: (record.record?.splits ?? []) + splits.events)
    }
    private var young: Bool {
        guard let listed, let start = DividendMetrics.yearBefore(DataChecks.day()) else { return false }
        return listed > start
    }

    private var payout: some View {
        let current = rate
        return SkinSection("近 12 個月配息率", footer: payoutNote(current)) {
            VStack(alignment: .leading, spacing: 8) { payoutBody(current) }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 8)
        }
    }
    @ViewBuilder private func payoutBody(_ current: PayoutRate?) -> some View {
        if let current {
            Text("\(decimal(current.rate))%").skinFont(.big(32)).skinForeground(\.ink)
            Text(frequencyLine(current)).skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
        } else if record.running {
            SkinBar(value: record.progress, height: 8, label: "下載進度")
            Text("讀取證交所／櫃買中心近一年的除權息與收盤資料…").skinFont(.body(12)).skinForeground(\.sub)
            if let wait = OfficialPriceHistory.waitText(record.estimate) { Text(wait).skinFont(.body(11)).skinForeground(\.sub) }
        } else if young {
            Text("上市未滿一年，還沒有完整一年的配息，先不算。").skinFont(.body(13)).skinForeground(\.sub)
        } else if record.record != nil || store.official.coversYear {
            Text(price == nil ? "還沒有價格，暫時算不出配息率。" : "近 12 個月沒有配息。").skinFont(.body(13)).skinForeground(\.sub)
        } else {
            if let error = record.error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
            Text("要用近一年的官方除權息資料計算。").skinFont(.body(13)).skinForeground(\.sub)
            if let wait = OfficialPriceHistory.waitText(record.estimate) { Text(wait).skinFont(.body(11)).skinForeground(\.sub) }
            Button("讀取近一年配息") { record.start(symbol: fund.id, fund: fund, years: 1) }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("讀取近一年配息")))
        }
    }
    private func frequencyLine(_ current: PayoutRate) -> String {
        let pays = "近 12 個月每單位配 \(decimal(current.total)) 元，共 \(current.count) 次"
        guard let frequency = DividendMetrics.frequency(count: current.count) else { return pays + "。" }
        return pays + "（\(frequency)）。"
    }
    private func payoutNote(_ current: PayoutRate?) -> String? {
        guard let current else { return nil }
        return "以 \(current.priceDate) 價格 \(priceText(current.price)) 元計算；配息：證交所、櫃買中心的除權息公告與結果（\(current.from) 之後到 \(current.to)）。配息率不等於報酬率，配息可能來自收益或本金。"
    }

    // MARK: 除息紀錄

    private var table: some View {
        let lines = Array(DividendLine.merge(store.official.list(fund.id), record.record?.dividends ?? []).prefix(12))
        return SkinSection("除息紀錄", footer: "除息日與金額：證交所、櫃買中心的除權息公告與結果；交易所資料多半沒有發放日，請以投信公告為準。填息：從除息日起算第幾個交易日，收盤回到除息前一天的收盤價（含）以上；只看近一年的日收盤。") {
            if lines.isEmpty {
                Text(store.official.coversYear ? "近一年沒有這檔的除息資料。" : "目前沒有這檔的除息公告；官方公告自 \((store.official.since ?? "").replacingOccurrences(of: "-", with: "/")) 起累積。")
                    .skinFont(.body(13)).skinForeground(\.sub).padding(.vertical, 8)
            } else {
                tableHeader
                ForEach(lines) { line in
                    SkinDivider(seed: SkinSeed.of(line.ex))
                    lineRow(line)
                }
            }
        }
    }
    private var tableHeader: some View {
        HStack(spacing: 8) {
            Text("除息日").frame(maxWidth: .infinity, alignment: .leading)
            Text("每單位").frame(width: 80, alignment: .trailing)
            Text("填息").frame(width: 76, alignment: .trailing)
        }
        .skinFont(.mono(10)).skinForeground(\.sub)
        .padding(.vertical, 6)
        .accessibilityHidden(true)
    }
    private func lineRow(_ line: DividendLine) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            VStack(alignment: .leading, spacing: 2) {
                Text(line.ex.replacingOccurrences(of: "-", with: "/")).skinFont(.mono(12)).skinForeground(\.ink)
                if !line.pay.isEmpty {
                    Text("發放 \(line.pay.replacingOccurrences(of: "-", with: "/"))").skinFont(.body(10)).skinForeground(\.sub)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Text(line.amount.map { "\(decimal($0)) 元" } ?? "待公布").skinFont(.mono(12)).skinForeground(\.ink)
                .frame(width: 80, alignment: .trailing)
            Text(fillText(line.ex)).skinFont(.mono(12)).skinForeground(\.sub)
                .frame(width: 76, alignment: .trailing)
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }
    private func fillText(_ ex: String) -> String {
        if ex > DataChecks.day() { return "未除息" }
        guard let history = record.record else { return record.running ? "…" : "—" }
        return DividendMetrics.fillGap(exDate: ex, bars: history.bars, splits: history.splits).text
    }
}

/// How `DexSeries.of` places a fund, in words: the rules in the order they are tried, and the one that placed it.
/// Only the name and the official fund type count; a series says nothing about which fund is better.
enum SeriesBasis {
    static let rules: [(series: DexSeries, text: String)] = [
        (.bond, "官方基金類型或名稱有「債」。"),
        (.highDividend, "名稱有「高股息」「高息」或「優息」。"),
        (.marketCap, "追蹤整個市場大型公司的指數，例如台灣50、中型100、MSCI台灣、S&P500、日經225、NASDAQ；名稱有正2、反1、槓桿、反向，或是成長、科技、生技、中小等切片的不算，期貨（名稱以「期」開頭）與主動式也不算。"),
        (.theme, "其餘的 ETF：產業、ESG、槓桿／反向、商品、期貨與主動式等。"),
    ]
    static func reason(_ fund: Fund) -> String {
        let series = DexSeries.of(fund)
        let rule = rules.first { $0.series == series }?.text ?? ""
        return "歸在「\(series.rawValue)」系列：\(rule)"
    }
}

/// 資訊 tab: the official facts, the fund's series and risk label, and its fees.
struct FundInfo: View {
    let fund: Fund
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            SkinSection("基本資料") { DetailRows(rows: basics) }
            series
            FeesContent(fund: fund)
        }
    }
    private var basics: [DetailRow] {
        var rows = [DetailRow("代號", fund.id), DetailRow("名稱", fund.name)]
        if let full = fund.fullName { rows.append(DetailRow("基金全名", full)) }
        if let type = fund.fundType { rows.append(DetailRow("基金類型", type)) }
        rows += [DetailRow("管理方式", fund.managementType), DetailRow("資產類別", fund.assetKind), DetailRow("商品結構", fund.structure),
                 DetailRow("投資地區", fund.region), DetailRow("市場", fund.marketName)]
        if let listing = fund.listingDate { rows.append(DetailRow("掛牌日期", listing)) }
        return rows
    }
    private var series: some View {
        SkinSection("系列") {
            VStack(alignment: .leading, spacing: 8) {
                Text("系列：\(DexSeries.of(fund).rawValue)・風險\(fund.riskLevel)").skinFont(.title(16)).skinForeground(\.ink)
                Text(SeriesBasis.reason(fund) + fund.riskSentence).skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                NavigationLink(value: AppRoute.basis(fund.id)) {
                    Text("為什麼是這個系列？查看分類依據 ›").skinFont(.mono(12)).skinForeground(\.ink)
                        .frame(minHeight: 44).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                Text("系列是整理 ETF 的方式，不是收益保證，也不代表哪一檔比較好。配息可能來自收益或本金；槓桿與反向型每日重設，波動會放大。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 8)
        }
    }
}

/// 分類依據: which 圖鑑 series the fund is in and by which rule, the measured facets beside it (for reference only),
/// and what its risk label means.
struct BasisView: View {
    @EnvironmentObject var store: PortfolioStore
    let symbol: String
    var body: some View {
        let fund = store.dexFund(symbol)
        Page {
            placement(fund)
            facets
            rules
            risk(fund)
            SkinSection {
                SkinFormRow("ETF 名單資料日") { Text(store.catalog?.listedDate ?? "—").skinFont(.mono(13)).skinForeground(\.ink) }
            }
        }
        .navigationTitle("分類依據").navigationBarTitleDisplayMode(.inline)
    }
    private func placement(_ fund: Fund) -> some View {
        SkinSection("這檔的系列") {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    Text("\(fund.id) \(fund.name)").skinFont(.title(16)).skinForeground(\.ink).lineLimit(2)
                    SkinTag(DexSeries.of(fund).rawValue)
                }
                Text(SeriesBasis.reason(fund)).skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 8)
        }
    }
    private var facets: some View {
        let history = store.data.histories?[symbol] ?? PriceHistoryLoader.cached(symbol)
        let stats = history.flatMap { try? PerformanceStats($0) }
        let dex = DexSnapshot.bundled?.funds[symbol]
        let components = store.data.components?[symbol]
        let topTen: Double? = components.map { snapshot in snapshot.components.sorted { $0.weight > $1.weight }.prefix(10).reduce(0.0) { $0 + $1.weight } }
        let today = DataChecks.day()
        let yearAgo = DividendMetrics.yearBefore(today) ?? today
        let recent = store.official.list(symbol).filter { $0.ex > yearAgo && $0.ex <= today }.count
        let volatility: String = stats?.volatility.map { "年化 \(decimal($0 * 100))%" }
            ?? dex?.volatility.map { "年化 \(decimal($0))%（圖鑑資料）" } ?? "需歷史資料"
        let paying = store.official.frequency(symbol).map { "\($0)・近一年 \(recent) 次" } ?? (store.official.coversYear ? "未收錄" : "累積中")
        return SkinSection("實際數據", subtitle: "只供參考，系列不是依這些數字分的", footer: facetsNote(history, components)) {
            DetailRows(rows: [
                DetailRow("分散性", topTen.map { "前十大 \(decimal($0))%" } ?? "需成分資料"),
                DetailRow("波動度", volatility),
                DetailRow("最大回檔", stats.map { "\(decimal($0.drawdown * 100))%" } ?? "需歷史資料"),
                DetailRow("配息歷史", paying),
            ])
        }
    }
    private func facetsNote(_ history: PriceHistory?, _ components: ComponentSnapshot?) -> String {
        var parts: [String] = []
        if let history { parts.append("走勢：\(history.source)，資料至 \(history.points.last?.date ?? history.fetchedDay)。") }
        if let components { parts.append("成分股：\(components.date)。") }
        if let snapshot = DexSnapshot.bundled, history == nil { parts.append("圖鑑資料：至 \(snapshot.asOf)。") }
        if history == nil || components == nil { parts.append("在詳情的「走勢」「持股」取得資料後，這裡會顯示完整數據。") }
        return parts.joined()
    }
    private var rules: some View {
        SkinSection("系列怎麼分", footer: "依序比對，第一個符合的就是它的系列。只看名稱與官方基金類型，不看績效，也不是推薦。") {
            ForEach(Array(SeriesBasis.rules.enumerated()), id: \.offset) { index, rule in
                if index > 0 { SkinDivider(seed: UInt64(index + 1)) }
                VStack(alignment: .leading, spacing: 4) {
                    Text("\(index + 1). \(rule.series.rawValue)").skinFont(.title(15)).skinForeground(\.ink)
                    Text(rule.text).skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 8)
            }
        }
    }
    private func risk(_ fund: Fund) -> some View {
        SkinSection("風險標示：\(fund.riskLevel)") {
            VStack(alignment: .leading, spacing: 8) {
                Text(fund.riskSentence).skinFont(.body(13)).skinForeground(\.ink)
                Text("風險標示依資產類型參考投信基金 RR 風險等級慣例：股票型約 RR4（中高）、槓桿／反向與期貨型 RR5（高）、債券型 RR2–RR3（中低～中）。實際等級以各基金公開說明書為準。")
                Text("系列是協助你快速理解 ETF 的整理方式，不代表報酬保證，也不直接等於風險等級。投資前請詳閱公開說明書。")
            }
            .skinFont(.body(12)).skinForeground(\.sub)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 8)
        }
    }
}
