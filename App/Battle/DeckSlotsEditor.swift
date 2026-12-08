import SwiftUI

/// The deck's five slots and 「我的卡」 grid: tap a card in or out, the arrows reorder. Shared by the cloud challenge
/// (`DeckBuilderView`) and the face-to-face room. It edits the codes only; sending them is the caller's job.
struct DeckSlotsEditor: View {
    @Environment(\.skin) private var skin
    @Binding private var slots: [String]
    private let candidates: [Fund]
    private let game: GameState
    private let series: (String) -> DexSeries

    init(slots: Binding<[String]>, candidates: [Fund], game: GameState, series: @escaping (String) -> DexSeries) {
        _slots = slots
        self.candidates = candidates
        self.game = game
        self.series = series
    }

    var body: some View {
        Group {
            slotsSection
            cardsSection(candidates)
        }
    }

    private var slotsSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: "出戰順序", subtitle: "第 1 張打第 1 回合，先贏 3 回合的一方獲勝")
            ForEach(0..<Battle.deckSize, id: \.self) { index in slot(index) }
        }
    }

    private func slot(_ index: Int) -> some View {
        let code: String? = slots.indices.contains(index) ? slots[index] : nil
        return HStack(spacing: 10) {
            Text("\(index + 1)").skinFont(.mono(16)).foregroundStyle(skin.color(\.sub)).frame(width: 20)
            if let code {
                filledSlot(code, index: index)
            } else {
                Text("空位：從下面點一張卡").skinFont(.body(13)).foregroundStyle(skin.color(\.dim))
                Spacer(minLength: 0)
            }
        }
        .padding(.horizontal, 10).padding(.vertical, 6)
        .frame(minHeight: 60)
        .skinSlotFrame(filled: code != nil, seed: SkinSeed.of("deck-slot-\(index)"))
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("deck-slot-\(index + 1)")
    }

    @ViewBuilder private func filledSlot(_ code: String, index: Int) -> some View {
        let card = game.deckCard(code: code, order: index + 1, series: series(code))
        BattleCharacterArt(code: code, series: card.series).frame(width: 44, height: 44)
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 6) {
                Text(code).skinFont(.mono(14)).foregroundStyle(skin.color(\.ink))
                Text("Lv\(card.level)").skinFont(.mono(11)).foregroundStyle(skin.color(\.accent))
            }
            Text(BattleMoves.moves(for: card).map(\.name).joined(separator: "・"))
                .skinFont(.body(11)).foregroundStyle(skin.color(\.sub)).lineLimit(1)
        }
        Spacer(minLength: 4)
        arrow("chevron.up", label: "往前移", identifier: "deck-up-\(code)", enabled: index > 0) { move(code, by: -1) }
        arrow("chevron.down", label: "往後移", identifier: "deck-down-\(code)", enabled: index < slots.count - 1) { move(code, by: 1) }
    }

    private func arrow(_ symbol: String, label: String, identifier: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: 15, weight: .bold))
                .foregroundStyle(skin.color(enabled ? \.ink : \.dim))
                .frame(width: 36, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .accessibilityLabel(label)
        .accessibilityIdentifier(identifier)
    }

    private func cardsSection(_ funds: [Fund]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: "我的卡", subtitle: "點一下放進牌組，再點一下拿出來")
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                ForEach(funds, id: \.id) { fund in tile(fund) }
            }
        }
    }

    private func tile(_ fund: Fund) -> some View {
        let place = slots.firstIndex(of: fund.id)
        let card = game.deckCard(code: fund.id, order: (place ?? 0) + 1, series: DexSeries.of(fund))
        let full = place == nil && slots.count >= Battle.deckSize
        let spoken: String = place.map { "第 \($0 + 1) 張" } ?? "沒有選"
        return Button { toggle(fund.id) } label: {
            BattleCardTile(code: fund.id, series: card.series, card: card,
                           name: DexCharacters.name(fund.id) ?? fund.name, compact: true)
                .overlay(alignment: .topTrailing) {
                    if let place { badge(place + 1) }
                }
                .opacity(full ? 0.45 : 1)
        }
        .buttonStyle(.plain)
        .accessibilityValue(spoken)
        .accessibilityIdentifier("deck-card-\(fund.id)")
    }

    private func badge(_ number: Int) -> some View {
        Text("\(number)")
            .skinFont(.mono(13))
            .foregroundStyle(skin.onFill(skin.colors.accent))
            .frame(width: 24, height: 24)
            .background(Circle().fill(skin.color(\.accent)))
            .padding(4)
            .accessibilityHidden(true)
    }

    private func toggle(_ code: String) {
        if let index = slots.firstIndex(of: code) {
            slots.remove(at: index)
        } else if slots.count < Battle.deckSize {
            slots.append(code)
        }
    }

    private func move(_ code: String, by step: Int) {
        guard let index = slots.firstIndex(of: code), slots.indices.contains(index + step) else { return }
        slots.swapAt(index, index + step)
    }
}
