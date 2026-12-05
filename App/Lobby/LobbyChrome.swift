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
