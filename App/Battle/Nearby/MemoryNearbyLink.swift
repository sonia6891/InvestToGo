import Foundation

/// Two ends of a pretend connection inside one process (design 2026-12-08 §7): the unit tests, 跟小存練習 (§5.9) and
/// `--demo-nearby` all use it. Each event reaches the other end later on the main actor, one per hop and in the order
/// it was sent, as a real link would; nothing arrives synchronously inside the call that sent it.
///
/// Either end can host or browse. A browsing end sees the other end's room; joining it connects both. Messages go
/// whole (the Bluetooth link's cutting into pieces has its own tests). The two ends hold each other weakly: whoever
/// uses an end keeps it alive.
@MainActor final class MemoryNearbyLink: NearbyLink {
    var onEvent: ((NearbyEvent) -> Void)?
    /// Every message sent from now on is lost (a last message that never arrived).
    var dropOutgoing = false
    /// Kept alive for as long as this end: the practice opponent playing on the other end.
    var companion: AnyObject?

    private enum Role: Equatable { case idle, hosting(String), browsing }

    private weak var peer: MemoryNearbyLink?
    private var role: Role = .idle
    private var connected = false
    private var closed = false
    /// Events waiting to reach `onEvent`, oldest first.
    private var inbox: [NearbyEvent] = []
    private var delivering = false

    /// An end with nobody on the other side: it hosts or browses but never connects.
    init() {}

    static func pair() -> (host: MemoryNearbyLink, guest: MemoryNearbyLink) {
        let host = MemoryNearbyLink()
        let guest = MemoryNearbyLink()
        host.peer = guest
        guest.peer = host
        return (host, guest)
    }

    /// How the other end's room is listed.
    static func room(_ code: String) -> NearbyRoom {
        NearbyRoom(id: "memory-" + code, code: code, signal: -40)
    }

    func host(roomCode: String) {
        guard !closed, !connected else { return }
        role = .hosting(roomCode)
        post(.radio(.on))
        if let peer, !peer.closed, peer.role == .browsing {
            peer.post(.rooms([Self.room(roomCode)]))
        }
    }

    func browse() {
        guard !closed, !connected else { return }
        role = .browsing
        post(.radio(.on))
        if let peer, !peer.closed, !peer.connected, case .hosting(let code) = peer.role {
            post(.rooms([Self.room(code)]))
        } else {
            post(.rooms([]))
        }
    }

    func join(_ room: NearbyRoom) {
        guard !closed, !connected else { return }
        guard let peer, !peer.closed, !peer.connected, case .hosting(let code) = peer.role, code == room.code else {
            post(.disconnected)
            return
        }
        connected = true
        peer.connected = true
        peer.post(.connected)
        post(.connected)
    }

    func send(_ message: Data) {
        guard connected, !closed, !dropOutgoing, let peer, peer.connected, !peer.closed else { return }
        peer.post(.received(message))
    }

    func close() {
        guard !closed else { return }
        let wasConnected = connected
        var wasHosting = false
        if case .hosting = role { wasHosting = true }
        closed = true
        connected = false
        role = .idle
        inbox.removeAll()
        guard let peer, !peer.closed else { return }
        if wasConnected {
            peer.connected = false
            peer.post(.disconnected)
        } else if wasHosting, peer.role == .browsing {
            peer.post(.rooms([]))
        }
    }

    /// The connection drops: both ends get `.disconnected`.
    func cut() {
        guard !closed else { return }
        connected = false
        post(.disconnected)
        if let peer, !peer.closed {
            peer.connected = false
            peer.post(.disconnected)
        }
    }

    /// The other end receives these bytes as a message, whatever they are (also while `dropOutgoing`).
    func inject(_ data: Data) {
        guard let peer, !peer.closed else { return }
        peer.post(.received(data))
    }

    // MARK: Delivery

    private func post(_ event: NearbyEvent) {
        guard !closed else { return }
        inbox.append(event)
        guard !delivering else { return }
        delivering = true
        Task { @MainActor [weak self] in self?.deliverNext() }
    }

    /// One event per hop, so the two ends take turns as two phones would.
    private func deliverNext() {
        guard !closed, !inbox.isEmpty else {
            delivering = false
            return
        }
        let event = inbox.removeFirst()
        onEvent?(event)
        guard !closed, !inbox.isEmpty else {
            delivering = false
            return
        }
        Task { @MainActor [weak self] in self?.deliverNext() }
    }
}
