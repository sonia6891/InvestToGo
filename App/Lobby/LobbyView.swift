import SwiftUI

/// What the lobby's hero says (spec 4.2, 5.3; ruling R15). A running streak shows its months; a newbie, or anyone
/// whose run broke, sees a lone 1 and 「今天開始」 — never a bare 0 — and after a break also their best run.
struct LobbyHero: Equatable {
    var value: Int
    var caption: String
    var tag: String
    var record: String?
    /// VoiceOver label of the numeral.
    var label: String

    /// With `records`, the streak also counts a month whose DCA is on record but was never ticked in the game
    /// (`GameState.streak(now:records:)`), as the 連續定投 widget does.
    /// The tag of a running streak.
    static let runningTag = "連續定期定額"

    /// The words on the lobby's streak plate, beside its flame (使用者 2026-12-07, the lobby redesign): 「連續 N 個月」 on
    /// a running streak, else 「今天開始」 — never a bare 0.
    var plate: String { tag == Self.runningTag ? "連續 \(value) 個月" : tag }

    static func of(_ game: GameState, now: Date, records: Portfolio? = nil) -> LobbyHero {
        let streak = records.map { game.streak(now: now, records: $0) } ?? game.streak(now: now)
        if streak > 0 {
            return LobbyHero(value: streak, caption: "\(streak) 個月", tag: runningTag, record: nil, label: "連續定投 \(streak) 個月")
        }
        let record = game.isNewbie ? nil : "最長紀錄 \(max(game.longestStreak, 1)) 個月"
        return LobbyHero(value: 1, caption: "第 1 個月", tag: "今天開始", record: record,
                         label: ["第 1 個月，今天開始", record].compactMap { $0 }.joined(separator: "，"))
    }
}

/// The navigation root (spec 4.2; laid out anew 2026-12-05, and again 2026-12-07 from the approved redesign mock,
/// 「基本上都可以」): level, experience, coins and the streak on plates along the top; the mascot on its pedestal
/// (`LobbyStage`), with a bubble over its head while this month's DCA is not on record and two small objects on each
/// side (`LobbyShortcut`); one big 「記一筆本月定投」 under the stage, with what it earns, and a smaller 「打開我的券商」 under
/// that (`OpenBrokerButton`, which only opens the person's own broker app); this month's quests as a compact
/// card of chips; the 每日 card (with 對戰); 外觀主題 and 設定 at the foot; and the four feature objects in a row pinned to
/// the bottom. The skin's decoration lives only in the stage's zone. On a short screen (iPhone SE) the page scrolls
/// under the pinned row, as before.
struct LobbyView: View {
    @EnvironmentObject var store: PortfolioStore
    @Environment(\.skin) private var skin
    @Environment(\.lobbyNavigation) private var navigation
    @Environment(\.lobbyNamespace) private var namespace
    @ObservedObject private var membership = MembershipStore.shared
    /// The month (「2026-10」) whose 怪獸月報 the lobby last announced; each month is announced once.
    @AppStorage(ReportSettings.seenMonthKey) private var reportSeenMonth = ""
    /// 「上個月的怪獸月報出爐了」 is on screen: from the moment it is due until it is opened or the app is closed.
    @State private var reportNotice = false
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.motionReduced) private var reduceMotion
    @ObservedObject private var power = PowerState.shared
    /// The lobby is on screen (not under a pushed feature).
    @State private var onScreen = false
    /// The opening has played (spec 5.1); false at launch until it plays, unless it is skipped.
    @State private var opened = LobbyOpening.skippedAtLaunch
    /// The app went to the background: the next time the lobby is seen, the opening plays again.
    @State private var opensAgain = false
    /// When the app last went to the background: back within `LobbyReturn.replayAfter`, the lobby shows at once.
    @State private var backgroundAt: Date?
    /// Taps on each object, to play its ring.
    @State private var taps: [Feature: Int] = [:]
    /// The object the viewer just came back from, while it gives its one small bounce.
    @State private var bouncing: Feature?
    /// LEVEL×UP covers the lobby (a full-screen cover from the root view: no `onDisappear` here).
    @Environment(\.lobbyCovered) private var covered
    /// LEVEL×UP is up or about to come up: 記一筆 waits for it (as it does for a member-open note and the app lock).
    @Environment(\.lobbyModalPending) private var modalPending
    /// The app lock screen or its privacy cover is up: 記一筆 waits, and a waiting request opens once it has gone.
    @ObservedObject private var appLock = AppLock.shared
    /// A tapped debit-day reminder asks for 記一筆 here.
    @ObservedObject private var router = AppRouter.shared
    /// Achievements reached since the wall was last seen: the red dot on 成就 (E2).
    @ObservedObject private var seen = AchievementSeen.shared
    /// The level or coin plate's explanation is open (LOBBY-PLATES).
    @State private var info: LobbyInfo?
    /// 「你用哪一家券商？」 is up (`OpenBrokerButton`): the lobby waits for it as it does for a plate's explanation.
    @State private var pickingBroker = false
    @Environment(\.openURL) private var openURL
    @Environment(\.celebrateIfDue) private var celebrateIfDue
    @Environment(\.returningFrom) private var returningFrom
    /// The replay of what was earned since the lobby was last seen (spec 5.3).
    @StateObject private var replayer = LobbyReplayPlayer()
    /// Where the replay's coins fly from and to, in the lobby's own coordinates.
    @State private var spots: [ReplaySpot: CGRect] = [:]
    /// 記一筆 is up (`quickDCA`) or still closing (`sheetUp`): the replay waits until it is gone, never plays under it.
    @State private var quickDCA = false
    @State private var sheetUp = false
    /// 記一筆's content came on screen (`SheetWatchdog`: a presentation UIKit dropped is let go).
    @State private var quickDCAAppeared = false
    /// The quests that were ticked when 記一筆 opened: nothing new ticks until the replay, after the sheet has gone.
    @State private var ticksAtOpen: Set<String> = []
    /// The notices already read (`NoticesView` keeps the same list): the 通知 object shows how many are not.
    @AppStorage("readNotices") private var readNotices = ""
    private let shownStore = LobbyShownStore()
    private static let space = "lobby-replay"

    /// UI tests and screenshots never see the notice: the lobby they check stays as it was.
    private static let testing = ProcessInfo.processInfo.arguments.contains("--ui-testing")

    /// Ambient motion (spec 5.1, 6): only while the lobby is on screen, the app is in front, and nothing argues against
    /// it (Reduce Motion, Low Power Mode, `--ui-testing`).
    private var ambient: Bool {
        AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower, uiTesting: AmbientMotion.uiTesting,
                              onScreen: onScreen && !hidden, active: scenePhase == .active)
    }

    /// Something covers the lobby, so its motion pauses (motion spec §6「被蓋住（全螢幕畫面、表單）時暫停」,
    /// AMBIENT-COVERED): LEVEL×UP or 解鎖成就, the app lock or its privacy cover, 記一筆 (until it has gone), a
    /// 怪獸會員全開 note, a plate's explanation, or 「你用哪一家券商？」.
    private var hidden: Bool {
        LobbyCover.hides(covered: covered, locked: appLock.locked || appLock.covered, sheet: quickDCA || sheetUp,
                         note: router.memberNoteShowing, info: info != nil || pickingBroker)
    }

    var body: some View {
        let game = store.data.game ?? GameState(), now = Date()
        let hero = LobbyHero.of(game, now: now, records: store.data)
        let call = LobbyDCACall.of(game, records: store.data, now: now)
        let ambient = self.ambient
        // Notices not opened yet, as 怪獸's bell counts them.
        let unreadNotices = AppNotice.unreadCount(store, readNotices: readNotices)
        ScrollView {
            VStack(spacing: 10) {
                topBar(game, hero: hero, ambient: ambient)
                // 怪獸會員前 7 天全開: on every day of the 7, at the top, so everyone knows (nothing outside them).
                MemberOpenBanner()
                LobbyStage(ambient: ambient, decoration: LobbyDecorLook(game), line: call.bubble(locked: store.recordsLocked))
                    .marksSpot(in: Self.space) { spots[.numeral] = $0 }
                    // The opening: the mascot drops onto its pedestal.
                    .offset(y: opened ? 0 : -36)
                    .opacity(opened ? 1 : 0)
                    .animation(LobbyOpening.animation(skin, delay: LobbyOpening.numeralDelay), value: opened)
                    .background(alignment: .top) {
                        ZStack {
                            SkinDecor(page: .lobby, drifts: ambient, soft: true).padding(.horizontal, -20)
                            // Specks rising from around the mascot.
                            AmbientParticles(enabled: ambient).frame(width: 260)
                        }
                        .frame(height: LobbyStage.height)
                    }
                    .overlay(alignment: .top) {
                        // Two a side (使用者 2026-12-07): 圖鑑 over 成就 on the left, 通知 over 會員 on the right.
                        HStack(alignment: .top, spacing: 0) {
                            VStack(spacing: LobbyShortcut.spacing) {
                                ForEach(LobbyShortcut.left, id: \.self) { shortcut($0, badge: badge($0, unreadNotices: unreadNotices)) }
                                achievementsObject(game)
                            }
                            Spacer(minLength: 0)
                            VStack(spacing: LobbyShortcut.spacing) {
                                ForEach(LobbyShortcut.right, id: \.self) { shortcut($0, badge: badge($0, unreadNotices: unreadNotices)) }
                            }
                        }
                        .padding(.top, LobbyShortcut.top)
                    }
                dcaCall(call)
                if reportNotice, membership.has(.report) { reportNoticeCard }
                questCard(game, month: YearMonth(now), ambient: ambient)
                // 每日簽到 and 每日一題 (contract §D.3), under the month's quests; 對戰 in its header.
                DailyCard(onBattle: { openBattle() })
                footer
            }
            .padding(.horizontal, 20).padding(.top, 4).padding(.bottom, 16)
        }
        // The four big objects stay at the bottom, where the feature screens keep their bar: always in reach.
        .safeAreaInset(edge: .bottom, spacing: 0) { dock(ambient: ambient) }
        .overlay { replayOverlay }
        .coordinateSpace(.named(Self.space))
        .scrollBounceBehavior(.basedOnSize)
        // A tap anywhere during the replay jumps to the final numbers; the tap itself still does what it does.
        .simultaneousGesture(TapGesture().onEnded { replayer.cancel() }, including: replayer.playing ? .all : .subviews)
        .modifier(FadeInWithReducedMotion())
        .background(skin.color(\.page).ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
        // 怪獸會員前 7 天全開's notes, each once, only while the lobby is in front with nothing over it or about to be
        // (記一筆 up or asked for is checked by the notes themselves, live, from `AppRouter`).
        .modifier(MemberOpenNotes(ready: onScreen && !covered && !modalPending && !replayer.playing && game.levelUpDue == nil && !store.recordsLocked))
        // Decided each time the lobby comes up, and again once StoreKit has said whether this is a member.
        .task(id: membership.has(.report)) { announceReport(now: Date()) }
        .onAppear {
            onScreen = true
            let opening = (!opened || opensAgain) && !reduceMotion && !AmbientMotion.uiTesting
            playOpening()
            if !opening { bounceReturning() }
            arrive(lead: opening ? 0.5 : 0.15)
            // A lobby that comes up without its sheet (rebuilt for a new skin, say) has no 記一筆 on screen.
            if !sheetUp { router.quickDCAClosed() }
            presentQuickDCA()
        }
        // A waiting request opens as soon as the lobby is free: asked for, the records read, a replay or a prompt over.
        .onChange(of: router.quickDCARequested) { _, _ in presentQuickDCA() }
        .onChange(of: store.recordsLocked) { _, _ in presentQuickDCA() }
        .onChange(of: replayer.playing) { _, playing in if !playing { presentQuickDCA() } }
        .onChange(of: modalPending) { _, pending in if !pending { presentQuickDCAAfterCover() } }
        // A 怪獸會員全開 note has gone (its sheet's onDismiss): a request that waited for it opens now. After the same
        // short wait as a cover, so a note whose button went to 會員 has taken the lobby off screen first.
        // What was earned meanwhile is replayed then (LEVEL×UP waited for the note too).
        .onChange(of: router.memberNoteShowing) { _, up in if !up { arrive(lead: 0.15); presentQuickDCAAfterCover() } }
        // Unlocked (or the privacy cover gone): a request that came in under the lock opens now.
        .onChange(of: appLock.locked || appLock.covered) { _, locked in if !locked { presentQuickDCAAfterCover() } }
        .onDisappear { onScreen = false; replayer.cancel(); ReviewPrompt.shared.release("replay") }
        // App Store 評分視窗: never over the lobby's replay (coins flying, the bar filling).
        .onChange(of: replayer.playing, initial: true) { _, playing in ReviewPrompt.shared.hold("replay", while: playing) }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background {
                backgroundAt = Date()
            } else if phase == .active, let away = backgroundAt {
                backgroundAt = nil
                if LobbyReturn.replays(away: Date().timeIntervalSince(away)) { opensAgain = true }
                if onScreen { playOpening() }
            }
        }
        // Earned while the lobby is in front (or the records were read late): replayed there and then.
        .onChange(of: LobbySnapshot.of(game, records: store.data, now: now)) { _, _ in arrive(lead: 0.15) }
        .onChange(of: covered) { _, isCovered in
            if isCovered { replayer.coverOpened() } else { replayer.coverClosed(); arrive(lead: 0.15); presentQuickDCAAfterCover() }
        }
        // 記一筆: what it earns is replayed once the sheet has gone (spec 3.2), never under it. A LEVEL×UP held while it
        // was up follows the replay (or comes at once, with nothing to replay).
        .sheet(isPresented: $quickDCA, onDismiss: { sheetUp = false; router.quickDCAClosed(); arrive(lead: 0.15); presentQuickDCA() }) {
            QuickDCASheet { quickDCA = false }
                .onAppear { quickDCAAppeared = true }
        }
        // The level and coin plates' explanations. 記一筆 and the replay wait for them like any sheet. The coin sheet
        // leads on to 金幣商店; what is bought there is not replayed as coins lost (`CoinShop.spendShown`).
        .sheet(item: $info, onDismiss: { arrive(lead: 0.15); presentQuickDCAAfterCover() }) { item in
            Group {
                switch item {
                case .level: LevelInfoSheet(xp: (store.data.game ?? GameState()).xp)
                case .coins: CoinInfoSheet()
                }
            }
            .presentationDetents(Self.detents(item))
        }
        // 「打開我的券商」 with no broker remembered yet: the one picked is remembered and opened (only opened: see
        // BrokerLink.swift). 記一筆 and the replay wait for it like any sheet.
        .sheet(isPresented: $pickingBroker, onDismiss: { arrive(lead: 0.15); presentQuickDCAAfterCover() }) {
            BrokerPickerSheet { broker in if let url = broker?.url { openURL(url) } }
        }
        // Asked for but never on screen: let go, so 記一筆 (and the prompts that wait for it) are not stuck for the launch.
        .task(id: quickDCA) {
            guard quickDCA else { return }
            try? await Task.sleep(for: SheetWatchdog.grace)
            guard !Task.isCancelled, quickDCA, SheetWatchdog.dropped(asked: quickDCA, appeared: quickDCAAppeared) else { return }
            quickDCA = false; sheetUp = false
            router.quickDCAClosed()
        }
    }

    /// How tall a plate's sheet opens: the coin sheet at full height, since it leads on to 金幣商店.
    static func detents(_ item: LobbyInfo) -> Set<PresentationDetent> {
        switch item {
        case .level: return [.medium, .large]
        case .coins: return [.large]
        }
    }

    /// The lobby can take 記一筆 now (`QuickDCARoute.lobbyFree`).
    private var lobbyFree: Bool {
        QuickDCARoute.lobbyFree(onScreen: onScreen, covered: covered, modalPending: modalPending, note: router.memberNoteShowing || info != nil || pickingBroker,
                                locked: appLock.locked || appLock.covered, replaying: replayer.playing, closing: sheetUp && !quickDCA)
    }

    /// The one way 記一筆 opens, for the lobby's button and a tapped reminder alike (final review I2): a request
    /// (`router.quickDCARequested`) opens the sheet once the lobby is free (`lobbyFree`), so it is never up together
    /// with LEVEL×UP, a 怪獸會員全開 note, the app lock or a replay, then the request is cleared. While the records are locked the
    /// request waits, and the sheet opens once they are read (`onChange(of: store.recordsLocked)`): never records over
    /// the lock. Nothing is saved by this; the person still taps 「記好了」. It never takes `LaunchPrompt`: it is asked
    /// for by the person, and only keeps the prompts that come by themselves away while it is up (`QuickDCARoute.busy`).
    private func presentQuickDCA() {
        guard router.quickDCARequested else { return }
        switch QuickDCARoute.decide(locked: store.recordsLocked, showing: quickDCA, free: lobbyFree) {
        case .wait: return
        case .drop: router.quickDCARequested = false; router.quickDCAFromReminder = false
        case .open:
            let game = store.data.game ?? GameState(), month = YearMonth(Date())
            // A tapped debit-day reminder for a month already on record (an old one, or 記一筆 used meanwhile): the
            // lobby without the sheet, so it never invites a second buy (QUICKDCA-FOLLOWUPS M1).
            if QuickDCARoute.skipsLogged(fromReminder: router.quickDCAFromReminder, logged: store.data.dcaLogged(in: month)) {
                router.quickDCARequested = false; router.quickDCAFromReminder = false
                return
            }
            ticksAtOpen = Set(Quests.forMonth(month, habit: game.habit ?? .dca, isNewbie: game.isNewbie)
                .filter { game.isDone($0, in: month, records: store.data) }.map(\.id))
            quickDCAAppeared = false
            quickDCA = true; sheetUp = true
            router.openQuickDCA()
        }
    }

    /// Once a cover over the lobby has finished going away: a sheet asked for in the middle of it may not come up.
    private func presentQuickDCAAfterCover() {
        guard router.quickDCARequested else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { presentQuickDCA() }
    }

    /// Back from a feature: its object swells once and settles, as the coins start to fly from it. Still under Reduce
    /// Motion and `--ui-testing`.
    private func bounceReturning() {
        guard let feature = returningFrom, !reduceMotion, !AmbientMotion.uiTesting else { return }
        bouncing = feature
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.14) { bouncing = nil }
    }

    // MARK: Replay (spec 5.3, 5.4)

    /// The lobby comes on screen: what grew since it was last seen is replayed, and what it shows now is remembered at
    /// once. Nothing to replay: LEVEL×UP right away, if one is due. Reduce Motion and `--ui-testing` show the final
    /// numbers at once and go straight to LEVEL×UP.
    private func arrive(lead: Double) {
        guard onScreen, !covered, !quickDCA, !sheetUp, !router.memberNoteShowing, info == nil, !pickingBroker, !replayer.playing, !store.recordsLocked else { return }
        let game = store.data.game ?? GameState(), date = Date()
        let order = Quests.forMonth(YearMonth(date), habit: game.habit ?? .dca, isNewbie: game.isNewbie).map(\.id)
        let snapshot = LobbySnapshot.of(game, records: store.data, now: date)
        let shown = shownStore.load()
        let replay = LobbyReplay.arrival(shown: shown, now: snapshot, questOrder: order, levelUpDue: game.levelUpDue, celebratedLevel: game.celebratedLevel)
        shownStore.save(snapshot)
        guard let replay, !reduceMotion, !AmbientMotion.uiTesting else {
            // Once the zoom back to the lobby has settled: a cover asked for in the middle of it may not come up.
            // A replay that started meanwhile ends in its own celebrate: not two big events at once.
            let celebrate = celebrateIfDue, replayer = replayer
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { if !replayer.playing { celebrate() } }
            return
        }
        replayer.play(replay, lead: lead, skin: skin, celebrate: celebrateIfDue)
    }

    /// The coins flying and 「+N XP」 floating, drawn over the lobby in its own coordinates.
    private var replayOverlay: some View {
        ZStack {
            if let start = replayer.flight, let to = spots[.coins], let from = flightOrigin {
                ReplayCoinFlight(start: start, from: from, to: CGPoint(x: to.minX + 16, y: to.midY))
            }
            if let float = replayer.xpFloat, let bar = spots[.bar] {
                ReplayXPFloat(float: float, at: CGPoint(x: bar.midX, y: bar.maxY + 12))
            }
            if let float = replayer.trainingFloat, let bar = spots[.bar] {
                ReplayTrainingFloat(float: float, at: CGPoint(x: bar.midX, y: bar.maxY + 34))
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    /// The object just left, or the numeral when none was (launch, or a page pushed from the lobby itself).
    private var flightOrigin: CGPoint? {
        if let feature = returningFrom, let rect = spots[.feature(feature)] { return CGPoint(x: rect.midX, y: rect.midY) }
        guard let numeral = spots[.numeral] else { return nil }
        return CGPoint(x: numeral.midX, y: numeral.midY)
    }

    // MARK: Opening

    /// Plays the opening when it is due: the first time the lobby is seen after launch, and the first time after the
    /// app was in the background. Reduce Motion and `--ui-testing` go straight to the final state.
    private func playOpening() {
        guard !opened || opensAgain else { return }
        opensAgain = false
        var still = Transaction(); still.disablesAnimations = true
        guard !reduceMotion, !AmbientMotion.uiTesting else {
            withTransaction(still) { opened = true }
            return
        }
        // Hidden at once (already so at launch; back from the background they were showing), then popped in on the
        // next turn of the run loop, so the change is a fresh animated one.
        withTransaction(still) { opened = false }
        DispatchQueue.main.async { opened = true }
    }

    // MARK: 怪獸月報 notice

    /// Shows the notice when last month's report has not been announced yet (members whose records reach back to
    /// that month), and records the month at once, so it is announced a single time.
    private func announceReport(now: Date) {
        guard !Self.testing, PocketReport.noticeDue(now: now, seen: reportSeenMonth, isMember: membership.has(.report), portfolio: store.data) else { return }
        reportSeenMonth = PocketReport.noticeMonth(now: now).key
        reportNotice = true
    }

    private var reportNoticeCard: some View {
        Button {
            reportNotice = false
            navigation.openFromLobby(.report)
        } label: {
            SkinCard {
                HStack(spacing: 10) {
                    MemberCrown().frame(width: 22, height: 22)
                    Text("上個月的怪獸月報出爐了").skinFont(.title(14)).fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 4)
                    Text("看看 ›").skinFont(.mono(12)).skinForeground(\.sub)
                }
                .frame(minHeight: 28)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("上個月的怪獸月報出爐了，打開看看")
        .accessibilityIdentifier("lobby-report-notice")
    }

    // MARK: Top bar

    /// Three resource plates, as a game's lobby has: the level on a round medal with its title and experience bar,
    /// the coins, and the streak (a tap opens the DCA history).
    private func topBar(_ game: GameState, hero: LobbyHero, ambient: Bool) -> some View {
        // While a replay plays, the bar, the level and the coins show its numbers; VoiceOver always hears the saved ones.
        let level = GameRules.level(xp: game.xp), display = replayer.display
        let fraction = CGFloat(display?.fraction ?? LobbyReplayPlayer.fraction(xp: game.xp))
        let coins = display?.coins ?? game.coins
        return HStack(spacing: 6) {
            LobbyPlate(strong: true, seed: 11) {
            HStack(spacing: 7) {
                LobbyMedal(size: 44) {
                    VStack(spacing: -3) {
                        Text("\(display?.level ?? level)").skinFont(.big(17)).contentTransition(.numericText())
                        Text("LV").skinFont(.mono(8))
                    }
                    .lineLimit(1).minimumScaleFactor(0.5)
                    .padding(.horizontal, 9)
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("等級 \(level)")
                VStack(alignment: .leading, spacing: 5) {
                    Text(LevelTitle.of(display?.level ?? level)).skinFont(.title(12)).skinForeground(\.ink)
                        .lineLimit(1).minimumScaleFactor(0.8)
                        .accessibilityHidden(true)
                    // The empty track still reads on the plate (a new player's bar is all track).
                    Capsule().fill(skin.color(\.sub).opacity(0.4))
                        .overlay(alignment: .leading) {
                            GeometryReader { geo in
                                Capsule().fill(skin.color(\.accent))
                                    // A highlight runs along the fill.
                                    .overlay { BarShine(enabled: ambient, color: .white) }
                                    .clipShape(Capsule())
                                    .frame(width: geo.size.width * fraction)
                            }
                        }
                        // The full bar's flash before LEVEL×UP.
                        .overlay {
                            Capsule().fill(Color.white).opacity(replayer.flashing ? 0.9 : 0)
                                .shadow(color: skin.color(\.accent), radius: replayer.flashing ? 6 : 0)
                                .allowsHitTesting(false)
                        }
                        // Narrower on a small screen, so the two plates on the right keep their numbers.
                        .frame(minWidth: 40, maxWidth: 84).frame(height: 6)
                        .scaleEffect(y: replayer.flashing ? 1.6 : 1)
                        .marksSpot(in: Self.space) { spots[.bar] = $0 }
                        .accessibilityElement()
                        .accessibilityLabel("經驗")
                        .accessibilityValue("\(game.xp) 經驗")
                        .accessibilityIdentifier("lobby-xp")
                }
            }
            .padding(.leading, 2).padding(.trailing, 12)
            }
            // A tap opens what the level and experience are (LOBBY-PLATES). Laid over the plate rather than around
            // it, so the medal and the bar stay their own VoiceOver elements (and `lobby-xp` keeps its value).
            .overlay {
                Button { info = .level } label: { Color.clear.frame(minHeight: 44).contentShape(Rectangle()) }
                    .buttonStyle(.plain)
                    .accessibilityLabel("等級說明")
                    .accessibilityHint("看等級與經驗怎麼得到")
                    .accessibilityIdentifier("lobby-level")
            }
            // Before the gap: the bar takes its full length whenever there is room.
            .layoutPriority(0.5)
            Spacer(minLength: 2)
            Button { info = .coins } label: {
                plate {
                    // A coin of its own (使用者 2026-12-07), no longer 配息's picture.
                    LobbyCoin().frame(width: 18, height: 18).padding(1)
                    Text(coins.formatted()).skinFont(.mono(12)).skinForeground(\.ink)
                        .contentTransition(.numericText(value: Double(coins)))
                        .lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle())
            .layoutPriority(1)
            .marksSpot(in: Self.space) { spots[.coins] = $0 }
            .accessibilityLabel("金幣 \(game.coins)")
            .accessibilityHint("看金幣怎麼得到，也能逛金幣商店")
            .accessibilityIdentifier("lobby-coins")
            Button { navigation.openFromLobby(.dcaHistory) } label: {
                plate {
                    // 「連續 N 個月」 by a small flame (使用者 2026-12-07); 「今天開始」 before a streak runs.
                    Image(systemName: "flame.fill").font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(skin.color(\.up))
                        .frame(width: 16, height: 20)
                        .accessibilityHidden(true)
                    Text(hero.plate).skinFont(.mono(12)).skinForeground(\.ink)
                        .contentTransition(.numericText(value: Double(hero.value)))
                        .lineLimit(1).minimumScaleFactor(0.7)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle())
            .layoutPriority(1)
            .accessibilityLabel(hero.label)
        }
        // The bar is fixed furniture: very large text sizes stop growing here, or the plates would not fit.
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    /// A small resource plate: a picture and a number, in the skin's own outline.
    private func plate<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        LobbyPlate {
            HStack(spacing: 4) { content() }
                .padding(.leading, 6).padding(.trailing, 8).padding(.vertical, 6)
        }
    }

    // MARK: Entries

    /// A lobby object: it bobs and does its signature move while `ambient` (spec 5.1); a tap squashes it, spreads a
    /// ring and plays the skin's confirm, and opens the feature in the same tap (5.2).
    private func entry(_ feature: Feature, ambient: Bool) -> some View {
        Button {
            taps[feature, default: 0] += 1
            ConfirmFeedback.confirm(skin)
            navigation.open(feature)
        } label: {
            VStack(spacing: 6) {
                SkinImage(feature.art).frame(width: 64, height: 64)
                    .signatureMove(feature, enabled: ambient)
                    .ambientBob(phase: LobbySignature.phase(feature), enabled: ambient)
                    .overlay { RingBurst(trigger: taps[feature] ?? 0, color: skin.color(\.accent)).frame(width: 130, height: 130) }
                // Plain bold names, no tags (使用者 2026-12-07).
                Text(feature.title).skinFont(.title(14)).skinForeground(\.ink).lineLimit(1)
            }
            .frame(minWidth: 80)
            .contentShape(Rectangle())
            // The opening: the objects pop in one after another.
            .scaleEffect(opened ? 1 : 0.4)
            .opacity(opened ? 1 : 0)
            .animation(LobbyOpening.animation(skin, delay: LobbyOpening.delay(feature)), value: opened)
        }
        .buttonStyle(PressableStyle())
        .scaleEffect(bouncing == feature ? 1.12 : 1)
        .animation(SkinMotion.of(skin).spring, value: bouncing)
        .modifier(ZoomSource(feature: feature, namespace: namespace))
        .marksSpot(in: Self.space) { spots[.feature(feature)] = $0 }
        .accessibilityLabel(feature.title)
        .accessibilityIdentifier("lobby-\(feature.rawValue)")
    }

    // MARK: Dock and side objects

    /// 找 ETF, 配息, 怪獸 and 工具 in a row along the bottom, under a thin line in the skin's own divider (使用者
    /// 2026-12-07), on the same page-coloured backing as `GameBottomBar`.
    private func dock(ambient: Bool) -> some View {
        VStack(spacing: 8) {
            SkinDivider(seed: 83).padding(.horizontal, 12)
            HStack(alignment: .top, spacing: 0) {
                ForEach([Feature.find, .dividends, .pocket, .tools], id: \.self) { feature in
                    entry(feature, ambient: ambient).frame(maxWidth: .infinity)
                }
            }
        }
        .padding(.horizontal, 8).padding(.top, 6).padding(.bottom, 6)
        .background(alignment: .bottom) {
            VStack(spacing: 0) {
                LinearGradient(colors: [skin.color(\.page).opacity(0), skin.color(\.page)], startPoint: .top, endPoint: .bottom)
                    .frame(height: GameBottomBar.fade)
                skin.color(\.page)
            }
            .padding(.top, -GameBottomBar.fade)
            .ignoresSafeArea(edges: .bottom)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }

    /// A round object beside the stage: its picture in a ring of the main colour, its name as plain text under the ring
    /// (使用者 2026-12-07: no ribbon tags), and a red dot with a number when there is something new.
    private func roundObject(_ icon: LobbyShortcut.Icon, title: String, badge: String?, delay: Double) -> some View {
        VStack(spacing: 4) {
            // The skin's own stage backdrop, small.
            LobbyFrame(size: LobbyShortcut.ring, seed: SkinSeed.of(title)) {
                switch icon {
                case .skin(let art): SkinImage(art).frame(width: 36, height: 36)
                case .art(let name): Artwork(name: name, size: 30)
                }
            }
            .overlay(alignment: .topTrailing) {
                if let badge { LobbyBadge(badge).offset(x: 4, y: -3).accessibilityHidden(true) }
            }
            Text(title).skinFont(.title(12)).skinForeground(\.ink).lineLimit(1).fixedSize()
        }
        .frame(width: LobbyShortcut.column, height: LobbyShortcut.objectHeight, alignment: .top)
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .contentShape(Rectangle())
        .scaleEffect(opened ? 1 : 0.4)
        .opacity(opened ? 1 : 0)
        .animation(LobbyOpening.animation(skin, delay: delay), value: opened)
    }

    /// What the red dot on a side object counts: unread notices on 通知. 對戰's (battles not looked at yet) is on the 每日
    /// card.
    private func badge(_ item: LobbyShortcut, unreadNotices: Int) -> Int {
        switch item {
        case .notices: return unreadNotices
        case .dex, .member, .battle: return 0
        }
    }

    /// A tap plays the skin's confirm and opens the object's screen straight from the lobby: the bar names it, and
    /// 「大廳」 or a swipe back returns here (LOBBY-BAR-TITLE).
    private func shortcut(_ item: LobbyShortcut, badge count: Int) -> some View {
        Button {
            ConfirmFeedback.confirm(skin)
            navigation.openFromLobby(item.route)
        } label: {
            roundObject(item.icon, title: item.title, badge: LobbyShortcut.badgeText(count), delay: item.openingDelay)
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(LobbyShortcut.spoken(item, count: count))
        .accessibilityIdentifier("lobby-side-\(item.rawValue)")
    }

    /// 對戰 from the 每日 card, opened straight from the lobby like the side objects.
    private func openBattle() {
        ConfirmFeedback.confirm(skin)
        navigation.openFromLobby(LobbyShortcut.battle.route)
    }

    /// 成就, under 圖鑑 in the left column: the fifth feature, which zooms open like the big objects. Its red dot counts
    /// the achievements reached since the wall was last seen.
    private func achievementsObject(_ game: GameState) -> some View {
        let fresh = seen.count(game)
        return Button {
            ConfirmFeedback.confirm(skin)
            navigation.open(.achievements)
        } label: {
            roundObject(.skin(.achievements), title: Feature.achievements.title, badge: LobbyShortcut.badgeText(fresh), delay: LobbyShortcut.achievementsDelay)
        }
        .buttonStyle(PressableStyle())
        .modifier(ZoomSource(feature: .achievements, namespace: namespace))
        .marksSpot(in: Self.space) { spots[.feature(.achievements)] = $0 }
        .accessibilityLabel(fresh > 0 ? "成就，\(fresh) 個新成就" : "成就")
        .accessibilityIdentifier("lobby-achievements")
    }

    /// The worn skin's name, which opens 外觀主題, and a labelled 設定 plate beside it (SETTINGS-REACH): settings,
    /// the account, the lock and 資料更新 in one tap from the lobby, not only behind 怪獸's unlabelled gear. At the foot of
    /// the lobby since 使用者 2026-12-07 (the redesign took the code-like 「SKN 001 · 黑金」 line from under the level
    /// badge), and in words rather than the skin's code.
    private var footer: some View {
        HStack(spacing: 8) {
            Button { navigation.openFromLobby(.skins) } label: {
                HStack(spacing: 5) {
                    Image(systemName: "paintpalette.fill").font(.caption.weight(.semibold)).accessibilityHidden(true)
                    Text("外觀主題・\(skin.name)").skinFont(.body(12)).lineLimit(1)
                }
                .skinForeground(\.sub)
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("外觀主題：\(skin.name)")
            .accessibilityIdentifier("lobby-skin-label")
            Spacer(minLength: 8)
            Button {
                ConfirmFeedback.confirm(skin)
                navigation.openFromLobby(.settings)
            } label: {
                LobbyPlate(seed: 29) {
                    HStack(spacing: 4) {
                        Image(systemName: "gearshape.fill").font(.caption.weight(.semibold))
                        Text("設定").skinFont(.title(12))
                    }
                    .skinForeground(\.ink)
                    .padding(.horizontal, 10).padding(.vertical, 6)
                }
                .frame(minHeight: 44).contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle())
            .accessibilityLabel("設定")
            .accessibilityIdentifier("lobby-settings")
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: 記一筆本月定投

    /// One big 「＋ 記一筆本月定投」 under the stage (使用者 2026-12-07, the lobby redesign), with what it earns under it
    /// in small grey words, from the game's own rules (`LobbyDCACall`). Once this month is on record it turns into a
    /// calm 「本月已定投 ✓」, which still opens 記一筆 for a second buy (a top-up earns nothing more). Both open the sheet
    /// the one way it opens (`presentQuickDCA`); while the records are locked the button waits, dimmed.
    private func dcaCall(_ call: LobbyDCACall) -> some View {
        let locked = store.recordsLocked
        return VStack(spacing: 6) {
            Button { openQuickDCA() } label: { Text(call.title) }
                .buttonStyle(LobbyCallStyle(primary: !call.logged))
                .disabled(locked)
                .opacity(locked ? 0.4 : 1)
                .accessibilityLabel(call.logged ? "本月已定投，再記一筆" : "記一筆本月定投")
                .accessibilityHint(locked ? LobbyDCACall.reading : (call.logged ? "加碼也能再記一筆" : "這個月還沒定投"))
                .accessibilityIdentifier(call.logged ? "lobby-quick-dca-again" : "lobby-quick-dca")
            // While the records are locked they read as empty: a newbie's reward and streak would show, so it waits.
            Text(call.noteShown(locked: locked)).skinFont(.body(12)).skinForeground(\.sub)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
            // Smaller, in the skin's secondary button (使用者 2026-12-07): open the broker, buy, come back, 記一筆. It
            // only opens the person's own broker app, never an order, and no 「推薦」 wording may join it here.
            OpenBrokerButton(picking: $pickingBroker)
                .padding(.top, 2)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 2)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    /// 記一筆, from the big button or the 定投 chip.
    private func openQuickDCA() {
        // As any tap during the replay does: the final numbers at once, then the sheet.
        replayer.cancel()
        router.quickDCARequested = true
        presentQuickDCA()
    }

    // MARK: Quests

    /// What tapping a quest's chip does while the quest is not done (QUEST-ROWS): 定投 opens 記一筆 (not while the records
    /// are locked), the others open where they are done. Nil when there is nothing to open.
    private func questAction(_ quest: Quest) -> (() -> Void)? {
        if quest.trigger == .dcaLogged { return store.recordsLocked ? nil : { openQuickDCA() } }
        guard let place = QuestPlace.of(quest.trigger) else { return nil }
        return { go(place) }
    }

    /// One quest as a small chip: filled with a ✓ once done (as the replay shows it, `shown`), a button to where it is
    /// done while it is not. VoiceOver hears the full title and the real state (spec 6).
    @ViewBuilder private func questChip(_ quest: Quest, shown: Bool, done: Bool, confetti: [Color]) -> some View {
        let face = QuestChipFace(title: QuestChip.title(quest), done: shown)
            .scaleEffect(replayer.popping == quest.id ? 1.25 : 1)
            .overlay { BurstView(trigger: replayer.confetti[quest.id] ?? 0, center: .center, colors: confetti).frame(width: 64, height: 64) }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        if !done, let action = questAction(quest) {
            Button(action: action) { face }
                .buttonStyle(PressableStyle())
                .accessibilityLabel(quest.title)
                .accessibilityValue("未完成")
                .accessibilityHint(quest.trigger == .dcaLogged ? "記一筆本月定投" : "前往完成")
                .accessibilityIdentifier("lobby-quest-\(quest.id)")
        } else {
            face
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(quest.title)
                .accessibilityValue(done ? "已完成" : "未完成")
                .accessibilityIdentifier("lobby-quest-\(quest.id)")
        }
    }

    private func go(_ place: QuestPlace) {
        replayer.cancel()
        switch place {
        case .feature(let feature): navigation.open(feature)
        case .screen(let feature, let route): navigation.openIn(feature, route)
        }
    }

    private func questCard(_ game: GameState, month: YearMonth, ambient: Bool) -> some View {
        let quests = Quests.forMonth(month, habit: game.habit ?? .dca, isNewbie: game.isNewbie)
        // A quest done elsewhere ticks when the replay reaches it.
        let unticked = replayer.display?.unticked ?? []
        let holdsTicks = quickDCA || sheetUp
        let shownDone = { (quest: Quest) in
            game.isDone(quest, in: month, records: store.data) && !unticked.contains(quest.id) && (!holdsTicks || ticksAtOpen.contains(quest.id))
        }
        let done = quests.filter(shownDone).count
        let finalDone = quests.filter { game.isDone($0, in: month, records: store.data) }.count
        let reward = quests.count * (GameRules.xp[.questDone] ?? 0)
        let confetti = skin.burst.map { Color(rgb: $0) }
        let progress = quests.isEmpty ? 0 : Double(done) / Double(quests.count)
        func chips() -> some View {
            ForEach(quests) { quest in
                questChip(quest, shown: shownDone(quest), done: game.isDone(quest, in: month, records: store.data), confetti: confetti)
            }
        }
        // Compact (使用者 2026-12-07): 「本月任務 x / 3」 with what the month's quests pay, a bar, and a chip per quest.
        return SkinCard {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Text("本月任務").skinFont(.title(14)).skinForeground(\.ink)
                        Text("\(done) / \(quests.count)").skinFont(.mono(13))
                            .foregroundStyle(skin.color(skin.lightText ? \.accent : \.ink))
                            .contentTransition(.numericText(value: Double(done)))
                            .scaleEffect(replayer.popping != nil ? 1.12 : 1, anchor: .leading)
                    }
                    // VoiceOver reads the real count, not the replay's in-between one (spec 6).
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("本月任務 \(finalDone)/\(quests.count)")
                    Spacer(minLength: 8)
                    // The reward not yet earned breathes (spec 5.1).
                    Text("+\(reward) XP").skinFont(.mono(11)).skinForeground(\.sub)
                        .breathes(ambient && done < quests.count, anchor: .trailing)
                }
                // Pixel blocks need the height to show inside their frame.
                SkinBar(value: progress, height: skin.style.button == .pixelBlock ? 12 : 6, label: "本月任務進度")
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) { chips() }
                    VStack(alignment: .leading, spacing: 0) { chips() }
                }
            }
        }
    }
}

/// When the lobby counts as covered, so its ambient motion pauses (AMBIENT-COVERED).
enum LobbyCover {
    static func hides(covered: Bool, locked: Bool, sheet: Bool, note: Bool, info: Bool) -> Bool {
        covered || locked || sheet || note || info
    }
}

/// Where a 本月任務 is done (QUEST-ROWS): a quest row not done yet opens it. 本月定投 has its own 記一筆 tag instead.
enum QuestPlace: Equatable {
    case feature(Feature)
    case screen(Feature, AppRoute)

    static func of(_ trigger: QuestTrigger) -> QuestPlace? {
        switch trigger {
        case .dcaLogged: return nil
        case .dividendsViewed: return .feature(.dividends)
        case .newETFResearched, .firstDexCard: return .feature(.find)
        // The debit-day reminder in 提醒中心 is the first plan (onboarding's reminder step completes it too).
        case .reminderSet, .firstPlanSet: return .screen(.tools, .reminders)
        case .reconciled: return .screen(.tools, .broker)
        }
    }
}

/// The places on the lobby the replay's coins and 「+N XP」 come from and go to.
enum ReplaySpot: Hashable {
    case feature(Feature), numeral, coins, bar
}

extension View {
    /// Reports this view's frame in the named coordinate space whenever it changes (the lobby's replay spots).
    func marksSpot(in space: String, _ report: @escaping (CGRect) -> Void) -> some View {
        onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(space)) }, action: report)
    }
}

/// Marks a lobby object as the source the feature screen zooms out of.
struct ZoomSource: ViewModifier {
    let feature: Feature
    let namespace: Namespace.ID?
    @ViewBuilder func body(content: Content) -> some View {
        if let namespace { content.matchedTransitionSource(id: feature, in: namespace) } else { content }
    }
}

/// UX review #10: a quick look at another app (the broker's, say) and back shows the lobby as it was; only a return
/// after `replayAfter` drops 存股獸 and the objects in again.
enum LobbyReturn {
    static let replayAfter: TimeInterval = 30 * 60
    static func replays(away: TimeInterval) -> Bool { away >= replayAfter }
}
