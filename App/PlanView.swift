import SwiftUI
import Charts


/// 股息複利試算: the design's form on top of the legacy plan model (monthly compounding, distributions paid out of the position).
struct PlanView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var plan = LegacyPlan(principal: 300000, monthly: 10000, years: 20, totalReturn: 0.06, distributionRate: 0.04, frequency: 4, reinvest: 1, deductionRate: 0)
    @State private var principal = "300000"
    @State private var monthly = "10000"
    @State private var years = "20"
    @State private var returnPercent = "6"
    @State private var yieldPercent = "4"
    @State private var deductionPercent = "0"
    @State private var reinvest = true
    @State private var advanced = false
    @State private var message: String?
    @State private var loaded = false
    var body: some View {
        Page {
            ToolPageHeader(code: "PLAN", title: "股息複利試算", subtitle: "模擬長期投入與股息再投入的複利效果")
            form
            advancedSection
            Button("開始試算") { run() }
                .buttonStyle(SkinButtonStyle(primary: true, seed: 71, stretch: true))
                .accessibilityIdentifier("plan-run")
            if let rows = try? PlanMath.project(plan), let last = rows.last {
                result(rows, last: last)
            } else {
                Text("輸入超出範圍，請檢查金額、年數（1–50 年）與比率。").skinFont(.body(13)).foregroundStyle(Palette.red)
            }
            if let message { Text(message).skinFont(.body(12)).skinForeground(\.sub) }
            Text("年化報酬率換算月複利，配息從投資部位扣除，扣費後依設定再投入或保留現金，每月底追加投入。配息不是額外報酬；這是情境試算，不是歷史績效或保證收益。")
                .skinFont(.body(11)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
        }
        .navigationTitle("股息複利試算").navigationBarTitleDisplayMode(.inline)
        .onAppear {
            guard !loaded else { return }; loaded = true
            if let saved = store.data.legacyPlan { plan = saved }
            // No plan saved yet: start from the monthly amount chosen in onboarding (final review I5).
            else if let chosen = Onboarding.monthlyDefault() { plan.monthly = Double(chosen) }
            principal = String(Int(plan.principal)); monthly = String(Int(plan.monthly)); years = String(plan.years)
            // Plain numbers in the region's decimal mark, never display text (decimal(4.5) is "4,5" in de-DE).
            returnPercent = plainNumber(plan.totalReturn * 100, maxFractionDigits: 2); yieldPercent = plainNumber(plan.distributionRate * 100, maxFractionDigits: 2)
            deductionPercent = plainNumber(plan.deductionRate * 100, maxFractionDigits: 2); reinvest = plan.reinvest > 0
        }
    }
    private var form: some View {
        SkinSection {
            SkinFormRow("初始投入金額") { SkinField("金額", text: $principal, unit: "元", keyboard: .numberPad, identifier: "plan-principal") }
            SkinDivider(seed: 1)
            SkinFormRow("每月定期投入") { SkinField("金額", text: $monthly, unit: "元", keyboard: .numberPad, identifier: "plan-monthly") }
            SkinDivider(seed: 2)
            SkinFormRow("投資年期") { SkinField("年", text: $years, unit: "年", keyboard: .numberPad) }
            SkinDivider(seed: 3)
            // A minus sign is allowed: a negative return is a scenario too.
            SkinFormRow("預估年化報酬率") { SkinField("%", text: $returnPercent, unit: "%", keyboard: .numbersAndPunctuation) }
            SkinDivider(seed: 4)
            Toggle("股息再投入", isOn: $reinvest).toggleStyle(.skin)
        }
    }
    /// 進階：配息假設, folded away until asked for.
    private var advancedSection: some View {
        VStack(alignment: .leading, spacing: 10) {
            Button { advanced.toggle() } label: {
                HStack(spacing: 6) {
                    Text("進階：配息假設").skinFont(.title(14)).skinForeground(\.ink)
                    Image(systemName: advanced ? "chevron.up" : "chevron.down").font(.caption.bold()).foregroundStyle(skin.color(\.sub))
                    Spacer(minLength: 0)
                }
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(advanced ? "展開" : "收合")
            if advanced {
                SkinSection {
                    SkinFormRow("預估殖利率") { SkinField("%", text: $yieldPercent, unit: "%", keyboard: .decimalPad, identifier: "plan-yield") }
                    SkinDivider(seed: 5)
                    VStack(alignment: .leading, spacing: 8) {
                        Text("每年配息次數").skinFont(.body(15)).skinForeground(\.ink)
                        SkinSegmented([1, 2, 4, 12], selection: $plan.frequency, look: .plain, title: { (count: Int) -> String in "\(count) 次" })
                    }
                    .padding(.vertical, 8)
                    SkinDivider(seed: 6)
                    SkinFormRow("配息扣費比例") { SkinField("%", text: $deductionPercent, unit: "%", keyboard: .decimalPad, identifier: "plan-deduction") }
                }
            }
        }
    }
    private func result(_ rows: [PlanYear], last: PlanYear) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("試算結果").skinFont(.title(16)).skinForeground(\.ink)
                    Spacer()
                    SkinTag("假設試算")
                }
                VStack(spacing: 4) {
                    Text("最終資產").skinFont(.body(12)).skinForeground(\.sub)
                    Text("\(money(last.total)) 元").skinFont(.big(30)).skinForeground(\.ink).lineLimit(1).minimumScaleFactor(0.5)
                }
                .frame(maxWidth: .infinity)
                ToolValueRow("總投入金額", value: money(last.contributed))
                ToolValueRow("累積股息", value: money(last.dividends))
                ToolValueRow("報酬率（年化）", value: "\(decimal(plan.totalReturn * 100))%")
                chart(rows)
                Text(plan.reinvest > 0 ? "股息全部再投入。" : "股息不再投入，期末累計保留現金 \(money(last.cash)) 元已含在最終資產中。")
                    .skinFont(.body(12)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
    private func chart(_ rows: [PlanYear]) -> some View {
        let accent = skin.color(\.accent)
        return Chart(rows) { row in
            AreaMark(x: .value("年", row.year), y: .value("資產", row.total))
                .foregroundStyle(LinearGradient(colors: [accent.opacity(0.3), accent.opacity(0.02)], startPoint: .top, endPoint: .bottom))
            LineMark(x: .value("年", row.year), y: .value("資產", row.total)).foregroundStyle(accent)
        }
        .chartYAxis(.hidden)
        .frame(height: 100)
        .accessibilityLabel("資產逐年變化圖")
    }
    private func run() {
        var next = plan
        // Read with the phone region's decimal separator: "4,5" is 4.5 in de-DE.
        next.principal = typedNumber(principal) ?? -1
        next.monthly = typedNumber(monthly) ?? -1
        next.years = typedWhole(years) ?? 0
        next.totalReturn = (typedNumber(returnPercent) ?? 0) / 100
        next.distributionRate = (typedNumber(yieldPercent) ?? 0) / 100
        next.deductionRate = (typedNumber(deductionPercent) ?? 0) / 100
        next.reinvest = reinvest ? 1 : 0
        do {
            try next.validate()
            plan = next
            // Saving a plan finishes the newbie quest 設定第一筆定投 (once ever), in the same write.
            var data = store.data; data.legacyPlan = next
            var game = data.game ?? GameState(); _ = game.complete(.firstPlanSet, now: Date()); data.game = game
            try store.commit(data); message = "已試算並儲存設定。"
        } catch { message = error.localizedDescription }
    }
}
