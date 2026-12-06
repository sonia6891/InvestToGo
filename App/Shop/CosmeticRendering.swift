import SwiftUI

// 金幣商店's looks (PocketCore `Cosmetics`), drawn in code from each item's id: no picture files, and every look in the
// current skin's own shapes and colours, so a look bought under one skin still fits after the skin changes. Looks
// only: nothing here is read by the battle rules.

/// The card frames (`CosmeticSlot.cardFrame`). The raw value is the catalogue id.
enum CardFrameLook: String, CaseIterable {
    case dots = "frame.dots", doubleLine = "frame.double", ribbon = "frame.ribbon"
    case checker = "frame.checker", vine = "frame.vine", aurora = "frame.aurora"

    /// The frame worn in `game`; nil for the plain card (nothing worn, or an id this build can not draw).
    init?(_ game: GameState) {
        guard let item = game.equipped(.cardFrame) else { return nil }
        self.init(rawValue: item.id)
    }
}

/// The card backs (`CosmeticSlot.cardBack`). The raw value is the catalogue id.
enum CardBackLook: String, CaseIterable {
    case plaid = "back.plaid", starry = "back.starry", rings = "back.rings", sunburst = "back.sunburst"

    /// The back worn in `game`; nil for the skin's own back.
    init?(_ game: GameState) {
        guard let item = game.equipped(.cardBack) else { return nil }
        self.init(rawValue: item.id)
    }
}

/// The lobby decorations (`CosmeticSlot.lobbyDecor`). The raw value is the catalogue id.
enum LobbyDecorLook: String, CaseIterable {
    case bunting = "decor.bunting", meadow = "decor.meadow", rainbow = "decor.rainbow", meteors = "decor.meteors"

    /// The decoration worn in `game`; nil for the bare stage.
    init?(_ game: GameState) {
        guard let item = game.equipped(.lobbyDecor) else { return nil }
        self.init(rawValue: item.id)
    }
}

/// Fixed colours for the looks that are about a colour of their own (a night sky, green leaves, a rainbow). They read
/// on every skin's page; everything else is drawn in the skin's colours.
enum CosmeticPalette {
    static let night = Color(rgb: 0x1B2342)
    static let leaf = Color(rgb: 0x5DAA5A)
    static let stem = Color(rgb: 0x3F7F48)
    /// Closes on its first colour, so the turning gradient has no seam.
    static let aurora: [Color] = ([0x5EE6C8, 0x6C8CFF, 0xC77DFF, 0xFF8FC8, 0x5EE6C8] as [UInt32]).map { Color(rgb: $0) }
    static let rainbow: [UInt32] = [0xFF7A7A, 0xFFB45C, 0xFFE27A, 0x8EDB8A, 0x7DB9FF]
}

/// The looks' motion as plain functions of time (seconds), so it can be tested; `still` is Reduce Motion or UI tests,
/// where every look rests in one fixed pose.
enum CosmeticMotion {
    /// The aurora frame's colours turn once in this many seconds.
    static let auroraPeriod = 14.0
    static func auroraTurn(_ time: Double) -> Double {
        let t: Double = time.truncatingRemainder(dividingBy: auroraPeriod)
        let positive: Double = t < 0 ? t + auroraPeriod : t
        return positive / auroraPeriod * 360.0
    }

    /// The bunting's gentle sway, in degrees.
    static func sway(_ time: Double, still: Bool) -> Double { still ? 0 : 1.6 * sin(time * 0.9) }

    /// The meadow's breeze: how tall the grass stands (about 1).
    static func breeze(_ time: Double, still: Bool) -> CGFloat {
        if still { return 1 }
        let wave: CGFloat = CGFloat(sin(time * 1.3))
        return 1.0 + 0.03 * wave
    }

    /// How strong the rainbow is: faint, breathing slowly.
    static func rainbowGlow(_ time: Double, still: Bool) -> Double {
        if still { return 0.3 }
        let phase: Double = time * 2.0 * Double.pi / 8.0
        let wave: Double = sin(phase)
        return 0.27 + 0.05 * wave
    }

    /// Where each meteor starts, from the middle of the stage, inside the band the lobby's side columns leave free.
    static let meteorStarts: [CGPoint] = [CGPoint(x: 96, y: -140), CGPoint(x: 28, y: -150), CGPoint(x: 112, y: -98)]
    /// How far a meteor travels while it is seen: down and to the left.
    static let meteorTravel = CGSize(width: -80, height: 40)
    /// The meteor's tilt, in degrees, along `meteorTravel`.
    static let meteorAngle: Double = atan2(Double(40), Double(-80)) * 180 / Double.pi
    /// Each meteor crosses once in this many seconds and is seen for `meteorFlight` of them.
    static let meteorPeriod = 6.0
    static let meteorFlight = 1.1

    /// Meteor `index` at `time`: where it is (from the middle of the stage) and how bright (0 when not seen). At rest
    /// two meteors hang halfway across and the third is not shown.
    static func meteor(_ index: Int, time: Double, still: Bool) -> (x: CGFloat, y: CGFloat, opacity: Double) {
        guard meteorStarts.indices.contains(index) else { return (0, 0, 0) }
        let start = meteorStarts[index]
        let progress: Double
        if still {
            guard index < 2 else { return (start.x, start.y, 0) }
            progress = 0.5
        } else {
            let phase = (time + Double(index) * 2.15).truncatingRemainder(dividingBy: meteorPeriod)
            let local = phase < 0 ? phase + meteorPeriod : phase
            guard local < meteorFlight else { return (start.x, start.y, 0) }
            progress = local / meteorFlight
        }
        let along: CGFloat = CGFloat(progress)
        let x: CGFloat = start.x + meteorTravel.width * along
        let y: CGFloat = start.y + meteorTravel.height * along
        let opacity: Double = 0.85 * sin(progress * Double.pi)
        return (x, y, opacity)
    }
}

// MARK: - Card frame

/// A bought card frame: a band around the card, outside the card's own rim (`DexCard`). Precedence: the rim keeps
/// its series colour, or the gold of a held fund's foil card, and the foil light stays on the picture, so a frame
/// never hides that a fund is held; no frame is gold. Nil draws the card as it is.
struct CardFrameMat: ViewModifier {
    let look: CardFrameLook?
    var seed: UInt64 = 1
    /// How wide the band is.
    static let band: CGFloat = 8

    @ViewBuilder func body(content: Content) -> some View {
        if let look {
            content
                .padding(Self.band)
                .background(CardFrameBand(look: look, seed: seed).accessibilityHidden(true))
        } else {
            content
        }
    }
}

extension View {
    /// Wears a bought card frame (`CardFrameMat`) around a card drawn in the skin's card shapes; nil leaves it as it
    /// is. `seed` is the card's own sketch seed, so the hand-drawn band follows the card's wobble.
    func cardFrame(_ look: CardFrameLook?, seed: UInt64 = 1) -> some View {
        modifier(CardFrameMat(look: look, seed: seed))
    }
}

/// The band itself, in the outline of the skin's card (as `DexCard` draws it) grown by the band.
struct CardFrameBand: View {
    let look: CardFrameLook
    var seed: UInt64 = 1
    @Environment(\.skin) private var skin

    var body: some View {
        let band = CardFrameMat.band
        let ink = skin.color(\.ink), accent = skin.color(\.accent), card = skin.color(\.card)
        ZStack {
            switch look {
            case .dots:
                outline(0).fill(card)
                outline(band / 2).stroke(accent, style: StrokeStyle(lineWidth: 4.5, lineCap: .round, dash: [0.1, 9.5]))
            case .doubleLine:
                outline(0).fill(card)
                outline(band - 2.5).stroke(accent, lineWidth: 1.5)
                outline(3).stroke(ink.opacity(0.35), lineWidth: 1)
            case .ribbon:
                outline(0).fill(accent)
                CosmeticStripes(spacing: 8, width: 3.5).fill(Color.white.opacity(0.3)).clipShape(outline(0))
            case .checker:
                outline(0).fill(card)
                CheckerPattern(cell: band / 2, border: band).fill(ink.opacity(0.8)).clipShape(outline(0))
            case .vine:
                outline(0).fill(card)
                outline(band / 2).stroke(CosmeticPalette.stem, style: StrokeStyle(lineWidth: 1.4, lineCap: .round, dash: [10, 3]))
                VineLeaves(inset: band / 2, berries: false).fill(CosmeticPalette.leaf)
                VineLeaves(inset: band / 2, berries: true).fill(accent)
            case .aurora:
                AuroraFill(shape: outline(0))
            }
            outline(0.75).stroke(ink.opacity(0.55), lineWidth: 1.5)
        }
    }

    /// The skin's card outline grown by the band, `inset` in from its outer edge.
    private func outline(_ inset: CGFloat) -> AnyShape {
        let band = CardFrameMat.band
        switch skin.style.button {
        case .hex: return AnyShape(RoundedRectangle(cornerRadius: 20 + band).inset(by: inset))
        case .pixelBlock: return AnyShape(Rectangle().inset(by: inset))
        case .paperStitch: return AnyShape(RoundedRectangle(cornerRadius: 16 + band).inset(by: inset))
        case .sketchBox: return AnyShape(SketchBoxShape(seed: seed, wobble: 2, overshoot: false).inset(by: inset))
        }
    }
}

/// The aurora frame's colours, turning slowly; still under Reduce Motion and UI tests.
struct AuroraFill: View {
    let shape: AnyShape
    @Environment(\.motionReduced) private var reduceMotion

    var body: some View {
        let still = reduceMotion || AmbientMotion.uiTesting
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: still)) { context in
            let turn = still ? 0 : CosmeticMotion.auroraTurn(context.date.timeIntervalSinceReferenceDate)
            shape.fill(AngularGradient(gradient: Gradient(colors: CosmeticPalette.aurora), center: .center, angle: .degrees(turn)))
        }
    }
}

// MARK: - Card back

/// A bought card back's pattern, filling its frame (`DexCardBack` clips it to the card).
struct CardBackArt: View {
    let look: CardBackLook
    @Environment(\.skin) private var skin

    var body: some View {
        let card = skin.color(\.card), accent = skin.color(\.accent), ink = skin.color(\.ink)
        ZStack {
            switch look {
            case .plaid:
                card
                PlaidBands(vertical: false, spacing: 44, width: 16, phase: 0).fill(accent.opacity(0.22))
                PlaidBands(vertical: true, spacing: 44, width: 16, phase: 0).fill(skin.extra(0, or: \.sub).opacity(0.2))
                PlaidBands(vertical: false, spacing: 44, width: 1.5, phase: 29).fill(ink.opacity(0.18))
                PlaidBands(vertical: true, spacing: 44, width: 1.5, phase: 29).fill(ink.opacity(0.18))
            case .starry:
                CosmeticPalette.night
                StarField(seed: 7, count: 70, sparkles: false, small: 0.6, large: 1.6).fill(Color.white.opacity(0.75))
                StarField(seed: 11, count: 12, sparkles: true, small: 3, large: 6.5).fill(accent)
            case .rings:
                card
                ConcentricRings(spacing: 18, offset: 0).stroke(accent.opacity(0.32), lineWidth: 5)
                ConcentricRings(spacing: 18, offset: 9).stroke(ink.opacity(0.1), lineWidth: 1.5)
            case .sunburst:
                card
                skin.extra(0, or: \.accent).opacity(0.18)
                SunburstRays(count: 24).fill(accent.opacity(0.3))
            }
        }
    }
}

// MARK: - Lobby decoration

/// A bought lobby decoration, behind the pedestal and the mascot (`LobbyStage` draws it first), so it never covers
/// them; kept faint and inside the band between the lobby's side columns. `still` (Reduce Motion, UI tests, or a
/// preview that does not move) rests it in one pose.
struct LobbyDecoration: View {
    let look: LobbyDecorLook
    var time: Double = 0
    var still = true
    @Environment(\.skin) private var skin

    var body: some View {
        content
            .frame(width: 340, height: LobbyStage.height)
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    @ViewBuilder private var content: some View {
        switch look {
        case .bunting: bunting
        case .meadow: meadow
        case .rainbow: rainbow
        case .meteors: meteors
        }
    }

    /// A string of little flags above the mascot's head, in three of the skin's colours.
    private var bunting: some View {
        let colors = [skin.color(\.accent), skin.extra(0, or: \.up), skin.extra(1, or: \.sub)]
        return ZStack {
            BuntingString(sag: 12).stroke(skin.color(\.sub).opacity(0.6), lineWidth: 1.2)
            ForEach(0..<3, id: \.self) { k in
                BuntingFlags(count: 9, first: k, every: 3, sag: 12).fill(colors[k].opacity(0.8))
            }
        }
        .frame(width: 234, height: 40)
        .rotationEffect(.degrees(CosmeticMotion.sway(time, still: still)), anchor: .top)
        .offset(y: -128)
    }

    /// Grass and two flowers on each side, peeking over the back of the pedestal.
    private var meadow: some View {
        ZStack {
            MeadowGrass().fill(CosmeticPalette.leaf.opacity(0.75))
            MeadowFlowers(part: .stems).stroke(CosmeticPalette.stem.opacity(0.85), lineWidth: 1.5)
            MeadowFlowers(part: .petals).fill(skin.color(\.accent).opacity(0.85))
            MeadowFlowers(part: .centres).fill(Color.white.opacity(0.9))
        }
        .scaleEffect(x: 1, y: CosmeticMotion.breeze(time, still: still), anchor: UnitPoint(x: 0.5, y: 0.8))
    }

    /// A faint arc behind the mascot, its ends behind the pedestal.
    private var rainbow: some View {
        ZStack {
            ForEach(Array(CosmeticPalette.rainbow.enumerated()), id: \.offset) { index, hex in
                let radius: CGFloat = 128 - CGFloat(index) * 9
                Circle().trim(from: 0.5, to: 1)
                    .stroke(Color(rgb: hex), style: StrokeStyle(lineWidth: 9, lineCap: .butt))
                    .frame(width: radius * 2, height: radius * 2)
            }
        }
        .opacity(CosmeticMotion.rainbowGlow(time, still: still))
        .offset(y: 100)
    }

    /// Now and then a meteor crosses the sky above the mascot.
    private var meteors: some View {
        ZStack {
            ForEach(CosmeticMotion.meteorStarts.indices, id: \.self) { index in
                let meteor = CosmeticMotion.meteor(index, time: time, still: still)
                Capsule()
                    .fill(LinearGradient(colors: [Color.white.opacity(0), Color.white.opacity(0.9)], startPoint: .leading, endPoint: .trailing))
                    .frame(width: 44, height: 2.5)
                    .overlay(alignment: .trailing) { Circle().fill(skin.color(\.accent)).frame(width: 4, height: 4) }
                    .rotationEffect(.degrees(CosmeticMotion.meteorAngle))
                    .offset(x: meteor.x, y: meteor.y)
                    .opacity(meteor.opacity)
            }
        }
    }
}

// MARK: - Shapes

/// Geometry the shapes share. A plain enum, so `path(in:)` (nonisolated) can call it.
enum CosmeticGeometry {
    /// A leaf (an almond) at `point`, pointing along `angle` (radians).
    static func leaf(at point: CGPoint, angle: Double, length: CGFloat = 9, width: CGFloat = 3.5) -> Path {
        var path = Path()
        path.move(to: .zero)
        path.addQuadCurve(to: CGPoint(x: length, y: 0), control: CGPoint(x: length / 2, y: -width))
        path.addQuadCurve(to: .zero, control: CGPoint(x: length / 2, y: width))
        path.closeSubpath()
        let turn = CGAffineTransform(rotationAngle: CGFloat(angle))
        return path.applying(turn.concatenating(CGAffineTransform(translationX: point.x, y: point.y)))
    }

    /// A four-pointed sparkle filling `rect` (as `LobbySparkle`).
    static func sparkle(in rect: CGRect) -> Path {
        var path = Path()
        let c = CGPoint(x: rect.midX, y: rect.midY), r = min(rect.width, rect.height) / 2, pinch = r * 0.22
        for i in 0..<8 {
            let step: Double = Double(i) * Double.pi / 4.0
            let angle: Double = step - Double.pi / 2.0
            let radius: CGFloat = i % 2 == 0 ? r : pinch
            let dx: CGFloat = radius * CGFloat(cos(angle)), dy: CGFloat = radius * CGFloat(sin(angle))
            let point = CGPoint(x: c.x + dx, y: c.y + dy)
            if i == 0 { path.move(to: point) } else { path.addLine(to: point) }
        }
        path.closeSubpath()
        return path
    }

    /// The point `t` (0…1) along a string hung across the top of `rect`, sagging `sag` in the middle.
    static func sagPoint(in rect: CGRect, t: CGFloat, sag: CGFloat) -> CGPoint {
        let x: CGFloat = rect.minX + rect.width * t
        let drop: CGFloat = 4.0 * t * (1.0 - t) * sag
        let y: CGFloat = rect.minY + 2.0 + drop
        return CGPoint(x: x, y: y)
    }
}

/// Parallel diagonal stripes across the rectangle (the ribbon frame).
struct CosmeticStripes: Shape {
    var spacing: CGFloat = 8
    var width: CGFloat = 3

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard spacing > 0 else { return path }
        let rise = rect.height
        var x = rect.minX - rise
        while x < rect.maxX {
            path.move(to: CGPoint(x: x, y: rect.maxY))
            path.addLine(to: CGPoint(x: x + rise, y: rect.minY))
            path.addLine(to: CGPoint(x: x + rise + width, y: rect.minY))
            path.addLine(to: CGPoint(x: x + width, y: rect.maxY))
            path.closeSubpath()
            x += spacing
        }
        return path
    }
}

/// A checkerboard along the edges of the rectangle, `border` deep (the middle is under the card anyway).
struct CheckerPattern: Shape {
    var cell: CGFloat = 4
    var border: CGFloat = 8

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard cell > 0, rect.width > 0, rect.height > 0 else { return path }
        let columns = Int((rect.width / cell).rounded(.up)), rows = Int((rect.height / cell).rounded(.up))
        let depth = Int((border / cell).rounded(.up)) + 1
        for row in 0..<rows {
            let edgeRow = row < depth || row >= rows - depth
            for column in 0..<columns where (row + column) % 2 == 0 {
                guard edgeRow || column < depth || column >= columns - depth else { continue }
                let x: CGFloat = rect.minX + CGFloat(column) * cell
                let y: CGFloat = rect.minY + CGFloat(row) * cell
                path.addRect(CGRect(x: x, y: y, width: cell, height: cell))
            }
        }
        return path
    }
}

/// Leaves (or, with `berries`, small berries) along the straight part of each side, `inset` in from the edge.
struct VineLeaves: Shape {
    var inset: CGFloat = 4
    var berries = false

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let r = rect.insetBy(dx: inset, dy: inset)
        guard r.width > 0, r.height > 0 else { return path }
        let spots: [CGFloat] = [0.22, 0.5, 0.78]
        for (i, f) in spots.enumerated() {
            let tilt: Double = i % 2 == 0 ? 0.45 : -0.45
            let across: CGFloat = r.width * f, down: CGFloat = r.height * f
            let top = CGPoint(x: r.minX + across, y: r.minY)
            let right = CGPoint(x: r.maxX, y: r.minY + down)
            let bottom = CGPoint(x: r.maxX - across, y: r.maxY)
            let left = CGPoint(x: r.minX, y: r.maxY - down)
            let quarter: Double = Double.pi / 2.0
            let points: [(CGPoint, Double)] = [
                (top, tilt),
                (right, quarter + tilt),
                (bottom, Double.pi + tilt),
                (left, -quarter + tilt),
            ]
            for (point, angle) in points {
                if berries {
                    path.addEllipse(in: CGRect(x: point.x - 1.8, y: point.y - 1.8, width: 3.6, height: 3.6))
                } else {
                    path.addPath(CosmeticGeometry.leaf(at: point, angle: angle))
                }
            }
        }
        return path
    }
}

/// Bands across (or, `vertical`, down) the rectangle every `spacing`, starting `phase` in (the plaid back).
struct PlaidBands: Shape {
    var vertical = false
    var spacing: CGFloat = 44
    var width: CGFloat = 16
    var phase: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard spacing > 0 else { return path }
        let length = vertical ? rect.width : rect.height
        var at = phase
        while at < length {
            let band: CGRect
            if vertical {
                band = CGRect(x: rect.minX + at, y: rect.minY, width: width, height: rect.height)
            } else {
                band = CGRect(x: rect.minX, y: rect.minY + at, width: rect.width, height: width)
            }
            path.addRect(band)
            at += spacing
        }
        return path
    }
}

/// Stars scattered by a fixed seed, so the sky is the same every time: dots, or four-pointed sparkles.
struct StarField: Shape {
    var seed: UInt64
    var count: Int
    var sparkles: Bool
    var small: CGFloat
    var large: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        var random = SeededRandom(seed: seed)
        for _ in 0..<max(0, count) {
            // Each draw is 0…1; the order (x, y, radius) keeps the seeded sky the same.
            let u: CGFloat = (random.signed() + 1.0) / 2.0
            let v: CGFloat = (random.signed() + 1.0) / 2.0
            let w: CGFloat = (random.signed() + 1.0) / 2.0
            let x: CGFloat = rect.minX + u * rect.width
            let y: CGFloat = rect.minY + v * rect.height
            let radius: CGFloat = small + w * (large - small)
            let box = CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)
            if sparkles { path.addPath(CosmeticGeometry.sparkle(in: box)) } else { path.addEllipse(in: box) }
        }
        return path
    }
}

/// Circles around the middle every `spacing`, out past the corners (the ripple back).
struct ConcentricRings: Shape {
    var spacing: CGFloat = 18
    var offset: CGFloat = 0

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard spacing > 0 else { return path }
        let reach = hypot(rect.width, rect.height) / 2
        var radius = spacing + offset
        while radius < reach {
            path.addEllipse(in: CGRect(x: rect.midX - radius, y: rect.midY - radius, width: radius * 2, height: radius * 2))
            radius += spacing
        }
        return path
    }
}

/// Thin wedges from the middle out past the edges (the sunburst back).
struct SunburstRays: Shape {
    var count = 24

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard count > 0 else { return path }
        let centre = CGPoint(x: rect.midX, y: rect.midY), reach = max(rect.width, rect.height)
        let half = Double.pi / Double(count) / 2
        for i in 0..<count {
            let angle: Double = Double(i) / Double(count) * 2.0 * Double.pi
            let from: Double = angle - half, to: Double = angle + half
            let fromX: CGFloat = centre.x + reach * CGFloat(cos(from)), fromY: CGFloat = centre.y + reach * CGFloat(sin(from))
            let toX: CGFloat = centre.x + reach * CGFloat(cos(to)), toY: CGFloat = centre.y + reach * CGFloat(sin(to))
            path.move(to: centre)
            path.addLine(to: CGPoint(x: fromX, y: fromY))
            path.addLine(to: CGPoint(x: toX, y: toY))
            path.closeSubpath()
        }
        return path
    }
}

/// The string the bunting hangs from, across the top of the rectangle.
struct BuntingString: Shape {
    var sag: CGFloat = 12

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let top: CGFloat = rect.minY + 2.0
        let dip: CGFloat = top + sag * 2.0
        path.move(to: CGPoint(x: rect.minX, y: top))
        path.addQuadCurve(to: CGPoint(x: rect.maxX, y: top), control: CGPoint(x: rect.midX, y: dip))
        return path
    }
}

/// The bunting's flags hanging from `BuntingString`: every `every`-th one from `first`, so each colour is one shape.
struct BuntingFlags: Shape {
    var count = 9
    var first = 0
    var every = 1
    var sag: CGFloat = 12

    func path(in rect: CGRect) -> Path {
        var path = Path()
        guard count > 0, every > 0, first >= 0 else { return path }
        let width = rect.width / CGFloat(count)
        for i in stride(from: first, to: count, by: every) {
            let t: CGFloat = (CGFloat(i) + 0.5) / CGFloat(count)
            let top = CosmeticGeometry.sagPoint(in: rect, t: t, sag: sag)
            let room: CGFloat = rect.maxY - top.y, longest: CGFloat = width * 0.95
            let drop: CGFloat = max(0, min(room, longest))
            path.move(to: CGPoint(x: top.x - width * 0.36, y: top.y))
            path.addLine(to: CGPoint(x: top.x + width * 0.36, y: top.y))
            path.addLine(to: CGPoint(x: top.x, y: top.y + drop))
            path.closeSubpath()
        }
        return path
    }
}

/// Grass blades on both sides of the stage's middle, their feet hidden behind the pedestal (`LobbyStage` draws the
/// pedestal over them). Laid out in the 340 × 310 stage zone.
struct MeadowGrass: Shape {
    func path(in rect: CGRect) -> Path {
        var path = Path()
        let base = rect.midY + 90
        let blades: [(x: CGFloat, height: CGFloat)] = [(64, 14), (76, 20), (88, 12), (102, 22), (112, 15)]
        for blade in blades {
            for side: CGFloat in [-1, 1] {
                let x: CGFloat = rect.midX + blade.x * side
                let tipX: CGFloat = x + 2.0 * side, tipY: CGFloat = base - blade.height - 8.0
                let bend: CGFloat = base - blade.height / 2.0
                path.move(to: CGPoint(x: x - 3, y: base))
                path.addQuadCurve(to: CGPoint(x: tipX, y: tipY), control: CGPoint(x: x - 1, y: bend))
                path.addQuadCurve(to: CGPoint(x: x + 3, y: base), control: CGPoint(x: x + 2, y: bend))
                path.closeSubpath()
            }
        }
        return path
    }
}

/// Which part of the meadow's flowers a `MeadowFlowers` shape draws, so each takes its own colour.
enum MeadowPart {
    case stems, petals, centres
}

/// Two flowers on each side of the pedestal, standing behind it.
struct MeadowFlowers: Shape {
    var part: MeadowPart

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let base = rect.midY + 92
        let flowers: [(x: CGFloat, height: CGFloat)] = [(96, 30), (114, 22)]
        for flower in flowers {
            for side: CGFloat in [-1, 1] {
                let x: CGFloat = rect.midX + flower.x * side, top: CGFloat = base - flower.height
                switch part {
                case .stems:
                    let bendX: CGFloat = x + 4.0 * side, bendY: CGFloat = (base + top) / 2.0
                    path.move(to: CGPoint(x: x, y: base))
                    path.addQuadCurve(to: CGPoint(x: x, y: top), control: CGPoint(x: bendX, y: bendY))
                case .petals:
                    for k in 0..<5 {
                        let turn: Double = Double(k) / 5.0 * 2.0 * Double.pi
                        let angle: Double = turn - Double.pi / 2.0
                        let px: CGFloat = x + 4.0 * CGFloat(cos(angle)), py: CGFloat = top + 4.0 * CGFloat(sin(angle))
                        path.addEllipse(in: CGRect(x: px - 3, y: py - 3, width: 6, height: 6))
                    }
                case .centres:
                    path.addEllipse(in: CGRect(x: x - 2, y: top - 2, width: 4, height: 4))
                }
            }
        }
        return path
    }
}
