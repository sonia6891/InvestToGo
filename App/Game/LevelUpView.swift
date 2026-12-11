import SwiftUI

/// One LEVEL×UP to show: the level reached, why, and what came with it.
struct LevelUpMoment: Identifiable, Equatable {
    /// The level celebrated before this one: the numeral rolls up from here.
    let from: Int
    let level: Int
    let reason: String
    let rewards: [String]
    /// The line about a skin (the one this level opens, or the next one to come), the last of `rewards`; nil when
    /// there is none. A 怪獸會員 already wears every skin, so the screen leaves it out for them (`shown(member:)`).
    var skinLine: String? = nil
    /// The skin this level opens (its id): the screen offers 「去換上」.
    var unlockedSkin: String? = nil
    var id: Int { level }

    /// The rewards as this player sees them: a member does not hear about skins opening, since every one is theirs.
    func shown(member: Bool) -> [String] {
        guard member, let skinLine, rewards.last == skinLine else { return rewards }
        return Array(rewards.dropLast())
    }
}

enum LevelUp {
    /// The reason tag under LV.n (spec 5.12): the experience event that crossed the level. With the records, the
    /// streak is the one the lobby shows (`streak(now:records:)`), so the two never disagree.
    static func reason(_ game: GameState, now: Date, records: Portfolio? = nil) -> String {
        switch game.lastAward {
        case .monthlyDCA?:
            let streak = records.map { game.streak(now: now, records: $0) } ?? game.streak(now: now)
            return "連續定投 \(max(streak, 1)) 個月"
        case .questDone?: return "完成本月任務"
        case .firstDexCard?: return "收進新的圖鑑卡"
        case .dividendLogged?: return "記一筆配息"
        case .reconciled?: return "完成一次對帳"
        case nil: return "累積 \(game.xp) 經驗"
        }
    }

    /// The rewards list (spec 5.12): coins earned and achievements unlocked since the last LEVEL×UP, and the next
    /// skin a level opens. Read from the saved game, so a celebration replayed after a relaunch lists the same. A
    /// `member` (who wears every skin already) gets no skin line.
    static func rewards(_ game: GameState, level: Int, member: Bool = false) -> [String] {
        var list = ["金幣 +\(game.coinsSinceCelebration.formatted())"]
        for id in game.achievementsSinceCelebration { if let item = Achievements.all.first(where: { $0.id == id }) { list.append("新成就「\(item.title)」") } }
        if !member, let line = skinLine(level: level) { list.append(line) }
        return list
    }

    /// The skin line of the rewards: the skin `level` opens, else the next level that opens one; nil past the last.
    static func skinLine(level: Int) -> String? {
        let levelSkins = Skins.all.compactMap { skin -> (Int, String)? in
            if case .level(let needed) = skin.unlock { return (needed, skin.name) }
            return nil
        }
        if let now = levelSkins.first(where: { $0.0 == level }) {
            return "解鎖「\(now.1)」外觀主題"
        }
        if let next = levelSkins.filter({ $0.0 > level }).min(by: { $0.0 < $1.0 }) {
            return "LV.\(next.0) 解鎖「\(next.1)」外觀主題，還差 \(next.0 - level) 級"
        }
        return nil
    }

    /// The skin that reaching `level` opens, if one does.
    static func skinUnlocked(at level: Int) -> Skin? {
        Skins.all.first { skin in
            if case .level(let needed) = skin.unlock { return needed == level }
            return false
        }
    }

    /// Where the numeral starts: the last celebrated level, but never above `level - 1` and never below 1 (a save with
    /// no usable celebrated level rolls from `level - 1`).
    static func from(celebrated: Int, level: Int) -> Int { min(max(celebrated, 1), max(level - 1, 1)) }

    /// Built before 收下 marks the level celebrated, so `game.celebratedLevel` is still the previous one. `member`
    /// (`MembershipStore.wearsMemberSkins`) leaves the skin line and 「去換上」 out; `records` makes the reason's streak
    /// the one the lobby shows.
    static func moment(_ game: GameState, level: Int, now: Date, member: Bool = false, records: Portfolio? = nil) -> LevelUpMoment {
        LevelUpMoment(from: from(celebrated: game.celebratedLevel, level: level), level: level,
                      reason: reason(game, now: now, records: records), rewards: rewards(game, level: level, member: member),
                      skinLine: member ? nil : skinLine(level: level),
                      unlockedSkin: member ? nil : skinUnlocked(at: level)?.id)
    }
}

/// The stage, LEVEL×UP, the level and the reason; shared by the screen and the picture it shares.
struct LevelUpHeader: View {
    let moment: LevelUpMoment
    var appeared = true
    /// The numeral on show while it rolls; the accessibility label always reads the final level.
    var shownLevel: Int?
    /// A short swell as the numeral lands.
    var swell = false
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion

    var body: some View {
        VStack(spacing: 10) {
            SkinStage(size: 200) { SkinImage(.dividends).padding(36) }
                .background { SkinDecor(page: .splash).frame(width: 390, height: 280).allowsHitTesting(false) }
                .scaleEffect(appeared || reduceMotion ? 1 : 0.6)
                .opacity(appeared ? 1 : 0)
                .accessibilityHidden(true)
                .padding(.bottom, 18)
            Text("LEVEL×UP").skinFont(.mono(13)).tracking(3).foregroundStyle(skin.color(\.sub))
            Text("LV.\(shownLevel ?? moment.level)").skinFont(.big(72)).foregroundStyle(skin.color(\.ink))
                .lineLimit(1).minimumScaleFactor(0.5)
                .contentTransition(.numericText(countsDown: false))
                .scaleEffect(swell && !reduceMotion ? 1.18 : 1)
                .accessibilityLabel("LV.\(moment.level)")
                .accessibilityIdentifier("levelup-level")
            SkinTag(moment.reason)
        }
    }
}

/// Rays behind the stage, turning slowly and faded toward the edge. Still, not absent, when motion is off. Shared with
/// the achievement unlock (`AchievementUnlockView`), the other full-screen moment.
struct LevelUpRays: View {
    var spinning: Bool
    @Environment(\.skin) private var skin

    var body: some View {
        let motion = SkinMotion.of(skin)
        let tint = skin.color(\.accent)
        TimelineView(.animation(paused: !spinning)) { timeline in
            Canvas { context, size in
                let t = spinning ? timeline.date.timeIntervalSinceReferenceDate : 0
                let turn = (motion.stepped ? (t * 8).rounded(.down) / 8 : t) * 0.15
                let c = CGPoint(x: size.width / 2, y: size.height / 2), r = max(size.width, size.height)
                let rays = 16
                for i in 0..<rays {
                    let a = turn + Double(i) / Double(rays) * 2 * .pi, w = .pi / Double(rays) * 0.6
                    var path = Path()
                    path.move(to: c)
                    path.addLine(to: CGPoint(x: c.x + cos(a - w) * r, y: c.y + sin(a - w) * r))
                    path.addLine(to: CGPoint(x: c.x + cos(a + w) * r, y: c.y + sin(a + w) * r))
                    path.closeSubpath()
                    context.fill(path, with: .color(tint.opacity(0.2)))
                }
            }
        }
        .mask(RadialGradient(colors: [.black, .clear], center: .center, startRadius: 30, endRadius: 190))
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// 升級 (spec 5.12), shown once over everything by the root view when experience crosses a whole level. When the
/// level opens a skin, 「去換上」 goes to it (`onWear`, given the skin's id; without one it is put on right here).
struct LevelUpView: View {
    let moment: LevelUpMoment
    let onAccept: () -> Void
    let onWear: ((String) -> Void)?
    @ObservedObject private var membership = MembershipStore.shared
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.displayScale) private var displayScale
    @State private var appeared = false
    @State private var bursts = 0
    @State private var shown: Int
    @State private var revealed: Int
    @State private var swell = false
    @State private var shareImage: Image?

    init(moment: LevelUpMoment, onAccept: @escaping () -> Void, onWear: ((String) -> Void)? = nil) {
        self.moment = moment
        self.onAccept = onAccept
        self.onWear = onWear
        // UI tests and screenshots open on the final state; otherwise the numeral rolls up from the last level.
        let final = AmbientMotion.uiTesting
        _shown = State(initialValue: final ? moment.level : moment.from)
        _revealed = State(initialValue: final ? moment.rewards.count : 0)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                LevelUpHeader(moment: moment, appeared: appeared, shownLevel: shown, swell: swell)
                    .background(alignment: .top) {
                        LevelUpRays(spinning: !reduceMotion && !AmbientMotion.uiTesting)
                            .frame(width: 380, height: 380).offset(y: -80).opacity(appeared ? 1 : 0)
                    }
                rewardsCard
            }
            .padding(.horizontal, 20).padding(.top, 36).padding(.bottom, 16)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        // 收下 and 分享這一刻 stay on screen, even on small phones where the rest scrolls.
        .safeAreaInset(edge: .bottom) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) { actions }
                VStack(spacing: 10) { actions }
            }
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity)
            .background(skin.color(\.page).ignoresSafeArea())
        }
        .background(skin.color(\.page).ignoresSafeArea())
        .overlay(alignment: .top) {
            BurstView(trigger: bursts, center: .center, colors: skin.burst.map { Color(rgb: $0) })
                .frame(width: 360, height: 260).padding(.top, 40)
                .allowsHitTesting(false).accessibilityHidden(true)
        }
        // Drawn once the entrance has settled, so rendering never stalls the animation.
        .task {
            try? await Task.sleep(for: .milliseconds(800))
            guard !Task.isCancelled else { return }
            render()
        }
        // The moment itself: the numeral rolls up, lands with a burst, a heavy haptic and the skin's sound (once), then
        // what it unlocked appears one by one. Reduce Motion: final numbers, the rewards fading in.
        .task { await play() }
        .onAppear {
            withAnimation(reduceMotion ? .easeOut(duration: 0.25) : .spring(response: 0.45, dampingFraction: 0.6)) { appeared = true }
            AccessibilityNotification.Announcement("升到等級 \(moment.level)，\(moment.reason)").post()
        }
    }

    /// The rewards, one by one; a member's list has no skin line (they wear every skin already).
    private var rewardsCard: some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text("獎勵").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                ForEach(Array(moment.shown(member: membership.wearsMemberSkins).enumerated()), id: \.offset) { index, reward in
                    HStack(spacing: 8) {
                        SkinCheck(done: true, size: 18).accessibilityHidden(true)
                        Text(reward).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    }
                    .opacity(index < revealed ? 1 : 0)
                    .offset(y: index < revealed || reduceMotion ? 0 : 10)
                }
            }
        }
    }

    /// The skin this level opened, while it is still to be put on (not for a member, who wears every skin already).
    private var skinToWear: String? {
        guard let id = moment.unlockedSkin, !membership.wearsMemberSkins, id != skin.id else { return nil }
        return id
    }

    /// 「去換上」: to 外觀主題 with the skin in the middle. Without a way there it is put on at once (its own sound and
    /// haptic, as 「換上這套」), and the moment closes.
    private func wear(_ id: String) {
        if let onWear {
            onWear(id)
        } else {
            ConfirmFeedback.confirm(Skins.named(id))
            SkinStore.shared.select(id)
            onAccept()
        }
    }

    private func play() async {
        let motion = SkinMotion.of(skin)
        if AmbientMotion.uiTesting {
            land(burst: false)
            return
        }
        if reduceMotion {
            shown = moment.level
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            land(burst: false)
            withAnimation(.easeOut(duration: 0.3)) { revealed = moment.rewards.count }
            return
        }
        try? await Task.sleep(for: .milliseconds(450))
        let steps = max(moment.level - moment.from, 0)
        let gap = steps > 0 ? min(0.32, 1.4 / Double(steps)) : 0
        if steps > 0 {
            for level in (moment.from + 1)...moment.level {
                guard !Task.isCancelled else { return }
                withAnimation(motion.stepped ? .linear(duration: 0.05) : .snappy(duration: min(0.25, gap))) { shown = level }
                SoundFX.tick(enabled: SkinStore.shared.soundOn)
                try? await Task.sleep(for: .milliseconds(Int(gap * 1000)))
            }
        }
        guard !Task.isCancelled else { return }
        shown = moment.level
        land(burst: true)
        withAnimation(motion.spring) { swell = true }
        try? await Task.sleep(for: .milliseconds(220))
        withAnimation(motion.spring) { swell = false }
        for index in 0..<moment.rewards.count {
            try? await Task.sleep(for: .milliseconds(380))
            guard !Task.isCancelled else { return }
            withAnimation(motion.spring) { revealed = index + 1 }
        }
    }

    /// The landing: a heavy haptic and the skin's own sound, once.
    private func land(burst: Bool) {
        if burst { bursts += 1 }
        Haptics.confirm(.heavy)
        SoundFX.confirm(skin, enabled: SkinStore.shared.soundOn)
    }

    @ViewBuilder private var actions: some View {
        SkinButton("收下", action: onAccept)
            .accessibilityIdentifier("levelup-accept")
        if let id = skinToWear {
            SkinButton("去換上", primary: false) { wear(id) }
                .accessibilityLabel("去換上「\(Skins.named(id).name)」外觀主題")
                .accessibilityIdentifier("levelup-wear")
        }
        if let shareImage {
            ShareLink(item: shareImage, preview: SharePreview("升到 LV.\(moment.level)", image: shareImage)) {
                Text("分享這一刻")
            }
            .buttonStyle(SkinButtonStyle(primary: false))
            .accessibilityIdentifier("levelup-share")
        } else {
            // The picture is drawn after the entrance; until then the button waits.
            Button {} label: { Text("分享這一刻") }
                .buttonStyle(SkinButtonStyle(primary: false))
                .disabled(true)
                .accessibilityIdentifier("levelup-share")
        }
    }

    /// The picture 分享這一刻 shares: the header and the app's line on the skin's page colour.
    private func render() {
        let card = VStack(spacing: 14) {
            LevelUpHeader(moment: moment)
            Text("存股獸 · 存 ETF，也存下好習慣。").skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
        }
        .padding(.vertical, 32)
        .frame(width: 390)
        .background(skin.color(\.page))
        .environment(\.skin, skin)
        let renderer = ImageRenderer(content: card)
        renderer.scale = displayScale
        if let image = renderer.uiImage { shareImage = Image(uiImage: image) }
    }
}
