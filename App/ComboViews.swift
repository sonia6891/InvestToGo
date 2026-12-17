import SwiftUI


extension ComboScenario {
    var color: Color {
        switch self { case .conservative: return Palette.pink; case .base: return Palette.blue; case .optimistic: return Palette.green; case .stress: return Palette.deepBlue }
    }
}
extension PortfolioStore {
    var combo: ComboSettings { data.combo ?? ComboSettings() }
    func saveCombo(_ value: ComboSettings) {
        var next = data; next.combo = value
        do { try commit(next) } catch { message = error.localizedDescription }
    }
    /// ETF lines only: records of other codes kept from older versions are left out.
    func comboLines(_ c: ComboSettings) -> [ComboLine] {
        if c.source == 1 { return c.simulated.filter { isETF($0.symbol) }.map { ComboLine(symbol: $0.symbol, amount: $0.amount, isStock: false) } }
        var totals: [String: Double] = [:]
        for holding in data.holdings where isETF(holding.symbol) { totals[holding.symbol, default: 0] += marketValue(of: holding) ?? holding.cost }
        return totals.filter { !c.excluded.contains($0.key) }.map { ComboLine(symbol: $0.key, amount: $0.value, isStock: false) }.sorted { $0.amount > $1.amount }
    }
    /// Starting amount of the ETFs in the mix.
    func comboStart(_ c: ComboSettings) -> Double { comboLines(c).reduce(0) { $0 + $1.amount } }
    /// The holdings' last-year distributions as a yield once the records cover that year, else 4%.
    func comboDefaultYield(_ c: ComboSettings) -> Double {
        let lines = comboLines(c)
        func weighted(_ items: [ComboLine], perShare: (String) -> Double) -> Double? {
            var weight = 0.0, total = 0.0
            for line in items {
                guard let price = quote(line.symbol)?.price, price > 0 else { continue }
                let yield = perShare(line.symbol) / price * 100
                if yield > 0 { total += yield * line.amount; weight += line.amount }
            }
            return weight > 0 ? total / weight : nil
        }
        let splits = RecentSplits.shared.events
        let etf = weighted(lines) { official.trailingAmount($0, splits: splits) ?? 0 }
        return ((etf ?? 4) * 100).rounded() / 100
    }
    /// Copies the current holdings into the simulated mix, so it can be edited without touching real holdings.
    func comboWithSimulation(_ c: ComboSettings) -> ComboSettings {
        var next = c
        if next.source == 0 {
            var holdingsMix = c; holdingsMix.excluded = []
            next.simulated = comboLines(holdingsMix).map { ComboItem(symbol: $0.symbol, amount: $0.amount.rounded()) }
            next.source = 1
            if next.snapshotAt == nil { next.snapshotAt = Date() }
        }
        return next
    }
}
private func scenarioLabel(_ c: ComboSettings, _ scenario: ComboScenario) -> String {
    if scenario == .stress { return "第 1 年 −30%" }
    return "\(decimal(scenario.rate(c.etfReturn)))%"
}
private let etfColors: [Color] = [Palette.blue, Color(red: 0.37, green: 0.64, blue: 1), Palette.teal, Palette.purple, Color(red: 0.22, green: 0.76, blue: 0.45)]

/// ETF 組合試算. Opened for one fund (`.comboAdding`, a 詳情's 「用 X 試算定期定額」) it is that fund's own 定期定額試算
/// instead: the fund alone, and the simulated mix saved here is left as it was.
struct ComboView: View {
    /// The fund a 詳情 page asked to work out on its own.
    var addSymbol: String? = nil
    var body: some View {
        if let addSymbol { CalculatorView(symbol: addSymbol) } else { ComboMixView() }
    }
}

/// 我的持有 or the simulated mix, what each holds, and the way to 設定試算.
private struct ComboMixView: View {
    @EnvironmentObject var store: PortfolioStore
    @AppStorage("hideAmounts") private var hidden = false
    @State private var editing: ComboItem?
    @State private var adding = false
    var body: some View {
        let c = store.combo, etfs = store.comboLines(c)
        let start = store.comboStart(c)
        Page {
            ToolPageHeader(code: "COMBO", title: "ETF 組合試算", subtitle: "ETF 組合一起試算 3、5、10 年")
            SkinSegmented(["我的持有", "模擬組合"], selection: Binding(get: { c.source }, set: { value in var next = c; next.source = value; store.saveCombo(next) }), look: .filled)
            heroCard(c)
            if c.source == 0 && store.data.holdings.isEmpty {
                SkinCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("還沒有持有").skinFont(.title(15)).skinForeground(\.ink)
                        Text("先新增持有，或切換到「模擬組合」自己加入 ETF。").skinFont(.body(13)).skinForeground(\.sub)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            group(lines: etfs, total: start, source: c.source)
            totalCard(start)
            Text("試算不修改實際持有，只用於模擬計算").skinFont(.body(12)).skinForeground(\.sub).frame(maxWidth: .infinity)
            NavigationLink(value: AppRoute.comboSettings) { Text("設定試算") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 81, stretch: true))
                .accessibilityIdentifier("combo-settings")
        }
        .navigationTitle("ETF 組合試算").navigationBarTitleDisplayMode(.inline)
        .sheet(item: $editing) { item in ComboItemSheet(existing: item).silencesScrollTop() }
        .sheet(isPresented: $adding) { ComboItemSheet(existing: nil).silencesScrollTop() }
    }
    private func heroCard(_ c: ComboSettings) -> some View {
        let at = c.snapshotAt ?? Date()
        return SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 12) {
                    SkinImage(.calc).frame(width: 80, height: 80).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 6) {
                        Text("ETF 組合一起試算").skinFont(.title(16)).skinForeground(\.ink)
                        Text("結合你的持有標的，預估未來資產變化").skinFont(.body(12)).skinForeground(\.sub)
                            .fixedSize(horizontal: false, vertical: true)
                        Button("帶入目前持有") { importHoldings(c) }
                            .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: 82))
                    }
                }
                Text("估值快照：\(ymdText(at)) \(at.formatted(date: .omitted, time: .shortened))").skinFont(.mono(11)).skinForeground(\.sub)
                    .frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
    }
    private func totalCard(_ start: Double) -> some View {
        SkinCard {
            HStack(alignment: .firstTextBaseline) {
                Text("試算總資產").skinFont(.title(16)).skinForeground(\.ink)
                Spacer()
                Text(shown(money(start), hidden: hidden)).skinFont(.big(28)).skinForeground(\.ink).monospacedDigit()
                    .minimumScaleFactor(0.6).lineLimit(1)
            }
        }
    }
    private func importHoldings(_ c: ComboSettings) {
        var next = c
        next.excluded = []; next.snapshotAt = Date()
        if next.source == 1 { next.source = 0; next = store.comboWithSimulation(next) }
        store.saveCombo(next)
        store.message = store.data.holdings.isEmpty ? "還沒有持有可以帶入。" : "已帶入目前持有與市值。"
    }
    private func group(lines: [ComboLine], total: Double, source: Int) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    Text("ETF").skinFont(.title(16)).skinForeground(\.ink)
                    Text("(\(lines.count) 檔)").skinFont(.body(12)).skinForeground(\.sub)
                    Spacer()
                    Text(shown(money(total), hidden: hidden)).skinFont(.title(18)).monospacedDigit().skinForeground(\.ink)
                }
                .padding(.bottom, 4)
                ForEach(Array(lines.enumerated()), id: \.element.id) { index, line in
                    SkinDivider(seed: UInt64(index + 1))
                    lineRow(line, color: etfColors[index % etfColors.count], source: source)
                }
                Button("＋ 新增 ETF") { addTapped() }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: 83, stretch: true))
                    .padding(.top, 10)
            }
        }
    }
    private func addTapped() {
        let c = store.combo
        if c.source == 0 { store.saveCombo(store.comboWithSimulation(c)); store.message = "已切換到模擬組合，可以自由增減，不影響實際持有。" }
        adding = true
    }
    private func lineRow(_ line: ComboLine, color: Color, source: Int) -> some View {
        HStack(spacing: 8) {
            RoundedRectangle(cornerRadius: 4).fill(color).frame(width: 14, height: 14).accessibilityHidden(true)
            Button { if source == 1 { editing = ComboItem(symbol: line.symbol, amount: line.amount) } } label: {
                HStack(spacing: 8) {
                    Text(line.symbol).skinFont(.title(14)).monospacedDigit()
                    Text(store.name(for: line.symbol)).skinFont(.body(13)).lineLimit(1)
                    Spacer(minLength: 4)
                    Text(shown(money(line.amount), hidden: false)).skinFont(.title(14)).monospacedDigit()
                }
                .skinForeground(\.ink).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Button { remove(line.symbol) } label: {
                Image(systemName: "xmark").font(.caption).skinForeground(\.sub).frame(width: 30, height: 44)
            }
            .buttonStyle(.plain).accessibilityLabel("從試算移除 \(line.symbol)")
            SymbolLink(symbol: line.symbol) { Text("›").skinFont(.title(18)).skinForeground(\.sub).frame(width: 20, height: 44) }
        }
        .frame(minHeight: 44)
    }
    private func remove(_ symbol: String) {
        var next = store.combo
        if next.source == 1 { next.simulated.removeAll { $0.symbol == symbol } } else if !next.excluded.contains(symbol) { next.excluded.append(symbol) }
        store.saveCombo(next)
    }
}
struct ComboItemSheet: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.skin) private var skin
    let existing: ComboItem?
    @State private var symbol = ""
    @State private var amount = ""
    @State private var error: String?
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    codeField
                    SkinSection {
                        SkinFormRow("試算金額") { SkinField("試算金額", text: $amount, unit: "元", keyboard: .decimalPad, identifier: "combo-amount") }
                    }
                    if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
                    if let existing {
                        Button("從模擬組合移除", role: .destructive) { var next = store.combo; next.simulated.removeAll { $0.symbol == existing.symbol }; store.saveCombo(next); dismiss() }
                            .buttonStyle(SkinButtonStyle(primary: false, seed: 84, stretch: true))
                    }
                }
                .padding(.horizontal, 20).padding(.top, 12).padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(skin.color(\.page).ignoresSafeArea())
            .navigationTitle(existing != nil ? "調整試算金額" : "新增 ETF").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("完成") { save() } }
            }
            .onAppear { if let existing { amount = String(Int(existing.amount.rounded())) } }
        }
        .presentationDetents([.medium])
    }
    @ViewBuilder private var codeField: some View {
        if let existing {
            Text("\(existing.symbol) \(store.name(for: existing.symbol))").skinFont(.title(18)).skinForeground(\.ink)
        } else {
            VStack(alignment: .leading, spacing: 6) {
                SkinField("ETF 代號，例如 0050", text: $symbol, identifier: "combo-symbol")
                    .textInputAutocapitalization(.characters).autocorrectionDisabled()
                let code = symbol.trimmingCharacters(in: .whitespaces).uppercased()
                if !code.isEmpty {
                    Text(store.name(for: code) == code ? "清單沒有這個代號" : store.name(for: code)).skinFont(.body(12)).skinForeground(\.sub)
                }
            }
        }
    }
    private func save() {
        let code = existing?.symbol ?? symbol.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let value = typedNumber(amount) ?? 0
        if existing == nil {
            guard DataChecks.code(code), store.name(for: code) != code else { error = "找不到這個代號，請確認。"; return }
            guard store.isETF(code) else { error = "這不是 ETF，試算只收 ETF。"; return }
        }
        guard value > 0, value <= 1e12 else { error = "請填寫大於 0 的試算金額。"; return }
        var next = store.combo
        if let i = next.simulated.firstIndex(where: { $0.symbol == code }) { next.simulated[i].amount = value } else { next.simulated.append(ComboItem(symbol: code, amount: value)) }
        store.saveCombo(next)
        dismiss()
    }
}
/// Which 組合試算 scenario a person lands on, and which choices wear the member's crown (`MemberFeature.scenarios`:
/// 基準 is free, the others are 怪獸會員's).
enum ComboGate {
    /// Read out on a crowned choice, where the crown itself is only a picture.
    static let memberOnly = "怪獸會員專屬"

    /// A choice other than 基準, shown to someone who is not a member.
    static func crowned(_ scenario: ComboScenario, member: Bool) -> Bool { !member && scenario != .base }

    /// The choice 試算設定 opens with. 壓力測試 is not offered there. A non-member starts on 基準 whatever was saved,
    /// so a member's scenario is only ever opened by picking it, crown in view.
    static func preselected(saved: ComboScenario, member: Bool) -> ComboScenario {
        member && saved != .stress ? saved : .base
    }

    /// The scenario 試算結果 opens on. From 試算設定 it is the one just picked there, for anybody: a non-member who
    /// picked 保守 sees the lock card for it, not 基準's figures passed off as the answer. Opened any other way, a
    /// non-member starts on 基準 whatever is saved (the saved settings themselves are not touched).
    static func opening(saved: ComboScenario, member: Bool, fromSettings: Bool) -> ComboScenario {
        member || fromSettings ? saved : .base
    }
}
/// A scenario's name on its chip, with the member's crown in front when it is not free for this person.
private struct ScenarioName: View {
    let item: ComboScenario
    let crowned: Bool
    var body: some View {
        HStack(spacing: 3) {
            if crowned { MemberCrown().frame(width: 13, height: 13) }
            Text(item.rawValue).skinFont(.title(14)).lineLimit(1).minimumScaleFactor(0.7)
        }
    }
}
/// A scenario choice in the skin's button shape: the chosen one filled. The crown and the value 怪獸會員專屬 mark a
/// choice that is the member's.
private struct ScenarioChip: View {
    let item: ComboScenario
    let rate: String?
    let on: Bool
    let crowned: Bool
    /// UI tests find 試算設定's choices by it; 試算結果's chips are found by their names.
    var identifier: String? = nil
    let action: () -> Void
    var body: some View {
        let button = Button(action: action) {
            VStack(spacing: 2) {
                ScenarioName(item: item, crowned: crowned)
                if let rate { Text(rate).skinFont(.mono(11)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6) }
            }
        }
        .buttonStyle(SkinButtonStyle(primary: on, horizontal: 4, seed: SkinSeed.of(item.rawValue), stretch: true))
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityValue(crowned ? ComboGate.memberOnly : "")
        if let identifier { button.accessibilityIdentifier(identifier) } else { button }
    }
}
struct ComboSettingsView: View {
    @EnvironmentObject var store: PortfolioStore
    @State private var monthly = ""
    @State private var etfReturn = ""
    @State private var etfYield = ""
    @State private var startOfMonth = false
    @State private var years = 5
    @State private var reinvest = true
    @State private var buyFee = false
    @State private var scenario = ComboScenario.base
    @State private var loaded = false
    @State private var error: String?
    @State private var showResult = false
    @ObservedObject private var membership = MembershipStore.shared
    var body: some View {
        Page {
            ToolPageHeader(code: "SETTINGS", title: "試算設定", subtitle: "填好假設，按「開始試算」")
            basics
            conditions
            assumptions
            scenarios
            if let error { Text(error).skinFont(.body(12)).foregroundStyle(Palette.red) }
            Button("開始試算") { run() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 85, stretch: true))
                .accessibilityIdentifier("combo-run")
        }
        .navigationTitle("試算設定").navigationBarTitleDisplayMode(.inline)
        .onAppear(perform: load)
        .navigationDestination(isPresented: $showResult) { ComboResultView(fromSettings: true).gameBarSpace().silencesScrollTop() }
    }
    private var basics: some View {
        SkinSection("1 基本設定") {
            ToolValueRow("目前資產（估值快照）", value: money(store.comboStart(store.combo)))
            SkinDivider(seed: 1)
            SkinFormRow("每月投資金額") { SkinField("10,000", text: $monthly, unit: "元", keyboard: .numberPad, identifier: "combo-monthly") }
        }
    }
    private var conditions: some View {
        SkinSection("2 投資條件") {
            VStack(alignment: .leading, spacing: 8) {
                Text("每月投入時間").skinFont(.body(15)).skinForeground(\.ink)
                SkinSegmented([false, true], selection: $startOfMonth, look: .plain, title: { $0 ? "月初" : "月底" })
            }
            .padding(.vertical, 8)
            SkinDivider(seed: 2)
            VStack(alignment: .leading, spacing: 8) {
                Text("試算年數").skinFont(.body(15)).skinForeground(\.ink)
                SkinSegmented([3, 5, 10], selection: $years, look: .plain, title: { "\($0)年" })
            }
            .padding(.vertical, 8)
        }
    }
    private var assumptions: some View {
        SkinSection("3 報酬與其他假設", subtitle: "預設值，可調整") {
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("ETF 年總報酬") { SkinField("5", text: $etfReturn, unit: "%", keyboard: .numbersAndPunctuation, identifier: "combo-etf-return") }
            SkinDivider(seed: 3)
            Toggle("股息再投入", isOn: $reinvest).toggleStyle(.skin)
            if !reinvest {
                SkinFormRow("ETF 現金殖利率", subtitle: "預設依持有 ETF 近一年配息，沒有資料時 4%。股息每月提出為現金，不再複利。") {
                    SkinField("4", text: $etfYield, unit: "%", keyboard: .decimalPad, identifier: "combo-etf-yield")
                }
            }
            SkinDivider(seed: 4)
            VStack(alignment: .leading, spacing: 8) {
                Text("費用與稅務假設").skinFont(.body(15)).skinForeground(\.ink)
                SkinSegmented([false, true], selection: $buyFee, look: .plain, title: { $0 ? "計入買進手續費" : "不計手續費與稅" })
            }
            .padding(.vertical, 8)
        }
    }
    private var scenarios: some View {
        SkinSection("4 情境設定", subtitle: "情境假設，非機率區間") {
            HStack(spacing: 8) {
                ForEach([ComboScenario.conservative, .base, .optimistic]) { item in scenarioButton(item, current: draft) }
            }
            .padding(.vertical, 10)
        }
    }
    private var draft: ComboSettings {
        var c = store.combo
        c.etfReturn = typedNumber(etfReturn) ?? c.etfReturn
        return c
    }
    private func load() {
        guard !loaded else { return }; loaded = true
        let c = store.combo
        monthly = String(Int(c.monthly))
        // Plain numbers in the region's decimal mark, never display text (decimal(4.5) is "4,5" in de-DE).
        etfReturn = plainNumber(c.etfReturn, maxFractionDigits: 2)
        etfYield = plainNumber(c.etfYield ?? store.comboDefaultYield(c), maxFractionDigits: 2)
        startOfMonth = c.startOfMonth; years = c.years; reinvest = c.reinvest; buyFee = c.buyFee
        scenario = ComboGate.preselected(saved: c.scenario, member: membership.has(.scenarios))
    }
    private func scenarioButton(_ item: ComboScenario, current: ComboSettings) -> some View {
        // 保守 and 樂觀 are the member's: a non-member may pick one, and the crown says what 開始試算 will then show.
        let crowned = ComboGate.crowned(item, member: membership.has(.scenarios))
        return ScenarioChip(item: item, rate: scenarioLabel(current, item), on: scenario == item, crowned: crowned,
                            identifier: "combo-scenario-\(String(describing: item))") { scenario = item }
    }
    private func run() {
        error = nil
        func number(_ text: String) -> Double? { typedNumber(text) }
        guard let m = number(monthly), m >= 0, m <= 1e9 else { error = "每月投資金額請填 0 以上的金額。"; return }
        guard let re = number(etfReturn), abs(re) < 50 else { error = "年總報酬請填 −50% 到 50% 之間。"; return }
        var next = store.combo
        if !reinvest {
            guard let ye = number(etfYield), ye >= 0, ye < 30 else { error = "現金殖利率請填 0–30%。"; return }
            next.etfYield = ye
        }
        next.monthly = m; next.stockPercent = 0; next.etfReturn = re
        next.startOfMonth = startOfMonth; next.years = years; next.reinvest = reinvest; next.buyFee = buyFee; next.scenario = scenario
        store.saveCombo(next)
        // A first simulation run is a plan too: it finishes the newbie quest 設定第一筆定投 (once ever).
        try? store.updateGame { _ = $0.complete(.firstPlanSet, now: Date()) }
        showResult = true
    }
}
struct ComboResultView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    /// Opened from the settings page (調整假設 goes back) rather than straight from the home page.
    var fromSettings = false
    @Environment(\.dismiss) private var dismiss
    @State private var scenario: ComboScenario?
    @ObservedObject private var membership = MembershipStore.shared
    var body: some View {
        let c = store.combo
        let current = scenario ?? ComboGate.opening(saved: c.scenario, member: membership.has(.scenarios), fromSettings: fromSettings)
        Page {
            ToolPageHeader(code: "RESULT", title: "試算結果")
            if membership.has(.scenarios) || current == .base { figures(c, current) }
            else { MemberLock(.scenarios) { figures(c, current) } preview: { VStack(spacing: 14) { figures(c, .base) } } }
            switcher(c, current)
            methodology(c)
        }
        // A member scenario seen during 怪獸會員前 7 天全開 counts for the summary after day 7.
        .task(id: current) { if current != .base { membership.noteUse(.scenarios) } }
        .navigationTitle("試算結果").navigationBarTitleDisplayMode(.inline)
    }
    @ViewBuilder private func figures(_ c: ComboSettings, _ current: ComboScenario) -> some View {
        let start = store.comboStart(c)
        let rows = [3, 5, 10].map { years in (years, ComboMath.project(stockStart: 0, etfStart: start, settings: c, stockShare: 0, years: years, scenario: current)) }
        SkinCard {
            Text(current == .stress ? "壓力測試・第 1 年 −30%，之後 \(scenarioLabel(c, .base))" : "\(current.rawValue)情境・假設年總報酬 \(scenarioLabel(c, current))")
                .skinFont(.title(16)).skinForeground(\.ink).frame(maxWidth: .infinity, alignment: .leading)
        }
        SkinCard {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    Text("目前資產").skinFont(.title(16)).skinForeground(\.ink)
                    Text("（估值快照）").skinFont(.body(12)).skinForeground(\.sub)
                    Text(money(start)).skinFont(.big(30)).monospacedDigit().skinForeground(\.ink).minimumScaleFactor(0.6).lineLimit(1)
                }
                Spacer()
                SkinImage(.dividends).frame(width: 84, height: 84).accessibilityHidden(true)
            }
        }
        SkinCard {
            VStack(spacing: 4) {
                resultHeader(c)
                ForEach(rows, id: \.0) { years, result in resultRow(years: years, invested: result.invested, end: result.end, selected: years == c.years) }
            }
        }
    }
    @ViewBuilder private func switcher(_ c: ComboSettings, _ current: ComboScenario) -> some View {
        HStack {
            Text("情境切換").skinFont(.title(16)).skinForeground(\.ink)
            Spacer()
            Text("可為負報酬，不保證獲利").skinFont(.body(11)).skinForeground(\.sub)
        }
        HStack(spacing: 6) {
            ForEach(ComboScenario.allCases) { item in
                ScenarioChip(item: item, rate: item == .stress ? nil : scenarioLabel(c, item), on: item == current,
                             crowned: ComboGate.crowned(item, member: membership.has(.scenarios))) { scenario = item }
            }
        }
    }
    @ViewBuilder private func methodology(_ c: ComboSettings) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 6) {
                Text("試算方法").skinFont(.title(16)).skinForeground(\.ink)
                bullet("逐月複利，\(c.startOfMonth ? "月初" : "月底")投入，全數投入 ETF")
                bullet(c.reinvest ? "總報酬包含股息，不重複加計" : "股息不再投入：依殖利率每月提出為現金，計入期末資產")
                bullet(c.buyFee ? "每月投入扣除買進手續費 0.1425%；未計證交稅與股利所得稅" : "本例未計手續費、證交稅與股利所得稅")
                bullet("保守＝基準 −7 個百分點，樂觀＝基準 +3 個百分點；壓力測試＝第 1 年 −30% 後回到基準")
                Group {
                    if fromSettings {
                        Button("調整假設") { dismiss() }
                    } else {
                        NavigationLink(value: AppRoute.comboSettings) { Text("調整假設") }
                    }
                }
                .buttonStyle(SkinButtonStyle(primary: false, seed: 86, stretch: true))
                .padding(.top, 8)
            }
        }
        Text("這是依你設定的假設計算的情境，不是預測或保證；實際報酬可能為負。").skinFont(.body(11)).skinForeground(\.sub)
            .fixedSize(horizontal: false, vertical: true)
    }
    private func resultHeader(_ c: ComboSettings) -> some View {
        HStack {
            Text("試算期間").frame(maxWidth: .infinity)
            VStack(spacing: 1) { Text("新增投入金額"); Text("（每月 \(money(c.monthly))）").skinFont(.body(10)).skinForeground(\.sub) }.frame(maxWidth: .infinity)
            VStack(spacing: 1) { Text("期末資產"); Text("（含原資產與新增投入）").skinFont(.body(10)).skinForeground(\.sub) }.frame(maxWidth: .infinity)
        }
        .skinFont(.title(12)).skinForeground(\.ink).multilineTextAlignment(.center).padding(.vertical, 8)
    }
    private func resultRow(years: Int, invested: Double, end: Double, selected: Bool) -> some View {
        HStack {
            Text("\(years) 年").frame(maxWidth: .infinity)
            Text(money(invested)).frame(maxWidth: .infinity)
            Text(money(end)).frame(maxWidth: .infinity)
        }
        .skinFont(.title(selected ? 16 : 14)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
        .foregroundStyle(selected ? skin.onFill(skin.colors.accent) : skin.color(\.ink))
        .padding(.vertical, 11)
        .background(RoundedRectangle(cornerRadius: 10).fill(selected ? skin.color(\.accent) : Color.clear))
        .accessibilityElement(children: .combine)
    }
    private func bullet(_ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 6) { Text("•"); Text(text).fixedSize(horizontal: false, vertical: true) }
            .skinFont(.body(12)).skinForeground(\.ink)
    }
}
