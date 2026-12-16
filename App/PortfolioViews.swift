import SwiftUI
import Charts

enum HoldingSort: String, CaseIterable, Identifiable {
    case value = "市值大小", cost = "成本大小", profit = "損益", symbol = "代號"
    var id: String { rawValue }
}
extension PortfolioStore {
    func fund(for holding: Holding) -> Fund { funds.first { $0.id == holding.symbol } ?? Fund(id: holding.symbol, name: holding.name, strategy: holding.strategy) }
    /// 市值 as brokers show it: after the estimated selling fee and tax (SellCosts), unless that is turned off.
    func marketValue(of holding: Holding) -> Double? {
        guard let quote = quote(holding.symbol), quote.isTWD else { return nil }
        let gross = quote.price * holding.shares
        guard SellCosts.enabled else { return gross }
        return SellCosts.net(gross, stock: !isETF(holding.symbol), bond: fund(for: holding).assetKind == "債券", rate: SellCosts.rate(for: holding.broker))
    }
}
/* ---------- 怪獸 pieces (spec 5.7) ---------- */
/// The pocket's figures: each holding's value, its share of the total and its gain on cost. Only holdings with a TWD
/// price are added up; the others count in `missing` and stay in the list without a value.
struct PocketSummary {
    struct Row: Identifiable {
        let holding: Holding
        let value: Double?
        /// Percent of the total, for the allocation bar and 「名稱 · 49.8%」.
        let share: Double?
        /// Gain or loss on cost, in percent.
        let gainPercent: Double?
        var id: UUID { holding.id }
    }
    /// Largest value first; holdings without a price last.
    let rows: [Row]
    /// Nil when no holding has a price.
    let total: Double?
    /// Total gain or loss of the priced holdings, and that as a percent of their cost.
    let gain: Double
    let gainPercent: Double?
    let missing: Int

    static func of(_ holdings: [Holding], value: (Holding) -> Double?) -> PocketSummary {
        let valued = holdings.map { (holding: $0, value: value($0)) }
        let priced = valued.filter { $0.value != nil }
        let total: Double? = priced.isEmpty ? nil : priced.reduce(0) { $0 + ($1.value ?? 0) }
        let cost = priced.reduce(0) { $0 + $1.holding.cost }
        let gain = (total ?? 0) - cost
        let rows = valued.map { item -> Row in
            let share: Double? = item.value.flatMap { v in total.flatMap { $0 > 0 ? v / $0 * 100 : nil } }
            let percent: Double? = item.value.flatMap { v in item.holding.cost > 0 ? (v - item.holding.cost) / item.holding.cost * 100 : nil }
            return Row(holding: item.holding, value: item.value, share: share, gainPercent: percent)
        }
        .sorted { ($0.value ?? -1) > ($1.value ?? -1) }
        return PocketSummary(rows: rows, total: total, gain: gain, gainPercent: total != nil && cost > 0 ? gain / cost * 100 : nil,
                             missing: valued.count - priced.count)
    }
}

extension Skin {
    /// One colour per holding in the pocket's allocation bar, in turn: the skin's accent, ink, its flat accents, then
    /// its secondary and hint colours. Never `up` or `down`, which mean gains and losses.
    var allocationColors: [Color] {
        [color(\.accent), color(\.ink)] + colors.extra.prefix(2).map { Color(rgb: $0) } + [color(\.sub), color(\.dim)]
    }
}

/// The allocation bar: one segment per holding, as wide as its share of the total. The rows below carry the same
/// shares in words, so the bar itself is not read by VoiceOver.
struct AllocationBar: View {
    @Environment(\.skin) private var skin
    let parts: [(share: Double, color: Color)]
    var body: some View {
        GeometryReader { geo in
            let gap: CGFloat = 3
            let sum = parts.reduce(0) { $0 + $1.share }
            let room = max(geo.size.width - gap * CGFloat(max(parts.count - 1, 0)), 0)
            HStack(spacing: gap) {
                ForEach(parts.indices, id: \.self) { i in
                    Rectangle().fill(parts[i].color).frame(width: sum > 0 ? room * parts[i].share / sum : 0)
                }
            }
        }
        .frame(height: 10)
        .clipShape(RoundedRectangle(cornerRadius: skin.style.button == .pixelBlock ? 0 : 5))
        .accessibilityHidden(true)
    }
}

/// A holding in the pocket: its colour, the code in the big face, 「名稱 · 占比」, the value and the gain or loss on
/// cost (▲ / ▼ and a percentage, in the up / down colour).
struct PocketHoldingRow: View {
    @Environment(\.skin) private var skin
    let row: PocketSummary.Row
    let color: Color
    let hidden: Bool
    /// Has a quote, but not in NT$ (so no value): 「外幣報價」 rather than 「尚無報價」.
    var quoted = false
    var body: some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: skin.style.button == .pixelBlock ? 0 : 5).fill(color).frame(width: 10, height: 10)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 4) {
                Text(row.holding.symbol).skinFont(.big(20)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.6)
                Text(detail).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
            }
            Spacer(minLength: 8)
            VStack(alignment: .trailing, spacing: 4) {
                Text(row.value.map { shown(money($0), hidden: hidden) } ?? (quoted ? "外幣報價" : "尚無報價"))
                    .skinFont(.mono(13)).foregroundStyle(skin.color(row.value == nil ? \SkinColors.sub : \SkinColors.ink))
                if hidden {
                    Text("＊＊＊＊").skinFont(.mono(11)).skinForeground(\.sub)
                } else {
                    SkinChange(percent: row.gainPercent).accessibilityIdentifier("pocket-change-\(row.holding.symbol)")
                }
            }
        }
        .padding(.vertical, 10)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
    private var detail: String {
        let name = row.holding.name.isEmpty ? row.holding.symbol : row.holding.name
        return row.share.map { "\(name) · \(String(format: "%.1f", $0))%" } ?? name
    }
}

/// A row that opens another page: title, a line of explanation and 「›」, at least 44pt tall.
struct SkinLinkRow: View {
    let title: String
    let subtitle: String
    var body: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).skinFont(.title(15)).skinForeground(\.ink)
                Text(subtitle).skinFont(.body(11)).skinForeground(\.sub)
            }
            Spacer(minLength: 8)
            Text("›").skinFont(.mono(16)).skinForeground(\.sub).accessibilityHidden(true)
        }
        .padding(.vertical, 8)
        .frame(minHeight: 52)
        .contentShape(Rectangle())
    }
}

/// A card saying there is nothing here yet: a title and a line of what to do, in the skin's faces.
struct PocketEmptyCard: View {
    let title: String
    let detail: String
    var body: some View {
        SkinCard {
            VStack(spacing: 6) {
                Text(title).skinFont(.title(15)).skinForeground(\.ink)
                Text(detail).skinFont(.body(12)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 10)
        }
    }
}

/// A title and its value on one line of a card, at least 44pt tall.
struct PocketValueLine: View {
    let title: String
    let value: String
    var body: some View {
        HStack(spacing: 10) {
            Text(title).skinFont(.body(13)).skinForeground(\.sub)
            Spacer(minLength: 8)
            Text(value).skinFont(.mono(13)).skinForeground(\.ink).multilineTextAlignment(.trailing).lineLimit(2)
        }
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
    }
}

/* ---------- trade log ---------- */
/// 交易紀錄 as a page. With `month`, only that Taipei month's entries (定投紀錄 opens a ticked month here).
struct TradesView: View {
    var month: YearMonth? = nil
    var body: some View {
        Page { TradeLogSection(month: month) }
            .navigationTitle(month.map { "\(String($0.year)) 年 \($0.month) 月交易" } ?? "交易紀錄")
            .navigationBarTitleDisplayMode(.inline)
    }
}

/// The trade log: 新增紀錄, three filters (標的, 類型, 券商) and one line per entry, newest first; a line opens 交易明細.
/// The page's title already says 交易紀錄, so the section has no heading of its own.
struct TradeLogSection: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    /// Only this Taipei month's entries; nil for all of them.
    var month: YearMonth? = nil
    @State private var symbol = ""
    @State private var action = ""
    @State private var broker = ""
    @State private var selected: Trade?
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        let all = (store.data.trades ?? []).filter { month == nil || YearMonth($0.date) == month }
        let items = all.filter { (symbol.isEmpty || $0.symbol == symbol) && (action.isEmpty || $0.action.rawValue == action) && (broker.isEmpty || $0.broker == broker) }.sorted { $0.date > $1.date }
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Spacer()
                NavigationLink(value: AppRoute.tradeForm) { Text("＋ 新增紀錄") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("新增紀錄")))
                    .accessibilityIdentifier("trades-add")
            }
            HStack(spacing: 8) {
                filter("全部標的", selection: $symbol, options: Array(Set(all.map(\.symbol))).sorted())
                filter("全部類型", selection: $action, options: TradeAction.allCases.map(\.rawValue))
                filter("全部券商", selection: $broker, options: Array(Set(all.map(\.broker).filter { !$0.isEmpty })).sorted())
            }
            if items.isEmpty {
                PocketEmptyCard(title: month == nil ? "還沒有交易紀錄" : "這個月沒有交易紀錄", detail: "新增紀錄，或新增、修改、刪除持有時，會自動記在這裡。")
            } else {
                SkinCard { table(items) }
            }
            Text("交易紀錄是你在這裡的操作與手動輸入，不是券商成交回報。新增買進／賣出會同步調整持有股數。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .sheet(item: $selected) { TradeDetailSheet(trade: $0).silencesScrollTop() }
    }
    private func table(_ items: [Trade]) -> some View {
        VStack(spacing: 0) {
            tradeLine("日期", "標的", "類型", "股數", "金額").padding(.bottom, 6)
            ForEach(items) { trade in
                SkinDivider(seed: SkinSeed.of(trade.id.uuidString))
                Button { selected = trade } label: { row(trade) }.buttonStyle(.plain)
            }
        }
    }
    /// One entry. The type is its own text (UI tests count the 「買進」 lines).
    private func row(_ trade: Trade) -> some View {
        HStack(spacing: 6) {
            Text(ymdText(trade.date)).skinFont(.mono(11)).frame(width: 78, alignment: .leading)
            Text(trade.symbol).skinFont(.title(12)).frame(width: 56, alignment: .leading)
            Text(trade.action.rawValue).skinFont(.title(12)).foregroundStyle(skin.color(tone(trade.action))).frame(width: 34, alignment: .leading)
            Spacer(minLength: 0)
            Text(decimal(trade.shares)).skinFont(.mono(11)).frame(width: 52, alignment: .trailing)
            Text(shown(money(trade.total), hidden: hidden)).skinFont(.mono(12)).frame(width: 72, alignment: .trailing)
        }
        .foregroundStyle(skin.color(\.ink))
        .padding(.vertical, 10)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
    /// Buys and sells in the skin's accent and ink; the log's other kinds quieter. Never the up / down colours, which
    /// mean gains and losses.
    private func tone(_ action: TradeAction) -> KeyPath<SkinColors, UInt32> {
        switch action {
        case .buy: return \SkinColors.accent
        case .sell: return \SkinColors.ink
        case .adjust, .remove, .brokerImport: return \SkinColors.sub
        }
    }
    private func tradeLine(_ a: String, _ b: String, _ c: String, _ d: String, _ e: String) -> some View {
        HStack(spacing: 6) {
            Text(a).frame(width: 78, alignment: .leading); Text(b).frame(width: 56, alignment: .leading); Text(c).frame(width: 34, alignment: .leading)
            Spacer(minLength: 0)
            Text(d).frame(width: 52, alignment: .trailing); Text(e).frame(width: 72, alignment: .trailing)
        }
        .skinFont(.body(10)).skinForeground(\.sub)
        .accessibilityHidden(true)
    }
    private func filter(_ title: String, selection: Binding<String>, options: [String]) -> some View {
        Menu {
            Button(title) { selection.wrappedValue = "" }
            ForEach(options, id: \.self) { option in Button(option) { selection.wrappedValue = option } }
        } label: {
            HStack(spacing: 4) {
                Text(selection.wrappedValue.isEmpty ? title : selection.wrappedValue).lineLimit(1)
                Text("▾").accessibilityHidden(true)
            }
            .skinFont(.title(12)).skinForeground(\.ink)
            .frame(maxWidth: .infinity, minHeight: 44)
            .skinCardSurface()
        }
    }
}

/// 交易明細: the entry's figures on the skin's card. A 買進 or 賣出 can be edited (TradeFormView reverses the old one
/// and applies the new one in one write) and, when deleted, also undone on the holding (「同時還原持有」). 調整, 移除 and
/// 匯入 only leave the log.
struct TradeDetailSheet: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    let trade: Trade
    @State private var confirm = false
    @State private var editing = false
    @State private var error: String?
    private var undoable: Bool { PortfolioStore.undoable(trade.action) }
    var body: some View {
        NavigationStack {
            Page {
                SkinSection { figures }
                if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
                if undoable {
                    Button("編輯") { editing = true }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("編輯交易"), stretch: true))
                        .accessibilityIdentifier("trade-edit")
                }
                Button("刪除紀錄") { confirm = true }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("刪除紀錄"), stretch: true))
                    .accessibilityIdentifier("trade-delete")
                Text(undoable ? "編輯會先還原這筆原本對持有的變動，再套用修改後的內容。刪除時可以選擇同時還原持有，或只刪除紀錄。" : "調整、移除與匯入的紀錄只會從清單刪除，不會改動目前的持有股數；需要時請到持有明細編輯。")
                    .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
            .navigationTitle("交易明細").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("完成") { dismiss() } } }
            .navigationDestination(isPresented: $editing) { TradeFormView(editing: trade, onSaved: { dismiss() }) }
            .confirmationDialog("刪除這筆交易紀錄？", isPresented: $confirm, titleVisibility: .visible) {
                if undoable {
                    Button("同時還原持有", role: .destructive) { delete(restore: true) }
                    Button("只刪除紀錄", role: .destructive) { delete(restore: false) }
                } else {
                    Button("確認刪除", role: .destructive) { delete(restore: false) }
                }
            } message: {
                Text(restoreNote)
            }
        }
        .presentationDetents([.medium, .large])
    }
    private var restoreNote: String {
        switch trade.action {
        case .buy: return "還原持有會從這個券商的 \(trade.symbol) 扣回 \(decimal(trade.shares)) 股與 \(money(trade.total)) 元成本；持有因此歸零時一併移除。"
        case .sell: return "還原持有會把 \(decimal(trade.shares)) 股以賣出時的平均成本加回 \(trade.symbol)，這筆已實現損益也一併移除。"
        case .adjust, .remove, .brokerImport: return "只會刪除這筆紀錄，目前的持有不會改變。"
        }
    }
    private var figures: some View {
        VStack(alignment: .leading, spacing: 0) {
            PocketValueLine(title: "標的", value: "\(trade.symbol) \(trade.name)")
            SkinDivider(seed: 1)
            PocketValueLine(title: "類型", value: trade.action.rawValue)
            SkinDivider(seed: 2)
            PocketValueLine(title: "日期", value: ymdText(trade.date))
            SkinDivider(seed: 3)
            PocketValueLine(title: "股數", value: "\(decimal(trade.shares)) 股")
            SkinDivider(seed: 4)
            PocketValueLine(title: "金額", value: "\(money(trade.total)) 元")
            if trade.shares > 0 {
                SkinDivider(seed: 5)
                PocketValueLine(title: "每股", value: priceText(trade.total / trade.shares))
            }
            if let realized = trade.realized {
                SkinDivider(seed: 6)
                SkinFormRow("已實現損益") { realizedText(realized) }
            }
            if !trade.broker.isEmpty {
                SkinDivider(seed: 7)
                PocketValueLine(title: "券商", value: trade.broker)
            }
        }
    }
    /// The cost of the shares sold is what was received less the result.
    @ViewBuilder private func realizedText(_ realized: Double) -> some View {
        if let pct = TrendText.percent(realized, of: trade.total - realized) {
            TrendText(percent: pct, amount: realized, font: SkinFont.mono(13).font(skin))
        } else {
            Text(TrendText.arrowed(realized)).skinFont(.mono(13)).foregroundStyle(Palette.trend(realized))
        }
    }
    private func delete(restore: Bool) {
        do {
            try store.removeTrade(trade, restoreHolding: restore)
            dismiss()
        } catch { self.error = error.localizedDescription }
    }
}

/* ---------- allocation ---------- */
struct AllocationSection: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var tab = 0
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        let summary = store.summary
        let useValue = summary.marketValue != nil
        let value: (Holding) -> Double = { useValue ? (store.marketValue(of: $0) ?? 0) : $0.cost }
        let total = store.data.holdings.reduce(0.0) { $0 + value($1) }
        let bySymbol = makeSlices(store.data.holdings, key: { $0.symbol }, value: value)
        let topTwo = total > 0 ? bySymbol.prefix(2).reduce(0.0) { $0 + $1.amount } / total * 100 : 0
        VStack(alignment: .leading, spacing: 14) {
            SegmentBar(items: ["類型分類", "產業分佈", "持股透視"], selection: $tab, pill: true)
            Card { chart(value: value, total: total, useValue: useValue) }
            if bySymbol.count >= 3 && topTwo >= 60 { concentration(topTwo) }
            brokers
        }
    }
    @ViewBuilder private func chart(value: @escaping (Holding) -> Double, total: Double, useValue: Bool) -> some View {
        let center = (title: useValue ? "總市值" : "總成本", value: shown(wanText(total), hidden: hidden))
        switch tab {
        case 0:
            let rows = makeSlices(store.data.holdings, key: { store.fund(for: $0).theme }, value: value).map { Slice(label: $0.label, amount: $0.amount, color: Palette.theme($0.label)) }
            if rows.isEmpty { emptyLine } else { DonutChart(slices: rows, center: center, showAmounts: true, hidden: hidden) }
        case 1:
            let rows = makeSlices(store.data.holdings, key: { industryKey($0) }, value: value)
            if rows.isEmpty { emptyLine } else { DonutChart(slices: rows, center: center, showAmounts: true, hidden: hidden) }
        default:
            let rows = store.exposures
            if rows.isEmpty {
                Text("需要持有 ETF 的成分股資料。到 ETF 詳情 › 持股 更新成分股後，這裡會合併計算。").skinFont(.body(13)).skinForeground(\.sub)
            } else {
                BarList(slices: rows.prefix(8).enumerated().map { Slice(label: $0.element.name, amount: $0.element.value, color: Palette.series[$0.offset % Palette.series.count]) })
            }
            NavigationLink(value: AppRoute.exposure) { Text("查看持股透視 ›").skinFont(.title(12)).skinForeground(\.ink).frame(minHeight: 44) }
                .buttonStyle(.plain).padding(.top, 4)
        }
        Text("\(useValue ? "依持有市值" : "尚缺報價，暫依投入成本")。\(tab == 0 ? "類型依 ETF 名稱與策略整理。" : (tab == 1 ? "依 ETF 名稱歸類的主題，債券與商品另列。" : ""))")
            .skinFont(.body(11)).skinForeground(\.sub).padding(.top, 10)
    }
    private var emptyLine: some View { Text("還沒有持有紀錄。").skinFont(.body(13)).skinForeground(\.sub) }
    /// Two holdings making most of the pocket: a reminder about spreading, not a judgement of either fund.
    private func concentration(_ topTwo: Double) -> some View {
        NavigationLink(value: AppRoute.overview) {
            SkinCard {
                HStack(spacing: 10) {
                    SkinTag("提醒")
                    VStack(alignment: .leading, spacing: 2) {
                        Text("前二大持股占比 \(decimal(topTwo))%").skinFont(.title(14)).skinForeground(\.ink)
                        Text("各檔占比可在資產總覽查看").skinFont(.body(11)).skinForeground(\.sub)
                    }
                    Spacer(minLength: 4)
                    Text("›").skinFont(.mono(16)).skinForeground(\.sub).accessibilityHidden(true)
                }
            }
        }
        .buttonStyle(.plain)
    }
    private var brokers: some View {
        let names = Array(Set(store.data.holdings.map { $0.broker.isEmpty ? "未指定券商" : $0.broker })).sorted()
        return VStack(alignment: .leading, spacing: 10) {
            SectionHeading(title: "券商帳戶", subtitle: "依券商整理持有")
            if names.isEmpty {
                PocketEmptyCard(title: "還沒有券商帳戶", detail: "新增持有時填入券商，或匯入券商庫存 CSV。")
            }
            ForEach(names, id: \.self) { name in
                let items = store.data.holdings.filter { ($0.broker.isEmpty ? "未指定券商" : $0.broker) == name }
                SkinCard {
                    HStack(spacing: 8) {
                        Text(name).skinFont(.title(14)).skinForeground(\.ink).lineLimit(1)
                        Spacer(minLength: 6)
                        Text("\(items.count) 筆 · 成本 \(shown(money(items.reduce(0) { $0 + $1.cost }), hidden: hidden))").skinFont(.body(11)).skinForeground(\.sub)
                    }
                    .frame(minHeight: 32)
                }
            }
            SkinCard {
                NavigationLink(value: AppRoute.broker) { SkinLinkRow(title: "匯入券商庫存", subtitle: "所有券商 CSV 欄位對應與預覽") }
                    .buttonStyle(.plain)
            }
        }
    }
}

extension AllocationSection {
    /// The theme from the ETF's name; bonds and commodities by asset kind.
    func industryKey(_ holding: Holding) -> String {
        let fund = store.fund(for: holding)
        return fund.industry ?? fund.assetKind
    }
}

/* ---------- holding detail and forms ---------- */
/// 持有明細: the holding's figures, 編輯 / 刪除, and its five latest dividend records with 「查看全部」 (every record of
/// it, by year: HoldingDividendsView).
struct HoldingDetailView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    let id: UUID
    @State private var deleting = false
    @AppStorage("hideAmounts") private var hidden = false
    var body: some View {
        Page {
            if let h = store.data.holdings.first(where: { $0.id == id }) {
                // This holding's records, and those of the whole code (現股 and 融資 are separate holdings).
                let divs = HoldingDividendsView.records(for: h, in: store.data.dividends)
                summary(h, received: divs.filter { $0.status == .paid }.reduce(0) { $0 + $1.amount })
                actions(h)
                dividends(h, divs)
            } else {
                PocketEmptyCard(title: "找不到這筆持有", detail: "可能已被刪除。")
            }
        }
        .navigationTitle("持有明細").navigationBarTitleDisplayMode(.inline)
    }
    private func summary(_ h: Holding, received: Double) -> some View {
        let fund = store.fund(for: h), value = store.marketValue(of: h), gain = value.map { $0 - h.cost }
        return SkinCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(alignment: .top) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(h.symbol).skinFont(.big(24)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.6)
                        Text(h.name).skinFont(.title(14)).skinForeground(\.ink).lineLimit(1)
                        HStack(spacing: 6) {
                            if let market = fund.market { SkinTag(market == "TPEx" ? "台灣上櫃" : "台灣上市") }
                            SkinTag(store.isETF(h.symbol) ? fund.theme : "非 ETF（舊紀錄）")
                        }
                        if !h.broker.isEmpty { Text(h.broker).skinFont(.body(11)).skinForeground(\.sub) }
                    }
                    Spacer(minLength: 8)
                    VStack(alignment: .trailing, spacing: 4) {
                        Text(value.map { shown(money($0), hidden: hidden) } ?? "—").skinFont(.big(22)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.5)
                        if let gain, let pct = TrendText.percent(gain, of: h.cost) {
                            TrendText(percent: pct, amount: gain, font: SkinFont.mono(12).font(skin), hidden: hidden).accessibilityIdentifier("holding-gain")
                        }
                    }
                }
                SkinDivider(seed: 11)
                HStack(spacing: 0) {
                    stat("持有股數", "\(decimal(h.shares)) 股", nil)
                    stat("平均成本", priceText(h.unitCost), "(含手續費)")
                    stat("市值", value.map { shown(money($0), hidden: hidden) } ?? "—", store.quote(h.symbol).map { "(\(priceText($0.price))/股)" })
                }
                SkinDivider(seed: 12)
                HStack(alignment: .top, spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text("未實現損益").skinFont(.body(11)).skinForeground(\.sub)
                        if let gain, let pct = TrendText.percent(gain, of: h.cost) {
                            TrendText(percent: pct, amount: gain, font: SkinFont.mono(14).font(skin), hidden: hidden).accessibilityIdentifier("holding-unrealized")
                        } else {
                            Text(gain == nil ? "尚缺報價" : "—").skinFont(.mono(14)).skinForeground(\.sub)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    HStack(spacing: 8) {
                        SkinImage(.dividends).frame(width: 34, height: 34).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text("已領配息").skinFont(.body(11)).skinForeground(\.sub)
                            Text(shown(money(received), hidden: hidden)).skinFont(.mono(14)).skinForeground(\.ink)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                if let date = h.purchaseDate { Text("購入日期 \(ymdText(date))").skinFont(.body(11)).skinForeground(\.sub) }
            }
        }
    }
    private func actions(_ h: Holding) -> some View {
        HStack(spacing: 12) {
            NavigationLink(value: AppRoute.holdingForm(id: h.id, symbol: nil)) { Text("編輯持有") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("編輯持有"), stretch: true))
            Button("刪除持有") { deleting = true }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("刪除持有"), stretch: true))
                .confirmationDialog("刪除這筆持有？配息紀錄會保留。", isPresented: $deleting, titleVisibility: .visible) {
                    Button("確認刪除", role: .destructive) { do { try store.remove(h); dismiss() } catch { store.message = error.localizedDescription } }
                }
        }
    }
    private func dividends(_ h: Holding, _ divs: [Dividend]) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                SectionHeading(title: "配息紀錄")
                if !divs.isEmpty {
                    // The shared route, so 配息紀錄 has the game bar's room and an `--open` hook like every screen.
                    NavigationLink(value: AppRoute.holdingDividends(h.id)) {
                        Text("查看全部 ›").skinFont(.title(12)).skinForeground(\.ink).frame(minHeight: 44)
                    }
                    .buttonStyle(.plain).accessibilityIdentifier("holding-dividends-all")
                }
            }
            SkinCard {
                VStack(spacing: 0) {
                    if divs.isEmpty { Text("還沒有這檔的配息紀錄。").skinFont(.body(13)).skinForeground(\.sub).padding(.vertical, 8) }
                    ForEach(Array(divs.prefix(5).enumerated()), id: \.element.id) { index, item in
                        if index > 0 { SkinDivider(seed: UInt64(20 + index)) }
                        NavigationLink(value: AppRoute.dividendDetail(item.id)) { dividendRow(item) }.buttonStyle(.plain)
                    }
                }
            }
            NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: h.symbol, officialEx: nil, holding: h.id)) { Text("＋ 記錄這檔配息") }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("記錄這檔配息"), stretch: true))
        }
    }
    private func dividendRow(_ item: Dividend) -> some View {
        HStack(spacing: 8) {
            Text("\(String(Calendar.current.component(.year, from: item.date)))/\(String(format: "%02d", Calendar.current.component(.month, from: item.date)))")
                .skinFont(.mono(13)).frame(width: 72, alignment: .leading)
            Text("現金股利").skinFont(.body(13))
            SkinTag(item.status.rawValue, tint: skin.color(dividendStatusTone(item.status)))
            Spacer(minLength: 4)
            VStack(alignment: .trailing, spacing: 1) {
                Text(shown(money(item.amount), hidden: hidden)).skinFont(.mono(13))
                if let p = item.perShare { Text("(\(decimal(p))/股)").skinFont(.body(10)).skinForeground(\.sub) }
            }
            Text("›").skinFont(.mono(14)).skinForeground(\.sub).accessibilityHidden(true)
        }
        .foregroundStyle(skin.color(\.ink))
        .frame(minHeight: 44)
        .padding(.vertical, 4)
        .contentShape(Rectangle())
    }
    private func stat(_ title: String, _ value: String, _ detail: String?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).skinFont(.body(11)).skinForeground(\.sub)
            Text(value).skinFont(.mono(14)).skinForeground(\.ink).minimumScaleFactor(0.6).lineLimit(1)
            if let detail { Text(detail).skinFont(.body(10)).skinForeground(\.sub) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// 新增持有 / 編輯持有. The code comes from the shared FundPickerField (code or name); a holding kept from before the
/// app was ETF-only (「非 ETF（舊紀錄）」) can still be saved under its own code. Deleting goes back to 怪獸, since the
/// detail page under the form no longer has a holding to show.
struct HoldingFormView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    let id: UUID?
    @State private var symbol: String
    @State private var name = ""
    @State private var shares = ""
    @State private var total = ""
    @State private var date = Date()
    @State private var broker = ""
    @State private var feeRate = SellCosts.standard
    @State private var error: String?
    @State private var confirmDelete = false
    /// The date and total as the form opened: a holding without a purchase date keeps none unless the date is changed,
    /// and an unchanged total keeps the exact average cost (the field shows it rounded to the cent).
    @State private var openedDate: Date?
    @State private var openedTotal = ""
    @State private var loaded = false
    init(id: UUID?, symbol: String?) { self.id = id; _symbol = State(initialValue: symbol ?? "") }
    private var existing: Holding? { id.flatMap { id in store.data.holdings.first { $0.id == id } } }
    var body: some View {
        Page {
            SkinSection("搜尋 ETF 代號、名稱") {
                VStack(alignment: .leading, spacing: 8) {
                    FundPickerField(text: $symbol, prompt: "例如 0050 或 00878", identifier: "holding-symbol") { fund in name = fund.name }
                    SkinField("名稱（清單沒有時填寫）", text: $name, identifier: "holding-name")
                }
                .padding(.vertical, 4)
            }
            SkinSection {
                SkinFormRow("持有股數") { SkinField("1,000 股 = 1 張", text: $shares, unit: "股", keyboard: .decimalPad, identifier: "holding-shares") }
                SkinDivider(seed: 1)
                SkinFormRow("總成本（含手續費）") { SkinField("實際付出金額", text: $total, unit: "元", keyboard: .decimalPad, identifier: "holding-cost") }
                SkinDivider(seed: 2)
                SkinDateRow("購入日期", selection: $date, latest: Date(), identifier: "holding-date")
                SkinDivider(seed: 3)
                BrokerFeeRows(broker: $broker, rate: $feeRate, identifier: "holding-broker")
            }
            if let average { Text(average).skinFont(.body(12)).skinForeground(\.sub) }
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
            HStack(spacing: 12) {
                Button("取消") { dismiss() }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("取消"), stretch: true))
                Button(existing == nil ? "儲存" : "儲存更新") { save() }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("儲存持有"), stretch: true))
                    .accessibilityIdentifier("save-holding")
            }
            if existing != nil {
                Button("刪除持有") { confirmDelete = true }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("刪除持有"), stretch: true))
            }
            Text("輸入 1,000 股代表 1 張。總成本請填實際付出的台幣金額（含手續費），會換算成平均成本。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle(existing == nil ? "新增持有" : "編輯持有").navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: load)
        .onChange(of: symbol) { _, value in
            let code = value.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            if let known = store.funds.first(where: { $0.id == code })?.name { name = known }
        }
        .confirmationDialog("刪除這筆持有？配息紀錄會保留。", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("確認刪除", role: .destructive) { deleteHolding() }
        }
    }
    private var average: String? {
        guard let s = Double(shares.replacingOccurrences(of: ",", with: "")), let t = Double(total.replacingOccurrences(of: ",", with: "")), s > 0, t > 0 else { return nil }
        return "平均成本 \(priceText(t / s)) 元／股"
    }
    private func load() {
        guard !loaded else { return }; loaded = true
        if let h = existing {
            symbol = h.symbol; name = h.name; shares = h.shares == h.shares.rounded() ? String(Int(h.shares)) : String(h.shares)
            total = String((h.cost * 100).rounded() / 100); broker = h.broker; date = h.purchaseDate ?? Date()
            openedDate = date; openedTotal = total
        } else if let known = store.funds.first(where: { $0.id == symbol })?.name { name = known }
    }
    private func save() {
        let code = symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let s = Double(shares.replacingOccurrences(of: ",", with: "")) ?? 0, t = Double(total.replacingOccurrences(of: ",", with: "")) ?? -1
        let fund = store.funds.first { $0.id == code }
        // A holding kept from before the app was ETF-only keeps its own code: it may be edited, not changed to another.
        let keepsLegacyCode = existing?.symbol == code
        guard DataChecks.code(code) || keepsLegacyCode else { error = "請輸入正確的 ETF 代號，例如 0050、00878。"; return }
        guard fund != nil || keepsLegacyCode else { error = "目前只支援 ETF，請輸入 ETF 名單中的代號。"; return }
        guard s > 0 else { error = "持有股數須大於 0。"; return }
        guard t >= 0 else { error = "請填寫總成本（含手續費）。"; return }
        let typedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let strategy = existing.map { $0.symbol == code ? $0.strategy : (fund?.strategy ?? .unclassified) } ?? (fund?.strategy ?? .unclassified)
        let unitCost = existing.map { $0.shares == s && total == openedTotal ? $0.unitCost : t / s } ?? t / s
        let purchaseDate: Date? = existing != nil && existing?.purchaseDate == nil && date == openedDate ? nil : date
        let h = Holding(id: existing?.id ?? UUID(), symbol: code, name: typedName.isEmpty ? (fund?.name ?? existing?.name ?? "") : typedName, shares: s, unitCost: unitCost, broker: broker.trimmingCharacters(in: .whitespacesAndNewlines), strategy: strategy, sourceAccount: existing?.sourceAccount, purchaseDate: purchaseDate)
        SellCosts.remember(feeRate, for: broker)
        do { try store.save(h, logBuy: existing == nil); ConfirmFeedback.confirm(SkinStore.shared.skin); dismiss() } catch { self.error = error.localizedDescription }
    }
    /// Back to 怪獸's list: the detail page under this form would only say the holding is gone.
    private func deleteHolding() {
        guard let existing else { return }
        do {
            try store.remove(existing)
            navigation.open(.pocket)
        } catch { self.error = error.localizedDescription }
    }
}

/// 新增交易紀錄, or 編輯交易紀錄 with `editing` (from 交易明細): the old entry is reversed and the new one applied in
/// one write (`replaceTrade`). `onSaved` replaces the usual pop, e.g. to close 交易明細's sheet.
struct TradeFormView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    private let editing: Trade?
    private let onSaved: (() -> Void)?
    @State private var kind = 0
    @State private var symbol = ""
    @State private var date = Date()
    @State private var shares = ""
    @State private var amount = ""
    @State private var broker = ""
    @State private var feeRate = SellCosts.standard
    @State private var error: String?
    @State private var loaded = false
    init(editing: Trade? = nil, onSaved: (() -> Void)? = nil) { self.editing = editing; self.onSaved = onSaved }
    var body: some View {
        Page {
            SkinSegmented(["買進", "賣出"], selection: $kind, look: .filled, identifier: "trade-kind")
            SkinSection("ETF 代號") {
                VStack(alignment: .leading, spacing: 6) {
                    FundPickerField(text: $symbol, prompt: "例如 0050 或 00878", identifier: "trade-symbol")
                    let code = symbol.trimmingCharacters(in: .whitespaces).uppercased()
                    if let known = store.funds.first(where: { $0.id == code })?.name { Text(known).skinFont(.body(12)).skinForeground(\.sub) }
                }
                .padding(.vertical, 4)
            }
            SkinSection {
                SkinDateRow("交易日期", selection: $date, latest: Date(), identifier: "trade-date")
                SkinDivider(seed: 1)
                SkinFormRow("股數") { SkinField("股數", text: $shares, unit: "股", keyboard: .decimalPad, identifier: "trade-shares") }
                SkinDivider(seed: 2)
                SkinFormRow(kind == 1 ? "成交金額（扣除費用後）" : "成交金額（含手續費）") { SkinField("金額", text: $amount, unit: "元", keyboard: .decimalPad, identifier: "trade-amount") }
                SkinDivider(seed: 3)
                BrokerFeeRows(broker: $broker, rate: $feeRate, identifier: "trade-broker")
            }
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red).fixedSize(horizontal: false, vertical: true) }
            HStack(spacing: 12) {
                Button("取消") { dismiss() }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("取消"), stretch: true))
                Button(editing == nil ? "儲存紀錄" : "儲存修改") { save() }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("儲存紀錄"), stretch: true))
                    .accessibilityIdentifier("save-trade")
            }
            Text(note).skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle(editing == nil ? "新增交易紀錄" : "編輯交易紀錄").navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: load)
    }
    private var note: String {
        let base = kind == 1 ? "賣出會從同一券商的持有扣除股數，平均成本不變；股數歸零時移除該筆持有。" : "買進會加到同一檔、同一券商的持有並重新計算平均成本；沒有時新增一筆持有。"
        return editing == nil ? base : "修改會先還原原本這筆對持有的變動，再依新的內容調整。" + base
    }
    private func load() {
        guard !loaded else { return }; loaded = true
        guard let trade = editing else { return }
        kind = trade.action == .sell ? 1 : 0
        symbol = trade.symbol; date = trade.date; broker = trade.broker
        shares = trade.shares == trade.shares.rounded() ? String(Int(trade.shares)) : String(trade.shares)
        amount = String((trade.total * 100).rounded() / 100)
    }
    private func save() {
        error = nil
        guard let s = Double(shares.replacingOccurrences(of: ",", with: "")), let a = Double(amount.replacingOccurrences(of: ",", with: "")) else { error = "請填寫股數與成交金額。"; return }
        SellCosts.remember(feeRate, for: broker)
        let action: TradeAction = kind == 1 ? .sell : .buy
        let code = symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let firm = broker.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            if let editing {
                try store.replaceTrade(editing, with: action, symbol: code, date: date, shares: s, amount: a, broker: firm)
            } else {
                try store.applyTrade(action, symbol: code, date: date, shares: s, amount: a, broker: firm, logBuy: true)
            }
            ConfirmFeedback.confirm(SkinStore.shared.skin)
            if let onSaved { onSaved() } else { dismiss() }
        } catch { self.error = error.localizedDescription }
    }
}
