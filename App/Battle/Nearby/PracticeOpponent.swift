import Foundation

/// 小存, the opponent on the far end of a `MemoryNearbyLink` (design 2026-12-08 §5.9 跟小存練習, and `--demo-nearby`).
/// It plays the same `FaceToFaceMatch` as a real phone:
/// - as B it looks for a room and joins the first one it sees (after `joinDelay` seconds); as A it opens room
///   `PracticeOpponent.roomCode`;
/// - it says hello when connected, answers the player's `start` with its own, and seals `Battle.demoDeckB` the moment
///   the player's envelope arrives; after the player's 再打一場 it plays again.
/// Its match is a practice match: it never records anything.
@MainActor final class PracticeOpponent {
    static let nickname = "小存"
    /// The room 小存 opens when it hosts (`--demo-nearby` while the player looks for rooms).
    static let roomCode = "4821"

    private let link: MemoryNearbyLink
    private let side: BattleSide
    private let nonce: () -> String
    private let joinDelay: TimeInterval
    private var match: FaceToFaceMatch
    private var joining = false

    init(link: MemoryNearbyLink, side: BattleSide, nonce: @escaping () -> String, joinDelay: TimeInterval = 0) {
        self.link = link
        self.side = side
        self.nonce = nonce
        self.joinDelay = joinDelay
        match = FaceToFaceMatch(side: side, nickname: Self.nickname, kind: .practice,
                                opponentName: FaceToFaceSession.opponentName)
        link.onEvent = { [weak self] event in self?.handle(event) }
        if side == .a {
            link.host(roomCode: Self.roomCode)
        } else {
            link.browse()
        }
    }

    private func handle(_ event: NearbyEvent) {
        switch event {
        case .rooms(let rooms):
            guard side == .b, !joining, let room = rooms.first else { return }
            joining = true
            join(room)
        case .connected:
            send(match.connected())
        case .received(let data):
            guard let message = FaceToFaceMessage.decode(data) else {
                link.close()
                return
            }
            send(match.receive(message, now: Date()))
            switch message {
            case .start:
                send(match.tapStart())
            case .commit:
                if match.phase == .picking {
                    send(match.ready(deck: Battle.demoDeckB, nonce: nonce(), now: Date()))
                }
            case .again:
                if match.phase == .finished { send(match.tapAgain()) }
            default:
                break
            }
            if case .failed = match.phase { link.close() }
        case .disconnected:
            match.disconnected()
            link.close()
        case .radio, .cannotHost:
            break
        }
    }

    private func join(_ room: NearbyRoom) {
        guard joinDelay > 0 else {
            link.join(room)
            return
        }
        let nanoseconds = UInt64(joinDelay * 1_000_000_000)
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: nanoseconds)
            self?.link.join(room)
        }
    }

    private func send(_ messages: [FaceToFaceMessage]) {
        for message in messages { link.send(message.encoded()) }
    }
}
