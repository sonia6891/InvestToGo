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
        .onChange(of: slots) { failure = nil }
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
        DeckSlotsEditor(slots: $slots, candidates: funds, game: game, series: { self.series($0) })
        if let failure { BattleErrorCard(failure) }
        submitButton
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
