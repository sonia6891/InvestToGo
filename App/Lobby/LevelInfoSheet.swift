import SwiftUI

/// Which explanation the lobby's top plates have open (LOBBY-PLATES): the level medal, or the coins.
enum LobbyInfo: String, Identifiable {
    case level, coins
    var id: String { rawValue }
}

/// What the level plate explains, read from the rules themselves so the sheet never drifts from them.
enum LevelInfo {
    struct Way: Equatable {
        let title: String
        let points: Int
    }

    /// How experience is earned, most first. Every point is also a coin (`GameState.award`).
    static let ways: [Way] = [
        Way(title: "記下本月的定期定額", points: GameRules.xp[.monthlyDCA] ?? 0),
        Way(title: "完成一個本月任務", points: GameRules.xp[.questDone] ?? 0),
        Way(title: "收進一張新的圖鑑卡（每月前 \(GameRules.dexXPPerMonth) 張）", points: GameRules.xp[.firstDexCard] ?? 0),
        Way(title: "記一筆配息（每月前 \(GameRules.dividendXPPerMonth) 筆）", points: GameRules.xp[.dividendLogged] ?? 0),
        Way(title: "完成一次對帳", points: GameRules.xp[.reconciled] ?? 0),
    ]

    struct Progress: Equatable {
        let level: Int
        let title: String
        /// Experience into this level, and what the whole level takes.
        let into: Int
        let needed: Int
        var left: Int { max(0, needed - into) }
        var fraction: Double {
            guard needed > 0 else { return 0 }
            let raw: Double = Double(into) / Double(needed)
            return min(1.0, max(0.0, raw))
        }
    }

    static func progress(xp: Int) -> Progress {
        let level = GameRules.level(xp: xp), step = GameRules.progress(xp: xp)
        return Progress(level: level, title: LevelTitle.of(level), into: step.into, needed: step.needed)
    }

    /// The next title to reach and the level it comes with; nil once the last one is worn.
    static func nextTitle(after level: Int) -> (level: Int, title: String)? {
        guard let step = LevelTitle.steps.first(where: { $0.from > level }) else { return nil }
        return (step.from, step.title)
    }
}

/// The level plate's sheet: the level and its title, the experience still to go, and how experience is earned.
/// On the skin's page, in the skin's cards and fonts, like every other screen.
struct LevelInfoSheet: View {
    let xp: Int
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let progress = LevelInfo.progress(xp: xp)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    header(progress)
                    SkinSection("怎麼得到經驗", footer: "每 1 點經驗也是 1 枚金幣。經驗只會增加，不會因為報酬漲跌而改變。") {
                        ForEach(Array(LevelInfo.ways.enumerated()), id: \.offset) { index, way in
                            if index > 0 { SkinDivider(seed: UInt64(51 + index)) }
                            SkinFormRow(way.title) {
                                Text("+\(way.points) XP").skinFont(.mono(13)).skinForeground(\.ink)
                            }
                        }
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 16)
            }
            .background(skin.color(\.page).ignoresSafeArea())
            .navigationTitle("等級").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }.tint(skin.color(\.accent)).accessibilityIdentifier("lobby-info-done")
                }
            }
        }
        .accessibilityIdentifier("lobby-level-sheet")
    }

    private func header(_ progress: LevelInfo.Progress) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 12) {
                    LobbyMedal(size: 52) {
                        VStack(spacing: -3) {
                            Text("\(progress.level)").skinFont(.big(20))
                            Text("LV").skinFont(.mono(8))
                        }
                        .lineLimit(1).minimumScaleFactor(0.5)
                    }
                    .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 3) {
                        Text("等級 \(progress.level)・\(progress.title)").skinFont(.title(17)).skinForeground(\.ink)
                        Text("\(progress.into) / \(progress.needed) XP").skinFont(.mono(12)).skinForeground(\.sub)
                    }
                }
                Capsule().fill(skin.color(\.sub).opacity(0.3))
                    .overlay(alignment: .leading) {
                        GeometryReader { geo in
                            Capsule().fill(skin.color(\.accent)).frame(width: geo.size.width * progress.fraction)
                        }
                    }
                    .frame(height: 8)
                    .accessibilityHidden(true)
                Text(nextLine(progress)).skinFont(.body(13)).skinForeground(\.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private func nextLine(_ progress: LevelInfo.Progress) -> String {
        var line = "再 \(progress.left) XP 升到等級 \(progress.level + 1)。"
        if let next = LevelInfo.nextTitle(after: progress.level) { line += "等級 \(next.level) 會成為「\(next.title)」。" }
        return line
    }
}
