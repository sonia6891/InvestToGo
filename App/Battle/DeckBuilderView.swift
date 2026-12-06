import SwiftUI

/// 挑牌組 (contract 2026-12-06 §C.5): five collected cards in the order they fight, then 「發出挑戰」 (the code to send a
/// friend appears on the same screen) or, with `challenge`, 「應戰」 (the replay opens). Each card goes in with its own
/// training; its series comes from the catalogue. Nothing about the funds' figures is shown or sent.
struct DeckBuilderView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var service = BattleService.shared
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    private let preselect: String?
    private let challenge: String?
    /// The cards in their slots, slot 1 first.
    @State private var slots: [String] = []
    @State private var prepared = false
    @State private var sending = false
    @State private var failure: String?
    /// The challenge just issued: its code panel replaces the builder.
    @State private var issued: ServerBattle?
    /// The battle just accepted (its id): coming back from its replay shows the way on, not the builder again.
    @State private var accepted: String?
    @State private var naming = false
    @State private var submitAfterNaming = false

    /// `preselect`: the card brought from its 圖鑑卡 (「拿去對戰」); `challenge`: the code being accepted.
    init(preselect: String?, challenge: String?) {
        self.preselect = preselect
        self.challenge = challenge
    }

    private var game: GameState { store.data.game ?? GameState() }
    private var candidates: [Fund] { BattleDeck.candidates(collected: game.collected, funds: store.dexFunds) }

    var body: some View {
        Page {
            if let issued {
                codePanel(issued)
            } else if let accepted {
                acceptedPanel(accepted)
            } else {
                builder
            }
            BattleDisclaimer()
        }
        .navigationTitle(challenge == nil ? "挑牌組" : "挑牌組應戰").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .onAppear(perform: prepare)
        .sheet(isPresented: $naming, onDismiss: afterNaming) { NicknameSheet() }
    }

    // MARK: Builder

    @ViewBuilder private var builder: some View {
        let funds = candidates
        if funds.count < Battle.deckSize {
            SkinCard {
                Text(BattleText.collectMore(funds.count)).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
            }
        }
        slotsSection
        cardsSection(funds)
        if let failure { BattleErrorCard(failure) }
        submitButton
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

    private var submitButton: some View {
        let ready = slots.count == Battle.deckSize && !sending
        let title = challenge == nil ? "發出挑戰" : "應戰"
        return Button(action: submit) { Text(sending ? "送出中…" : title) }
            .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(title), stretch: true))
            .disabled(!ready)
            .opacity(ready ? 1 : 0.4)
            .accessibilityIdentifier("deck-submit")
    }

    // MARK: After sending

    private func codePanel(_ battle: ServerBattle) -> some View {
        SkinCard {
            VStack(spacing: 12) {
                Text("挑戰碼").skinFont(.title(14)).foregroundStyle(skin.color(\.sub))
                Text(battle.code)
                    .skinFont(.big(46))
                    .foregroundStyle(skin.color(\.ink))
                    .accessibilityIdentifier("battle-code-label")
                Text("7 天內有效").skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                ShareLink(item: BattleShare.text(code: battle.code)) { Text("傳給朋友") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("傳給朋友"), stretch: true))
                    .accessibilityIdentifier("battle-share")
                homeButton
            }
            .frame(maxWidth: .infinity)
        }
    }

    private func acceptedPanel(_ id: String) -> some View {
        SkinCard {
            VStack(spacing: 12) {
                Text("這場已經應戰了").skinFont(.title(17))
                NavigationLink(value: AppRoute.battleReplay(id: id)) { Text("看回放") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("看回放"), stretch: true))
                    .accessibilityIdentifier("deck-replay")
                homeButton
            }
            .frame(maxWidth: .infinity)
        }
    }

    private var homeButton: some View {
        Button { navigation.openIn(.find, .battleHome) } label: { Text("回對戰首頁") }
            .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("回對戰首頁"), stretch: true))
            .accessibilityIdentifier("battle-back-home")
    }

    // MARK: Actions

    private func series(_ code: String) -> DexSeries { DexSeries.of(store.dexFund(code)) }

    private func prepare() {
        guard !prepared else { return }
        prepared = true
        slots = BattleDeck.prefill(preselect: preselect, last: BattleDeck.last(), available: candidates.map(\.id))
    }

    private func toggle(_ code: String) {
        failure = nil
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

    private func submit() {
        guard !sending else { return }
        guard let deck = BattleDeck.deck(slots, game: game, series: { self.series($0) }) else {
            failure = BattleText.deckShape
            return
        }
        failure = nil
        sending = true
        Task {
            defer { sending = false }
            // A nickname first: the server refuses a battle without one.
            if service.nickname == nil { try? await service.loadNickname() }
            guard service.nickname != nil else {
                submitAfterNaming = true
                naming = true
                return
            }
            do {
                if let code = challenge {
                    let id = try await service.accept(code: code, deck: deck, store: store)
                    BattleDeck.save(slots)
                    accepted = id
                    navigation.push(.battleReplay(id: id))
                } else {
                    let battle = try await service.issue(deck: deck)
                    BattleDeck.save(slots)
                    issued = battle
                }
            } catch {
                failure = BattleService.message(error)
            }
        }
    }

    private func afterNaming() {
        guard submitAfterNaming else { return }
        submitAfterNaming = false
        if service.nickname != nil { submit() }
    }
}
