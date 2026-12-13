import SwiftUI

/// 對戰首頁 (contract 2026-12-06 §C.5): on top the 每日 card (每日簽到 and 每日一題, moved here from the lobby by the
/// 2026-12-13 nav redesign), then the nickname and training points with 「訓練卡片」 (the same 訓練 a card's 圖鑑卡
/// opens, after picking the card), 「怎麼玩」 (open by itself the first time) and 相剋輪, 「發出挑戰」 and a challenge
/// code to accept, the challenges waiting for a friend, and the battles played. Read from the server each time it appears.
struct BattleHomeView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var service = BattleService.shared
    @ObservedObject private var account = AccountStore.shared
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    @State private var code = ""
    @State private var naming = false
    /// 「發出挑戰」 opened the nickname sheet: the deck builder follows once a nickname is saved.
    @State private var issueAfterNaming = false
    @State private var wheel = false
    @State private var howTo = false
    /// 「怎麼玩」 opens by itself only the first time 對戰 is opened.
    @AppStorage("battle.howToSeen") private var howToSeen = false
    /// Why the last refresh failed, said quietly above the waiting challenges.
    @State private var note: String?
    @FocusState private var codeFocused: Bool

    init() {}

    private var game: GameState { store.data.game ?? GameState() }
    private var cardCount: Int { BattleDeck.candidates(collected: game.collected, funds: store.dexFunds).count }
    private var signedIn: Bool { account.session != nil }

    var body: some View {
        let count = cardCount
        let canPlay = signedIn && count >= Battle.deckSize
        Page {
            // 每日簽到 and 每日一題 need no account: first, above the sign-in card.
            DailyCard()
            if !signedIn { signInCard }
            profileCard
            challengeCard(canPlay: canPlay)
            if count < Battle.deckSize { collectCard(count) }
            if signedIn { waitingSection }
            historySection
            BattleDisclaimer()
        }
        .navigationTitle("對戰").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task { await load() }
        .onAppear {
            // Not under UI tests: their flows start on this page and expect it bare.
            if !howToSeen && !AmbientMotion.uiTesting { howToSeen = true; howTo = true }
        }
        .onChange(of: code) { _, value in
            let digits = BattleDeck.codeDigits(value)
            if digits != value { code = digits }
        }
        .sheet(isPresented: $naming, onDismiss: afterNaming) {
            NicknameSheet(initial: service.nickname ?? "")
        }
        .sheet(isPresented: $wheel) { TypeWheelSheet() }
        .sheet(isPresented: $howTo) { BattleHowToSheet() }
    }

    // MARK: Cards

    private var signInCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(BattleText.signedOut).skinFont(.body(15)).fixedSize(horizontal: false, vertical: true)
                NavigationLink(value: AppRoute.account) { Text("登入帳號") }
                    .buttonStyle(SkinButtonStyle(primary: true, horizontal: 20, seed: SkinSeed.of("登入帳號")))
                    .accessibilityIdentifier("battle-sign-in")
            }
        }
    }

    private var profileCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                nicknameRow
                SkinDivider(seed: 2)
                HStack(spacing: 10) {
                    Text("訓練點 \(game.trainingBalance)")
                        .skinFont(.title(15))
                        .accessibilityIdentifier("battle-training")
                    Spacer(minLength: 8)
                    Button { howTo = true } label: { Text("怎麼玩") }
                        .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("怎麼玩")))
                        .accessibilityIdentifier("battle-how-to-open")
                    Button { wheel = true } label: { Text("相剋輪") }
                        .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("相剋輪")))
                        .accessibilityIdentifier("battle-wheel")
                }
                // 訓練 (使用者 2026-12-13, the nav redesign): until now only 圖鑑 › a card › 訓練; here the card is picked first.
                NavigationLink(value: AppRoute.trainingPicker) { Text("訓練卡片") }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("訓練卡片"), stretch: true))
                    .accessibilityIdentifier("battle-train")
            }
        }
    }

    private var nicknameText: String {
        guard let name = service.nickname else { return "還沒有暱稱" }
        return "暱稱：\(name)"
    }

    private var nicknameRow: some View {
        Button { naming = true } label: {
            HStack(spacing: 8) {
                Text(nicknameText).skinFont(.body(15))
                Spacer(minLength: 8)
                Text(service.nickname == nil ? "取暱稱" : "修改").skinFont(.body(13)).foregroundStyle(skin.color(\.accent))
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(!signedIn)
        .accessibilityIdentifier("battle-nickname")
    }

    private func challengeCard(canPlay: Bool) -> some View {
        let ready = canPlay && BattleDeck.isCode(code)
        return SkinSection("挑戰", subtitle: "發出挑戰碼給朋友，或輸入朋友給你的挑戰碼") {
            VStack(alignment: .leading, spacing: 12) {
                Button(action: issue) { Text("發出挑戰") }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("發出挑戰"), stretch: true))
                    .disabled(!canPlay)
                    .opacity(canPlay ? 1 : 0.4)
                    .accessibilityIdentifier("battle-issue")
                // 面對面對戰 (design 2026-12-08 §5.1): no sign-in, no network; its page checks the cards itself.
                NavigationLink(value: AppRoute.faceToFace) { Text(BattleText.f2fTitle) }
                    .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(BattleText.f2fTitle), stretch: true))
                    .accessibilityIdentifier("battle-f2f")
                SkinDivider(seed: 3)
                HStack(spacing: 10) {
                    SkinField("6 位數挑戰碼", text: $code, keyboard: .numberPad, identifier: "battle-code-field", focus: $codeFocused)
                    Button(action: accept) { Text("應戰") }
                        .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("應戰")))
                        .disabled(!ready)
                        .opacity(ready ? 1 : 0.4)
                        .accessibilityIdentifier("battle-code-go")
                }
            }
            .padding(.vertical, 6)
        }
    }

    private func collectCard(_ count: Int) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(BattleText.collectMore(count))
                    .skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("battle-collect")
                NavigationLink(value: AppRoute.dexBook) { Text("去圖鑑看看") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("去圖鑑看看")))
            }
        }
    }

    private var waitingSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: "等待應戰", subtitle: "挑戰碼 7 天內有效")
            if let note {
                Text(note).skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("battle-note")
            }
            if service.waiting.isEmpty {
                Text("目前沒有等待中的挑戰。").skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
            } else {
                ForEach(service.waiting) { battle in waitingRow(battle) }
            }
        }
    }

    private func waitingRow(_ battle: ServerBattle) -> some View {
        SkinCard {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(battle.code).skinFont(.mono(20)).accessibilityLabel("挑戰碼 \(battle.code)")
                    Text(BattleText.daysLeft(BattleDeck.daysLeft(until: battle.expiresAt, now: Date())))
                        .skinFont(.body(12)).foregroundStyle(skin.color(\.sub))
                }
                Spacer(minLength: 8)
                ShareLink(item: BattleShare.text(code: battle.code)) { Text("分享") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 16, seed: SkinSeed.of("分享")))
                    .accessibilityIdentifier("battle-waiting-share-\(battle.code)")
            }
        }
    }

    private var historySection: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: "對戰紀錄")
            if game.battleHistory.isEmpty {
                Text("還沒有對戰紀錄。發出挑戰或應戰之後，每一場都會留在這裡，可以再看回放。")
                    .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                ForEach(game.battleHistory) { record in historyRow(record) }
            }
        }
    }

    /// A battle played: opens its replay. A face-to-face one carries the 「面對面」 tag, beside the link rather than in it
    /// (a link reads as one element, which would hide the tag from VoiceOver's own stop and from the UI tests); a tap
    /// on the tag or the arrow opens the replay as well.
    private func historyRow(_ record: BattleRecord) -> some View {
        SkinCard {
            HStack(spacing: 10) {
                NavigationLink(value: AppRoute.battleReplay(id: record.id)) {
                    HStack(spacing: 10) {
                        if !record.seen {
                            Circle().fill(skin.color(\.up)).frame(width: 9, height: 9).accessibilityLabel("新")
                        }
                        VStack(alignment: .leading, spacing: 3) {
                            Text("\(record.opponent)　\(BattleDeck.outcome(record))").skinFont(.body(15)).lineLimit(1)
                            Text(BattleDeck.dateText(record.playedAt)).skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                        }
                        Spacer(minLength: 8)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("battle-row-\(record.id)")
                if record.kind == .faceToFace {
                    SkinTag("面對面")
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("battle-row-tag-f2f")
                }
                Text("›").skinFont(.title(18)).foregroundStyle(skin.color(\.sub)).accessibilityHidden(true)
            }
        }
        .contentShape(Rectangle())
        .onTapGesture { navigation.push(.battleReplay(id: record.id)) }
    }

    // MARK: Actions

    private func load() async {
        guard signedIn else { return }
        if !service.nicknameLoaded { try? await service.loadNickname() }
        do {
            try await service.refresh(store: store)
            note = nil
        } catch {
            note = BattleService.message(error)
        }
    }

    private func issue() {
        codeFocused = false
        if service.nickname == nil {
            issueAfterNaming = true
            naming = true
        } else {
            navigation.push(.deckBuilder(preselect: nil, challenge: nil))
        }
    }

    private func afterNaming() {
        guard issueAfterNaming else { return }
        issueAfterNaming = false
        if service.nickname != nil { navigation.push(.deckBuilder(preselect: nil, challenge: nil)) }
    }

    private func accept() {
        guard BattleDeck.isCode(code) else { return }
        codeFocused = false
        navigation.push(.challenge(code: code))
    }
}
