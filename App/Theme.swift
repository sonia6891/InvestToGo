import SwiftUI
import Charts
import UIKit

enum Palette {
    // Text, surfaces, actions and gains/losses follow the chosen skin (SkinStore), so every screen shares its look.
    private static var skin: Skin { SkinStore.current }
    static var blue: Color { skin.lightText ? Color(rgb: skin.colors.accent) : Color(rgb: skin.colors.ink) }
    static var deepBlue: Color { blue }
    static var ink: Color { Color(rgb: skin.colors.ink) }
    static var muted: Color { Color(rgb: skin.colors.sub) }
    static var background: Color { Color(rgb: skin.colors.page) }
    static var card: Color { Color(rgb: skin.colors.card) }
    static var cardSoft: Color { Color(rgb: skin.colors.line) }
    static var line: Color { Color(rgb: skin.colors.line) }
    static let teal = Color(red: 0.07, green: 0.70, blue: 0.77)
    static let red = Color(red: 0.90, green: 0.22, blue: 0.27)
    static let green = Color(red: 0.05, green: 0.62, blue: 0.42)
    static let orange = Color(red: 1.0, green: 0.58, blue: 0.10)
    static let pink = Color(red: 0.93, green: 0.33, blue: 0.52)
    static let purple = Color(red: 0.49, green: 0.33, blue: 0.96)
    // Taiwan convention: gains red, losses green (TrendRole).
    static var up: Color { Color(rgb: skin.colors.up) }
    static var down: Color { Color(rgb: skin.colors.down) }
    /// Lighter versions for text on the dark hero panel.
    static let heroUp = Color(red: 1.0, green: 0.82, blue: 0.83)
    static let heroDown = Color(red: 0.77, green: 0.97, blue: 0.83)
    static func trend(_ value: Double) -> Color {
        switch TrendRole(value) { case .up: return up; case .down: return down; case .flat: return muted }
    }
    static func status(_ value: DividendStatus) -> Color { switch value { case .paid: return green; case .announced: return blue; case .estimated: return pink } }
    /// The hero panel: the skin's matte body colour, so white hero text keeps its contrast on every skin.
    static var hero: LinearGradient { LinearGradient(colors: [Color(rgb: skin.matte2), Color(rgb: skin.matte)], startPoint: .topLeading, endPoint: .bottomTrailing) }
    static var page: LinearGradient { LinearGradient(colors: [background, background], startPoint: .top, endPoint: .bottom) }
    /// Allocation groups shown in the design's legends.
    static func theme(_ value: String) -> Color { switch value { case "市值型": return blue; case "高股息": return purple; case "產業主題": return teal; default: return orange } }
    static var series: [Color] { [Color(red: 0.12, green: 0.42, blue: 1.0), pink, teal, orange, purple, green, Color(red: 0.54, green: 0.63, blue: 0.77)] }
}
extension Color {
    init(light: UIColor, dark: UIColor) { self.init(uiColor: UIColor { $0.userInterfaceStyle == .dark ? dark : light }) }
}


extension Fund {
    var isActive: Bool { id.hasSuffix("A") || name.contains("主動") || (fundType ?? "").contains("主動") }
    var managementStyle: String { isActive ? "主動式" : "被動式" }
    var marketName: String { market == "TPEx" ? "上櫃" : (market == "TWSE" ? "上市" : "上市櫃") }
    var assetClass: String {
        let type = fundType ?? ""
        if type.contains("債") || name.contains("債") { return "債券" }
        if type.contains("槓桿") || strategy == .risk { return "槓桿／反向" }
        if type.contains("期貨") { return "期貨" }
        if type.contains("國外") { return "海外股票" }
        if type.contains("國內") { return "台股" }
        return "其他"
    }
    static let assetClasses = ["台股", "海外股票", "債券", "槓桿／反向", "期貨", "其他"]
    private func matches(_ pattern: String, in text: String? = nil) -> Bool { (text ?? name).range(of: pattern, options: .regularExpression) != nil }
    /// The design's filter vocabulary, from the official fund type and the fund name.
    var assetKind: String {
        let type = fundType ?? ""
        if type.contains("債") || name.contains("債") { return "債券" }
        if type.contains("期貨") || matches("黃金|原油|白銀|黃豆|小麥|商品|石油") { return "商品" }
        return "股票"
    }
    var structure: String {
        if matches("正2|槓桿|2X") || id.hasSuffix("L") { return "槓桿型" }
        if matches("反1|反向|-1") || id.hasSuffix("R") { return "反向型" }
        return "一般型"
    }
    /// A bond ETF whose sale is free of the securities transaction tax (SellCosts): 證券交易稅條例 第2-1條 stops it only
    /// for bond 指數股票型基金 and leaves leveraged and inverse ones out (law.moj.gov.tw pcode G0340078, read
    /// 2026-12-17), so 00680L, 00681R and the actively managed 00980D–00987D pay 0.1%.
    var taxExemptBond: Bool { assetKind == "債券" && structure == "一般型" && !isActive }
    var industry: String? {
        guard assetKind == "股票" else { return nil }
        if matches("半導體|科技|電子|5G|AI|晶片|IC|通訊|網通|資安|雲端|電動車|機器人|元宇宙|智能|創新|未來|數位|網路") { return "科技" }
        if matches("金融|銀行|保險|證券") { return "金融" }
        if matches("航運|鋼鐵|塑化|水泥|營建|綠能|電池|原物料|能源|基建|公用|不動產|REIT|生技|醫療|消費|汽車|工業") { return "傳產" }
        return "跨產業"
    }
    var region: String {
        let type = fundType ?? "", text = name + " " + (fullName ?? "")
        if type.contains("國內") { return "台灣" }
        if matches("美國|美股|美債|標普|S&P|那斯達克|NASDAQ|道瓊|費城|美元|美", in: text) { return "美國" }
        if matches("日本|日經|東證", in: text) { return "日本" }
        if matches("中國|滬深|上證|A50|恒生|香港|中概|深證", in: text) { return "中國／香港" }
        if matches("印度", in: text) { return "印度" }
        if matches("歐洲|德國|歐盟|英國", in: text) { return "歐洲" }
        if matches("越南|東協|新興", in: text) { return "新興市場" }
        if matches("全球|世界|已開發", in: text) { return "全球" }
        return type.contains("國外") ? "其他海外" : "台灣"
    }
    var theme: String {
        if strategy == .income || matches("高股息|高息|優息|股利") { return "高股息" }
        if strategy == .saving || matches("台灣50|台50|中型100|市值|MSCI台灣|摩台|富櫃50|臺灣50|台灣領袖") { return "市值型" }
        if matches("半導體|科技|電動車|5G|AI|晶片|IC|通訊|網通|資安|雲端|生技|醫療|金融|綠能|電池|元宇宙|機器人|航運|創新|智能|電子|未來|ESG|永續") { return "產業主題" }
        return "其他"
    }
    var managementType: String { isActive ? "主動型" : "被動型" }
    /// Fund house, read from the start of the fund's name.
    var issuer: String? {
        let houses = [("華南永昌", "華南永昌投信"), ("第一金", "第一金投信"), ("大華銀", "大華銀投信"), ("富蘭克林", "富蘭克林華美投信"), ("FT", "富蘭克林華美投信"), ("中國信託", "中國信託投信"), ("中信", "中國信託投信"), ("貝萊德", "貝萊德投信"), ("聯博", "聯博投信"), ("野村", "野村投信"), ("摩根", "摩根投信"), ("安聯", "安聯投信"), ("匯豐", "匯豐中華投信"), ("街口", "街口投信"), ("元大", "元大投信"), ("富邦", "富邦投信"), ("國泰", "國泰投信"), ("群益", "群益投信"), ("復華", "復華投信"), ("永豐", "永豐投信"), ("凱基", "凱基投信"), ("統一", "統一投信"), ("兆豐", "兆豐投信"), ("新光", "新光投信"), ("台新", "台新投信"), ("玉山", "玉山投信"), ("中租", "中租投信"), ("保德信", "保德信投信"), ("瀚亞", "瀚亞投信"), ("路博邁", "路博邁投信")]
        for text in [fullName ?? "", name] {
            var trimmed = text
            for prefix in ["主動", "期"] where trimmed.hasPrefix(prefix) { trimmed.removeFirst(prefix.count) }
            if let hit = houses.first(where: { trimmed.hasPrefix($0.0) }) { return hit.1 }
        }
        return nil
    }
    /// Rough risk label by asset type, following the funds' RR convention: equity about RR4 (中高), leveraged or
    /// inverse RR5 (高), bonds RR2–RR3. The prospectus has the real level.
    var riskLevel: String {
        switch assetClass {
        case "槓桿／反向", "期貨": return "高"
        case "債券": return "中"
        default: return "中高"
        }
    }
    var riskSentence: String {
        switch riskLevel {
        case "高": return "槓桿或期貨部位使波動放大，屬高風險。"
        case "中": return "以債券為主，價格仍受利率影響，屬中度風險。"
        default: return "股價波動直接反映在淨值，屬中高風險。"
        }
    }
}
extension Quote {
    var changeAmount: Double? {
        if let change { return change }
        guard let percent = changePercent, percent > -100 else { return nil }
        return price * percent / (100 + percent)
    }
}
extension PortfolioStore {
    func name(for symbol: String) -> String {
        funds.first { $0.id == symbol }?.name ?? data.holdings.first { $0.symbol == symbol }?.name ?? symbol
    }
}

/// 資產總覽's 報酬與配息. `realized` and `soldCost` come from the 賣出 in the trade log (`RealizedGains`); with nothing
/// sold every figure is the holdings' own.
struct PortfolioSummary {
    let cost: Double
    let marketValue: Double?
    let paidTotal: Double
    let monthPaid: Double
    let monthPending: Double
    let symbolCount: Int
    /// 已實現損益: what the 賣出 made over the cost of the shares sold.
    let realized: Double
    /// The cost of the shares sold.
    let soldCost: Double
    let sells: Int
    init(_ data: Portfolio, month: Date = Date(), marketValue: Double?) {
        let inMonth = data.dividends.filter { Calendar.phone.isDate($0.date, equalTo: month, toGranularity: .month) }
        cost = data.cost
        self.marketValue = marketValue
        paidTotal = data.dividends.filter { $0.status == .paid }.reduce(0) { $0 + $1.amount }
        monthPaid = inMonth.filter { $0.status == .paid }.reduce(0) { $0 + $1.amount }
        monthPending = inMonth.filter { $0.status != .paid }.reduce(0) { $0 + $1.amount }
        symbolCount = Set(data.holdings.map(\.symbol)).count
        let gains = RealizedGains.of(holdings: data.holdings, trades: data.trades ?? [])
        realized = gains.realized
        soldCost = gains.soldCost
        sells = gains.sells
    }
    var unrealized: Double? { marketValue.map { $0 - cost } }
    var unrealizedPercent: Double? {
        guard let unrealized, cost > 0 else { return nil }
        return unrealized / cost * 100
    }
    /// On the cost of the shares sold, in percent.
    var realizedPercent: Double? { soldCost > 0 ? realized / soldCost * 100 : nil }
    /// 累計投入成本: the cost of the holdings now and of the shares sold.
    var investedCost: Double { cost + soldCost }
    /// 含息總報酬: 未實現 + 已實現 + 已領配息, on 累計投入成本.
    var totalReturn: Double? { unrealized.map { $0 + realized + paidTotal } }
    var totalReturnPercent: Double? {
        guard let totalReturn, investedCost > 0 else { return nil }
        return totalReturn / investedCost * 100
    }
}

struct ValuePoint: Identifiable {
    let date: Date
    let value: Double
    var id: Date { date }
}
enum ChartRange: String, CaseIterable, Identifiable {
    case week = "1週", month = "1月", quarter = "3月", year = "1年", threeYears = "3年", fiveYears = "5年", all = "全部"
    var id: String { rawValue }
    func start(from end: Date) -> Date? {
        let calendar = Calendar.phone
        switch self {
        case .week: return calendar.date(byAdding: .day, value: -7, to: end)
        case .month: return calendar.date(byAdding: .month, value: -1, to: end)
        case .quarter: return calendar.date(byAdding: .month, value: -3, to: end)
        case .year: return calendar.date(byAdding: .year, value: -1, to: end)
        case .threeYears: return calendar.date(byAdding: .year, value: -3, to: end)
        case .fiveYears: return calendar.date(byAdding: .year, value: -5, to: end)
        case .all: return nil
        }
    }
}
enum TrendMath {
    private static let parser: DateFormatter = {
        let formatter = DateFormatter(); formatter.locale = Locale(identifier: "en_US_POSIX"); formatter.timeZone = TimeZone(identifier: "Asia/Taipei"); formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }()
    static func points(_ history: PriceHistory) -> [ValuePoint] {
        history.points.compactMap { point in parser.date(from: point.date).map { ValuePoint(date: $0, value: point.close) } }
    }
    /// Current share counts valued at each adjusted close. Only days on which every held ETF has a price are kept,
    /// and nothing is shown unless every holding has a TWD quote and a stored history.
    static func portfolio(_ data: Portfolio) -> [ValuePoint] {
        var shares: [String: Double] = [:]
        for holding in data.holdings { shares[holding.symbol, default: 0] += holding.shares }
        guard !shares.isEmpty else { return [] }
        var totals: [String: Double] = [:]
        var counts: [String: Int] = [:]
        for (symbol, quantity) in shares {
            guard data.quotes[symbol]?.isTWD == true, let history = data.histories?[symbol] else { return [] }
            for point in history.points {
                totals[point.date, default: 0] += quantity * point.close
                counts[point.date, default: 0] += 1
            }
        }
        var result: [ValuePoint] = []
        for (day, value) in totals where counts[day] == shares.count {
            if let date = parser.date(from: day) { result.append(ValuePoint(date: date, value: value)) }
        }
        return result.sorted { $0.date < $1.date }
    }
    static func slice(_ points: [ValuePoint], _ range: ChartRange) -> [ValuePoint] {
        guard let last = points.last, let start = range.start(from: last.date) else { return points }
        return points.filter { $0.date >= start }
    }
}

/// The older screens' card, now drawn as the skin's card (`SkinCardSurface`, as `SkinCard`): its text defaults to the
/// skin's body font and ink. New screens use `SkinCard` or `SkinSection`.
struct Card<Content: View>: View {
    @Environment(\.skin) private var skin
    var padding: CGFloat
    let content: Content
    init(padding: CGFloat = 18, @ViewBuilder content: () -> Content) {
        self.padding = padding; self.content = content()
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .skinFont(.body(15))
            .foregroundStyle(skin.color(\.ink))
            .padding(padding)
            .frame(maxWidth: .infinity, alignment: .leading)
            .skinCardSurface()
    }
}
struct Page<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) { content }
                .padding(.horizontal, 16).padding(.top, 8).padding(.bottom, 28)
        }
        .scrollDismissesKeyboard(.interactively)
        .modifier(ReportsScrollTop())
        .background { Palette.page.ignoresSafeArea() }
    }
}
/// A section title in the skin's title font, after the skin's small mark (`SkinHeadingMark`).
struct SectionHeading: View {
    @Environment(\.skin) private var skin
    let title: String
    var subtitle: String?
    init(title: String, subtitle: String? = nil) { self.title = title; self.subtitle = subtitle }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack(spacing: 8) {
                SkinHeadingMark()
                Text(title).skinFont(.title(16)).foregroundStyle(skin.color(\.ink))
            }
            if let subtitle { Text(subtitle).skinFont(.body(12)).foregroundStyle(skin.color(\.sub)) }
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}
struct StatusPill: View {
    let status: DividendStatus
    var body: some View {
        HStack(spacing: 4) {
            Circle().fill(Palette.status(status)).frame(width: 6, height: 6)
            Text(status.rawValue).font(.caption2.bold())
        }
        .padding(.horizontal, 8).padding(.vertical, 4)
        .foregroundStyle(Palette.status(status))
        .background(Palette.status(status).opacity(0.12), in: Capsule())
    }
}
/// One of the design's illustrations, scaled to fit a square; decorative, so hidden from VoiceOver. The pre-skin
/// picture names (the old Art set, whose plastic-looking pictures were removed on 2026-12-09) are drawn as the
/// current skin's picture of the same role (`skinRole`); any other name shows the asset of that name.
struct Artwork: View {
    let name: String
    var size: CGFloat
    init(name: String, size: CGFloat = 56) { self.name = name; self.size = size }
    var body: some View {
        picture
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
    @ViewBuilder private var picture: some View {
        if let role = Self.skinRole(name) {
            SkinImage(role)
        } else {
            Image(name).resizable().interpolation(.high).scaledToFit()
        }
    }
    /// The skin picture that stands in for a legacy Art name. Neighbours in the lobby's row (the bulb for 通知中心,
    /// the calendar for 怪獸月報) get different roles from the skin objects beside them (徽章, 鈴鐺, 皇冠), and the
    /// strategy pictures get no crown or anything else that reads as "better".
    static func skinRole(_ name: String) -> SkinArtName? {
        switch name {
        case "div-coins", "div-paid", "cat-income": return .dividends
        case "div-calendar", "div-pending": return .pocket
        case "div-confirm", "cat-saving": return .pocketIcon
        case "misc-bulb", "tool-compare", "tool-exposure": return .find
        case "tool-compound", "tool-dca": return .calc
        case "tool-goal": return .goal
        case "tool-alerts": return .reminder
        case "tool-backup", "tool-broker": return .tools
        case "cat-risk": return .badge
        default: return nil
        }
    }
}
/// "▲ +1.20 (+0.65%)" in the Taiwan colours (gains red, losses green, `Palette.trend`); nothing is invented when the
/// quote has no change data.
struct QuoteChange: View {
    let quote: Quote?
    var font: Font = .caption
    var body: some View {
        if let quote, quote.trial == true {
            Text("試撮 \(quote.changePercent.map(percentText) ?? "")").font(font.weight(.semibold)).monospacedDigit().lineLimit(1).foregroundStyle(Palette.muted)
        } else if let quote, let percent = quote.changePercent {
            let arrow = percent > 0 ? "▲" : (percent < 0 ? "▼" : "－")
            let amount = quote.changeAmount.map { signed($0, priceText) } ?? ""
            Text("\(arrow) \(amount) (\(percentText(percent)))")
                .font(font.weight(.semibold)).monospacedDigit().lineLimit(1)
                .foregroundStyle(Palette.trend(percent))
        } else {
            Text(quote == nil ? "未取得報價" : "無漲跌資料").font(font).foregroundStyle(Palette.muted)
        }
    }
}
/// The older screens' segment switch by index, drawn as the skin's `SkinSegmented`: `pill` segments (`filled` marks
/// the chosen one in the skin's strong colour), or underlined tabs without `pill`. Each segment's accessibility label
/// is its title, as before.
struct SegmentBar: View {
    let items: [String]
    @Binding var selection: Int
    var pill: Bool
    var filled: Bool
    var icons: [String]?
    init(items: [String], selection: Binding<Int>, pill: Bool = false, filled: Bool = false, icons: [String]? = nil) {
        self.items = items; _selection = selection; self.pill = pill; self.filled = filled; self.icons = icons
    }
    private var look: SkinSegmentedLook { pill ? (filled ? .filled : .plain) : .tabs }
    var body: some View {
        SkinSegmented(items, selection: $selection, look: look, icons: icons)
    }
}
struct RangeChips: View {
    let options: [ChartRange]
    @Binding var selection: ChartRange
    var body: some View {
        HStack(spacing: 4) {
            ForEach(options) { option in
                Button { selection = option } label: {
                    Text(option.rawValue).font(.caption.weight(.semibold))
                        .frame(maxWidth: .infinity).padding(.vertical, 6)
                        .foregroundStyle(selection == option ? .white : Palette.ink)
                        .background(selection == option ? Palette.blue : Palette.card, in: Capsule())
                }.buttonStyle(.plain)
            }
        }
    }
}
struct ValueChart: View {
    let points: [ValuePoint]
    var showAxes = false
    var height: CGFloat = 150
    var tint: Color = Palette.blue
    var body: some View {
        let values = points.map(\.value)
        let low = values.min() ?? 0
        let high = values.max() ?? 1
        let pad = max((high - low) * 0.12, abs(high) * 0.002, 0.01)
        let base = low - pad
        Chart(points) { point in
            AreaMark(x: .value("日期", point.date), yStart: .value("基準", base), yEnd: .value("數值", point.value))
                .foregroundStyle(LinearGradient(colors: [tint.opacity(0.26), tint.opacity(0.02)], startPoint: .top, endPoint: .bottom))
                .interpolationMethod(.monotone)
            LineMark(x: .value("日期", point.date), y: .value("數值", point.value))
                .foregroundStyle(tint)
                .lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round))
                .interpolationMethod(.monotone)
        }
        .chartYScale(domain: base...(high + pad))
        .chartXAxis(showAxes ? .automatic : .hidden)
        .chartYAxis(showAxes ? .automatic : .hidden)
        .frame(height: height)
    }
}
struct StatTile: View {
    let title: String
    let value: String
    var icon: String? = nil
    var tint: Color = Palette.blue
    /// An illustration (`Artwork` name, drawn in the current skin), shown instead of `icon`.
    var art: String? = nil
    var body: some View {
        HStack(spacing: 10) {
            if let art {
                Artwork(name: art, size: 40).frame(width: 46, height: 46).background(tint.opacity(0.1), in: Circle())
            } else if let icon {
                Image(systemName: icon).font(.headline).foregroundStyle(.white)
                    .frame(width: 36, height: 36).background(tint.gradient, in: Circle())
            }
            VStack(alignment: .leading, spacing: 5) {
                Text(title).font(.caption).foregroundStyle(Palette.muted)
                Text(value).font(.title3.bold()).monospacedDigit().foregroundStyle(Palette.ink).minimumScaleFactor(0.6).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Palette.card, in: RoundedRectangle(cornerRadius: 18))
        .shadow(color: Palette.blue.opacity(0.06), radius: 10, y: 3)
    }
}
struct ToolRow: View {
    let title: String
    let subtitle: String
    let icon: String
    var body: some View {
        HStack(spacing: 13) {
            Image(systemName: icon).font(.title3).foregroundStyle(Palette.blue)
                .frame(width: 42, height: 42).background(Palette.blue.opacity(0.08), in: RoundedRectangle(cornerRadius: 12))
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.headline).foregroundStyle(Palette.ink)
                Text(subtitle).font(.caption).foregroundStyle(Palette.muted)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").font(.caption).foregroundStyle(Palette.muted)
        }.padding(.vertical, 8)
    }
}
/// The older screens' full-width main action label, drawn as the skin's primary button (`SkinButtonChrome`). It is a
/// label: put it in a `Button` or `NavigationLink` with `.buttonStyle(.plain)` (or `PressableStyle`), as before.
struct PrimaryButtonLabel: View {
    let title: String
    var icon: String
    init(title: String, icon: String = "plus") { self.title = title; self.icon = icon }
    var body: some View {
        SkinButtonChrome(primary: true, seed: SkinSeed.of(title), stretch: true) {
            Label(title, systemImage: icon)
        }
    }
}

/* Components for the template set: date boxes, accent rows, donut and bar lists. */
struct DateBox: View {
    let date: Date
    var body: some View {
        VStack(spacing: 1) {
            Text(monthDay(date)).font(.subheadline.bold()).monospacedDigit().foregroundStyle(Palette.blue)
            Text(weekdayText(date)).font(.caption2).foregroundStyle(Palette.muted)
        }
        .frame(width: 50).padding(.vertical, 5)
        .background(Palette.blue.opacity(0.09), in: RoundedRectangle(cornerRadius: 12))
    }
}
struct AccentRow: ViewModifier {
    let color: Color
    func body(content: Content) -> some View {
        content
            .padding(.vertical, 12).padding(.leading, 18).padding(.trailing, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(alignment: .leading) { Capsule().fill(color).frame(width: 4).padding(.vertical, 10) }
            .background(Palette.card)
            .clipShape(RoundedRectangle(cornerRadius: 16))
            .shadow(color: Palette.blue.opacity(0.06), radius: 8, y: 3)
    }
}
extension View {
    func accentRow(_ color: Color) -> some View { modifier(AccentRow(color: color)) }
    /// Room for the game bottom bar, which floats over every screen above the lobby. An inset on the navigation stack
    /// does not reach pushed screens, so every destination adds it.
    func gameBarSpace() -> some View { safeAreaInset(edge: .bottom) { Color.clear.frame(height: GameBottomBar.height + GameBottomBar.fade) } }
}
struct Slice: Identifiable {
    let label: String
    let amount: Double
    let color: Color
    var id: String { label }
}
func makeSlices<T>(_ items: [T], key: (T) -> String, value: (T) -> Double) -> [Slice] {
    var totals: [String: Double] = [:]
    for item in items { totals[key(item), default: 0] += value(item) }
    return totals.filter { $0.value > 0 }.sorted { $0.value > $1.value }.enumerated().map { Slice(label: $0.element.key, amount: $0.element.value, color: Palette.series[$0.offset % Palette.series.count]) }
}
struct DonutChart: View {
    let slices: [Slice]
    var center: (title: String, value: String)? = nil
    var showAmounts = false
    var hidden = false
    var body: some View {
        let total = max(slices.reduce(0.0) { $0 + $1.amount }, 0.000001)
        HStack(spacing: 14) {
            Chart(slices) { slice in
                SectorMark(angle: .value("金額", slice.amount), innerRadius: .ratio(0.68), angularInset: 1.5)
                    .foregroundStyle(slice.color)
                    .cornerRadius(3)
            }
            .chartLegend(.hidden)
            .frame(width: 118, height: 118)
            .overlay {
                if let center {
                    VStack(spacing: 1) {
                        Text(center.title).font(.caption2).foregroundStyle(Palette.muted)
                        Text(center.value).font(.subheadline.bold()).monospacedDigit().foregroundStyle(Palette.ink).minimumScaleFactor(0.6).lineLimit(1)
                    }.frame(width: 74)
                }
            }
            VStack(alignment: .leading, spacing: 9) {
                ForEach(slices) { slice in
                    HStack(spacing: 6) {
                        Circle().fill(slice.color).frame(width: 9, height: 9)
                        Text(slice.label).font(.subheadline).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.8)
                        Spacer(minLength: 4)
                        Text("\(decimal(slice.amount / total * 100))%").font(showAmounts ? .caption : .subheadline.bold()).monospacedDigit().foregroundStyle(showAmounts ? Palette.muted : Palette.ink)
                        if showAmounts { Text(shown(money(slice.amount), hidden: hidden)).font(.subheadline.bold()).monospacedDigit().foregroundStyle(Palette.ink) }
                    }
                }
            }
        }
    }
}
struct BarList: View {
    let slices: [Slice]
    var body: some View {
        let total = max(slices.reduce(0.0) { $0 + $1.amount }, 0.000001)
        VStack(spacing: 10) {
            ForEach(slices) { slice in
                HStack(spacing: 10) {
                    Text(slice.label).font(.caption.bold()).foregroundStyle(Palette.ink).frame(width: 76, alignment: .leading).lineLimit(1)
                    GeometryReader { proxy in
                        ZStack(alignment: .leading) {
                            Capsule().fill(Palette.blue.opacity(0.1))
                            Capsule().fill(slice.color).frame(width: proxy.size.width * slice.amount / total)
                        }
                    }.frame(height: 7)
                    Text("\(decimal(slice.amount / total * 100))%").font(.caption.bold()).monospacedDigit().foregroundStyle(Palette.ink).frame(width: 52, alignment: .trailing)
                }
            }
        }
    }
}
struct NumberedHeading: View {
    let number: Int
    let title: String
    var body: some View {
        HStack(spacing: 8) {
            Text("\(number)").font(.caption.bold()).foregroundStyle(.white).frame(width: 22, height: 22).background(Palette.blue, in: Circle())
            Text(title).font(.headline).foregroundStyle(Palette.ink)
        }
    }
}
/// Small pill in a chosen colour, e.g. a status or a market label.
struct TintPill: View {
    let title: String
    var color: Color = Palette.blue
    var body: some View {
        Text(title).font(.caption2.bold()).lineLimit(1)
            .padding(.horizontal, 8).padding(.vertical, 4)
            .foregroundStyle(color)
            .background(color.opacity(0.12), in: RoundedRectangle(cornerRadius: 7))
    }
}
/// A labelled number field with a unit, as in the design's forms.
struct FieldRow<Field: View>: View {
    let title: String
    var bar = false
    @ViewBuilder var field: Field
    var body: some View {
        HStack(spacing: 10) {
            HStack(spacing: 7) {
                if bar { Capsule().fill(Palette.blue).frame(width: 3, height: 14) }
                Text(title).font(.subheadline.weight(.semibold)).foregroundStyle(Palette.ink).lineLimit(2)
            }.frame(width: 118, alignment: .leading)
            field
                .padding(.horizontal, 10).padding(.vertical, 10)
                .background(Palette.cardSoft, in: RoundedRectangle(cornerRadius: 12))
        }
        .padding(.vertical, 4)
    }
}
struct UnitField: View {
    let placeholder: String
    @Binding var text: String
    let unit: String
    var identifier: String? = nil
    var body: some View {
        HStack(spacing: 6) {
            TextField(placeholder, text: $text).keyboardType(.decimalPad).monospacedDigit()
                .accessibilityIdentifier(identifier ?? placeholder)
            if !unit.isEmpty { Text(unit).font(.caption).foregroundStyle(Palette.muted) }
        }
    }
}
