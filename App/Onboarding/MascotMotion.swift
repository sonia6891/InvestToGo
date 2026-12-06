import SwiftUI

/// The mascot (存股獸) picture, alive: it breathes (a soft squash and stretch from its feet), sways a little, and every
/// few seconds gives a small happy hop that lands with a squash. Drawn on the flat picture, so the face always shows and
/// the proportions never break (the 3D rigs bent its big head and short arms; 使用者 2026-12-05 chose this instead).
/// Still when motion is not allowed (Reduce Motion, Low Power, UI tests, off screen or in the background).
struct MascotMotion: View {
    /// False holds the still picture, e.g. while the opening's own drop plays.
    var active = true
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion
    @Environment(\.scenePhase) private var phase
    @ObservedObject private var power = PowerState.shared

    var body: some View {
        let motion = SkinMotion.of(skin)
        let moving = active && AmbientMotion.allowed(reduceMotion: reduceMotion, lowPower: power.lowPower,
                                                      uiTesting: AmbientMotion.uiTesting, onScreen: true,
                                                      active: phase == .active)
        TimelineView(.animation(minimumInterval: motion.frameInterval, paused: !moving)) { timeline in
            let pose = moving ? MascotPose.at(motion.clock(timeline.date.timeIntervalSinceReferenceDate)) : .still
            Image("Mascot").resizable().interpolation(.high).scaledToFit()
                .scaleEffect(x: pose.scaleX, y: pose.scaleY, anchor: .bottom)
                .rotationEffect(.degrees(pose.tilt), anchor: .bottom)
                .offset(y: -pose.lift)
        }
        .accessibilityHidden(true)
    }
}

/// One moment of the mascot's loop, as fractions and points: the picture is scaled from its feet, tilted about them
/// and lifted. Pure, so it can be tested.
struct MascotPose: Equatable {
    var scaleX: CGFloat = 1
    var scaleY: CGFloat = 1
    var tilt: Double = 0
    var lift: CGFloat = 0

    static let still = MascotPose()
    /// One loop: breathing and swaying, then a hop near the end.
    static let cycle = 5.0
    static let hopStart = 3.7
    static let hopLength = 0.9

    static func at(_ time: Double) -> MascotPose {
        let t = time.truncatingRemainder(dividingBy: cycle)
        // Breathing: 1.25 s in and out; swaying: one slow lean each way per loop.
        let h = (t - hopStart) / hopLength
        // The hop fades the breathing and the lean out and back in, so nothing jumps where it starts or ends.
        let calm = (h >= 0 && h < 1) ? 1 - sin(.pi * h) : 1
        let breath = calm * sin(2 * .pi * t / 1.25)
        let sway = calm * sin(2 * .pi * t / cycle)
        var pose = MascotPose(scaleX: 1 - 0.012 * breath, scaleY: 1 + 0.02 * breath, tilt: 2.5 * sway, lift: 0)
        guard h >= 0, h < 1 else { return pose }
        // How far the picture is squashed (+) or stretched (−) by the hop, and how high it is.
        let squash: Double
        if h < 0.2 {
            squash = sin(.pi / 2 * h / 0.2)                         // gathers itself
        } else if h < 0.75 {
            let k = (h - 0.2) / 0.55
            squash = cos(.pi * k) * (1 - pow(k, 4))
            pose.lift = 22 * CGFloat(sin(.pi * k))                  // up and down, stretched in the air
        } else {
            squash = 0.8 * sin(.pi * (h - 0.75) / 0.25)             // lands, settles
        }
        pose.scaleX += 0.08 * CGFloat(squash)
        pose.scaleY -= 0.1 * CGFloat(squash)
        return pose
    }
}
