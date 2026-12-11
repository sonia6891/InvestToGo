import SwiftUI

/// The lobby's small furniture, drawn in each skin's own shapes (使用者 2026-12-05: the round rings and capsules looked
/// like another app's parts). Nothing here invents a look: every piece borrows what the skin already uses for its
/// buttons, cards, stage and quick button.

/// A small plate that holds a picture and a number, or the mascot's line: the skin's button outline around the skin's
/// card colour. `strong` outlines it in the main colour.
struct LobbyPlate<Content: View>: View {
    @Environment(\.skin) private var skin
    var strong = false
    /// Changes the hand-drawn outline, so two plates side by side are not the same drawing.
    var seed: UInt64 = 7
    let content: Content
    init(strong: Bool = false, seed: UInt64 = 7, @ViewBuilder content: () -> Content) {
        self.strong = strong; self.seed = seed; self.content = content()
    }

    var body: some View {
        let card = skin.color(\.card), edge = strong ? skin.color(\.accent) : skin.color(\.line)
        switch skin.style.button {
        case .hex:
            // The pointed ends need room, or the content would sit in the cut.
            content.padding(.horizontal, 5)
                .background(HexagonShape().fill(card))
                .overlay(HexagonShape().strokeBorder(edge, lineWidth: 1.5))
        case .pixelBlock:
            content
                .background(Rectangle().fill(card).hardShadow(skin.extra(2, or: \.line), offset: 3))
                .overlay(Rectangle().strokeBorder(strong ? skin.color(\.accent) : skin.color(\.ink), lineWidth: 2))
        case .paperStitch:
            content.padding(.horizontal, 2)
                .background(RoundedRectangle(cornerRadius: 10).fill(card).paperShadow())
                .overlay(StitchSeam(color: strong ? skin.color(\.accent) : skin.color(\.dim), cornerRadius: 10, inset: 3, lineWidth: 1.2))
        case .sketchBox:
            content
                .background(SketchBoxShape(seed: seed, wobble: 1.6, overshoot: false).fill(card))
                .overlay(SketchBoxShape(seed: seed, wobble: 1.6)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: strong ? 2.2 : 1.6, lineCap: .round, lineJoin: .round)))
        }
    }
}

/// The frame around a side object's picture: the skin's stage backdrop, small. Gold ring (black-gold), stepped frame
/// (pixel), paper disc with a seam (stitch), a hand-drawn circle (sketch).
struct LobbyFrame<Content: View>: View {
    @Environment(\.skin) private var skin
    let size: CGFloat
    var seed: UInt64 = 3
    let content: Content
    init(size: CGFloat, seed: UInt64 = 3, @ViewBuilder content: () -> Content) {
        self.size = size; self.seed = seed; self.content = content()
    }

    var body: some View {
        ZStack {
            backdrop.accessibilityHidden(true)
            content
        }
        .frame(width: size, height: size)
    }

    @ViewBuilder private var backdrop: some View {
        switch skin.style.stage {
        case .discRing:
            ZStack {
                Circle().fill(skin.color(\.accent))
                Circle().fill(skin.color(\.card)).padding(3)
            }
        case .pixelFrame:
            ZStack {
                SteppedFrameShape(step: 5).fill(skin.extra(1, or: \.accent))
                SteppedFrameShape(step: 4).fill(skin.color(\.card)).padding(4)
            }
        case .paperDisc:
            ZStack {
                Circle().fill(skin.color(\.card)).paperShadow()
                StitchSeam(color: skin.color(\.accent), cornerRadius: 0, inset: 4, lineWidth: 1.5, circle: true)
            }
        case .none:
            ZStack {
                SketchCircleShape(seed: seed).fill(skin.color(\.card))
                SketchCircleShape(seed: seed).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round))
            }
        }
    }
}

/// The level medal: the skin's quick button, small, with the level on it. Gold hexagon (black-gold), block with a
/// frame and hard shadow (pixel), paper disc with a seam (stitch), hand-drawn circle (sketch).
struct LobbyMedal<Content: View>: View {
    @Environment(\.skin) private var skin
    let size: CGFloat
    let content: Content
    init(size: CGFloat, @ViewBuilder content: () -> Content) { self.size = size; self.content = content() }

    var body: some View {
        ZStack {
            chrome.accessibilityHidden(true)
            content.foregroundStyle(skin.onFill(skin.colors.accent))
        }
        .frame(width: size, height: size)
    }

    @ViewBuilder private var chrome: some View {
        let accent = skin.color(\.accent)
        switch skin.style.quick {
        case .goldHex:
            RegularHexagonShape().fill(accent)
        case .pinkBlock:
            Rectangle().fill(accent).hardShadow(skin.extra(2, or: \.line), offset: 3)
                .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 2))
                .padding(3)
        case .stitchDisc:
            Circle().fill(accent).paperShadow()
                .overlay(StitchSeam(color: skin.color(\.card), cornerRadius: 0, inset: 4, lineWidth: 1.5, circle: true))
        case .sketchDot:
            SketchCircleShape(seed: 58).fill(accent)
                .overlay(SketchCircleShape(seed: 58).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 2, lineCap: .round)))
                .padding(2)
        }
    }
}

/// The count on a side object: the skin's own red (its rising colour, which reads as "new" here), in the skin's shape (a block in pixel, a disc elsewhere).
struct LobbyBadge: View {
    @Environment(\.skin) private var skin
    let text: String
    init(_ text: String) { self.text = text }

    var body: some View {
        let label = Text(text).skinFont(.mono(10)).monospacedDigit().lineLimit(1)
            .foregroundStyle(skin.onFill(skin.colors.up))
            .padding(.horizontal, 4).frame(minWidth: Self.size, minHeight: Self.size)
        switch skin.style.button {
        case .pixelBlock:
            label.background(Rectangle().fill(skin.color(\.up)))
                .overlay(Rectangle().strokeBorder(skin.color(\.ink), lineWidth: 1.5))
        case .sketchBox:
            label.background(SketchCircleShape(seed: 9).fill(skin.color(\.up)))
                .overlay(SketchCircleShape(seed: 9).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.5, lineCap: .round)))
        case .hex, .paperStitch:
            label.background(Capsule().fill(skin.color(\.up)))
                .overlay(Capsule().strokeBorder(skin.color(\.page), lineWidth: 1.5))
        }
    }

    static let size: CGFloat = 17
}

/// The coin on the coin plate and in the coin sheet (使用者 2026-12-07, the lobby redesign: it borrowed 配息's picture):
/// a disc in the skin's main colour with a darker rim and a small star stamped in the middle, in the skin's own
/// outline: a ringed disc (black-gold), a stepped disc with an ink edge (pixel), a disc with a sewn seam (stitch,
/// harvest), a hand-drawn circle (sketch). Give it a square frame; decorative, so VoiceOver skips it.
struct LobbyCoin: View {
    @Environment(\.skin) private var skin

    var body: some View {
        GeometryReader { g in
            let side = min(g.size.width, g.size.height)
            ZStack {
                face(side)
                LobbySparkle().fill(skin.onFill(skin.colors.accent).opacity(0.55))
                    .frame(width: side * 0.44, height: side * 0.44)
            }
            .frame(width: side, height: side)
            .position(x: g.size.width / 2, y: g.size.height / 2)
        }
        .accessibilityHidden(true)
    }

    @ViewBuilder private func face(_ side: CGFloat) -> some View {
        let accent = skin.color(\.accent)
        switch skin.style.button {
        case .hex:
            ZStack {
                Circle().fill(accent)
                Circle().strokeBorder(Color.black.opacity(0.3), lineWidth: max(1, side * 0.09))
                Circle().strokeBorder(Color.white.opacity(0.35), lineWidth: 1).padding(side * 0.18)
            }
        case .pixelBlock:
            ZStack {
                SteppedFrameShape(step: side * 0.25).fill(accent)
                SteppedFrameShape(step: side * 0.25).stroke(skin.color(\.ink), lineWidth: max(1, side * 0.08))
            }
        case .paperStitch:
            ZStack {
                Circle().fill(accent).paperShadow(opacity: 0.2, x: 1, y: 1)
                StitchSeam(color: skin.color(\.card), cornerRadius: 0, inset: side * 0.14, lineWidth: 1, circle: true)
            }
        case .sketchBox:
            ZStack {
                SketchCircleShape(seed: 41).fill(accent)
                SketchCircleShape(seed: 41).stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
            }
        }
    }
}

/// What the mascot says over its head (使用者 2026-12-07, the lobby redesign): a speech bubble whose tail points down at
/// the head. Light on a dark page (the skin's ink, the words in its page colour), the card colour on a light one; a
/// rounded bubble (black-gold), a block with a hard shadow (pixel), sewn paper (stitch, harvest), a hand-drawn box with
/// an ink outline (sketch).
struct LobbyBubble: View {
    @Environment(\.skin) private var skin
    let text: String

    /// How far below the top of the stage's zone the bubble starts.
    static let top: CGFloat = 2
    /// The bubble with its tail at the largest text size it grows to: it ends above the side columns
    /// (`LobbyShortcut.top`) and well inside the stage's zone.
    static let height: CGFloat = 36
    static let tail = CGSize(width: 14, height: 7)

    var body: some View {
        let fill = skin.lightText ? skin.color(\.ink) : skin.color(\.card)
        let edge: Color? = skin.style.button == .sketchBox ? skin.color(\.ink) : nil
        VStack(spacing: -1.5) {
            Text(text).skinFont(.title(13))
                .foregroundStyle(skin.lightText ? skin.color(\.page) : skin.color(\.ink))
                .lineLimit(1).minimumScaleFactor(0.7)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background { backing(fill) }
            // Drawn after the bubble, so its fill covers the bubble's edge where they join.
            ZStack {
                BubbleTail().fill(fill)
                if let edge { BubbleTail(open: true).stroke(edge, style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round)) }
            }
            .frame(width: Self.tail.width, height: Self.tail.height)
        }
        .fixedSize()
        .dynamicTypeSize(...DynamicTypeSize.large)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(text)
    }

    @ViewBuilder private func backing(_ fill: Color) -> some View {
        switch skin.style.button {
        case .hex:
            RoundedRectangle(cornerRadius: 12).fill(fill)
        case .pixelBlock:
            Rectangle().fill(fill).hardShadow(skin.extra(2, or: \.line), offset: 3)
        case .paperStitch:
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(fill).paperShadow()
                StitchSeam(color: skin.color(\.accent), cornerRadius: 10, inset: 3, lineWidth: 1.2)
            }
        case .sketchBox:
            ZStack {
                SketchBoxShape(seed: 77, wobble: 1.4, overshoot: false).fill(fill)
                SketchBoxShape(seed: 77, wobble: 1.4)
                    .stroke(skin.color(\.ink), style: StrokeStyle(lineWidth: 1.6, lineCap: .round, lineJoin: .round))
            }
        }
    }
}

/// A speech bubble's tail: a small triangle pointing down. `open` leaves out the top edge, for the outline.
struct BubbleTail: Shape {
    var open = false

    func path(in rect: CGRect) -> Path {
        var path = Path()
        path.move(to: CGPoint(x: rect.minX, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.midX, y: rect.maxY))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY))
        if !open { path.closeSubpath() }
        return path
    }
}

/// The lobby's big 記一筆 button (使用者 2026-12-07, the lobby redesign), the full width it is offered. Black-gold draws
/// it as a long gold hexagon with deep-cut ends (its usual primary is cream); the other skins' primary button is
/// already in their main colour, so it is theirs. `primary` false is the calm done state: the skin's secondary button.
struct LobbyCallStyle: ButtonStyle {
    var primary = true
    @Environment(\.skin) private var skin
    @Environment(\.motionReduced) private var reduceMotion

    @ViewBuilder func makeBody(configuration: Configuration) -> some View {
        let pressed = configuration.isPressed
        if primary, skin.style.button == .hex {
            configuration.label
                .skinFont(.title(17)).tracking(2)
                .foregroundStyle(skin.onFill(skin.colors.accent))
                .lineLimit(2).multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 34).padding(.vertical, 15)
                .background(HexagonShape(cut: 0.5).fill(skin.color(\.accent)))
                .frame(minHeight: 44)
                .contentShape(Rectangle())
                .scaleEffect(pressed && !reduceMotion ? 0.96 : 1)
                .opacity(pressed && reduceMotion ? 0.7 : 1)
                .animation(.easeOut(duration: 0.1), value: pressed)
        } else {
            SkinButtonChrome(primary: primary, pressed: pressed, seed: SkinSeed.of("記一筆本月定投"), stretch: true) {
                configuration.label
            }
        }
    }
}

/// One of 本月任務's chips (使用者 2026-12-07, the lobby redesign): a done quest is filled in the skin's main colour
/// with a ✓, one still to do is an outline in the dim colour. In the skin's chip shapes (`SkinChip`): a hexagon
/// (black-gold, the done one outlined in gold on a faint gold fill), a block (pixel), sewn paper (stitch, harvest), a
/// hand-drawn box (sketch).
struct QuestChipFace: View {
    @Environment(\.skin) private var skin
    let title: String
    let done: Bool

    var body: some View {
        let accent = skin.color(\.accent), filled = skin.onFill(skin.colors.accent)
        let label = Text(done ? "✓ \(title)" : title).skinFont(.title(12)).lineLimit(1)
        switch skin.style.button {
        case .hex:
            label.foregroundStyle(done ? accent : skin.color(\.ink))
                .padding(.horizontal, 13).padding(.vertical, 6)
                .background(HexagonShape().fill(done ? accent.opacity(0.16) : skin.color(\.page)))
                .overlay(HexagonShape().strokeBorder(done ? accent : skin.color(\.dim), lineWidth: 1.5))
        case .pixelBlock:
            label.foregroundStyle(done ? filled : skin.color(\.sub))
                .padding(.horizontal, 10).padding(.vertical, 5)
                .background(Rectangle().fill(done ? accent : Color.clear).hardShadow(done ? skin.extra(2, or: \.line) : .clear, offset: 3))
                .overlay(Rectangle().strokeBorder(done ? Color.clear : skin.color(\.dim), lineWidth: 2))
        case .paperStitch:
            label.foregroundStyle(done ? filled : skin.color(\.sub))
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(RoundedRectangle(cornerRadius: 8).fill(done ? accent : skin.color(\.card)).paperShadow())
                .overlay(StitchSeam(color: done ? skin.color(\.card) : skin.color(\.dim), cornerRadius: 8, inset: 3, lineWidth: 1.2))
        case .sketchBox:
            let seed = SkinSeed.of(title)
            label.foregroundStyle(done ? skin.color(\.ink) : skin.color(\.sub))
                .padding(.horizontal, 12).padding(.vertical, 5)
                .background(SketchBoxShape(seed: seed, wobble: 1.4, overshoot: false).fill(done ? accent : Color.clear))
                .overlay(SketchBoxShape(seed: seed, wobble: 1.4)
                    .stroke(done ? skin.color(\.ink) : skin.color(\.dim), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round)))
        }
    }
}
