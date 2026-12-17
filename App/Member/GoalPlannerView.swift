import SwiftUI
import UIKit

/// The 存錢目標反推 form, kept between visits and synced with the account (GOAL-PERSIST: `SyncSettings.all` lists the
/// same keys, as strings). Kept as typed, so a value left half-typed comes back as it was.
enum GoalPlannerSettings {
    static let targetKey = "goalPlanner.target", yearsKey = "goalPlanner.years"
    static let currentKey = "goalPlanner.current", returnKey = "goalPlanner.return"
    static let keys = [targetKey, yearsKey, currentKey, returnKey]

    /// `--ui-testing --reset` starts as a fresh install: 3,000,000 in 10 years, from nothing, at 6% a year.
    static func reset(_ arguments: [String], defaults: UserDefaults = .standard) {
        guard arguments.contains("--ui-testing"), arguments.contains("--reset") else { return }
        for key in keys { defaults.removeObject(forKey: key) }
    }
}

/// 存錢目標反推 (spec 5.x, 怪獸會員): from a target amount back to the monthly amount, in three scenarios.
struct GoalPlannerView: View {
    @Environment(\.skin) private var skin
    @AppStorage(GoalPlannerSettings.targetKey) private var targetText = "3000000"
    @AppStorage(GoalPlannerSettings.yearsKey) private var yearsText = "10"
    @AppStorage(GoalPlannerSettings.currentKey) private var currentText = "0"
    @AppStorage(GoalPlannerSettings.returnKey) private var returnText = "6"

    /// A typed number, read with the phone region's decimal separator.
    private func number(_ text: String) -> Double? { typedNumber(text) }

    var body: some View {
        Page {
            ToolPageHeader(code: "TARGET", title: "存錢目標反推", subtitle: "設定目標，算出每月要投多少")
            MemberLock(.goalPlanner) { planner } preview: { preview }
            Text("情境試算，不是預測或保證。").skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
        }
        .navigationTitle("存錢目標反推").navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder private var planner: some View {
        SkinSection("你的目標") {
            field("目標金額", placeholder: "目標", text: $targetText, unit: "元")
            SkinDivider(seed: 1)
            field("年數", placeholder: "年", text: $yearsText, unit: "年")
            SkinDivider(seed: 2)
            field("目前已有", placeholder: "已有", text: $currentText, unit: "元")
            SkinDivider(seed: 3)
            // A loss-making assumption needs the minus sign, which the number pad lacks.
            field("假設年報酬", placeholder: "%", text: $returnText, unit: "%", keyboard: .numbersAndPunctuation)
        }
        let target = number(targetText), years = typedWhole(yearsText), current = number(currentText) ?? 0, annual = number(returnText)
        if let target, let years, let annual, target > 0, (1...60).contains(years), current >= 0, abs(annual) <= 30 {
            results(GoalPlanner.scenarios(target: target, years: years, current: current, annualReturn: annual))
        } else {
            SkinCard {
                Text("請輸入目標金額、1–60 年、目前已有金額與 −30 到 30 之間的年報酬。")
                    .skinFont(.body(14)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    private func field(_ title: String, placeholder: String, text: Binding<String>, unit: String,
                       keyboard: UIKeyboardType = .decimalPad) -> some View {
        SkinFormRow(title) {
            SkinField(placeholder, text: text, unit: unit, keyboard: keyboard).frame(maxWidth: 180)
        }
    }

    private func results(_ rows: [(scenario: ComboScenario, annualReturn: Double, monthly: Double)]) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 4) {
                Text("每月需投入").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                if rows.indices.contains(1) {
                    Text("\(money(rows[1].monthly)) 元").skinFont(.big(32)).foregroundStyle(skin.color(\.ink))
                        .lineLimit(1).minimumScaleFactor(0.6)
                        .accessibilityIdentifier("goal-planner-monthly")
                    Text("基準情境，年報酬 \(decimal(rows[1].annualReturn))%").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                }
                ForEach(rows.indices, id: \.self) { i in
                    SkinDivider(seed: UInt64(i + 4)).padding(.top, 6)
                    scenarioRow(rows[i].scenario.rawValue, rate: decimal(rows[i].annualReturn), monthly: money(rows[i].monthly))
                }
            }
        }
    }

    private func scenarioRow(_ name: String, rate: String, monthly: String) -> some View {
        HStack(spacing: 8) {
            Text(name).skinFont(.title(14)).foregroundStyle(skin.color(\.ink))
            Text("年報酬 \(rate)%").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
            Spacer(minLength: 4)
            Text("\(monthly) 元／月").skinFont(.mono(13)).foregroundStyle(skin.color(\.ink))
        }
        .frame(minHeight: 32)
        .accessibilityElement(children: .combine)
    }

    private var preview: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 4) {
                Text("每月需投入").skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                Text("18,465 元").skinFont(.big(32)).foregroundStyle(skin.color(\.ink))
                ForEach([("樂觀", "9", "15,813"), ("基準", "6", "18,465"), ("保守", "-1", "26,266")], id: \.0) { row in
                    scenarioRow(row.0, rate: row.1, monthly: row.2).padding(.top, 6)
                }
            }
        }
    }
}
