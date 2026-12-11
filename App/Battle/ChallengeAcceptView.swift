import SwiftUI

/// 應戰 (contract 2026-12-06 §C.5): who sent the challenge and the five cards it brings (their order and training stay
/// hidden until the battle), then 「挑牌組應戰」. Opened from 對戰首頁's code field and from a challenge link.
struct ChallengeAcceptView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var service = BattleService.shared
    @ObservedObject private var account = AccountStore.shared
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    private let code: String
    @State private var preview: ChallengePreview?
    @State private var failure: String?

    init(code: String) { self.code = code }

    var body: some View {
        Page {
            if let preview {
                summary(preview)
                cards(preview)
                pickButton
            } else if let failure {
                BattleErrorCard(failure)
                if account.session == nil {
                    NavigationLink(value: AppRoute.account) { Text("登入帳號") }
                        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("登入帳號"), stretch: true))
                        .accessibilityIdentifier("battle-sign-in")
                }
                homeButton
            } else {
                loading
            }
            BattleDisclaimer()
        }
        .navigationTitle("應戰").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task { await load() }
    }

    private var loading: some View {
        VStack(spacing: 10) {
            ProgressView().tint(skin.color(\.accent))
            Text("正在讀取挑戰碼 \(code)…").skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 40)
    }

    private func summary(_ preview: ChallengePreview) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 6) {
                Text("\(preview.challenger) 向你挑戰")
                    .skinFont(.title(20))
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("challenge-title")
                Text("挑戰碼 \(preview.code)　\(BattleText.daysLeft(BattleDeck.daysLeft(until: preview.expiresAt, now: Date())))")
                    .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
            }
        }
    }

    private func cards(_ preview: ChallengePreview) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionHeading(title: "對手的 5 張卡", subtitle: "出戰順序和等級，開打才知道")
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                ForEach(preview.cards, id: \.self) { card in
                    BattleCardTile(code: card.code, series: series(card), name: DexCharacters.name(card.code) ?? store.name(for: card.code),
                                   compact: true)
                }
            }
        }
    }

    private var pickButton: some View {
        Button { navigation.push(.deckBuilder(preselect: nil, challenge: code)) } label: { Text("挑牌組應戰") }
            .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("挑牌組應戰"), stretch: true))
            .accessibilityIdentifier("challenge-pick")
    }

    private var homeButton: some View {
        Button { navigation.openIn(.find, .battleHome) } label: { Text("回對戰首頁") }
            .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of("回對戰首頁"), stretch: true))
            .accessibilityIdentifier("battle-back-home")
    }

    /// The series the server sent; a key this build does not know falls back to the catalogue's, then to 主題.
    private func series(_ card: PreviewCard) -> DexSeries {
        card.dexSeries ?? DexSeries.bundledSeries[card.code] ?? .theme
    }

    private func load() async {
        guard preview == nil else { return }
        guard account.session != nil else {
            failure = BattleText.signedOut
            return
        }
        do {
            preview = try await service.peek(code: code)
            failure = nil
        } catch {
            failure = BattleService.message(error)
        }
    }
}
