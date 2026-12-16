import SwiftUI

/// How far the card reveal has got: the card's back, its face, the reward line, then the two buttons.
enum DexRevealPhase: Int, Comparable {
    case back, face, reward, buttons
    static func < (a: DexRevealPhase, b: DexRevealPhase) -> Bool { a.rawValue < b.rawValue }
}

enum DexReveal {
    /// UI tests open on the final state; Reduce Motion skips the back and the flip.
    static func start(reduceMotion: Bool, uiTesting: Bool) -> DexRevealPhase {
        if uiTesting { return .buttons }
        return reduceMotion ? .face : .back
    }

    /// The reward line: the experience paid, or just the fact it was collected once the month's cap is spent.
    static func rewardText(_ visit: FundVisit) -> String {
        visit.cardXP > 0 ? "+\(visit.cardXP) 經驗" : "收進圖鑑"
    }

    /// What VoiceOver reads for the whole moment; with no experience paid there is no trailing reward.
    static func spoken(_ fund: Fund, visit: FundVisit) -> String {
        let head = "收進圖鑑：\(fund.id) \(fund.name)"
        return visit.cardXP > 0 ? "\(head)，\(rewardText(visit))" : head
    }

    /// The reward line for `item`: a card that grew says so (點亮, 閃卡); a first visit names the experience.
    static func rewardText(_ item: DexRevealItem) -> String {
        guard item.upgrade else { return rewardText(item.visit) }
        return item.stage == .foil ? "升級成閃卡" : "點亮了"
    }

    /// What VoiceOver reads for `item`.
    static func spoken(_ fund: Fund, item: DexRevealItem) -> String {
        guard item.upgrade else { return spoken(fund, visit: item.visit) }
        return "\(rewardText(item))：\(fund.id) \(fund.name)"
    }
}

/// One card to reveal: the fund's code, what the visit paid, and the stage it shows (`DexCardStage`). `upgrade` is a
/// card already in the book that has just been lit or turned foil; otherwise it is the first visit.
struct DexRevealItem: Identifiable, Equatable {
    let symbol: String
    let visit: FundVisit
    var stage: DexCardStage = .shadow
    var upgrade = false
    var id: String { symbol }
}

/// The first 詳情 visit of a fund (spec 7), and a card that has just been lit or turned foil (`DexCardStage`): the
/// card's back, a flip to its face at its stage, the reward, then one button, 「收進圖鑑」, that sends the card down into
/// the book (使用者 2026-12-09: 收下 and 看圖鑑 did the same thing). A tap anywhere while it plays jumps to the final
/// state; the button is hidden until then, so that first tap only skips. The two-finger VoiceOver escape does what
/// 「收進圖鑑」 does.
struct DexRevealView: View {
    let item: DexRevealItem
    let onAccept: () -> Void
    @EnvironmentObject private var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @State private var phase: DexRevealPhase
    /// The catalogue's facts and unique funds, built once in `.task`.
    @State private var ranking: (facts: DexFacts, funds: [Fund])?
    @State private var angle = 0.0
    @State private var showFace: Bool
    @State private var faceOpacity: Double
    @State private var skipped = false
    /// The reward tag's own size before it is scaled up.
    @State private var tagSize = CGSize.zero
    /// 「收進圖鑑」 was tapped: the card shrinks down towards the book before the cover closes.
    @State private var stored = false
    /// Opened on a given phase by tests: the facts are then built at render time (ImageRenderer never runs `.task`).
    private let seeded: Bool
    @AccessibilityFocusState private var acceptFocused: Bool

    init(item: DexRevealItem, onAccept: @escaping () -> Void) {
        self.init(item: item, startPhase: nil, onAccept: onAccept)
    }

    init(item: DexRevealItem, startPhase: DexRevealPhase?, onAccept: @escaping () -> Void) {
        self.item = item
        self.onAccept = onAccept
        seeded = startPhase != nil
        let start = DexReveal.start(reduceMotion: MotionPreference.forced || UIAccessibility.isReduceMotionEnabled,
                                    uiTesting: AmbientMotion.uiTesting)
        let first = startPhase ?? start
        _phase = State(initialValue: first)
        _showFace = State(initialValue: first >= .face)
        // Reduce Motion: the face fades straight in.
        _faceOpacity = State(initialValue: startPhase == nil && first == .face ? 0 : 1)
    }

    private func face(_ fund: Fund, _ shown: (facts: DexFacts, funds: [Fund])?, art: CGFloat) -> some View {
        Group {
            if let shown {
                DexCard(fund: fund, facts: shown.facts, among: shown.funds, art: art,
                        held: store.data.holdings.contains { $0.symbol == fund.id }, stage: item.stage,
                        cosmeticFrame: CardFrameLook(store.data.game ?? GameState()))
            }
        }
        .opacity(faceOpacity)
        .padding(.horizontal, 20).padding(.vertical, 8)
    }

    var body: some View {
        let fund = store.dexFund(item.symbol)
        let shown = ranking ?? (seeded ? (facts: store.dexFacts(), funds: store.dexFunds) : nil)
        VStack(spacing: 16) {
            ZStack {
                if showFace {
                    // The whole card at once: full size, or with a smaller character on a short screen or in the taller
                    // serif skins; only when even that does not fit does it scroll (it looked cut off at the bottom).
                    ViewThatFits(in: .vertical) {
                        face(fund, shown, art: 200)
                        face(fund, shown, art: 140)
                        ScrollView { face(fund, shown, art: 140) }
                            .scrollBounceBehavior(.basedOnSize)
                    }
                } else {
                    back
                }
            }
            .rotation3DEffect(.degrees(angle), axis: (x: 0, y: 1, z: 0), perspective: 0.6)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            // 「收進圖鑑」: the card drops small into the book below.
            .scaleEffect(stored ? 0.12 : 1, anchor: .bottom)
            .offset(y: stored ? 260 : 0)
            .opacity(stored ? 0 : 1)
            // The skin's own tag, as LEVEL×UP draws its reason: ink, or a block or seam, never the bare accent on the page
            // (the sketch skin's pale yellow would not read on paper).
            SkinTag(DexReveal.rewardText(item))
                .fixedSize()
                .onGeometryChange(for: CGSize.self) { $0.size } action: { tagSize = $0 }
                .scaleEffect(1.5)
                // scaleEffect takes no layout room, so the frame grows to the scaled height (large text sizes).
                .frame(height: tagSize.height > 0 ? tagSize.height * 1.5 : nil)
                .padding(.vertical, 8)
                .opacity(phase >= .reward ? 1 : 0)
                .offset(y: phase >= .reward || reduceMotion ? 0 : 8)
                .accessibilityLabel(DexReveal.spoken(fund, item: item))
                .accessibilityIdentifier("dex-reveal-reward")
            Button("收進圖鑑", action: putAway)
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of("收進圖鑑")))
                .accessibilityFocused($acceptFocused)
                .accessibilityIdentifier("dex-reveal-accept")
                .disabled(stored)
            .opacity(phase >= .buttons ? 1 : 0)
            // Unseen, it takes no tap: a tap there before the buttons show skips the animation (the page's tap),
            // instead of putting the card away unseen.
            .allowsHitTesting(phase >= .buttons)
            .accessibilityHidden(phase < .buttons)
            .padding(.bottom, 12)
        }
        .padding(.top, 24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(skin.color(\.page).ignoresSafeArea())
        // The buttons are children, so their own taps win over this one.
        .contentShape(Rectangle())
        .onTapGesture { skip() }
        .accessibilityElement(children: .contain)
        .accessibilityAction(.escape) { onAccept() }
        .accessibilityIdentifier("dex-reveal")
        .onChange(of: phase) { _, now in if now == .buttons { acceptFocused = true } }
        .onAppear { if phase == .buttons { acceptFocused = true } }
        .task { await play() }
    }

    /// 「收進圖鑑」: the card shrinks into the book, then the cover closes. Straight away under Reduce Motion.
    private func putAway() {
        guard !stored else { return }
        if reduceMotion || AmbientMotion.uiTesting { onAccept(); return }
        withAnimation(.easeIn(duration: 0.35)) { stored = true }
        Task { try? await Task.sleep(for: .milliseconds(360)); onAccept() }
    }

    /// The back of the card: the skin's own, or the card back worn from 金幣商店 (`DexCardBack`).
    private var back: some View {
        DexCardBack(look: CardBackLook(store.data.game ?? GameState()))
    }

    /// The final state at once: face shown and settled, reward and buttons visible. Stops the timer's later writes.
    private func skip() {
        guard phase < .buttons else { return }
        skipped = true
        if ranking == nil { ranking = (store.dexFacts(), store.dexFunds) }
        withAnimation(.easeOut(duration: 0.2)) {
            showFace = true; angle = 0; faceOpacity = 1; phase = .buttons
        }
    }

    private func play() async {
        if ranking == nil { ranking = (store.dexFacts(), store.dexFunds) }
        if AmbientMotion.uiTesting { return }
        func wait(_ ms: Int) async -> Bool {
            try? await Task.sleep(for: .milliseconds(ms))
            return !Task.isCancelled && !skipped
        }
        if reduceMotion {
            guard !skipped else { return }
            land()
            withAnimation(.easeOut(duration: 0.25)) { faceOpacity = 1 }
            guard await wait(250) else { return }
            withAnimation(.easeOut(duration: 0.25)) { phase = .reward }
            guard await wait(300) else { return }
            withAnimation(.easeOut(duration: 0.25)) { phase = .buttons }
            return
        }
        let motion = SkinMotion.of(skin)
        guard await wait(700) else { return }
        // Turn the back edge-on, swap to the face in a step of its own, then turn the face the rest of the way.
        withAnimation(.easeIn(duration: 0.22)) { angle = 90 }
        guard await wait(230) else { return }
        var swap = Transaction()
        swap.disablesAnimations = true
        withTransaction(swap) { showFace = true; angle = -90 }
        guard await wait(40) else { return }
        withAnimation(motion.spring) { angle = 0; phase = .face }
        land()
        guard await wait(450) else { return }
        withAnimation(motion.spring) { phase = .reward }
        guard await wait(450) else { return }
        withAnimation(.easeOut(duration: 0.25)) { phase = .buttons }
    }

    /// The face landing: the skin's own sound and haptic, once.
    private func land() { ConfirmFeedback.confirm(skin) }
}

/// The back of a dex card, in the skin's own card shapes (`skinSlotFrame`, as the face's frame in `DexCard`): the skin's
/// pattern, or a card back bought in 金幣商店 (`CardBackArt`), with the skin's badge and 「ETF 圖鑑」 in its title font.
/// A bought back's pattern can be busy, so the badge and the title then sit on a plate in the card's colour. Nil draws
/// the skin's own back exactly as before the shop.
struct DexCardBack: View {
    var look: CardBackLook? = nil
    @Environment(\.skin) private var skin

    var body: some View {
        let seed = SkinSeed.of("dex-back")
        ZStack {
            pattern.clipShape(skin.cardShape(cornerRadius: 20, seed: seed))
            emblem
        }
        .frame(width: 260, height: 380)
        .skinSlotFrame(filled: true, fill: skin.color(\.card), cornerRadius: 20, lineWidth: 3, seed: seed)
        .accessibilityHidden(true)
    }

    @ViewBuilder private var pattern: some View {
        if let look { CardBackArt(look: look) } else { SkinDecor(page: .other) }
    }

    @ViewBuilder private var emblem: some View {
        let mark = VStack(spacing: 14) {
            SkinImage(.badge).frame(width: 120, height: 120)
            Text("ETF 圖鑑").skinFont(.title(24)).foregroundStyle(skin.color(\.ink))
        }
        if look == nil {
            mark
        } else {
            mark
                .padding(.horizontal, 22).padding(.vertical, 18)
                .background(skin.cardShape(cornerRadius: 18, seed: SkinSeed.of("dex-back-plate")).fill(skin.color(\.card).opacity(0.94)))
        }
    }
}
