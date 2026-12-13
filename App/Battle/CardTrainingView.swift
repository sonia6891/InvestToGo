import SwiftUI

/// 訓練 (contract 2026-12-06 §C.5): one card's level, its 攻守體速 and its moves. Training points come from habits
/// (簽到, 每日一題, 定期定額 …), never from an amount of money, and a collected card trains the same whether it is
/// held or not. Every change goes through `GameState`'s training rules, which say why when one can not happen.
struct CardTrainingView: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    private let code: String
    /// Why the last action did not happen.
    @State private var problem: String?
    @State private var askRespec = false

    init(code: String) { self.code = code }

    private var game: GameState { store.data.game ?? GameState() }
    private var collected: Bool { game.collected[code] != nil }
    private var series: DexSeries { DexSeries.of(store.dexFund(code)) }
    /// The card as it would go into a deck: its level, stat points and level-10 choice as the rules use them.
    private var card: DeckCard { game.deckCard(code: code, order: 1, series: series) }

    var body: some View {
        let current = card
        Page {
            BattleCardTile(code: code, series: current.series, card: current,
                           name: DexCharacters.name(code) ?? store.name(for: code))
            if !collected { notCollected }
            levelCard(current)
            if let problem { problemText(problem) }
            statsSection(current)
            movesSection(current)
            sourcesSection
            BattleDisclaimer()
        }
        .navigationTitle("訓練").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .confirmationDialog("重新分配素質？", isPresented: $askRespec, titleVisibility: .visible) {
            Button("重新分配", role: .destructive) { apply { $0.respec(code: code, now: Date()) } }
            Button("取消", role: .cancel) {}
        } message: {
            Text("素質點全部拿回來重新分配，Lv10 的選擇也可以重選。等級不變，訓練點不會退回；每張卡每個月可以用一次。")
        }
    }

    // MARK: Sections

    private var notCollected: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(TrainingError.notCollected.message)
                    .skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("training-not-collected")
                NavigationLink(value: AppRoute.dexBook) { Text("去圖鑑看看") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("去圖鑑看看")))
            }
        }
    }

    private func levelCard(_ current: DeckCard) -> some View {
        let level = current.level
        let atMax = level >= Training.maxLevel
        let canLevel = collected && !atMax
        let next: String = atMax ? TrainingError.maxLevel.message : "升到 Lv\(level + 1) 要 \(Training.cost(level: level)) 點"
        return SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text("Lv\(level)").skinFont(.big(40)).accessibilityIdentifier("training-level")
                    Spacer(minLength: 8)
                    Text("訓練點 \(game.trainingBalance)").skinFont(.title(15)).accessibilityIdentifier("training-balance")
                }
                SkinBar(value: Double(level) / Double(Training.maxLevel), height: 10, label: "等級")
                Text(next).skinFont(.body(13)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
                if !atMax {
                    Button { apply { $0.levelUp(code: code) } } label: { Text("升級") }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("升級"), stretch: true))
                        .disabled(!canLevel)
                        .opacity(canLevel ? 1 : 0.4)
                        .accessibilityIdentifier("training-levelup")
                }
            }
        }
    }

    private func problemText(_ message: String) -> some View {
        Text(message)
            .skinFont(.body(13))
            .foregroundStyle(skin.color(\.accent))
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("training-error")
    }

    private func statsSection(_ current: DeckCard) -> some View {
        let free = collected ? game.freePoints(code) : 0
        return SkinSection("素質", subtitle: "可以分配 \(free) 點，升一級多 1 點") {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(BattleStat.allCases, id: \.self) { stat in
                    statRow(stat, card: current, enabled: free > 0)
                }
                SkinDivider(seed: 7)
                respecRow(current)
            }
        }
    }

    private func statRow(_ stat: BattleStat, card current: DeckCard, enabled: Bool) -> some View {
        HStack(spacing: 10) {
            Text("\(stat.label) \(current.alloc.value(stat))（\(current.alloc[stat]) 點）")
                .skinFont(.mono(15))
                .accessibilityIdentifier("training-value-\(stat.rawValue)")
            Spacer(minLength: 8)
            Button { apply { $0.allocate(code: code, stat: stat) } } label: { Text("＋1") }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("stat-\(stat.rawValue)")))
                .disabled(!enabled)
                .opacity(enabled ? 1 : 0.4)
                .accessibilityLabel("\(stat.label)加 1 點")
                .accessibilityIdentifier("training-stat-\(stat.rawValue)")
        }
        .padding(.vertical, 6)
    }

    private func respecRow(_ current: DeckCard) -> some View {
        let monthFree = game.canRespec(code: code, now: Date())
        // Nothing handed out and nothing chosen: a respec would only use up the month.
        let enabled = collected && monthFree && (current.alloc.total > 0 || current.lv10 != nil)
        let note: String = monthFree ? "每張卡每個月可以重新分配一次，等級不變。" : "這個月用過了，下個月可以再用。"
        return VStack(alignment: .leading, spacing: 6) {
            Button { askRespec = true } label: { Text("重新分配") }
                .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("重新分配")))
                .disabled(!enabled)
                .opacity(enabled ? 1 : 0.4)
                .accessibilityIdentifier("training-respec")
            Text(note).skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
        }
        .padding(.vertical, 8)
    }

    private func movesSection(_ current: DeckCard) -> some View {
        let enhanced = current.level >= Training.enhanceLevel
        let subtitle: String = enhanced ? "Lv\(Training.enhanceLevel) 起，招式變強" : "練到 Lv\(Training.enhanceLevel)，招式會變強"
        return SkinSection(enhanced ? "招式強化" : "招式", subtitle: subtitle) {
            VStack(alignment: .leading, spacing: 10) {
                ForEach(BattleMoves.moves(for: current), id: \.self) { move in
                    moveRow(move, enhanced: enhanced)
                }
                SkinDivider(seed: 8)
                lv10Part(current)
            }
            .padding(.vertical, 8)
        }
    }

    private func moveRow(_ move: BattleMove, enhanced: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(move.name).skinFont(.title(15))
            Text(enhanced ? move.enhancedSummary : move.summary)
                .skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                .fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }

    /// Level 10's milestone: a second move or the stronger type bonus, picked once (a respec clears it).
    @ViewBuilder private func lv10Part(_ current: DeckCard) -> some View {
        if current.level < Training.maxLevel {
            Text("練到 Lv10 可以選一個：學第二招，或讓相剋的加成從 ×1.5 變成 ×1.7。")
                .skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
        } else if let choice = current.lv10 {
            Text(choice == .move ? "Lv10：學會了第二招" : "Lv10：相剋加成 ×1.7")
                .skinFont(.body(13))
                .accessibilityIdentifier("training-lv10-chosen")
        } else {
            lv10Choice
        }
    }

    private var lv10Choice: some View {
        let second = BattleMoves.second(for: code)
        let enabled = collected
        return VStack(alignment: .leading, spacing: 8) {
            Text("Lv10 選一個（重新分配素質時可以重選）").skinFont(.title(14))
            Button { apply { $0.chooseLv10(code: code, choice: .move) } } label: { Text("學第二招：\(second.name)") }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("lv10-move"), stretch: true))
                .disabled(!enabled)
                .accessibilityIdentifier("training-lv10-move")
            Text(second.enhancedSummary)
                .skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
            Button { apply { $0.chooseLv10(code: code, choice: .boost) } } label: { Text("相剋 ×1.7") }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("lv10-boost"), stretch: true))
                .disabled(!enabled)
                .accessibilityIdentifier("training-lv10-boost")
            Text("剋到對方時，傷害從 ×1.5 變成 ×1.7。")
                .skinFont(.body(12)).foregroundStyle(skin.color(\.sub)).fixedSize(horizontal: false, vertical: true)
        }
    }

    private var sourcesSection: some View {
        SkinSection("訓練點怎麼來", footer: "訓練點只看習慣，跟投入多少錢沒有關係。") {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Training.Source.allCases, id: \.self) { source in
                    HStack(spacing: 8) {
                        Text(source.label).skinFont(.body(14))
                        Spacer(minLength: 8)
                        Text("\(source.cadence) +\(source.points)")
                            .skinFont(.mono(13)).foregroundStyle(skin.color(\.accent))
                    }
                    .padding(.vertical, 6)
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }

    // MARK: Actions

    /// Runs one training rule and saves it; the rule's reason (or the save's error) shows when nothing happened.
    private func apply(_ change: (inout GameState) -> TrainingError?) {
        var failure: TrainingError?
        do {
            try store.updateGame { failure = change(&$0) }
            problem = failure?.message
        } catch {
            problem = error.localizedDescription
        }
    }
}

/// 訓練 from 對戰首頁's 「訓練卡片」 (使用者 2026-12-13, the nav redesign; until then 訓練 was only on a card's 圖鑑卡): the
/// training points, then every collected card that can fight (`BattleDeck.candidates`, as 挑牌組 lists them), each with
/// its level and 攻守體速, opening the same 訓練 its 圖鑑卡 opens (`CardTrainingView`).
struct TrainingPickerView: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dynamicTypeSize) private var typeSize

    init() {}

    /// Three cards a row; two at the accessibility text sizes, so the names and numbers stay readable.
    private var columns: [GridItem] {
        Array(repeating: GridItem(.flexible(), spacing: 8), count: typeSize.isAccessibilitySize ? 2 : 3)
    }

    var body: some View {
        let game = store.data.game ?? GameState()
        let funds = BattleDeck.candidates(collected: game.collected, funds: store.dexFunds)
        Page {
            SkinCard {
                VStack(alignment: .leading, spacing: 8) {
                    Text("訓練點 \(game.trainingBalance)")
                        .skinFont(.title(17))
                        .accessibilityIdentifier("train-pick-balance")
                    Text("選一張卡，用訓練點升級、分配素質。")
                        .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                        .fixedSize(horizontal: false, vertical: true)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            if funds.isEmpty {
                emptyCard
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    SectionHeading(title: "我的卡")
                    LazyVGrid(columns: columns, spacing: 8) {
                        ForEach(funds, id: \.id) { fund in tile(fund, game: game) }
                    }
                }
            }
            BattleDisclaimer()
        }
        .navigationTitle("訓練").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
    }

    private func tile(_ fund: Fund, game: GameState) -> some View {
        let card = game.deckCard(code: fund.id, order: 1, series: DexSeries.of(fund))
        return NavigationLink(value: AppRoute.cardTraining(code: fund.id)) {
            BattleCardTile(code: fund.id, series: card.series, card: card,
                           name: DexCharacters.name(fund.id) ?? fund.name, compact: true)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("train-pick-\(fund.id)")
    }

    /// No card collected yet: where they come from.
    private var emptyCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("還沒有收集到圖鑑卡。在圖鑑收集卡之後，就能在這裡訓練。")
                    .skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("train-pick-empty")
                NavigationLink(value: AppRoute.dexBook) { Text("去圖鑑看看") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("去圖鑑看看")))
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}
