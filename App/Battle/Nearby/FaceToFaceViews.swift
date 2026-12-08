import SwiftUI

/// What one tap on 開房間, 加入 or 跟小存練習 opened: its room lives until 離開.
private struct FaceToFaceRun {
    let id = UUID()
    let mode: FaceToFaceSession.Mode
    let nickname: String

    init(mode: FaceToFaceSession.Mode, nickname: String) {
        self.mode = mode
        self.nickname = nickname
    }
}

/// 面對面對戰 (design 2026-12-08 §5.1, §5.7, §5.9): 開房間, 加入 and 跟小存練習, then the room a `FaceToFaceSession`
/// drives until 離開. No sign-in and no network: the nickname is the cloud one when there is one, otherwise the one
/// kept on this phone, asked for the first time (`NicknameSheet(local: true)`). Fewer than five cards stops all three
/// before any room opens (review point 5 of the plan).
struct FaceToFaceHomeView: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var service = BattleService.shared
    @Environment(\.skin) private var skin
    /// The room being played in; nil shows the three buttons.
    @State private var run: FaceToFaceRun?
    @State private var naming = false
    /// The button that opened the nickname sheet: its room opens once a nickname is saved.
    @State private var pending: FaceToFaceSession.Mode?
    /// The cloud nickname is being asked for before a room opens.
    @State private var checking = false
    /// A room found this phone can only join (it can not be a Bluetooth peripheral).
    @State private var canHost = true

    init() {}

    private var game: GameState { store.data.game ?? GameState() }
    private var cardCount: Int { BattleDeck.candidates(collected: game.collected, funds: store.dexFunds).count }
    private var nickname: String? { FaceToFaceSession.myNickname(service: service, game: game) }

    var body: some View {
        // A ZStack, not a Group: the modifiers below then belong to the page, not to whichever child is showing.
        ZStack {
            if let run {
                FaceToFaceRoomView(mode: run.mode, nickname: run.nickname, store: store) { hostable in
                    if !hostable { canHost = false }
                    self.run = nil
                }
                .id(run.id)
            } else {
                home
            }
        }
        .navigationTitle(BattleText.f2fTitle).navigationBarTitleDisplayMode(.inline)
        .toolbarBackground(.hidden, for: .navigationBar)
        .task { await loadNickname() }
        .sheet(isPresented: $naming, onDismiss: afterNaming) {
            NicknameSheet(initial: game.faceToFaceNickname ?? "", local: true)
        }
    }

    private var home: some View {
        let count = cardCount
        let enough = count >= Battle.deckSize
        return Page {
            SkinSection(BattleText.f2fFriendTitle, subtitle: BattleText.f2fFriendSubtitle) {
                VStack(alignment: .leading, spacing: 12) {
                    modeButton(BattleText.f2fHost, mode: .host, primary: true, enabled: enough && canHost,
                               identifier: "f2f-host")
                    if !canHost {
                        Text(BattleText.f2fCannotHost)
                            .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("f2f-cannot-host")
                    }
                    modeButton(BattleText.f2fJoin, mode: .guest, primary: false, enabled: enough, identifier: "f2f-join")
                }
                .padding(.vertical, 6)
            }
            SkinSection(BattleText.f2fPracticeTitle, subtitle: BattleText.f2fPracticeSubtitle) {
                modeButton(BattleText.f2fPractice, mode: .practice, primary: false, enabled: enough,
                           identifier: "f2f-practice")
                    .padding(.vertical, 6)
            }
            if !enough { collectCard(count) }
            if let name = nickname {
                Text(BattleText.f2fNickname(name))
                    .skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                    .accessibilityIdentifier("f2f-nickname")
            }
            BattleDisclaimer()
        }
    }

    private func modeButton(_ title: String, mode: FaceToFaceSession.Mode, primary: Bool, enabled: Bool,
                            identifier: String) -> some View {
        let live = enabled && !checking
        return Button { open(mode) } label: { Text(title) }
            .buttonStyle(SkinButtonStyle(primary: primary, seed: SkinSeed.of(title), stretch: true))
            .disabled(!live)
            .opacity(live ? 1 : 0.4)
            .accessibilityIdentifier(identifier)
    }

    private func collectCard(_ count: Int) -> some View {
        SkinCard {
            VStack(alignment: .leading, spacing: 10) {
                Text(BattleText.collectMore(count))
                    .skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("f2f-collect")
                NavigationLink(value: AppRoute.dexBook) { Text("去圖鑑看看") }
                    .buttonStyle(SkinButtonStyle(primary: false, horizontal: 18, seed: SkinSeed.of("去圖鑑看看")))
            }
        }
    }

    // MARK: Actions

    /// The cloud nickname, once a launch, when signed in (§5.7: it is the one used when there is one).
    private func loadNickname() async {
        guard service.signedIn, !service.nicknameLoaded else { return }
        try? await service.loadNickname()
    }

    private func open(_ mode: FaceToFaceSession.Mode) {
        guard run == nil, !checking, cardCount >= Battle.deckSize else { return }
        checking = true
        Task {
            // A nickname kept on this phone is enough to play offline; only with none is the cloud asked first.
            if service.nickname == nil, game.faceToFaceNickname == nil { await loadNickname() }
            checking = false
            if let name = nickname {
                run = FaceToFaceRun(mode: mode, nickname: name)
            } else {
                pending = mode
                naming = true
            }
        }
    }

    private func afterNaming() {
        guard let mode = pending else { return }
        pending = nil
        if let name = nickname { run = FaceToFaceRun(mode: mode, nickname: name) }
    }
}

/// One room, from 開房間, 加入 or 跟小存練習 to 離開: whatever `FaceToFaceSession.screen` says, in the skin. Leaving the
/// page (離開, or the back button) closes the link and lets the screen lock again.
struct FaceToFaceRoomView: View {
    @StateObject private var session: FaceToFaceSession
    @Environment(\.skin) private var skin
    private let nickname: String
    /// Called after 離開, with whether this phone can still host.
    private let onLeave: (Bool) -> Void
    /// The room number while this phone hosts: still shown once the friend is in.
    @State private var roomCode: String?
    /// 開打 was tapped; the opponent's is still to come.
    @State private var started = false
    /// The room tapped in the list, while it connects.
    @State private var joining: String?

    init(mode: FaceToFaceSession.Mode, nickname: String, store: PortfolioStore,
         arguments: [String] = ProcessInfo.processInfo.arguments, onLeave: @escaping (Bool) -> Void) {
        self.nickname = nickname
        self.onLeave = onLeave
        // Made once for this view's life (the autoclosure), with the fixed nonces and room number of a simulated
        // launch.
        _session = StateObject(wrappedValue: FaceToFaceSession(
            mode: mode, link: FaceToFaceSession.link(for: mode, arguments: arguments), nickname: nickname,
            store: store, nonce: FaceToFaceSession.nonceSource(for: mode, arguments: arguments),
            roomCode: FaceToFaceSession.roomCodeSource(arguments: arguments)))
    }

    var body: some View {
        // In a ZStack that stays while the screens inside change, so 離開 on disappearing means leaving the page only.
        ZStack { content }
            .onAppear { session.begin() }
            .onDisappear { session.leave() }
            .onChange(of: session.screen, initial: true) { _, screen in
                if case .hosting(let code) = screen { roomCode = code }
                if screen != .confirming { started = false }
                if screen != .browsing { joining = nil }
            }
    }

    @ViewBuilder private var content: some View {
        switch session.screen {
        case .idle:
            Page {
                ProgressView().frame(maxWidth: .infinity)
                leaveButton
            }
        case .hosting(let code):
            if session.mode == .practice {
                practiceJoining
            } else {
                hosting(code)
            }
        case .browsing:
            rooms
        case .confirming:
            confirming
        case .picking:
            FaceToFacePicker(session: session, onLeave: leave)
        case .waiting:
            waiting
        case .replay(let record):
            replay(record)
        case .failed(let text):
            failed(text)
        }
    }

    // MARK: Screens

    private func hosting(_ code: String) -> some View {
        Page {
            SkinCard {
                VStack(spacing: 10) {
                    Text(BattleText.f2fRoomNumber).skinFont(.title(14)).foregroundStyle(skin.color(\.sub))
                    Text(code)
                        .skinFont(.big(46))
                        .foregroundStyle(skin.color(\.ink))
                        .accessibilityIdentifier("f2f-room-code")
                    Text(BattleText.f2fWaitingFriend).skinFont(.body(15)).foregroundStyle(skin.color(\.ink))
                    Text(BattleText.f2fNickname(nickname)).skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                }
                .frame(maxWidth: .infinity)
            }
            leaveButton
            BattleDisclaimer()
        }
    }

    /// 跟小存練習 before 小存 is in: no room number to show.
    private var practiceJoining: some View {
        Page {
            SkinCard {
                Text(BattleText.f2fPracticeJoining)
                    .skinFont(.title(17))
                    .frame(maxWidth: .infinity)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("f2f-practice-joining")
            leaveButton
        }
    }

    private var rooms: some View {
        Page {
            VStack(alignment: .leading, spacing: 8) {
                SectionHeading(title: BattleText.f2fRoomsTitle, subtitle: BattleText.f2fRoomsSubtitle)
                if session.rooms.isEmpty {
                    SkinCard {
                        Text(BattleText.f2fNoRooms).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("f2f-no-rooms")
                } else {
                    ForEach(session.rooms) { room in roomRow(room) }
                }
            }
            leaveButton
            BattleDisclaimer()
        }
    }

    private func roomRow(_ room: NearbyRoom) -> some View {
        Button {
            joining = room.code
            session.join(room)
        } label: {
            SkinCard {
                HStack(spacing: 12) {
                    Text(BattleText.f2fRoom(room.code)).skinFont(.title(18)).foregroundStyle(skin.color(\.ink))
                    Spacer(minLength: 8)
                    if joining == room.code {
                        Text(BattleText.f2fConnecting).skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                    } else {
                        Text("›").skinFont(.title(18)).foregroundStyle(skin.color(\.sub)).accessibilityHidden(true)
                    }
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(joining != nil)
        .accessibilityIdentifier("f2f-room-\(room.code)")
    }

    private var confirming: some View {
        let name = session.opponent ?? FaceToFaceSession.opponentName("")
        return Page {
            if session.mode == .host, let roomCode {
                HStack(spacing: 6) {
                    Text(BattleText.f2fRoomNumber).skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                    Text(roomCode)
                        .skinFont(.mono(15))
                        .foregroundStyle(skin.color(\.sub))
                        .accessibilityIdentifier("f2f-room-code")
                }
            }
            SkinCard {
                VStack(spacing: 10) {
                    if session.mode != .guest {
                        Text(BattleText.f2fJoined(name)).skinFont(.title(16)).foregroundStyle(skin.color(\.sub))
                    }
                    Text(BattleText.f2fConfirm(name))
                        .skinFont(.title(20))
                        .multilineTextAlignment(.center)
                        .fixedSize(horizontal: false, vertical: true)
                    if started {
                        Text(BattleText.f2fWaitStart).skinFont(.body(13)).foregroundStyle(skin.color(\.sub))
                    }
                }
                .frame(maxWidth: .infinity)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("f2f-confirm")
            Button {
                started = true
                session.start()
            } label: { Text(BattleText.f2fStart) }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(BattleText.f2fStart), stretch: true))
                .disabled(started)
                .opacity(started ? 0.4 : 1)
                .accessibilityIdentifier("f2f-start")
            leaveButton
            BattleDisclaimer()
        }
    }

    private var waiting: some View {
        Page {
            FaceToFaceStatusCard(ready: session.opponentReady, opponent: session.opponent)
            SkinCard {
                Text(BattleText.f2fYouReady).skinFont(.title(17)).frame(maxWidth: .infinity)
            }
            leaveButton
            BattleDisclaimer()
        }
    }

    /// The replay with 再打一場 (再練一場) and 離開; the two phones' results differing is said above it (§5.8).
    private func replay(_ record: BattleRecord) -> some View {
        let again: () -> Void = { session.again() }
        let ending: ReplayEnding = session.mode == .practice
            ? .practice(again: again, leave: leave)
            : .faceToFace(again: again, leave: leave)
        return VStack(spacing: 0) {
            if session.resultMismatch {
                BattleErrorCard(BattleText.f2fResultMismatch)
                    .padding(.horizontal, 16).padding(.top, 8)
            }
            BattleReplayView(record: record, ending: ending).id(record.id)
        }
        .background { Palette.page.ignoresSafeArea() }
    }

    private func failed(_ text: String) -> some View {
        Page {
            SkinCard {
                Text(text).skinFont(.body(15)).fixedSize(horizontal: false, vertical: true)
            }
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("f2f-error")
            if text == BattleText.f2fUnauthorized || session.radio == .unauthorized {
                Button(action: openSettings) { Text(BattleText.f2fSettings) }
                    .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(BattleText.f2fSettings), stretch: true))
                    .accessibilityIdentifier("f2f-settings")
            }
            leaveButton
        }
    }

    private var leaveButton: some View {
        Button(action: leave) { Text(BattleText.f2fLeave) }
            .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(BattleText.f2fLeave), stretch: true))
            .accessibilityIdentifier("f2f-leave")
    }

    // MARK: Actions

    private func leave() {
        session.leave()
        onLeave(session.canHost)
    }

    private func openSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }
}

/// 挑牌組 inside the room: the last deck laid out again (also after 再打一場), the opponent's state above, and
/// 準備好了 sends the sealed envelope.
private struct FaceToFacePicker: View {
    @EnvironmentObject private var store: PortfolioStore
    @ObservedObject private var session: FaceToFaceSession
    private let onLeave: () -> Void
    @State private var slots: [String] = []
    @State private var prepared = false
    @State private var failure: String?

    init(session: FaceToFaceSession, onLeave: @escaping () -> Void) {
        _session = ObservedObject(wrappedValue: session)
        self.onLeave = onLeave
    }

    private var game: GameState { store.data.game ?? GameState() }
    private var candidates: [Fund] { BattleDeck.candidates(collected: game.collected, funds: store.dexFunds) }

    var body: some View {
        let funds = candidates
        let ready = slots.count == Battle.deckSize
        Page {
            FaceToFaceStatusCard(ready: session.opponentReady, opponent: session.opponent)
            if funds.count < Battle.deckSize {
                SkinCard {
                    Text(BattleText.collectMore(funds.count)).skinFont(.body(14)).fixedSize(horizontal: false, vertical: true)
                }
            }
            DeckSlotsEditor(slots: $slots, candidates: funds, game: game, series: { self.series($0) })
            if let failure { BattleErrorCard(failure) }
            Button(action: submit) { Text(BattleText.f2fReady) }
                .buttonStyle(SkinButtonStyle(primary: true, seed: SkinSeed.of(BattleText.f2fReady), stretch: true))
                .disabled(!ready)
                .opacity(ready ? 1 : 0.4)
                .accessibilityIdentifier("f2f-ready")
            Button(action: onLeave) { Text(BattleText.f2fLeave) }
                .buttonStyle(SkinButtonStyle(primary: false, seed: SkinSeed.of(BattleText.f2fLeave), stretch: true))
                .accessibilityIdentifier("f2f-leave")
            BattleDisclaimer()
        }
        .onAppear(perform: prepare)
        .onChange(of: slots) { failure = nil }
    }

    private func series(_ code: String) -> DexSeries { DexSeries.of(store.dexFund(code)) }

    private func prepare() {
        guard !prepared else { return }
        prepared = true
        slots = BattleDeck.prefill(preselect: nil, last: BattleDeck.last(), available: candidates.map(\.id))
    }

    private func submit() {
        guard let deck = BattleDeck.deck(slots, game: game, series: { self.series($0) }) else {
            failure = BattleText.deckShape
            return
        }
        BattleDeck.save(slots)
        session.ready(deck: deck)
    }
}

/// 「對方挑牌中…」 or 「對方準備好了」, and who the opponent is.
private struct FaceToFaceStatusCard: View {
    @Environment(\.skin) private var skin
    private let ready: Bool
    private let opponent: String?

    init(ready: Bool, opponent: String?) {
        self.ready = ready
        self.opponent = opponent
    }

    var body: some View {
        SkinCard {
            HStack(spacing: 10) {
                Text(ready ? BattleText.f2fOpponentReady : BattleText.f2fOpponentPicking)
                    .skinFont(.title(16))
                    .foregroundStyle(skin.color(ready ? \.accent : \.ink))
                Spacer(minLength: 8)
                if let opponent {
                    Text(BattleText.f2fOpponent(opponent)).skinFont(.body(13)).foregroundStyle(skin.color(\.sub)).lineLimit(1)
                }
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("f2f-status")
    }
}
