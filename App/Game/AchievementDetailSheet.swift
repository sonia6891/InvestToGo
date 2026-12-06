import SwiftUI

/// One achievement up close (ACH-DETAILS), opened by a tap on its badge: the badge on the skin's stage, how to earn it
/// (`Achievement.detail`), and either how far along it is or the day it was reached. Goals are counts, never money
/// (spec 6.5).
struct AchievementDetailSheet: View {
    let item: Achievement
    let progress: Int
    let goal: Int
    let unlockedAt: Date?
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss

    init(item: Achievement, game: GameState, records: Portfolio, now: Date = Date()) {
        self.item = item
        let goal = max(item.goal(for: game), 1)
        self.goal = goal
        self.progress = min(max(item.progress(game, records, now), 0), goal)
        self.unlockedAt = game.unlocked[item.id]
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                closeRow
                badge
                Text(item.title).skinFont(.title(24)).foregroundStyle(skin.color(\.ink))
                    .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("ach-detail-title")
                if !item.detail.isEmpty {
                    Text(item.detail).skinFont(.body(15)).foregroundStyle(skin.color(\.sub))
                        .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                        .accessibilityIdentifier("ach-detail-how")
                }
                status
            }
            .padding(.horizontal, 20).padding(.bottom, 24)
            .frame(maxWidth: .infinity)
        }
        .background(skin.color(\.page).ignoresSafeArea())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("ach-detail")
    }

    private var closeRow: some View {
        HStack {
            Spacer()
            Button { dismiss() } label: {
                Text("×").skinFont(.title(22)).foregroundStyle(skin.color(\.sub))
                    .frame(width: 44, height: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("關閉")
            .accessibilityIdentifier("ach-detail-close")
        }
    }

    private var badge: some View {
        SkinStage(size: 140, locked: unlockedAt == nil) {
            if unlockedAt != nil {
                SkinImage(AchievementsView.art(item.id)).padding(30)
            } else {
                Text("?").skinFont(.big(48)).foregroundStyle(skin.color(\.dim))
            }
        }
        .accessibilityHidden(true)
    }

    private var status: some View {
        SkinCard {
            if let unlockedAt {
                VStack(alignment: .leading, spacing: 6) {
                    Text("達成日期").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                    Text(AchievementsView.day(unlockedAt)).skinFont(.title(18))
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("ach-detail-date")
            } else if item.comingSoon {
                Text(AchievementsView.comingSoon).skinFont(.body(14)).foregroundStyle(skin.color(\.sub))
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text("進度").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                        Spacer()
                        Text("\(progress) / \(goal)").skinFont(.mono(14))
                            .accessibilityIdentifier("ach-detail-progress")
                    }
                    SkinBar(value: Double(progress) / Double(goal), label: "\(item.title)進度")
                    Text(Self.remaining(progress: progress, goal: goal)).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                }
            }
        }
    }

    /// The line under the bar: what is left, as a count.
    nonisolated static func remaining(progress: Int, goal: Int) -> String {
        let left = max(goal - progress, 0)
        return left == 0 ? "已達標，下次打開成就就會解鎖。" : "還差 \(left)"
    }
}
