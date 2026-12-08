import SwiftUI

/// What 金幣商店 decides without the screen, so it can be tested.
enum CoinShop {
    /// Said on the page (使用者 2026-12-06): coins buy looks and nothing else.
    static let note = "造型只改變外觀：不會讓卡片變強，也不能換成錢或訓練點。"

    /// What a look's row offers.
    enum Offer: Equatable {
        /// Owned and worn: 取下.
        case wearing
        /// Owned, not worn: 換上.
        case owned
        /// Not owned, and the coins are there: 買.
        case buy
        /// Not owned, and this many coins are missing.
        case short(Int)
    }

    static func offer(_ item: CosmeticItem, in game: GameState) -> Offer {
        if game.owns(item.id) { return game.equipped(item.slot)?.id == item.id ? .wearing : .owned }
        let have = max(0, game.coins)
        return have >= item.price ? .buy : .short(item.price - have)
    }

    /// The collected card the frame is tried on: the one collected last (a tie goes to the lower code); nil before any
    /// card is collected.
    static func previewCard(_ game: GameState) -> String? {
        game.collected.max { a, b in a.value != b.value ? a.value < b.value : a.key > b.key }?.key
    }

    /// The lobby remembers the coins it last showed (`LobbyShownStore`) and replays only a rise; a fall drops the
    /// whole replay. After a purchase the memory goes down by the price too, so coins earned meanwhile (a quest done
    /// before the shop was opened from 工具箱) are still replayed when the lobby comes back.
    static func spendShown(_ price: Int, shown: LobbyShownStore = LobbyShownStore()) {
        guard price > 0, var snapshot = shown.load() else { return }
        snapshot.coins = max(0, snapshot.coins - price)
        shown.save(snapshot)
    }

    /// The purchase question's button and words.
    static func buyTitle(_ item: CosmeticItem) -> String { "用 \(item.price) 枚金幣買下" }
    static func question(_ item: CosmeticItem) -> String {
        "「\(item.name)」要 \(item.price) 枚金幣，買下後馬上換上。造型只改變外觀，買了不能退回金幣。"
    }

    /// What the preview says it shows.
    static func caption(_ item: CosmeticItem?) -> String { item.map { "試穿：\($0.name)" } ?? "目前：預設樣式" }
}

/// 金幣商店 (使用者 2026-12-06): card frames, card backs and lobby decorations for coins. Looks only: nothing here
/// changes a card's battle strength, and coins never turn back into money or training points. A tap on a look tries
/// it on in the preview; buying asks first, then wears the look at once. Opened from the lobby's coin plate.
struct CoinShopView: View {
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @State private var slot: CosmeticSlot = .cardFrame
    /// The look tapped for a try-on; nil shows what the slot wears.
    @State private var trying: String?
    /// The look waiting for the purchase question's answer.
    @State private var asking: CosmeticItem?
    @State private var problem: String?

    var body: some View {
        let game = store.data.game ?? GameState()
        Page {
            CoinShopBalance(coins: max(0, game.coins))
            SkinSegmented(CosmeticSlot.allCases, selection: $slot, title: { $0.title }, identifier: { "shop-tab-\($0.rawValue)" })
            CoinShopPreview(slot: slot, item: shown(game), game: game)
            if let problem { problemText(problem) }
            if game.coins <= 0 && game.cosmetics.isEmpty { CoinShopEmpty() }
            items(game)
            Text(CoinShop.note).skinFont(.body(11)).skinForeground(\.sub)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("shop-note")
        }
        .navigationTitle("金幣商店").navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .onChange(of: slot) { _, _ in trying = nil; problem = nil }
        .confirmationDialog("買下這個造型？", isPresented: asked, titleVisibility: .visible, presenting: asking) { item in
            Button(CoinShop.buyTitle(item)) { buy(item) }
            Button("取消", role: .cancel) {}
        } message: { item in
            Text(CoinShop.question(item))
        }
    }

    private var asked: Binding<Bool> {
        Binding(get: { asking != nil }, set: { if !$0 { asking = nil } })
    }

    /// The look in the preview: the one being tried on, else the one worn, else none (the default).
    private func shown(_ game: GameState) -> CosmeticItem? {
        if let trying, let item = Cosmetics.item(trying), item.slot == slot { return item }
        return game.equipped(slot)
    }

    private func items(_ game: GameState) -> some View {
        SkinSection(slot.title, subtitle: "點名字可以先試穿") {
            ForEach(Array(Cosmetics.items(in: slot).enumerated()), id: \.offset) { index, item in
                if index > 0 { SkinDivider(seed: UInt64(90 + index)) }
                CoinShopRow(item: item, offer: CoinShop.offer(item, in: game), trying: trying == item.id,
                            onTry: { trying = item.id; problem = nil },
                            onBuy: { asking = item },
                            onEquip: { equip(item) },
                            onUnequip: { unequip(item.slot) })
            }
        }
    }

    private func problemText(_ message: String) -> some View {
        Text(message)
            .skinFont(.body(13))
            .foregroundStyle(skin.color(\.accent))
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityIdentifier("shop-error")
    }

    // MARK: Actions

    /// Buys the look and wears it, in one save. The lobby's memory of its coins goes down with them, and the skin's
    /// own confirm plays.
    private func buy(_ item: CosmeticItem) {
        let done = apply { game in
            if let failure = game.buyCosmetic(item.id, now: Date()) { return failure }
            return game.equipCosmetic(item.id)
        }
        guard done else { return }
        trying = nil
        CoinShop.spendShown(item.price)
        ConfirmFeedback.confirm(skin)
    }

    private func equip(_ item: CosmeticItem) {
        let done = apply { game in game.equipCosmetic(item.id) }
        if done { trying = nil }
    }

    private func unequip(_ slot: CosmeticSlot) {
        let done = apply { game in
            game.unequipCosmetic(slot)
            return nil
        }
        if done { trying = nil }
    }

    /// Runs one shop rule and saves it; the rule's reason (or the save's error) shows when nothing happened.
    private func apply(_ change: (inout GameState) -> CosmeticError?) -> Bool {
        var failure: CosmeticError?
        do {
            try store.updateGame { failure = change(&$0) }
        } catch {
            problem = error.localizedDescription
            return false
        }
        problem = failure?.message
        return failure == nil
    }
}

/// The coins there are, at the top of the shop.
struct CoinShopBalance: View {
    let coins: Int

    var body: some View {
        SkinCard {
            HStack(spacing: 14) {
                SkinImage(.dividends).frame(width: 44, height: 44).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("我的金幣").skinFont(.title(14)).skinForeground(\.sub)
                    Text(coins.formatted()).skinFont(.big(26)).monospacedDigit().skinForeground(\.ink)
                        .lineLimit(1).minimumScaleFactor(0.6)
                }
                Spacer(minLength: 0)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("shop-balance")
        }
    }
}

/// No coins yet and nothing bought: where coins come from, kindly.
struct CoinShopEmpty: View {
    var body: some View {
        SkinCard {
            HStack(alignment: .top, spacing: 12) {
                SkinImage(.badge).frame(width: 40, height: 40).accessibilityHidden(true)
                Text("還沒有金幣也沒關係！記下每月定投、完成任務，金幣就會慢慢存起來，存夠了再來逛逛。")
                    .skinFont(.body(13)).fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("shop-empty")
    }
}

/// One look in the list: its name and line (a tap tries it on), and what can be done with it.
struct CoinShopRow: View {
    let item: CosmeticItem
    let offer: CoinShop.Offer
    let trying: Bool
    let onTry: () -> Void
    let onBuy: () -> Void
    let onEquip: () -> Void
    let onUnequip: () -> Void
    @Environment(\.skin) private var skin

    var body: some View {
        HStack(spacing: 12) {
            Button(action: onTry) { label }
                .buttonStyle(.plain)
                .accessibilityHint("在上面試穿")
                .accessibilityIdentifier("shop-item-\(item.id)")
            action
        }
        .padding(.vertical, 6)
    }

    private var label: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                Text(item.name).skinFont(.body(15)).foregroundStyle(skin.color(\.ink))
                if trying { Text("試穿中").skinFont(.mono(10)).foregroundStyle(skin.color(\.accent)) }
            }
            Text(item.summary).skinFont(.body(11)).foregroundStyle(skin.color(\.sub))
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
        .contentShape(Rectangle())
    }

    @ViewBuilder private var action: some View {
        switch offer {
        case .wearing:
            VStack(alignment: .trailing, spacing: 4) {
                SkinTag("使用中")
                Button("取下", action: onUnequip)
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("取下" + item.id)))
                    .accessibilityIdentifier("shop-unequip-\(item.id)")
            }
        case .owned:
            Button("換上", action: onEquip)
                .buttonStyle(SkinButtonStyle(primary: true, horizontal: 16, seed: SkinSeed.of("換上" + item.id)))
                .accessibilityIdentifier("shop-equip-\(item.id)")
        case .buy:
            Button(action: onBuy) { price }
                .buttonStyle(SkinButtonStyle(primary: true, horizontal: 14, seed: SkinSeed.of("買" + item.id)))
                .accessibilityLabel("用 \(item.price) 枚金幣買\(item.name)")
                .accessibilityIdentifier("shop-buy-\(item.id)")
        case .short(let missing):
            VStack(alignment: .trailing, spacing: 4) {
                Button(action: onBuy) { price }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 14, seed: SkinSeed.of("買" + item.id)))
                    .disabled(true)
                    .accessibilityLabel("\(item.name)，\(item.price) 枚金幣，還差 \(missing) 枚")
                    .accessibilityIdentifier("shop-buy-\(item.id)")
                Text("還差 \(missing) 枚").skinFont(.mono(10)).foregroundStyle(skin.color(\.sub))
                    .accessibilityHidden(true)
            }
        }
    }

    private var price: some View {
        HStack(spacing: 4) {
            SkinImage(.dividends).frame(width: 16, height: 16).accessibilityHidden(true)
            Text(verbatim: String(item.price)).monospacedDigit()
        }
    }
}

/// The try-on: the frame on the player's own card collected last, the back as the card reveal shows it, the
/// decoration on a small lobby stage.
struct CoinShopPreview: View {
    let slot: CosmeticSlot
    let item: CosmeticItem?
    let game: GameState

    var body: some View {
        SkinCard {
            VStack(spacing: 10) {
                stage
                Text(CoinShop.caption(item)).skinFont(.body(12)).skinForeground(\.sub)
                    .accessibilityIdentifier("shop-preview-caption")
            }
            .frame(maxWidth: .infinity)
        }
        .accessibilityIdentifier("shop-preview")
    }

    @ViewBuilder private var stage: some View {
        switch slot {
        case .cardFrame:
            CoinShopFramePreview(look: item.flatMap { CardFrameLook(rawValue: $0.id) }, game: game)
        case .cardBack:
            DexCardBack(look: item.flatMap { CardBackLook(rawValue: $0.id) })
                .scaleEffect(0.6)
                .frame(width: 260 * 0.6, height: 380 * 0.6)
        case .lobbyDecor:
            CoinShopStagePreview(look: item.flatMap { LobbyDecorLook(rawValue: $0.id) })
        }
    }
}

/// The frame tried on the player's own card collected last; before any card is collected, on a blank card with a
/// word on where cards come from.
struct CoinShopFramePreview: View {
    let look: CardFrameLook?
    let game: GameState
    @EnvironmentObject private var store: PortfolioStore
    /// The catalogue's facts and unique funds, built once (as `DexCardView` builds them).
    @State private var ranking: (facts: DexFacts, funds: [Fund])?
    /// The card's own height before it is scaled down.
    @State private var height: CGFloat = 0
    static let width: CGFloat = 300
    static let scale: CGFloat = 0.72
    static let scaledWidth: CGFloat = width * scale
    /// The scaled card's height, once it has been measured.
    private var scaledHeight: CGFloat? {
        guard height > 0 else { return nil }
        let scaled: CGFloat = height * Self.scale
        return scaled
    }

    var body: some View {
        if let code = CoinShop.previewCard(game) {
            card(code)
                .task { if ranking == nil { ranking = (store.dexFacts(), store.dexFunds) } }
        } else {
            VStack(spacing: 10) {
                CardPlaceholder().cardFrame(look, seed: CardPlaceholder.seed)
                Text("還沒有收集圖鑑卡，先用空白卡試穿；在 ETF 頁面收進第一張卡後，就能看到自己的卡穿上它。")
                    .skinFont(.body(11)).skinForeground(\.sub)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    @ViewBuilder private func card(_ code: String) -> some View {
        if let ranking {
            let fund = store.dexFund(code)
            let held: Bool = store.data.holdings.contains { $0.symbol == fund.id }
            DexCard(fund: fund, facts: ranking.facts, among: ranking.funds, art: 140,
                    held: held, stage: store.dexLook(fund.id), cosmeticFrame: look)
                .frame(width: Self.width)
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
                .scaleEffect(Self.scale, anchor: .top)
                .frame(width: Self.scaledWidth, height: scaledHeight, alignment: .top)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("試穿的卡片：\(fund.id)")
        } else {
            ProgressView().frame(height: 200)
        }
    }
}

/// A blank card in the skin's card shapes (as `DexCard` draws its own), to try a frame on before any card is collected.
struct CardPlaceholder: View {
    static let seed = SkinSeed.of("shop-placeholder")
    @Environment(\.skin) private var skin

    var body: some View {
        VStack(spacing: 10) {
            SkinImage(.badge).frame(width: 64, height: 64)
            Text("圖鑑卡").skinFont(.title(15)).foregroundStyle(skin.color(\.sub))
        }
        .frame(width: 150, height: 210)
        .background(shape.fill(skin.color(\.card)))
        .overlay(shape.stroke(skin.color(\.dim), style: StrokeStyle(lineWidth: 2, dash: [5, 4])))
        .accessibilityHidden(true)
    }

    private var shape: AnyShape {
        switch skin.style.button {
        case .hex: return AnyShape(RoundedRectangle(cornerRadius: 20))
        case .pixelBlock: return AnyShape(Rectangle())
        case .paperStitch: return AnyShape(RoundedRectangle(cornerRadius: 16))
        case .sketchBox: return AnyShape(SketchBoxShape(seed: Self.seed, wobble: 2, overshoot: false))
        }
    }
}

/// A small lobby stage wearing the decoration, as the lobby shows it. It moves only when the lobby's own would
/// (not under Reduce Motion, Low Power Mode or UI tests).
struct CoinShopStagePreview: View {
    let look: LobbyDecorLook?
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @ObservedObject private var power = PowerState.shared
    static let scale: CGFloat = 0.7

    var body: some View {
        let moving = AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower, uiTesting: AmbientMotion.uiTesting,
                                           onScreen: true, active: phase == .active)
        LobbyStage(ambient: moving, decoration: look)
            .frame(width: 340)
            .scaleEffect(Self.scale)
            .frame(width: 340 * Self.scale, height: LobbyStage.height * Self.scale)
            // `cardShape` is an `AnyShape`; filling it as the background view is the form the kit uses everywhere.
            .background(skin.cardShape(cornerRadius: 16, seed: SkinSeed.of("shop-stage")).fill(skin.color(\.page)))
            .clipShape(skin.cardShape(cornerRadius: 16, seed: SkinSeed.of("shop-stage")))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(look == nil ? "大廳：預設樣式" : "大廳裝飾試穿")
    }
}
