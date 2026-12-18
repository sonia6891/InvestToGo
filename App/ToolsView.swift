import SwiftUI
import UniformTypeIdentifiers
import UserNotifications

/// 工具箱 (spec 5.9): two columns of cards, each with the skin's own object; the last, 會員・換膚, in the main colour.
/// The older calculators follow in a plain list.
struct ToolsView: View {
    @Environment(\.skin) private var skin
    private let tiles: [(art: SkinArtName, title: String, subtitle: String, route: AppRoute, id: String)] = [
        (.calc, "定期定額試算", "每月投多少，十年後多少", .calculator, "tool-dca"),
        (.fees, "費用比較", "內扣、費用一次看", .comparison, "tool-fees"),
        (.pocketIcon, "券商匯入", "CSV 帶進口袋", .broker, "tool-broker"),
        (.reminder, "除息提醒", "入帳、除息前通知你", .reminders, "tool-reminders"),
        (.goal, "存錢目標", "離目標還差多少", .goal, "tool-goal"),
        (.crown, "會員・外觀主題", ThemeCount.phrase, .member, "tool-member"),
    ]
    private let more: [(title: String, subtitle: String, route: AppRoute, id: String, member: Bool)] = [
        ("ETF 組合試算", "3、5、10 年資產預估", .combo, "tool-combo", false),
        ("股息複利", "配息再投入試算", .plan, "tool-plan", false),
        ("持股透視", "成分與集中度", .exposure, "tool-exposure", false),
        ("通知中心", "配息、除息與 App 消息", .notices, "tool-notices", false),
        ("存錢目標反推", "目標金額換算每月投入", .goalPlanner, "tool-goal-planner", true),
        ("回測", "幾年前開始每月投，現在是多少", .backtest, "tool-backtest", true),
        ("主動式追蹤", "主動式 ETF 新增、剔除了哪些持股", .activeTracking, "tool-active-tracking", true),
        ("到價提醒", "檢查報價時，到了設定價格就通知你", .priceAlerts, "tool-price-alerts", true),
        ("口袋月報／年報", "把領息和存股紀錄做成分享卡", .report, "tool-report", true),
        ("備份資料", "匯出／匯入", .backup, "tool-backup", false),
    ]

    var body: some View {
        Page {
            VStack(alignment: .leading, spacing: 6) {
                Text("TOOLS").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                Text("工具箱").skinFont(.title(34)).skinForeground(\.ink)
            }
            .enterStagger(0)
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)], spacing: 12) {
                ForEach(tiles.indices, id: \.self) { i in tile(tiles[i], highlight: i == tiles.count - 1) }
            }
            .enterStagger(1)
            Text("更多工具").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub).padding(.top, 6)
                .enterStagger(2)
            SkinCard {
                VStack(spacing: 0) {
                    ForEach(more.indices, id: \.self) { i in
                        NavigationLink(value: more[i].route) {
                            HStack(spacing: 10) {
                                VStack(alignment: .leading, spacing: 2) {
                                    HStack(spacing: 6) {
                                        Text(more[i].title).skinFont(.title(15)).skinForeground(\.ink)
                                        if more[i].member { MemberCrown().frame(width: 18, height: 18) }
                                    }
                                    Text(more[i].subtitle).skinFont(.body(12)).skinForeground(\.sub)
                                }
                                Spacer(minLength: 0)
                                Text("›").skinFont(.title(18)).skinForeground(\.sub).accessibilityHidden(true)
                            }
                            .padding(.vertical, 10).frame(minHeight: 44).contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier(more[i].id)
                        if i < more.count - 1 { Rectangle().fill(skin.color(\.line)).frame(height: 1) }
                    }
                }
            }
            Text("試算結果會隨假設條件改變，無法保證未來報酬。比較與透視則使用已取得的資料。").skinFont(.body(12)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
        }
        .toolbar(.hidden, for: .navigationBar)
    }

    private func tile(_ item: (art: SkinArtName, title: String, subtitle: String, route: AppRoute, id: String), highlight: Bool) -> some View {
        NavigationLink(value: item.route) {
            VStack(alignment: .leading, spacing: 2) {
                SkinImage(item.art).frame(width: 96, height: 96).padding(.leading, -8).accessibilityHidden(true)
                Text(item.title).skinFont(.title(15)).lineLimit(2).minimumScaleFactor(0.8)
                Text(item.subtitle).skinFont(.body(11)).opacity(0.8).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
            }
            .foregroundStyle(highlight ? skin.onFill(skin.colors.accent) : skin.color(\.ink))
            .padding(.horizontal, 14).padding(.top, 6).padding(.bottom, 14)
            .frame(maxWidth: .infinity, minHeight: 172, alignment: .topLeading)
            .background(ToolTileBackground(highlight: highlight))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier(item.id)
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
            RoundedRectangle(cornerRadius: 22).fill(fill)
        case .pixelBlock:
            Rectangle().fill(fill).hardShadow(skin.extra(2, or: \.line))
        case .paperStitch:
            RoundedRectangle(cornerRadius: 14).fill(fill).paperShadow()
                .overlay(StitchSeam(color: highlight ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 14, inset: 6, lineWidth: 1.5))
        case .sketchBox:
            SketchBoxShape(seed: highlight ? 5 : 9, overshoot: false).fill(highlight ? skin.color(\.accent) : skin.color(\.page))
                .overlay(SketchBoxShape(seed: highlight ? 5 : 9).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)))
        }
    }
}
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
        let from = DataChecks.day(Calendar.current.date(byAdding: .year, value: -1, to: Date()) ?? Date())
        guard let first = history.points.first, first.date <= from else { return nil }
        var sliced = history; sliced.points = history.points.filter { $0.date >= from }
        guard sliced.points.count >= 20, let stats = try? PerformanceStats(sliced) else { return nil }
        return (stats.change, stats.volatility)
    }
    /// Past-year official distributions per unit divided by the latest price.
    func trailingYield(_ symbol: String) -> Double? {
        guard let price = data.quotes[symbol]?.price, price > 0, let amount = official.trailingAmount(symbol) else { return nil }
        return amount / price * 100
    }
}
struct ComparisonView: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var pair = 0
    @State private var busy = false
    @State private var error: String?
    private let colors: [[Color]] = [[Color(red: 0.37, green: 0.64, blue: 1), Palette.blue], [Color(red: 1, green: 0.55, blue: 0.71), Palette.pink], [Color(red: 0.71, green: 0.59, blue: 1), Palette.purple]]
    var body: some View {
        let symbols = ComparisonDefaults.symbols(store.data.comparison)
        let pairs = [(0, 1), (0, 2), (1, 2)].filter { $0.1 < symbols.count }
        let missing = symbols.filter { store.yearStats($0) == nil }
        Page {
            HStack(spacing: 8) { ForEach(0..<3, id: \.self) { chip($0, symbols: symbols) } }
            Card(padding: 12) {
                VStack(spacing: 0) {
                    HStack(spacing: 4) {
                        Text("").frame(width: 84)
                        ForEach(symbols.indices, id: \.self) { i in
                            Text(symbols[i]).font(.subheadline.bold()).foregroundStyle(.white).frame(maxWidth: .infinity).padding(.vertical, 8)
                                .background(LinearGradient(colors: colors[i], startPoint: .top, endPoint: .bottom), in: UnevenRoundedRectangle(topLeadingRadius: 10, topTrailingRadius: 10))
                        }
                    }
                    metric("最新價", symbols) { s in store.quote(s).map { priceText($0.price) } ?? "—" }
                    metric("總報酬率\n(1年)", symbols, color: { s in store.yearStats(s).map { Palette.trend(SkinChange.rounded($0.change * 100)) } ?? Palette.muted }) { s in store.yearStats(s).map { TrendText.text(percent: $0.change * 100) } ?? "—" }
                    metric("內扣費用率", symbols) { s in AnnualFeeCatalog.bundled?.records[s].map { "\(decimal($0.total))%" } ?? "未收錄" }
                    metric("風險指標\n(年化波動度)", symbols) { s in store.yearStats(s)?.volatility.map { "\(decimal($0 * 100))%" } ?? "—" }
                    metric("殖利率\n(近1年)", symbols) { s in store.trailingYield(s).map { "\(decimal($0))%" } ?? "—" }
                    metric("配息頻率", symbols) { s in store.official.frequency(s) ?? "—" }
                }
            }
            if !missing.isEmpty {
                Button(busy ? "取得中…" : "取得 \(missing.joined(separator: "、")) 的一年績效資料") { Task { await loadYear(missing) } }
                    .buttonStyle(.bordered).disabled(busy)
                if let error { Text(error).font(.caption).foregroundStyle(Palette.red) }
            }
            if !pairs.isEmpty {
                SegmentBar(items: pairs.map { "\(symbols[$0.0]) × \(symbols[$0.1])" }, selection: $pair, pill: true)
                let current = pairs[min(pair, pairs.count - 1)]
                OverlapPanel(left: symbols[current.0], right: symbols[current.1])
            }
            Text("總報酬率與波動度依還原日收盤價；內扣費用率為公布的年度實際總費用率；殖利率＝近一年官方每單位配息合計 ÷ 最新價。").font(.caption).foregroundStyle(Palette.muted)
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .principal) { VStack(spacing: 0) { Text("三檔比較").font(.headline).foregroundStyle(Palette.ink); Text("選擇最多三檔 ETF 進行績效與指標比較").font(.caption2).foregroundStyle(Palette.muted) } } }
        // 費用比較 with at least two funds the user picked counts toward 省費達人, once a day.
        .onAppear { if ComparisonDefaults.picked(store.data.comparison) { try? store.updateGame { _ = $0.compareFees(now: Date()) } } }
    }
    private func chip(_ index: Int, symbols: [String]) -> some View {
        let code = symbols.indices.contains(index) ? symbols[index] : nil
        return ZStack(alignment: .topTrailing) {
            Menu {
                ForEach(store.funds) { fund in Button("\(fund.id) \(fund.name)") { set(index, fund.id, symbols: symbols) } }
            } label: {
                VStack(alignment: .leading, spacing: 2) {
                    if let code {
                        Text(code).font(.subheadline.bold()).foregroundStyle(Palette.ink)
                        Text(store.name(for: code)).font(.caption2).foregroundStyle(Palette.muted).lineLimit(1)
                    } else {
                        Text("＋ 加入").font(.subheadline.bold()).foregroundStyle(Palette.blue).frame(maxWidth: .infinity)
                    }
                }
                .padding(10).padding(.trailing, 14).frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
                .background(Palette.card, in: RoundedRectangle(cornerRadius: 14))
                .shadow(color: Palette.blue.opacity(0.06), radius: 6, y: 2)
            }
            if let code, symbols.count > 2 {
                Button { remove(index, symbols: symbols) } label: { Image(systemName: "xmark").font(.caption2.bold()).foregroundStyle(Palette.muted).padding(8) }
                    .buttonStyle(.plain).accessibilityLabel("移除 \(code)")
            }
        }
    }
    private func metric(_ title: String, _ symbols: [String], color: ((String) -> Color)? = nil, value: @escaping (String) -> String) -> some View {
        VStack(spacing: 0) {
            Divider()
            HStack(spacing: 4) {
                Text(title).font(.caption).foregroundStyle(Palette.muted).frame(width: 84, alignment: .leading)
                ForEach(symbols, id: \.self) { s in Text(value(s)).font(.subheadline.weight(.semibold)).monospacedDigit().foregroundStyle(color?(s) ?? Palette.ink).frame(maxWidth: .infinity).lineLimit(1).minimumScaleFactor(0.7) }
            }.padding(.vertical, 10)
        }
    }
    private func set(_ index: Int, _ code: String, symbols: [String]) {
        var list = symbols
        if index < list.count { list[index] = code } else { list.append(code) }
        save(Array(NSOrderedSet(array: list)) as? [String] ?? list)
    }
    private func remove(_ index: Int, symbols: [String]) { var list = symbols; list.remove(at: index); pair = 0; save(list) }
    private func save(_ list: [String]) { var next = store.data; next.comparison = Array(list.prefix(3)); do { try store.commit(next) } catch { store.message = error.localizedDescription } }
    private func loadYear(_ list: [String]) async {
        busy = true; error = nil
        defer { busy = false }
        for code in list {
            do { try store.saveHistory(await Fugle.history(symbol: code, years: 1)) } catch { self.error = "\(code)：\(error.localizedDescription)"; return }
        }
    }
}
struct CalculatorView: View {
    @State private var initial = "100000"
    // The monthly amount chosen in onboarding, when there is one (final review I5).
    @State private var monthly = Onboarding.monthlyDefault().map { String($0) } ?? "5000"
    @State private var years = "10"
    @State private var rate = "4"
    var body: some View {
        let a = PortfolioInput.number(initial) ?? -1, b = PortfolioInput.number(monthly) ?? -1, y = Int(years) ?? 0, r = PortfolioInput.number(rate) ?? .nan
        let valid = a >= 0 && b >= 0 && a <= 1e12 && b <= 1e9 && (1...40).contains(y) && r > -50 && r < 50
        let total = valid ? Projection.value(initial: a, monthly: b, years: y, annualPercent: r) : 0
        let principal = valid ? a + b * Double(y * 12) : 0
        Page {
            Card {
                FieldRow(title: "起始本金", bar: true) { UnitField(placeholder: "本金", text: $initial, unit: "元") }
                FieldRow(title: "每月投入", bar: true) { UnitField(placeholder: "每月", text: $monthly, unit: "元") }
                FieldRow(title: "投資年期", bar: true) { UnitField(placeholder: "年", text: $years, unit: "年") }
                FieldRow(title: "預估年報酬率", bar: true) { UnitField(placeholder: "%", text: $rate, unit: "%") }
            }
            Card {
                HStack { Text("試算結果").font(.headline).foregroundStyle(Palette.ink); Spacer(); TintPill(title: "假設試算") }
                if valid {
                    VStack(spacing: 2) { Text("期末試算金額").font(.caption).foregroundStyle(Palette.muted); Text("\(money(total)) 元").font(.system(size: 30, weight: .heavy, design: .rounded)).monospacedDigit().foregroundStyle(Palette.blue) }.frame(maxWidth: .infinity).padding(.vertical, 10)
                    LabeledContent("累計投入", value: money(principal))
                    LabeledContent("試算損益") {
                        if let pct = TrendText.percent(total - principal, of: principal) { TrendText(percent: pct, amount: total - principal, font: .body) }
                        else { Text(TrendText.arrowed(total - principal)).foregroundStyle(Palette.trend(total - principal)) }
                    }.padding(.top, 6)
                } else { Text("本金和每月投入都要填 0 或正數。年期請填 1～40 年，年報酬率須大於 −50% 且小於 50%。").font(.subheadline).foregroundStyle(Palette.red).padding(.top, 8) }
            }
            Text("假設每月底投入、按月複利，不含稅費及通膨。試算結果僅供參考，實際投資可能虧損本金。").font(.caption).foregroundStyle(Palette.muted)
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .principal) { VStack(spacing: 0) { Text("定期定額試算").font(.headline).foregroundStyle(Palette.ink); Text("固定每月投入，試算累積成果").font(.caption2).foregroundStyle(Palette.muted) } } }
    }
}
struct GoalView: View {
    @EnvironmentObject var store: PortfolioStore
    @AppStorage("goalMonthlyIncome") private var target = 10000.0
    @AppStorage("goalAssumedYield") private var assumedYield = 5.0
    @AppStorage("goalCapital") private var capital = -1.0
    @State private var targetText = ""
    @State private var capitalText = ""
    @State private var yieldText = ""
    private var lastYearPaid: Double {
        let start = Calendar.current.date(byAdding: .month, value: -12, to: Date()) ?? Date()
        return store.data.dividends.filter { $0.status == .paid && $0.date >= start && $0.date <= Date() }.reduce(0.0) { $0 + $1.amount }
    }
    var body: some View {
        let money0 = max(capital, 0), yearly = money0 * assumedYield / 100, monthly = yearly / 12
        let rate = target > 0 ? monthly / target : 0, need = assumedYield > 0 ? target * 12 / (assumedYield / 100) : 0, gap = need - money0
        Page {
            Card {
                FieldRow(title: "每月期望領息金額", bar: true) { UnitField(placeholder: "目標", text: $targetText, unit: "元") }
                FieldRow(title: "預計投入資金", bar: true) { UnitField(placeholder: "資金", text: $capitalText, unit: "元") }
                FieldRow(title: "預估殖利率", bar: true) { UnitField(placeholder: "%", text: $yieldText, unit: "%") }
            }
            Button { apply() } label: { PrimaryButtonLabel(title: "開始試算", icon: "function") }.buttonStyle(PressableStyle())
            Card {
                HStack { Label("假設試算結果", systemImage: "target").font(.headline).foregroundStyle(Palette.ink); Spacer(); Text("不代表未來報酬").font(.caption2).foregroundStyle(Palette.muted) }
                HStack(spacing: 8) {
                    result("預期每月領息", "\(money(monthly)) 元", Palette.blue)
                    result("預期每年領息", "\(money(yearly)) 元", Palette.blue)
                    result("達成率", "\(decimal(min(rate, 9.99) * 100))%", Palette.green)
                }.padding(.top, 10)
                ProgressView(value: min(rate, 1)).tint(Palette.green).scaleEffect(x: 1, y: 2.2).padding(.vertical, 12)
                HStack(spacing: 8) {
                    Artwork(name: "misc-bulb", size: 22)
                    Text(gap > 0 ? "再投入 \(money(gap)) 元，預期每月領息可達 \(money(target)) 元" : "目前資金已可達成每月 \(money(target)) 元的目標").font(.subheadline)
                }.padding(10).frame(maxWidth: .infinity, alignment: .leading).background(Color.yellow.opacity(0.16), in: RoundedRectangle(cornerRadius: 12))
            }
            Card {
                Text("目前進度（近 12 個月已入帳）").font(.headline).foregroundStyle(Palette.ink)
                LabeledContent("平均每月已領", value: money(lastYearPaid / 12)).padding(.top, 10)
                LabeledContent("與目標的比例", value: target > 0 ? "\(decimal(min(lastYearPaid / 12 / target, 9.99) * 100))%" : "—").padding(.top, 6)
            }
            Text("所需本金以固定殖利率估算；配息率不等於報酬率，配息也可能來自本金。這是假設試算，不代表未來報酬。").font(.caption).foregroundStyle(Palette.muted)
        }
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .principal) { VStack(spacing: 0) { Text("領息目標試算").font(.headline).foregroundStyle(Palette.ink); Text("設定每月領息目標，試算所需資金").font(.caption2).foregroundStyle(Palette.muted) } } }
        .onAppear {
            if capital < 0 { capital = store.data.cost.rounded() }
            targetText = PortfolioInput.sharesText(target)
            capitalText = PortfolioInput.sharesText(max(capital, 0))
            yieldText = PortfolioInput.sharesText(assumedYield)
        }
    }
    private func apply() {
        guard let income = PortfolioInput.number(targetText), income > 0,
              let funds = PortfolioInput.number(capitalText), funds >= 0 else {
            store.message = "每月領息目標要大於 0，預計投入資金可填 0。"
            return
        }
        guard let percent = PortfolioInput.number(yieldText), percent > 0, percent <= 30 else {
            store.message = "殖利率要大於 0%，最高可填 30%。"
            return
        }
        guard (income * 12 / (percent / 100)).isFinite, (funds * percent).isFinite else {
            store.message = "金額超出試算範圍，請確認輸入的數字。"
            return
        }
        target = income
        capital = funds
        assumedYield = percent
        ConfirmFeedback.confirm(SkinStore.shared.skin)
    }
    private func result(_ title: String, _ value: String, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) { Text(title).font(.caption2).foregroundStyle(Palette.muted); Text(value).font(.subheadline.bold()).monospacedDigit().foregroundStyle(color).minimumScaleFactor(0.6).lineLimit(1) }
            .frame(maxWidth: .infinity, alignment: .leading).padding(10).background(Palette.cardSoft, in: RoundedRectangle(cornerRadius: 12))
    }
}
struct DividendScheduleEntry: Equatable {
    let id: UUID
    let symbol: String
    let date: Date
    let amount: Double
    let status: DividendStatus

    init(_ item: Dividend) {
        id = item.id
        symbol = item.symbol
        date = item.date
        amount = item.amount
        status = item.status
    }
}

enum DividendReminders {
    @MainActor private static var update: Task<Int, Never>?
    @MainActor private static var revision = UUID()
    static let key = "dividendReminders"
    /// Leaves room under the 64 pending notifications iOS allows for the twelve months of debit-day reminders.
    static let limit = 40
    private static let prefix = "dividend-"
    @MainActor static func syncIfEnabled(_ dividends: [Dividend]) async {
        guard !Task.isCancelled, UserDefaults.standard.bool(forKey: key) else { return }
        await sync(dividends)
    }
    static func requestAccess() async -> Bool {
        (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge])) ?? false
    }
    /// Schedules a 09:00 reminder on the expected payment day of each announced or estimated dividend.
    @MainActor @discardableResult static func sync(_ dividends: [Dividend]) async -> Int {
        let previous = update
        previous?.cancel()
        let id = UUID()
        revision = id
        let task = Task { @MainActor in
            _ = await previous?.value
            guard !Task.isCancelled else { return 0 }
            return await replace(dividends)
        }
        update = task
        let count = await task.value
        if revision == id { update = nil }
        return count
    }

    @MainActor private static func replace(_ dividends: [Dividend]) async -> Int {
        await removePending()
        let center = UNUserNotificationCenter.current()
        let now = Date()
        var scheduled = 0
        for item in dividends.filter({ $0.status != .paid }).sorted(by: { $0.date < $1.date }) where scheduled < limit {
            guard !Task.isCancelled else { break }
            var parts = Calendar.current.dateComponents([.year, .month, .day], from: item.date)
            parts.hour = 9
            guard let fire = Calendar.current.date(from: parts), fire > now else { continue }
            let content = UNMutableNotificationContent()
            content.title = "配息提醒：\(item.symbol)"
            content.body = "\(item.status.rawValue)配息 $\(money(item.amount)) 預計今天入帳。確認入帳後，可在配息明細按「我已確認入帳」。"
            content.sound = .default
            let request = UNNotificationRequest(identifier: prefix + item.id.uuidString, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false))
            do { try await center.add(request); scheduled += 1 } catch { continue }
        }
        return scheduled
    }
    @MainActor static func clear() async { _ = await sync([]) }
    private static func removePending() async {
        let center = UNUserNotificationCenter.current()
        let pending = await center.pendingNotificationRequests()
        center.removePendingNotificationRequests(withIdentifiers: pending.map(\.identifier).filter { $0.hasPrefix(prefix) })
    }
}
struct ReminderCenterView: View {
    @EnvironmentObject var store: PortfolioStore
    @AppStorage(DividendReminders.key) private var enabled = false
    @State private var working = false
    @State private var note: String?
    // The debit-day reminder chosen in onboarding, under the same keys (final review I5).
    @AppStorage(Onboarding.remindKey) private var dcaOn = false
    @AppStorage(Onboarding.dayKey) private var dcaDay = 0
    @AppStorage(Onboarding.remindMinutesKey) private var dcaMinutes = 9 * 60
    @AppStorage(Onboarding.remindEveKey) private var dcaEve = false
    @AppStorage(DCAReminders.showAmountKey) private var dcaShowAmount = true
    @State private var dcaNote: String?
    private var upcoming: [Dividend] {
        let today = Calendar.current.startOfDay(for: Date())
        return store.data.dividends.filter { $0.status != .paid && $0.date >= today }.sorted { $0.date < $1.date }
    }
    var body: some View {
        Page {
            Card {
                Toggle(isOn: Binding(get: { enabled }, set: { value in Task { await setEnabled(value) } })) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("配息入帳提醒").font(.headline).foregroundStyle(Palette.ink)
                        Text("預計入帳當天早上 9 點，提醒你確認股息。").font(.caption).foregroundStyle(Palette.muted)
                    }
                }.tint(Palette.blue).disabled(working)
                if let note { Text(note).font(.caption).foregroundStyle(Palette.muted).padding(.top, 10) }
            }
            dcaCard
            SectionHeading(title: "即將入帳", subtitle: "依你的配息紀錄")
            if upcoming.isEmpty {
                Card { ContentUnavailableView("目前沒有待入帳配息", systemImage: "bell.slash", description: Text("在配息月曆新增「已公告」或「預估」的紀錄。")) }
            } else {
                Card(padding: 12) { ForEach(upcoming) { item in NavigationLink(value: AppRoute.dividendDetail(item.id)) { DividendDateRow(item: item) }.buttonStyle(.plain) } }
            }
            Card {
                Label("價格與折溢價提醒", systemImage: "chart.line.uptrend.xyaxis").font(.headline).foregroundStyle(Palette.ink)
                Text("需要背景行情服務，目前尚未提供；不會以過期報價觸發通知。").font(.caption).foregroundStyle(Palette.muted).padding(.top, 6)
            }
        }.navigationTitle("提醒中心").navigationBarTitleDisplayMode(.inline)
    }
    /// 定期定額扣款日提醒: on or off, the day and the time, and the day before; changes only write the keys, and `RootView` replans.
    private var dcaCard: some View {
        Card {
            Toggle(isOn: Binding(get: { dcaOn }, set: { value in Task { await setDCA(value) } })) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("定期定額扣款日提醒").font(.headline).foregroundStyle(Palette.ink)
                    Text(DCAReminders.summary(on: dcaOn, day: shownDay, minutes: dcaMinutes, dayBefore: dcaEve)).font(.caption).foregroundStyle(Palette.muted)
                }
            }.tint(Palette.blue).disabled(working).accessibilityIdentifier("reminder-dca-toggle")
            Picker("扣款日", selection: Binding(get: { shownDay }, set: { dcaDay = $0 })) {
                ForEach(Onboarding.days, id: \.self) { Text("每月 \($0) 日").tag($0) }
            }
            .padding(.top, 8)
            .disabled(!dcaOn)
            .accessibilityIdentifier("reminder-dca-day")
            DatePicker("提醒時間", selection: Binding(get: { DCAReminders.time(dcaMinutes) }, set: { dcaMinutes = DCAReminders.minutes($0) }), displayedComponents: .hourAndMinute)
                .disabled(!dcaOn)
                .accessibilityIdentifier("reminder-dca-time")
            Toggle("前一天也提醒", isOn: $dcaEve).tint(Palette.blue).disabled(!dcaOn)
            Toggle("通知顯示金額", isOn: $dcaShowAmount).tint(Palette.blue).disabled(!dcaOn).accessibilityIdentifier("reminder-dca-show-amount")
            if let dcaNote { Text(dcaNote).font(.caption).foregroundStyle(Palette.muted).padding(.top, 6) }
        }
    }
    /// The saved day, or the first offered one before any was chosen.
    private var shownDay: Int { Onboarding.days.contains(dcaDay) ? dcaDay : (Onboarding.days.first ?? 6) }
    private func setDCA(_ value: Bool) async {
        working = true
        defer { working = false }
        if value {
            guard await DividendReminders.requestAccess() else { dcaOn = false; dcaNote = "未取得通知權限，可到 iPhone 設定 › 通知 開啟。"; return }
            dcaDay = shownDay; dcaOn = true; dcaNote = nil
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } else {
            dcaOn = false
            await DCAReminders.clear()
            dcaNote = "已關閉扣款日提醒。"
        }
    }
    private func setEnabled(_ value: Bool) async {
        working = true
        defer { working = false }
        if value {
            guard await DividendReminders.requestAccess() else { enabled = false; note = "未取得通知權限，可到 iPhone 設定 › 通知 開啟。"; return }
            enabled = true
            let count = await DividendReminders.sync(store.data.dividends)
            note = "已排程 \(count) 則提醒。修改配息或確認入帳後，提醒會自動更新。"
            // Finishes 設定除息提醒 when it is this month's quest.
            try? store.updateGame { _ = $0.complete(.reminderSet, now: Date()) }
            ConfirmFeedback.confirm(SkinStore.shared.skin)
        } else {
            enabled = false
            await DividendReminders.clear()
            note = "已關閉配息提醒。"
        }
    }
}
struct ConnectionView: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var key = ""
    @State private var hasKey = false
    @State private var message = ""
    var body: some View { Form {
        Section { Label(hasKey ? "已儲存金鑰" : "尚未設定金鑰", systemImage: hasKey ? "key.fill" : "key").foregroundStyle(hasKey ? Palette.green : .secondary); SecureField("貼上富果 API Key", text: $key).textInputAutocapitalization(.never).autocorrectionDisabled(); Button("安全儲存金鑰") { do { guard !key.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { message = "請先輸入金鑰。"; return }; try SecureKey.save(key); key = ""; hasKey = true; store.live.restart(); message = "已存入這台 iPhone 的 Keychain；尚未驗證行情權限。" } catch { message = error.localizedDescription } } }
        Section { Button(store.refreshing ? "連線中…" : "驗證連線並取得 0050 報價") { Task { await store.refresh(symbols: ["0050"]); if store.message == nil, let quote = store.quote("0050") { message = "已取得 \(quote.date) \(quote.trial == true ? "試撮價" : "報價")：\(decimal(quote.price)) 元。" } } }.disabled(!hasKey || store.refreshing); if hasKey { Button("移除金鑰", role: .destructive) { do { try SecureKey.remove(); hasKey = false; store.live.restart(); message = "已移除金鑰。" } catch { message = error.localizedDescription } } } }
        if !message.isEmpty { Section { Text(message).font(.subheadline) } }
        Section { Link("申請或管理富果行情金鑰", destination: URL(string: "https://developer.fugle.tw/docs/key/")!); Text("沒有金鑰時顯示每個交易日的開盤與收盤價，收盤後更新。想看盤中即時價，請向富果申請你自己的個人金鑰貼在上方；金鑰只供你本人使用，請勿分享給他人。金鑰只傳送給富果官方 API，且不寫入備份；可用商品與請求額度依你的富果方案而定。").font(.footnote).foregroundStyle(.secondary); Link("查看富果行情 API 說明", destination: URL(string: "https://developer.fugle.tw/docs/data/http-api/getting-started/")!) }
    }.navigationTitle("行情連線").navigationBarTitleDisplayMode(.inline).onAppear { do { hasKey = !(try SecureKey.read()).isEmpty } catch { message = error.localizedDescription } } }
}
/// 備份與券商資料: backup export/import and broker statement import. Broker linking is written but not available,
/// and hidden (`Upcoming.visible`).
struct BackupView: View {
    /// What a backup holds (`PortfolioStore.export`), in the page's words.
    static let backupSubtitle = "匯出或匯入持有、配息、交易、收藏、到價提醒、成分股紀錄、試算設定、遊戲進度與已取得報價；不含行情金鑰與可重新取得的歷史走勢"
    @EnvironmentObject var store: PortfolioStore
    @State private var importing = false
    @State private var exportURL: URL?
    @State private var pending: Data?
    @State private var preview: Portfolio?
    @State private var confirmation = false
    @State private var message = ""
    var body: some View {
        Page {
            Card {
                SectionHeading(title: "資料備份與還原", subtitle: Self.backupSubtitle)
                HStack(spacing: 10) {
                    actionTile("匯出備份 (JSON)", "包含自選、持股、設定", icon: "arrow.down.to.line", color: Palette.green) { do { exportURL = try store.export(); message = "已建立備份檔，可用下方按鈕儲存或分享。" } catch { message = error.localizedDescription } }
                    actionTile("匯入資料 (JSON)", "選擇備份檔案恢復資料", icon: "arrow.up.to.line", color: Palette.blue) { importing = true }
                }.padding(.top, 10)
                if let exportURL { ShareLink("儲存或分享備份", item: exportURL).font(.subheadline.bold()).padding(.top, 10) }
                if let preview {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("預覽").font(.subheadline.bold())
                        Text("持有 \(preview.holdings.count) 筆・配息 \(preview.dividends.count) 筆・收藏 \(preview.favorites.count) 檔・投入成本 $\(money(preview.cost))").font(.caption)
                        Button("確認合併匯入") { confirmation = true }.buttonStyle(.borderedProminent)
                    }.padding(.top, 10)
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundStyle(Palette.muted).padding(.top, 8) }
                Text("匯入會合併紀錄；相同識別碼更新，其他現有紀錄保留。支援目前原生版、舊原生版與 PWA 備份，匯入前保留復原副本。").font(.caption).foregroundStyle(Palette.muted).padding(.top, 8)
            }
            Card {
                SectionHeading(title: "券商對帳匯入", subtitle: "匯入券商提供的庫存 CSV，自動解析持股")
                NavigationLink(value: AppRoute.broker) {
                    HStack(spacing: 10) {
                        Image(systemName: "doc.text.fill").foregroundStyle(.white).frame(width: 38, height: 38).background(Palette.blue, in: Circle())
                        VStack(alignment: .leading, spacing: 2) { Text("上傳對帳單").font(.subheadline.bold()).foregroundStyle(Palette.ink); Text("支援 CSV（UTF-8、UTF-16 或 Big5）；PDF 請先另存 CSV").font(.caption2).foregroundStyle(Palette.muted) }
                        Spacer(); Image(systemName: "chevron.right").font(.caption).foregroundStyle(Palette.muted)
                    }.padding(12).background(Palette.cardSoft, in: RoundedRectangle(cornerRadius: 14))
                }.buttonStyle(.plain).padding(.top, 10)
            }
            // Broker linking is not built: the section stays out of sight until it is (`Upcoming`).
            if Upcoming.visible {
                Card {
                    SectionHeading(title: "券商連結設定", subtitle: "連結券商帳戶，自動同步持股餘額（開發中）")
                    HStack(spacing: 10) {
                        status("未連線", "尚未連結券商帳戶", icon: "powerplug", color: Palette.red)
                        status("自動同步", "待串接・開發中", icon: "arrow.triangle.2.circlepath", color: Palette.muted)
                    }.padding(.top, 10)
                }
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("backup-broker-link")
            }
        }
        .navigationTitle("備份與券商資料").navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json]) { result in
            pending = nil; preview = nil; message = ""
            do { let url = try result.get(); let access = url.startAccessingSecurityScopedResource(); defer { if access { url.stopAccessingSecurityScopedResource() } }; let bytes = try DataChecks.readFile(url); preview = try BackupImport.decode(bytes); pending = bytes } catch { message = error.localizedDescription }
        }
        .confirmationDialog("合併這份備份？", isPresented: $confirmation, titleVisibility: .visible) { Button("合併匯入") { do { if let pending { message = try store.importBackup(pending).message; preview = nil; self.pending = nil } } catch { message = error.localizedDescription } }; Button("取消", role: .cancel) { } }
    }
    private func actionTile(_ title: String, _ subtitle: String, icon: String, color: Color, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: icon).font(.headline).foregroundStyle(.white).frame(width: 34, height: 34).background(color, in: Circle())
                VStack(alignment: .leading, spacing: 2) { Text(title).font(.caption.bold()).foregroundStyle(Palette.ink); Text(subtitle).font(.caption2).foregroundStyle(Palette.muted) }
                Spacer(minLength: 0)
            }.padding(10).frame(maxWidth: .infinity).background(Palette.cardSoft, in: RoundedRectangle(cornerRadius: 14))
        }.buttonStyle(.plain)
    }
    private func status(_ title: String, _ subtitle: String, icon: String, color: Color) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon).foregroundStyle(.white).frame(width: 32, height: 32).background(color, in: Circle())
            VStack(alignment: .leading, spacing: 2) { Text(title).font(.caption.bold()).foregroundStyle(color == Palette.muted ? Palette.ink : color); Text(subtitle).font(.caption2).foregroundStyle(Palette.muted) }
            Spacer(minLength: 0)
        }.padding(10).frame(maxWidth: .infinity).background(color.opacity(0.1), in: RoundedRectangle(cornerRadius: 14))
    }
}
