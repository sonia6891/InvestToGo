import SwiftUI
import UIKit
import UniformTypeIdentifiers
import UserNotifications

// MARK: - 工具箱

/// The plan a tool needs: none, 怪獸會員, or 會員＋AI. Both paid plans wear the crown at the icon's corner.
enum ToolPlan: Equatable {
    case open, member, ai
}

/// One way into a tool: its name (the same as the title of the screen it opens), a line VoiceOver reads after it,
/// where it goes, its UI-test id, and its picture (the black-gold skin's 3D object, the other skins' own object).
struct ToolEntry: Identifiable {
    let title: String
    let subtitle: String
    let route: AppRoute
    let id: String
    /// The black-gold skin's 3D object (Assets.xcassets/Dock), as the lobby's bottom bar draws it.
    let tile: String
    /// The other skins draw the nearest object of their own set.
    let art: SkinArtName
    var plan: ToolPlan = .open
    /// 會員・外觀主題 in the main colour.
    var highlight = false

    var crowned: Bool { plan != .open }

    /// What VoiceOver hears: the name, and the plan for a crowned tool (the crown itself is hidden from it).
    var spoken: String {
        switch plan {
        case .open: return title
        case .member: return "\(title)，怪獸會員"
        case .ai: return "\(title)，會員＋AI"
        }
    }
}

/// A heading and the tools under it, three to a row.
struct ToolSection: Identifiable {
    let code: String
    let title: String
    var subtitle: String? = nil
    let entries: [ToolEntry]
    var id: String { code }
}

/// Every tool on 工具箱, each in one place only (the 2026-12-13 redesign: icons three to a row under 試算, 研究比較,
/// 提醒與紀錄, AI 助手 and 資料與設定; 怪獸會員's tools wear the crown).
enum ToolCatalog {
    /// Section codes in the order they are shown.
    static let order = ["SIMULATE", "RESEARCH", "RECORDS", "AI", "DATA"]

    /// Icons per row: three, or two at the accessibility text sizes so the names still fit.
    static func columns(accessibility: Bool) -> Int { accessibility ? 2 : 3 }

    /// The sections shown. AI 助手 only when its tools lead somewhere (`MembershipStore.showsAITools`): the plan is on
    /// sale here, or the tools are open.
    static func sections(showsAI: Bool, now: Date = Date()) -> [ToolSection] {
        var list = [simulate, research, records]
        if showsAI { list.append(ai(now: now)) }
        list.append(data)
        return list
    }

    static var simulate: ToolSection {
        ToolSection(code: "SIMULATE", title: "試算", entries: [
            ToolEntry(title: "定期定額試算", subtitle: "每月投多少，十年後多少", route: .calculator, id: "tool-dca", tile: "Dock/tile_calc", art: .calc),
            ToolEntry(title: "領息目標試算", subtitle: "每月想領多少，要準備多少", route: .goal, id: "tool-goal", tile: "Dock/tile_goal", art: .goal),
            ToolEntry(title: "ETF 組合試算", subtitle: "3、5、10 年資產預估", route: .combo, id: "tool-combo", tile: "Dock/tile_combo", art: .calc),
            ToolEntry(title: "股息複利試算", subtitle: "配息再投入的長期試算", route: .plan, id: "tool-plan", tile: "Dock/tile_dividends", art: .dividends),
            ToolEntry(title: MemberFeature.goalPlanner.title, subtitle: "目標金額換算每月投入", route: .goalPlanner, id: "tool-goal-planner",
                      tile: "Dock/tile_pocket", art: .pocket, plan: .member),
            ToolEntry(title: MemberFeature.backtest.title, subtitle: "幾年前開始每月投，現在是多少", route: .backtest, id: "tool-backtest",
                      tile: "Dock/tile_compare", art: .fees, plan: .member),
        ])
    }

    static var research: ToolSection {
        ToolSection(code: "RESEARCH", title: "研究比較", entries: [
            ToolEntry(title: "三檔比較", subtitle: "費用、殖利率、重疊一次看", route: .comparison, id: "tool-fees", tile: "Dock/tile_compare", art: .fees),
            ToolEntry(title: MemberFeature.valueAnalysis.title, subtitle: MemberFeature.valueAnalysis.pitch, route: .valueAnalysis, id: "tool-value",
                      tile: "Dock/tile_dex", art: .badge, plan: .member),
            ToolEntry(title: "持股透視", subtitle: "成分與集中度", route: .exposure, id: "tool-exposure", tile: "Dock/tile_combo", art: .find),
            ToolEntry(title: MemberFeature.industry.title, subtitle: MemberFeature.industry.pitch, route: .industry, id: "tool-industry",
                      tile: "Dock/tile_achievements", art: .achievements, plan: .member),
            ToolEntry(title: MemberFeature.reverseLookup.title, subtitle: MemberFeature.reverseLookup.pitch, route: .stockLookup, id: "tool-stock-lookup",
                      tile: "Dock/tile_find", art: .find, plan: .member),
            ToolEntry(title: MemberFeature.activeTracking.title, subtitle: "主動式 ETF 新增、剔除了哪些持股", route: .activeTracking, id: "tool-active-tracking",
                      tile: "Dock/tile_import_doc", art: .importDoc, plan: .member),
            ToolEntry(title: "我的自選", subtitle: "收藏的 ETF 一次看", route: .watchlist, id: "tool-watchlist", tile: "Dock/tile_pocket", art: .pocket),
        ])
    }

    static var records: ToolSection {
        ToolSection(code: "RECORDS", title: "提醒與紀錄", entries: [
            ToolEntry(title: "提醒中心", subtitle: "除息、入帳、扣款日通知你", route: .reminders, id: "tool-reminders", tile: "Dock/tile_reminder", art: .reminder),
            ToolEntry(title: MemberFeature.priceAlerts.title, subtitle: "價格到了你設定的數字就通知", route: .priceAlerts, id: "tool-price-alerts",
                      tile: "Dock/tile_goal", art: .goal, plan: .member),
            ToolEntry(title: MemberFeature.report.title, subtitle: "領息與習慣整理成一張可分享的卡", route: .report, id: "tool-report",
                      tile: "Dock/tile_divcal", art: .achievements, plan: .member),
            ToolEntry(title: "券商持有資料", subtitle: "匯入券商庫存 CSV", route: .broker, id: "tool-broker", tile: "Dock/tile_import_doc", art: .importDoc),
            ToolEntry(title: "交易紀錄", subtitle: "買進、賣出的每一筆", route: .trades, id: "tool-trades", tile: "Dock/tile_dividends", art: .dividends),
            ToolEntry(title: "通知中心", subtitle: "配息、除息與 App 消息", route: .notices, id: "tool-notices", tile: "Dock/tile_reminder", art: .reminder),
            // The coin art the lobby's coin sheet uses (J, 金幣商店).
            ToolEntry(title: "金幣商店", subtitle: "用遊戲金幣（不是錢）換卡框、卡背和大廳裝飾", route: .coinShop, id: "tool-coin-shop", tile: "Dock/tile_shop", art: .dividends),
        ])
    }

    /// 會員＋AI's tools: `AITool`'s that have a screen, then 說明書重點 and 語音記帳 (`AIDocTool`). 配息白話解讀 opens from a
    /// fund's 配息 page, so it has no icon here.
    static func ai(now: Date = Date()) -> ToolSection {
        let tools = AITool.allCases.compactMap { tool -> ToolEntry? in
            guard let route = tool.route(now: now) else { return nil }
            let picture = aiPicture(tool.rawValue)
            return ToolEntry(title: tool.title, subtitle: tool.pitch, route: route, id: "tool-ai-\(tool.rawValue)", tile: picture.tile, art: picture.art, plan: .ai)
        }
        let docs = AIDocTool.allCases.map { tool -> ToolEntry in
            let picture = aiPicture(tool.rawValue)
            return ToolEntry(title: tool.title, subtitle: tool.pitch, route: tool.route, id: "tool-ai-\(tool.rawValue)", tile: picture.tile, art: picture.art, plan: .ai)
        }
        return ToolSection(code: "AI", title: "AI 助手", subtitle: "會員＋AI", entries: tools + docs)
    }

    /// The AI tools' pictures, so the five do not all look the same.
    private static func aiPicture(_ id: String) -> (tile: String, art: SkinArtName) {
        switch id {
        case "checkup": return ("Dock/tile_combo", .find)
        case "narrative": return ("Dock/tile_divcal", .achievements)
        case "prospectus": return ("Dock/tile_find", .find)
        case "voice": return ("Dock/tile_import_doc", .importDoc)
        default: return ("Dock/tile_ai", .heroDollar)
        }
    }

    static var data: ToolSection {
        ToolSection(code: "DATA", title: "資料與設定", entries: [
            ToolEntry(title: "備份與雲端", subtitle: "雲端同步、備份檔與復原副本", route: .backup, id: "tool-backup", tile: "Dock/tile_backup", art: .importDoc),
            // The same screen as 備份與雲端's: 集保 statements cover every broker's account.
            ToolEntry(title: "集保 PDF 匯入", subtitle: "從集保對帳單讀出 ETF 股數，逐筆確認後匯入持有", route: .holdingsPDF, id: "tool-holdings-pdf",
                      tile: "Dock/tile_import_doc", art: .importDoc),
            ToolEntry(title: "行情連線", subtitle: "富果金鑰與盤中報價", route: .connection, id: "tool-connection", tile: "Dock/tile_compare", art: .fees),
            ToolEntry(title: "設定", subtitle: "帳號、App 上鎖與外觀", route: .settings, id: "tool-settings", tile: "Dock/tile_skin", art: .tools),
            ToolEntry(title: "會員・外觀主題", subtitle: ThemeCount.phrase, route: .member, id: "tool-member", tile: "Dock/tile_crown", art: .crown, highlight: true),
        ])
    }
}

/// 工具箱 (2026-12-13 redesign): every tool as an icon, three to a row, under five headings; 怪獸會員's and 會員＋AI's
/// tools wear a small crown at the icon's corner. The last, 會員・外觀主題, is in the main colour.
struct ToolsView: View {
    @Environment(\.dynamicTypeSize) private var typeSize
    @ObservedObject private var membership = MembershipStore.shared

    var body: some View {
        Page {
            VStack(alignment: .leading, spacing: 6) {
                Text("試算・研究・紀錄").skinFont(.body(12)).skinForeground(\.sub)
                Text("工具箱").skinFont(.title(34)).skinForeground(\.ink)
            }
            .enterStagger(0)
            let shown = ToolCatalog.sections(showsAI: membership.showsAITools)
            ForEach(shown.indices, id: \.self) { i in
                sectionView(shown[i]).enterStagger(i + 1)
            }
            Text("試算都是情境假設，不是預測或保證；比較與透視使用你取得的實際資料。").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
        .toolbar(.hidden, for: .navigationBar)
    }

    private func sectionView(_ section: ToolSection) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                SkinHeadingMark()
                Text(section.title).skinFont(.title(16)).skinForeground(\.ink)
                if let subtitle = section.subtitle {
                    Text(subtitle).skinFont(.body(12)).skinForeground(\.sub)
                }
            }
            .padding(.top, 6)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            iconGrid(section.entries)
        }
    }

    /// The icons in rows. Not lazy: the last sections are below the first screen, and every icon must exist for
    /// VoiceOver and UI tests. Each row is as tall as its tallest name, so the cards in a row line up.
    private func iconGrid(_ entries: [ToolEntry]) -> some View {
        let perRow = ToolCatalog.columns(accessibility: typeSize.isAccessibilitySize)
        return VStack(spacing: 10) {
            ForEach(Array(stride(from: 0, to: entries.count, by: perRow)), id: \.self) { start in
                HStack(alignment: .top, spacing: 10) {
                    ForEach(start..<(start + perRow), id: \.self) { index in
                        if index < entries.count {
                            ToolIcon(entry: entries[index])
                        } else {
                            Color.clear.frame(maxWidth: .infinity).accessibilityHidden(true)
                        }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// One tool: its picture over its name on a card, the crown at the corner for a paid plan's tool. Names wrap rather
/// than shrink to 「…」.
private struct ToolIcon: View {
    @Environment(\.skin) private var skin
    let entry: ToolEntry

    static let picture: CGFloat = 52

    var body: some View {
        NavigationLink(value: entry.route) {
            VStack(spacing: 6) {
                ToolPicture(entry: entry).frame(width: Self.picture, height: Self.picture).accessibilityHidden(true)
                Text(entry.title).skinFont(.title(13))
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .foregroundStyle(entry.highlight ? skin.onFill(skin.colors.accent) : skin.color(\.ink))
            .padding(.horizontal, 6).padding(.top, 12).padding(.bottom, 10)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .frame(minHeight: 96)
            .background(ToolTileBackground(highlight: entry.highlight))
            .overlay(alignment: .topTrailing) {
                if entry.crowned { MemberCrown().frame(width: 18, height: 18).padding(6) }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(entry.spoken)
        .accessibilityHint(entry.subtitle)
        .accessibilityIdentifier(entry.id)
    }
}

/// A tool's picture: the black-gold skin's 3D object standing on its own, or the worn skin's own object, as the
/// lobby's bottom bar draws them (`DockIcon`).
private struct ToolPicture: View {
    @Environment(\.skin) private var skin
    let entry: ToolEntry

    var body: some View {
        if DockIcon.dockArt(skin) {
            Image(entry.tile).resizable().interpolation(.high).scaledToFit()
        } else {
            SkinImage(entry.art).padding(2)
        }
    }
}

/// A tool card in the skin's card shape: the card colour, or the main colour for the highlighted one.
private struct ToolTileBackground: View {
    @Environment(\.skin) private var skin
    let highlight: Bool
    var body: some View {
        let fill = highlight ? skin.color(\.accent) : skin.color(\.card)
        switch skin.style.button {
        case .hex:
            RoundedRectangle(cornerRadius: 18).fill(fill)
        case .pixelBlock:
            Rectangle().fill(fill).hardShadow(skin.extra(2, or: \.line))
        case .paperStitch:
            RoundedRectangle(cornerRadius: 14).fill(fill).paperShadow()
                .overlay(StitchSeam(color: highlight ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 14, inset: 5, lineWidth: 1.5))
        case .sketchBox:
            SketchBoxShape(seed: highlight ? 5 : 9, overshoot: false).fill(highlight ? skin.color(\.accent) : skin.color(\.page))
                .overlay(SketchBoxShape(seed: highlight ? 5 : 9).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }
}

// MARK: - Shared pieces of the tool screens

/// The in-page title of a tool screen, under the system's small inline bar: a mono code, the title in the skin's title
/// face, and a line under it (as 定投紀錄 draws its own).
struct ToolPageHeader: View {
    let code: String
    let title: String
    var subtitle: String? = nil
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(code).skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub).accessibilityHidden(true)
            Text(title).skinFont(.title(28)).skinForeground(\.ink).accessibilityAddTraits(.isHeader)
            if let subtitle {
                Text(subtitle).skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// A read-only line of a result: the name on the left in the quiet colour, the value on the right.
struct ToolValueRow<Trailing: View>: View {
    let title: String
    let trailing: Trailing
    init(_ title: String, @ViewBuilder trailing: () -> Trailing) { self.title = title; self.trailing = trailing() }
    var body: some View {
        HStack(spacing: 10) {
            Text(title).skinFont(.body(13)).skinForeground(\.sub)
            Spacer(minLength: 8)
            trailing.skinFont(.title(15)).monospacedDigit().skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.7)
        }
        .frame(minHeight: 34)
        .accessibilityElement(children: .combine)
    }
}
extension ToolValueRow where Trailing == Text {
    init(_ title: String, value: String) { self.init(title) { Text(value) } }
}

// MARK: - 三檔比較

enum ComparisonDefaults {
    /// The user chose two or more funds themselves; the padded defaults do not count (re-review N3).
    static func picked(_ saved: [String]?) -> Bool {
        Set((saved ?? []).filter { DataChecks.code($0) }).count >= 2
    }
    static func symbols(_ saved: [String]?) -> [String] {
        var result: [String] = []
        for code in (saved ?? []) where result.count < 3 && !result.contains(code) { result.append(code) }
        if result.count >= 2 { return result }
        for code in ["0050", "00878", "00919", "0056", "006208"] where result.count < 3 && !result.contains(code) { result.append(code) }
        return result
    }
}
extension PortfolioStore {
    /// Total change and annualised volatility over the past year of the adjusted history the user fetched.
    func yearStats(_ symbol: String) -> (change: Double, volatility: Double?)? {
        guard let history = data.histories?[symbol] else { return nil }
        let from = DataChecks.day(Calendar.phone.date(byAdding: .year, value: -1, to: Date()) ?? Date())
        guard let first = history.points.first, first.date <= from else { return nil }
        var sliced = history; sliced.points = history.points.filter { $0.date >= from }
        guard sliced.points.count >= 20, let stats = try? PerformanceStats(sliced) else { return nil }
        return (stats.change, stats.volatility)
    }
    /// Past-year official distributions per unit divided by the latest price; amounts announced before a split are per
    /// old unit and are divided by the ratios since (`RecentSplits`).
    func trailingYield(_ symbol: String) -> Double? {
        guard let price = data.quotes[symbol]?.price, price > 0,
              let amount = official.trailingAmount(symbol, splits: RecentSplits.shared.events) else { return nil }
        return amount / price * 100
    }
}
struct ComparisonView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var pair = 0
    @State private var busy = false
    @State private var error: String?
    /// The slot whose fund is being chosen in the searchable list; nil while the list is closed.
    @State private var picking: Int?
    var body: some View {
        let symbols = ComparisonDefaults.symbols(store.data.comparison)
        let pairs = [(0, 1), (0, 2), (1, 2)].filter { $0.1 < symbols.count }
        let missing = symbols.filter { store.yearStats($0) == nil }
        Page {
            ToolPageHeader(code: "COMPARE", title: "三檔比較", subtitle: "選最多三檔 ETF，費用與指標並排看")
            HStack(spacing: 8) { ForEach(0..<3, id: \.self) { chip($0, symbols: symbols) } }
            table(symbols)
            if !missing.isEmpty {
                Button(busy ? "取得中…" : "取得 \(missing.joined(separator: "、")) 的一年績效資料") { Task { await loadYear(missing) } }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: 3, stretch: true)).disabled(busy)
                if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
            }
            if !pairs.isEmpty {
                SkinSegmented(pairs.map { "\(symbols[$0.0]) × \(symbols[$0.1])" }, selection: $pair, look: .plain)
                let current = pairs[min(pair, pairs.count - 1)]
                OverlapPanel(left: symbols[current.0], right: symbols[current.1])
            }
            Text("總報酬率與波動度依還原日收盤價；內扣費用率為公布的年度實際總費用率；殖利率＝近一年官方每單位配息合計 ÷ 最新價。無歷史資料時用圖鑑資料。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("三檔比較").navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: countComparison)
        // The whole ETF list, searchable, instead of a menu hundreds of rows long; the funds already compared are left
        // out. The list keeps its own order: no fund is put forward over another.
        .sheet(isPresented: pickerShown) {
            if let index = picking {
                let symbols = ComparisonDefaults.symbols(store.data.comparison)
                FundPickerSheet(title: "選一檔 ETF", excluded: Set(symbols)) { code in set(index, code, symbols: symbols) }
                    .silencesScrollTop()
            }
        }
    }
    private var pickerShown: Binding<Bool> {
        Binding(get: { picking != nil }, set: { if !$0 { picking = nil } })
    }
    /// 三檔比較 with at least two funds the user picked counts toward 省費達人 (once a day) and adds 怪獸月報's
    /// 費用比較 estimate (FEE-SAVINGS): when the page appears and again after each pick, so a first pick counts at once.
    private func countComparison() {
        guard ComparisonDefaults.picked(store.data.comparison) else { return }
        try? store.updateGame { _ = $0.compareFees(now: Date()) }
        FeeSavingsLog.record(store: store)
    }
    private func table(_ symbols: [String]) -> some View {
        SkinCard {
            VStack(spacing: 0) {
                HStack(spacing: 4) {
                    Text("").frame(width: 84)
                    ForEach(symbols.indices, id: \.self) { i in
                        Text(symbols[i]).skinFont(.title(15)).skinForeground(\.ink).frame(maxWidth: .infinity).padding(.vertical, 8)
                    }
                }
                metric("最新價", symbols) { s in store.quote(s).map { priceText($0.price) } ?? "—" }
                metric("總報酬率\n(1年)", symbols, color: { s in store.yearStats(s).map { Palette.trend(SkinChange.rounded($0.change * 100)) } ?? Palette.muted }) { s in store.yearStats(s).map { TrendText.text(percent: $0.change * 100) } ?? "—" }
                metric("內扣費用率", symbols) { s in AnnualFeeCatalog.bundled?.records[s].map { "\(decimal($0.total))%" } ?? "未收錄" }
                metric("風險指標\n(年化波動度)", symbols) { s in volatilityCell(s) }
                metric("殖利率\n(近1年)", symbols) { s in yieldCell(s) }
                metric("配息頻率", symbols) { s in store.official.frequency(s) ?? "—" }
            }
        }
    }
    private func chip(_ index: Int, symbols: [String]) -> some View {
        let code = symbols.indices.contains(index) ? symbols[index] : nil
        return ZStack(alignment: .topTrailing) {
            Button { picking = index } label: {
                VStack(alignment: .leading, spacing: 2) {
                    if let code {
                        Text(code).skinFont(.title(15)).skinForeground(\.ink)
                        Text(store.name(for: code)).skinFont(.body(11)).skinForeground(\.sub).lineLimit(1)
                    } else {
                        Text("＋ 加入").skinFont(.title(15)).skinForeground(\.ink).frame(maxWidth: .infinity)
                    }
                }
                .padding(10).padding(.trailing, 14).frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                .skinCardSurface()
            }
            .buttonStyle(.plain)
            .accessibilityHint("選一檔 ETF")
            .accessibilityIdentifier("compare-slot-\(index)")
            if let code, symbols.count > 2 {
                Button { remove(index, symbols: symbols) } label: {
                    Image(systemName: "xmark").font(.caption2.bold()).foregroundStyle(skin.color(\.sub)).padding(8)
                }
                .buttonStyle(.plain).accessibilityLabel("移除 \(code)")
            }
        }
    }
    /// The year's volatility from the saved history, else the bundled 圖鑑 figure (already in %), else 「—」.
    private func volatilityCell(_ symbol: String) -> String {
        if let value = store.yearStats(symbol)?.volatility { return "\(decimal(value * 100))%" }
        if let value = DexSnapshot.bundled?.funds[symbol]?.volatility { return "\(decimal(value))%" }
        return "—"
    }
    /// The past year's official distributions over the latest price, else the bundled 圖鑑 figure, else 「—」.
    private func yieldCell(_ symbol: String) -> String {
        guard let value = store.trailingYield(symbol) ?? DexSnapshot.bundled?.funds[symbol]?.yield else { return "—" }
        return "\(decimal(value))%"
    }
    private func metric(_ title: String, _ symbols: [String], color: ((String) -> Color)? = nil, value: @escaping (String) -> String) -> some View {
        VStack(spacing: 0) {
            SkinDivider(seed: SkinSeed.of(title))
            HStack(spacing: 4) {
                Text(title).skinFont(.body(11)).skinForeground(\.sub).frame(width: 84, alignment: .leading)
                ForEach(symbols.indices, id: \.self) { i in
                    Text(value(symbols[i])).skinFont(.title(14)).monospacedDigit()
                        .foregroundStyle(color?(symbols[i]) ?? skin.color(\.ink))
                        .frame(maxWidth: .infinity).lineLimit(1).minimumScaleFactor(0.7)
                }
            }
            .padding(.vertical, 10)
        }
    }
    private func set(_ index: Int, _ code: String, symbols: [String]) {
        var list = symbols
        if index < list.count { list[index] = code } else { list.append(code) }
        save(Array(NSOrderedSet(array: list)) as? [String] ?? list)
    }
    private func remove(_ index: Int, symbols: [String]) { var list = symbols; list.remove(at: index); pair = 0; save(list) }
    private func save(_ list: [String]) {
        var next = store.data
        next.comparison = Array(list.prefix(3))
        do { try store.commit(next); countComparison() } catch { store.message = error.localizedDescription }
    }
    private func loadYear(_ list: [String]) async {
        busy = true; error = nil
        defer { busy = false }
        for code in list {
            do { try store.saveHistory(await OfficialPriceHistory.load(symbol: code, fund: store.funds.first(where: { $0.id == code }), years: 1)) } catch { self.error = "\(code)：\(OfficialPriceHistory.message(error))"; return }
        }
    }
}

// MARK: - 定期定額試算

/// 定期定額試算. Opened with a fund (its 詳情's 「用 X 試算定期定額」, `.comboAdding`), it works out that one fund alone:
/// no starting amount, the onboarding's monthly amount, and the fund's past-year yield as the first guess at the
/// return. 組合試算's simulated mix is not touched. 「存成我的計畫」 keeps the numbers as the plan 股息複利試算 opens with.
struct CalculatorView: View {
    @EnvironmentObject var store: PortfolioStore
    let symbol: String?
    @State private var initial = "100000"
    // The monthly amount chosen in onboarding, when there is one (final review I5).
    @State private var monthly = Onboarding.monthlyDefault().map { String($0) } ?? "5000"
    @State private var years = "10"
    @State private var rate = "4"
    @State private var loaded = false
    @State private var rateNote: String?
    @State private var saved: String?

    init(symbol: String? = nil) { self.symbol = symbol }

    var body: some View {
        let a = number(initial) ?? -1, b = number(monthly) ?? -1, y = typedWhole(years) ?? 0, r = number(rate) ?? 0
        let valid = a >= 0 && b >= 0 && a <= 1e12 && b <= 1e9 && (1...40).contains(y) && r > -50 && r < 50
        let total = valid ? Projection.value(initial: a, monthly: b, years: y, annualPercent: r) : 0
        let principal = valid ? a + b * Double(y * 12) : 0
        Page {
            ToolPageHeader(code: "DCA", title: "定期定額試算", subtitle: symbol.map { "只試算 \($0) \(store.name(for: $0))" } ?? "固定每月投入，試算累積成果")
            if let symbol { singleNote(symbol) }
            form
            result(valid: valid, total: total, principal: principal)
            saveRow
            Text("假設年化報酬率換算月複利、每月底投入，不含稅費與通膨。這是情境試算，不是預測或保證；負報酬情境下可能虧損本金。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("定期定額試算").navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: load)
    }
    private func singleNote(_ symbol: String) -> some View {
        HStack(spacing: 8) {
            SkinTag(symbol)
            Text("只試算這一檔，不影響你的模擬組合").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("calculator-single")
    }
    private var form: some View {
        SkinSection(footer: rateNote) {
            SkinFormRow("起始本金") { SkinField("本金", text: $initial, unit: "元", keyboard: .numberPad) }
            SkinDivider(seed: 1)
            SkinFormRow("每月投入") { SkinField("每月", text: $monthly, unit: "元", keyboard: .numberPad) }
            SkinDivider(seed: 2)
            SkinFormRow("投資年期") { SkinField("年", text: $years, unit: "年", keyboard: .numberPad) }
            SkinDivider(seed: 3)
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("預估年報酬率") { SkinField("%", text: $rate, unit: "%", keyboard: .numbersAndPunctuation) }
        }
    }
    private func result(valid: Bool, total: Double, principal: Double) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text("試算結果").skinFont(.title(16)).skinForeground(\.ink)
                    Spacer()
                    SkinTag("假設試算")
                }
                if valid {
                    VStack(spacing: 4) {
                        Text("期末試算金額").skinFont(.body(12)).skinForeground(\.sub)
                        Text("\(money(total)) 元").skinFont(.big(32)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.5)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 6)
                    ToolValueRow("累計投入", value: money(principal))
                    ToolValueRow("試算損益") { gain(total - principal, of: principal) }
                } else {
                    Text("請輸入有效且非負的本金與每月投入，年數 1–40 年。").skinFont(.body(13)).foregroundStyle(Palette.red)
                }
            }
        }
    }
    @ViewBuilder private func gain(_ change: Double, of principal: Double) -> some View {
        if let pct = TrendText.percent(change, of: principal) { TrendText(percent: pct, amount: change, font: .body) }
        else { Text(TrendText.arrowed(change)).foregroundStyle(Palette.trend(change)) }
    }
    private var saveRow: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button("存成我的計畫") { savePlan() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 11, stretch: true))
                .accessibilityIdentifier("calculator-save-plan")
            Text(saved ?? "存到「股息複利試算」，之後打開會帶出這組數字。").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
    /// A typed number, read with the phone region's decimal separator.
    private func number(_ text: String) -> Double? { typedNumber(text) }
    /// A fund opened from its 詳情: that fund alone, from nothing, with its own past-year yield when the record has a
    /// whole year (a yield counts the cash paid only, so it says so).
    private func load() {
        guard !loaded else { return }
        loaded = true
        guard let symbol else { return }
        initial = "0"
        if let y = store.trailingYield(symbol), y > 0, y < 30 {
            rate = plainNumber((y * 100).rounded() / 100, maxFractionDigits: 2)
            rateNote = "報酬率先帶入 \(symbol) 近一年殖利率 \(decimal(y))%（只算配息、不含價格漲跌），可自行調整。"
        } else {
            rateNote = "\(symbol) 還沒有一整年的配息紀錄，報酬率先用 4%，可自行調整。"
        }
    }
    /// Keeps these numbers as the plan 股息複利試算 opens with (its distribution assumptions kept), and finishes the
    /// newbie quest 設定第一筆定投 in the same write, as 股息複利試算's own save does.
    private func savePlan() {
        var plan = store.data.legacyPlan ?? LegacyPlan(principal: 0, monthly: 0, years: 10, totalReturn: 0.04, distributionRate: 0.04, frequency: 4, reinvest: 1, deductionRate: 0)
        plan.principal = number(initial) ?? -1
        plan.monthly = number(monthly) ?? -1
        plan.years = typedWhole(years) ?? 0
        plan.totalReturn = (number(rate) ?? .nan) / 100
        do {
            try plan.validate()
            var next = store.data
            next.legacyPlan = plan
            var game = next.game ?? GameState(); _ = game.complete(.firstPlanSet, now: Date()); next.game = game
            try store.commit(next)
            saved = "已存成我的計畫，可在「股息複利試算」看配息假設。"
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } catch {
            saved = "請先填好有效的數字（年數 1–40 年、年報酬 −50% 到 50%），再存成計畫。"
        }
    }
}

// MARK: - 領息目標試算

struct GoalView: View {
    @EnvironmentObject var store: PortfolioStore
    @AppStorage("goalMonthlyIncome") private var target = 10000.0
    @AppStorage("goalAssumedYield") private var assumedYield = 5.0
    @AppStorage("goalCapital") private var capital = -1.0
    @State private var targetText = ""
    @State private var capitalText = ""
    @State private var yieldText = ""
    private var lastYearPaid: Double {
        let start = Calendar.phone.date(byAdding: .month, value: -12, to: Date()) ?? Date()
        return store.data.dividends.filter { $0.status == .paid && $0.date >= start && $0.date <= Date() }.reduce(0.0) { $0 + $1.amount }
    }
    var body: some View {
        let money0 = max(capital, 0), yearly = money0 * assumedYield / 100, monthly = yearly / 12
        let rate = target > 0 ? monthly / target : 0, need = assumedYield > 0 ? target * 12 / (assumedYield / 100) : 0, gap = need - money0
        Page {
            ToolPageHeader(code: "GOAL", title: "領息目標試算", subtitle: "設定每月領息目標，試算所需資金")
            form
            Button("開始試算") { apply() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 61, stretch: true))
                .accessibilityIdentifier("goal-run")
            resultCard(monthly: monthly, yearly: yearly, rate: rate, gap: gap)
            progressCard
            Text("所需本金以固定殖利率估算；配息率不等於報酬率，配息也可能來自本金。這是假設試算，不代表未來報酬。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("領息目標試算").navigationBarTitleDisplayMode(.inline)
        .onAppear {
            if capital < 0 { capital = store.data.cost.rounded() }
            // Plain numbers in the region's decimal mark: decimal(4.5) is display text, "4,5" in de-DE, which read back as 45.
            targetText = Self.whole(target); capitalText = Self.whole(max(capital, 0)); yieldText = plainNumber(assumedYield, maxFractionDigits: 2)
        }
    }
    /// A saved amount as whole digits. `Int(_:)` traps past `Int.max` or on a non-number, so a value saved out of
    /// range (by an older build) shows as 0 instead.
    private static func whole(_ value: Double) -> String { value.isFinite && abs(value) < 1e15 ? String(Int(value)) : "0" }
    private var form: some View {
        SkinSection {
            SkinFormRow("每月期望領息") { SkinField("目標", text: $targetText, unit: "元", keyboard: .numberPad) }
            SkinDivider(seed: 1)
            SkinFormRow("預計投入資金") { SkinField("資金", text: $capitalText, unit: "元", keyboard: .numberPad) }
            SkinDivider(seed: 2)
            SkinFormRow("預估殖利率") { SkinField("%", text: $yieldText, unit: "%", keyboard: .decimalPad) }
        }
    }
    private func resultCard(monthly: Double, yearly: Double, rate: Double, gap: Double) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("假設試算結果").skinFont(.title(16)).skinForeground(\.ink)
                    Spacer()
                    Text("不代表未來報酬").skinFont(.body(11)).skinForeground(\.sub)
                }
                HStack(spacing: 8) {
                    result("預期每月領息", "\(money(monthly)) 元")
                    result("預期每年領息", "\(money(yearly)) 元")
                    result("達成率", "\(decimal(min(rate, 9.99) * 100))%")
                }
                SkinBar(value: min(max(rate, 0), 1), label: "達成率")
                HStack(alignment: .top, spacing: 8) {
                    SkinImage(.goal).frame(width: 28, height: 28).accessibilityHidden(true)
                    Text(gap > 0 ? "再投入 \(money(gap)) 元，預期每月領息可達 \(money(target)) 元" : "目前資金已可達成每月 \(money(target)) 元的目標")
                        .skinFont(.body(13)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                }
            }
        }
    }
    private var progressCard: some View {
        SkinSection("目前進度", subtitle: "近 12 個月已入帳") {
            ToolValueRow("平均每月已領", value: money(lastYearPaid / 12))
            SkinDivider(seed: 7)
            ToolValueRow("與目標的比例", value: target > 0 ? "\(decimal(min(lastYearPaid / 12 / target, 9.99) * 100))%" : "—")
        }
    }
    private func apply() {
        // Bounded like the other calculators' amounts: twenty typed digits would not fit an `Int` on the next visit.
        if let value = typedNumber(targetText), value >= 0, value <= 1e9 { target = value }
        if let value = typedNumber(capitalText), value >= 0, value <= 1e12 { capital = value }
        if let value = typedNumber(yieldText), value > 0, value <= 30 { assumedYield = value; ConfirmFeedback.confirm(SkinStore.shared.skin) } else { store.message = "請輸入 0–30% 之間的殖利率。" }
    }
    private func result(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).skinFont(.body(11)).skinForeground(\.sub)
            Text(value).skinFont(.title(15)).monospacedDigit().skinForeground(\.ink).minimumScaleFactor(0.6).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: - 配息入帳提醒

/// 配息入帳提醒: 09:00 on the expected payment day of each announced or estimated dividend the user recorded.
enum DividendReminders {
    static let key = "dividendReminders"
    /// The dividend reminders' share of the 64 pending notifications iOS allows, leaving room for the twelve months of
    /// debit-day reminders (24) and the 年繳續訂提醒 (1, `YearlyRenewalReminder`). While 除息提醒 is on it takes
    /// `ExDividendReminders.limit` of these.
    static let limit = 39
    private static let prefix = "dividend-"

    /// How many payment-day reminders may be pending.
    static func paymentLimit(exOn: Bool) -> Int { exOn ? limit - ExDividendReminders.limit : limit }

    static func syncIfEnabled(_ dividends: [Dividend]) async {
        guard UserDefaults.standard.bool(forKey: key) else { return }
        await sync(dividends)
    }
    static func requestAccess() async -> Bool {
        // The permission alert makes the scene inactive with the app behind it: no App 上鎖 cover flashing there.
        await AppLock.shared.beginSystemPrompt()
        let allowed = (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
        await AppLock.shared.endSystemPrompt()
        return allowed
    }

    /// The lock-screen text. The amount only with 「通知顯示金額」 on and App 上鎖 off; with the lock on, not the code
    /// either.
    static func content(symbol: String, status: DividendStatus, amount: Double, showAmount: Bool, locked: Bool) -> (title: String, body: String) {
        let tail = "預計今天入帳，確認後在配息明細按「我已確認入帳」。"
        if locked { return ("配息入帳提醒", "有一筆\(status.rawValue)配息\(tail)") }
        if showAmount, amount > 0 { return ("配息入帳提醒：\(symbol)", "\(symbol) \(status.rawValue)配息 \(money(amount)) 元，\(tail)") }
        return ("配息入帳提醒：\(symbol)", "\(symbol) \(status.rawValue)配息\(tail)")
    }

    /// What the schedule depends on, for a `.task(id:)`: on or off, 除息提醒's share, the privacy switches and every
    /// unpaid record's day, status and amount.
    static func signature(_ dividends: [Dividend], defaults: UserDefaults = .standard) -> String {
        let flags = ExDividendReminders.privacy(defaults)
        let head = "\(defaults.bool(forKey: key))|\(defaults.bool(forKey: ExDividendReminders.key))|\(flags.showAmount)|\(flags.locked)"
        let rows: [String] = dividends.filter { $0.status != .paid }
            .map { "\($0.id.uuidString)|\(DataChecks.day($0.date))|\($0.status.rawValue)|\($0.amount)|\($0.symbol)" }
            .sorted()
        return ([head] + rows).joined(separator: ";")
    }

    /// Schedules a 09:00 reminder on the expected payment day of each announced or estimated dividend.
    @discardableResult static func sync(_ dividends: [Dividend]) async -> Int {
        await clear()
        let center = UNUserNotificationCenter.current()
        let now = Date()
        let defaults = UserDefaults.standard
        let flags = ExDividendReminders.privacy(defaults)
        let cap = paymentLimit(exOn: ExDividendReminders.enabled(defaults))
        var scheduled = 0
        for item in dividends.filter({ $0.status != .paid }).sorted(by: { $0.date < $1.date }) where scheduled < cap {
            var parts = Calendar.phone.dateComponents([.year, .month, .day], from: item.date)
            parts.hour = 9
            guard let fire = Calendar.phone.date(from: parts), fire > now else { continue }
            let text = content(symbol: item.symbol, status: item.status, amount: item.amount, showAmount: flags.showAmount, locked: flags.locked)
            let note = UNMutableNotificationContent()
            note.title = text.title
            note.body = text.body
            note.sound = .default
            let request = UNNotificationRequest(identifier: prefix + item.id.uuidString, content: note, trigger: UNCalendarNotificationTrigger(dateMatching: parts.reading(in: .phone), repeats: false))
            do { try await center.add(request); scheduled += 1 } catch { continue }
        }
        return scheduled
    }
    static func clear() async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        center.removePendingNotificationRequests(withIdentifiers: pending.map(\.identifier).filter { $0.hasPrefix(prefix) })
    }
}

// MARK: - 提醒中心

/// 提醒中心: 除息提醒, 配息入帳提醒, the debit-day reminder, what the notifications may show, a way to 到價提醒, and the
/// payments on their way. Turning any reminder on (or finding one on) finishes 設定除息提醒 when it is this month's
/// quest; the debit-day one also finishes the newbie's 設定第一筆定投.
struct ReminderCenterView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL
    @ObservedObject private var membership = MembershipStore.shared
    @AppStorage(DividendReminders.key) private var enabled = false
    @AppStorage(ExDividendReminders.key) private var exOn = false
    @State private var working = false
    @State private var note: String?
    @State private var exNote: String?
    /// iOS has the app's notifications turned off: every switch here would be silent.
    @State private var denied = false
    /// iOS has never asked this phone about notifications (reminders that came back with a sign-in on a new phone, or
    /// after a reinstall): the switches read on, but nothing is shown until it is allowed.
    @State private var notAsked = false
    // The debit-day reminder chosen in onboarding, under the same keys (final review I5).
    @AppStorage(Onboarding.remindKey) private var dcaOn = false
    @AppStorage(Onboarding.dayKey) private var dcaDay = 0
    @AppStorage(Onboarding.remindMinutesKey) private var dcaMinutes = 9 * 60
    @AppStorage(Onboarding.remindEveKey) private var dcaEve = false
    @AppStorage(DCAReminders.showAmountKey) private var dcaShowAmount = true
    @State private var dcaNote: String?
    private var upcoming: [Dividend] {
        let today = Calendar.phone.startOfDay(for: Date())
        return store.data.dividends.filter { $0.status != .paid && $0.date >= today }.sorted { $0.date < $1.date }
    }
    var body: some View {
        Page {
            ToolPageHeader(code: "REMINDERS", title: "提醒中心", subtitle: "除息、入帳、扣款日通知你")
            if denied { deniedCard }
            if notAsked && (enabled || exOn || dcaOn) { notAskedCard }
            dividendSection
            dcaSection
            privacySection
            priceSection
            upcomingSection
        }
        .navigationTitle("提醒中心").navigationBarTitleDisplayMode(.inline)
        .onAppear { if enabled || exOn || dcaOn { completeReminderQuest() } }
        .task { await readPermission() }
        .onChange(of: scenePhase) { _, phase in if phase == .active { Task { await readPermission() } } }
        // What the lock screen shows changed: the dividend reminders are written again (RootView replans the DCA ones).
        .onChange(of: dcaShowAmount) { _, _ in Task { await resyncDividends() } }
    }
    private var deniedCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("通知已在 iPhone 設定關閉").skinFont(.title(16)).skinForeground(\.ink)
                Text("下面開著的提醒都不會出現。到 iPhone 設定 › 通知 › 存股獸 打開就好。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                Button("打開 iPhone 設定") { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: 21))
                    .accessibilityIdentifier("reminder-open-settings")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("reminder-denied")
    }
    private var notAskedCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("這支 iPhone 還沒允許通知").skinFont(.title(16)).skinForeground(\.ink)
                Text("下面開著的提醒，要先允許通知才會出現。").skinFont(.body(13)).skinForeground(\.sub)
                    .fixedSize(horizontal: false, vertical: true)
                Button("允許通知") {
                    Task {
                        if await DividendReminders.requestAccess() { await resyncDividends() }
                        await readPermission()
                    }
                }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 22))
                .disabled(working)
                .accessibilityIdentifier("reminder-allow")
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("reminder-not-asked")
    }
    private var dividendSection: some View {
        SkinSection("除息與入帳", subtitle: "依官方除息資料與你的配息紀錄") {
            SkinFormRow("除息提醒", subtitle: "持有或自選的 ETF 除息日前一天早上 9 點") {
                Toggle("除息提醒", isOn: Binding(get: { exOn }, set: { value in Task { await setEx(value) } }))
                    .toggleStyle(SkinToggleStyle(showsLabel: false))
                    .disabled(working)
                    .accessibilityIdentifier("reminder-exdiv-toggle")
            }
            if let exNote { noteText(exNote) }
            SkinDivider(seed: 2)
            SkinFormRow("配息入帳提醒", subtitle: "已公告／預估配息的預計入帳日早上 9 點") {
                Toggle("配息入帳提醒", isOn: Binding(get: { enabled }, set: { value in Task { await setEnabled(value) } }))
                    .toggleStyle(SkinToggleStyle(showsLabel: false))
                    .disabled(working)
                    .accessibilityIdentifier("reminder-dividend-toggle")
            }
            if let note { noteText(note) }
            SkinDivider(seed: 6)
            // Where a tapped 除息提醒 lands too: the ex-days and payments of the month on one page.
            NavigationLink(value: AppRoute.dividendCalendar) { SkinLinkRow(title: "配息行事曆", subtitle: "除息、發放與你的紀錄，一個月一頁") }
                .buttonStyle(.plain).accessibilityIdentifier("reminder-calendar")
        }
    }
    /// 定期定額扣款日提醒: on or off, the day and the time, and the day before; changes only write the keys, and `RootView` replans.
    private var dcaSection: some View {
        SkinSection("定期定額", footer: dcaNote) {
            SkinFormRow("扣款日提醒", subtitle: DCAReminders.summary(on: dcaOn, day: shownDay, minutes: dcaMinutes, dayBefore: dcaEve)) {
                Toggle("定期定額扣款日提醒", isOn: Binding(get: { dcaOn }, set: { value in Task { await setDCA(value) } }))
                    .toggleStyle(SkinToggleStyle(showsLabel: false))
                    .disabled(working)
                    .accessibilityIdentifier("reminder-dca-toggle")
            }
            SkinDivider(seed: 3)
            dayPicker
            SkinDivider(seed: 4)
            SkinDateRow("提醒時間", selection: Binding(get: { DCAReminders.time(dcaMinutes) }, set: { dcaMinutes = DCAReminders.minutes($0) }),
                        time: true, identifier: "reminder-dca-time")
                .disabled(!dcaOn)
            SkinDivider(seed: 5)
            Toggle("前一天也提醒", isOn: $dcaEve).toggleStyle(.skin).disabled(!dcaOn)
        }
    }
    private var dayPicker: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("扣款日：每月 \(shownDay) 日").skinFont(.body(15)).skinForeground(\.ink)
            SkinSegmented(Onboarding.days.map { "\($0)" },
                          selection: Binding(get: { Onboarding.days.firstIndex(of: shownDay) ?? 0 },
                                             set: { index in if Onboarding.days.indices.contains(index) { dcaDay = Onboarding.days[index] } }),
                          look: .plain)
        }
        .padding(.vertical, 6)
        .disabled(!dcaOn)
        .opacity(dcaOn ? 1 : 0.5)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("reminder-dca-day")
    }
    private var privacySection: some View {
        SkinSection("通知內容", footer: "開啟 App 上鎖時，除息與入帳提醒不寫出代號與金額。") {
            SkinFormRow("通知顯示金額", subtitle: "扣款與配息金額寫在鎖定畫面上") {
                Toggle("通知顯示金額", isOn: $dcaShowAmount)
                    .toggleStyle(SkinToggleStyle(showsLabel: false))
                    .accessibilityIdentifier("reminder-dca-show-amount")
            }
        }
    }
    private var priceSection: some View {
        SkinSection("到價提醒") { priceAlertRow }
    }
    /// The way to 到價提醒, a 怪獸會員 tool (crowned for others), with how many alerts are on.
    private var priceAlertRow: some View {
        let member = membership.has(.priceAlerts)
        let active = store.alerts.filter(\.enabled).count
        let line = active > 0 ? "\(active) 個提醒開著" : "價格到了你設定的數字就通知"
        return NavigationLink(value: AppRoute.priceAlerts) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        Text("到價提醒").skinFont(.title(15)).skinForeground(\.ink)
                        if !member { MemberCrown().frame(width: 18, height: 18) }
                    }
                    Text(member ? line : "怪獸會員專屬・\(line)").skinFont(.body(12)).skinForeground(\.sub)
                }
                Spacer(minLength: 0)
                Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
            }
            .padding(.vertical, 8).frame(minHeight: 44).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("reminder-price-alerts")
    }
    @ViewBuilder private var upcomingSection: some View {
        SectionHeading(title: "即將入帳", subtitle: "依你的配息紀錄")
        if upcoming.isEmpty {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    Text("目前沒有待入帳配息").skinFont(.title(15)).skinForeground(\.ink)
                    Text("到「配息」記一筆已公告或預估的配息，入帳日就會提醒你。").skinFont(.body(13)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                    NavigationLink(value: AppRoute.dividendForm(id: nil, symbol: nil, officialEx: nil)) { Text("記一筆配息") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: 9))
                        .accessibilityIdentifier("reminder-log-dividend")
                }
            }
        } else {
            SkinCard {
                VStack(spacing: 0) {
                    ForEach(upcoming) { item in
                        NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendDateRow(item: item) }.buttonStyle(.plain)
                    }
                }
            }
        }
    }
    private func noteText(_ text: String) -> some View {
        Text(text).skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true).padding(.bottom, 6)
    }
    /// The saved day, or the first offered one before any was chosen.
    private var shownDay: Int { Onboarding.days.contains(dcaDay) ? dcaDay : (Onboarding.days.first ?? 6) }
    private func readPermission() async {
        let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
        denied = status == .denied
        notAsked = status == .notDetermined
    }
    private func completeReminderQuest() {
        try? store.updateGame { _ = $0.complete(.reminderSet, now: Date()) }
    }
    /// Both dividend reminders written again (what they may show, or 除息提醒's share of the budget, changed).
    private func resyncDividends() async {
        if enabled { await DividendReminders.sync(store.data.dividends) }
        if exOn { await ExDividendReminders.sync(official: store.official, portfolio: store.data) }
    }
    private func setDCA(_ value: Bool) async {
        working = true
        defer { working = false }
        if value {
            guard await DividendReminders.requestAccess() else { dcaOn = false; dcaNote = "未取得通知權限，可到 iPhone 設定 › 通知 開啟。"; await readPermission(); return }
            dcaDay = shownDay; dcaOn = true; dcaNote = nil
            // A debit-day reminder is a plan too: it finishes 設定第一筆定投 for a newbie, and 設定除息提醒 this month.
            try? store.updateGame { game in
                _ = game.complete(.reminderSet, now: Date())
                _ = game.complete(.firstPlanSet, now: Date())
            }
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } else {
            dcaOn = false
            await DCAReminders.clear()
            dcaNote = "已關閉扣款日提醒。"
        }
    }
    private func setEx(_ value: Bool) async {
        working = true
        defer { working = false }
        if value {
            guard await DividendReminders.requestAccess() else { exOn = false; exNote = "未取得通知權限，可到 iPhone 設定 › 通知 開啟。"; await readPermission(); return }
            exOn = true
            let count = await ExDividendReminders.sync(official: store.official, portfolio: store.data)
            // The payment-day reminders give up 除息提醒's share.
            if enabled { await DividendReminders.sync(store.data.dividends) }
            exNote = count > 0 ? "已排程 \(count) 天的除息提醒；官方資料更新時會自動重排。" : "目前沒有即將除息的持有或自選 ETF；有新的公告時會自動排程。"
            completeReminderQuest()
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } else {
            exOn = false
            await ExDividendReminders.clear()
            if enabled { await DividendReminders.sync(store.data.dividends) }
            exNote = "已關閉除息提醒。"
        }
    }
    private func setEnabled(_ value: Bool) async {
        working = true
        defer { working = false }
        if value {
            guard await DividendReminders.requestAccess() else { enabled = false; note = "未取得通知權限，可到 iPhone 設定 › 通知 開啟。"; await readPermission(); return }
            enabled = true
            let count = await DividendReminders.sync(store.data.dividends)
            note = "已排程 \(count) 則提醒。新增或刪除配息紀錄時會自動更新。"
            // Finishes 設定除息提醒 when it is this month's quest.
            completeReminderQuest()
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } else {
            enabled = false
            await DividendReminders.clear()
            note = "已關閉並清除排程提醒。"
        }
    }
}

// MARK: - 行情連線

struct ConnectionView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var key = ""
    @State private var hasKey = false
    @State private var message = ""
    var body: some View {
        Page {
            ToolPageHeader(code: "MARKET DATA", title: "行情連線", subtitle: "富果金鑰與盤中報價")
            keySection
            checkSection
            if !message.isEmpty {
                SkinCard { Text(message).skinFont(.body(14)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true) }
            }
            aboutSection
        }
        .navigationTitle("行情連線").navigationBarTitleDisplayMode(.inline)
        .onAppear { do { hasKey = !(try SecureKey.read()).isEmpty } catch { message = error.localizedDescription } }
    }
    private var keySection: some View {
        SkinSection("富果金鑰") {
            SkinFormRow(hasKey ? "已儲存金鑰" : "尚未設定金鑰") {
                Image(systemName: hasKey ? "key.fill" : "key").foregroundStyle(hasKey ? skin.color(\.accent) : skin.color(\.sub))
                    .accessibilityHidden(true)
            }
            SkinDivider(seed: 1)
            SecureField("", text: $key, prompt: Text("貼上富果 API Key").foregroundStyle(skin.color(\.dim)))
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .skinFont(.body(15)).foregroundStyle(skin.color(\.ink)).tint(skin.color(\.accent))
                .padding(.horizontal, 14).frame(minHeight: 44)
                .background(RoundedRectangle(cornerRadius: 10).fill(skin.color(\.page)))
                .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(skin.color(\.line), lineWidth: 1.5))
                .padding(.vertical, 10)
                .accessibilityIdentifier("connection-key")
            Button("安全儲存金鑰") { saveKey() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 51, stretch: true))
                .padding(.bottom, 10)
        }
    }
    private var checkSection: some View {
        SkinSection("驗證") {
            VStack(spacing: 10) {
                Button(store.refreshing ? "連線中…" : "驗證連線並取得 0050 報價") { Task { await verify() } }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: 52, stretch: true))
                    .disabled(!hasKey || store.refreshing)
                if hasKey {
                    Button("移除金鑰", role: .destructive) { removeKey() }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: 53, stretch: true))
                }
            }
            .padding(.vertical, 10)
        }
    }
    private var aboutSection: some View {
        SkinSection("說明") {
            VStack(alignment: .leading, spacing: 10) {
                Link("申請或管理富果行情金鑰", destination: URL(string: "https://developer.fugle.tw/docs/key/")!)
                    .skinFont(.body(14)).foregroundStyle(skin.color(\.ink)).underline()
                Text("沒有金鑰時顯示每個交易日的開盤與收盤價，收盤後更新。想看盤中即時價，請向富果申請你自己的個人金鑰貼在上方；金鑰只供你本人使用，請勿分享給他人。金鑰只傳送給富果官方 API，且不寫入備份；可用商品與請求額度依你的富果方案而定。")
                    .skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                Link("查看富果行情 API 說明", destination: URL(string: "https://developer.fugle.tw/docs/data/http-api/getting-started/")!)
                    .skinFont(.body(14)).foregroundStyle(skin.color(\.ink)).underline()
            }
            .padding(.vertical, 10)
        }
    }
    private func saveKey() {
        do {
            guard !key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { message = "請先輸入金鑰。"; return }
            try SecureKey.save(key); key = ""; hasKey = true; store.live.restart()
            message = "已存入這台 iPhone 的 Keychain；尚未驗證行情權限。"
        } catch { message = error.localizedDescription }
    }
    private func verify() async {
        await store.refresh(symbols: ["0050"])
        if store.message == nil, let quote = store.quote("0050") { message = "已取得 \(quote.date) \(quote.trial == true ? "試撮價" : "報價")：\(decimal(quote.price)) 元。" }
    }
    private func removeKey() {
        do { try SecureKey.remove(); hasKey = false; store.live.restart(); message = "已移除金鑰。" } catch { message = error.localizedDescription }
    }
}

// MARK: - 備份與雲端

/// 備份與雲端: where the records are kept (the account, synced to the cloud, or this phone only), backup files out and
/// in, and the 復原副本 kept before an import or the first cloud sync, each restorable by merging it back in.
/// Broker statements are imported from 工具箱's 券商持有資料, not repeated here; the 集保 statement PDF has its own row
/// (集保 PDF 匯入), since a 集保 statement covers every broker's 集保 account.
struct BackupView: View {
    /// What a backup holds (`PortfolioStore.export`), in the page's words.
    static let backupSubtitle = "匯出或匯入持有、配息、交易、收藏、到價提醒、成分股紀錄、試算設定、遊戲進度與已取得報價；不含行情金鑰與可重新取得的歷史走勢"
    @EnvironmentObject var store: PortfolioStore
    @ObservedObject private var account = AccountStore.shared
    /// Behind the paywall (`MembershipStore.paywalled`, opened from its 「帳號與資料 › 匯出備份」) the page offers the
    /// account and the export only: no import, no 復原副本, no 集保 PDF 匯入 (whose 「看看會員＋AI」 would lead past it).
    @ObservedObject private var membership = MembershipStore.shared
    @State private var importing = false
    @State private var exportURL: URL?
    @State private var pending: Data?
    @State private var preview: Portfolio?
    @State private var confirmation = false
    @State private var message = ""
    @State private var copies: [RecoveryCopy] = []
    @State private var restoring: RecoveryCopy?
    @State private var restoreMessage = ""
    var body: some View {
        Page {
            ToolPageHeader(code: "BACKUP", title: "備份與雲端", subtitle: "雲端同步、備份檔與復原副本")
            accountCard
            fileSection
            if !membership.paywalled {
                holdingsPDFCard
                recoverySection
            }
        }
        .navigationTitle("備份與雲端").navigationBarTitleDisplayMode(.inline)
        .onAppear { reloadCopies() }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            pending = nil; preview = nil; message = ""
            do { let url = try result.get(); let access = url.startAccessingSecurityScopedResource(); defer { if access { url.stopAccessingSecurityScopedResource() } }; let bytes = try DataChecks.readFile(url); preview = try BackupImport.decode(bytes); pending = bytes } catch { message = error.localizedDescription }
        }
        .confirmationDialog("合併這份備份？", isPresented: $confirmation, titleVisibility: .visible) {
            Button("合併匯入") { importPending() }
            Button("取消", role: .cancel) { }
        }
    }
    /// Signed in: synced on its own. Signed out: on this phone only. Opens 帳號.
    private var accountCard: some View {
        NavigationLink(value: AppRoute.account) {
            HStack(spacing: 12) {
                SkinImage(.pocketIcon).frame(width: 52, height: 52).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text(accountTitle).skinFont(.title(15)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                    Text(accountSubtitle).skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .skinCardSurface()
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("backup-account")
    }
    /// 集保 PDF 匯入: holdings from a 集保 statement PDF, checked row by row before anything is imported.
    private var holdingsPDFCard: some View {
        NavigationLink(value: AppRoute.holdingsPDF) {
            HStack(spacing: 12) {
                SkinImage(.tools).frame(width: 52, height: 52).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    Text("集保 PDF 匯入").skinFont(.title(15)).skinForeground(\.ink).fixedSize(horizontal: false, vertical: true)
                    Text("從集保對帳單讀出 ETF 股數，逐筆確認後匯入持有").skinFont(.body(12)).skinForeground(\.sub)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
            .skinCardSurface()
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("backup-holdings-pdf")
    }
    private var accountTitle: String {
        guard let session = account.session else { return "登入後備份到雲端" }
        return account.phase == .ready ? "已用 \(session.providerName) 登入・自動同步" : "已用 \(session.providerName) 登入・等第一次同步"
    }
    private var accountSubtitle: String {
        account.session == nil ? "未登入時只存在這支手機" : "持有、配息與交易紀錄會備份到你的帳號"
    }
    private var fileSection: some View {
        SkinSection("備份檔", subtitle: Self.backupSubtitle,
                    footer: membership.paywalled ? nil : "匯入會合併紀錄；相同識別碼更新，其他現有紀錄保留。支援目前原生版、舊原生版與 PWA 備份，匯入前保留復原副本。") {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 10) {
                    Button("匯出備份") { exportBackup() }
                        .buttonStyle(SkinButtonStyle(primary: true, horizontal: 12, seed: 31, stretch: true))
                        .accessibilityIdentifier("backup-export")
                    if !membership.paywalled {
                        Button("匯入備份") { importing = true }
                            .buttonStyle(SkinButtonStyle(primary: false, horizontal: 12, seed: 32, stretch: true))
                            .accessibilityIdentifier("backup-import")
                    }
                }
                if let exportURL {
                    ShareLink(item: exportURL) { Text("儲存或分享備份") }
                        .buttonStyle(SkinButtonStyle(primary: false, seed: 33, stretch: true))
                }
                if let preview { previewBlock(preview) }
                if !message.isEmpty {
                    Text(message).skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.vertical, 10)
        }
    }
    private func previewBlock(_ preview: Portfolio) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("預覽").skinFont(.title(15)).skinForeground(\.ink)
            Text("持有 \(preview.holdings.count) 筆・配息 \(preview.dividends.count) 筆・收藏 \(preview.favorites.count) 檔・投入成本 $\(money(preview.cost))")
                .skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            Button("確認合併匯入") { confirmation = true }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 34))
                .accessibilityIdentifier("backup-confirm-import")
        }
    }
    private var recoverySection: some View {
        SkinSection("復原副本", subtitle: "匯入或第一次雲端同步前自動留下的資料，最新的在前（最多 \(RecoveryCopies.cap) 份）",
                    footer: restoreMessage.isEmpty ? nil : restoreMessage) {
            if copies.isEmpty {
                Text("目前沒有復原副本").skinFont(.body(14)).skinForeground(\.sub).padding(.vertical, 12)
                    .accessibilityIdentifier("backup-recovery-empty")
            } else {
                ForEach(copies.indices, id: \.self) { i in
                    if i > 0 { SkinDivider(seed: UInt64(i)) }
                    copyRow(copies[i])
                }
            }
        }
        .confirmationDialog("合併還原這份復原副本？", isPresented: Binding(get: { restoring != nil }, set: { if !$0 { restoring = nil } }),
                            titleVisibility: .visible, presenting: restoring) { copy in
            Button("合併還原") { restore(copy) }
            Button("取消", role: .cancel) { }
        } message: { copy in
            Text(RecoveryCopies.confirmMessage(copy))
        }
    }
    private func copyRow(_ copy: RecoveryCopy) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                SkinTag(copy.label)
                Text(RecoveryCopies.dateText(copy.date)).skinFont(.mono(12)).skinForeground(\.sub)
            }
            Text(RecoveryCopies.summary(copy.counts)).skinFont(.body(13)).skinForeground(\.ink)
            HStack(spacing: 10) {
                Button("合併還原") { restoring = copy }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: 41))
                ShareLink(item: copy.url) { Text("分享") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: 42))
            }
        }
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .contain)
    }
    private func exportBackup() {
        do { exportURL = try store.export(); message = "已建立備份檔，可用下方按鈕儲存或分享。" } catch { message = error.localizedDescription }
    }
    private func importPending() {
        guard let pending else { return }
        do {
            message = try store.importBackup(pending).message
            preview = nil; self.pending = nil
            reloadCopies()
        } catch { message = error.localizedDescription }
    }
    /// 合併還原: the copy merged back in like a backup file; what is here now is saved as a new copy first.
    private func restore(_ copy: RecoveryCopy) {
        do { restoreMessage = try store.restoreRecovery(copy).message } catch { restoreMessage = error.localizedDescription }
        restoring = nil
        reloadCopies()
    }
    private func reloadCopies() { copies = store.recoveryCopies(limit: RecoveryCopies.cap) }
}
