import SwiftUI

/// The middle of the lobby (使用者 2026-12-05: 存股獸站在中間的台子上): the mascot alive on a round, layered pedestal
/// in a darkened shade of the skin's main colour with a bright rim, slowly turning rays and a soft light behind it and a
/// few twinkling sparkles around. Decorative; the streak is read from the top bar. A decoration bought in 金幣商店 sits
/// behind the pedestal and the mascot (`LobbyDecoration`), so it never covers them.
struct LobbyStage: View {
    /// The mascot breathes and hops only while the lobby is idle and in front.
    var ambient = false
    /// The lobby decoration worn from 金幣商店; nil for the bare stage.
    var decoration: LobbyDecorLook? = nil
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion

    static let height: CGFloat = 310
    static let mascot: CGFloat = 240
    /// How far the mascot's picture stands above the bottom of the zone: its feet in the middle of the pedestal's top.
    static let footing: CGFloat = 34
    /// Where the sparkles sit, from the middle of the zone, and how big each is.
    static let sparkles: [(x: CGFloat, y: CGFloat, size: CGFloat)] = [(-118, -70, 12), (124, -96, 16), (104, 46, 10), (-100, 64, 11)]

    /// One slow turn of the rays, in seconds.
    static let raysTurn = 48.0
    /// How far the rays have turned at `time`, in degrees.
    static func raysAngle(_ time: Double) -> Double {
        time.truncatingRemainder(dividingBy: raysTurn) / raysTurn * 360
    }
    /// How big and bright sparkle `index` is at `time` (0.45…1): each twinkles on its own beat.
    static func twinkle(_ index: Int, _ time: Double) -> Double {
        0.725 + 0.275 * sin(2 * .pi * (time / (1.9 + 0.35 * Double(index)) + 0.27 * Double(index)))
    }

    /// How much the stage shrinks on a narrow screen, so the mascot stays clear of the side columns.
    static func fit(width: CGFloat) -> CGFloat {
        min(1, max(0.7, (width - 2 * LobbyShortcut.column + 20) / mascot))
    }

    var body: some View {
        let motion = SkinMotion.of(skin)
        // Alive while the lobby is idle: the rays turn slowly and the sparkles twinkle. Still otherwise.
        return TimelineView(.animation(minimumInterval: motion.frameInterval, paused: !ambient)) { timeline in
            // A pause freezes the stage where it is; with Reduce Motion or under UI tests it rests and never moves.
            let still = AmbientMotion.uiTesting || reduceMotion
            let time = still ? 0 : motion.clock(timeline.date.timeIntervalSinceReferenceDate)
            GeometryReader { zone in
            ZStack(alignment: .bottom) {
                // The light ends inside the zone, so no edge of it shows.
                RadialGradient(colors: [skin.color(\.accent).opacity(0.38), skin.color(\.accent).opacity(0)],
                               center: .center, startRadius: 10, endRadius: Self.height / 2)
                    .frame(width: 340, height: Self.height)
                // Rays of light fanning out from behind the mascot, fading towards the edges.
                LobbyRays().fill(skin.color(\.accent).opacity(0.1))
                    .frame(width: 340, height: Self.height)
                    .rotationEffect(.degrees(Self.raysAngle(time)))
                    .mask(RadialGradient(colors: [.white, .white.opacity(0)], center: .center, startRadius: 40, endRadius: Self.height / 2))
                // Behind everything that stands on the stage; it moves with the stage's own clock and rests with it.
                if let decoration { LobbyDecoration(look: decoration, time: time, still: still) }
                pedestal.frame(width: 280, height: 70).padding(.bottom, 12)
                ZStack {
                    ForEach(Self.sparkles.indices, id: \.self) { i in
                        let glow = still ? 1 : Self.twinkle(i, time)
                        LobbySparkle().fill(skin.color(\.accent)).overlay(LobbySparkle().fill(Color.white.opacity(0.55)))
                            .frame(width: Self.sparkles[i].size, height: Self.sparkles[i].size)
                            .scaleEffect(glow)
                            .opacity(glow)
                            .offset(x: Self.sparkles[i].x, y: Self.sparkles[i].y)
                    }
                }
                .frame(width: 300, height: Self.height)
                MascotMotion(active: ambient).frame(width: Self.mascot, height: Self.mascot).padding(.bottom, Self.footing)
            }
            .frame(height: Self.height)
            .scaleEffect(Self.fit(width: zone.size.width), anchor: .bottom)
            .frame(width: zone.size.width, height: Self.height)
            }
            .frame(height: Self.height)
        }
        .accessibilityHidden(true)
    }

    /// Three discs: the foot in shadow, the side, and the top with its bright rim.
    private var pedestal: some View {
        let accent = skin.color(\.accent)
        return ZStack {
            Ellipse().fill(accent).overlay(Ellipse().fill(Color.black.opacity(0.66))).offset(y: 10)
            Ellipse().fill(accent).overlay(Ellipse().fill(Color.black.opacity(0.46)))
            Ellipse().fill(accent).overlay(Ellipse().fill(Color.black.opacity(0.24)))
                .padding(.horizontal, 12).padding(.vertical, 5).offset(y: -3)
            Ellipse().strokeBorder(Color.white.opacity(0.7), lineWidth: 2)
                .padding(.horizontal, 15).padding(.vertical, 7).offset(y: -3)
        }
    }
}

/// Twelve thin wedges from the centre of the rectangle out past its edges.
struct LobbyRays: Shape {
    static let count = 12

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let centre = CGPoint(x: rect.midX, y: rect.midY), reach = max(rect.width, rect.height)
        for i in 0..<Self.count {
            let angle = Double(i) / Double(Self.count) * 2 * .pi, half = 0.07
            path.move(to: centre)
            path.addLine(to: CGPoint(x: centre.x + reach * CGFloat(cos(angle - half)), y: centre.y + reach * CGFloat(sin(angle - half))))
            path.addLine(to: CGPoint(x: centre.x + reach * CGFloat(cos(angle + half)), y: centre.y + reach * CGFloat(sin(angle + half))))
            path.closeSubpath()
        }
        return path
    }
}

/// A four-pointed sparkle: long points up, down, left and right, pinched in between.
struct LobbySparkle: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let c = CGPoint(x: rect.midX, y: rect.midY), r = min(rect.width, rect.height) / 2, pinch = r * 0.22
        for i in 0..<8 {
            let angle = Double(i) * .pi / 4 - .pi / 2, radius = i % 2 == 0 ? r : pinch
            let point = CGPoint(x: c.x + radius * CGFloat(cos(angle)), y: c.y + radius * CGFloat(sin(angle)))
            if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
        }
        path.closeSubpath()
        return path
    }
}
