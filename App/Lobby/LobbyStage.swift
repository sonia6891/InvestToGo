import SwiftUI

/// The middle of the lobby (使用者 2026-12-05: 存股獸站在中間的台子上): the mascot alive on a round pedestal, slowly
/// turning rays and a soft light behind it and a few twinkling sparkles around. The pedestal is drawn as a solid drum
/// (使用者 2026-12-07: the flat discs looked fake next to the soft 3D mascot): a lit top face with a groove and a bright
/// front rim, a rounded side shaded from the middle out, the mascot's own shadow on the top and a soft shadow on the
/// floor. The mascot is moved so its feet, not its picture, stand in the middle of the pedestal's top, across and in
/// depth (its tail is on the left). The mascot is the 3D one (`Mascot3D`, 使用者 2026-12-07) when its clips are in the
/// bundle, and the flat picture (`MascotMotion`) otherwise.
/// Decorative, but for the bubble's line, which VoiceOver reads; the streak is read from the top bar. A decoration
/// bought in 金幣商店 sits behind the pedestal and the mascot (`LobbyDecoration`), so it never covers them.
struct LobbyStage: View {
    /// The mascot breathes and hops only while the lobby is idle and in front.
    var ambient = false
    /// The lobby decoration worn from 金幣商店; nil for the bare stage.
    var decoration: LobbyDecorLook? = nil
    /// What the mascot says in a bubble over its head (使用者 2026-12-07, the lobby redesign: 「這個月還沒定投喔！」 while
    /// this month's DCA is not on record); nil for none. At the top of the zone, in front of the decoration and behind
    /// the mascot, so at the top of a hop its horns pass in front of the bubble, never under it.
    var line: String? = nil
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion

    static let height: CGFloat = 310
    /// The mascot's picture. 228 rather than 240 since its feet moved back to the pedestal's middle (12 pt higher):
    /// at the top of its hop (`MascotPose`, 22 pt up, stretched) its horns still end inside the zone.
    static let mascot: CGFloat = 228
    /// The pedestal: its width, the height of its top face (an ellipse seen from above), the depth of its side, and the
    /// gap under it for the floor shadow.
    static let pedestalWidth: CGFloat = 270
    static let pedestalTop: CGFloat = 52
    static let pedestalDepth: CGFloat = 22
    static let pedestalLift: CGFloat = 8
    /// Where the feet meet the ground in Mascot.png (793 px): their middle at 57.6% of its width (the two feet span
    /// x 277–637; the tail fills the left), their soles 1.8% of its height above its foot (rows 767–791, the far foot
    /// a little higher than the near one).
    static let feetMiddle: CGFloat = 0.576
    static let feetRise: CGFloat = 0.018
    /// The middle of the pedestal's top face, above the bottom of the zone.
    static var topMiddle: CGFloat { pedestalLift + pedestalDepth + pedestalTop / 2 }
    /// How far the mascot's picture stands above the bottom of the zone: its soles on the middle of the pedestal's top,
    /// as a figure stands in the middle of a drum seen from a little above (使用者 2026-12-07: standing on the front rim
    /// it looked about to fall off).
    static var footing: CGFloat { topMiddle - mascot * feetRise }
    /// How far the mascot is moved sideways: its feet, not its picture, over the pedestal's middle.
    static var mascotShift: CGFloat { -mascot * (feetMiddle - 0.5) }
    /// The 3D mascot's box stands this far above the bottom of the zone: its soles, `soleLift` above the box's foot, on
    /// the middle of the pedestal's top, as the flat picture's.
    static var footing3D: CGFloat { topMiddle - MascotClipGeometry.soleLift }
    /// How far the 3D mascot's box is moved sideways: its feet over the pedestal's middle.
    static var shift3D: CGFloat { -MascotClipGeometry.size.width * (MascotClipGeometry.feetMiddle - 0.5) }
    /// The mascot's own shadow on the top face, under its feet.
    static let shadowSize = CGSize(width: 118, height: 18)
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

    /// How much the stage shrinks on a screen too narrow for the pedestal (both sides of the mascot are clear since
    /// 使用者 2026-12-13, so on a phone it is full size).
    static func fit(width: CGFloat) -> CGFloat {
        min(1, max(0.7, width / (pedestalWidth + 20)))
    }

    /// The black-gold skin's podium (使用者 2026-12-13: the same podium as in the opening film): the opening film's
    /// two-tier gold podium as a picture, `pedestalWidth` wide. The middle of its top face is `podiumTopMiddle` of the
    /// picture's height above its foot (measured on Dock/podium: rows 0–292 of the crop, the top face's middle at row 86).
    static let podiumAspect: CGFloat = 166.0 / 810.0
    static let podiumTopMiddle: CGFloat = 206.0 / 292.0
    static var podiumHeight: CGFloat { pedestalWidth * podiumAspect }
    /// The picture's foot above the bottom of the zone, so the middle of its top face is where the drum's is.
    static var podiumLift: CGFloat { topMiddle - podiumHeight * podiumTopMiddle }

    var body: some View {
        let motion = SkinMotion.of(skin)
        // What VoiceOver hears of the stage: the mascot's line, if it has one.
        let spoken: String = line.map { "存股獸：" + $0 } ?? ""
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
                if let line {
                    LobbyBubble(text: line)
                        .padding(.top, LobbyBubble.top)
                        .frame(width: 300, height: Self.height, alignment: .top)
                        .transition(reduceMotion ? .opacity : .scale(scale: 0.6, anchor: .bottom).combined(with: .opacity))
                }
                if DockIcon.dockArt(skin) {
                    // A soft shadow on the floor, then the film's podium.
                    Ellipse().fill(Color.black.opacity(0.55))
                        .frame(width: Self.pedestalWidth * 1.05, height: 26).blur(radius: 12)
                        .padding(.bottom, max(0, Self.podiumLift - 10))
                    Image("Dock/podium").resizable().interpolation(.high)
                        .frame(width: Self.pedestalWidth, height: Self.podiumHeight)
                        .padding(.bottom, Self.podiumLift)
                } else {
                    LobbyPedestal(accent: skin.color(\.accent))
                        .frame(width: Self.pedestalWidth, height: Self.pedestalTop + Self.pedestalDepth)
                        .padding(.bottom, Self.pedestalLift)
                }
                // The mascot's own shadow on the top face, under its feet.
                Ellipse().fill(Color.black.opacity(0.42))
                    .frame(width: Self.shadowSize.width, height: Self.shadowSize.height).blur(radius: 5)
                    .offset(y: -(Self.topMiddle - Self.shadowSize.height / 2))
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
                if MascotClipStore.shared.available {
                    // The live model when it can move (使用者 2026-12-13), the pre-rendered home pose otherwise;
                    // either way its soles on the middle of the top face.
                    MascotLive(active: ambient)
                        .padding(.bottom, Self.topMiddle - MascotLive.soles)
                } else {
                    MascotMotion(active: ambient).frame(width: Self.mascot, height: Self.mascot)
                        .offset(x: Self.mascotShift).padding(.bottom, Self.footing)
                }
            }
            .frame(height: Self.height)
            // The bubble pops in over the head and out when the month is on record (a fade with Reduce Motion).
            .animation(reduceMotion ? .easeOut(duration: 0.2) : motion.spring, value: line)
            .scaleEffect(Self.fit(width: zone.size.width), anchor: .bottom)
            .frame(width: zone.size.width, height: Self.height)
            }
            .frame(height: Self.height)
        }
        // Decorative, but for what the mascot says: VoiceOver reads the bubble's line as the stage's one element, and
        // skips the stage when there is none (the stage's pieces themselves are never read).
        .accessibilityElement(children: MascotLive.forcedByTest ? .contain : .ignore)
        .accessibilityLabel(spoken)
        .accessibilityHidden(line == nil && !MascotLive.forcedByTest)
    }
}

/// The pedestal as a solid drum in the skin's main colour, seen from a little above. Back to front: a soft shadow on the
/// floor; the side, darkest at its left and right ends and lit just left of the middle, with a thin light line at its
/// foot; the top face, lighter at the back and in a soft spot where the light falls, with a groove ring and a bright
/// front rim. The shading is black and white over the one colour, so it suits every skin.
struct LobbyPedestal: View {
    let accent: Color

    var body: some View {
        GeometryReader { g in
            let w = g.size.width, top = LobbyStage.pedestalTop, depth = g.size.height - LobbyStage.pedestalTop
            ZStack(alignment: .top) {
                // The floor shadow, wider than the drum and soft.
                Ellipse().fill(Color.black.opacity(0.55))
                    .frame(width: w * 1.08, height: top * 0.7).blur(radius: 12)
                    .offset(y: depth + top * 0.42)
                // The side: the top face's lower half pushed down by `depth`, filled as one band.
                PedestalSide(top: top, depth: depth)
                    .fill(accent)
                    .overlay(PedestalSide(top: top, depth: depth).fill(LinearGradient(stops: [
                        .init(color: .black.opacity(0.78), location: 0),
                        .init(color: .black.opacity(0.42), location: 0.22),
                        .init(color: .black.opacity(0.18), location: 0.42),
                        .init(color: .black.opacity(0.32), location: 0.62),
                        .init(color: .black.opacity(0.8), location: 1),
                    ], startPoint: .leading, endPoint: .trailing)))
                    .overlay(PedestalSide(top: top, depth: depth).fill(LinearGradient(
                        colors: [.black.opacity(0), .black.opacity(0.25)], startPoint: .top, endPoint: .bottom)))
                // A thin light line where the side meets the floor.
                PedestalFoot(top: top, depth: depth).stroke(Color.white.opacity(0.18), lineWidth: 1)
                // The top face.
                Ellipse().fill(accent)
                    .overlay(Ellipse().fill(LinearGradient(colors: [.black.opacity(0.42), .black.opacity(0.12)],
                                                           startPoint: .top, endPoint: .bottom)))
                    .overlay(Ellipse().fill(RadialGradient(colors: [.white.opacity(0.28), .white.opacity(0)],
                                                           center: UnitPoint(x: 0.45, y: 0.55), startRadius: 0, endRadius: w * 0.42)))
                    // A groove ring a little inside the edge: a dark line with a light line under it.
                    .overlay(Ellipse().stroke(Color.black.opacity(0.28), lineWidth: 1.5).padding(.horizontal, 20).padding(.vertical, 7))
                    .overlay(Ellipse().stroke(Color.white.opacity(0.16), lineWidth: 1).padding(.horizontal, 20).padding(.vertical, 7).offset(y: 1.5))
                    // The rim: bright at the front, where the light catches the edge, faint at the back.
                    .overlay(Ellipse().strokeBorder(LinearGradient(colors: [.white.opacity(0.18), .white.opacity(0.85)],
                                                                   startPoint: .top, endPoint: .bottom), lineWidth: 2.5))
                    .frame(width: w, height: top)
            }
            .frame(width: w, height: g.size.height, alignment: .top)
        }
        .accessibilityHidden(true)
    }
}

/// The drum's side: from the top face's middle line down `depth`, and the lower half of an ellipse of the top face's
/// size at the bottom.
struct PedestalSide: Shape {
    let top: CGFloat
    let depth: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.addRect(CGRect(x: rect.minX, y: rect.minY + top / 2, width: rect.width, height: depth))
        path.addEllipse(in: CGRect(x: rect.minX, y: rect.minY + depth, width: rect.width, height: top))
        return path
    }
}

/// The front half of the drum's bottom edge.
struct PedestalFoot: Shape {
    let top: CGFloat
    let depth: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let centre = CGPoint(x: rect.midX, y: rect.minY + depth + top / 2)
        let steps = 48
        for i in 0...steps {
            let angle = Double(i) / Double(steps) * .pi
            let point = CGPoint(x: centre.x + rect.width / 2 * CGFloat(cos(angle)), y: centre.y + top / 2 * CGFloat(sin(angle)))
            if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
        }
        return path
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
