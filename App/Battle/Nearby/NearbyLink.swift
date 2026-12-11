import Foundation

// 面對面對戰 (design 2026-12-08 §5.3): the connection between two phones, whatever carries it. The Bluetooth link
// (Task 8) and the in-memory one (tests, 跟小存練習, `--demo-nearby`) both speak this; `FaceToFaceSession` only
// sees these events.

/// The phone's Bluetooth, as far as the link can tell.
enum NearbyRadio: Equatable {
    case unknown, on, off, unauthorized, unsupported
}

/// A room found while browsing: `code` is the 4-digit room number the host shows, `signal` the strength (RSSI, a
/// larger number is closer; the Bluetooth link rounds it down to 10 dB).
struct NearbyRoom: Identifiable, Equatable {
    let id: String
    let code: String
    let signal: Int
}

enum NearbyEvent: Equatable {
    case radio(NearbyRadio)
    /// Every room in reach while browsing, in the order to show them (stronger first, kept steady; an empty list when
    /// there is none).
    case rooms([NearbyRoom])
    /// This phone can only join (it can not be a Bluetooth peripheral).
    case cannotHost
    case connected
    /// One whole message from the other phone (the link puts the pieces back together).
    case received(Data)
    /// The connection is gone, or a join did not succeed.
    case disconnected
}

@MainActor protocol NearbyLink: AnyObject {
    /// Called on the main actor, one event at a time, in the order they happened.
    var onEvent: ((NearbyEvent) -> Void)? { get set }
    /// Opens a room under this 4-digit number and waits for one guest.
    func host(roomCode: String)
    /// Looks for rooms; `.rooms` follows whenever the list changes.
    func browse()
    func join(_ room: NearbyRoom)
    /// One whole message; cutting it into pieces is the link's job.
    func send(_ message: Data)
    /// Ends everything (room, search, connection). Nothing more is reported after this.
    func close()
}
