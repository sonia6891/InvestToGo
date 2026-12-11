import SwiftUI

/// What the coin plate explains (LOBBY-PLATES), from the rules themselves, and where coins go: 金幣商店 (使用者
/// 2026-12-06), which sells looks only.
enum CoinInfo {
    struct Way: Equatable {
        let title: String
        let note: String
    }

    static let ways: [Way] = [
        Way(title: "得到經驗時", note: "每 1 點經驗也給 1 枚金幣：記下定投、完成本月任務、收進新圖鑑卡、記一筆配息、對帳"),
        Way(title: "對戰贏了", note: "每場 +\(Battle.winCoins) 枚，每天前 \(Battle.paidWinsPerDay) 場勝利有金幣；輸了不扣"),
    ]

    /// What the coins are for: the shop's looks, and nothing else.
    static let spending = "金幣可以在金幣商店換卡框、卡背和大廳裝飾。造型只改變外觀，不會讓卡片變強，也不能換成錢或訓練點。"
}

/// The coin plate's sheet: how many coins there are, the way to 金幣商店, and how coins are earned. The balance is read
/// from the records, so it is right again after shopping.
struct CoinInfoSheet: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let coins = max(0, (store.data.game ?? GameState()).coins)
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    SkinCard {
                        HStack(spacing: 14) {
                            // The lobby plate's own coin, not 配息's picture (使用者 2026-12-07).
                            LobbyCoin().frame(width: 44, height: 44).padding(4)
                            VStack(alignment: .leading, spacing: 3) {
                                Text("金幣").skinFont(.title(15)).skinForeground(\.sub)
                                Text(coins.formatted()).skinFont(.big(28)).monospacedDigit().skinForeground(\.ink)
                                    .lineLimit(1).minimumScaleFactor(0.6)
                            }
                            Spacer(minLength: 0)
                        }
                        .accessibilityElement(children: .combine)
                    }
                    shopLink
                    SkinSection("怎麼得到金幣", footer: CoinInfo.spending) {
                        ForEach(Array(CoinInfo.ways.enumerated()), id: \.offset) { index, way in
                            if index > 0 { SkinDivider(seed: UInt64(61 + index)) }
                            SkinFormRow(way.title, subtitle: way.note) { EmptyView() }
                        }
                    }
                }
                .padding(.horizontal, 20).padding(.vertical, 16)
            }
            .background(skin.color(\.page).ignoresSafeArea())
            .navigationTitle("金幣").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button("完成") { dismiss() }.tint(skin.color(\.accent)).accessibilityIdentifier("lobby-info-done")
                }
            }
        }
        .accessibilityIdentifier("lobby-coins-sheet")
    }

    /// Into 金幣商店, inside this sheet: the lobby stays where it was underneath.
    private var shopLink: some View {
        NavigationLink {
            CoinShopView().silencesScrollTop()
        } label: {
            Text("逛逛金幣商店")
        }
        .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("逛逛金幣商店"), stretch: true))
        .accessibilityHint("用金幣換卡框、卡背和大廳裝飾")
        .accessibilityIdentifier("lobby-coin-shop")
    }
}
