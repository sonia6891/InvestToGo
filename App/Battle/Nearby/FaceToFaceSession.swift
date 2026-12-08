import Foundation
import Security
import UIKit

/// What reaches Sentry when the two phones computed different results (design 2026-12-08 §5.6): the protocol version
/// only, never a nickname or a deck.
struct FaceToFaceResultMismatch: Error {
    let version: Int
}

/// One phone's 面對面對戰 (design 2026-12-08 §5): drives the pure `FaceToFaceMatch` over a `NearbyLink`, and adds what
/// the state machine leaves to the app: the screen to show, the reveal timeout, the screen staying on, the nickname
/// cache, and recording and paying for a finished battle.
///
/// - The host (and 跟小存練習) is side A, the guest side B.
/// - Every failure closes the link and shows its §5.8 text. A failure after the battle was recorded (the opponent
///   left or the link dropped during the replay) keeps the replay on screen (§5.8 「開牌後斷線：不顯示錯誤」); the
///   text is shown when 再打一場 is tapped, since there is nobody left to play.
/// - After `leave()` nothing more happens.
@MainActor final class FaceToFaceSession: ObservableObject {
    enum Mode: Equatable { case host, guest, practice }

    enum Screen: Equatable {
        case idle
        /// The room is open under this number, waiting for a guest.
        case hosting(code: String)
        /// Looking for rooms: `rooms` lists them (an empty list shows `BattleText.f2fNoRooms`).
        case browsing
        /// Connected, the opponent's nickname is in `opponent`: 開打?
        case confirming
        case picking
        /// 準備好了 was tapped; `opponentReady` says whether the opponent's envelope is in.
        case waiting
        case replay(BattleRecord)
        case failed(String)
    }

    @Published private(set) var screen: Screen = .idle
    @Published private(set) var radio: NearbyRadio = .unknown
    @Published private(set) var rooms: [NearbyRoom] = []
    @Published private(set) var opponent: String?
    @Published private(set) var opponentReady = false
    @Published private(set) var resultMismatch = false
    @Published private(set) var canHost = true

    /// What this phone calls itself when no nickname was found (the screens ask for one first, so only a slip).
    static let fallbackNickname = "玩家"
    /// The nonces a simulated launch uses (UI tests, `--demo-nearby`), so screenshots are always the same battle.
    static let simulatedNonceA = String(repeating: "0", count: 64)
    static let simulatedNonceB = String(repeating: "f", count: 64)
    /// How long 小存 takes to join the player's room under `--demo-nearby`.
    static let demoJoinDelay: TimeInterval = 1

    let mode: Mode
    private let link: NearbyLink
    private let nickname: String
    private let store: PortfolioStore
    private let service: BattleService
    private let now: () -> Date
    private let nonce: () -> String
    private let revealTimeout: TimeInterval
    private let roomCode: () -> String
    private var match: FaceToFaceMatch

    private var begun = false
    /// `leave()` was called: every later event and tap is ignored.
    private var left = false
    /// The link was closed after a failure: the session is over.
    private var over = false
    /// A failure that came while the replay was on screen: shown when 再打一場 is tapped.
    private var lateFailure: String?
    /// The battle on screen was already handed to `BattleService.keep` (once per game).
    private var recorded = false
    private var timeoutTask: Task<Void, Never>?
    /// This session turned the auto-lock off and has not turned it back on. A `let` of a Sendable class so the
    /// nonisolated `deinit` may read it.
    private let awake = AwakeFlag()

    init(mode: Mode, link: NearbyLink, nickname: String, store: PortfolioStore, service: BattleService = .shared,
         now: @escaping () -> Date = Date.init, nonce: @escaping () -> String = FaceToFaceSession.randomNonce,
         revealTimeout: TimeInterval = FaceToFace.revealTimeout,
         roomCode: @escaping () -> String = FaceToFaceSession.randomRoomCode) {
        let name = nickname.isEmpty ? FaceToFaceSession.fallbackNickname : nickname
        self.mode = mode
        self.link = link
        self.nickname = name
        self.store = store
        self.service = service
        self.now = now
        self.nonce = nonce
        self.revealTimeout = revealTimeout
        self.roomCode = roomCode
        match = FaceToFaceMatch(side: mode == .guest ? .b : .a, nickname: name,
                                kind: mode == .practice ? .practice : .faceToFace,
                                opponentName: FaceToFaceSession.opponentName)
    }

    deinit {
        // deinit is not on the main actor, so it reads only `awake` (a Sendable `let`) and lets the auto-lock come back
        // on with a hop there. A pending reveal timer holds the session weakly and finds nothing to do.
        if awake.on {
            Task { @MainActor in FaceToFaceSession.releaseAwake() }
        }
    }

    // MARK: Taps

    /// host and practice: open a room (in practice 小存 joins it); guest: look for rooms. The screen stays on until
    /// `leave()`.
    func begin() {
        guard !begun, !left else { return }
        begun = true
        if let cloud = service.nickname {
            // The cloud nickname, kept on the phone so it is there offline too (§5.7).
            try? store.updateGame { $0.faceToFaceNickname = cloud }
        }
        holdAwake()
        link.onEvent = { [weak self] event in self?.handle(event) }
        switch mode {
        case .host, .practice:
            let code = roomCode()
            screen = .hosting(code: code)
            link.host(roomCode: code)
        case .guest:
            screen = .browsing
            link.browse()
        }
    }

    func join(_ room: NearbyRoom) {
        guard isLive, mode == .guest, screen == .browsing else { return }
        link.join(room)
    }

    /// 開打.
    func start() {
        guard isLive else { return }
        send(match.tapStart())
        sync()
    }

    /// 準備好了 with the picked deck. A deck that is not valid is refused (nothing happens).
    func ready(deck: [DeckCard]) {
        guard isLive else { return }
        send(match.ready(deck: deck, nonce: nonce(), now: now()))
        sync()
    }

    /// 再打一場 (再練一場). After the opponent left or the link dropped, shows that instead.
    func again() {
        guard !left else { return }
        if let lateFailure {
            screen = .failed(lateFailure)
            return
        }
        guard isLive else { return }
        let out = match.tapAgain()
        guard !out.isEmpty else { return }
        recorded = false
        send(out)
        sync()
    }

    /// 離開: says bye, closes the link and lets the screen lock again.
    func leave() {
        guard !left else { return }
        left = true
        send(match.leave())
        cancelTimeout()
        link.close()
        link.onEvent = nil
        if awake.on {
            awake.on = false
            Self.releaseAwake()
        }
    }

    // MARK: Helpers for the screens and the link

    /// 32 bytes from the system's secure random generator, as 64 lowercase hexadecimal characters (§5.5).
    nonisolated static func randomNonce() -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        if SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) != errSecSuccess {
            // SystemRandomNumberGenerator is the system's secure generator as well.
            var generator = SystemRandomNumberGenerator()
            bytes = bytes.map { _ in UInt8.random(in: 0...255, using: &generator) }
        }
        return FaceToFace.hex(bytes)
    }

    /// "0000" to "9999".
    nonisolated static func randomRoomCode() -> String {
        let number = Int.random(in: 0...9999)
        let digits = String(number)
        return String(repeating: "0", count: 4 - digits.count) + digits
    }

    /// The opponent's nickname as shown and recorded: checked with the same rules as our own (§5.7); one that breaks
    /// them is 「對手」.
    nonisolated static func opponentName(_ raw: String) -> String {
        NicknameRules.problem(raw) == nil ? NicknameRules.fold(raw) : "對手"
    }

    /// The cloud battle nickname when there is one, otherwise the one kept on this phone.
    static func myNickname(service: BattleService, game: GameState) -> String? {
        service.nickname ?? game.faceToFaceNickname
    }

    /// The nonces for this phone's session: fixed in a simulated launch (A all `0`, B all `f`), random otherwise.
    static func nonceSource(for mode: Mode, arguments: [String]) -> () -> String {
        guard AccountStore.simulatedLaunch(arguments: arguments) else { return FaceToFaceSession.randomNonce }
        let fixed = mode == .guest ? simulatedNonceB : simulatedNonceA
        return { fixed }
    }

    /// The room number this phone opens under: fixed in a simulated launch (`PracticeOpponent.roomCode`, 4821), so
    /// the UI tests' screenshots of the room are always the same; random otherwise.
    static func roomCodeSource(arguments: [String]) -> () -> String {
        guard AccountStore.simulatedLaunch(arguments: arguments) else { return FaceToFaceSession.randomRoomCode }
        return { PracticeOpponent.roomCode }
    }

    /// 跟小存練習, or a simulated launch with `--demo-nearby`: an in-memory link with 小存 on the other end (as B
    /// joining the player's room about a second later, or as A in room 4821 when the player looks for rooms).
    /// Otherwise the phone's Bluetooth.
    static func link(for mode: Mode, arguments: [String]) -> NearbyLink {
        let simulated = AccountStore.simulatedLaunch(arguments: arguments)
        let demo = simulated && arguments.contains("--demo-nearby")
        func practice(opponentSide: BattleSide, joinDelay: TimeInterval) -> NearbyLink {
            let ends = MemoryNearbyLink.pair()
            let fixed = opponentSide == .a ? simulatedNonceA : simulatedNonceB
            let opponentNonce: () -> String = simulated ? { fixed } : FaceToFaceSession.randomNonce
            ends.host.companion = PracticeOpponent(link: ends.guest, side: opponentSide, nonce: opponentNonce,
                                                   joinDelay: joinDelay)
            return ends.host
        }
        switch mode {
        case .practice:
            return practice(opponentSide: .b, joinDelay: 0)
        case .host where demo:
            return practice(opponentSide: .b, joinDelay: demoJoinDelay)
        case .guest where demo:
            return practice(opponentSide: .a, joinDelay: 0)
        case .host, .guest:
            // Task 8: BluetoothNearbyLink
            return MemoryNearbyLink()
        }
    }

    /// The §5.8 text for each way a match can fail.
    nonisolated static func text(for failure: FaceToFaceFailure) -> String {
        switch failure {
        case .versionMismatch: return BattleText.f2fVersion
        case .protocolError: return BattleText.f2fBroken
        case .deckMismatch: return BattleText.f2fDeckMismatch
        case .disconnected: return BattleText.f2fDisconnected
        case .opponentLeft: return BattleText.f2fOpponentLeft
        case .busy: return BattleText.f2fBusy
        }
    }

    // MARK: Events

    private var isLive: Bool { begun && !left && !over }

    private func handle(_ event: NearbyEvent) {
        guard !left, !over else { return }
        switch event {
        case .radio(let state):
            radio = state
            switch state {
            case .off: end(BattleText.f2fBluetoothOff)
            case .unauthorized: end(BattleText.f2fUnauthorized)
            case .unsupported: end(BattleText.f2fUnsupported)
            case .unknown, .on: break
            }
        case .rooms(let found):
            // Stronger signal first; the room number keeps the order steady.
            rooms = found.sorted { $0.signal != $1.signal ? $0.signal > $1.signal : $0.code < $1.code }
        case .cannotHost:
            canHost = false
            if mode == .host, case .hosting = screen { end(BattleText.f2fCannotHost) }
        case .connected:
            send(match.connected())
            sync()
        case .received(let data):
            guard let message = FaceToFaceMessage.decode(data) else {
                // Bytes that are not a message: the same as a message out of order (§5.4).
                end(BattleText.f2fBroken)
                return
            }
            send(match.receive(message, now: now()))
            sync()
        case .disconnected:
            match.disconnected()
            sync()
            // A finished battle stays finished: the replay plays on.
            end(BattleText.f2fDisconnected)
        }
    }

    /// Brings the published state and the screen in line with the match, and does what a new phase asks for.
    private func sync() {
        if opponent != match.opponentNickname { opponent = match.opponentNickname }
        if opponentReady != match.opponentReady { opponentReady = match.opponentReady }
        if resultMismatch != match.resultMismatch {
            resultMismatch = match.resultMismatch
            if resultMismatch {
                CrashReporting.capture(FaceToFaceResultMismatch(version: FaceToFace.protocolVersion),
                                       context: "face-to-face", offline: false)
            }
        }
        switch match.phase {
        case .greeting:
            break
        case .confirming:
            show(.confirming)
        case .picking:
            cancelTimeout()
            show(.picking)
        case .committed:
            show(.waiting)
            // Both envelopes are in: the decks must open within `revealTimeout`.
            if match.opponentReady { armTimeout() }
        case .finished:
            cancelTimeout()
            guard let record = match.record else { return }
            if !recorded {
                recorded = true
                if record.kind == .faceToFace {
                    service.keep(record, store: store)
                    // Seen here, so the lobby shows no red dot for it (§5.6).
                    try? store.updateGame { $0.markBattleSeen(record.id) }
                }
            }
            show(.replay(record))
        case .failed(let failure):
            end(Self.text(for: failure))
        }
    }

    private func show(_ next: Screen) {
        if screen != next { screen = next }
    }

    /// The session is over: the link closes and the text is shown, unless the replay is on screen (then it waits
    /// for 再打一場).
    private func end(_ text: String) {
        guard !over else { return }
        over = true
        cancelTimeout()
        link.close()
        if case .replay = screen {
            lateFailure = text
        } else {
            show(.failed(text))
        }
    }

    private func send(_ messages: [FaceToFaceMessage]) {
        for message in messages { link.send(message.encoded()) }
    }

    // MARK: Reveal timeout

    private func armTimeout() {
        guard timeoutTask == nil else { return }
        let nanoseconds = UInt64(max(0, revealTimeout) * 1_000_000_000)
        timeoutTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: nanoseconds)
            guard !Task.isCancelled else { return }
            self?.revealTimedOut()
        }
    }

    private func cancelTimeout() {
        timeoutTask?.cancel()
        timeoutTask = nil
    }

    /// Nothing opened in time: the same as the link dropping (§5.8 開牌前斷線).
    private func revealTimedOut() {
        timeoutTask = nil
        guard !left, !over, match.phase == .committed else { return }
        match.disconnected()
        sync()
    }

    // MARK: Screen stays on

    /// Sessions holding the auto-lock off; it comes back on when the last lets go.
    private static var awakeCount = 0

    private func holdAwake() {
        guard !awake.on else { return }
        awake.on = true
        Self.awakeCount += 1
        UIApplication.shared.isIdleTimerDisabled = true
    }

    private static func releaseAwake() {
        awakeCount = max(0, awakeCount - 1)
        if awakeCount == 0 { UIApplication.shared.isIdleTimerDisabled = false }
    }
}

/// A flag the session's `deinit` can read off the main actor.
private final class AwakeFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false

    var on: Bool {
        get {
            lock.lock(); defer { lock.unlock() }
            return value
        }
        set {
            lock.lock(); defer { lock.unlock() }
            value = newValue
        }
    }
}
