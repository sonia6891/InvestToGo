import SwiftUI

/// The wall's groups, each in catalog order: the saving habits, the dex, the battles. A group with nothing on the wall
/// is left out.
struct AchievementGroup: Identifiable {
    let title: String
    let items: [Achievement]
    var id: String { title }

    static func of(_ wall: [Achievement]) -> [AchievementGroup] {
        let battle: Set<String> = Set(Achievements.battleIDs)
        let seriesIDs: [String] = DexSeries.allCases.map { (series: DexSeries) -> String in Achievements.seriesId(series) }
        let dex: Set<String> = Set(["dexCollector"] + seriesIDs)
        let groups: [AchievementGroup] = [
            AchievementGroup(title: "存股習慣", items: wall.filter { !battle.contains($0.id) && !dex.contains($0.id) }),
            AchievementGroup(title: "圖鑑", items: wall.filter { dex.contains($0.id) }),
            AchievementGroup(title: "對戰", items: wall.filter { battle.contains($0.id) }),
        ]
        return groups.filter { !$0.items.isEmpty }
    }
}

/// 成就 (spec 5.11): the 3D target top right, 「成就」 and how many are unlocked, then the badges in three groups.
/// Unlocked: the skin's stage with an object and the day it was reached. Locked: the stage's empty outline with 「?」,
/// a progress bar and the numbers. A tap opens the badge's sheet: how to earn it, its progress or its date
/// (`AchievementDetailSheet`). One whose feature is not in the app yet is left off the wall (`Achievements.shown`);
/// were it shown (`Upcoming.visible`), it would say 「即將推出」 instead of a bar stuck at 0 (ruling R31).
/// Goals are counts, never money (spec 6.5).
struct AchievementsView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    /// The badge whose sheet is open.
    @State private var detail: Achievement?
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 10, alignment: .top), count: 3)

    var body: some View {
        let game = store.data.game ?? GameState(), now = Date()
        let wall = Achievements.shown()
        let unlocked = wall.filter { game.unlocked[$0.id] != nil }.count
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                header(unlocked: unlocked, total: wall.count).enterStagger(0)
                DexBookLink().enterStagger(1)
                ForEach(Array(AchievementGroup.of(wall).enumerated()), id: \.element.id) { index, group in
                    groupSection(group, game: game, now: now).enterStagger(index + 1)
                }
            }
            .padding(.horizontal, 20).padding(.top, 8).padding(.bottom, 24)
        }
        .modifier(ReportsScrollTop())
        .background(skin.color(\.page).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        .sheet(item: $detail) { item in
            AchievementDetailSheet(item: item, game: store.data.game ?? GameState(), records: store.data)
                .environment(\.skin, skin)
        }
        .onAppear {
            // A check here too, for what time alone reaches (a holding's first anniversary): the store checks after
            // every game change. Anything waiting to be celebrated is on the wall now, so it is not shown again.
            try? store.updateGame { _ = $0.refreshAchievements(store.data, now: Date()) }
            store.clearPendingUnlocks()
            AchievementSeen.shared.visited()
        }
        // Unlocked while the wall was up: seen as well.
        .onDisappear { AchievementSeen.shared.visited() }
    }

    private func header(unlocked: Int, total: Int) -> some View {
        HStack(alignment: .top) {
            VStack(alignment: .leading, spacing: 6) {
                Text("BADGE×\(String(format: "%03d", unlocked))").skinFont(.mono(11)).tracking(1.5).skinForeground(\.sub)
                Text("成就").skinFont(.title(34)).skinForeground(\.ink)
                Text("已解鎖 \(unlocked) / \(total)").skinFont(.mono(12)).skinForeground(\.sub)
                    .accessibilityIdentifier("achievements-count")
            }
            Spacer()
            SkinImage(.achievements).frame(width: 96, height: 96).accessibilityHidden(true)
        }
    }

    private func groupSection(_ group: AchievementGroup, game: GameState, now: Date) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionHeading(title: group.title)
            LazyVGrid(columns: columns, spacing: 20) {
                ForEach(group.items) { item in badge(item, game: game, now: now) }
            }
        }
    }

    private func badge(_ item: Achievement, game: GameState, now: Date) -> some View {
        let date = game.unlocked[item.id]
        let goal = max(item.goal(for: game), 1)
        let progress = min(max(item.progress(game, store.data, now), 0), goal)
        return Button { detail = item } label: {
            AchievementBadge(item: item, date: date, progress: progress, goal: goal)
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(item.title)
        .accessibilityValue(date.map { "已解鎖 \(Self.day($0))" } ?? (item.comingSoon ? Self.comingSoon : "\(progress) / \(goal)"))
        .accessibilityHint("看達成條件")
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("achievement-\(item.id)")
    }

    static let comingSoon = "即將推出"

    /// The object on an unlocked badge, from the skin's own art.
    static func art(_ id: String) -> SkinArtName {
        switch id {
        case "dividendStreak": return .dividends
        case "holdingAnniversary": return .crown
        case "dcaPunchCard": return .heroDollar
        case "steadyYear": return .pocketIcon
        case "reconcileMaster": return .tools
        case "feeSaver": return .fees
        case "checkupDone": return .goal
        case "dexCollector": return .find
        case "exDividendSkin": return .badge
        case "yearReport": return .calc
        case "dividendMilestone": return .crown
        case "dexSeriesMarketCap": return DexCard.art(.marketCap)
        case "dexSeriesHighDividend": return DexCard.art(.highDividend)
        case "dexSeriesBond": return DexCard.art(.bond)
        case "dexSeriesTheme": return DexCard.art(.theme)
        case "battleFirst": return .goal
        case "battleFirstWin": return .badge
        case "battleAllSeries": return .achievements
        case "battleWins10": return .crown
        default: return .badge
        }
    }

    private static let dayFormat: DateFormatter = {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = GameRules.taipei.timeZone
        f.dateFormat = "yyyy.MM.dd"
        return f
    }()
    static func day(_ date: Date) -> String { dayFormat.string(from: date) }
}

/// One badge on the wall. Unlocked: the skin's stage with the object, the title and the day. Locked: the stage's empty
/// outline with 「?」, the title, the skin's bar and 「x / goal」 (or 「即將推出」).
struct AchievementBadge: View {
    let item: Achievement
    let date: Date?
    let progress: Int
    let goal: Int

    var body: some View {
        VStack(spacing: 6) {
            if let date {
                SkinStage(size: 84) { SkinImage(AchievementsView.art(item.id)).padding(18) }
                Text(item.title).skinFont(.title(12)).skinForeground(\.ink)
                    .multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
                Text(AchievementsView.day(date)).skinFont(.mono(10)).skinForeground(\.sub)
            } else {
                SkinStage(size: 84, locked: true) { Text("?").skinFont(.big(30)).skinForeground(\.dim) }
                Text(item.title).skinFont(.title(12)).skinForeground(\.sub)
                    .multilineTextAlignment(.center).lineLimit(2).minimumScaleFactor(0.8)
                if item.comingSoon {
                    Text(AchievementsView.comingSoon).skinFont(.mono(10)).skinForeground(\.sub)
                } else {
                    SkinBar(value: Double(progress) / Double(max(goal, 1)), height: 8).frame(width: 64)
                    Text("\(progress) / \(goal)").skinFont(.mono(10)).skinForeground(\.sub)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .contentShape(Rectangle())
    }
}
