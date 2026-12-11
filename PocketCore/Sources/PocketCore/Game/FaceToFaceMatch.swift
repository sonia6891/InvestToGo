import Foundation

/// Why a face-to-face battle ended without (another) result. Design 5.8 gives each its message.
enum FaceToFaceFailure: Equatable {
    case versionMismatch, protocolError, deckMismatch, disconnected, opponentLeft, busy
}

/// One phone's side of a face-to-face battle (design 5.4-5.6) as a pure state machine: no Bluetooth, no clock, no
/// randomness. The caller feeds it the player's taps and the opponent's messages and sends whatever it returns, in
/// order. Android implements the same rules.
///
/// - Both phones say `hello`; a different protocol version ends the match.
/// - Both must send `start` (press 開打) before either picks.
/// - Each sends `commit` (the sealed envelope) when ready. Nobody reveals before holding the other's envelope: once
///   both envelopes are in, A reveals; B checks A's deck and only then reveals its own. Each phone that holds both
///   decks simulates, records and sends `result`.
/// - A message that does not fit the phase ends the match as a protocol error; once failed, every input is ignored.
struct FaceToFaceMatch {
    enum Phase: Equatable {
        /// Connected, waiting for the opponent's hello.
        case greeting
        /// The opponent's nickname is known; waiting for both to press 開打.
        case confirming
        /// Picking a deck.
        case picking
        /// This phone pressed 準備好了 and sent its envelope.
        case committed
        /// Both decks were opened and checked; `record` is set.
        case finished
        case failed(FaceToFaceFailure)
    }

    private let side: BattleSide
    private let nickname: String
    private let kind: BattleKind
    private let opponentName: (String) -> String

    private(set) var phase: Phase = .greeting
    /// The opponent's nickname, already passed through `opponentName`.
    private(set) var opponentNickname: String?
    private(set) var opponentStarted = false
    /// The opponent's envelope (`commit`) for this game has arrived.
    private(set) var opponentReady = false
    /// Set on finishing; kept (also through a disconnect or bye) until `tapAgain`.
    private(set) var record: BattleRecord?
    /// The opponent's `result` differs from this phone's.
    private(set) var resultMismatch = false

    private var helloSent = false
    private var started = false
    private var left = false
    private var myDeck: [DeckCard]?
    private var myNonce: String?
    /// The opponent's envelope for this game.
    private var opponentCommit: String?
    /// While finished: the opponent pressed 再打一場 (its `again` came in).
    private var peerWantsAgain = false
    /// While finished, after the opponent's `again`: its envelope for the next game.
    private var nextCommit: String?
    /// After this phone's `tapAgain`, until the opponent's `again` comes in.
    private var awaitingPeerAgain = false
    /// While `awaitingPeerAgain`: the previous game's `result` from the opponent may still arrive once (it was sent
    /// before the opponent's `again`); it is ignored.
    private var lateResultAllowed = false

    init(side: BattleSide, nickname: String, kind: BattleKind, opponentName: @escaping (String) -> String) {
        self.side = side
        self.nickname = nickname
        self.kind = kind
        self.opponentName = opponentName
    }

    /// The link is up: say hello (once).
    mutating func connected() -> [FaceToFaceMessage] {
        guard isOpen, !helloSent else { return [] }
        helloSent = true
        return [.hello(version: FaceToFace.protocolVersion, nickname: nickname)]
    }

    /// 開打. Picking starts once the opponent's `start` is in as well.
    mutating func tapStart() -> [FaceToFaceMessage] {
        guard isOpen, phase == .confirming, !started else { return [] }
        started = true
        if opponentStarted { phase = .picking }
        return [.start]
    }

    /// 準備好了 with the picked deck and this game's nonce (64 lowercase hexadecimal characters). Sends the envelope;
    /// A also reveals right away when B's envelope is already in. A deck that is not valid, or a nonce of another
    /// shape, is refused (nothing is sent).
    mutating func ready(deck: [DeckCard], nonce: String, now: Date) -> [FaceToFaceMessage] {
        guard isOpen, phase == .picking, Battle.isValid(deck), FaceToFace.isNonce(nonce) else { return [] }
        myDeck = deck
        myNonce = nonce
        phase = .committed
        var out: [FaceToFaceMessage] = [.commit(hash: FaceToFace.commitment(deck: deck, nonce: nonce))]
        if side == .a, opponentCommit != nil {
            out.append(.reveal(deck: deck, nonce: nonce))
        }
        return out
    }

    /// One message from the opponent. `now` is the time a battle finished by this message is recorded at.
    mutating func receive(_ message: FaceToFaceMessage, now: Date) -> [FaceToFaceMessage] {
        guard isOpen else { return [] }
        switch (phase, message) {
        case (_, .busy):
            return fail(.busy)
        case (_, .bye):
            // A finished battle keeps its record.
            return fail(.opponentLeft)

        case (.greeting, .hello(let version, let nick)):
            guard version == FaceToFace.protocolVersion else { return fail(.versionMismatch) }
            opponentNickname = opponentName(nick)
            phase = .confirming
            return []

        case (.confirming, .start):
            guard !opponentStarted else { return fail(.protocolError) }
            opponentStarted = true
            if started { phase = .picking }
            return []

        case (.picking, .commit(let hash)), (.committed, .commit(let hash)):
            guard FaceToFace.isNonce(hash), opponentCommit == nil, !awaitingPeerAgain else { return fail(.protocolError) }
            opponentCommit = hash
            opponentReady = true
            // A reveals as soon as both envelopes are in; B waits for A's deck.
            guard phase == .committed, side == .a, let mine = myDeck, let mineNonce = myNonce else { return [] }
            return [.reveal(deck: mine, nonce: mineNonce)]

        case (.finished, .commit(let hash)):
            // The opponent pressed 再打一場 and 準備好了 before this phone left the result screen.
            guard peerWantsAgain, nextCommit == nil, FaceToFace.isNonce(hash) else { return fail(.protocolError) }
            nextCommit = hash
            return []

        case (.committed, .reveal(let deck, let nonce)):
            guard let sealed = opponentCommit, let mine = myDeck, let mineNonce = myNonce else { return fail(.protocolError) }
            guard FaceToFace.isNonce(nonce), Battle.isValid(deck),
                  FaceToFace.commitment(deck: deck, nonce: nonce) == sealed else { return fail(.deckMismatch) }
            let result = finish(theirDeck: deck, theirNonce: nonce, mine: mine, mineNonce: mineNonce, now: now)
            guard phase == .finished else { return result }
            // B reveals only now, after A's deck passed both checks.
            if side == .b {
                return [FaceToFaceMessage.reveal(deck: mine, nonce: mineNonce)] + result
            }
            return result

        case (.finished, .reveal):
            // Sent twice: the battle is already recorded, nothing changes.
            return []

        case (.finished, .result(let winner, let winsA, let winsB)):
            if let mine = record, mine.winner != winner || mine.winsA != winsA || mine.winsB != winsB {
                resultMismatch = true
            }
            return []

        case (.finished, .again):
            guard !peerWantsAgain else { return fail(.protocolError) }
            peerWantsAgain = true
            return []

        case (.picking, .again), (.committed, .again):
            // The opponent's 再打一場 crossing this phone's own.
            guard awaitingPeerAgain else { return fail(.protocolError) }
            awaitingPeerAgain = false
            lateResultAllowed = false
            return []

        case (.picking, .result), (.committed, .result):
            // The previous game's result, overtaken by this phone's 再打一場: ignored, once.
            guard awaitingPeerAgain, lateResultAllowed else { return fail(.protocolError) }
            lateResultAllowed = false
            return []

        default:
            return fail(.protocolError)
        }
    }

    /// 再打一場: back to picking with this game's nonce, envelopes and record cleared. An envelope the opponent already
    /// sent for the next game counts.
    mutating func tapAgain() -> [FaceToFaceMessage] {
        guard isOpen, phase == .finished else { return [] }
        myDeck = nil
        myNonce = nil
        opponentCommit = nextCommit
        opponentReady = nextCommit != nil
        nextCommit = nil
        record = nil
        resultMismatch = false
        awaitingPeerAgain = !peerWantsAgain
        lateResultAllowed = awaitingPeerAgain
        peerWantsAgain = false
        phase = .picking
        return [.again]
    }

    /// 離開. After this every input is ignored.
    mutating func leave() -> [FaceToFaceMessage] {
        guard isOpen else { return [] }
        left = true
        return [.bye]
    }

    /// The link is gone. A finished battle stays finished; anything earlier does not count.
    mutating func disconnected() {
        guard isOpen, phase != .finished else { return }
        phase = .failed(.disconnected)
    }

    private var isOpen: Bool {
        if left { return false }
        if case .failed = phase { return false }
        return true
    }

    private mutating func fail(_ failure: FaceToFaceFailure) -> [FaceToFaceMessage] {
        phase = .failed(failure)
        return []
    }

    /// Both decks are in and checked: simulate, record, and send the result.
    private mutating func finish(theirDeck: [DeckCard], theirNonce: String, mine: [DeckCard], mineNonce: String,
                                 now: Date) -> [FaceToFaceMessage] {
        let deckA = side == .a ? mine : theirDeck
        let deckB = side == .a ? theirDeck : mine
        let nonceA = side == .a ? mineNonce : theirNonce
        let nonceB = side == .a ? theirNonce : mineNonce
        let seedHex = FaceToFace.seed(nonceA: nonceA, nonceB: nonceB)
        guard let seed = Battle.seed(hex: seedHex),
              let result = Battle.simulate(deckA: deckA, deckB: deckB, seed: seed) else { return fail(.protocolError) }
        record = BattleRecord(id: FaceToFace.battleID(nonceA: nonceA, nonceB: nonceB), playedAt: now, mySide: side,
                              opponent: opponentNickname ?? opponentName(""), deckA: deckA, deckB: deckB, seed: seedHex,
                              winner: result.winner, winsA: result.winsA, winsB: result.winsB, kind: kind)
        phase = .finished
        return [.result(winner: result.winner, winsA: result.winsA, winsB: result.winsB)]
    }
}
