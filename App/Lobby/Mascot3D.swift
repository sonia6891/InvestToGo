import ImageIO
import SwiftUI

/// The lobby's 3D mascot (使用者 2026-12-07: 新模型甲, pre-rendered, 30 frames a second at full sharpness): four clips
/// rendered in Blender from the rigged model, each packed as WebP frames in one file (design/mascot/v2/app_clips.py).
/// Every clip starts and ends on the same home pose, so the reel cuts from any clip to any other without a jump.
/// Each frame is decoded just before it shows, off the main thread; all 270 decoded at once would take about 500 MB.
/// Still (the home pose) when motion is not allowed: Reduce Motion, Low Power, UI tests, the lobby not idle or in front.
struct Mascot3D: View {
    /// False holds the home pose, e.g. while the lobby is busy.
    var active = true
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @ObservedObject private var power = PowerState.shared
    @StateObject private var player = MascotFramePlayer()
    /// When the reel started playing; nil while still. Each start plays from the home pose, which is what was showing.
    @State private var started: Date?

    var body: some View {
        let motion = SkinMotion.of(skin)
        let moving = active && AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower,
                                                     uiTesting: AmbientMotion.uiTesting, onScreen: true,
                                                     active: phase == .active)
        // No faster than the frames change; the pixel skin's own steps when it is slower.
        let interval = max(motion.frameInterval, 1 / Double(MascotClipGeometry.fps))
        TimelineView(.animation(minimumInterval: interval, paused: !moving)) { timeline in
            let spot = moving && started != nil
                ? MascotReel.at(motion.clock(timeline.date.timeIntervalSince(started ?? timeline.date)))
                : .home
            MascotFrameView(player: player, spot: spot)
        }
        .onAppear { started = moving ? Date() : nil }
        .onChange(of: moving) { _, now in started = now ? Date() : nil }
        .accessibilityHidden(true)
    }
}

/// Shows the player's picture and asks it for `spot`.
private struct MascotFrameView: View {
    @ObservedObject var player: MascotFramePlayer
    let spot: MascotSpot

    var body: some View {
        Group {
            if let image = player.image {
                Image(decorative: image, scale: MascotClipGeometry.scale).resizable().interpolation(.high)
            } else {
                Color.clear
            }
        }
        .onChange(of: spot, initial: true) { player.show(spot) }
    }
}

/// The four clips, as named in the packed files (mascot-<name>.clip).
enum MascotClipName: String, CaseIterable {
    case idle, wave, hop, turn
}

/// One frame of one clip.
struct MascotSpot: Hashable {
    let clip: MascotClipName
    let frame: Int
    /// The pose every clip starts and ends on.
    static let home = MascotSpot(clip: .idle, frame: 0)
}

/// What plays when: mostly breathing, with a hop, a wave and a look round now and then. One pass is about 22 s, then it
/// repeats. Pure, so it can be tested.
enum MascotReel {
    static let order: [MascotClipName] = [.idle, .idle, .hop, .idle, .idle, .wave, .idle, .idle, .idle, .turn]

    static func frames(_ clip: MascotClipName) -> Int { max(1, MascotClipGeometry.frames[clip] ?? 1) }
    /// Frames in one pass of the reel.
    static var length: Int { order.reduce(0) { $0 + frames($1) } }
    /// Seconds in one pass.
    static var cycle: Double { Double(length) / Double(MascotClipGeometry.fps) }

    /// The frame showing `time` seconds after the reel started.
    static func at(_ time: Double) -> MascotSpot {
        guard time.isFinite, time > 0 else { return .home }
        var n = Int((time * Double(MascotClipGeometry.fps)).rounded(.down)) % length
        for clip in order {
            let count = frames(clip)
            if n < count { return MascotSpot(clip: clip, frame: n) }
            n -= count
        }
        return .home
    }
}

/// Decodes the frame asked for, one at a time: when frames are asked for faster than they decode, the ones in between
/// are skipped, never queued, so it can fall behind by at most one frame.
@MainActor final class MascotFramePlayer: ObservableObject {
    @Published private(set) var image: CGImage?
    private(set) var shown: MascotSpot?
    private var wanted: MascotSpot?
    private var busy = false
    private let store: MascotClipStore

    /// Starts on the home pose, decoded here, so the mascot is there from the first frame the stage draws (an
    /// `ImageRenderer` pass included) rather than popping in after the first background decode.
    init(store: MascotClipStore = .shared) {
        self.store = store
        image = store.image(.home)
        shown = image == nil ? nil : .home
    }

    func show(_ spot: MascotSpot) {
        wanted = spot
        if !busy { next() }
    }

    private func next() {
        guard let spot = wanted else { return }
        wanted = nil
        guard spot != shown else { return }
        busy = true
        let store = store
        Task.detached(priority: .userInitiated) {
            let image = store.image(spot)
            await MainActor.run {
                if let image { self.image = image }
                self.shown = spot
                self.busy = false
                self.next()
            }
        }
    }
}

/// The packed clips in the app bundle, mapped rather than read, and decoded a frame at a time.
final class MascotClipStore: @unchecked Sendable {
    static let shared = MascotClipStore()
    // Immutable after init, so it is safe to read from any thread.
    private let packs: [MascotClipName: MascotClipPack]

    init(bundle: Bundle = .main) {
        var packs: [MascotClipName: MascotClipPack] = [:]
        for clip in MascotClipName.allCases {
            guard let url = bundle.url(forResource: "mascot-\(clip.rawValue)", withExtension: "clip"),
                  let data = try? Data(contentsOf: url, options: .alwaysMapped),
                  let pack = MascotClipPack(data) else { continue }
            packs[clip] = pack
        }
        self.packs = packs
    }

    /// All four clips are there, so the lobby can show the 3D mascot; the flat picture otherwise.
    var available: Bool { packs.count == MascotClipName.allCases.count }

    func pack(_ clip: MascotClipName) -> MascotClipPack? { packs[clip] }

    func image(_ spot: MascotSpot) -> CGImage? { packs[spot.clip]?.image(spot.frame) }
}

/// One clip file: "MCL1", frames a second (UInt16), frame count (UInt16), each frame's byte length (UInt32 each), then
/// the WebP frames back to back; little-endian.
struct MascotClipPack {
    let fps: Int
    /// Where each frame's bytes are in `data`.
    let ranges: [Range<Data.Index>]
    let data: Data

    init?(_ data: Data) {
        let bytes = [UInt8](data.prefix(8))
        guard bytes.count == 8, Array(bytes[0..<4]) == Array("MCL1".utf8) else { return nil }
        func u16(_ at: Int) -> Int { Int(bytes[at]) | Int(bytes[at + 1]) << 8 }
        let count = u16(6)
        let tableEnd = 8 + 4 * count
        guard count > 0, data.count >= tableEnd else { return nil }
        let table = [UInt8](data[data.startIndex + 8 ..< data.startIndex + tableEnd])
        var ranges: [Range<Data.Index>] = []
        var at = data.startIndex + tableEnd
        for i in 0..<count {
            let length = (0..<4).reduce(0) { $0 | Int(table[4 * i + $1]) << (8 * $1) }
            guard length > 0, at + length <= data.endIndex else { return nil }
            ranges.append(at ..< at + length)
            at += length
        }
        fps = u16(4)
        self.ranges = ranges
        self.data = data
    }

    var count: Int { ranges.count }

    /// Frame `index`, decoded now (on the calling thread), or nil when it is out of range or does not decode.
    func image(_ index: Int) -> CGImage? {
        guard ranges.indices.contains(index) else { return nil }
        let bytes = data.subdata(in: ranges[index]) as CFData
        guard let source = CGImageSourceCreateWithData(bytes, nil) else { return nil }
        return CGImageSourceCreateImageAtIndex(source, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary)
    }
}
