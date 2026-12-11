import SwiftUI

/// What the unlock moment shows, kept apart from the view so it can be tested.
enum AchievementUnlock {
    /// The achievements among `ids` the catalogue knows, once each, in catalog order (an id from an older or newer
    /// build is skipped rather than shown blank).
    static func items(_ ids: [String]) -> [Achievement] {
        let wanted = Set(ids)
        return Achievements.all.filter { wanted.contains($0.id) }
    }

    /// The big line: the title for one achievement, 「n 個新成就」 for several. None the catalogue knows (ids from
    /// another build) still reads as a whole line rather than 「0 個」.
    static func headline(_ items: [Achievement]) -> String {
        switch items.count {
        case 0: return "新成就"
        case 1: return items[0].title
        default: return "\(items.count) 個新成就"
        }
    }

    /// What VoiceOver hears as the moment opens.
    static func announcement(_ items: [Achievement]) -> String {
        "解鎖成就：" + items.map(\.title).joined(separator: "、")
    }
}

/// One unlock moment for the root view to present (`fullScreenCover(item:)`): the ids it celebrates, taken from
/// `PortfolioStore.pendingUnlocks` when it comes up.
struct AchievementUnlockMoment: Identifiable, Equatable {
    let ids: [String]
    var id: String { ids.joined(separator: ",") }

    /// The moment for `pending`, or nil when the catalogue knows none of them, so ids from another build never bring
    /// up an empty moment.
    static func of(_ pending: [String]) -> AchievementUnlockMoment? {
        let known = AchievementUnlock.items(pending).map(\.id)
        return known.isEmpty ? nil : AchievementUnlockMoment(ids: known)
    }
}

/// When the wall of achievements was last looked at, so the lobby's 成就 object can show a red dot with how many were
/// unlocked since (ACH-UNLOCK). Visiting the wall clears it. Saved on this phone only.
@MainActor final class AchievementSeen: ObservableObject {
    static let shared = AchievementSeen()
    static let key = "pocket.achievementsSeenAt"
    @Published private(set) var seenAt: Date
    private let defaults: UserDefaults

    /// The first launch with the dot starts from now: achievements unlocked before it existed are not new.
    init(defaults: UserDefaults = .standard, now: Date = Date()) {
        self.defaults = defaults
        if let stored = defaults.object(forKey: Self.key) as? Date {
            seenAt = stored
        } else {
            seenAt = now
            defaults.set(now, forKey: Self.key)
        }
    }

    /// The red dot's count for `game`: achievements on the wall unlocked after it was last seen.
    func count(_ game: GameState) -> Int { Self.unseen(game, seenAt: seenAt) }

    /// The wall was on screen: everything unlocked up to `now` has been seen.
    func visited(now: Date = Date()) {
        seenAt = now
        defaults.set(now, forKey: Self.key)
    }

    /// Achievements on the wall (`Achievements.shown`) unlocked after `seenAt`.
    nonisolated static func unseen(_ game: GameState, seenAt: Date) -> Int {
        Achievements.shown().filter { item in
            guard let date = game.unlocked[item.id] else { return false }
            return date > seenAt
        }.count
    }
}

/// 解鎖成就 (spec 3.5: 「升級、解鎖成就：全螢幕光片＋圓盤畫面」), shown over the lobby by the root view, one big moment at
/// a time, when a game change unlocks achievements (`PortfolioStore.pendingUnlocks`): the badge on the skin's stage
/// with rays behind it, 「解鎖成就」 and its title, and how it was earned; several at once are listed. 「收下」 closes it
/// (`onDone`, which clears the queue); 「看成就」 goes to the wall when `onOpenWall` is given. Reduce Motion: no rays
/// turning and no shards, the stage only fades in.
struct AchievementUnlockView: View {
    let ids: [String]
    let onDone: () -> Void
    let onOpenWall: (() -> Void)?
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @State private var appeared = false
    @State private var bursts = 0

    init(ids: [String], onDone: @escaping () -> Void, onOpenWall: (() -> Void)? = nil) {
        self.ids = ids
        self.onDone = onDone
        self.onOpenWall = onOpenWall
    }

    var body: some View {
        let items = AchievementUnlock.items(ids)
        ScrollView {
            VStack(spacing: 18) {
                header(items)
                    .background(alignment: .top) {
                        LevelUpRays(spinning: !reduceMotion && !AmbientMotion.uiTesting)
                            .frame(width: 380, height: 380).offset(y: -80).opacity(appeared ? 1 : 0)
                    }
                details(items)
            }
            .padding(.horizontal, 20).padding(.top, 36).padding(.bottom, 16)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        // The buttons stay on screen, even on small phones where the rest scrolls.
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
        .onAppear {
            withAnimation(reduceMotion ? .easeOut(duration: 0.25) : .spring(response: 0.45, dampingFraction: 0.6)) { appeared = true }
            AccessibilityNotification.Announcement(AchievementUnlock.announcement(items)).post()
        }
        // The badge lands with the skin's own sound and haptic, and shards unless motion is off.
        .task { await land() }
    }

    private func land() async {
        if !reduceMotion && !AmbientMotion.uiTesting {
            try? await Task.sleep(for: .milliseconds(350))
            guard !Task.isCancelled else { return }
            bursts += 1
        }
        ConfirmFeedback.confirm(skin)
    }

    /// The stage with the first badge, 「解鎖成就」 and the title (or how many).
    private func header(_ items: [Achievement]) -> some View {
        VStack(spacing: 10) {
            SkinStage(size: 200) { SkinImage(AchievementsView.art(items.first?.id ?? "")).padding(40) }
                .background { SkinDecor(page: .splash).frame(width: 390, height: 280).allowsHitTesting(false) }
                .scaleEffect(appeared || reduceMotion ? 1 : 0.6)
                .opacity(appeared ? 1 : 0)
                .accessibilityHidden(true)
                .padding(.bottom, 18)
            Text("BADGE×UNLOCK").skinFont(.mono(13)).tracking(3).foregroundStyle(skin.color(\.sub))
                .accessibilityHidden(true)
            SkinTag("解鎖成就")
            Text(AchievementUnlock.headline(items)).skinFont(.title(30)).foregroundStyle(skin.color(\.ink))
                .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("ach-unlock-title")
        }
    }

    /// One achievement: how it was earned. Several: their titles, each ticked.
    @ViewBuilder private func details(_ items: [Achievement]) -> some View {
        if items.count == 1, let item = items.first {
            if !item.detail.isEmpty {
                SkinCard {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("達成條件").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                        Text(item.detail).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        } else if items.count > 1 {
            SkinCard {
                VStack(alignment: .leading, spacing: 10) {
                    Text("這次解鎖").skinFont(.mono(11)).foregroundStyle(skin.color(\.sub))
                    ForEach(items) { item in
                        HStack(spacing: 8) {
                            SkinCheck(done: true, size: 18).accessibilityHidden(true)
                            Text(item.title).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder private var actions: some View {
        SkinButton("收下", action: onDone)
            .accessibilityIdentifier("ach-unlock-accept")
        if let onOpenWall {
            SkinButton("看成就", primary: false, action: onOpenWall)
                .accessibilityIdentifier("ach-unlock-wall")
        }
    }
}
